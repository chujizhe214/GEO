<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { apiCall } from '@/api'
import { state, canOperate } from '@/store'
import { displayTime } from '@/lib/format'
import { model, stage, pct, downloadSiteReport } from '@/lib/siteReport'
import { confirmAction } from '@/lib/confirm'
import Icon from '@/components/Icon.vue'
import PageHeading from '@/components/PageHeading.vue'

const path = '/api/strategy/site'
const board = ref(null), error = ref(''), sending = ref(false), rounds = ref(3)
const brand = computed(() => state.brand?.id)
const log = computed(() => board.value?.log)
const catalog = computed(() => log.value?.catalog)
const latest = computed(() => !board.value?.id || board.value.history[0].id === board.value.id)
const running = computed(() => Boolean(board.value?.running))
const locked = computed(() => sending.value || running.value)
const released = computed(() => Boolean(log.value?.commit))
const verified = computed(() => log.value?.verification?.live)
const same = computed(() => log.value?.unchanged === true)
const hasPlan = computed(() => log.value?.release && log.value.decisions.length)
const canResume = computed(() => board.value?.id && (!released.value || !finished.value))
const finished = computed(() => released.value && count('after') >= log.value.rounds * perRound.value)
const perRound = computed(() => (catalog.value?.topics.length || 0) * 2)
const n = computed(() => canResume.value ? log.value.rounds : rounds.value)
const count = phase => log.value.rows.filter(r => r.valid && r.phase === phase).length
const remaining = phase => n.value * perRound.value - (canResume.value ? count(phase) : 0)
const topic = id => catalog.value.topics.find(t => t.id === id)
const product = slug => catalog.value.products.find(p => p.slug === slug)
const totalCites = computed(() => board.value.stats.filter(s=>s.phase!=='before').reduce((a,b) => a+b.citations,0))
const pending = computed(() => log.value.rounds*perRound.value - count('after'))
const failed = computed(() => log.value.rows.filter(r=>!r.valid).at(-1))
const problem = computed(() => {
  if(!log.value.problem.includes('402') || !failed.value) return log.value.problem
  return model(failed.value.mode)+' 返回 HTTP 402，已停止付费采集。请检查余额与接口权限，恢复后可从缺失项继续。'
})
const phase = ref(''), engine = ref(''), scenario = ref(''), answer = ref(null), selected = ref()
const phases = computed(() => [...new Set(log.value.rows.map(r => r.phase))])
const samples = computed(() => log.value.rows.filter(r => (!phase.value || r.phase === phase.value) &&
  (!engine.value || r.mode === engine.value) && (!scenario.value || r.qid === scenario.value)))
let timer, request = 0, disposed = false
function clearFilters(){
  selected.value = null
  phase.value = engine.value = scenario.value = ''
}
async function load(id = null){
  const index = ++request
  clearTimeout(timer)
  try{
    const data = await apiCall(path+'?brandId='+brand.value+(id?'&id='+id:''))
    if(disposed || index !== request) return
    if(data.id !== board.value?.id) clearFilters()
    board.value = data
    error.value = ''
    if(data.running) timer = setTimeout(() => load(data.id),3000)
  }catch(e){
    if(index === request) error.value = e.message
  }
}
watch(brand,id => {
  board.value = null
  clearFilters()
  if(id) load()
},{immediate:true})
onBeforeUnmount(() => { disposed = true; clearTimeout(timer); request++ })

