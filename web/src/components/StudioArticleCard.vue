<script setup>
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { apiCall } from '@/api'
import { canEditArticle, canWithdrawArticle, checkStudioArticle, saveArticle, state, submitSavedArticle, withdrawArticle } from '@/store'
import { toast } from '@/ui'
import { confirmAction } from '@/lib/confirm'
import { confirmSubmission, downloadArticle, referenceKeys } from '@/lib/manuscript'
import ContentDialog from '@/views/ContentDialog.vue'
import Icon from './Icon.vue'

const props = defineProps({ run:{ type:Object, required:true } })
const emit = defineEmits(['stored'])
const router = useRouter()
const mode = ref(''), busy = ref(false), error = ref('')
const original = ref(null), title = ref(''), body = ref(''), instruction = ref(''), beforeRevision = ref(null)
const doc = computed(() => state.documents.find(d => d.id === props.run.articleId && d.brandId === props.run.brandId))
// A linked manuscript always wins. Only an unsaved run may render its original snapshot.
const article = computed(() => props.run.articleId ? doc.value : JSON.parse(props.run.draft))
const editable = computed(() => canEditArticle(doc.value))
const unverified = computed(() => doc.value?.studioCheck === '待核对')
const sources = computed(() => JSON.parse(props.run.evidence || '{}'))
const keys = computed(() => referenceKeys(article.value?.body || ''))
const dirty = computed(() => original.value && (title.value !== original.value.title || body.value !== original.value.body))
const here = () => props.run.brandId === state.brand?.id
const safe = url => /^https?:\/\//i.test(url || '')

async function perform(action) {
  if (busy.value || !here()) return
  error.value = ''
  busy.value = true
  try { await action() }
  catch (e) { error.value = e.message }
  finally { busy.value = false }
}
function archive() {
  perform(async () => {
    const saved = await apiCall('/api/studio/' + props.run.id + '/draft', {
      method:'POST', body:JSON.stringify({ brandId:props.run.brandId })
    })
    if (!here()) return
    emit('stored', saved, props.run)
    toast('已保存到循证写作')
  })
}
function openWriting() {
  if (!doc.value || !here()) return
  state.writingTab = '稿件工作台'
  router.push({ name:'writing', query:{ brand:state.brand.name, article:doc.value.id } })
}
function edit() {
  if (!editable.value) return
  original.value = doc.value
  title.value = doc.value.title
  body.value = doc.value.body
  instruction.value = ''
  beforeRevision.value = null
  error.value = ''
  mode.value = 'edit'
}
async function close() {
  if (busy.value) return
  if (mode.value === 'edit' && dirty.value &&
      !await confirmAction('放弃本次修改？', '未保存的内容会丢失，已存入循证写作的版本会保留。', '放弃修改', true)) return
  error.value = ''
  mode.value = ''
}
function save() {
  perform(async () => {
    const saved = await saveArticle(original.value, title.value, body.value)
    if (!saved || !here()) return
    mode.value = ''
    toast('修改已同步到循证写作')
  })
}
async function revise() {
  if (!instruction.value.trim() || !await confirmAction('让 Agent 修改？',
      '当前标题、正文、修改要求和正文引用的证据将发送给 DeepSeek，使用 1 次付费调用。可预览和撤销，保存后才会替换原稿。', '生成修改稿')) return
  perform(async () => {
    const draft = original.value
    const result = await apiCall('/api/articles/' + draft.id + '/revise', {
      method:'POST', body:JSON.stringify({ brandId:draft.brandId, updatedAt:draft.updatedAt,
        title:title.value, content:body.value, instruction:instruction.value.trim() })
    })
    if (!here()) return
    beforeRevision.value = { title:title.value, body:body.value }
    title.value = result.title
    body.value = result.body
    instruction.value = ''
  })
}
function undoRevision() {
  title.value = beforeRevision.value.title
  body.value = beforeRevision.value.body
  beforeRevision.value = null
}
function submit() {
  const item = doc.value
  perform(async () => {
    if (editable.value && await confirmSubmission(item, item.title) && doc.value === item) await submitSavedArticle(item)
  })
}
async function recheck() {
  const item = doc.value
  if (!await confirmAction('重新核稿？', '将已保存的正文及其引用发给 DeepSeek，使用 1 次付费调用。核稿后仍需手动提交审核。', '开始核稿')) return
  perform(async () => {
    const checked = await checkStudioArticle(item)
    if (checked.studioCheck === '已核稿') toast('核稿通过，可提交审核')
  })
}
</script>

