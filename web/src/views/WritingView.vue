<script setup>
import { confirmAction } from '@/lib/confirm'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  articleEvidence, canEdit, canEditArticle, canOperate, canWithdrawArticle, checkStudioArticle, withdrawArticle, knowledgeLibrary, openBrand, saveArticle, state, submitArticle
} from '@/store'
import { apiCall } from '@/api'
import { openModal, toast } from '@/ui'
import { downloadArticle, confirmSubmission } from '@/lib/manuscript'
import ContentDialog from './ContentDialog.vue'
import Tabs from '@/components/Tabs.vue'
import Icon from '@/components/Icon.vue'
import NewWritingModal from '@/components/modals/NewWritingModal.vue'
import ReviewModal from '@/components/modals/ReviewModal.vue'
import ArticleEvidenceModal from '@/components/modals/ArticleEvidenceModal.vue'
import SimpleInfoModal from '@/components/modals/SimpleInfoModal.vue'
import KnowledgeModal from '@/components/modals/KnowledgeModal.vue'

const router = useRouter(), route = useRoute()
const TABS = ['稿件工作台', '品牌资料库']
const desktop = window.matchMedia('(min-width: 1280px)')
const inHeader = ref(desktop.matches)
function moveTabs() { inHeader.value = desktop.matches }
desktop.addEventListener('change', moveTabs)
onBeforeUnmount(() => desktop.removeEventListener('change', moveTabs))
const title = ref('')
const content = ref('')
const busy = ref(false)

// Preserve the single-line title on desktop while allowing narrow editors to wrap.
const manuscript = ref(null)
const titleColumns = ref(28)
watch(manuscript, (el, _, onCleanup) => {
  if (!el) return
  const observer = new ResizeObserver(([entry]) => {
    const available = Math.min(640, entry.contentRect.width - 16)
    titleColumns.value = Math.max(10, Math.floor(available / 22))
  })
  observer.observe(el)
  onCleanup(() => observer.disconnect())
})
const titleRows = computed(() => Math.max(1, Math.ceil([...title.value].length / titleColumns.value)))

const doc = computed(() => state.documents[state.selectedDoc])
watch(() => route.query.article, id => {
  if (!id) return
  const index = state.documents.findIndex(item => item.id === Number(id))
  state.writingTab = TABS[0]
  if (index < 0) {
    toast('在当前品牌中找不到该稿件', 'error')
    return
  }
  selectDoc(index)
}, { immediate:true })

function syncDraft() {
  title.value = doc.value?.title || ''
  content.value = doc.value?.body || ''
}

watch(() => [state.selectedDoc, state.documents], syncDraft, { immediate: true, deep: true })

const editable = computed(() => canEditArticle(doc.value))
const dirty = computed(() => title.value !== doc.value?.title || content.value !== doc.value?.body)
async function recheck() {
  if (busy.value || dirty.value || !editable.value) return
  const item = doc.value
  if (!await confirmAction('重新核稿？', '已保存的正文和引用将发送给 DeepSeek，使用 1 次付费调用。核稿后仍需单独送审。', '开始核稿') || item !== doc.value) return
  busy.value = true
  try {
    const checked = await checkStudioArticle(item)
    if (checked.studioCheck === '已核稿') toast('核稿通过，可提交审核')
  } catch (err) { toast(err.message, 'error') }
  finally { busy.value = false }
}

const trail = computed(() => {
  const item = doc.value
  if (!item) return ''
  return [
    item.createdBy && `创建人 ${item.createdBy}`,
    item.submittedAt && `送审 ${new Date(item.submittedAt).toLocaleString('zh-CN', { hour12: false })}`,
    item.reviewedAt && `审核 ${new Date(item.reviewedAt).toLocaleString('zh-CN', { hour12: false })} · ${item.reviewedBy || ''}`
  ].filter(Boolean).join(' · ')
})

const wordCount = computed(() => content.value.replace(/\s+/g,'').length)
const panel = ref('')
watch([() => doc.value?.id, () => state.writingTab], () => { panel.value = '' })
function lastEdited(item) {
  if (item.updatedAt && !Number.isNaN(Date.parse(item.updatedAt))) {
    const date = new Date(item.updatedAt)
    return [date.getMonth() + 1, date.getDate()].map(v => String(v).padStart(2, '0')).join('-')
  }
  return item.time && item.time !== '—' ? item.time : ''
}

