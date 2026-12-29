<script setup>
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  articleEvidence, canEdit, canOperate, knowledgeLibrary, saveArticle, state, submitArticle
} from '@/store'
import { apiCall } from '@/api'
import { openBrand } from '@/store'
import { openModal, toast } from '@/ui'
import PageHeading from '@/components/PageHeading.vue'
import Tabs from '@/components/Tabs.vue'
import Icon from '@/components/Icon.vue'
import NewWritingModal from '@/components/modals/NewWritingModal.vue'
import ReviewModal from '@/components/modals/ReviewModal.vue'
import ArticleEvidenceModal from '@/components/modals/ArticleEvidenceModal.vue'
import SimpleInfoModal from '@/components/modals/SimpleInfoModal.vue'
import KnowledgeModal from '@/components/modals/KnowledgeModal.vue'

const router = useRouter()
const TABS = ['稿件工作台', '品牌资料库']
const title = ref('')
const content = ref('')
const busy = ref(false)

const doc = computed(() => state.documents[state.selectedDoc])

function syncDraft() {
  title.value = doc.value?.title || ''
  content.value = doc.value?.body || ''
}

watch(() => [state.selectedDoc, state.documents], syncDraft, { immediate: true, deep: true })

const editable = computed(() => canEdit() && ['草稿', '已退回'].includes(doc.value?.status))

const trail = computed(() => {
  const item = doc.value
  if (!item) return ''
  return [
    item.createdBy && `创建人 ${item.createdBy}`,
    item.submittedAt && `送审 ${new Date(item.submittedAt).toLocaleString('zh-CN', { hour12: false })}`,
    item.reviewedAt && `审核 ${new Date(item.reviewedAt).toLocaleString('zh-CN', { hour12: false })} · ${item.reviewedBy || ''}`
  ].filter(Boolean).join(' · ')
})

const wordCount = computed(() => String(content.value || '').length)

async function publishLocal() {
  const current = doc.value
  if (busy.value || !confirm('确认将已审核的《' + current.title + '》发布到本机智行观察？本机访客无需登录即可阅读，正文将保存为发布快照。')) return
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
    if (saved) syncDraft()
  } catch (error) {
    toast(error.message, 'error')
  } finally {
    busy.value = false
  }
}

async function submit() {
  if (busy.value) return
  busy.value = true
  try {
    await submitArticle(doc.value, title.value, content.value)
    syncDraft()
  } catch (error) {
    toast(error.message, 'error')
  } finally {
    busy.value = false
  }
}

