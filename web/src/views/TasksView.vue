<script setup>
import ContentDialog from './ContentDialog.vue'
import Icon from '@/components/Icon.vue'
import { confirmAction } from '@/lib/confirm'
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiCall } from '@/api'
import { displayTime } from '@/lib/format'
import { canEdit, canOperate, state, openBrand, agentKnowledge } from '@/store'
import { openModal, toast } from '@/ui'
import ResponsesModal from '@/components/modals/ResponsesModal.vue'

const router = useRouter()
const route = useRoute()
const brand = computed(() => state.brand?.id)
const tasks = ref([])
const question = ref(null)
const busy = ref(false)
const materials = ref([])
const selected = ref(null)
const source = ref({})
const formError = ref('')
const options = computed(() => state.questions.filter(q => q.realSample > 0).slice().sort((a,b) => a.mentionRate - b.mentionRate))
const entryOpen = ref(false)
const detail = ref(null)
const showLocator = ref(false)
const desktop = window.matchMedia('(min-width: 1280px)')
const inHeader = ref(desktop.matches)
function moveTools() { inHeader.value = desktop.matches }
desktop.addEventListener('change', moveTools)
onBeforeUnmount(() => desktop.removeEventListener('change', moveTools))
watch(() => route.query.materials, mode => { entryOpen.value = mode === 'add' }, { immediate:true })
function closeEntry() {
  entryOpen.value = false
  if (route.query.materials === 'add') {
    const query = { ...route.query }
    delete query.materials
    router.replace({ query })
  }
}
function shortTime(value) {
  const date = new Date(value)
  if (!value || Number.isNaN(date.valueOf())) return displayTime(value)
  return date.toLocaleString('sv-SE', { year:'numeric', month:'2-digit', day:'2-digit', hour:'2-digit', minute:'2-digit' })
}
const statuses = computed(() => new Map(state.documents.map(d => [d.id, d.status])))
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
  detail.value = null
  materials.value = []
  source.value = {}
  formError.value = ''
  selected.value = null
  question.value = options.value.find(x => x.id === Number(route.query.question))?.id ?? options.value[0]?.id
  if (route.query.question && question.value) focusQuestion(question.value)
  refresh().catch(e => toast(e.message, 'error'))
}, {immediate:true})

