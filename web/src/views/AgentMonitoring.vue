<script setup>
import { computed, ref, watch } from 'vue'
import { apiCall } from '@/api'
import { displayTime } from '@/lib/format'
import { state } from '@/store'

const props = defineProps({ plan: { type:Object,required:true } })
const view = ref(null), error = ref('')
watch(() => [state.brand.id, props.plan.id], async ([brand,plan],prev,cleanup) => {
  let cancelled=false
  cleanup(()=>{cancelled=true})
  view.value=null
  error.value=''
  try {
    const data=await apiCall('/api/strategy/monitor?brandId='+brand+'&planId='+plan)
    if(!cancelled) view.value=data
  } catch(e){if(!cancelled) error.value=e.message}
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
  <section v-if="view || error" class="web-followup">
    <div class="auto-line">
      <h3>同题联网复测</h3>
      <RouterLink v-if="view" :to="'/bench?question='+view.questionId">前往多平台监测 →</RouterLink>
    </div>
    <p v-if="error" role="alert">{{error}}</p>
    <template v-else>
      <p class="question">Q{{view.questionId}}　{{view.question}}</p>
      <div class="table-wrap" v-if="grouped.length">
        <table>
          <thead><tr><th>联网引擎</th><th>冻结时品牌提及</th><th>后续品牌提及</th><th>后续明确位次</th><th>后续目标产品提及</th></tr></thead>
          <tbody><tr v-for="g in grouped" :key="g.key">
            <th>{{g.name}}<small>{{g.model}}</small></th><td>{{count(g.before,'brand')}}</td>
            <td>{{count(g.after,'brand')}}</td><td>{{ranks(g.after)}}</td><td>{{count(g.after,'product')}}</td>
          </tr></tbody>
        </table>
      </div>
      <details v-if="view.checks.length"><summary>逐条核对联网记录（{{view.checks.length}}）</summary>
        <div v-for="s in view.checks" :key="s.id" class="entry">
          <small>A{{s.id}} · {{s.baseline?'冻结样本':'后续复测'}} · {{s.model}} · {{displayTime(s.at)}}</small>
          <p>{{s.line || (s.brand?'提及品牌':'未提及品牌')}}</p>
        </div>
      </details>
      <p class="scope">仅统计相同原题下成功的联网回答。品牌提及可能指其他产品。联网回答未接入本机知识库，波动不能归因于改写。</p>
    </template>
  </section>
</template>

<style scoped>
.web-followup { padding:24px 0; border-top:1px solid var(--line); font-size:14px; line-height:1.7; min-width:0 }
.web-followup h3 { margin:0; font-size:16px }
.web-followup small { display:block; color:var(--muted); font-weight:400 }
.web-followup .question { margin:12px 0; overflow-wrap:anywhere }
.web-followup .table-wrap { overflow:auto }
.web-followup table { width:100%; border-collapse:collapse; font-variant-numeric:tabular-nums; text-align:left }
.web-followup th,.web-followup td { padding:10px 12px 10px 0; white-space:nowrap; border-bottom:1px solid var(--line) }
.web-followup thead th { color:var(--muted); font-size:12px; font-weight:500 }
.web-followup details { margin:12px 0; font-size:13px }
.web-followup summary { cursor:pointer }
.web-followup .entry { padding-top:10px; overflow-wrap:anywhere }
.web-followup .entry p { margin:0 }
</style>
