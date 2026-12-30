<script setup>
import ExperimentGuide from '@/components/ExperimentGuide.vue'
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { state, runCollect } from '@/store'
import { apiCall } from '@/api'
import { displayTime } from '@/lib/format'
import PageHeading from '@/components/PageHeading.vue'
import Icon from '@/components/Icon.vue'

const router = useRouter()
const items = ref([])
const pendingOrders = computed(() => state.orders.filter(order => order.status === '待处理'))
const requirements = computed(() => [
  {label:'外部渠道发布工单',ready:pendingOrders.value.length>0,detail:'当前有 '+pendingOrders.value.length+' 张待处理工单。'},
  {label:'已登记的公开链接',ready:false,detail:'在发布工单中登记实际发布渠道和可访问的文章链接。'},
  {label:'同条件复测记录',ready:false,detail:'使用相同问题、引擎和模型复测，核对来源链接。'}
])
const busy = ref(false)
const error = ref('')
let request = 0
function openOrders() {
  state.distributionTab = state.orders.length ? '发布工单' : '渠道资源'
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
  <PageHeading v-if="items.length || error || busy" title="公网归因" desc="按发布工单追踪同一问题、引擎及模型的复测结果。">
    <UiAction class="button" :disabled="busy" @click="load()"><Icon name="refresh"/>刷新证据</UiAction>
  </PageHeading>
  <p v-if="error" role="alert">{{ error }}</p>
  <p v-else-if="busy" role="status">正在读取证据…</p>
  <ExperimentGuide v-else-if="!items.length" title="公网归因还没有可追踪的公开链接"
    hint="稿件审核通过后创建工单。登记实际发布的文章链接后，即可追踪复测结果。"
    :checks="requirements" :refresh="load" flow="公网归因流程"
    :steps="['创建发布工单','登记公开链接','同条件复测','核对引用来源']" :current="pendingOrders.length ? 1 : 0"
    empty-history="暂无公网归因记录" history-hint="登记发布链接后，可在这里追踪同题复测结果。">
    <UiAction class="button primary" @click="openOrders">{{state.orders.length?'查看发布工单':'前往精准发稿'}}</UiAction>
  </ExperimentGuide>
  <section v-if="items.length" class="card tracking" aria-label="发布链接追踪">
    <p class="form-help">仅统计登记公网链接后的复测。检索命中和正文链接需逐条核验，不能直接判定模型引用或投放回报。</p>
    <article v-for="row in items" :key="row.order.id">
      <header>
        <span class="status-pill neutral">{{ row.status }}</span>
        <span>工单 #{{ row.order.id }} · {{ row.order.channelName }}</span>
        <div class="tests" v-if="row.questionId && row.order.publicationUrl">
          <UiAction class="button small" :disabled="busy" @click="load(row.questionId)">普通复测</UiAction>
          <UiAction class="button small" :disabled="busy" @click="load(row.questionId,true)">联网复测</UiAction>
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
.tracking > .form-help { padding: 16px var(--panel-pad); margin: 0; background:var(--glass-subtle);border-radius:var(--radius) var(--radius) 0 0 }
.tracking .status-pill { background:var(--glass-control);border:1px solid var(--glass-stroke);border-radius:var(--pill);box-shadow:var(--glass-highlight) }
.tracking article { border-top: 1px solid var(--line); padding: 20px var(--panel-pad); }
.tracking header, .tests { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.tracking header { margin-bottom: 8px; color: var(--muted); font-size: 13px; }
.tests { margin-left: auto; }
.tracking b { font-weight: 600; color: var(--ink); }
.tracking article p { margin: 8px 0; }
.tracking .tally { font-size: 13px; color: var(--muted); }
.tracking .match {
  padding: 12px 16px; border-radius: 16px; font-size: 13px;
  background:var(--glass-control);border:1px solid var(--glass-stroke);box-shadow:var(--glass-highlight)
}
.tracking .match a { color:var(--primary);text-underline-offset:3px }
@media (max-width: 600px) {
  .tracking article, .tracking > .form-help { padding: 14px; }
  .tests { margin-left: 0; }
}
</style>