async function publishLocal() {
  const current = doc.value
  if (busy.value || !await confirmAction('发布到本机文章站？', '确认将已审核的《' + current.title + '》发布到本机智行观察？本机访客无需登录即可阅读，正文将保存为发布快照。', '确认发布')) return
  busy.value = true
  const brand = state.brand
  try {
    const page = await apiCall('/api/orders/local', { method: 'POST', body: JSON.stringify({
      brandId: brand.id, articleId: current.id, updatedAt: current.updatedAt
    }) })
    if (brand.id !== state.brand.id) return
    await openBrand(brand)
    toast('本机发布成功 · 回执 #' + page.orderId)
    await router.push({ name: 'lab', query: { page: page.id } })
  } catch (error) { toast(error.message, 'error') }
  finally { busy.value = false }
}

function selectDoc(index) {
  state.selectedDoc = index
  if (route.query.article && Number(route.query.article) !== doc.value?.id) {
    router.replace({ name:'writing', query:{ brand:state.brand.name, article:doc.value?.id } })
  }
  state.verified = false
}

function chooseChannels() {
  state.distributionTab = '渠道资源'
  router.push({ name: 'distribution' })
}

async function save() {
  if (busy.value) return
  busy.value = true
  try {
    const saved = await saveArticle(doc.value, title.value, content.value)
    if (saved) { syncDraft(); if (!state.demo) toast('草稿已保存') }
  } catch (error) {
    toast(error.message, 'error')
  } finally {
    busy.value = false
  }
}

async function submit() {
  if (busy.value || !editable.value) return
  if (!title.value.trim() || !content.value.trim()) return toast('请填写稿件标题和正文', 'error')
  const draft = doc.value
  busy.value = true
  try {
    if (!await confirmSubmission(draft, title.value, dirty.value) || draft !== doc.value) return
    await submitArticle(doc.value, title.value, content.value)
    syncDraft()
  } catch (error) {
    toast(error.message, 'error')
  } finally {
    busy.value = false
  }
}

async function withdraw() {
  if (busy.value) return
  busy.value = true
  try { await withdrawArticle(doc.value) }
  catch (error) { toast(error.message, 'error') }
  finally { busy.value = false }
}

const evidence = ref([])
const loadingEvidence = ref(false)
const evidenceError = ref('')
watch(() => state.writingTab === TABS[0] && doc.value?.agentLogId ? doc.value.id + '/' + doc.value.updatedAt : null, async (version, _, onCleanup) => {
  // Switching drafts must also discard any late response for the previous draft.
  let current = true
  onCleanup(() => { current = false })
  evidence.value = []
  evidenceError.value = ''
  const id = version && doc.value.id
  loadingEvidence.value = !!id
  if (!id) return
  try {
    const items = await articleEvidence(id)
    if (current) evidence.value = items
  } catch (error) {
    if (current) evidenceError.value = error.message
  } finally {
    if (current) loadingEvidence.value = false
  }
}, { immediate: true })

async function openEvidence() {
  const id = doc.value.id
  try {
    const items = evidenceError.value ? await articleEvidence(id) : evidence.value
    if (id !== doc.value?.id) return
    evidenceError.value = ''
    evidence.value = items
    openModal(ArticleEvidenceModal, { evidence: items })
  } catch (error) {
    toast(error.message, 'error')
  }
}

const LIBRARY_ICONS = {
  BRAND: 'book', PRODUCT: 'file', COMPLIANCE: 'shield', SOURCE: 'link', ENTITY: 'users', ASSET: 'image'
}
const library = ref(null)
const libraryLoading = ref(false)

async function loadLibrary() {
  if (!state.online || libraryLoading.value) return
  libraryLoading.value = true
  try {
    library.value = await knowledgeLibrary()
  } catch (error) {
    /* 拉取失败时保持空数据，目录显示「未接入」 */
    console.error(error)
  } finally {
    libraryLoading.value = false
  }
}

const assets = computed(() => {
  const categories = library.value?.categories || []
  if (!categories.length) {
    return [['book', '品牌资料库', '登录后端后可查看真实条目。', libraryLoading.value ? '读取中…' : '未接入', null]]
  }
  return categories.map(category => [
    LIBRARY_ICONS[category.key] || 'book',
    category.label,
    category.hint,
    `${category.count} 个条目`,
    category.key
  ])
})

