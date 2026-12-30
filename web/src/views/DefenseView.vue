<script setup>
import { computed, defineAsyncComponent, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { state, canOperate } from '@/store'
import { apiCall } from '@/api'
import { comparison, toolLabel, outcomes, score, useAutopilot } from '@/lib/useAutopilot'
import { displayTime } from '@/lib/format'
import Icon from '@/components/Icon.vue'
import BrandLogo from '@/components/BrandLogo.vue'
import LensMark from '@/components/LensMark.vue'
import StrategyResult from './StrategyResult.vue'
import DefenseCheck from './DefenseCheck.vue'

const route = useRoute()
const LineupView = defineAsyncComponent(() => import('./LineupView.vue'))
const lineup = computed(() => route.query.mode==='lineup')
const brand = state.brand
const { home, planId, plan, run, report, busy, working, loading, question, error,
  learning, canVerify, refresh, open, start, freeze } = useAutopilot()
const mismatch = computed(() => state.demo || !state.online || (route.query.brand && route.query.brand!==brand.name))
const sections = ['分析','决策','优化','验证','回退']
const step = ref(1), heading = ref(null), checking = ref(false)
const brief = ref(null), failure = ref(''), observations = ref([]), focus = ref(null)
const analyzed = computed(() => brief.value?.analysis)
const active = computed(() => observations.value.find(a => a.id===focus.value))
const rules = computed(() => report.value?.policy)
const draft = computed(() => report.value?.draft)
const selected = ref(0)
const filterBy = ref('')
const archive = ref(null)
const allScores = ref(false)
const visibleScores = computed(() => {
  const rows=rules.value?.candidates || []
  return allScores.value ? rows : rows.slice(0,4)
})
const previousChoice = computed(() => rules.value?.history?.at(-1))
const diagnosis = computed(() => rules.value?.diagnosis)
const bestByLayout = computed(() => {
  if (!diagnosis.value) return []
  const rows = new Map()
  for (const item of rules.value.candidates) {
    if (!rows.has(item.layout)) rows.set(item.layout, item)
  }
  return [...rows.values()]
})
const paper = computed(() => draft.value?.passages[selected.value])
const trial = computed(() => run.value?.parentId && report.value?.result ? comparison(run.value,report.value) : null)
const round = computed(() => learning.value?.rounds.find(r=>r.id===run.value?.id))
const startedHere = ref(new Set())
const waiting = computed(() => canVerify.value && run.value?.learning && !run.value.parentId && !run.value.retiredBy)
const locked = computed(() => !!run.value && run.value.digest===plan.value?.digest && run.value.learning && !!draft.value)
const disabled = computed(() => !!busy.value || checking.value)
const isArchive = computed(() => run.value?.parentId && !startedHere.value.has(run.value?.id))
const isHere = computed(() => run.value?.parentId && !isArchive.value)
const warning = ref('')
const modeName = a => ({'deepseek-web':'DeepSeek','qwen-native':'千问'})[a.platform] || a.model
const safeUrl = url => /^https?:\/\//i.test(url)
const stepsDone = computed(() => [!!brief.value, !!rules.value, !!draft.value, !!run.value?.parentId && !!run.value.finishedAt && !!run.value.independent && !!round.value, false])
const history = computed(() => (learning.value?.rounds || []).slice().reverse())
const filtered = computed(() => history.value.filter(x=>!filterBy.value || x.action===filterBy.value))
const totals = computed(() => {
  const rows = history.value
  const count = f => rows.filter(f).length
  return {
    gains:count(x=>x.action==='ACCEPT'),
    reverts:count(x=>x.action==='REVERT'),
    held:count(x=>x.action==='KEEP'),
    retrieved:count(x=>x.afterPosition<=plan.value?.k),
    brandA:count(x=>x.brandBefore), brandB:count(x=>x.brandAfter)
  }
})
const withdrawn = computed(() => run.value && home.value?.retired?.[run.value.draftHash])
const evidence = computed(() => {
  const a=report.value?.result?.after
  const hit=a?.hits?.find(h=>h.passage.key===report.value?.original?.[0]?.key)
  if(!hit?.passage?.indexText) return []
  return draft.value.facts.filter(f=>hit.passage.text.includes(f.excerpt))
})
const sample = computed(() => history.value.find(r=>r.action==='ACCEPT') || history.value[0])
const ready = computed(() => learning.value?.readyId)
const running = computed(() => run.value && !run.value.finishedAt)
const overview = computed(() => observations.value.filter(x=>x.brand).length)
let generation = 0
async function analyze() {
  const p=plan.value
  if (!p || mismatch.value) return
  const key=++generation
  brief.value=null
  failure.value=''
  observations.value=[]
  focus.value=null
  try {
    const query='?brandId='+brand.id+'&planId='+p.id
    const [data, monitor] = await Promise.all([
      apiCall('/api/strategy/agent/brief'+query+'&digest='+p.digest),
      apiCall('/api/strategy/monitor'+query)
    ])
    if (key!==generation || p.digest!==plan.value?.digest) return
    const checks=monitor.checks.filter(a=>data.observations.includes(a.id)).sort((a,b)=>a.id-b.id)
    if (data.digest!==p.digest || checks.length!==data.observations.length ||
        checks.filter(x=>x.product).length!==data.analysis.targetMentions) throw new Error('快照与监测回答不一致，已停止展示。')
    brief.value=data
    observations.value=checks
    focus.value=(checks.find(a=>a.product) || checks.find(a=>a.brand) || checks[0])?.id
  } catch(e) { if (key===generation) failure.value=e.message }
}
watch(()=>plan.value?.digest,analyze)
watch(()=>run.value?.id, () => {
  allScores.value=false
  if (run.value?.parentId) step.value=4
  else if (run.value) step.value=2
  else if (!working.value) step.value=1
})
watch(()=>draft.value, () => {
  const chunks=draft.value?.passages || []
  const key=report.value?.original?.[0]?.key
  const hit=report.value?.result?.after?.hits.find(h=>h.passage.key===key)?.passage
  const i=hit ? chunks.findIndex(p=>p.text===hit.text && p.indexText===hit.indexText) : -1
  selected.value=i>=0 ? i : chunks.some(p=>p.indexText) ? chunks.findIndex(p=>p.indexText)
    : Math.max(0,chunks.findIndex(p=>p.kind==='LOCAL' && !p.text.includes('抓取于') && p.text.length>220))
})
function go(n) {
  if(n<1 || n>5 || checking.value) return
  warning.value=''
  step.value=n
  nextTick(()=>{
    window.scrollTo({top:0,behavior:'instant'})
    heading.value?.focus({preventScroll:true})
  })
}
async function changePlan(id) {
  if (disabled.value) return
  planId.value=Number(id)
  await open(0)
  go(1)
}
async function decide() {
  if (disabled.value || !canOperate()) return
  go(2)
  await freeze()
}
async function verify() {
  if (disabled.value || !waiting.value || question.value.trim().length<4) return
  const id=await start(true,run.value)
  if (id) startedHere.value.add(id)
  if (id) go(4)
}
async function replay(id) {
  if (disabled.value || !id) return
  if (archive.value) archive.value.open=false
  await open(id)
  if(run.value?.id===id) go(4)
}
function keydown(e) {
  if (lineup.value || e.altKey || e.metaKey || e.ctrlKey || e.shiftKey || e.isComposing ||
      e.target.closest?.('input,textarea,select,button,summary,a,[contenteditable]') ||
      document.querySelector('.trial-sheet.presenting,.dialog-pane,.pick-anchor.active')) return
  if(e.key==='ArrowLeft') go(step.value-1)
  if(e.key==='ArrowRight') go(step.value+1)
}
const screen = ref(false)
function syncScreen(){ screen.value=!!document.fullscreenElement }
async function expand() {
  try {
    if(document.fullscreenElement) await document.exitFullscreen()
    else await document.documentElement.requestFullscreen()
  } catch { warning.value='浏览器未进入全屏，可按 F11 投屏。' }
}
onMounted(()=>{
  window.addEventListener('keydown',keydown)
  document.addEventListener('fullscreenchange',syncScreen)
})
onUnmounted(()=>{
  generation++
  window.removeEventListener('keydown',keydown)
  document.removeEventListener('fullscreenchange',syncScreen)
  if(screen.value && document.fullscreenElement) document.exitFullscreen().catch(()=>{})
})
</script>

<template>
  <LineupView v-if="lineup && !mismatch && plan" :key="brand.id+'-'+plan.id"
    :plan="plan" :brand="brand" :ready="ready" :screen="screen" @expand="expand"/>
  <div v-else class="defense">
    <header class="def-top">
      <RouterLink to="/home" aria-label="知域 GEO 首页"><LensMark/></RouterLink>
      <nav v-if="plan" aria-label="答辩步骤">
        <UiAction v-for="(label,i) in sections" :key="label" :aria-current="step===i+1?'step':undefined"
                :disabled="checking" @click="go(i+1)">
          <Icon v-if="stepsDone[i] && step!==i+1" name="check"/><span v-else>0{{i+1}}</span>{{label}}
        </UiAction>
      </nav>
      <strong v-else>现场答辩</strong>
      <div>
        <UiAction v-if="!mismatch" class="def-icon" :aria-label="screen?'退出全屏':'全屏演示'" @click="expand"><Icon name="expand"/></UiAction>
        <RouterLink class="def-icon" to="/autopilot" aria-label="返回自主优化"><Icon name="close"/></RouterLink>
      </div>
    </header>
    <div ref="heading" class="def-wrap" tabindex="-1">
      <section v-if="mismatch" class="def-panel" role="alert">当前账号未能打开指定的真实品牌工作台。<RouterLink to="/home">返回首页</RouterLink></section>
      <template v-else>
        <div class="def-context" v-show="step!==5">
          <div><BrandLogo :brand="brand"/><b>{{brand.name}}</b><span>Agent 现场答辩</span></div>
          <RouterLink v-if="plan" class="def-quiet" :to="{name:'defense',query:{brand:brand.name,plan:plan.id,mode:'lineup'}}">多型号自主选型 <Icon name="arrow"/></RouterLink>
          <WorkSelect v-if="plan" :model-value="planId" aria-label="主实验资料" class="def-picker" :disabled="disabled" @change="changePlan($event)">
            <WorkOption v-for="p in home.plans" :key="p.id" :value="p.id">{{p.vehicle}} · 快照 #{{p.study}}</WorkOption>
          </WorkSelect>
        </div>
        <div v-if="(error && !(step===4 && waiting)) || warning" role="alert" class="def-error">{{error || warning}}
          <UiAction v-if="error" class="def-quiet" @click="error='';refresh(run?.id || Number(route.query.run) || 0,true)">重新读取</UiAction>
        </div>
        <p v-if="!home && !error" class="def-live" role="status">核对登录状态与真实工作台资料…</p>
        <WorkspaceGuide v-else-if="home && !plan" title="还没有可演示的资料" icon="expand"
          hint="完成循证改写并冻结资料后，即可演示选题、决策、优化和验证过程。" to="/rewrite" action="前往循证改写" :steps="['整理证据','对照方案','现场验证']"/>
        <template v-if="plan">
          <p v-if="home.busy && !running && !working" role="status" class="def-live">工作台正在执行实验，请等待当前任务完成。</p>
          <section v-if="step===1" class="def-block">
            <template v-if="analyzed">
              <p class="def-meta">01　自主分析　/　历史联网样本</p>
              <h1>{{analyzed.observations}} 条回答中，{{analyzed.targetMentions}} 条提到 {{plan.vehicle}}</h1>
              <p class="def-intro">{{brief.main}}</p>
              <div class="def-grid">
                <article class="def-panel">
                  <h2>谁提到了目标型号？</h2>
                  <p>提及品牌 {{overview}} 次，提及目标型号 {{analyzed.targetMentions}} 次。</p>
                  <div class="def-samples">
                    <UiAction v-for="a in observations" :key="a.id" :aria-pressed="a.id===focus" @click="focus=a.id"
                            :class="{hit:a.product,other:a.brand && !a.product}" :aria-label="modeName(a)+' A'+a.id+(a.product?' 提及型号':a.brand?' 仅品牌':' 未提及')">
                      <b>A{{a.id}}</b><span>{{a.product?'型号':a.brand?'品牌':'—'}}</span>
                    </UiAction>
                  </div>
                  <template v-if="active">
                    <small>{{modeName(active)}} · A{{active.id}}　{{displayTime(active.at)}}　{{active.brand?(active.product?'提及目标':'提及品牌'):'未提及品牌'}}</small>
                    <p class="def-quote">{{active.line?.replace(/^#+\s*/, '').replaceAll('**','') || '未找到目标品牌的推荐行。'}}</p>
                  </template>
                  <small>按快照中的回答编号统计，含初筛。点击编号查看匹配原文。</small>
                </article>
                <article class="def-panel">
                  <h2>原文漏掉了哪些信息？</h2>
                  <p class="def-large">{{analyzed.missing.join('、') || '当前原文覆盖了已提取词项'}}</p>
                  <p>对照 {{analyzed.evidence.length}} 条来源摘录与原文，标记未直接出现的词项。</p>
                  <div v-for="r in analyzed.rivals.slice(0,3)" :key="r.name" class="def-rival">
                    <b>{{r.name}}</b><span>{{r.aspects.join('、') || '未发现共同词项'}}</span><b>{{r.mentions}} 次</b>
                  </div>
                  <small>竞品出现次数仅用于定位差异，产品信息仍须有原文支持。</small>
                </article>
              </div>
              <div class="def-line def-footer">
                <span>{{plan.corpus}} 条网页摘录　·　每组取前 {{plan.k}} 条　·　出题前确定方案</span>
                <UiAction v-if="ready && !run" variant="filled" class="def-primary" :disabled="disabled" @click="decide">打开冻结方案 <Icon name="lock"/></UiAction>
                <UiAction v-else variant="filled" class="def-primary" @click="go(2)">查看策略决策 <Icon name="arrow"/></UiAction>
              </div>
            </template>
            <p v-else-if="failure" class="def-error" role="alert">{{failure}} <UiAction class="def-quiet" @click="analyze">重新分析</UiAction></p>
            <p v-else role="status" class="def-live">正在比对历史回答、竞品词项和来源摘录…</p>
          </section>
          <section v-else-if="step===2 || (step===3 && !locked)" class="def-block">
            <p class="def-meta">02　自主决策　/　{{run?.id?'实验 #'+run.id:'先选策略，再接收新题'}}</p>
            <h1>{{rules?.tools.length?toolLabel(rules.tools):run?.action==='HOLD'?'本轮没有合格方案':'让 Agent 选择优化策略'}}</h1>
            <p class="def-intro" v-if="rules">{{rules.reason}}</p>
            <p class="def-intro" v-else>从结构化知识、语义覆盖、信源分析、官网内容和竞品分析中筛出有证据支持的选项。比较单项与组合，先排除干扰无关问题的候选。</p>
            <article v-if="!rules || working==='freeze'" class="def-panel">
              <h2>{{running ? run.status : ready?'已有方案等待新题':'根据已完成的盲测学习'}}</h2>
              <p>{{plan.vehicle}} · 已完成 {{history.length}} 轮独立盲测。可回查官网原文，离线时沿用快照。选稿不请求云端回答模型。</p>
              <p v-if="run?.reason">{{run.reason}}</p>
              <UiAction v-if="canOperate()" variant="filled" class="def-primary" :disabled="disabled" @click="decide">
                <Icon name="lock"/>{{disabled?'正在准备…':ready?'打开冻结方案':'比较策略并冻结'}}
              </UiAction>
              <p v-else>请使用运营账号启动新实验。可以在验证页查看历史记录。</p>
            </article>
            <template v-else>
              <div class="def-panel">
                <template v-if="diagnosis">
                  <div class="def-line">
                    <h2>从最近 {{diagnosis.window}} 道新题学到了什么？</h2>
                    <small>未入围 {{diagnosis.misses}}　缺同段证据 {{diagnosis.uncited}}　复核未过 {{diagnosis.failedAudit}}</small>
                  </div>
                  <div class="def-layouts" :class="{five:bestByLayout.length===5}" aria-label="不同检索方式的历史试排">
                    <div v-for="item in bestByLayout" :key="item.layout" :class="{preferred:item.layout===rules.layout}">
                      <b>{{item.layout}}</b><span>{{item.layout===rules.layout?'选用':item.blocked?'全部排除':'备选'}}</span>
                      <small v-if="item.blocked">{{item.blocked}}</small>
                      <small v-else>覆盖 {{Math.round(100*item.evidenceFit)}}%　综合 {{score(item.score)}}</small>
                    </div>
                  </div>
                  <p class="def-foot">覆盖率按历史题最相关的两条摘录计算。Agent 还会参考盲测反馈、检索位次和探索次数，按综合分选稿。</p>
                </template>
                <div class="def-line"><h2>候选方案　{{rules.candidates.length}} 组</h2><small>历史反馈 {{rules.samples}} 次　·　历史问题试排 {{rules.probes}} 道</small></div>
                <ol class="def-scores">
                  <li v-for="(c,index) in visibleScores" :key="[c.layout,...c.tools].join('-')" :class="{picked:!c.blocked && index===0}">
                    <span>{{toolLabel(c.tools)}}<small v-if="diagnosis">　{{c.layout}}</small></span>
                    <div aria-hidden="true"><i :style="{width:100*c.score+'%'}"/></div>
                    <b>{{score(c.score)}}</b>
                    <span>{{c.blocked || (index===0?'选用':'备选')}}</span>
                  </li>
                </ol>
                <div class="def-line compare-note">
                  <small v-if="previousChoice">上轮 #{{previousChoice.id}}　{{toolLabel(previousChoice.tools)}}　{{previousChoice.layout}}　·　{{outcomes[previousChoice.action]}}</small>
                  <UiAction v-if="rules.candidates.length>4" class="def-quiet" :aria-expanded="allScores"
                          @click="allScores=!allScores">{{allScores?'收起方案':'查看全部 '+rules.candidates.length+' 组'}}</UiAction>
                </div>
                <UiFold>
                  <template #title>展开评分依据与历史反馈</template>
                  <p>综合分 = 历史反馈 × 40% + 检索表现 × 40% + 证据覆盖 × 15% + 探索偏好 × 5%。先过滤不合格方案，再从可选项中选最高分。分数不代表提及率。</p>
                  <p v-if="diagnosis">历史反馈中，工具组合占 75%，检索方式占 25%。检索表现中，入围与位次占 75%，命中片段对每道历史题最相关两条摘录的覆盖占 25%。未入围或两组材料完全相同的题计零分。综合分中的 15% 另衡量整份草案对可用资料的覆盖。</p>
                  <p v-if="rules.history.length">同版本历史盲测　<span v-for="h in rules.history" :key="h.id">#{{h.id}} {{outcomes[h.action]}}（{{h.reward.toFixed(2)}}）　</span></p>
                  <p v-for="c in rules.candidates" :key="[c.layout,...c.tools].join('-')">{{toolLabel(c.tools)}}　{{c.layout}}　反馈 {{score(c.feedback)}}　检索 {{score(c.retrieval)}}　覆盖 {{score(c.coverage)}}　对照题第 {{c.control}} 位</p>
                </UiFold>
              </div>
              <div class="def-line def-footer">
                <span>{{run.reason || run.status}}</span>
                <UiAction v-if="locked" variant="filled" class="def-primary" @click="go(3)">对照知识改动 <Icon name="arrow"/></UiAction>
                <UiAction v-else variant="filled" class="def-primary" @click="go(5)">查看回退检查 <Icon name="arrow"/></UiAction>
              </div>
            </template>
          </section>

          <section v-else-if="step===3" class="def-block">
            <p class="def-meta">03　知识优化　/　草案 #{{run.parentId || run.id}}　·　{{run.draftHash?.slice(0,12)}}</p>
            <h1>同一份资料，怎样更容易被找到？</h1>
            <p class="def-intro">{{draft.explanation}}</p>
            <div class="def-grid">
              <article class="def-panel">
                <h2>原始资料</h2>
                <p v-for="p in report.original" :key="p.text" class="def-text">{{p.text}}</p>
                <div class="def-evidence">
                  <small>用于补充的官网或来源摘录</small>
                  <p v-for="f in draft.facts.slice(0,2)" :key="f.id"><b>{{f.id}}</b>　{{f.excerpt}}</p>
                  <template v-if="draft.facts.length>plan.facts">
                    <small>从同一官网快照补充 {{draft.facts.length-plan.facts}} 条</small>
                    <p v-for="f in draft.facts.slice(plan.facts,plan.facts+2)" :key="f.id"><b>{{f.id}}</b>　{{f.excerpt}}</p>
                  </template>
                </div>
              </article>
              <article class="def-panel def-accent">
                <div class="def-line">
                  <h2>优化草案</h2>
                  <WorkSelect v-model="selected" aria-label="草案片段" class="def-picker">
                    <WorkOption v-for="(p,i) in draft.passages" :value="i" :key="i">片段 {{i+1}} / {{draft.passages.length}}</WorkOption>
                  </WorkSelect>
                </div>
                <template v-if="paper?.indexText">
                  <small>检索时匹配　·　以下索引不会发送给回答模型</small>
                  <p class="def-index">{{paper.indexText.split('\n')[0]}}</p>
                  <UiFold><template #title>查看完整检索文本</template><p class="def-text">{{paper.indexText}}</p></UiFold>
                  <small>命中后提供　·　同一产品页的原文</small><br>
                </template>
                <b>{{paper?.title}}</b><p class="def-text">{{paper?.text}}</p>
              </article>
            </div>
            <UiFold class="def-sources">
              <template #title>核对 {{draft.facts.length}} 条证据与原始出处</template>
              <article v-for="f in draft.facts" :key="f.id">
                <b>{{f.id}}　{{f.title}}</b>　<a v-if="safeUrl(f.url)" :href="f.url" target="_blank" rel="noopener noreferrer">{{f.publisher}} ↗</a>
                <p>{{f.excerpt}}</p><small>抓取于 {{displayTime(f.fetchedAt)}}</small>
              </article>
            </UiFold>
            <div class="def-line def-footer">
              <span>片段共用一个检索名额。草案已锁定，新题不会参与改写。</span>
              <UiAction variant="filled" class="def-primary" @click="go(4)">{{run.parentId?'查看验证':'邀请老师出题'}} <Icon name="arrow"/></UiAction>
            </div>
          </section>

          <section v-else-if="step===4" class="def-block">
            <p class="def-meta">04　{{isArchive?'历史回放':isHere?'本次提交':'独立验证'}}　/　{{run?.parentId?'实验 #'+run.id:plan.vehicle}}　·　本机知识库与真实模型</p>
            <template v-if="run?.parentId && run.learning">
              <h1>{{running?'正在验证新题':outcomes[run.action] || run.status}}</h1>
              <p v-if="running" role="status" class="def-live">{{run.status}}　·　已发起 {{run.calls}} 次模型请求</p>
              <p v-if="!trial" class="def-intro">{{run.question}}</p>
              <p v-if="!trial && run.reason">{{run.reason}}</p>
              <p v-if="report?.similarity!=null" class="def-foot">最近历史题相似度 {{score(report.similarity)}}　·　判重阈值 0.95　·　复用冻结草案 #{{run.parentId}}　{{run.draftHash?.slice(0,12)}}</p>
              <p v-if="run.action==='ERROR'" class="def-error" role="alert">该轮未计入学习和盲测统计。{{trial?'下方是未通过完整核验的中间结果。':''}}</p>
              <p v-if="round && withdrawn && withdrawn!==run.id" class="def-foot">本题记录保留当时的判定。同一稿件后来在 #{{withdrawn}} 被撤回，已不再参与选稿。</p>
              <p v-if="round && run.action==='REVERT'" class="def-foot">右侧展示候选原始回答。该草案已回退，其中的提及和名次不计入确认增益。</p>
              <div v-if="trial" class="research strategy">
                <StrategyResult :key="run.id" :run="trial.trial" :plan="trial.plan" :action="outcomes[run.action]"
                                :brand-label="brand.name" :round="round"/>
              </div>
              <UiFold v-if="evidence.length" class="def-sources def-visible">
                <template #title>{{round?.layout || rules?.layout}} · 本题送入模型的 {{evidence.length}} 条官网原文</template>
                <p v-for="f in evidence" :key="f.id"><b>{{f.id}}</b>　{{f.excerpt}} <small v-if="report.result.audit?.refs?.includes(f.id)">· 复核涉及</small></p>
                <p v-if="report.result.audit && !report.result.audit.pass" class="def-risk">未能确认推荐依据　{{report.result.audit.reason}}</p>
              </UiFold>
              <UiFold v-if="report?.events?.length" class="def-sources">
                <template #title>执行时间线和版本指纹</template>
                <p v-for="e in report.events" :key="e.at">{{displayTime(e.at)}}　{{e.message}}</p>
                <p>资料 {{run.digest}}</p><p>草案 {{run.draftHash}}</p>
              </UiFold>
              <div class="def-line def-footer">
                <UiAction v-if="canOperate()" class="def-quiet" :disabled="disabled" @click="decide">{{ready?'返回待验草案':'学习反馈并冻结下一轮'}}</UiAction>
                <UiAction variant="filled" class="def-primary" :disabled="disabled" @click="go(5)">检查回退机制 <Icon name="arrow"/></UiAction>
              </div>
            </template>
            <template v-else-if="waiting">
              <h1>请老师出一道新题</h1>
              <p class="def-intro">用自己的话描述{{brand.industry?.split(/[·/|｜>]/).at(-1)?.trim() || '产品'}}的使用环境和选购要求，可以要求按顺序推荐并说明依据。请勿写目标品牌、型号或照抄历史问题。</p>
              <UiForm class="def-panel def-ask" @submit.prevent="verify">
                <label for="def-prompt"><Icon name="lock"/> 已冻结第 {{run.roundNo}} 轮草案 #{{run.id}}　{{run.draftHash.slice(0,12)}}</label>
                <UiField multiline id="def-prompt" v-model="question" :disabled="disabled" maxlength="500" rows="4"
                  placeholder="想买什么？在哪儿用？有哪些必须满足的条件？请给出选择并说明理由。"
                  @keydown.ctrl.enter.prevent="!$event.isComposing && verify()"></UiField>
                <div class="def-line">
                  <small>{{question.length}} / 500　·　最多 3 次 DeepSeek 请求　·　Ctrl + Enter</small>
                  <UiAction type="submit" variant="filled" class="def-primary" :disabled="disabled || question.trim().length<4">
                    {{working || loading?'正在提交…':'开始独立盲测'}}<Icon name="arrow"/>
                  </UiAction>
                </div>
              </UiForm>
              <p v-if="error" role="alert" class="def-error">{{error}}</p>
              <p class="def-foot">同题、同模型、同指令，每组取前 {{plan.k}} 条。资料相同只请求一次。结论只适用于这一题，不能推断公网排名。</p>
            </template>
            <div v-else class="def-panel">
              <h1>{{ready?'已有冻结方案，等待新题':'先锁定方案，再接收新问题'}}</h1>
              <p>请从决策页开始，或选择历史实验。未通过检查的候选不能用于盲测。</p>
              <UiAction v-if="ready && canOperate()" variant="filled" class="def-primary" :disabled="disabled" @click="decide">打开冻结方案 <Icon name="lock"/></UiAction>
              <UiAction v-else variant="filled" class="def-primary" @click="go(2)">前往策略决策 <Icon name="arrow"/></UiAction>
            </div>
          </section>

          <DefenseCheck v-show="step===5" v-model:checking="checking" :home="home" :busy="!!busy" :current="plan"/>
          <div v-if="step===5" class="def-line def-footer">
            <span>本机验证与公网复测分开统计。回退检查不写入盲测记录。</span>
            <UiAction variant="filled" class="def-primary" @click="go(1)" :disabled="checking">回到分析</UiAction>
          </div>

          <UiFold v-if="history.length && [2,4].includes(step)" ref="archive" class="def-sources def-archive">
            <template #title>同一资料版本的 {{history.length}} 道独立题　·　增益 {{totals.gains}}　持平 {{totals.held}}　回退 {{totals.reverts}}</template>
            <div class="def-line">
              <small>候选进入前 {{plan.k}} 共 {{totals.retrieved}} 次。品牌原始提及 {{totals.brandA}} → {{totals.brandB}} 次，包含未采纳的回答。仅限本机。</small>
              <WorkSelect v-model="filterBy" aria-label="筛选盲测结论" class="def-picker">
                <WorkOption value="">全部判定</WorkOption><WorkOption value="ACCEPT">确认增益</WorkOption><WorkOption value="KEEP">未确认增益</WorkOption><WorkOption value="REVERT">已回退</WorkOption>
              </WorkSelect>
            </div>
            <div class="def-records">
              <UiAction v-for="r in filtered" :key="r.id" :disabled="disabled" @click="replay(r.id)">
                <b>#{{r.id}}</b><span>{{r.question}}</span>
                <small>{{r.layout}} · 检索 {{r.beforePosition}} → {{r.afterPosition}}</small>
                <span>{{r.action==='ACCEPT'?'当轮增益':r.action==='REVERT'?'已回退':'未确认增益'}}</span>
              </UiAction>
              <p v-if="!filtered.length" class="def-foot">暂无这一类盲测。</p>
            </div>
          </UiFold>
          <footer class="def-history">
            <div>
              <UiAction v-if="step>1" class="def-quiet" :disabled="checking" @click="go(step-1)">← 上一步</UiAction>
              <small>方案 {{plan.digest.slice(0,10)}}　·　{{plan.vehicle}}</small>
            </div>
            <div v-if="history.length">
              <WorkSelect class="def-picker" :disabled="disabled" aria-label="历史盲测" :model-value="round?.id || 0" @change="replay(Number($event))">
                <WorkOption :value="0" disabled>历史盲测 · {{history.length}} 轮</WorkOption>
                <WorkOption v-for="r in history" :value="r.id" :key="r.id">#{{r.id}}　{{outcomes[r.action]}}</WorkOption>
              </WorkSelect>
              <UiAction v-if="sample && !round" class="def-quiet" :disabled="disabled" @click="replay(sample.id)">回放 #{{sample.id}} · {{outcomes[sample.action]}}</UiAction>
            </div>
          </footer>
        </template>
      </template>
    </div>
  </div>
</template>
<style src="./research.css"></style>
<style src="./defense.css"></style>
