<script setup>
import ExperimentGuide from '@/components/ExperimentGuide.vue'
import { confirmAction } from '@/lib/confirm'
import { computed, ref, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiCall } from '@/api'
import { canOperate, state } from '@/store'
import { displayTime } from '@/lib/format'
import PageHeading from '@/components/PageHeading.vue'
import Icon from '@/components/Icon.vue'

const route=useRoute(), router=useRouter(), brandId=state.brand.id
const pages=ref([]), questions=ref([]), history=ref([])
const pid=ref(Number(route.query.page) || null), qid=ref(Number(route.query.question) || null)
const control=ref(null), k=ref(4), revisions=ref(3), focus=ref(Number(route.query.study)||null)
const loading=ref(true), pending=ref(false), error=ref(''), stopping=ref(false), expanded=ref(0)
const related=computed(()=>{
  const root=current.value?.repeatOf || current.value?.id
  return history.value.filter(s=>s.snapshot && s.status==='已完成' && (s.id===root||s.repeatOf===root))
    .map(s=>({id:s.id, result:JSON.parse(s.snapshot)})).reverse()
})
const current=computed(()=>history.value.find(r=>r.id===focus.value))
const data=computed(()=>current.value?.snapshot ? JSON.parse(current.value.snapshot) : null)
const active=computed(()=>history.value.find(r=>!r.finishedAt))
const maxCalls=computed(()=> (control.value ? 2 : 1) * (2 + revisions.value) + 4 * revisions.value)
const position=arm=>!arm?.mentioned?'未提及':arm.rank?'第 '+arm.rank+' 位':'提及未列位次'
const article=m=>m.answer.citedTarget?'已标注':m.position?'未标注':'未入选'
const display=computed(()=>data.value?.rounds.find(r=>r.version===expanded.value))
const shown=computed(()=>!display.value?[]:[
  ['主问题', display.value.main, data.value.base], ['对照题',display.value.control,data.value.controlBase]
].filter(row=>row[1]))
let disposed=false, timer, seq=0
function choose(id) { focus.value=id;expanded.value=data.value?.rounds.at(-1)?.version || 0 }
async function list() {
  clearTimeout(timer)
  const request=++seq
  try {
    const result=await apiCall('/api/optimization?brandId='+brandId)
    if(disposed || request!==seq)return
    const length=data.value?.rounds.length
    history.value=result.studies
    if(!current.value) choose(history.value[0]?.id)
    if(data.value?.rounds.length!==length) expanded.value=data.value?.rounds.at(-1)?.version || 0
  } catch(e) {error.value=e.message}
  if (!disposed && active.value && request===seq) timer=setTimeout(list,1700)
}
async function refresh() {
  error.value=''
  if (pages.value.length) return list()
  loading.value=true
  try {
    const [lab,plan]=await Promise.all([apiCall('/api/lab?brandId='+brandId),apiCall('/api/optimization/plan?brandId='+brandId)])
    pages.value=lab.pages
    questions.value=lab.questions
    const pick=plan.options.find(o=>o.publicationId && (!pid.value || pid.value===o.publicationId))
    qid.value ||= pick?.questionId || questions.value[0]?.id
    pid.value ||= pick?.publicationId || pages.value[0]?.id
    await list()
  } catch(e) {error.value=e.message}
  finally {loading.value=false}
}
onMounted(refresh)
onUnmounted(()=>{disposed=true;clearTimeout(timer)})
async function run() {
  if(!await confirmAction('确认开始多轮优化？', '将按原稿和最多 '+revisions.value+' 个私有版本检索并调用 DeepSeek，最多 '+maxCalls.value+' 次付费请求。不会修改或发布文章。继续？', '开始优化'))return
  pending.value=true; error.value=''; stopping.value=false
  try {
    const r=await apiCall('/api/optimization',{method:'POST',body:JSON.stringify({
      brandId,publicationId:pid.value,questionId:qid.value,controlId:control.value,topK:k.value,revisions:revisions.value
    })})
    focus.value=r.id;expanded.value=0
  }catch(e){error.value=e.message}
  finally{await list();pending.value=false}
}
async function repeat() {
  const limit=(data.value.rounds.length+1)*(data.value.control?2:1)
  if(!await confirmAction('确认独立复测？', '将固定原有片段、别名和文章版本，独立复测所有版本及无稿基线。最多 '+limit+' 次付费请求。继续？', '开始复测'))return
  pending.value=true; error.value=''; stopping.value=false
  try {
    const out=await apiCall('/api/optimization/'+current.value.id+'/repeat?brandId='+brandId,{method:'POST'})
    focus.value=out.id;expanded.value=0
  }catch(e){error.value=e.message}
  finally{await list();pending.value=false}
}
async function stop() {
  if(!await confirmAction('停止多轮优化？', '不再启动新请求，已发出的模型调用仍可能计费。确认停止？', '停止优化', true))return
  try {
    await apiCall('/api/optimization/'+active.value.id+'/stop?brandId='+brandId,{method:'POST'})
    stopping.value=true
  }catch(e){error.value=e.message}
}
const showGuide=computed(()=>!loading.value && !error.value && !pages.value.length && !active.value)
</script>
<template>
  <PageHeading v-if="!showGuide || history.length" title="多轮优化" desc="让 Agent 根据检索与引用反馈选择下一版首段。所有版本仅用于本机实验。">
    <UiAction class="button" :disabled="pending || loading" @click="refresh"><Icon name="refresh"/>刷新</UiAction>
    <UiAction v-if="current?.finishedAt" class="button primary" @click="router.push('/agent?study='+current.id)">交给 Agent 复盘</UiAction>
  </PageHeading>
  <div class="research">
    <section v-if="loading" class="paper" role="status">正在读取本机文章与优化记录…</section>
    <ExperimentGuide v-else-if="showGuide"
      title="多轮优化需要一篇本机文章" hint="准备一篇至少有两段正文的稿件，审核并发布到本机后，逐轮比较首段的优化效果。" action="查看稿件" to="/writing" :refresh="!history.length ? refresh : undefined"
      :article="{label:'至少两段正文的本机文章', detail:'固定文章，每轮调整一个段落的位置。'}" :current="state.documents.length ? 1 : 0"
      flow="多轮优化流程" :steps="['准备稿件','审核并发布到本机','选择监测问题','逐轮比较表现']"
      :empty-history="!history.length ? '暂无多轮优化记录' : undefined" history-hint="开始优化后，可在这里比较各版本的检索和引用结果。"/>
    <section v-else-if="pages.length || active" class="paper">
      <UiFold class="config" :open="!history.length || !!route.query.page || !!route.query.question">
        <template #title>新建优化实验　<small>原稿与最多 {{ revisions }} 个私有版本 · 最多 {{maxCalls}} 次付费调用</small></template>
        <div class="setup">
          <label>目标文章<WorkSelect searchable class="field-select" v-model="pid"><WorkOption v-for="p in pages" :key="p.id" :value="p.id" :label="'P'+p.id+' '+p.title">P{{p.id}}　{{p.title}}</WorkOption></WorkSelect></label>
          <label>检索篇数<WorkSelect class="field-select" v-model="k"><WorkOption v-for="n in 8" :key="n" :value="n">Top {{n}}</WorkOption></WorkSelect></label>
          <label>主问题<WorkSelect searchable class="field-select" v-model="qid" @change="control===qid && (control=null)"><WorkOption v-for="q in questions" :key="q.id" :value="q.id" :label="'Q'+q.id+' '+q.text">Q{{q.id}}　{{q.text}}</WorkOption></WorkSelect></label>
          <label>调整上限<WorkSelect class="field-select" v-model="revisions"><WorkOption v-for="n in 3" :key="n" :value="n">{{n}} 轮</WorkOption></WorkSelect></label>
          <label>对照题 · 建议选择不同需求的题目<WorkSelect searchable class="field-select" v-model="control" nullable><WorkOption value="__none__">不设置对照题</WorkOption><WorkOption v-for="q in questions.filter(t=>t.id!==qid)" :key="q.id" :value="q.id" :label="'Q'+q.id+' '+q.text">Q{{q.id}}　{{q.text}}</WorkOption></WorkSelect></label>
          <UiAction v-if="canOperate()" class="button primary" :disabled="!!active || pending || !qid || !pid" @click="run">开始优化</UiAction>
        </div>
        <p class="muted-text">固定问题、模型、提示词与基础资料。每轮只把一个原有段落移至开头，输入相同时复用回答。结果不计入公网监测。</p>
      </UiFold>
      <div class="notice lineup" v-if="active" role="status">
        <strong>实验 #{{active.id}}　{{active.status}} · 已发起 {{active.modelCalls}} 次调用</strong>
        <UiAction v-if="canOperate()" class="button small" :disabled="stopping" @click="stop">{{stopping?'正在停止':'停止实验'}}</UiAction>
      </div>
    </section>
    <p class="warn" role="alert" v-if="error">{{error}}</p>
    <section v-if="current" class="paper">
      <div class="lineup"><h3>版本对照 · {{current.status}}</h3>
        <WorkSelect class="field-select picker" aria-label="实验记录" :model-value="focus" @change="choose(Number($event))">
          <WorkOption v-for="s in history" :key="s.id" :value="s.id">#{{s.id}}　Q{{s.questionId}} × P{{s.publicationId}}　{{displayTime(s.startedAt)}}</WorkOption>
        </WorkSelect>
      </div>
      <p v-if="current.stopReason" class="notice" :class="{warn:current.status==='未完成'}">{{current.stopReason}}　·　实际发起 {{current.modelCalls}} 次模型调用</p>
      <template v-if="data">
        <div class="lineup" v-if="current.status==='已完成' && data.rounds.length>1" style="margin-top:14px">
          <b>{{current.repeatOf ? '独立复测 · 原实验 #'+current.repeatOf : '首轮探索 · 固定检索输入后可复测'}}</b>
          <UiAction v-if="canOperate()" class="button small" :disabled="!!active || pending" @click="repeat">固定版本复测</UiAction>
        </div>
        <p class="headline"><small>Q{{data.main.id}}</small>　{{data.main.text}}</p>
        <p v-if="data.control"><b>对照 Q{{data.control.id}}</b>　{{data.control.text}}</p>
        <p class="muted-text">{{data.target}} · {{data.title}}　/　{{current.model}} · Top {{current.topK}}　/　{{data.embedding}}</p>
        <div class="table-wrap">
          <UiTable>
            <thead><tr><th>版本</th><th>文章检索</th><th>余弦相似度</th><th>文章标注</th><th>品牌推荐</th><th v-if="data.control">对照题文章</th></tr></thead>
            <tbody>
              <tr><td>无稿基线</td><td>排除目标文</td><td>—</td><td>—</td><td>{{position(data.base)}}</td><td v-if="data.control">排除目标文</td></tr>
              <tr v-for="r in data.rounds" :key="r.version" :class="{selected:expanded===r.version}">
                <td><UiAction class="table-action" :aria-pressed="expanded===r.version" @click="expanded=r.version">V{{r.version}} · {{r.action}}</UiAction></td>
                <td>{{r.main.position?'第 '+r.main.position+' 篇':'未入选'}}</td>
                <td>{{r.main.similarity.toFixed(4)}}</td><td>{{article(r.main)}}</td>
                <td>{{position(r.main.answer)}}{{r.main.reused?' · 复用':''}}</td>
                <td v-if="r.control">{{article(r.control)}}</td>
              </tr>
            </tbody>
          </UiTable>
        </div>
        <UiFold>
          <template #title>如何判定达标与停止优化</template>
          <p>目标文章有有效标注，品牌进入前三、优于原稿且不低于无稿基线。设置对照题后，还要求文章未入选对照题。</p>
          <p>首次达标会独立复测无稿基线、原稿和该版本。连续两次达标、达到轮数上限或 Agent 判断不宜再调整时停止。</p>
        </UiFold>
        <section v-if="related.length>1" class="review">
          <h3>同版本复测记录</h3>
          <p class="muted-text">每组重新生成回答，各列显示品牌推荐位次。版本点击后可核对该次原文。</p>
          <div class="table-wrap"><UiTable>
            <thead><tr><th>实验</th><th>无稿基线</th><th v-for="r in data.rounds" :key="r.version">V{{r.version}}</th></tr></thead>
            <tbody><tr v-for="item in related" :key="item.id" :class="{selected:item.id===current.id}">
              <td>#{{item.id}}</td><td>{{position(item.result.base)}}</td>
              <td v-for="r in item.result.rounds" :key="r.version"><UiAction class="table-action" @click="choose(item.id);expanded=r.version">{{position(r.main.answer)}}</UiAction></td>
            </tr></tbody>
          </UiTable></div>
        </section>
        <section v-if="display" class="review">
          <div class="lineup"><h3>V{{display.version}} · {{display.action}}</h3><small>段落顺序　{{display.order.join(' → ')}}</small></div>
          <p><b>实测反馈　</b>{{display.conclusion}}</p>
          <p class="muted-text">程序核对　{{display.main.answer.rank && display.main.answer.rank <= 3 ? '进入前三' : display.main.answer.rank ? '未进前三' : '无明确推荐位次'}} · 选择假设仅用于解释实验意图，实际排名以原文和上表为准。</p>
          <UiFold><template #title>查看本轮决策原文</template><p>{{display.reason}}</p></UiFold>
          <UiFold v-if="display.verification">
            <template #title>独立复核 · {{display.verification.passed?'两次均达到目标':'未能重复首次结果'}}</template>
            <UiFold v-for="[key,label] in [['base','无稿'],['original','原稿'],['variant','本版']]" :key="key">
              <template #title>{{label}} · {{position(display.verification[key])}}</template>
              <div class="answer">{{display.verification[key].answer}}</div>
            </UiFold>
          </UiFold>
          <UiFold><template #title>本轮正文 · {{display.version ? '私有实验稿' : '已发布原稿'}}</template><div class="answer">{{display.body}}</div></UiFold>
          <div v-for="[label,m,baseline] in shown" :key="label">
            <UiFold><template #title>{{label}} · {{position(baseline)}} → {{position(m.answer)}}　{{m.reused?'复用相同输入的回答':'独立模型调用'}}</template>
              <div class="pair">
                <div v-for="(a,i) in [baseline,m.answer]" :key="i">
                  <h4>{{i?'本轮回答':'无稿基线'}}　{{a.cited.join(' · ') || '无编号引用'}}</h4>
                  <p v-if="a.invalid.length" class="warn">无效编号 {{a.invalid.join('、')}}</p>
                  <div class="answer">{{a.answer.replaceAll('**','')}}</div>
                  <UiFold v-for="h in a.hits" :key="h.passage.key"><template #title>{{h.passage.key}}　{{h.score.toFixed(3)}}　{{h.passage.title}}</template>{{h.passage.text}}</UiFold>
                </div>
              </div>
            </UiFold>
          </div>
        </section>
        <UiFold><template #title>冻结的提问规则与品牌别名</template><div class="answer">{{data.instruction}}</div>{{data.aliases.join(' · ')}}</UiFold>
      </template>
    </section>
  </div>