function openAsset(key) {
  if (!state.online) {
    openModal(SimpleInfoModal, { title: '品牌资料库', message: '离线演示模式不读取资料库，从后端登录后可查看真实条目。' })
    return
  }
  if (!key) return
  const category = (library.value?.categories || []).find(item => item.key === key)
  if (!category) return
  openModal(KnowledgeModal, {
    title: category.label,
    hint: category.hint,
    entries: category.items
  })
}

// 切到资料库标签时再拉一次，保证新入库的条目能立刻看到
watch(() => state.writingTab, tab => {
  if (tab === '品牌资料库') loadLibrary()
})
loadLibrary()
</script>

<template>
  <Teleport defer to="#writing-tabs" :disabled="!inHeader">
    <Tabs class="writing-tabs" label="循证写作" :items="TABS" :model-value="state.writingTab" @update:model-value="state.writingTab = $event"/>
  </Teleport>

  <div v-if="state.writingTab === TABS[0]" class="writer">
    <aside class="drafts" aria-label="稿件目录">
      <header>
        <h2>稿件目录</h2>
        <UiAction v-if="canEdit()" class="button small" @click="openModal(NewWritingModal)"><Icon name="plus"/>新建稿件</UiAction>
      </header>
      <div v-if="doc" class="draft-list">
        <UiAction v-for="(item, index) in state.documents" :key="item.id" class="draft" :title="item.time"
                  :aria-current="index === state.selectedDoc" @click="selectDoc(index)">
          <strong>{{ item.title || '未命名稿件' }}</strong>
          <span class="draft-meta">
            <span class="status-pill" :class="item.status==='已退回'?'danger':'neutral'">{{ item.status }}</span>
            <small>{{ lastEdited(item) }}</small>
          </span>
        </UiAction>
      </div>
      <WorkSelect v-if="doc" id="writing-switch" class="draft-switch" aria-label="切换稿件" searchable :model-value="state.selectedDoc" @change="selectDoc">
        <WorkOption v-for="(item,index) in state.documents" :key="item.id" :value="index">{{ item.title || '未命名稿件' }} · {{ item.status }}</WorkOption>
      </WorkSelect>
    </aside>

    <div v-if="!doc" class="writer-blank">
      <h2>还没有稿件</h2>
      <p>{{ canEdit() ? '新建稿件，或从优化任务选择证据起草。' : '研究工作台的 Agent 稿件会自动保存到这里。' }}</p>
      <RouterLink class="button" to="/tasks">查看优化任务<Icon name="arrow"/></RouterLink>
    </div>
    <div v-else class="editor-panel">
      <div class="writer-actions">
        <div class="draft-state">
          <span class="count">{{ wordCount.toLocaleString('zh-CN') }} 字</span>
          <UiAction class="inspect" aria-haspopup="dialog" @click="panel='稿件依据'">
            稿件依据 <b>{{ loadingEvidence ? '…' : evidenceError ? '!' : evidence.length }}</b>
          </UiAction>
          <UiAction class="inspect" :disabled="!content.trim()" @click="downloadArticle(title,content)"><Icon name="download" :size="15"/>下载</UiAction>
          <UiAction class="inspect" :class="{returned:doc.status==='已退回'}" aria-haspopup="dialog" @click="panel='审核意见'">审核意见</UiAction>
        </div>
        <template v-if="editable">
          <UiAction class="button small" :disabled="busy" @click="save">保存草稿</UiAction>
          <UiAction v-if="doc.studioCheck === '待核对'" class="button small primary" :disabled="busy || dirty" @click="recheck">重新核稿</UiAction>
          <UiAction v-else class="button small primary" :disabled="busy" @click="submit">提交审核</UiAction>
        </template>
        <UiAction v-else-if="canOperate() && doc.status === '待审核' && doc.createdBy !== state.user?.username" class="button small primary"
                  @click="openModal(ReviewModal, { doc })">审核稿件</UiAction>
        <UiAction v-else-if="canWithdrawArticle(doc)" class="button small" :disabled="busy" @click="withdraw">撤回送审</UiAction>
        <span v-else-if="doc.status === '待审核'">等待他人审核</span>
        <template v-else-if="canOperate() && doc.status === '已通过'">
          <UiAction class="button small" :disabled="busy" @click="publishLocal">发布到本机</UiAction>
          <UiAction v-if="state.channels.length" class="button small primary" @click="chooseChannels">选择外部渠道</UiAction>
        </template>
      </div>

      <section ref="manuscript" :key="doc.id" class="manuscript" aria-label="稿件工作台">
        <small v-if="doc.studioRunId" class="studio-trail">
          <RouterLink v-if="doc.createdBy === state.user?.username" :to="{name:'agent',query:{brand:state.brand.name,run:doc.studioRunId}}">查看研究任务 #{{ doc.studioRunId }} ↗</RouterLink>
          <span v-else>研究任务 #{{ doc.studioRunId }}</span>
          <span v-if="doc.studioCheck==='待核对'">待核对 · {{ doc.studioNote || '请检查正文引用，保存修改后重新核稿。' }}</span>
          <span v-else-if="dirty || doc.studioCheck==='已修改'">已修改 · 请核对当前正文与引用</span>
          <span v-else>{{ doc.studioCheck }}</span>
        </small>
        <template v-if="editable">
          <UiField id="editor-title" :disabled="busy" aria-label="稿件标题" placeholder="输入稿件标题" multiline :rows="titleRows" maxlength="150"
                   :model-value="title" @update:model-value="title=$event.replace(/[\r\n]+/g, ' ')" @keydown.enter="!$event.isComposing && $event.preventDefault()" required/>
          <UiField id="editor-content" :disabled="busy" multiline aria-label="稿件正文" placeholder="输入稿件正文" v-model="content" maxlength="8000" rows="16"/>
        </template>
        <template v-else>
          <h2>{{ title || '未命名稿件' }}</h2>
          <p>{{ content || '暂无正文' }}</p>
        </template>
      </section>

      <ContentDialog v-if="panel" drawer :title="panel" @close="panel=''">
        <div class="inspector">
          <template v-if="panel==='稿件依据'">
            <p v-if="loadingEvidence" role="status">正在读取依据…</p>
            <p v-else-if="evidenceError" role="alert">{{ evidenceError }}</p>
            <div v-else-if="evidence.length">
              <UiAction v-for="item in evidence" :key="item.source + '-' + item.id" class="source" @click="openEvidence">
                <small>{{ item.source }} #{{ item.id }}</small>
                {{ item.title }}
              </UiAction>
            </div>
            <p v-else>暂无关联的监测记录或知识条目。</p>
            <UiAction v-if="doc.agentLogId && !loadingEvidence" class="table-action" @click="openEvidence">
              {{ evidenceError ? '重新读取依据' : '查看稿件依据' }}<Icon name="chevron" :size="15"/>
            </UiAction>
          </template>
          <template v-else>
            <p class="review">{{ doc.reviewNote || '暂无审核意见。' }}</p>
            <p v-if="trail" class="trail">{{ trail }}</p>
          </template>
        </div>
      </ContentDialog>
    </div>
  </div>

  <div v-else class="writing-intro">
    <UiAction v-if="canEdit()" class="button create-doc" @click="openModal(NewWritingModal)">
      <Icon name="plus"/>新建稿件
    </UiAction>
    <div class="card library">
      <article v-for="asset in assets" :key="asset[1]">
        <h3><Icon :name="asset[0]"/>{{ asset[1] }}</h3>
        <p>{{ asset[2] }}</p>
        <span>{{ asset[3] }}</span>
        <UiAction class="table-action" :aria-label="'查看' + asset[1]" @click="openAsset(asset[4])">
          查看资料<Icon name="chevron" :size="15"/>
        </UiAction>
      </article>
    </div>
  </div>