async function openEvidence() {
  try {
    const evidence = await articleEvidence(doc.value.id)
    openModal(ArticleEvidenceModal, { evidence })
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
  <PageHeading title="循证写作" desc="编辑保存并送审，运营核对依据后通过或退回。">
    <button v-if="canEdit()" class="button primary" type="button" @click="openModal(NewWritingModal)">
      <Icon name="plus" />新建稿件
    </button>
  </PageHeading>

  <Tabs :items="TABS" :model-value="state.writingTab" @update:model-value="state.writingTab = $event" />

  <template v-if="state.writingTab === '稿件工作台'">
    <div v-if="!doc" class="card empty-state">
      <p>当前品牌还没有稿件。</p>
      <p class="form-help">
        {{ canEdit() ? '点右上角「新建稿件」创建第一篇，填写正文后才能提交审核。' : '稿件由编辑创建并提交审核，审核通过后会出现在这里。' }}
      </p>
    </div>

    <div v-else class="card writer-layout">
      <aside class="document-list">
        <div class="document-list-title">稿件目录 <span>{{ state.documents.length }}</span></div>
        <button v-for="(item, index) in state.documents" :key="item.id" type="button" class="document-item"
                :class="{ active: index === state.selectedDoc }" :aria-current="index === state.selectedDoc" @click="selectDoc(index)">
          <strong>{{ item.title }}</strong>
          <small>{{ item.status }} · {{ item.time }}</small>
        </button>
      </aside>

      <section class="workspace-editor" aria-label="稿件工作台">
        <div class="editor-toolbar">
          <span class="status-pill" :class="doc.status === '已通过' ? 'success' : 'neutral'">{{ doc.status }}</span>
          <span class="editor-save">{{ doc.time }} · {{ wordCount }} 字</span>
          <template v-if="editable">
            <button class="button small" type="button" :disabled="busy" @click="save">保存草稿</button>
            <button class="button small primary" type="button" :disabled="busy" @click="submit">提交审核</button>
          </template>
          <button v-else-if="canOperate() && doc.status === '待审核'" class="button small primary" type="button"
                  @click="openModal(ReviewModal, { doc })">审核稿件</button>
          <button v-else-if="canOperate() && doc.status === '已通过' && state.channels.length" class="button small primary"
                  type="button" @click="chooseChannels">选择外部渠道</button>
          <button v-if="canOperate() && doc.status === '已通过'" class="button small" :disabled="busy" @click="publishLocal">发布到本机</button>
        </div>

        <label class="form-label" for="editor-title">稿件标题</label>
        <input id="editor-title" v-model="title" class="input" maxlength="150" :readonly="!editable" required>

        <label class="form-label mt-16" for="editor-content">稿件正文</label>
        <textarea id="editor-content" v-model="content" class="textarea" maxlength="8000" rows="16" :readonly="!editable" />

        <p v-if="trail" class="form-help workflow-meta">{{ trail }}</p>
        <button v-if="doc.agentLogId" class="button small mt-16" type="button" @click="openEvidence">查看稿件依据</button>
        <div v-if="doc.reviewNote" class="evidence-card mt-16">
          <strong>审核意见</strong>
          <p>{{ doc.reviewNote }}</p>
        </div>
      </section>
    </div>
  </template>

  <template v-else>
    <div class="card library">
      <article v-for="asset in assets" :key="asset[1]">
        <h3><Icon :name="asset[0]" />{{ asset[1] }}</h3>
        <p>{{ asset[2] }}</p>
        <span>{{ asset[3] }}</span>
        <button class="table-action" type="button" :aria-label="'管理' + asset[1]" @click="openAsset(asset[4])">
          管理资料<Icon name="chevron" />
        </button>
      </article>
    </div>
  </template>
</template>

<style scoped>
.writer-layout .document-list {
  min-width: 0;
  background: var(--surface);
  max-height: max(680px, 78vh);
  overflow: auto;
  scrollbar-width: thin;
}
.writer-layout .document-list-title { font-size: 14px; color: var(--ink); }
.document-list-title span { color: var(--muted); font-size: 12px; font-weight: 500; }
.writer-layout .document-item {
  display: block;
  width:100%;
  background:transparent;
  text-align:left;
  border: 0;
  border-radius: var(--radius-sm);
  padding: 12px;
  margin: 2px 0;
  color: var(--ink);
  overflow-wrap: anywhere;
}
.writer-layout .document-item.active {
  color: var(--primary);
  background: var(--primary-soft);
  box-shadow: none;
}
.writer-layout .document-item:not(.active):hover { background: var(--surface-soft); }
.writer-layout .document-item strong { font-size: 13px; font-weight: 500; }
.writer-layout .document-item.active strong { font-weight: 600; }
.writer-layout .document-item small, .writer-layout .editor-save { font-size: 12px; color: var(--muted); }
.workspace-editor .editor-toolbar { gap: 8px; margin-bottom: 14px; }
.workspace-editor #editor-title { font: 600 16px/1.5 var(--font); height: auto; padding-block: 9px; }
.workspace-editor #editor-content { font-size: 14px; line-height: 1.85; background: var(--surface); }
.workspace-editor #editor-content:focus { border-color: var(--primary); }
.library article {
  display: grid;
  grid-template-columns: minmax(130px, 17%) 1fr auto auto;
  align-items: center;
  gap: 12px clamp(16px, 3vw, 42px);
  padding: 20px;
}
.library article + article { border-top: 1px solid var(--line); }
.library h3, .library button { display: flex; align-items: center; gap: 8px; }
.library h3 { margin: 0; font-size: 15px; }
.library p { margin: 0; font-size: 13px; line-height: 1.7; color: var(--muted); }
.library span { font-size: 13px; color: var(--muted); }
@media (max-width: 760px) {
  .library article { grid-template-columns: 1fr auto; padding: 16px; }
  .library p { grid-column: 1 / -1; grid-row: 2; }
  .library button { justify-self: start; }
  .writer-layout:has(.workspace-editor) { grid-template-columns: minmax(0, 1fr); }
  .writer-layout .document-list { max-height: 230px; border: 0; border-bottom: 1px solid var(--line); }
}
</style>