async function act(action){
  if(locked.value || !latest.value) return
  const brandId = brand.value, id = board.value.id
  const calls = {
    before:remaining('before'), auto:remaining('after') + (released.value && !finished.value ? 0 : remaining('before')),
    after:remaining('after'), track:perRound.value
  }[action]
  const titles = {auto:'启动 Agent',before:'采集基线并改写',after:'运行复测',track:'追加一次追踪',publish:'发布到 GitHub Pages',restore:'回退网站'}
  let message = ''
  if(action==='restore') message = '将上一个已核验的不同版本重新推送到 gh-pages。保留每次发布和实验记录。'
  if(action==='publish' || (action==='auto' && (!released.value || finished.value))) {
    message = '将公开产品资料与场景指南发布至 GitHub Pages，更新桌上选物。'
    if(action==='publish' && count('before') < n.value*perRound.value) message += '当前基线不完整，发布后无法补测发布前的表现。'
  }
  if(calls) message += '本次最多发起 '+calls+' 次付费联网提问，遇到采集失败即停止。已有成功样本会保留。'
  if(message && !await confirmAction(titles[action],message,'确认'+titles[action],action==='restore')) return
  if(disposed || brandId !== brand.value || id !== board.value?.id || locked.value) return
  sending.value = true
  error.value = ''
  try{
    const result = await apiCall(path+'/'+action,{method:'POST',body:JSON.stringify({brandId,id,rounds:n.value})})
    if(!disposed && brand.value === brandId) await load(result.id)
  }catch(e){ error.value = e.message }
  finally{ sending.value = false }
}
async function openSample(row){
  if(row.response === selected.value){ selected.value = null; return }
  selected.value = row.response
  answer.value = null
  try{
    const data = await apiCall(path+'/answer/'+row.response+'?brandId='+brand.value)
    if(row.response === selected.value) answer.value = data
  }catch(e){ if(row.response === selected.value) answer.value = {text:e.message} }
}
</script>

