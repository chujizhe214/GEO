<script setup>
import ExperimentGuide from '@/components/ExperimentGuide.vue'
import { confirmAction } from '@/lib/confirm'
import { computed, ref, onMounted, onUnmounted, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { state,canOperate } from '@/store'
import { apiCall } from '@/api'
import { displayTime } from '@/lib/format'
import Icon from '@/components/Icon.vue'
import StrategyReplay from './StrategyReplay.vue'
import StrategyResult from './StrategyResult.vue'

const route=useRoute(),router=useRouter(),brandId=state.brand.id
const selected=ref(Number(route.query.study)||0), home=ref(null), busy=ref(false),error=ref('')
const tabs = ['现场实验','知识版本','信源回测','实验记录']
const panel=ref('现场实验'),question=ref(''),focus=ref(Number(route.query.run)||0)
const plan=computed(()=>home.value?.plan)
const showGuide=computed(()=>home.value && !plan.value && !selected.value && !error.value)
const requirements=computed(()=>[
  {label:'有真实回答的监测问题',ready:state.questions.some(q=>q.realSample>0),
    detail:state.questions.filter(q=>q.realSample>0).length+' 个问题已采集到真实回答。'},
  {label:'可用于盲测的改写稿',ready:false,detail:'先完成一次循证改写，保留原稿及引用依据。'},
  {label:'冻结实验资料',ready:false,detail:'选定改写稿后，固定原稿、候选稿和对照题。'}
])
const spec=computed(()=>plan.value&&JSON.parse(plan.value.snapshot))
const trials=computed(()=>home.value?.history||[])
const current=computed(()=>trials.value.find(t=>t.id===focus.value))
const archive=computed(()=>home.value?.archives.find(a=>a.digest===current.value?.digest))
const measured=computed(()=>archive.value?JSON.parse(archive.value.snapshot):spec.value)
const running=computed(()=>home.value?.busy||trials.value.some(t=>!t.finishedAt))
const locked=computed(()=>busy.value||running.value)
const states={READY:'待新题验证',ACTIVE:'试用中',ROLLED_BACK:'已回退至基线'}
const actions={ACTIVATE:'启用试用',REJECT:'拒绝候选',ROLLBACK:'撤回试用',KEEP:'维持版本',REVIEW:'复核记录',INDEX:'检索实验',ERROR:'未完成'}
const valid=computed(()=>trials.value.filter(r=>r.digest===plan.value.digest && r.independent && r.status==='完成' && r.mode==='LIVE').map(r=>JSON.parse(r.snapshot)))
const count=(side,metric)=>valid.value.filter(r=>r[side]?.result?.[metric]).length
let timer,disposed=false,seq=0
async function sync(){
 clearTimeout(timer)
 const req=++seq
 try{
   const r=await apiCall('/api/strategy?brandId='+brandId+(selected.value?'&studyId='+selected.value:''))
   if(disposed||req!==seq)return
   home.value=r
   if(!selected.value)selected.value=r.studies[0]?.id||0
   if(!current.value)focus.value=trials.value.find(t=>!t.finishedAt)?.id||trials.value.find(t=>t.mode==='LIVE'&&t.status==='完成')?.id||trials.value[0]?.id||0
   if(running.value)timer=setTimeout(sync,1450)
 }catch(e){
   error.value=e.message
   if(!disposed&&running.value)timer=setTimeout(sync,4000)
 }
}
async function post(action,params,payload){
 if(!canOperate()||locked.value)return
 busy.value=true;error.value=''
 try{
  const r=await apiCall('/api/strategy/'+action+params,{method:'POST',body:payload?JSON.stringify(payload):undefined})
  if(action==='compare'){focus.value=r.id;panel.value='现场实验'}
  await sync()
  if(action==='compare') {
    await nextTick()
    document.querySelector('.strategy .result-title')?.scrollIntoView({block:'start',behavior:'smooth'})
  }
 }catch(e){error.value=e.message}finally{busy.value=false}
}
function start(live){
 if(question.value.trim().length<4||!plan.value)return
 return post('compare','',{brandId,planId:plan.value.id,digest:plan.value.digest,question:question.value.trim(),live})
}
function change(){
 focus.value=0;panel.value='现场实验';question.value='';error.value='';home.value=null
 router.replace({name:'strategy',query:{study:selected.value}})
 sync()
}
function refine(){
 return post('refine','?brandId='+brandId+'&planId='+plan.value.id)
}
async function rollback(){
 if(await confirmAction('撤销知识版本试用？', '撤销本版本试用并移除本实验写入的知识条目？原知识、文章、历史实验均保留。已撤销的版本不会自动重新启用。', '撤销试用', true))
  post('rollback','?brandId='+brandId+'&planId='+plan.value.id)
}
function show(t){
 focus.value=t.id;panel.value='现场实验'
 nextTick(()=>document.querySelector('.strategy .result-title')?.scrollIntoView({block:'start'}))
}
onMounted(sync)
onUnmounted(()=>{disposed=true;clearTimeout(timer)})
</script>

<template>
 <div class="research strategy">
  <header v-if="!showGuide" class="lab-heading">
   <div><h1>独立盲测</h1><p v-if="!plan">固定原稿和改写稿，用未参与改写的问题检验效果。</p></div>
   <div v-if="spec" class="labtabs" role="group" aria-label="实验功能">
     <UiAction v-for="tab in tabs" :key="tab" :aria-pressed="panel===tab" @click="panel=tab">{{tab}}</UiAction>
   </div>
   <div class="choose-study">
    <WorkSelect searchable v-if="home?.studies.length" class="study-select" aria-label="选择改写实验" v-model="selected" @change="change" :disabled="locked">
     <WorkOption v-for="s in home.studies" :key="s.id" :value="s.id" :label="s.id+' '+s.vehicle+' '+s.question">改写 #{{s.id}} · {{s.vehicle}} · {{s.question}}</WorkOption>
   </WorkSelect>
    <UiAction class="button" @click="error='';sync()"><Icon name="refresh"/>刷新</UiAction>
   </div>
  </header>
  <div v-if="error" class="notice warn" role="alert">{{error}}</div>
  <section v-if="!home && !error" class="paper">正在读取实验记录…</section>
  <ExperimentGuide v-else-if="showGuide"
    title="独立盲测需要一篇改写稿" hint="固定原稿和改写稿，用未参与改写的新问题检验效果。"
    to="/rewrite" action="前往循证改写" :refresh="sync" :checks="requirements"
    flow="独立盲测流程" :steps="['完成循证改写','选定并冻结资料','用新问题盲测','比较两版结果']"
    :empty-history="!trials.length ? '暂无独立盲测记录' : undefined" history-hint="开始盲测后，可在这里核对原稿与改写稿的实验结果。"/>
  <section v-else-if="home && !plan && selected" class="paper setup">
    <h3><Icon name="lock"/>准备新一轮实验</h3>
    <p>Agent 根据历史探索结果选稿，校验网页摘录、原文出处与品牌归属，冻结基线、候选、对照题和检索数量。准备阶段不产生模型费用。</p>
    <UiAction v-if="canOperate()" class="button primary" :disabled="locked" @click="post('prepare','?brandId='+brandId+'&studyId='+selected)">Agent 选稿并冻结知识库</UiAction>
    <small v-else>请使用运营账号准备版本。</small>
  </section>
  <template v-if="spec">
    <div v-if="plan.state==='ROLLED_BACK'" class="paper lineup">
      <span>此版本已回退。复测不会自动恢复试用，可让 Agent 复盘后重建知识库。</span>
      <UiAction v-if="canOperate()" class="button primary" @click="refine" :disabled="locked"><Icon name="rollback"/>Agent 复盘并重建知识</UiAction>
    </div>
    <template v-if="panel==='现场实验'">
      <div class="experiment-input" v-if="canOperate()">
        <section class="paper prompt-box">
          <div class="lineup">
            <h3>输入对照问题</h3>
            <UiAction class="inline-utility" :disabled="locked" @click="question=spec.main"><Icon name="history" :size="14"/>填入原题复核</UiAction>
          </div>
          <div class="query-wrap">
            <UiField multiline class="query" maxlength="500" rows="2" aria-label="现场问题" v-model="question" :disabled="locked" placeholder="输入新的选购需求，可写预算、用途和关注点。盲测请避免点名目标品牌。"></UiField>
          </div>
          <div class="lineup run-controls">
            <UiFold>
              <template #title>最多 3 次 DeepSeek 调用 · 盲测规则</template>
              <p>对比含事实复核，材料相同时仅生成一次。独立新题可触发本机知识试用或回退，内容不会对外发布。</p>
              <p>先算检索再测同一题会记为复核。判重包括题库、自主优化题、改稿题、历史实验、近似文字和品牌词。新实测也检查 BGE 语义相似度，达到 0.95 按复核处理。近义改写仍有漏判可能。</p>
            </UiFold>
            <div class="tags">
              <UiAction class="button" :disabled="locked || question.trim().length<4" @click="start(false)">只算检索</UiAction>
              <UiAction class="button primary" :disabled="locked || question.trim().length<4" @click="start(true)"><Icon name="play"/>{{running?'正在运行…':'开始真实对比'}}</UiAction>
            </div>
          </div>
        </section>
        <UiAction class="snapshot" @click="panel='知识版本'" aria-label="查看当前知识版本">
          <span class="snap-id"><Icon name="database"/>Agent 选定的知识版本 R{{home.archives.length+1}}<Icon name="chevron" :size="15"/></span>
          <strong>{{spec.vehicle}} · V{{spec.version}}</strong>
          <span class="state" :class="{paused:plan.state!=='ACTIVE'}">{{states[plan.state]}}</span>
          <span class="snap-data">
            <span><b>{{spec.corpus.length}}</b>网页摘录</span>
            <span><b>{{spec.facts.length}}</b>证据条目</span>
            <span><b>Top {{spec.k}}</b>检索范围</span>
          </span>
        </UiAction>
      </div>
      <div v-if="archive" class="muted-text">当前查看归档版本 R{{home.archives.length-home.archives.indexOf(archive)}} · {{archive.digest.slice(0,12)}}，未计入当前版本。</div>
      <StrategyResult v-if="current" :key="current.id" :run="current" :plan="measured" :action="actions[current.action]">
        <WorkSelect class="field-select recent" aria-label="打开历史实验" v-model="focus">
          <WorkOption v-for="r in trials" :key="r.id" :value="r.id">实验 #{{r.id}} · {{r.status}}</WorkOption>
        </WorkSelect>
      </StrategyResult>
      <section v-else class="paper"><h3>已冻结，等待新题</h3><ol class="steps"><li v-for="t in spec.trace" :key="t">{{t}}</li></ol></section>
    </template>
    <section v-else-if="panel==='知识版本'" class="paper">
     <div class="lineup"><h3><Icon name="database"/>知识库 R{{home.archives.length+1}}　/　Agent 选中 V{{spec.version}} · {{states[plan.state]}}</h3>
      <UiAction v-if="canOperate() && plan.state==='ACTIVE'" class="button" :disabled="locked" @click="rollback"><Icon name="rollback"/>撤销试用</UiAction>
     </div>
     <UiAction class="inline-utility" @click="router.push('/rewrite?study='+selected)">查看改写 #{{selected}} 的选稿依据 <Icon name="arrow"/></UiAction>
     <ol class="steps"><li v-for="t in spec.trace" :key="t">{{t}}</li></ol>
     <div class="notice">冻结于 {{displayTime(plan.createdAt)}}　{{plan.reason||'仅在新题产生有证据的增益并通过复核后，才写入本地产品资料库。'}}<br>
     <small>SHA-256　{{plan.digest}}</small></div>
     <div class="vs">
       <div v-for="(v,i) in [spec.baseline,spec.candidate]" :key="i" class="tinted" :class="{candidate:i}">
         <b>{{i?'候选 · V'+spec.version:'基线 · 原稿'}}</b><p>{{i?spec.candidateTitle:spec.baselineTitle}}</p>
         <UiFold><template #title>查看检索片段</template><p v-for="(s,j) in v.filter(s=>s.kind==='LOCAL')" :key="j" class="answer">{{s.text}}</p></UiFold>
       </div>
     </div>
     <UiFold v-for="a in home.archives" :key="a.id">
      <template #title>已归档 {{a.digest.slice(0,12)}} · {{displayTime(a.retiredAt)}} · {{a.reason}}</template>
      <p v-for="t in JSON.parse(a.snapshot).trace" :key="t">{{t}}</p>
      <p v-for="f in JSON.parse(a.snapshot).facts" :key="f.id">{{f.id}}　{{f.title}}　{{f.excerpt}}</p>
     </UiFold>
     <h4>探索阶段的决策依据</h4>
     <div class="tags"><span v-for="v in spec.choices" :key="v.version" class="flag" :class="{active:v.version===spec.version}">V{{v.version}} · {{v.reason}} · {{v.evidence}} 份证据</span></div>
     <p>未匹配原文标签的需求　{{spec.unknown.join('、') || '无'}}。缺少事实时应保留未知。</p>
     <UiFold><template #title>固定对照与生成指令</template><p>{{spec.control}}</p><p class="answer">{{spec.instruction}}</p></UiFold>
     <h3 class="subheading"><Icon name="book"/>证据原文 · {{spec.facts.length}} 条</h3>
     <UiFold v-for="f in spec.facts" :key="f.id">
       <template #title>{{f.id}}　{{f.title}}　·　{{f.publisher}}</template>
       <p>{{f.excerpt}}</p><a :href="f.url" target="_blank" rel="noopener noreferrer">{{f.publisher}} · {{f.date}} ↗</a>
       <p class="muted-text">{{displayTime(f.fetchedAt)}}　·　来源 SHA-256　{{f.sha256}}</p>
     </UiFold>
    </section>
    <StrategyReplay v-else-if="panel==='信源回测'" :plan="spec"/>
    <section v-else class="paper">
      <div class="lineup"><h3><Icon name="history"/>实验记录 · {{trials.length}} 条</h3>
      <UiAction class="button" @click="router.push('/rewrite?study='+selected)">查看历史受控回答</UiAction></div>
      <p>当前知识库 R{{home.archives.length + 1}} · {{valid.length}} 道有效独立新题</p>
      <div class="lab-metrics" v-if="valid.length">
        <div v-for="[key,title] in [['vehicle',spec.vehicle+' 提及'],['rank','明确列位'],['cited','目标页引用']]" :key="key">
          <small>{{ title }}</small><strong>{{count('before',key)}} / {{valid.length}} <Icon name="arrow"/> <b>{{count('after',key)}} / {{valid.length}}</b></strong>
        </div>
      </div>
      <p class="muted-text">包含未提升和回退的有效独立新题。排除复核、只算检索和失败记录。结果仅限本机受控语料。提及包括讨论、否定与列举，不等同于正面推荐。</p>
      <UiAction class="historyrow" v-for="r in trials" :key="r.id" @click="show(r)">
       <span><b>#{{r.id}}　{{r.question || '人工撤回'}}</b><br><small>{{displayTime(r.startedAt)}}　{{r.model}}　{{r.digest===plan.digest?'当前版本':'已归档 '+r.digest.slice(0,8)}}　{{r.independent?'独立新题':r.eligibility}}　{{r.calls}} 次请求</small></span>
       <span class="flag" :class="{active:['ACTIVATE','KEEP'].includes(r.action),declined:['ROLLBACK','REJECT','ERROR'].includes(r.action)}">{{actions[r.action]||r.status}}</span><Icon name="chevron"/>
      </UiAction>
    </section>
  </template>
 </div>
</template>
<style src="./research.css"></style>
<style src="./strategy.css"></style>
