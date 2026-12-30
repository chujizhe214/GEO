<script setup>
import { onMounted, ref, computed } from 'vue'
import Icon from './Icon.vue'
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
    <header>
      <h3>监测场景 <span v-if="options">{{rows.length}}</span></h3>
      <RouterLink to="/monitoring" @click="state.monitorTab='排名监测'">管理监测问题 <Icon name="arrow" :size="16"/></RouterLink>
    </header>
    <p v-if="rows.some(o=>o.samples.length)" class="muted-text">按最近一批有效回答的品牌提及率从低到高排列。</p>
    <p v-if="error" role="alert">{{error}}</p>
    <p v-else-if="!options" role="status">正在读取监测记录…</p>
    <p v-else-if="!rows.length">还没有监测问题。请先在中立监测中添加问题。</p>
    <article v-for="o in rows" :key="o.questionId">
      <span class="qid">Q{{o.questionId}}</span>
      <div class="detail">
        <p>{{o.question}}</p>
        <small v-for="s in o.samples" :key="s.responseId">{{s.mode}} · {{s.rank>0?'第 '+s.rank+' 位':s.mentioned?'提及未列位':'未提及'}}</small>
      </div>
      <span class="count" :class="{pending:!o.samples.length}">{{o.samples.length ? count(o)+' / '+o.samples.length+' 提及' : '待采集'}}</span>
      <div v-if="canOperate()" class="actions">
        <RouterLink v-if="o.samples.length" :to="'/rewrite?question='+o.questionId">循证改写</RouterLink>
        <RouterLink :to="'/bench?question='+o.questionId">{{o.samples.length?'多模型复测':'选择模型'}} <Icon name="chevron" :size="15"/></RouterLink>
      </div>
    </article>
  </section>
</template>

<style scoped>
header,.actions,.workspace-scenarios a{display:flex;align-items:center;gap:16px;flex-wrap:wrap}
header{justify-content:space-between;margin-bottom:16px}
.workspace-scenarios h3{margin:0}
.workspace-scenarios .actions{gap:8px}
.workspace-scenarios .actions a{
  padding:6px 12px;background:var(--glass-control);border:1px solid var(--glass-stroke);
  border-radius:var(--pill);box-shadow:var(--glass-highlight);font-size:13px
}
.workspace-scenarios .actions a:hover{background:var(--glass-hover);text-decoration:none}
h3 span{font-size:13px;font-weight:500;color:var(--muted);margin-left:4px}
.workspace-scenarios a{display:inline-flex;gap:6px;color:var(--primary);font-size:14px;font-weight:550}
article{display:grid;grid-template-columns:max-content minmax(0,1fr) max-content max-content;align-items:center;
  gap:16px;padding:16px 0;border-top:1px solid var(--line);font-size:14px;line-height:22px}
article:last-child{padding-bottom:0}
.qid{font:500 12px/22px var(--mono);color:var(--muted);min-width:28px;justify-self:start;
  background:var(--glass-subtle);padding:0 8px;border-radius:var(--pill);box-shadow:var(--glass-highlight)}
.detail p{margin:0}
.detail small{color:var(--muted);display:inline-block;margin-right:16px}
.count{padding:2px 8px;font-size:12px;line-height:18px;border:1px solid var(--glass-stroke);border-radius:var(--pill);color:var(--primary);background:var(--glass-control);box-shadow:var(--glass-highlight)}
.count.pending{color:var(--muted);background:var(--surface-soft)}
.actions{justify-self:end}
@container work (max-width:760px){
  header{margin-bottom:8px;gap:8px}
  article{grid-template-columns:minmax(0,1fr) auto;gap:8px;padding:12px 0}
  .detail{grid-column:1/-1}
  .count{grid-area:1/2}
  .actions{grid-column:1/-1;gap:16px;justify-self:start}
  .workspace-scenarios a{min-height:44px}
}
</style>