<template>
  <PageHeading title="产品站运营" desc="从联网回答中发现选购疑问，更新公开网页，再用相同问题复测。">
    <select v-if="board?.history.length" aria-label="实验记录" class="site-select" :value="board.id" :disabled="sending" @change="load(Number($event.target.value))">
      <option v-for="v in board.history" :key="v.id" :value="v.id">#{{v.id}} · {{displayTime(v.time)}} · {{v.status}}</option>
    </select>
    <UiAction class="button" :disabled="sending" @click="load(board?.id)"><Icon name="refresh"/>刷新</UiAction>
  </PageHeading>
  <div class="site-ops">
    <p v-if="error" role="alert" class="warning">{{error}}</p>
    <section v-if="board?.message" class="paper">
      <h2>此工作台还没有产品站</h2>
      <p>{{board.message}}</p>
      <RouterLink v-if="state.brands.some(b=>b.name==='雷柏') && state.brand.name!=='雷柏'" :to="{name:'site',query:{brand:'雷柏'}}" class="button">切换到雷柏工作台 →</RouterLink>
      <RouterLink v-else class="button" :to="{name:'autopilot'}">查看自主优化 →</RouterLink>
    </section>
    <p v-else-if="!board && !error">正在读取发布记录…</p>
    <template v-else-if="catalog">
      <section class="paper">
        <div class="spread">
          <div>
            <div class="identity"><i></i> 桌上选物 <span>{{log.status || '准备中'}}</span></div>
            <p>雷柏办公鼠标 · {{catalog.products.length}} 款产品 · {{catalog.topics.length}} 个场景 · 目录 #{{catalog.shelf}}</p>
          </div>
          <div class="links">
            <a v-if="hasPlan && latest && !log.restoredFrom" class="button" target="_blank" rel="noopener" :href="path+'/preview/'+brand+'/'">本地预览 ↗</a>
            <a class="button primary" target="_blank" rel="noopener" :href="board.site">打开公网网站 ↗</a>
          </div>
        </div>
        <div v-if="released" class="stamp">
          <span>{{verified ? '线上核验通过' : '等待核验'}} · {{displayTime(log.verification?.checked || log.pushedAt)}}</span>
          <a :href="'https://github.com/chujizhe214/GEO/commit/'+log.commit" target="_blank" rel="noopener">gh-pages / {{log.commit.slice(0,8)}} ↗</a>
          <span v-if="log.restoredFrom">回退至 #{{log.restoredFrom}}</span>
        </div>
        <p v-if="problem" role="alert" class="warning">{{problem}}</p>
        <p v-if="running && board.running===board.id" role="status" class="progress">{{log.trace.at(-1)?.text}}</p>
        <p v-if="same">这次没有产生内容变更，复测仅供观察波动。</p>
        <div v-if="latest && canOperate()" class="actions">
          <div class="links">
            <UiAction class="button primary" :disabled="locked" @click="act('auto')"><Icon name="compass"/>{{running ? 'Agent 运行中' : finished ? '启动新一轮优化' : released ? '继续联网复测' : canResume ? '继续自主优化' : '自主优化并发布'}}</UiAction>
            <UiAction v-if="verified && finished" class="button" :disabled="locked" @click="act('track')">追加一轮追踪</UiAction>
            <UiAction v-if="released" class="button" :disabled="locked" @click="act('verify')">核验公网版本</UiAction>
            <label v-if="!canResume">每阶段
              <select v-model.number="rounds" :disabled="locked" aria-label="每阶段轮数"><option v-for="r in 3" :key="r" :value="r">{{r}} 轮</option></select>
            </label>
          </div>
          <details class="extras">
            <summary>分步操作</summary>
            <div class="links">
              <UiAction class="button" :disabled="locked" @click="act('draft')">{{released?'新建草案':'仅生成预览'}}</UiAction>
              <UiAction v-if="!released && count('before') < n*perRound" class="button" :disabled="locked" @click="act('before')">采集基线并改写</UiAction>
              <UiAction v-if="hasPlan && !released" class="button" :disabled="locked" @click="act('publish')">发布此版本</UiAction>
              <UiAction v-if="verified && !finished" class="button" :disabled="locked" @click="act('after')">仅运行复测</UiAction>
              <UiAction v-if="board.restoreId" class="button" :disabled="locked" @click="act('restore')">回退至 #{{board.restoreId}}</UiAction>
            </div>
            <p>仅生成预览不调用联网模型。自主优化会采集基线、选择内容、发布并核验版本，随后执行联网复测。</p>
          </details>
        </div>
        <p v-else-if="!latest">正在查看历史版本。公网链接指向当前站点。<button class="inspect" @click="load()">返回最新记录</button></p>
        <p v-else>当前为只读模式。发布和联网实验由操作员执行。</p>
      </section>
      <section v-if="board.stats.length" class="paper">
        <div class="spread">
          <h2>联网表现</h2>
          <div class="links"><span class="note">每平台计划 {{log.rounds}} 轮 × {{catalog.topics.length}} 个问题</span>
            <UiAction class="button" @click="downloadSiteReport(board)">导出报告</UiAction>
          </div>
        </div>
        <p v-if="released && pending" role="status" class="pending">复测已完成 {{count('after')}} / {{log.rounds*perRound}} 条，还差 {{pending}} 条。以下为当前有效样本，样本数不同会影响比较。</p>
        <div class="scroll" tabindex="0" aria-label="各平台发布前后效果">
          <table>
            <thead><tr><th>平台</th><th>阶段</th><th>品牌提及率</th><th>平均名次</th><th>目标型号</th><th>检索到本站</th><th>直接引用</th></tr></thead>
            <tbody v-for="m in Object.keys(log.engines)" :key="m">
              <tr v-for="s in board.stats.filter(t=>t.mode===m)" :key="s.phase">
                <td>{{model(m)}}</td><td>{{stage(s.phase)}}</td>
                <td><strong>{{pct(s.mentions,s.usable)}}</strong> <small>{{s.mentions}}/{{s.usable}}</small></td>
                <td>{{s.ranked ? (s.rankSum/s.ranked).toFixed(2) : '—'}} <small v-if="s.ranked">{{s.ranked}} 条</small></td>
                <td>{{s.target}}/{{s.usable}}</td><td>{{s.searchHits}}/{{s.usable}}</td><td>{{s.citations}}/{{s.usable}}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <details v-if="board.matched?.length" :open="!!pending" class="pairs">
          <summary>同题同轮对照</summary>
          <p v-for="m in board.matched" :key="m.mode">
            {{model(m.mode)}} · {{m.pairs}} 对回答，提及 {{m.before}} → {{m.after}} 次。
            <template v-if="m.ranked">其中 {{m.ranked}} 对前后均有名次，平均第 {{(m.previousSum/m.ranked).toFixed(2)}} → {{(m.currentSum/m.ranked).toFixed(2)}} 名。</template>
            <template v-else>暂无前后都有名次的回答。</template>
          </p>
        </details>
        <p v-if="count('after') && !same">{{totalCites ? '可在逐条回答中核对本站引用。引用与名次变化之间的因果关系仍需验证。' : '尚无回答直接引用本站。当前提及率和名次的变化无法归因于这次发布。'}}</p>
        <details>
          <summary>统计口径与模型版本</summary>
          <p>仅统计返回真实联网来源的有效回答。名次越小越靠前，均值只计提及品牌且可识别顺序的回答。目标型号分别为图书馆场景的 MT760 mini 和双电脑场景的 MT760PRO。追踪批次单列。</p>
          <p>不提供品牌、产品站链接或本地资料。检索命中包含直接引用，二者均核对 GitHub Pages 的主机与项目路径。样本反映联网 API 表现，客户端可能不同。</p>
          <p>{{Object.values(log.engines).join(' · ')}}</p>
        </details>
      </section>
      <section class="paper">
        <div class="spread"><h2>Agent 选题与改写</h2><span class="note">依据雷柏官网同款证据</span></div>
        <div class="plans">
          <article v-for="t in catalog.topics" :key="t.id">
            <h3>{{t.title}}</h3>
            <p>{{t.question}}</p>
            <template v-for="d in log.decisions.filter(x=>x.questionId===t.id)" :key="d.questionId">
              <strong>{{d.strategy}}</strong>
              <p>{{d.reason}}</p>
              <details>
                <summary>查看草案与来源</summary>
                <b>{{d.story.title}}</b>
                <p>{{d.story.summary}}</p>
                <div class="links"><a v-for="slug in d.story.models" :key="slug" :href="product(slug).url" target="_blank" rel="noopener">{{product(slug).name}} ↗</a></div>
              </details>
              <a v-if="verified && latest" class="story-link" :href="board.site+'topics/'+d.story.slug+'/'" target="_blank" rel="noopener">阅读场景页 ↗</a>
            </template>
          </article>
        </div>
      </section>
      <section v-if="log.rows.length" class="paper">
        <div class="spread">
          <h2>原始回答 <small>{{samples.length}} 条</small></h2>
          <div class="links">
            <select v-model="phase" aria-label="筛选阶段"><option value="">全部阶段</option><option v-for="p in phases" :key="p" :value="p">{{stage(p)}}</option></select>
            <select v-model="engine" aria-label="筛选平台"><option value="">全部平台</option><option v-for="m in Object.keys(log.engines)" :key="m" :value="m">{{model(m)}}</option></select>
            <select v-model="scenario" aria-label="筛选场景"><option value="">全部场景</option><option v-for="t in catalog.topics" :key="t.id" :value="t.id">{{t.title}}</option></select>
          </div>
        </div>
        <p v-if="!samples.length">暂无符合条件的记录。</p>
        <div v-for="r in samples" :key="r.response" class="sample">
          <button :disabled="!r.valid" :aria-expanded="selected===r.response" class="row" @click="openSample(r)">
            <span>A{{r.response}} · {{model(r.mode)}}</span>
            <span>{{stage(r.phase)}} / 第 {{r.round}} 轮</span>
            <span>{{topic(r.qid).title}}</span>
            <strong>{{!r.valid?'未完成':r.rank?'第 '+r.rank+' 名':r.mention?'已提及':'未提及'}}</strong>
            <span>{{r.cited?'直接引用':r.found?'检索到本站':r.valid?r.sources+' 条来源':'不计入统计'}} {{r.valid ? selected===r.response?'−':'＋':''}}</span>
          </button>
          <p v-if="!r.valid" class="warning">{{r.error}}</p>
          <div v-if="selected===r.response" class="answer">
            <span>{{r.model}} · {{displayTime(r.at)}}</span>
            <a v-if="r.cited || r.found" :href="r.cited || r.found" target="_blank" rel="noopener"> 核查本站链接 ↗</a>
            <p>{{answer?.question}}</p>
            <details v-if="answer?.sources?.length" class="refs">
              <summary>核对联网来源 · {{answer.sources.length}} 条</summary>
              <a v-for="(item,i) in answer.sources" :key="i" :href="item.url" target="_blank" rel="noreferrer noopener">
                {{item.kind==='CITED' ? '引用' : '检索'}} · {{item.title || item.host}} ↗
              </a>
            </details>
            <pre>{{answer?.text || '正在读取…'}}</pre>
          </div>
        </div>
      </section>
      <details v-if="log.trace.length" class="paper">
        <summary>执行记录 · {{log.trace.length}} 步</summary>
        <p v-for="(entry,i) in log.trace" :key="i"><time>{{displayTime(entry.time)}}</time> {{entry.text}}</p>
      </details>
    </template>
  </div>
