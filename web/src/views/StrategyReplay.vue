<script setup>
import { computed,ref } from 'vue'
const props=defineProps(['plan'])
const limit=ref(3)
const modeNames={'deepseek-web':'DeepSeek 联网','qwen-native':'千问联网'}
const dates=computed(()=>[...new Set(props.plan.observations.map(o=>o.day))].sort())
const cut=ref(dates.value[1])
const replay=computed(()=>Object.entries(modeNames).map(([id,name])=>{
 const obs=props.plan.observations.filter(r=>r.mode===id)
 const train=obs.filter(r=>r.day<cut.value), test=obs.filter(r=>r.day>=cut.value)
 const count=(rs,i)=>rs.filter(r=>r.refs.includes(i)).length
 const top=props.plan.pages.map((p,i)=>({...p,i,early:count(train,i),late:count(test,i)}))
  .filter(p=>p.early).sort((a,b)=>b.early-a.early||(a.url<b.url?-1:a.url>b.url?1:0)).slice(0,limit.value)
 const rows=test.map(r=>({...r,match:top.filter(p=>r.refs.includes(p.i))}))
 return {name,top,rows,train:train.length,n:test.length,covered:rows.filter(r=>r.match.length).length,
    links:rows.reduce((s,r)=>s+r.refs.length,0),hits:rows.reduce((s,r)=>s+r.match.length,0)}
}).filter(a=>a.train&&a.n))
const sum=key=>replay.value.reduce((s,r)=>s+r[key],0)
</script>
<template>
 <section class="paper">
  <div class="lineup"><h3>哪些来源值得持续跟踪？</h3><small>已冻结 {{plan.observations.length}} 条联网回答 / {{plan.pages.length}} 个不同网址</small></div>
  <p class="muted-text">{{plan.main}}</p>
  <p v-if="dates.length<2" class="notice">当前快照不足两个采集日，不计算跨日覆盖率。可以在多模型监测中继续采集，用新的改写实验准备下一版本。</p>
  <template v-else>
   <div class="tags">
    <label>从 <WorkSelect class="field-select" v-model="cut"><WorkOption v-for="d in dates.slice(1)" :key="d" :value="d">{{d}}</WorkOption></WorkSelect> 起验证</label>
    <label>每个平台跟踪 <WorkSelect class="field-select" v-model="limit"><WorkOption v-for="n in [1,2,3,4,5,6,8,10]" :key="n" :value="n">{{n}}</WorkOption></WorkSelect> 个网址</label>
   </div>
   <div class="lab-metrics coverage-meters" v-if="replay.length">
    <div v-for="[hits,total,label] in [['covered','n','至少命中一个网址的回答'],['hits','links','命中的引用条目']]" :key="hits">
      <small>{{label}}</small>
      <strong><b>{{sum(total) ? (100 * sum(hits) / sum(total)).toFixed(1)+'%' : '—'}}</b><small>{{sum(hits)}} / {{sum(total)}}</small></strong>
      <md-linear-progress v-if="sum(total)" :value.prop="sum(hits)" :max.prop="sum(total)" :aria-label="label"/>
    </div>
   </div>
   <p v-else>所选日期两侧没有同平台样本。</p>
   <div class="vs">
    <div class="tinted" v-for="m in replay" :key="m.name">
     <h3>{{m.name}}　·　覆盖 {{m.covered}} / {{m.n}}</h3>
     <div class="source" v-for="p in m.top" :key="p.url">
      <a :href="p.url" target="_blank" rel="noopener noreferrer">{{p.title}} ↗</a><br>
      <small>此前 {{p.early}} / {{m.train}}　·　随后 {{p.late}} / {{m.n}}</small>
     </div>
     <UiFold><template #title>逐条核对</template>
      <p v-for="r in m.rows" :key="r.id">A{{r.id}}　{{r.day}}　命中 {{r.match.length}} / {{r.refs.length}} 条引用</p>
     </UiFold>
    </div>
   </div>
   <p class="hint">按北京时间切分，仅用此前真实回答中具有标题的 CITED 引用计数。同频按完整网址排序。覆盖率用于筛选观察对象，不代表品牌曝光率。</p>
  </template>
 </section>
</template>
