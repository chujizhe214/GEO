<script setup>
import { DialogRoot, DialogPortal, DialogOverlay, DialogContent, DialogTitle, DialogClose, DialogTrigger } from 'reka-ui'
import { confirmAction } from '@/lib/confirm'
import { computed, ref, onMounted, onUnmounted, nextTick } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { apiCall } from '@/api'
import { canOperate, canEdit, openBrand, state } from '@/store'
import { displayTime } from '@/lib/format'
import Icon from '@/components/Icon.vue'
import ExperimentGuide from '@/components/ExperimentGuide.vue'

const router=useRouter(), route=useRoute(), brandId=state.brand.id
const pid=ref(null),qid=ref(null),control=ref(null),vehicle=ref(''),versions=ref(1),topK=ref(5)
const pages=ref([]), questions=ref([]), studies=ref([])
const focus=ref(Number(route.query.study)), version=ref(0), trialIndex=ref(0)
const error=ref(''), busy=ref(false), stopping=ref(false)
const current=computed(()=>studies.value.find(s=>s.id===focus.value))
const active=computed(()=>studies.value.find(s=>!s.finishedAt))
const data=computed(()=>current.value?.snapshot && JSON.parse(current.value.snapshot))
const doc=computed(()=>data.value?.drafts?.[version.value])
const diff=computed(()=>data.value?.changes?.find(c=>c.version===version.value))
const brief=computed(()=>data.value?.briefs?.find(b=>b.version===version.value))
const trial=computed(()=>data.value?.trials?.[trialIndex.value])
const results=computed(()=>[
  {title:'主问题与两道变式',items:data.value?.metrics},
  {title:'补充场景题',items:data.value?.scenarioMetrics}
].filter(g=>g.items?.length))
const scenes=computed(()=>vehicle.value==='YU7' && /SUV/i.test(main.value) && /二十五万|25万/.test(main.value))
const options=ref([]), loading=ref(true)
const sampled=computed(()=>options.value.filter(option=>option.samples.length).length)
const needsSamples=computed(()=>questions.value.length<2 || !sampled.value)
const needsSource=computed(()=>!pages.value.length && !state.brand.website)
const showGuide=computed(()=>canOperate() && !loading.value && !active.value && !error.value && (needsSamples.value || needsSource.value))
const desktop = window.matchMedia('(min-width: 1280px)')
const headerActions = ref(desktop.matches)
function positionActions(){ headerActions.value = desktop.matches }
desktop.addEventListener('change', positionActions)
onUnmounted(()=>desktop.removeEventListener('change',positionActions))