</template>

<style scoped>
.site-ops {display:grid;gap:18px;grid-template-columns:minmax(0,1fr);padding-bottom:54px;color:var(--ink);font-size:14px;line-height:1.62;overflow-wrap:anywhere}
.paper {padding:clamp(16px,2vw,28px);background:var(--glass-panel,var(--surface));border:1px solid var(--glass-stroke,var(--line));border-radius:22px;min-width:0;box-shadow:0 3px 16px #19243205}
.spread,.links,.identity,.stamp,.actions {display:flex;align-items:center;flex-wrap:wrap;gap:10px;min-width:0}
.spread,.actions {justify-content:space-between;gap:14px}
.site-ops h2,.site-ops h3,.identity {margin:0;font-weight:630;letter-spacing:-.03em}
.site-ops h2 {font-size:19px}
.site-ops h3 {font-size:16px}
.identity {font-size:25px}
.identity i {width:15px;height:25px;border-radius:7px 3px;background:#245849;transform:skewX(-12deg);border-bottom:6px solid #ec8749}
.identity span {font-size:12px;font-weight:550;border:1px solid var(--line);border-radius:99px;padding:3px 10px}
.site-ops p,.site-ops small,.note,.site-ops time,.stamp,.row span,.answer>span {color:var(--muted)}
.site-ops p {margin:8px 0 12px;line-height:1.75}
.site-ops p:last-child {margin-bottom:0}
.note,.stamp,.site-ops time,.answer>span {font-size:13px}
.site-ops time {margin-right:10px}
.actions,.sample {border-top:1px solid var(--line);margin-top:16px;padding-top:16px}
.site-ops select,.site-select {max-width:100%;border:1px solid var(--line);border-radius:12px;color:var(--ink);background:var(--glass-control,var(--surface));font-size:13px;min-height:38px;padding:0 10px}
.site-ops select option,.site-select option {background:var(--surface)}
.site-ops a:not(.button),.inspect {color:var(--ink);text-decoration:underline;text-decoration-color:var(--line);text-underline-offset:4px}
.inspect,.row {border:0;background:transparent;font:inherit;cursor:pointer}
.site-ops summary {cursor:pointer;padding:6px 0;font-weight:560}
.site-ops details[open]>summary {margin-bottom:8px}
.extras[open] {flex-basis:100%}
.scroll {overflow-x:auto;margin:12px 0 8px}
.site-ops table {width:100%;border-collapse:collapse;white-space:nowrap;font-variant-numeric:tabular-nums;font-size:14px}
.site-ops :is(th,td) {text-align:right;padding:12px;border-bottom:1px solid var(--line)}
.site-ops :is(th,td):first-child {text-align:left;padding-left:0}
.site-ops th {color:var(--muted);font-weight:500;font-size:13px}
.site-ops small {font-size:12px;font-weight:450;margin-left:4px}
.plans {display:grid;gap:16px;grid-template-columns:repeat(auto-fit,minmax(min(100%,320px),1fr));margin-top:16px}
.plans article,.answer,.site-ops .progress,.pairs {padding:18px 20px;border-radius:16px;background:var(--glass-control,#8881)}
.pairs {margin-top:16px}
.pairs p {margin:3px 0}
.site-ops .pending {font-weight:520;color:var(--ink)}
.story-link {display:inline-block;margin-top:6px}
.sample {padding-top:0;margin:0}
.sample:first-of-type,.sample:nth-child(2) {margin-top:14px}
.row {padding:14px 0;width:100%;display:grid;gap:8px;grid-template-columns:1fr 1fr 1.6fr .68fr .95fr;align-items:center;text-align:left;color:inherit;font-size:13px}
.row span:last-child {text-align:right}
.row[aria-expanded=true] span,.row:hover span {color:var(--ink)}
.answer {margin:0 0 14px}
.refs {margin:0 0 14px}
.refs a {display:block;margin:4px 0 8px}
.answer pre {font:inherit;white-space:pre-wrap;overflow-wrap:anywhere;margin:0}
.site-ops .warning {color:var(--danger,#b85029);padding:9px 0;margin:0}
@media(max-width:900px){
  .site-ops :is(summary,select,button),.site-select {min-width:44px;min-height:44px}
  .site-ops a:not(.button) {display:inline-flex;align-items:center;min-height:44px;min-width:44px}
}
@media(max-width:850px){
  .row {grid-template-columns:1fr 1fr}
  .row span:nth-child(3) {grid-column:span 2}
  .row span:nth-child(2) {text-align:right}
  .site-ops :is(th,td) {padding:10px 8px}
}
</style>