</template>

<style scoped>
.writing-tabs.material-tabs{
  width:fit-content;max-width:100%;border-radius:999px;border:1px solid var(--glass-stroke);
  padding:4px;margin:0;background:var(--glass-subtle);--md-secondary-tab-container-height:28px;
  box-shadow:inset 0 2px 4px rgb(0 0 0 / 6%);--md-secondary-tab-label-text-size:13px;
  --md-divider-color:transparent;--md-secondary-tab-active-indicator-color:transparent;
}
.writing-tabs :deep(md-secondary-tab){border-radius:999px;overflow:hidden;flex:initial;min-width:100px}
.writing-tabs :deep(md-secondary-tab[active]){background:var(--surface);box-shadow:0 1px 3px rgb(0 0 0 / 8%)}
.writer{
  display:grid;grid-template-columns:290px minmax(0,1fr);gap:10px;padding:10px 10px 10px 20px;
  height:max(460px,100dvh - var(--bar-height));font-variant-numeric:tabular-nums;
}
.drafts,.inspector,.manuscript{min-width:0;min-height:0;overflow:auto;scrollbar-width:thin;overflow-wrap:anywhere}
.drafts,.editor-panel,.writer-blank{
  min-height:0;min-width:0;border-radius:16px;border:1px solid var(--glass-stroke);box-shadow:var(--glass-shadow);
  background:var(--glass-panel);-webkit-backdrop-filter:var(--glass-blur);backdrop-filter:var(--glass-blur)
}
.drafts,.editor-panel{display:flex;flex-flow:column;overflow:hidden}
.drafts{background:var(--glass-subtle)}
.drafts header,.writer-actions{flex:none;display:flex;align-items:center;gap:10px;min-height:56px;border-bottom:1px solid var(--glass-stroke)}
.drafts header{justify-content:space-between;padding:12px 16px}
.drafts .material-action{--md-outlined-button-container-height:28px;--md-outlined-button-leading-space:10px;--md-outlined-button-trailing-space:12px;--md-outlined-button-label-text-size:12px}
.drafts :deep(.action-content){gap:3px}
.drafts .icon{width:13px;height:13px}
.drafts h2{margin:0;font-size:14px;line-height:20px;font-weight:600}
.draft-list{overflow:auto;scrollbar-width:thin;padding:10px}
.draft{display:block;width:100%;text-align:left;padding:14px;border:1px solid var(--glass-stroke);border-radius:16px;background:color-mix(in srgb,var(--surface) 40%,transparent)}
.draft+.draft{margin-top:8px}
.draft strong{display:-webkit-box;overflow:hidden;-webkit-box-orient:vertical;-webkit-line-clamp:2;font-size:14px;line-height:20px;font-weight:600;overflow-wrap:anywhere}
.draft:hover{background:var(--glass-panel)}
.draft[aria-current=true]{background:color-mix(in srgb,var(--surface) 90%,transparent);border-color:color-mix(in srgb,var(--primary) 25%,transparent);box-shadow:0 4px 16px rgb(0 0 0 / 8%)}
.draft-meta{display:flex;gap:4px 8px;align-items:center;justify-content:space-between;flex-wrap:wrap;margin-top:10px}
.draft[aria-current=true] .status-pill.neutral{background:var(--selected);color:var(--primary)}
.draft-meta small{font:500 12px/1.5 var(--mono);color:var(--muted)}
.writer .status-pill{font-size:12px;line-height:16px;padding:2px 10px;border-radius:999px}
.writer .status-pill.neutral{background:var(--bg-grouped)}
.draft-switch{display:none}
.writer-actions{flex-wrap:wrap;padding:12px 24px;background:color-mix(in srgb,var(--surface) 40%,transparent)}
.studio-trail{display:flex;flex-wrap:wrap;gap:5px 14px;color:var(--muted);font-size:13px;line-height:1.65;margin-bottom:16px}
.studio-trail a{color:var(--ink);text-decoration:none}
.studio-trail a:hover{text-decoration:underline}
.draft-state{display:flex;flex-wrap:wrap;align-items:center;gap:12px;margin-right:auto}
.writer-actions .material-action{--md-filled-button-leading-space:16px;--md-filled-button-trailing-space:16px;--md-outlined-button-leading-space:17px;--md-outlined-button-trailing-space:17px;--md-filled-button-label-text-size:13px;--md-outlined-button-label-text-size:13px}
.writer-actions .inspect{display:inline-flex;align-items:center;background:var(--glass-panel);gap:6px;color:var(--muted);padding:4px 12px;font:500 12px/16px var(--font);border-radius:999px;border:1px solid var(--glass-stroke);box-shadow:0 1px 3px rgb(0 0 0 / 6%)}
.inspect b{color:var(--primary)}
.writer-actions .inspect:hover{border-color:var(--primary);color:var(--primary)}
.writer-actions .returned{color:var(--red);background:var(--red-soft)}
.count{border-right:1px solid var(--line);padding-right:12px;white-space:nowrap;font:500 12px/18px var(--mono);color:var(--muted)}
.manuscript{flex:1;display:flex;flex-direction:column;padding:40px 32px;gap:10px}
.manuscript>*{width:100%;max-width:640px;align-self:center}
.writer-blank{text-align:center;padding:clamp(36px,12cqw,140px) 18px;overflow:auto}
.writer-blank h2{font-size:18px;margin:0}
.writer-blank p{font-size:14px;color:var(--muted);margin:8px 0 20px}
.create-doc{margin-bottom:16px}
.manuscript h2{font-weight:600;font-size:22px;line-height:1.45;margin:8px 12px 20px;padding-inline:12px}
.manuscript p{margin:0;white-space:pre-wrap;font-size:15px;line-height:1.625}
.writer .manuscript .ui-field{
  background:transparent;box-shadow:none;max-width:656px;--md-outlined-text-field-container-shape:12px;--md-outlined-text-field-leading-space:8px;--md-outlined-text-field-trailing-space:8px;
  --md-outlined-text-field-outline-color:transparent;--md-outlined-text-field-hover-outline-color:transparent;
  --md-outlined-text-field-input-text-size:15px;--md-outlined-text-field-input-text-line-height:24.375px;
  --md-outlined-text-field-supporting-text-color:transparent;
}
.manuscript .ui-field:focus-within{--md-outlined-text-field-supporting-text-color:var(--muted)}
.manuscript #editor-title{flex-shrink:0;--md-outlined-text-field-leading-space:20px;--md-outlined-text-field-top-space:5px;--md-outlined-text-field-bottom-space:0px;--md-outlined-text-field-input-text-weight:600;--md-outlined-text-field-input-text-size:22px;--md-outlined-text-field-input-text-line-height:32px}
.manuscript #editor-content{flex:1 0 auto;--md-outlined-text-field-top-space:0px;min-height:320px}
.inspector p{margin:0;line-height:1.7;font-size:13px;color:var(--muted)}
.source,.review{display:block;width:100%;border:1px solid var(--glass-stroke);padding:12px;border-radius:16px}
.source{text-align:left;background:var(--glass-panel);line-height:1.6;overflow-wrap:anywhere}
.source+.source{margin-top:10px}
.source small{display:block;font-size:12px;color:var(--primary);margin-bottom:4px}
.inspector .table-action,.library .table-action{display:inline-flex;align-items:center;gap:4px;margin-top:6px}
.inspector .trail{margin-top:20px;border-top:1px solid var(--line)}
.inspector .trail{padding-top:14px}
.inspector .review{background:var(--primary-soft);white-space:pre-wrap}
.library article{display:grid;grid-template-columns:minmax(130px,17%) 1fr auto auto;align-items:center;gap:12px 24px;padding:16px 20px}
.library article+article{border-top:1px solid var(--line)}
.library h3{display:flex;align-items:center;gap:8px;margin:0;font-size:15px}
.library p,.library span{margin:0;font-size:14px;color:var(--muted);overflow-wrap:anywhere}
.library .table-action{margin-top:0}
@media (min-width:901px){
  .writing-intro{padding:24px}
  .writer-actions .material-action{--md-filled-button-container-height:30px;--md-outlined-button-container-height:32px}
}
@media (max-width:1279px){
  #workspace .writing-tabs{margin:0 0 16px}
  .writer{height:calc(100dvh - var(--bar-height) - 64px)}
}
@media (min-width:901px) and (max-width:1279px){
  #workspace .writing-tabs{margin:12px 24px}
  .writing-intro{padding-top:8px}
  .writer{padding:0 24px 16px}
}
@container work (max-width:980px){
  .writer{grid-template-columns:240px minmax(0,1fr);height:auto;min-height:360px}
}
@media(max-width:900px){
  .writer{padding:0}
  .drafts .material-action{--md-outlined-button-container-height:44px}
  .writer-actions .inspect,.inspector .table-action,.writer-blank .button{min-height:44px}
}
@container work (max-width:760px){
  .writer{grid-template-columns:minmax(0,1fr);min-height:0}
  .drafts{gap:8px;padding:12px}
  .drafts header{padding:0;min-height:0;border:0}
  .draft-list{display:none}
  .draft-switch{display:block;width:100%}
  .writer-actions{padding:12px;gap:10px 8px}
  .manuscript{padding:12px;gap:4px}
  .manuscript h2{font-size:20px}
  .manuscript #editor-title{--md-outlined-text-field-input-text-size:19px;--md-outlined-text-field-leading-space:8px}
  .library article{grid-template-columns:minmax(0,1fr) auto;padding:12px 16px;gap:6px 12px}
  .library p{grid-column:1/-1;grid-row:2}
  .library .table-action{justify-self:start}
}
@container work (max-width:520px){
  .draft-state{width:100%;gap:6px}
  .draft-state .count{margin-right:auto;padding-right:6px}
  .draft-state .inspect{padding-inline:6px}
  .writer-actions .material-action{flex:1;--md-outlined-button-leading-space:8px;--md-outlined-button-trailing-space:8px;--md-filled-button-leading-space:8px;--md-filled-button-trailing-space:8px}
}
</style>