<template>
  <section v-if="article" class="article-card" :aria-label="'稿件 · ' + article.title" :aria-busy="busy">
    <div class="card-line">
      <span class="doc-label"><Icon name="file" :size="17"/>循证稿件<span v-if="doc"> #{{ doc.id }}</span></span>
      <span class="doc-status">{{ doc?.status || '未保存' }}</span>
    </div>
    <h3 class="card-title">{{ article.title }}</h3>
    <p class="card-excerpt">{{ article.body || '暂无正文' }}</p>
    <div class="card-line card-info">
      <span>{{ article.body.replace(/\s+/g,'').length }} 字 · {{ keys.length }} 条引用<span v-if="doc?.studioCheck"> · {{ doc.studioCheck }}</span></span>
      <UiAction v-if="doc" class="writing-link" @click="openWriting">
        <Icon name="check" :size="15"/>已保存至循证写作<Icon name="chevron" :size="14"/>
      </UiAction>
    </div>
    <p v-if="!doc" class="card-note">{{ run.saveError || '原稿保存在研究记录中，可直接存入循证写作。' }}</p>
    <p v-else-if="unverified" class="card-note">{{ doc.studioNote || '原稿未通过核稿，请先检查正文与证据，再重新核稿。' }}</p>
    <p v-else-if="doc.status === '已退回'" class="card-note">审核意见 · {{ doc.reviewNote }}</p>
    <p v-else-if="doc.studioCheck === '已修改' && editable" class="card-note">正文已修改，原核稿结论仅适用于旧版。请核对本版引用后送审。</p>
    <p v-if="error && !mode" class="card-note" role="alert">{{ error }}</p>
    <div class="card-buttons">
      <UiAction class="card-action main-action" :disabled="busy" aria-haspopup="dialog" @click="mode='read'">查看全文</UiAction>
      <UiAction v-if="editable" class="card-action" :disabled="busy" aria-haspopup="dialog" @click="edit"><Icon name="edit" :size="15"/>继续修改</UiAction>
      <UiAction class="card-action" @click="downloadArticle(article.title,article.body)"><Icon name="download" :size="16"/>下载</UiAction>
      <UiAction v-if="!doc && run.status === '已完成'" class="card-action" :disabled="busy" @click="archive">{{ run.saveError ? '重试保存' : '存入循证写作' }}</UiAction>
      <UiAction v-else-if="canWithdrawArticle(doc)" class="card-action" :disabled="busy" @click="perform(() => withdrawArticle(doc))">撤回送审</UiAction>
      <UiAction v-else-if="editable && unverified" class="card-action" :disabled="busy" @click="recheck">{{ busy ? '处理中…' : '重新核稿' }}</UiAction>
      <UiAction v-else-if="editable" class="card-action" :disabled="busy || !article.body.trim()" @click="submit"><Icon name="send" :size="15"/>提交审核</UiAction>
    </div>
    <ContentDialog v-if="mode" wide :title="mode==='read' ? '稿件全文' : '修改稿件'" @close="close">
      <div v-if="mode==='read'" class="full-article">
        <h2>{{ article.title }}</h2>
        <div class="full-body">{{ article.body }}</div>
        <details v-if="keys.length" class="used-sources">
          <summary>正文引用 · {{ keys.length }} 条</summary>
          <div v-for="key in keys" :key="key">
            <b>[{{ key }}] {{ sources[key]?.title || sources[key]?.source || '研究记录中未找到该编号' }}</b>
            <p>{{ sources[key]?.excerpt }}</p>
            <a v-if="safe(sources[key]?.url)" :href="sources[key].url" target="_blank" rel="noreferrer">查看来源 ↗</a>
          </div>
        </details>
        <div class="dialog-buttons">
          <UiAction class="button" @click="downloadArticle(article.title,article.body)"><Icon name="download"/>下载</UiAction>
          <UiAction v-if="editable" class="button primary" @click="edit">继续修改</UiAction>
        </div>
      </div>
      <div v-else class="article-edit">
        <label>稿件标题<input v-model="title" :disabled="busy" maxlength="150" required></label>
        <label>稿件正文<textarea v-model="body" :disabled="busy" rows="11" maxlength="8000" required/></label>
        <small>保留事实后的引用编号，至少引用一条回答 [A] 或品牌资料 [K]。保存后同步到循证写作。</small>
        <div class="revise-line" v-if="doc?.studioRunId">
          <input v-model="instruction" :disabled="busy" maxlength="400" aria-label="给 Agent 的修改要求" placeholder="也可以告诉 Agent 怎么改">
          <UiAction class="button" :disabled="busy || !instruction.trim() || !title.trim() || !body.trim()" @click="revise">{{ busy ? '处理中…' : '让 Agent 修改' }}</UiAction>
        </div>
        <div v-if="beforeRevision" class="revision-info">修改稿尚未保存 <UiAction @click="undoRevision" :disabled="busy">撤销 Agent 修改</UiAction></div>
        <p v-if="error" role="alert" class="card-note">{{ error }}</p>
        <div class="dialog-buttons">
          <UiAction class="button" :disabled="busy" @click="close">取消</UiAction>
          <UiAction class="button primary" :disabled="busy || !title.trim() || !body.trim() || !dirty" @click="save">保存修改</UiAction>
        </div>
      </div>
    </ContentDialog>
  </section>
  <p v-else class="card-note" role="alert">无法读取关联稿件，请刷新历史任务。</p>
