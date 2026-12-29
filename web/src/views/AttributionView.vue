<script setup>
import { ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { state, runCollect } from '@/store'
import { apiCall } from '@/api'
import { displayTime } from '@/lib/format'
import PageHeading from '@/components/PageHeading.vue'

const router = useRouter()
const items = ref([])
const busy = ref(false)
const error = ref('')
let request = 0
function openOrders() {
  state.distributionTab = '发布工单'
  router.push({ name: 'distribution' })
}

async function load(questionId, web = false) {
  const brandId = state.brand?.id
  if (!brandId) return
  const token = ++request
  busy.value = true
  error.value = ''
  try {
    if (questionId) await runCollect(questionId, web)
    if (token !== request) return
    const rows = await apiCall('/api/orders/attribution?brandId=' + brandId)
    if (token === request) items.value = rows
  } catch (e) {
    if (token === request) error.value = e.message
  } finally {
    if (token === request) busy.value = false
  }
}
watch(() => state.brand?.id, () => { items.value = []; load() }, { immediate: true })
</script>

<template>
  <PageHeading title="公网归因" desc="按发布工单追踪同一问题、引擎及模型的复测结果。">
    <button class="button" :disabled="busy" @click="load()">刷新证据</button>
  </PageHeading>
  <p v-if="error" role="alert">{{ error }}</p>
  <p v-else-if="busy" role="status">正在读取证据…</p>
  <div v-else-if="!items.length" class="card empty-state">
    <h3>暂无可追踪的发布工单</h3>
    <p>稿件审核通过后创建工单，登记实际发布的文章链接，才能开始追踪。</p>
    <button v-if="state.orders.length" class="button mt-16" @click="openOrders">查看发布工单</button>
    <button v-else class="button mt-16" @click="router.push('/tasks')">查看优化任务</button>
  </div>
  <section v-if="items.length" class="card tracking" aria-label="发布链接追踪">
    <p class="form-help">仅统计登记公网链接后的复测。检索命中和正文链接需逐条核验，不能直接判定模型引用或投放回报。</p>
    <article v-for="row in items" :key="row.order.id">
      <header>
        <span class="status-pill neutral">{{ row.status }}</span>
        <span>工单 #{{ row.order.id }} · {{ row.order.channelName }}</span>
        <div class="tests" v-if="row.questionId && row.order.publicationUrl">
          <button class="button small" :disabled="busy" @click="load(row.questionId)">普通复测</button>
          <button class="button small" :disabled="busy" @click="load(row.questionId,true)">联网复测</button>
        </div>
      </header>
      <h2 class="card-title">{{ row.order.articleTitle }}</h2>
      <p>{{ row.question }}</p>
      <p v-if="row.order.publicationUrl" class="form-help">{{ displayTime(row.order.resolvedAt) }} 登记 · {{ row.order.publicationUrl }}</p>
      <p class="tally">同条件复测 <b>{{ row.retests }}</b> 条　记录链接 <b>{{ row.links }}</b> 条　匹配 <b>{{ row.matches.length }}</b> 条</p>
      <p v-for="item in row.matches" :key="item.responseId + item.url" class="match">
        回答 #{{ item.responseId }} · {{ item.engine }} · {{ item.origin === 'CITED' ? '模型标注' : item.origin === 'SEARCH_RESULT' ? '搜索结果' : item.origin === 'TEXT_URL' ? '正文链接' : '来源未分类' }} · {{ item.url }}
      </p>
    </article>
  </section>
</template>

<style scoped>
.empty-state p { font-size: 13px; }
.tracking { font-size: 14px; line-height: 1.7; overflow-wrap: anywhere; }
.tracking > .form-help { padding: 14px 20px; margin: 0; }
.tracking article { border-top: 1px solid var(--line); padding: 18px 20px; }
.tracking header, .tests { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.tracking header { margin-bottom: 8px; color: var(--muted); font-size: 13px; }
.tests { margin-left: auto; }
.tracking b { font-weight: 600; color: var(--ink); }
.tracking article p { margin: 8px 0; }
.tracking .tally { font-size: 13px; color: var(--muted); }
.tracking .match { background: var(--surface-soft); padding: 10px 12px; border-radius: var(--radius-sm); font-size: 13px; }
@media (max-width: 600px) {
  .tracking article, .tracking > .form-help { padding: 14px; }
  .tests { margin-left: 0; }
}
</style>
