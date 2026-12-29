<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiCall } from '@/api'
import { displayTime } from '@/lib/format'
import { canEdit, canOperate, state, openBrand, agentKnowledge } from '@/store'
import { openModal, toast } from '@/ui'
import ResponsesModal from '@/components/modals/ResponsesModal.vue'
import PageHeading from '@/components/PageHeading.vue'

const router = useRouter()
const route = useRoute()
const brand = computed(() => state.brand?.id)
const tasks = ref([])
const question = ref(null)
const busy = ref(false)
const materials = ref([])
const selected = ref(null)
const source = ref({})
const options = computed(() => state.questions.filter(q => q.realSample > 0).slice().sort((a,b) => a.mentionRate - b.mentionRate))
const post = (url, fields) => apiCall('/api/' + url, { method: 'POST', body: JSON.stringify({brandId: brand.value, ...fields}) })

async function refresh() {
  const id = brand.value
  if (!id) return
  const [list, entries] = await Promise.all([apiCall('/api/tasks?brandId=' + id), agentKnowledge()])
  if (id !== brand.value) return
  tasks.value = list
  materials.value = entries.filter(k => k.url)
}
watch(brand, () => {
  tasks.value = []
  materials.value = []
  source.value = {}
  selected.value = null
  question.value = options.value.find(x => x.id === Number(route.query.question))?.id ?? options.value[0]?.id
  refresh().catch(e => toast(e.message, 'error'))
}, {immediate:true})

async function perform(fn) {
  if (busy.value) return
  busy.value = true
  try { await fn() }
  catch(e) { toast(e.message, 'error') }
  finally { busy.value = false }
}
async function create() {
  await post('tasks', {questionId:question.value})
  await refresh()
  toast('已锁定最近 30 天的有效回答，同一批证据沿用原任务')
}
async function upload() {
  const id = brand.value
  await post('materials', source.value)
  if (id !== brand.value) return
  source.value = {}
  await refresh()
  toast('资料已保存至当前品牌知识库')
}
async function evidence(t) {
  const id = brand.value
  const items = await apiCall('/api/tasks/' + t.id + '/evidence?brandId=' + id)
  if (brand.value === id) openModal(ResponsesModal,{ items })
}
async function write(t) {
  const id = brand.value
  let articleId = t.articleId
  if (!articleId) {
    if (!confirm('确认将品牌、问题、监测摘要和所选授权资料发给 DeepSeek？会产生一次 API 调用费用，生成的草稿需人工核验。')) return
    articleId = (await post('tasks/'+t.id+'/draft',{knowledgeId:selected.value, confirmed:true})).id
    if (brand.value !== id) return
    await openBrand(state.brand)
  }
  if (brand.value !== id) return
  state.selectedDoc = state.documents.findIndex(doc => doc.id === articleId)
  state.writingTab = '稿件工作台'
  await router.push({name:'writing'})
}
</script>

<template>
  <PageHeading title="优化任务" :desc="state.brand?.name + ' · 锁定监测回答，核对资料并起草稿件'">
    <button class="button" :disabled="busy" @click="perform(refresh)">刷新任务</button>
  </PageHeading>
  <article class="card task-setup">
    <div v-if="canOperate()" class="card-body">
      <h2 class="card-title">选择优化问题</h2>
      <p class="form-help">按提及率从低到高排列。创建任务时锁定近 30 天的有效回答。</p>
      <div class="actions">
        <select v-if="options.length" class="select" v-model="question" aria-label="监控问题">
          <option v-for="q in options" :key="q.id" :value="q.id">{{ q.mentionRate }}% · {{ q.text }}</option>
        </select>
        <button class="button primary" v-if="options.length" :disabled="busy || !question" @click="perform(create)">创建优化任务</button>
        <button class="button" v-else @click="router.push('/monitoring')">前往监测采集</button>
      </div>
    </div>
    <div class="card-body">
      <details>
        <summary>录入授权资料 · {{ materials.length }} 条可用来源</summary>
        <form class="material" @submit.prevent="perform(upload)">
          <input class="input" placeholder="资料标题" aria-label="资料标题" required maxlength="100" v-model="source.title">
          <input class="input" type="url" placeholder="原始来源 https://" aria-label="原始来源网址" required v-model="source.sourceUrl">
          <textarea class="textarea" rows="4" placeholder="只录入有权使用、已核对的原文片段" aria-label="原文片段" required maxlength="2000" v-model="source.excerpt"></textarea>
          <button class="button" :disabled="busy">保存到品牌知识库</button>
        </form>
      </details>
      <div v-if="canEdit()" class="actions">
        <label>写稿依据</label>
        <select v-model="selected" class="select" aria-label="写稿资料">
          <option :value="null">仅使用任务监测摘要</option>
          <option v-for="k in materials" :key="k.id" :value="k.id">{{ k.title }}</option>
        </select>
      </div>
    </div>
  </article>
  <div class="mt-16 form-help" v-if="busy" role="status">正在处理，请稍候…</div>
  <section class="card task-ledger" aria-label="优化任务记录" v-if="tasks.length">
    <article v-for="t in tasks" :key="t.id">
      <header>
        <span class="status-pill neutral">{{ state.documents.find(d => d.id === t.articleId)?.status || '待编辑起草' }}</span>
        <small>任务 #{{ t.id }} · {{ t.owner }} · {{ displayTime(t.createdAt) }}</small>
      </header>
      <h2 class="card-title">{{ t.question }}</h2>
      <p>{{ t.summary }}</p>
      <div class="actions">
        <button class="table-action" :disabled="busy" @click="perform(() => evidence(t))">查看锁定回答 · {{ t.responseIds.length }} 条</button>
        <button class="button small" v-if="canEdit() && !t.articleId" @click="router.push({name:'agent', query:{task:t.id,question:t.questionId}})">Agent 调研写稿</button>
        <button class="button small" :disabled="busy" v-if="t.articleId || canEdit()" @click="perform(() => write(t))">{{ t.articleId ? '查看稿件' : '生成内部简报' }}</button>
      </div>
    </article>
  </section>
  <p v-else class="form-help mt-16">暂无任务。由品牌运营选定问题后，内容编辑可以在这里查看证据并起草。</p>
</template>

<style scoped>
.actions {display:flex; flex-wrap:wrap; align-items:center; gap:12px;margin-top:14px}
.actions select {max-width:100%; min-width:0;flex:1 1 250px;text-overflow:ellipsis}
.material {display:grid;gap:10px;margin-top:14px}
.material button {justify-self:start}
summary {cursor:pointer;font-weight:600}
.task-setup .card-body + .card-body {border-top:1px solid var(--line)}
.task-ledger {margin-top:16px}
.task-ledger article {padding:20px 22px;overflow-wrap:anywhere}
.task-ledger article + article {border-top:1px solid var(--line)}
.task-ledger header {display:flex;flex-wrap:wrap;align-items:center;gap:6px 12px;margin-bottom:10px}
.task-ledger header small {color:var(--muted);font-size:12px}
.task-ledger p {font-size:14px;line-height:1.8;margin:8px 0 0;color:var(--muted)}
.task-ledger .table-action {margin-right:auto;font-size:13px}
@media(max-width:600px){.task-ledger article{padding:14px}}
</style>
