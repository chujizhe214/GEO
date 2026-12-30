<script setup>
import { computed, ref, watch } from 'vue'
import { apiCall } from '@/api'
import { displayTime } from '@/lib/format'
import { state } from '@/store'

const props = defineProps({ plan: { type:Object,required:true } })
const view = ref(null), error = ref('')
const brief = ref(null), issue = ref(''), focus = ref(null)
const samples = computed(() => (view.value?.checks || []).filter(s => brief.value?.observations.includes(s.id)).sort((a,b)=>a.id-b.id))
const current = computed(() => samples.value.find(s=>s.id===focus.value))
const analysis = computed(() => brief.value?.analysis)
watch(() => [state.brand.id, props.plan.id, props.plan.digest], async ([brand,plan,digest],prev,cleanup) => {
  let cancelled=false
  cleanup(()=>{cancelled=true})
  view.value=null
  brief.value=null
  error.value=''
  issue.value=''
  const query='?brandId='+brand+'&planId='+plan
  const [monitor, summary]=await Promise.allSettled([
    apiCall('/api/strategy/monitor'+query),
    apiCall('/api/strategy/agent/brief'+query+'&digest='+encodeURIComponent(digest))
  ])
  if(cancelled)return
  if(monitor.status==='rejected'){error.value=monitor.reason.message;return}
  view.value=monitor.value
  if(summary.status==='rejected'){issue.value=summary.reason.message;return}
  const data=summary.value
  const rows=view.value.checks.filter(s=>data.observations.includes(s.id))
  if(data.digest!==digest || rows.length!==data.observations.length || rows.filter(s=>s.product).length!==data.analysis.targetMentions){
    issue.value='快照与监测记录不一致，已停止展示缺口分析。'
    return
  }
  brief.value=data
  focus.value=(rows.find(s=>s.product) || rows.find(s=>s.brand) || rows[0])?.id
},{immediate:true})

const count = (rows,key) => rows.length ? rows.filter(r=>r[key]).length+'/'+rows.length : '—'
const grouped=computed(()=>{
  const map=new Map()
  for(const item of view.value?.checks || []){
    const key=item.platform+' / '+item.model
    if(!map.has(key))map.set(key,{key,name:item.platform==='deepseek-web'?'DeepSeek 联网':'千问联网',model:item.model,before:[],after:[]})
    map.get(key)[item.baseline?'before':'after'].push(item)
  }
  return [...map.values()].sort((a,b)=>a.key.localeCompare(b.key))
})
const ranks = rows => [...rows].reverse().filter(r=>r.rank).map(r=>'第 '+r.rank+' 位').join('、') || '—'
</script>

<template>
  <section v-if="view || error" class="paper web-followup">
    <div v-if="analysis" class="gap-summary">
      <h3>推荐缺口 · {{plan.vehicle}}</h3>
      <p>冻结时的 {{analysis.observations}} 条回答中，{{samples.filter(s=>s.brand).length}} 条提及品牌，{{analysis.targetMentions}} 条提及目标型号。</p>
      <div class="audit-grid">
        <div>
          <b>历史联网样本</b>
          <div class="sample-list">
            <UiAction v-for="s in samples" :key="s.id" :aria-pressed="focus===s.id" @click="focus=s.id">
              A{{s.id}} · {{s.product?'型号':s.brand?'品牌':'未提及'}}
            </UiAction>
          </div>
          <template v-if="current">
            <small>{{current.model}} · A{{current.id}} · {{displayTime(current.at)}}</small>
            <p>{{current.line || '未找到目标品牌的推荐行。'}}</p>
          </template>
        </div>
        <div>
          <b>原文未覆盖的词项</b>
          <p>{{analysis.missing.join('、') || '已覆盖本次提取的词项'}}</p>
          <small>对照 {{analysis.evidence.length}} 条来源摘录。竞品共现用于定位差异，不代表推荐原因。</small>
          <p v-for="r in analysis.rivals" :key="r.name">{{r.name}} · {{r.mentions}} 次　{{r.aspects.join('、') || '无共同词项'}}</p>
        </div>
      </div>
    </div>
    <p v-else-if="issue" role="alert">{{issue}}</p>
    <div class="auto-line">
      <h3>反馈监测 · 同题联网复测</h3>
      <RouterLink v-if="view" :to="'/bench?question='+view.questionId">前往多平台监测 →</RouterLink>
    </div>
    <p v-if="error" role="alert">{{error}}</p>
    <template v-else>
      <p class="question">Q{{view.questionId}}　{{view.question}}</p>
      <div class="table-wrap" v-if="grouped.length">
        <UiTable>
          <thead><tr><th>联网引擎</th><th>冻结时品牌提及</th><th>后续品牌提及</th><th>后续明确位次</th><th>后续目标产品提及</th></tr></thead>
          <tbody><tr v-for="g in grouped" :key="g.key">
            <th>{{g.name}}<small>{{g.model}}</small></th><td>{{count(g.before,'brand')}}</td>
            <td>{{count(g.after,'brand')}}</td><td>{{ranks(g.after)}}</td><td>{{count(g.after,'product')}}</td>
          </tr></tbody>
        </UiTable>
      </div>
      <UiFold v-if="view.checks.length"><template #title>逐条核对联网记录（{{view.checks.length}}）</template>
        <div v-for="s in view.checks" :key="s.id" class="entry">
          <small>A{{s.id}} · {{s.baseline?'冻结样本':'后续复测'}} · {{s.model}} · {{displayTime(s.at)}}</small>
          <p>{{s.line || (s.brand?'提及品牌':'未提及品牌')}}</p>
        </div>
      </UiFold>
      <p class="scope">仅统计相同原题下成功的联网回答。品牌提及可能指其他产品。联网回答未接入本机知识库，波动不能归因于改写。</p>
    </template>
  </section>
</template>

<style scoped>
.web-followup { font-size:14px; line-height:1.7; min-width:0 }
.web-followup h3 { margin:0; font-size:16px }
.web-followup small { display:block; color:var(--muted); font-weight:400 }
.web-followup .question { margin:12px 0; overflow-wrap:anywhere }
.web-followup .table-wrap { overflow:auto }
.web-followup table { width:100%; border-collapse:collapse; font-variant-numeric:tabular-nums; text-align:left }
.web-followup th,.web-followup td { padding:10px 12px; white-space:nowrap; border-bottom:1px solid var(--line) }
.web-followup thead th { color:var(--muted); font-size:12px; font-weight:500 }
.web-followup .fold-panel { margin:12px 0; font-size:13px }
.web-followup .fold-title { cursor:pointer }
.web-followup .entry { padding-top:10px; overflow-wrap:anywhere }
.web-followup .entry p { margin:0 }
.gap-summary{margin-bottom:16px;padding-bottom:16px;border-bottom:1px solid var(--line);overflow-wrap:anywhere}
.gap-summary p{margin:8px 0}
.sample-list{display:flex;flex-wrap:wrap;gap:6px;margin:10px 0}
.sample-list button{padding:8px 12px;border-radius:var(--pill);background:var(--glass-control);border:1px solid var(--glass-stroke);font-size:13px}
.sample-list button[aria-pressed=true]{background:var(--accent-fill);color:#fff}
@media(max-width:900px){.sample-list button{min-height:44px}}
</style>
