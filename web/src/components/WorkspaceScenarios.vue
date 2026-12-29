<script setup>
import { onMounted, ref, computed } from 'vue'
import { apiCall } from '@/api'
import { state, canOperate } from '@/store'

const options = ref(null), error = ref('')
const id = state.brand.id
const count = o => o.samples.filter(s => s.mentioned).length
const rate = o => o.samples.length ? count(o) / o.samples.length : Infinity
const rows = computed(() => [...(options.value || [])].sort((a,b) => rate(a)-rate(b) || b.samples.length-a.samples.length))
onMounted(async () => {
  try { options.value = (await apiCall('/api/optimization/plan?brandId='+id)).options }
  catch (e) { error.value=e.message }
})
</script>

<template>
  <section class="paper workspace-scenarios">
    <h3>{{state.brand.name}} · 监测场景</h3>
    <p class="muted-text">按最近一批有效回答的品牌提及率从低到高排列。可先核实官网材料，再用新题验证。</p>
    <p v-if="error" role="alert">{{error}}</p>
    <p v-else-if="!options" role="status">正在读取监测记录…</p>
    <p v-else-if="!rows.length">暂无记录，请到中立监测添加问题并采集。</p>
    <article v-for="o in rows" :key="o.questionId">
      <div><b>Q{{o.questionId}}　{{o.samples.length ? count(o)+' / '+o.samples.length+' 提及' : '未采集'}}</b>
        <p>{{o.question}}</p>
        <small v-for="s in o.samples" :key="s.responseId">{{s.mode}} · {{s.rank>0?'第 '+s.rank+' 位':s.mentioned?'提及未列位':'未提及'}}</small>
      </div>
      <div v-if="canOperate()" class="actions">
        <RouterLink v-if="o.samples.length" :to="'/rewrite?question='+o.questionId">循证改写</RouterLink>
        <RouterLink :to="'/bench?question='+o.questionId">多平台复测</RouterLink>
      </div>
    </article>
  </section>
</template>

<style scoped>
.workspace-scenarios article { display:flex; gap:16px; align-items:center; justify-content:space-between; padding:18px 0; border-top:1px solid var(--line); font-size:14px; line-height:1.65 }
.workspace-scenarios p { margin:6px 0; overflow-wrap:anywhere }
.workspace-scenarios small { display:inline-block; margin-right:16px; color:var(--muted) }
.actions { display:flex; gap:16px; white-space:nowrap }
.actions a { color:var(--primary); text-decoration:none }
.actions a:hover { text-decoration:underline }
@media(max-width:720px) { .workspace-scenarios article { flex-direction:column; align-items:start } }
</style>