const historyOpen = ref(false)
const reportHeading = ref(null)
async function viewRecord(id) {
  select(id)
  historyOpen.value = false
  await nextTick()
  reportHeading.value?.scrollIntoView({ block:'start' })
}
const prerequisites = computed(() => {
  const count = questions.value.length
  const answered = sampled.value
  return [
    {label:'不同场景两个问题', ready:count>=2, detail:'当前已有 '+count+' 条监测问题', status:count>=2 ? '已就绪 / '+count+' 条' : '未满足 · 阻塞'},
    {label:'主问题有真实样本', ready:answered>0, detail:'当前 '+answered+' 条有回答'+(answered ? '' : '，需先在中立监测采集真实回答'), status:count>=2 && !answered ? '未满足 · 阻塞' : undefined},
    {label:'官网或本机已发布原稿', ready:false, detail:needsSource.value ? '待发布原稿或配置品牌官网' : '待关联原稿'}
  ]
})
const guide = computed(() => {
  if (questions.value.length < 2) return { title:'需要两个不同场景的问题', hint:'请在中立监测中添加问题，用于同题复测和场景对照。', action:'配置问题' }
  if (needsSamples.value) return { title:'当前暂不可开始循证改写：缺少模型真实回答依据', hint:'无原始证据不能开始改写。请先采集主问题的真实模型回答样本，再基于事实依据开展内容改写。', action:'前往中立监测采集' }
  return { title:'还没有可用的原稿', hint:'请先配置品牌官网，或在循证写作中审核并发布原稿。', action:'查看稿件' }
})
const activeOption=computed(()=>options.value.find(o=>o.questionId===qid.value))
const minCoverage=computed(()=>options.value.filter(o=>o.samples.length && !o.samples.some(x=>x.mentioned)))
const canStart=computed(()=>!busy.value && !active.value && control.value && qid.value && activeOption.value?.samples.length && (state.brand.website || vehicle.value))
const main=computed(()=>questions.value.find(q=>q.id===qid.value)?.text || '')
const limit=computed(()=>24+versions.value*5+(scenes.value?12:0))
const name=v=>v===-1?'无稿':v===0?'原稿':'V'+v
const pct=(n,d)=>n+'/'+d+' · '+(100*n/d).toFixed(0)+'%'
const rank=a=>!a.mentioned?'未提及':a.rank?'第 '+a.rank+' 位':'提及未列位'
const article=s=>s.version===-1?'排除':s.position?'第 '+s.position+' 篇':'未入选'
const source=id=>data.value?.dossier.sources.find(s=>s.id===id)
const quotes=computed(()=>data.value?.dossier?.excerpts.filter(q=>doc.value?.refs.includes(q.id)) || [])
const coverage=computed(()=>data.value?.gaps.filter(g=>quotes.value.some(q=>q.terms.includes(g))) || [])
const comparable=computed(()=>{
  if (!data.value?.metrics.length) return []
  const a=current.value, root=data.value
  return studies.value.filter(s=>s.status==='已完成' && s.topK===a.topK && s.model===a.model && s.publicationId===a.publicationId
    && s.questionId===a.questionId && s.vehicle===a.vehicle).map(s=>({s,d:JSON.parse(s.snapshot)}))
    .filter(({d})=>d.main===root.main && d.instruction===root.instruction && d.drafts[0].body===root.drafts[0].body
      && d.drafts[0].title===root.drafts[0].title && ['corpus','aliases','heldout'].every(k=>JSON.stringify(d[k])===JSON.stringify(root[k])))
    .reverse()
})
const evidenceUse=computed(()=>{
  const log=data.value
  const final=log?.drafts[current.value?.versions]
  if(!final || !log?.metrics.length) return []
  const trials=log.trials.filter(t=>t.repeat && t.kind!=='对照题' && !t.kind.startsWith('场景') && t.scores.length===3)
  const values=text=>new Set((text || '').replace(/\s/g,'').match(/\d+(?:\.\d+)?(?:mm|km|L|V|处|W|mAh|Hz|倍|万|亿|元)/g) || [])
  const all=values(final.body)
  return log.dossier.excerpts.filter(q=>q.source==='D1' && final.refs.includes(q.id)).map(q=>{
    const specs=[...values(q.excerpt)].filter(v=>all.has(v))
    const counts=log.metrics.map(m=>trials.filter(t=>{
      const candidate=values(t.scores.find(s=>s.version===m.version)?.rankLine)
      return specs.some(v=>candidate.has(v))
    }).length)
    return {key:q.id,specs,counts}
  }).filter(x=>x.specs.length)
})
const compare=(rows,last)=> {
  const pairs=data.value.trials.filter(t=>t.repeat && t.kind!=='对照题' && t.kind.startsWith('场景')===rows && t.scores.length===3)
  const count={up:0,flat:0,down:0,identical:0}
  for (const pair of pairs) {
    const [base,,final]=pair.scores
    const delta=(base.answer.rank || Infinity)-(final.answer.rank || Infinity)
    if(delta>0) count.up++
    else if(delta<0) count.down++
    else count.flat++
    if(!final.position) count.identical++
  }
  return name(last)+' 对无稿 · 位次上升 '+count.up+' 次，持平 '+count.flat+' 次，下降 '+count.down+' 次。'+(count.identical?'其中 '+count.identical+' 次改稿未入选，输入相同。':'')
}
let timer, disposed=false, seq=0
function select(id) {
  focus.value=id
  version.value=current.value?.articleVersion || data.value?.drafts.length-1 || 0
  trialIndex.value=0
}
async function list(){
  clearTimeout(timer)
  const mark=++seq
  try {
    const res=await apiCall('/api/rewrite?brandId='+brandId)
    if (disposed || mark!==seq) return
    const size=data.value?.drafts.length
    studies.value=res.studies
    if (!current.value) select(studies.value[0]?.id)
    else if (data.value.drafts.length!==size) version.value=data.value.drafts.length-1
  } catch (e) {error.value=e.message}
  if(!disposed && mark===seq && active.value) timer=setTimeout(list,2200)
}
function choosePage(){
  const page=pages.value.find(p=>p.id===pid.value)
  vehicle.value=state.brand.name==='小米汽车' && page ? ((page.title+page.body).match(/YU7|SU7/i)?.[0]?.toUpperCase() || '') : '' 
}
function pickControl(){
  const rest=questions.value.filter(q=>q.id!==qid.value)
  const grams=s=>new Set(Array.from(s.slice(1),(_,i)=>s.slice(i,i+2)))
  const target=grams(main.value)
  const overlap=q=>[...grams(q.text)].filter(g=>target.has(g)).length/(target.size+grams(q.text).size || 1)
  control.value=rest.sort((a,b)=>overlap(a)-overlap(b))[0]?.id
}
async function prepare(){
  error.value='';busy.value=true
  try{
    const p=await apiCall('/api/strategy/prepare?brandId='+brandId+'&studyId='+current.value.id,{method:'POST'})
    await router.push({name:'autopilot',query:{plan:p.id}})
  }catch(e){error.value=e.message}finally{busy.value=false}
}
async function refresh() {
  error.value=''
  if (!loading.value && !needsSamples.value && !needsSource.value) return list()
  loading.value=true
  await list()
  try {
    const [lab,plan]=await Promise.all([apiCall('/api/lab?brandId='+brandId),apiCall('/api/optimization/plan?brandId='+brandId)])
    pages.value=lab.pages
    questions.value=lab.questions
    options.value=plan.options
    const choice=plan.options.find(o=>o.publicationId)
    pid.value=state.brand.website ? null : choice?.publicationId || pages.value[0]?.id || null
    qid.value=options.value.find(o=>o.questionId===Number(route.query.question))?.questionId ||
      (pid.value ? choice?.questionId : minCoverage.value[0]?.questionId) || options.value[0]?.questionId || questions.value[0]?.id
    choosePage()
    pickControl()
  } catch(e) {error.value=e.message}
  finally {loading.value=false}
}
onMounted(refresh)
onUnmounted(()=>{disposed=true;clearTimeout(timer)})
async function run(){
  if(!await confirmAction('确认开始循证改写？', '将从真实回答提取关键词，联网检索并改写 '+versions.value+' 轮。最多发起 '+limit.value+' 次付费模型请求，稿件仅在本机实验。继续？', '开始改写')) return
  error.value='';busy.value=true;stopping.value=false
  try {
    const res=await apiCall('/api/rewrite',{method:'POST',body:JSON.stringify({brandId,publicationId:pid.value,
      questionId:qid.value,controlId:control.value,vehicle:vehicle.value,versions:versions.value,topK:topK.value})})
    focus.value=res.id;trialIndex.value=0
  } catch(e){error.value=e.message}
  finally {await list();busy.value=false}
}
async function stop(){
  if(!await confirmAction('停止改写？', '停止后保留已完成的结果。已经发出的请求仍可能计费。继续？', '停止改写', true))return
  try {
    await apiCall('/api/rewrite/'+active.value.id+'/stop?brandId='+brandId,{method:'POST'})
    stopping.value=true
  } catch(e){error.value=e.message}
}
async function save(){
  const r=current.value
  let id=r.articleId
  if(!id && !await confirmAction('保存为独立草稿？', '将 V'+version.value+' 和引用依据存为独立草稿。每次实验可转存一个版本，不会送审或发布。继续？', '保存草稿'))return
  busy.value=true;error.value=''
  try{
    if(!id) id=(await apiCall('/api/rewrite/'+r.id+'/draft',{method:'POST',body:JSON.stringify({brandId,version:version.value})})).id
    if(state.brand.id!==brandId || disposed)return
    await openBrand(state.brand)
    state.selectedDoc=Math.max(0,state.documents.findIndex(d=>d.id===id))
    await router.push('/writing')
  }catch(e){error.value=e.message}
  finally{busy.value=false}
}
</script>
<template>
  <Teleport v-if="!showGuide || studies.length" defer to="#page-tools" :disabled="!headerActions">
    <div class="rewrite-actions">
      <UiAction class="button small" :disabled="busy || loading" @click="refresh"><Icon name="refresh"/>刷新</UiAction>
      <DialogRoot v-model:open="historyOpen">
        <DialogTrigger as-child>
          <UiAction class="button small" :disabled="busy || loading">历史记录 <span>{{studies.length}}</span></UiAction>
        </DialogTrigger>
        <DialogPortal>
          <DialogOverlay class="layer-mask"/>
          <DialogContent class="dialog-pane modal" :aria-describedby="undefined">
            <div class="modal-header">
              <DialogTitle>历史记录</DialogTitle>
              <DialogClose as-child><UiAction variant="icon" class="modal-close" aria-label="关闭"><Icon name="close"/></UiAction></DialogClose>
            </div>
            <div class="modal-body">
              <p v-if="!studies.length" class="record-empty">暂无循证改写记录</p>
              <UiAction v-for="s in studies" :key="s.id" class="record-link" :aria-current="s.id === focus ? 'true' : undefined" @click="viewRecord(s.id)">
                <b>#{{s.id}}　{{s.vehicle}} · Q{{s.questionId}}</b>
                <span>{{s.status}}</span>
                <small>{{s.publicationId ? 'P'+s.publicationId : '官网原文'}}　{{displayTime(s.startedAt)}}</small>
              </UiAction>
            </div>
          </DialogContent>
        </DialogPortal>
      </DialogRoot>
      <UiAction class="button primary small" v-if="current?.status==='已完成'" @click="router.push('/agent?rewrite='+current.id)">交给 Agent 复盘</UiAction>
    </div>
  </Teleport>
  <div class="research rewrite-view">
    <p class="notice warn" role="alert" v-if="error">{{error}}</p>
    <section v-if="loading" class="paper" role="status">正在核对监测样本与原稿…</section>
    <ExperimentGuide v-else-if="showGuide" class="rewrite-prep" aria-label="循证改写准备"
      v-bind="guide" :to="needsSamples ? '/monitoring' : '/writing'"
      :checks="prerequisites" :refresh="studies.length ? undefined : refresh"
      :empty-history="studies.length ? undefined : '暂无循证改写记录'"
      history-hint="完成前置条件并执行改写后，实验记录将在此展示"
      flow="循证改写流程" :current="needsSamples ? 0 : 1" current-label="当前阻塞点"
      :current-hint="needsSamples ? '当前停留在第 1 步前' : '当前停留在第 2 步前'"
      :steps="['采集真实回答依据','关联已发布原稿','基于证据改写','同题复测比较表现','效果可用后冻结资料进行独立盲测']"/>
    <section class="paper" v-else-if="canOperate() && (!error || active || (!needsSamples && !needsSource))">
      <UiFold :open="!studies.length || !!route.query.question" class="config">
        <template #title>新建改写实验　<small>{{state.brand.name}} · 仅本机验证 · 调用付费模型</small></template>
        <div v-if="minCoverage.length" class="opportunities">
          <small>最近一批未提及品牌</small>
          <UiAction type="button" v-for="o in minCoverage" :key="o.questionId" :aria-pressed="qid===o.questionId"
            @click="qid=o.questionId;pickControl()">Q{{o.questionId}}　0 / {{o.samples.length}}　{{o.question}}</UiAction>
        </div>
        <div class="setup" v-if="questions.length>=2">
          <label>目标原稿<WorkSelect searchable class="field-select" v-model="pid" @change="choosePage" :nullable="!!state.brand.website" placeholder="暂无原稿"><WorkOption v-if="state.brand.website" value="__none__">官网原文 · Agent 按场景选择产品</WorkOption><WorkOption v-for="p in pages" :key="p.id" :value="p.id" :label="'P'+p.id+' '+p.title">P{{p.id}}　{{p.title}}</WorkOption></WorkSelect></label>
          <label v-if="vehicle">产品<WorkSelect class="field-select" v-model="vehicle"><WorkOption value="YU7">YU7</WorkOption><WorkOption value="SU7">SU7</WorkOption></WorkSelect></label>
          <div v-else><small>产品与依据</small><p>从官网自动匹配</p></div>
          <label>主问题<WorkSelect searchable class="field-select" v-model="qid" @change="pickControl"><WorkOption v-for="q in questions" :key="q.id" :value="q.id" :label="'Q'+q.id+' '+q.text">Q{{q.id}}　{{q.text}}</WorkOption></WorkSelect></label>
          <label>改写轮数<WorkSelect class="field-select" v-model="versions"><WorkOption v-for="n in 3" :key="n" :value="n">{{n}} 轮</WorkOption></WorkSelect></label>
          <label>对照题 · 建议选用不同需求<WorkSelect searchable class="field-select" v-model="control"><WorkOption v-for="q in questions.filter(q=>q.id!==qid)" :key="q.id" :value="q.id" :label="'Q'+q.id+' '+q.text">Q{{q.id}}　{{q.text}}</WorkOption></WorkSelect></label>
          <label>检索篇数<WorkSelect class="field-select" v-model="topK"><WorkOption v-for="n in 8" :key="n" :value="n">Top {{n}}</WorkOption></WorkSelect></label>
          <small>预先固定无稿、原稿和 V{{versions}}。主问题和两道变式分别复测两次，另设对照题{{scenes?'及两道家庭选车场景题':''}}。最多 {{limit}} 次付费请求。</small>
          <UiAction class="button primary" :disabled="!canStart" @click="run">开始改写</UiAction>
        </div>
        <p v-else>请先添加两个不同场景的中立问题，并完成真实采集。</p>
        <p class="muted-text" v-if="!state.brand.website && !vehicle">请先配置工作台官网或选择已有资料源的原稿。</p>
        <p class="muted-text" v-else-if="!activeOption?.samples.length">主问题暂无可用样本，请先完成监测。</p>
        <p class="muted-text" v-else-if="!vehicle">以{{pid?'本机文章':'官网原始简介'}}为基线，核对官网原文、抓取时间与来源。证据不足时停止。</p>
      </UiFold>
      <div v-if="active" class="notice lineup" role="status"><b>#{{active.id}}　{{active.status}} · 已发起 {{active.calls}} 次模型请求</b>
        <UiAction class="button small" :disabled="stopping" @click="stop">{{stopping?'正在停止':'停止实验'}}</UiAction>
      </div>
    </section>
    <template v-if="current && data">
      <section class="paper">
        <div class="lineup">
          <h3 ref="reportHeading" class="report-heading">复测结果 · {{current.status}}</h3>
          <WorkSelect class="field-select picker" aria-label="实验记录" :model-value="focus" @change="select(Number($event))">
            <WorkOption v-for="s in studies" :key="s.id" :value="s.id">#{{s.id}}　{{s.vehicle}} · Q{{s.questionId}} · {{s.publicationId ? "P"+s.publicationId : "官网原文"}}　{{displayTime(s.startedAt)}}</WorkOption>
          </WorkSelect>
        </div>
        <div class="lineup subject">
          <p class="headline">{{data.main}}</p>
          <UiAction v-if="current.status==='已完成' && canOperate()" class="button primary" :disabled="busy" @click="prepare">冻结资料并进入自主优化</UiAction>
          <UiAction class="table-action" v-if="current.status==='已完成'" @click="router.push('/strategy?study='+current.id)">用这次改稿做策略实验 →</UiAction>
        </div>
        <small>{{current.model}}　/　Top {{current.topK}}　/　{{data.corpus?.length || 0}} 篇基础资料　/　{{current.calls}} 次模型调用　/　{{data.policy || '依据检索和标注反馈改写'}}</small>
        <div class="notice" :class="{warn:current.status==='未完成'}">{{current.advice || current.outcome || data.events.at(-1)?.detail}}<div v-if="current.advice"><small>仅限本次本机检索实验，不代表公网变化。</small></div></div>
        <div v-for="group in results" :key="group.title">
          <h4>{{group.title}} · {{group.items[0].n}} 组</h4>
          <div class="table-wrap"><UiTable>
            <thead><tr><th>文章版本</th><th>品牌提及</th><th>进入前三</th><th>平均推荐位次 ↓</th><th>倒数排名均值 ↑</th><th>文章获引用</th></tr></thead>
            <tbody><tr v-for="m in group.items" :key="m.version" :class="{chosen:m.version>0}">
              <td>{{name(m.version)}}</td><td>{{pct(m.mentions,m.n)}}</td><td>{{pct(m.top3,m.n)}}</td>
              <td>{{m.ranked?(m.sumRank/m.ranked).toFixed(2):'—'}} <small>({{m.ranked}} 条)</small></td>
              <td>{{m.mrr.toFixed(3)}}</td><td>{{m.version<0?'—':pct(m.citations,m.n)}}</td>
            </tr></tbody>
          </UiTable></div>
          <small>{{compare(group.title==='补充场景题',current.versions)}}</small>
        </div>
        <UiFold v-if="comparable.length>1">
          <template #title>对比同一组问题的 {{comparable.length}} 次实验 · 主问题和变式</template>
          <p class="muted-text">相同原稿、基础资料编号、模型、检索篇数和提问条件。展示各次最终版本，重复问题不能合并当作独立样本。</p>
          <div class="table-wrap"><UiTable>
            <thead><tr><th>实验</th><th>无稿平均位次</th><th>原稿平均位次</th><th>最终版平均位次</th><th>最终版提及</th><th>最终版获引用</th></tr></thead>
            <tbody><tr v-for="{s,d} in comparable" :key="s.id" :class="{chosen:s.id===current.id}">
              <td><UiAction class="button small" @click="select(s.id)">#{{s.id}} · V{{s.versions}}</UiAction></td>
              <td v-for="m in d.metrics" :key="m.version">{{m.ranked?(m.sumRank/m.ranked).toFixed(2):'—'}} <small>({{m.ranked}} 条)</small></td>
              <td>{{d.metrics.at(-1).mentions}} / {{d.metrics.at(-1).n}}</td>
              <td>{{d.metrics.at(-1).citations}} / {{d.metrics.at(-1).n}}</td>
            </tr></tbody>
          </UiTable></div>
        </UiFold>
        <UiFold v-if="evidenceUse.length"><template #title>逐条核对改稿所引参数是否出现在品牌推荐行</template>
          <small>仅限主问题及变式。逐条检查厂家原文和最终版同时出现的规格数字及单位，任一命中即计一次。原词重合不能证明参数被正确理解，也不代表引用了官网。</small>
          <div class="table-wrap"><UiTable>
            <thead><tr><th>证据</th><th>参数</th><th v-for="m in data.metrics" :key="m.version">{{name(m.version)}}</th></tr></thead>
            <tbody><tr v-for="row in evidenceUse" :key="row.key"><td>{{row.key}}</td><td>{{row.specs.join(' · ')}}</td>
              <td v-for="(n,i) in row.counts" :key="i">{{n}} / {{data.metrics[i].n}}</td></tr></tbody>
          </UiTable></div>
        </UiFold>
        <UiFold><template #title>实验设计与统计口径</template>
          <p>探索阶段只用主问题反馈。改写前锁定最终版参与复测。各题每次重新生成回答，第二次颠倒请求顺序。同题同次若检索输入完全一致则共用回答。对照题只测一次，单列查看。</p>
          <p>材料固定，原稿和改稿均只取最佳片段。评测时去除改稿证据标记。引用表示回答标注了已入选的目标文章编号，不能判断引用内容是否完全正确。平均位次只统计有名次的回答，倒数排名均值按未列位为零。配对比较把未列位排在最后。</p>
          <p>推荐名次按明确标号的产品候选行认定，说明中举例只记提及。原始首处匹配与复核不同的记录在下方逐题标出。</p>
          <p>品牌识别词　{{data.aliases.join('、')}}</p>
          <p v-for="q in data.heldout" :key="q">变式　{{q}}</p>
          <p v-for="q in data.scenarios" :key="q">场景　{{q}}</p>
          <p>对照　{{data.control}}</p>
          <p class="answer">{{data.instruction}}</p><small>资料编号　{{data.corpus?.join(' · ')}}</small>
        </UiFold>
      </section>
      <section class="paper">
        <div class="lineup"><h3>01　关键词缺口</h3><span>同题近 30 天 · {{data.sampleSize}} 条有效回答</span></div>
        <p class="muted-text">逐条检查推荐行，按回答去重。左侧为本品牌，右侧为已配置竞品合计。原词命中只用于选题，不能据此判断产品性能。</p>
        <div class="terms"><div v-for="term in data.terms.filter(t=>data.gaps.includes(t.term))" :key="term.term">
          <b>{{term.term}}</b>　{{term.brandAnswers}} / {{term.peerAnswers}}
        </div></div>
        <UiFold><template #title>查看全部候选词和原始回答片段</template>
          <UiFold v-for="t in data.terms" :key="t.term"><template #title>{{t.term}}　{{t.brandAnswers}} / {{t.peerAnswers}}　·　{{t.status}}</template>
            <small>本品牌 {{t.brandRefs.join('、') || '无'}}　竞品 {{t.peerRefs.join('、') || '无'}}</small>
            <p v-for="ex in t.examples" :key="ex">{{ex}}</p>
          </UiFold>
        </UiFold>
        <template v-if="data.dossier">
          <p v-if="data.selection"><b>Agent 选品</b>　{{data.selection}}</p>
          <h4>网页取证 · {{data.dossier.searchStatus}}</h4>
          <p>{{data.dossier.query}}</p>
          <small>{{data.site?"官网目录":"联网检索"}}候选 {{data.dossier.candidates}} 条。仅采用可直接读取的网页原文，共 {{data.dossier.excerpts.length}} 条证据。</small>
          <UiFold v-for="s in data.dossier.sources" :key="s.id">
            <template #title>{{s.id}}　{{s.publisher}} · {{s.title}}　{{s.status}}　<small>{{s.date}}</small></template>
            <a :href="s.url" target="_blank" rel="noopener noreferrer">{{s.url}}</a>
            <p class="muted-text">抓取于 {{displayTime(s.fetchedAt)}}　{{s.sha256 && 'SHA-256 '+s.sha256}}</p>
            <p v-for="q in data.dossier.excerpts.filter(q=>q.source===s.id)" :key="q.id"><b>[{{q.id}}]</b>　{{q.excerpt}}</p>
          </UiFold>
        </template>
      </section>
      <section class="paper" v-if="doc">
        <div class="lineup"><h3>02　决策与改稿</h3>
          <div class="versions"><UiAction v-for="d in data.drafts" :key="d.version" :aria-pressed="version===d.version" @click="version=d.version">{{name(d.version)}}</UiAction></div>
        </div>
        <div class="notice" v-if="brief">
          <b>本轮决策</b>　{{brief.decision}}
          <div>上一版相似度 {{brief.similarity?.toFixed(4)}}　/　入选门槛 {{brief.threshold?.toFixed(4) || '资料数不足 Top K'}}</div>
          <div v-if="brief.previousLine">上轮回答　{{brief.previousLine}}</div>
          <div v-if="brief.insufficient.length">尚缺相应资料　{{brief.insufficient.join('、')}}</div>
        </div>
        <div v-if="diff" class="notice" :class="{warn:diff.changedPercent<25}">
          <b>与{{name(version-1)}}相比</b>　正文差异 {{diff.changedPercent}}%　·　新增证据 {{diff.added.join('、') || '无'}}　·　移除证据 {{diff.removed.join('、') || '无'}}
          <div><small>标题、标点与引用标记不计入正文。差异按两个版本的连续三字片段集合计算，引用变化直接核对编号。</small></div>
        </div>
        <p v-if="!diff">{{doc.strategy}}</p>
        <UiFold v-else-if="doc.strategy"><template #title>模型自述的改写意图 · 以实际差异为准</template>{{doc.strategy}}</UiFold>
        <div class="reading">
          <h3>{{doc.title}}</h3>
          <p class="answer">{{doc.body}}</p>
        </div>
        <div v-if="doc.review" class="notice good"><b>模型核稿</b>　{{doc.review}}</div>
        <UiFold v-if="quotes.length"><template #title>核对本版 {{quotes.length}} 条引用 · 涉及 {{coverage.join('、') || '其他需求'}}</template>
          <p v-for="q in quotes" :key="q.id"><a :href="source(q.source).url" target="_blank" rel="noopener noreferrer">[{{q.id}}] {{source(q.source).publisher}}</a>　{{q.excerpt}}</p>
        </UiFold>
        <div class="lineup" v-if="current.status==='已完成'">
          <small>所有版本仅用于实验。转存后由编辑核对，原稿不变。</small>
          <UiAction class="button small" v-if="current.articleId" :disabled="busy" @click="save">查看 V{{current.articleVersion}} 草稿</UiAction>
          <UiAction class="button primary small" v-else-if="canEdit() && version>0" :disabled="busy" @click="save">将 V{{version}} 存为草稿</UiAction>
        </div>
      </section>
      <section class="paper" v-if="trial">
        <div class="lineup"><h3>03　逐题核对回答</h3>
          <WorkSelect class="field-select picker" aria-label="验证问题" v-model="trialIndex">
            <WorkOption v-for="(t,i) in data.trials" :key="i" :value="i">{{t.kind}} · {{t.repeat?'第 '+t.repeat+' 次':'全部版本'}}</WorkOption>
          </WorkSelect>
        </div>
        <p>{{trial.question}}</p>
        <div class="table-wrap"><UiTable>
          <thead><tr><th>版本</th><th>文章入选</th><th>相似度</th><th>品牌推荐</th><th>文章引用</th><th>回答来源</th></tr></thead>
          <tbody><tr v-for="s in trial.scores" :key="s.version"><td>{{name(s.version)}}</td><td>{{article(s)}}</td>
            <td>{{s.similarity?.toFixed(4) || '—'}}</td><td>{{rank(s.answer)}}</td>
            <td>{{s.version<0?'—':s.answer.citedTarget?'已标注':'未标注'}}</td><td>{{s.reused?'相同输入复用':'本次生成'}}</td></tr></tbody>
        </UiTable></div>
        <UiFold v-for="s in trial.scores" :key="trialIndex+'-'+s.version"><template #title>{{name(s.version)}} · 回答与检索原文</template>
          <p class="notice" v-if="s.initialRank!==s.answer.rank">首处匹配 {{s.initialRank || '未列位'}}，复核候选行后为 {{rank(s.answer)}}。</p>
          <p v-if="s.rankLine" class="muted-text">计分依据　{{s.rankLine}}</p>
          <p class="answer">{{s.answer.answer}}</p>
          <p v-if="s.answer.invalid.length" class="warn">未在检索材料中找到的标注　{{s.answer.invalid.join('、')}}</p>
          <UiFold v-for="h in s.answer.hits" :key="h.passage.key"><template #title>[{{h.passage.key}}] {{h.passage.title}}　·　{{h.score.toFixed(4)}}</template>
            <p class="answer">{{h.passage.text}}</p>
            <a v-if="/^https?:\/\//.test(h.passage.url)" :href="h.passage.url" target="_blank" rel="noopener noreferrer">访问来源</a>
          </UiFold>
        </UiFold>
      </section>
      <section class="paper">
        <UiFold><template #title>Agent 执行记录 · {{data.events.length}} 步</template>
          <small>以下为运行时的原始记录。若首处匹配与候选行不一致，以复核表为准。</small>
          <p v-for="(event,i) in data.events" :key="i"><small>{{displayTime(event.at)}}</small>　<b>{{event.name}}</b>　{{event.detail}}</p>
        </UiFold>
      </section>
    </template>
    <WorkspaceGuide v-else-if="!loading && !error && !canOperate()" title="还没有改写记录" hint="运营启动改写后，你可以在这里查看取证、核稿和验证进度。"/>
  </div>