</template>
<style src="./research.css"></style>
<style scoped>
.research .config{border:0;margin:0}
.config>.fold-title{font-size:15px;font-weight:600;padding:0}
.config small{font-weight:400}
.setup{display:grid;grid-template-columns:minmax(0,1fr) 140px;gap:12px;align-items:end;margin-top:14px}
label{font-size:13px;color:var(--muted);min-width:0}
.work-select.field-select{display:block;width:100%;max-width:100%;margin-top:5px;text-overflow:ellipsis}
.work-select.picker{width:auto;max-width:100%}
.headline{font-size:17px;font-weight:600;line-height:1.55;margin:15px 0 4px}
.review{margin:20px 0 12px;padding-top:16px;border-top:1px solid var(--line)}
tr.selected td{background:var(--selected)}
tr.selected td:first-child{box-shadow:inset 3px 0 var(--accent)}
tr.selected td:first-child,tr.selected .table-action[aria-pressed=true]{font-weight:600}
tr.selected .table-action[aria-pressed=true]{text-decoration:underline;text-underline-offset:4px}
.pair{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:14px;margin-bottom:14px}
.pair>div{
  min-width:0;padding:16px;border-radius:16px;border:1px solid var(--glass-stroke);
  background:var(--glass-panel);box-shadow:var(--glass-shadow)
}
.pair>div:last-child{background:var(--glass-raised)}
.pair h4{margin-top:0}
.table-wrap{overflow-x:auto;border-radius:16px;background:var(--glass-panel);box-shadow:var(--glass-highlight);border:1px solid var(--glass-stroke)}
.table-wrap .table-action{padding:5px 10px;border-radius:var(--pill);background:var(--glass-control);box-shadow:var(--glass-highlight)}
.table-wrap .table-action:hover{background:var(--glass-hover)}
table{width:100%;border-collapse:collapse;text-align:left;font-variant-numeric:tabular-nums}
td,th{white-space:nowrap;padding:12px;border-bottom:1px solid var(--line)}
.table-wrap table th{font-size:12px;color:var(--muted);background:var(--glass-control);font-weight:550}
th:first-child{border-radius:var(--radius-sm) 0 0 var(--radius-sm)}
th:last-child{border-radius:0 var(--radius-sm) var(--radius-sm) 0}
@media(max-width:900px){.pair{grid-template-columns:minmax(0,1fr)}}
@media(max-width:640px){.setup{grid-template-columns:minmax(0,1fr)}.config small{display:block;margin-top:4px}.headline{font-size:16px}}
</style>