async function focusQuestion(id) {
  await nextTick()
  document.getElementById('task-q-' + id)?.scrollIntoView({ block: 'nearest' })
}
async function perform(fn) {
  if (busy.value) return
  busy.value = true
  try { await fn() }
  catch(e) { toast(e.message, 'error') }
  finally { busy.value = false }
}
async function create(questionId) {
  await post('tasks', {questionId})
  await refresh()
  toast('已锁定最近 30 天的有效回答，同一批证据沿用原任务')
}
async function upload() {
  if (!source.value.title?.trim()) {
    formError.value = '请填写资料标题'
    return
  }
  let url
  try { url = new URL(source.value.sourceUrl) } catch { /* below */ }
  if (!url || !['https:', 'http:'].includes(url.protocol)) {
    formError.value = '请填写完整的来源网址，以 https:// 或 http:// 开头'
    return
  }
  if (!source.value.excerpt?.trim()) {
    formError.value = '请填写已核对的原文片段'
    return
  }
  formError.value = ''
  const id = brand.value
  await post('materials', source.value)
  if (id !== brand.value) return
  source.value = {}
  await refresh()
  closeEntry()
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
    if (!await confirmAction('确认生成内部简报？', '确认将品牌、问题、监测摘要和所选授权资料发给 DeepSeek？会产生一次 API 调用费用，生成的草稿需人工核验。', '生成简报')) return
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
  <div class="task-space">
    <Teleport defer to="#page-tools" :disabled="!inHeader">
      <div class="task-tools">
        <UiAction class="button primary" aria-haspopup="dialog" @click="entryOpen=true">录入授权资料</UiAction>
      </div>
    </Teleport>

    <section v-if="canOperate() && options.length" class="candidates">
      <header>
        <h2>待优化问题</h2>
        <span>创建时锁定近30天有效回答</span>
        <UiAction v-if="options.length>1" variant="icon" :aria-pressed="showLocator"
                  title="定位监测问题" aria-label="定位监测问题" @click="showLocator=!showLocator"><Icon name="search"/></UiAction>
      </header>
      <WorkSelect v-if="showLocator" searchable v-model="question" aria-label="定位监测问题" @change="focusQuestion">
        <WorkOption v-for="q in options" :key="q.id" :value="q.id" :label="'Q'+q.id+' '+q.text">Q{{ q.id }} · {{ q.text }}</WorkOption>
      </WorkSelect>
      <div class="task-grid">
        <UiTable>
          <thead><tr><th>问题</th><th>提及率</th><th>有效回答</th><th>创建任务</th></tr></thead>
          <tbody>
            <tr v-for="q in options" :key="q.id" :id="'task-q-'+q.id" :class="{located:(showLocator || route.query.question) && q.id===question}">
              <td><UiAction class="question-link" :aria-pressed="question===q.id" :title="'Q'+q.id+' '+(q.category || '')" @click="question=q.id">{{ q.text }}</UiAction></td>
              <td data-label="提及率" :class="{ low:q.mentionRate<30 }">{{ q.mentionRate }}%</td>
              <td data-label="有效回答">{{ q.realSample }} 条</td>
              <td><UiAction class="button small create-task" :disabled="busy" @click="perform(() => create(q.id))">创建任务</UiAction></td>
            </tr>
          </tbody>
        </UiTable>
      </div>
    </section>
    <WorkspaceGuide v-else-if="canOperate()" title="还没有可用于优化的回答" icon="list"
      hint="先采集模型回答，再选择提及率较低的问题创建任务。"
      action="前往中立监测" to="/monitoring" @navigate="state.monitorTab='排名监测'"/>
    <WorkspaceGuide v-else-if="canEdit() && !tasks.length" icon="list" title="还没有分配的任务"
      hint="运营选定问题后，可在这里查看证据或前往循证写作新建稿件。" to="/writing" action="前往循证写作"/>

    <div v-if="busy" class="form-help" role="status">正在处理，请稍候…</div>
    <section class="task-ledger" aria-label="已有任务">
      <header>
        <h2>已有任务</h2>
        <UiAction variant="icon" title="刷新任务" aria-label="刷新任务" :disabled="busy" @click="perform(refresh)"><Icon name="refresh"/></UiAction>
      </header>
      <div v-if="!tasks.length" class="no-tasks">暂无任务</div>
      <div v-else class="task-grid">
        <UiTable>
          <thead><tr><th>问题</th><th>负责人</th><th>时间</th><th>状态</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="t in tasks" :key="t.id">
              <td>{{ t.question }}</td>
              <td data-label="负责人">{{ t.owner }}</td>
              <td class="task-time">{{ shortTime(t.createdAt) }}</td>
              <td class="task-status"><span class="status-pill" :class="{
                'draft': statuses.get(t.articleId)==='草稿',
                'danger': statuses.get(t.articleId)==='已退回',
                'warning': statuses.get(t.articleId)==='待审核',
                'success': statuses.get(t.articleId)==='已通过'
              }">{{ statuses.get(t.articleId) || '待写稿' }}</span></td>
              <td><UiAction class="table-action" aria-haspopup="dialog" @click="detail=t">查看详情</UiAction></td>
            </tr>
          </tbody>
        </UiTable>
      </div>
    </section>

    <ContentDialog v-if="entryOpen" title="录入授权资料" @close="closeEntry">
      <UiForm class="material" novalidate @submit.prevent="perform(upload)" @input="formError=''">
        <p>当前品牌共用 · 已有 {{ materials.length }} 条可用来源</p>
        <label>资料标题<UiField class="input" aria-label="资料标题" placeholder="例如，产品说明书" required maxlength="100" v-model.trim="source.title"/></label>
        <label>原始来源网址<UiField class="input" aria-label="原始来源网址" type="url" placeholder="https://" required v-model.trim="source.sourceUrl"/></label>
        <label>已核对的原文片段<UiField multiline class="textarea" aria-label="已核对的原文片段" rows="4" placeholder="只录入有权使用、已核对的片段，最多 2000 字" required maxlength="2000" v-model="source.excerpt"/></label>
        <p v-if="formError" class="error" role="alert">{{ formError }}</p>
        <div class="task-actions">
          <UiAction class="button" @click="closeEntry">取消</UiAction>
          <UiAction type="submit" class="button primary" :disabled="busy">保存授权资料</UiAction>
        </div>
      </UiForm>
    </ContentDialog>

    <ContentDialog v-if="detail" :title="'优化任务 #'+detail.id" @close="detail=null">
      <div class="task-detail">
        <b>{{ detail.question }}</b>
        <p>{{ detail.owner }} · {{ displayTime(detail.createdAt) }} · {{ statuses.get(detail.articleId) || '待写稿' }}</p>
        <p class="summary">{{ detail.summary }}</p>
        <UiAction class="table-action" :disabled="busy" @click="perform(() => evidence(detail))">查看锁定回答 · {{ detail.responseIds.length }} 条</UiAction>
        <template v-if="canEdit() && !detail.articleId">
          <label for="task-source">写稿依据</label>
          <WorkSelect id="task-source" v-model="selected" aria-label="写稿资料" nullable>
            <WorkOption value="__none__">仅使用任务监测摘要</WorkOption>
            <WorkOption v-for="k in materials" :key="k.id" :value="k.id">{{ k.title }}</WorkOption>
          </WorkSelect>
        </template>
        <div v-if="detail.articleId || canEdit()" class="task-actions">
          <UiAction class="button" v-if="canEdit() && !detail.articleId" @click="router.push({name:'agent', query:{task:detail.id,question:detail.questionId}})">Agent 调研写稿</UiAction>
          <UiAction class="button primary" :disabled="busy" @click="perform(() => write(detail))">{{ detail.articleId ? '查看稿件' : '生成内部简报' }}</UiAction>
        </div>
      </div>
    </ContentDialog>
  </div>