</template>

<style scoped>
.article-card{background:var(--raised);border:1px solid var(--glass-stroke);border-radius:20px;padding:18px 22px 16px;box-shadow:0 3px 14px #00000008;overflow-wrap:anywhere;color:var(--ink);margin:12px 0 4px;container-type:inline-size}
.card-line,.doc-label,.card-buttons,.card-action,.writing-link,.dialog-buttons,.revise-line,.revision-info{display:flex;align-items:center;gap:7px}
.card-line{justify-content:space-between;flex-wrap:wrap;color:var(--muted);font:500 13px/1.6 var(--font)}
.doc-status{font-weight:550;padding:2px 11px;background:var(--bg-grouped);color:var(--ink);border-radius:999px}
.article-card .card-title{margin:13px 0 8px;font-size:clamp(18px,3.3cqi,22px);line-height:1.5;letter-spacing:-.02em}
.article-card .card-excerpt{display:-webkit-box;-webkit-line-clamp:3;-webkit-box-orient:vertical;white-space:pre-line;overflow:hidden;color:var(--muted);font-size:15px;line-height:1.85;margin:0}
.card-info{margin:13px 0 12px;font-size:12px}
.card-info .writing-link{color:var(--ink);gap:4px;min-height:32px;padding:0 6px;border-radius:8px;font-size:13px}
.card-buttons{border-top:1px solid var(--glass-stroke);padding-top:14px;flex-wrap:wrap;gap:9px}
.card-buttons .card-action,.revision-info button{border:1px solid var(--glass-stroke);border-radius:999px;min-height:38px;padding:0 15px;font:550 13px/1.3 var(--font);justify-content:center;color:var(--ink);background:transparent}
.card-buttons .main-action{background:var(--ink);color:var(--raised)}
.card-note{font-size:13px;line-height:1.7;color:var(--muted);margin:8px 0 12px}
.card-note[role=alert]{color:var(--red)}
.full-article h2{font-size:22px;line-height:1.5;margin:10px 0 20px}
.full-body,.article-edit textarea{white-space:pre-wrap;font-size:16px;line-height:1.95;overflow-wrap:anywhere}
.used-sources{margin-top:24px;border-top:1px solid var(--glass-stroke);padding-top:16px;font-size:14px;line-height:1.7}
.used-sources summary{font-weight:600;cursor:pointer}
.used-sources>div{margin-top:16px}
.used-sources p{margin:4px 0;color:var(--muted);white-space:pre-wrap}
.used-sources a{color:var(--primary);text-decoration:underline}
.dialog-buttons{justify-content:flex-end;flex-wrap:wrap;margin-top:20px}
.article-edit label{display:block;font-size:14px;font-weight:550;line-height:1.8;margin-bottom:12px}
.article-edit :is(input,textarea){display:block;width:100%;min-width:0;font-family:inherit;font-weight:400;font-size:15px;color:var(--ink);background:var(--bg-grouped);padding:11px 14px;border-radius:12px;border:1px solid var(--glass-stroke);margin-top:6px}
.article-edit textarea{resize:vertical;max-height:42dvh;min-height:130px;line-height:1.8}
.article-edit small,.revision-info{color:var(--muted);font-size:13px;line-height:1.65}
.revise-line,.revision-info{margin-top:16px}
.revise-line input{margin:0;flex:1}
@container (max-width:480px){
  .card-buttons{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:8px}
  .card-buttons .card-action{padding:0 5px;min-height:44px}
  .card-info{gap:2px}
}
@media(max-width:600px){
 .article-card{padding:14px 15px}
 .revise-line{flex-wrap:wrap;justify-content:flex-end}
 .revise-line input{flex-basis:100%}
}
</style>