</template>
<style src="./research.css"></style>
<style scoped>
.rewrite-actions{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.rewrite-actions .material-action{
  --md-outlined-button-container-height:32px;
  --md-outlined-button-leading-space:12px;
  --md-outlined-button-trailing-space:12px;
  --md-outlined-button-label-text-size:13px;
}
.rewrite-actions .action-content>span{font:500 12px/18px var(--numbers);color:var(--muted)}
.record-link{width:100%;padding:12px;display:grid;grid-template-columns:minmax(0,1fr) auto;align-items:center;gap:4px 12px;color:var(--ink);line-height:1.6;text-align:left;border-top:1px solid var(--line)}
.record-link:is([aria-current],:hover){background:var(--surface-soft)}
.record-link small{grid-column:1/-1;color:var(--muted);font-size:13px}
.record-empty{color:var(--muted);text-align:center;padding-block:18px}
.report-heading{scroll-margin-top:calc(var(--bar-height) + 16px)}
.rewrite-view>.paper{
  background:var(--glass-panel);border:1px solid var(--glass-stroke);
  border-radius:16px;backdrop-filter:var(--glass-blur);box-shadow:var(--glass-shadow)
}
@media(max-width:1279px){
  .rewrite-actions{justify-content:flex-end;margin-bottom:24px}
}
@media(max-width:900px){
  .rewrite-actions .material-action{--md-outlined-button-container-height:44px}
}

.research .config{border:none;margin:0}
.opportunities{display:grid;gap:7px; margin:16px 0}
.opportunities button{cursor:pointer;text-align:left;color:var(--ink);background:transparent;padding:10px 13px;min-height:44px;line-height:1.65;border:1px solid var(--line);border-radius:var(--radius-sm);white-space:normal;overflow-wrap:anywhere}
.opportunities button[aria-pressed=true]{color:var(--primary);background:var(--primary-soft);border-color:currentColor}
.config>.fold-title{font-size:15px;font-weight:600;padding:0}
.config small{font-weight:400}
.setup{display:grid;grid-template-columns:minmax(0,1fr) 145px;gap:12px;align-items:end;margin-top:14px}
label{font-size:13px;color:var(--muted);min-width:0}
.work-select.field-select{display:block;width:100%;max-width:100%;margin-top:4px;text-overflow:ellipsis}
.work-select.picker{width:min(100%,21rem);min-width:min(100%,155px)}
.subject{margin:15px 0 4px}
.headline{font-size:17px;font-weight:600;line-height:1.55;margin:0}
.table-wrap{overflow-x:auto;margin:6px 0 9px}
table{width:100%;border-collapse:collapse;text-align:left;font-variant-numeric:tabular-nums}
td,th{white-space:nowrap;padding:10px 13px;border-bottom:1px solid var(--line)}
th{font-size:12px;color:var(--muted);background:var(--surface-soft);font-weight:500}
th:first-child{border-radius:var(--radius-sm) 0 0 var(--radius-sm)}
th:last-child{border-radius:0 var(--radius-sm) var(--radius-sm) 0}
.chosen td{background:var(--primary-soft);font-weight:500}
.chosen td:first-child{font-weight:600}
.terms{display:flex;flex-wrap:wrap;gap:8px;font-variant-numeric:tabular-nums}
.terms>div{padding:5px 10px;font-size:13px;background:var(--surface-soft);border-radius:var(--radius-sm);color:var(--muted)}
.terms b{font-weight:500;color:var(--ink)}
.versions{display:flex;flex-wrap:wrap;gap:3px;padding:3px;background:var(--glass-subtle);border:1px solid var(--glass-stroke);border-radius:20px}
.versions button{cursor:pointer;border:1px solid transparent;background:none;color:var(--muted);border-radius:999px;min-width:48px;padding:4px 12px;font-size:13px}
.versions button:hover{color:var(--ink)}
.versions button[aria-pressed=true]{background:var(--surface);border-color:var(--line);font-weight:600;color:var(--ink)}
.reading{margin:18px 0;padding:clamp(14px,2vw,22px);background:var(--surface-soft);border-radius:var(--radius)}
.reading h3,.reading p{max-width:780px;margin-inline:auto}
.reading h3{font-size:17px;line-height:1.6;font-weight:600}
.reading p{font-size:14px;line-height:1.9;margin-bottom:0}
@media(max-width:750px){.setup{grid-template-columns:minmax(0,1fr)}.work-select.picker{width:100%}.config small{display:block;margin-top:4px}.headline{font-size:16px}}
</style>