</template>

<style scoped>
:global(.desk #workspace.view[data-page=tasks]){width:100%;padding:28px 32px}
.task-space{display:grid;grid-template-columns:minmax(0,1fr);gap:32px;max-width:1440px;margin:auto;font-variant-numeric:tabular-nums}
.task-space header,.task-tools,.task-actions{display:flex;align-items:center;flex-wrap:wrap;gap:8px 12px}
.task-tools .primary{--md-filled-button-leading-space:20px;--md-filled-button-trailing-space:20px;--md-filled-button-label-text-size:13px}
.task-space header .material-action{margin-left:auto}
.no-tasks{padding:28px 24px;color:var(--muted);font-size:14px;text-align:center}
@media(min-width:901px){
 .task-space header .material-action{margin-block:-7px}
 .task-tools .primary{--md-filled-button-container-height:36px}
 .candidates .create-task{--md-outlined-button-container-height:32px}
}
.task-space header{margin-bottom:16px;color:var(--muted);font-size:14px}
.task-space h2{font-size:18px;line-height:26px;font-weight:600;margin:0;color:var(--ink)}
.candidates .work-select{width:100%;margin-bottom:14px}
.task-grid,.no-tasks{
 background:var(--glass-panel);border:1px solid var(--glass-stroke);border-radius:24px;box-shadow:var(--glass-shadow);
 -webkit-backdrop-filter:var(--glass-blur);backdrop-filter:var(--glass-blur);overflow:hidden
}
.task-grid table{table-layout:fixed;font-size:14px}
.task-grid th{padding:14px 24px;font-weight:500;font-size:13px;line-height:18px;background:color-mix(in srgb,var(--surface) 40%,transparent);color:var(--muted);border-color:var(--line)}
.task-grid td{padding:16px 24px;white-space:normal;overflow-wrap:anywhere;line-height:22px}
.task-grid td:first-child{font-size:15px;line-height:24px}
.task-grid tr:not(:last-child) td{border-bottom:1px solid color-mix(in srgb,var(--line) 76%,transparent)}
.task-grid tbody tr:hover{background:var(--glass-subtle)}
.task-grid :is(td,th):last-child{text-align:right}
.candidates th:not(:first-child){width:112px}
.candidates th:last-child{width:144px}
.candidates .low{color:var(--red);font-weight:550}
.candidates .located{background:var(--primary-soft)}
.question-link{text-align:left;line-height:1.6;font-size:15px;overflow-wrap:anywhere}
.question-link:hover{color:var(--primary)}
.create-task{--md-outlined-button-label-text-color:var(--primary);--md-outlined-button-label-text-size:13px;--md-outlined-button-leading-space:17px;--md-outlined-button-trailing-space:17px}
.task-ledger th:not(:first-child){width:112px}
.task-ledger th:nth-child(3){width:176px}
.task-ledger th:last-child{width:128px}
.task-ledger .table-action{padding:2px 8px;border-radius:999px}
.task-time{font:500 12px/1.6 var(--mono);color:var(--muted)}
.task-status .status-pill{border:1px solid var(--glass-stroke);padding:2px 12px;line-height:16px;border-radius:999px}
.task-status .status-pill:not(.draft,.danger,.warning,.success){color:var(--muted);background:var(--fill-2)}
.task-status .status-pill.draft{color:var(--primary);background:var(--selected);border-color:color-mix(in srgb,var(--primary) 18%,transparent)}
.task-status .status-pill.warning{border-color:color-mix(in srgb,var(--orange) 20%,transparent)}
.material,.task-detail{display:grid;gap:14px;grid-template-columns:minmax(0,1fr)}
.material label{display:grid;min-width:0;gap:6px}
.material p,.task-detail p{color:var(--muted);margin:0}
.material .error{color:var(--red)}
.task-detail .summary{white-space:pre-line;color:var(--ink)}
.task-detail .table-action{justify-self:start}
.task-actions{justify-content:flex-end}
@media(max-width:900px){
 :global(.desk #workspace.view[data-page=tasks]){padding:16px}
 .task-space{gap:24px}
 .task-grid :is(th,td){padding-inline:12px}
 .task-detail .table-action{min-height:44px}
}
@container work (max-width:760px){
 .task-space{gap:16px}
 .task-grid,.no-tasks{border-radius:18px}
 .task-grid table,.task-grid tbody{display:block;min-width:0}
 .task-grid thead{display:none}
 .task-grid tr{display:grid;grid-template-columns:minmax(0,1fr) auto;gap:8px 12px;padding:14px;align-items:center}
 .task-grid tr td,.task-grid tr:not(:last-child) td{padding:0;border:0;font-size:13px}
 .task-grid td:first-child{grid-column:1/-1}
 .task-grid td:last-child{grid-column:2;grid-row:2/4}
 .task-grid .task-status{grid-row:4;grid-column:1/-1}
 .task-grid td[data-label]::before{content:attr(data-label) ' ';color:var(--muted)}
 .task-space header{gap:4px 8px}
}
</style>
