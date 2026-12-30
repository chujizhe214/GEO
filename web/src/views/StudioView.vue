<script setup>
import { confirmAction } from '@/lib/confirm'
import { computed, nextTick, ref, onMounted, onUnmounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { apiCall } from '@/api'
import { canEdit, canOperate, replaceDocument, runCollect, state } from '@/store'
import { toast, openModal } from '@/ui'
import MonitorConfigModal from '@/components/modals/MonitorConfigModal.vue'
import { displayTime } from '@/lib/format'
import Icon from '@/components/Icon.vue'
import ResearchSources from '@/components/ResearchSources.vue'
import AgentSignature from '@/components/AgentSignature.vue'
import AgentReply from '@/components/AgentReply.vue'
import StudioArticleCard from '@/components/StudioArticleCard.vue'
import ContentDialog from './ContentDialog.vue'
import { referenceKeys } from '@/lib/manuscript'

const router = useRouter(), route = useRoute()
const brandId = state.brand.id
const autonomy = ref(true)
const showOptions = ref(false)
const optionHelp = {
  autonomy: '让 Agent 选一道题时，它会对比监测数据并说明选题理由。指定题号或询问品牌整体表现时，按你给的范围分析。',
  writing: '开启后，Agent 会查资料、写文章并核对引用。草稿自动保存到「循证写作」，不会自动发布。关闭时只做研究。'
}
const loading = ref(true)
const requestBox = ref(null)
const recordsList = ref(null)
const historyPanel = ref(null)
const smallScreen = window.matchMedia('(max-width: 767px)')
const phone = ref(smallScreen.matches)
const historyOpen = ref(false)
function syncScreen() {
  phone.value = smallScreen.matches
  historyOpen.value = false
}
onMounted(() => smallScreen.addEventListener('change',syncScreen))
onUnmounted(() => smallScreen.removeEventListener('change',syncScreen))
function openLibrary() {
  state.writingTab = '品牌资料库'
  router.push({ name:'writing' })
}
function showHistory() {
  historyOpen.value = true
  nextTick(() => {
    historyPanel.value?.focus({preventScroll:true})
    window.scrollTo({ top:0, behavior:'instant' })
  })
}
function showComposer() {
  historyOpen.value = false
  window.scrollTo({ top:0, behavior:'instant' })
  focusComposer()
}
const report = ref(null)
const historyDate = new Intl.DateTimeFormat('sv-SE', { year:'numeric', month:'2-digit', day:'2-digit' })
const shortDate = date => date && !Number.isNaN(Date.parse(date)) ? historyDate.format(new Date(date)) : '—'
const input = ref(''), writing = ref(false), busy = ref(false), error = ref('')
const runs = ref([]), focus = ref(0), parent = ref(null), tasks = ref([]), taskId = ref(null)
const pending = ref(null)
const animating = ref(null)
const conversation = ref(null)
const pinned = ref(true)
const current = computed(() => {
  const sent = pending.value
  if (!sent) return runs.value.find(run => run.id === focus.value)
  const match = runs.value.find(r => r.id > sent.lastId && r.prompt === sent.prompt && r.parentId === sent.parentId)
  // Tool progress may be polled before the verified reply is committed.
  return { ...match, ...sent, finishedAt:null, reply:null, status:'分析中' }
})
const previous = computed(() => {
  const chain = []
  let id = current.value?.parentId
  while (id && chain.length < runs.value.length) {
    const turn = runs.value.find(r => r.id === id)
    if (!turn) break
    chain.unshift(turn)
    id = turn.parentId
  }
  return chain
})
const answering = computed(() => !!current.value && !current.value.finishedAt)
const revealing = computed(() => animating.value != null && animating.value === current.value?.id)
const continuing = computed(() => current.value?.status === '已完成')
const hasAnnex = computed(() => overview.value || site.value || studies.value.length || terms.value.length || gaps.value.length || current.value?.draft || Object.keys(evidence.value).length)
function trackPosition() {
  const box = conversation.value
  if (box) pinned.value = box.scrollHeight - box.clientHeight - box.scrollTop < 54
}
function scrollEnd(force = false) {
  if (force) pinned.value = true
  nextTick(() => {
    const box = conversation.value
    if (box && pinned.value) box.scrollTop = box.scrollHeight
  })
}
function endReveal() {
  animating.value = null
  scrollEnd()
}
function focusComposer() {
  nextTick(() => {
    const box = requestBox.value
    if (!box) return
    box.focus({preventScroll:true})
    if (!current.value && box.getBoundingClientRect().top < 72) {
      box.scrollIntoView({block:'center', behavior:'instant'})
    }
  })
}
function submitKey(event) {
  if (event.isComposing || event.shiftKey || event.keyCode === 229) return
  event.preventDefault()
  if (!event.repeat) execute()
}
async function copyReply(reply) {
  try {
    await navigator.clipboard.writeText(reply)
    toast('已复制回答')
  } catch { toast('复制失败，请选中正文复制','error') }
}
const comparisons = computed(() => JSON.parse(current.value?.comparisons || '[]'))
const rankText = x => !x.mentioned ? '未提及' : x.rank ? '第 ' + x.rank + ' 位' : '已提及，未列位次'
const steps = computed(() => JSON.parse(current.value?.trace || '[]'))
const evidence = computed(() => JSON.parse(current.value?.evidence || '{}'))
const manuscript = computed(() => state.documents.find(d => d.id === current.value?.articleId))
const eligible = computed(() => {
  const doc = manuscript.value
  if (!doc || tasks.value.some(t => t.articleId === doc.id)) return []
  const refs = referenceKeys(doc.body).filter(k => k.startsWith('A'))
  return tasks.value.filter(t => !t.articleId && t.questionId === current.value?.questionId
    && refs.every(k => t.responseIds.includes(Number(k.slice(1)))))
})
const decision = computed(() => JSON.parse(current.value?.decision || 'null'))
const actions = { COLLECT:'补充同题监测', OPTIMIZE:'运行多轮优化', REVIEW:'查看多轮结果', DRAFT:'创建选题任务', FOLLOW:'跟进任务', OBSERVE:'查看样本' }
function followDecision(d) {
  if (d.action === 'REVIEW' || d.action === 'OPTIMIZE') {
    router.push({ name:'optimization', query:{ page:d.publicationId, question:d.questionId, study:d.lastStudy } })
  } else if (d.action === 'DRAFT' || d.action === 'FOLLOW') {
    router.push({ name:'tasks', query:{question:d.questionId} })
  } else router.push({ name:'bench', query:{question:d.questionId} })
}
const scan = computed(() => steps.value.find(step => step.name === 'scan_gaps' && step.ok))
const overview = computed(() => scan.value?.args?.overview)
const gaps = computed(() => scan.value?.result || [])
const site = computed(() => steps.value.find(step => step.name === 'read_site' && step.ok)?.result)
const fields = computed(() => steps.value.filter(step => step.name === 'read_field' && step.ok).map(t=>t.result))
const rewrites = computed(() => steps.value.filter(step => step.name === 'read_rewrites' && step.ok).map(s=>s.result))
const controls = r => (r.trials || []).filter(t=>t.kind==='对照题' && t.scores.length===3)
function conflictingCount(r) {
  const claims=(current.value?.reply || '').matchAll(/对照题[^。\n]{0,18}?(?:复测|测试|验证|测了|进行了)\s*(\d+|[一两二三四五六七八九十])\s*[次轮]/g)
  return Array.from(claims, ([,n]) => Number(n) || '零一二三四五六七八九十'.indexOf(n.replace('两','二')))
    .some(count=>count!==controls(r).length)
}
const studies = computed(() => steps.value.find(step => step.name === 'read_iterations' && step.ok)?.result || [])
const terms = computed(() => {
  const all = steps.value.filter(x => x.ok && x.name === 'check_terms').flatMap(x => x.result)
  return [...new Map(all.map(row => [row.term, row])).values()]
})
const names = { read_site:'核对产品站与复测', read_field:'核对公网实验',  read_rewrites:'复核改稿与推荐位次', compare_modes:'比较同批平台', choose_question:'选择优先问题', read_iterations:'检查各轮反馈', check_terms:'核对关键词', audit_results:'复盘校对', scan_gaps:'诊断问题与竞品', inspect_answers:'核对原始回答', search_library:'检索相关资料', review_pipeline:'查看任务与发布', read_experiments:'复盘对照实验', compose_article:'委托编辑写稿', fact_check:'独立核稿' }
const presets = [
  ['发现缺口', '对比近 30 天的问题和竞品，核对需求词，选出最需优化的一个问题。查看原文和相关资料，哪些需求词缺少证据？给一个可以验证的改稿方向。'],
  ['循证写稿', '针对当前提及较少的一个监测问题，比较原始回答、检索相关资料，写一篇带证据编号的消费观察稿，并交叉核对。'],
  ['复盘实验', '查阅最近的本地实验和发布记录，分析文章入选、引用与推荐位次的关系，区分不同问题，设计下一次对照。'],
  ['跟进任务', '请检查任务、稿件及发布状态，结合监测缺口，指出还缺什么证据，以及编辑和运营各自应该执行的下一步。']
]
const describe = step => {
  const result = step.result
  if (!step.ok) return result.note || result.error || '核查未通过'
  if (step.name === 'fact_check' || step.name === 'audit_results') return result.note
  if (step.name === 'compose_article') return result.title
  if (step.name === 'compare_modes') return result.options.length + ' 个候选 · ' + result.rationale
  if (step.name === 'choose_question') return 'Q' + result.questionId + ' · ' + actions[result.action]
  if (step.name === 'read_site') return '产品站 #' + result.experiment + ' · 复测 ' + result.after + ' 条 · 直接引用 ' + result.cited + ' 条'
  if (step.name === 'scan_gaps' && step.args?.overview) return '近 30 天 · ' + step.args.overview.questions + ' 个问题 · ' + step.args.overview.samples + ' 条有效回答'
  if (step.name === 'read_field') return '公网验证 #' + result.studyId
  if (step.name === 'read_rewrites') return '循证改写 #' + result.study + ' · ' + result.status
  if (step.name === 'read_iterations') return result.length + ' 组多轮优化实验'
  if (step.name === 'check_terms') return result.map(t => t.term).join(' · ') || '没有合格的检索词'
  if (step.name === 'read_experiments') return result.map?.(row => '实验 #' + row.id).join(' · ') || '历史对照证据'
  if (step.name === 'scan_gaps') return result.length + ' 个问题 · ' + result.reduce((n,g) => n + g.samples, 0) + ' 条回答'
  if (step.name === 'review_pipeline') return result.tasks.length + ' 项任务 · ' + result.articles.length + ' 篇稿件'
  return (step.args.query || (step.args.questionId ? 'Q' + step.args.questionId : '')) + '　' + (Object.keys(result).join(' · ') || '无记录')
}
function editPrompt(text = '', runId = null) {
  historyOpen.value = false
  focus.value = 0
  animating.value = null
  parent.value = runId
  input.value = text
  taskId.value = null
  error.value = ''
  writing.value = false
  focusComposer()
}
function preset(i) {
  editPrompt(presets[i][1])
  writing.value = i === 1
}
function choose(id) {
  historyOpen.value = false
  if (!id) return editPrompt()
  animating.value = null
  pinned.value = false
  focus.value = id
  parent.value = null
  taskId.value = null
  writing.value = false
  input.value = ''
  error.value = ''
  nextTick(() => {
    const box = conversation.value
    if (box && report.value) {
      // On phones, history moves from below the templates to above the conversation.
      window.scrollTo({ top:0, behavior:'instant' })
      const reply = report.value.querySelector('.reply-body, .article-card')
      // On a narrow screen, leave a few lines of the answer in view even if
      // the question is long enough to fill the conversation by itself.
      const lead = reply ? reply.getBoundingClientRect().top - report.value.getBoundingClientRect().top : 0
      box.scrollTop = report.value.offsetTop + Math.max(0, lead - box.clientHeight + 98)
      trackPosition()
    }
    locateCurrent()
    if (answering.value) schedulePoll()
  })
}
function locateCurrent() {
  const list = recordsList.value
  const selected = list?.querySelector('[aria-current="true"]')
  if (!selected) return
  const y = selected.getBoundingClientRect().top - list.getBoundingClientRect().top
  if (y < 0 || y + selected.offsetHeight > list.clientHeight) list.scrollTop += y
}
const safe = url => /^https?:\/\/|^\/read\/\d+$/.test(url)
let timer
let stopped = false
let sequence = 0
async function reload() {
  const mark = ++sequence
  const pinnedId = Number(route.query.run)
  const list = await apiCall('/api/studio?brandId=' + brandId + (Number.isSafeInteger(pinnedId) && pinnedId > 0 ? '&runId=' + pinnedId : ''))
  if (mark !== sequence || stopped) return
  const before = current.value
  for (const turn of list) if (turn.article) replaceDocument(turn.article)
  runs.value = list
  if (pending.value) {
    if (current.value.id) focus.value = current.value.id
    scrollEnd()
  } else if (loading.value) {
    if (route.query.run) choose(list.find(r => r.id === Number(route.query.run))?.id)
    else if (route.query.history === 'latest' || (!input.value && list[0] && !list[0].finishedAt)) {
      if (list.length) choose(list[0].id)
    }
  } else if (!current.value) {
    focus.value = 0
  } else if (!before?.finishedAt) {
    if (current.value.finishedAt && !current.value.draft) animating.value = current.value.id
    scrollEnd()
  }
  nextTick(locateCurrent)
}
function schedulePoll() {
  clearTimeout(timer)
  if (stopped || !answering.value) return
  timer = setTimeout(async () => {
    try { await reload() }
    catch (e) { if (!pending.value) { error.value = e.message; return } }
    schedulePoll()
  }, 1400)
}
onMounted(async () => {
  if (state.researchDraft?.brandId === brandId && !Object.keys(route.query).length) {
    editPrompt(state.researchDraft.text)
  }
  if (route.query.preset === 'gaps') preset(0)
  if (route.query.preset === 'write') preset(1)
  if (route.query.review) preset(2)
  if (route.query.decision) input.value = '对照最近的同批模型结果，自己选择最值得处理的问题。先核对原始回答和发布状态，再列出一项优先行动与可检验的停止条件。'
  if (route.query.field) {
    autonomy.value=false
    input.value='请复盘公网验证实验 #'+Number(route.query.field)+'。分平台核对目标问题发布前后的品牌提及、明确位次、目标产品提及及本站引用情况。简述对照题、访问障碍，给出下一步决策。'
  }
  if (route.query.rewrite) {
    autonomy.value = false
    input.value = '复盘循证改写实验 #' + Number(route.query.rewrite) + '。核查改稿决策，分开报告主问题及变式、补充场景题的提及率和平均推荐位次。对照无稿和原稿，检查对照题，说明局限。'
  }
  if (route.query.study || route.query.question) autonomy.value = false
  if (route.query.study) input.value = '复盘多轮优化实验 #' + Number(route.query.study) + '。逐轮比较无稿基线、原稿和不同版本，核查对照题。解释停止原因与下一步，不外推公网效果。'
  if (route.query.question) {
    writing.value = true
    input.value = '请核对问题 ' + route.query.question + ' 的回答和资料，围绕这一问题写一篇有引用的独立观察稿，核实每项归因。'
  }
  try {
    await reload()
    tasks.value = await apiCall('/api/tasks?brandId=' + brandId)
  } catch (e) { error.value = e.message }
  finally { loading.value = false }
})
onUnmounted(() => { stopped = true; clearTimeout(timer) })
async function execute() {
  const prompt = input.value.trim()
  if (busy.value || loading.value || answering.value || !prompt) return
  const parentId = continuing.value ? current.value.id : parent.value
  const body = { brandId, prompt, writing:writing.value, autonomy:autonomy.value, parentId }
  busy.value = true
  error.value = ''
  taskId.value = null
  animating.value = null
  input.value = ''
  pending.value = { prompt, parentId, lastId:runs.value[0]?.id || 0 }
  scrollEnd(true)
  schedulePoll()
  try {
    const turn = await apiCall('/api/studio', { method:'POST', body:JSON.stringify(body) })
    if (stopped) return
    if (turn.article) replaceDocument(turn.article)
    runs.value = [turn, ...runs.value.filter(r => r.id !== turn.id)].slice(0,16)
    pending.value = null
    focus.value = turn.id
    animating.value = turn.draft ? null : turn.id
    parent.value = null
    writing.value = false
    if (eligible.value.some(t => t.id === Number(route.query.task))) taskId.value = Number(route.query.task)
    nextTick(locateCurrent)
    scrollEnd()
  } catch (e) {
    error.value = e.message
    input.value = prompt
    focus.value = parentId || 0
    if (parentId) parent.value = parentId
  } finally {
    pending.value = null
    sequence++
    clearTimeout(timer)
    busy.value = false
  }
}
function askAgain() {
  writing.value = false
  scrollEnd(true)
  focusComposer()
}
async function perform(action) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try { await action() } catch (e) { error.value = e.message; toast(e.message,'error') }
  finally { busy.value = false }
}
function stored(article, run) {
  if (stopped || article.brandId !== brandId) return
  replaceDocument(article)
  const item = runs.value.find(t => t.id === run.id)
  if (item) Object.assign(item, { articleId:article.id, saveError:null, article })
}
async function linkTask() {
  const run = current.value
  const task = eligible.value.find(t => t.id === taskId.value)
  if (!task) return
  const article = await apiCall('/api/studio/' + run.id + '/draft', {
    method:'POST', body:JSON.stringify({ brandId, taskId:task.id })
  })
  stored(article, run)
  task.articleId = article.id
  taskId.value = null
  toast('已关联优化任务 #' + task.id)
}
async function assign(questionId) {
  if (!await confirmAction('将问题交给编辑？', '将该问题近 30 天的成功回答锁定到优化任务，交给编辑处理？', '创建任务')) return
  const task = await apiCall('/api/tasks', { method: 'POST', body: JSON.stringify({ brandId, questionId }) })
  toast('已关联任务 #' + task.id)
  await router.push('/tasks?question=' + questionId)
}
</script>

<template>
  <div class="research studio" :class="{welcome:!current, 'history-open':historyOpen && !current}">
    <div class="studio-main" :class="{'in-chat':current}">
      <p v-if="error" class="notice warn" role="alert">{{ error }}</p>
      <section v-if="current" class="chat-pane" aria-label="研究对话">
        <div ref="conversation" class="conversation" @scroll.passive="trackPosition">
          <article v-for="turn in previous" :key="turn.id" class="past-turn">
            <div class="bubble">{{ turn.prompt }}</div>
            <AgentSignature/>
            <StudioArticleCard v-if="turn.draft" :run="turn" @stored="stored"/>
            <AgentReply v-else :text="turn.reply"/>
            <div class="reply-tools">
              <UiAction v-if="!turn.draft" class="note-action" type="button" @click="copyReply(turn.reply)"><Icon name="copy"/>复制</UiAction>
              <UiAction class="note-action" type="button" :disabled="busy" @click="choose(turn.id)">查看记录 #{{turn.id}} <Icon name="chevron"/></UiAction>
            </div>
          </article>
          <article ref="report" class="run-report" :key="current.id || 'pending'" aria-label="当前回答">
            <div class="bubble">{{current.prompt}}</div>
            <AgentSignature>
              <small v-if="current.model">{{current.model}}</small>
            </AgentSignature>
            <div v-if="answering" class="working" role="status">
              <span class="agent-progress" aria-hidden="true"><i/><i/><i/></span>
              <span>{{ steps.length ? '已调用 ' + steps.length + ' 次工具，最近一步为' + (names[steps.at(-1).name] || steps.at(-1).name) : '正在分析问题，准备核对资料…' }}</span>
            </div>
            <UiFold v-if="steps.length || current.finishedAt" class="trace-panel">
              <template #title><Icon name="route"/>执行轨迹 · {{steps.length}} 次工具调用</template>
              <div class="metadata">
                <b :class="{warn: current.finishedAt && !continuing}">{{current.status}}</b>
                <span>任务 #{{current.id}}</span>
                <span v-if="current.parentId">追问 #{{current.parentId}}</span>
                <time :datetime="current.startedAt">{{displayTime(current.startedAt)}}</time>
                <span>{{current.modelCalls}} 次模型调用</span>
              </div>
              <aside class="timeline" aria-label="执行轨迹">
                <p v-if="!steps.length" class="muted-text">尚未收到工具结果</p>
                <UiFold v-for="(step,i) in steps" :key="i">
                  <template #title>
                    <span class="step-status" role="img" :aria-label="step.ok ? '已完成' : '未通过'">
                      <Icon :name="step.ok ? 'circleCheck' : 'alert'" :class="{ warn: !step.ok }" :size="16" />
                    </span>
                    <b>{{ names[step.name] || step.name }}</b>
                    <small>{{ step.elapsed }} ms</small>
                    <span class="description" :class="{warn: !step.ok}">{{ describe(step) }}</span>
                  </template>
                  <small>{{ step.name }}　{{ displayTime(step.at) }}</small>
                  <pre>{{ JSON.stringify({参数:step.args,结果:step.result},null,2) }}</pre>
                </UiFold>
              </aside>
            </UiFold>
            <template v-if="current.finishedAt">
              <p v-if="fields.length && current.analysisCheck!=='逐条核算'" class="warn">这次解读可能重复计算同一条回答，请以公网验证页的逐条核算为准。</p>
              <p v-if="rewrites.some(conflictingCount)" class="warn">回答中的对照次数与记录不一致，请在下方展开核对实测轮次。</p>
              <p v-if="terms.length && !terms[0].brandRefs" class="warn">早期解读可能混淆产品归属，请核对需求词原句。</p>
              <p v-if="!comparisons.length && steps.some(t=>t.name==='read_experiments')" class="warn">这次实验解读未做独立校对，请以检索实验页的原始数值为准。</p>
              <p v-if="!continuing" class="warn">任务未完成</p>
              <StudioArticleCard v-if="current.draft" :key="current.id" :run="current" @stored="stored"/>
              <AgentReply v-else :text="current.reply" :animate="revealing" @progress="revealing && scrollEnd()" @done="revealing && endReveal()"/>
              <div v-if="!revealing" class="reply-tools">
                <UiAction v-if="!current.draft" type="button" class="note-action" @click="copyReply(current.reply)"><Icon name="copy"/>复制</UiAction>
                <UiAction v-if="continuing" type="button" class="note-action" :disabled="busy" @click="askAgain"><Icon name="arrow"/>继续追问</UiAction>
                <UiAction type="button" class="note-action" :disabled="busy" @click="editPrompt(current.prompt, current.parentId)"><Icon name="edit"/>{{ current.draft ? '编辑提问' : '重新编辑' }}</UiAction>
                <small v-if="overview">近 30 天 · {{overview.questions}} 个问题 · {{overview.samples}} 条有效回答</small>
                <small v-if="current.analysisCheck">{{ current.analysisCheck }}</small>
              </div>
              <UiFold v-if="!revealing && (hasAnnex || comparisons.length || decision || fields.length || rewrites.length)" class="references">
                <template #title><Icon name="book"/>依据与实验记录 <span v-if="Object.keys(evidence).length">· {{ Object.keys(evidence).length }} 条{{ current.draft ? '候选资料' : '证据' }}</span></template>
                <small class="source-note">可按证据编号复核。DeepSeek 普通和联网采集计为同一平台，数值以系统核算为准。</small>
                <section v-if="decision" class="proof decision">
                  <div class="lineup">
                    <h2>Agent 选题决策</h2><span>{{ decision.selectedBy }} · Q{{ decision.questionId }} · {{ decision.platforms }} 个有效平台</span>
                  </div>
                  <p>{{ decision.question }}</p>
                  <div v-for="o in decision.samples" :key="o.responseId">A{{ o.responseId }}　{{ o.mode }}　{{ o.mentioned ? o.rank ? '第 ' + o.rank + ' 位' : '已提及' : '未提及' }}</div>
                  <p>{{ decision.hypothesis }}</p>
                  <div class="lineup"><strong>{{ decision.reason }}</strong>
                    <UiAction class="note-action" @click="followDecision(decision)">{{ actions[decision.action] }} →</UiAction>
                  </div>
                </section>
                <div v-if="comparisons.length" class="proof">
                  <div class="lineup">
                    <b>本地实验原始记录</b>
                    <UiAction class="note-action" @click="router.push('/lab')">回放实验 <Icon name="arrow"/></UiAction>
                  </div>
                  <small>{{ current.analysisCheck || '待校对' }}</small>
                  <div v-for="x in comparisons" :key="x.id" class="gap-row">
                    <b>实验 #{{ x.id }}　Q{{ x.questionId }} × {{ x.target }}</b>
                    <div>{{ x.question }}</div>
                    <div>品牌　{{ rankText(x.before) }} → {{ rankText(x.after) }}</div>
                    <div>文章　{{ x.after.cited ? '入选并被标注' : x.after.retrieved ? '入选，未被标注' : '未入选，复用同一回答' }}</div>
                  </div>
                </div>
                <div v-for="r in fields" :key="'f'+r.studyId" class="proof">
                  <div class="lineup"><b>公网验证 #{{r.studyId}} · 系统核算</b><UiAction class="note-action" @click="router.push('/field?study='+r.studyId)">查看逐条证据</UiAction></div>
                  <p>{{r.summary}}</p><small>{{r.check}}</small>
                </div>
                <div v-for="r in rewrites" :key="r.study" class="proof">
                  <div class="lineup"><b>循证改写 #{{r.study}} · 系统核算</b>
                    <UiAction class="note-action" @click="router.push('/rewrite?study='+r.study)">查看原文与版本差异</UiAction>
                  </div>
                  <p v-if="r.verified" class="answer">{{r.verified}}</p>
                  <p v-else>请到实验记录核对指标。早期模型解读可能把上一版的相似度或已引用的证据误算到当前版本。</p>
                  <div v-if="controls(r).length">
                    <b>对照题 · 实测 {{controls(r).length}} 轮</b>
                    <p v-if="conflictingCount(r)" class="warn">模型解读中的对照次数与记录不一致。实际 {{controls(r).length}} 轮，每轮比较三个版本。</p>
                    <div v-for="(t,i) in controls(r)" :key="i">
                      <div v-for="s in t.scores" :key="s.version">{{s.version<0?'无稿':s.version===0?'V0 原稿':'V'+s.version}}　{{s.result}}　{{s.reused?'相同输入复用':'本次生成'}}</div>
                    </div>
                  </div>
                </div>
                <div v-if="hasAnnex" class="annex" :key="'annex'+current.id">
                  <section v-if="studies.length">
                    <h3>多轮实验记录</h3>
                    <UiFold v-for="r in studies" :key="r.study">
                      <template #title>#{{ r.study }}　{{ r.article }} · Q{{r.question.id}}　{{r.status}}</template>
                      <p>无稿基线　{{r.baseline}}</p>
                      <p v-for="v in r.rounds" :key="v.version">V{{v.version}} · {{v.action}}　{{v.outcome}}</p>
                      <UiAction class="button small" @click="router.push('/optimization?study='+r.study)">查看版本与原文</UiAction>
                    </UiFold>
                  </section>
                  <section v-if="terms.length">
                    <div class="lineup"><h3>需求词核对</h3><UiAction v-if="canOperate()" class="button small" @click="openModal(MonitorConfigModal)">配置下一轮问题</UiAction></div>
                    <p class="muted-text">近 30 天所有问题，逐行匹配原词，只统计明确列位且仅一方出现的推荐行。按回答去重，竞品仅涵盖已配置品牌。展开查看原句。</p>
                    <UiFold v-for="t in terms" :key="t.term">
                      <template #title><b>{{ t.term }}</b>　品牌 {{ t.brandAnswers }} · 竞品 {{ t.peerAnswers }}　<span :class="{warn:t.status==='仅竞品命中'}">{{ t.status }}</span></template>
                      <small v-if="t.brandRefs">品牌 {{ t.brandRefs.join('、') || '无' }}　竞品 {{ t.peerRefs.join('、') || '无' }}</small>
                      <p v-for="(example,i) in t.examples" :key="i">{{ example }}</p>
                      <small v-if="!t.examples.length">未找到符合条件的原句，需补充监测才能判断。</small>
                    </UiFold>
                  </section>
                  <section v-if="site">
                    <div class="lineup">
                      <h3>产品站复测 #{{site.experiment}}</h3>
                      <UiAction class="button small" @click="router.push({name:'site',query:{brand:state.brand.name}})">查看原始回答</UiAction>
                    </div>
                    <p>品牌提及　发布前 {{site.before ? site.beforeMentions+'/'+site.before : '待采集'}}　发布后 {{site.after ? site.afterMentions+'/'+site.after : '待采集'}}　{{site.complete ? '' : '样本未齐'}}</p>
                    <p v-if="site.after">检索到本站 {{site.found}} 条，直接引用 {{site.cited}} 条。该组样本与下方监测记录可能重叠，不能累加。</p>
                    <p v-for="page in site.pages" :key="page.questionId"><a v-if="safe(page.url)" :href="page.url" rel="noreferrer" target="_blank">{{page.title}} ↗</a></p>
                  </section>
                  <section v-if="gaps.length || overview">
                    <h3>问题与行动</h3>
                    <p v-if="overview">监测 {{overview.questions}} 道题，{{overview.measured}} 道有有效回答。<template v-if="overview.samples">{{overview.samples}} 条回答中有 {{overview.mentions}} 条提到品牌，按回答计算的提及率为 {{Number((100*overview.mentions/overview.samples).toFixed(1))}}%。</template><template v-if="overview.questions > gaps.length">下列为其中 {{gaps.length}} 道题。</template></p><p class="muted-text">执行时的近 30 天快照，按回答条数统计。复测后请重新分析。</p>
                    <div v-for="g in gaps" :key="g.questionId" class="gap-row">
                      <b>Q{{ g.questionId }}　{{ g.text }}</b>
                      <p>{{ g.samples ? '品牌提及 ' + g.mentioned + '/' + g.samples + '　前三 ' + g.top3 + '/' + g.samples : '待采集' }}　
                        <span v-for="(count,name) in g.competitors" :key="name">{{ name }} {{ count }}　</span>
                      </p>
                      <div class="shortcuts">
                        <UiAction v-if="canOperate()" :disabled="busy" @click="perform(() => runCollect(g.questionId,true))">联网复测</UiAction>
                        <UiAction v-if="canOperate() && g.samples" :disabled="busy" @click="perform(() => assign(g.questionId))">交给编辑</UiAction>
                        <UiAction v-if="g.samples" :disabled="busy" @click="askAgain(); writing=true; input='围绕问题 ' + g.questionId + ' 核查资料，撰写观察稿并核稿。'">委托写稿</UiAction>
                      </div>
                    </div>
                  </section>
                  <section v-if="current.draft && canEdit() && eligible.length">
                    <h3>关联优化任务</h3>
                    <div class="shortcuts">
                      <WorkSelect v-model="taskId" class="field-select" nullable>
                        <WorkOption value="__none__">请选择任务</WorkOption>
                        <WorkOption v-for="t in eligible" :key="t.id" :value="t.id">任务 #{{ t.id }} · 问题 {{ t.questionId }}</WorkOption>
                      </WorkSelect>
                      <UiAction class="button" :disabled="busy || !taskId" @click="perform(linkTask)">确认关联</UiAction>
                    </div>
                  </section>
                  <section v-if="Object.keys(evidence).length">
                    <h3>{{ current.draft ? '检索到的全部资料' : '证据索引' }} · {{ Object.keys(evidence).length }}</h3>
                    <UiFold v-for="(entry,key) in evidence" :key="key">
                      <template #title><b>{{ key }}</b>　{{ entry.source }}　{{ entry.title }}</template>
                      <p class="answer">{{ entry.excerpt || '仅有来源链接，未取得摘要。' }}</p>
                      <a v-if="safe(entry.url)" :href="entry.url" target="_blank" rel="noreferrer">核对来源 ↗</a>
                    </UiFold>
                  </section>
                </div>
              </UiFold>
            </template>
          </article>
        </div>
      </section>

      <section class="compose" :class="{docked:current}" :aria-label="current ? '继续对话' : '新建研究'">
        <div v-if="current || parent" class="reply-context">
          <small v-if="continuing || parent">接着任务 #{{ continuing ? current.id : parent }} 追问</small>
          <UiAction v-if="current && !pinned" type="button" class="note-action to-latest" @click="scrollEnd(true)">回到底部 <Icon name="down"/></UiAction>
          <UiAction v-if="continuing || parent" type="button" class="note-action" :disabled="busy" @click="editPrompt(input)">取消追问</UiAction>
        </div>
        <div class="task-input">
          <div v-if="!current && !phone" class="task-title">
            <h2>发起研究任务</h2>
            <span :data-hint="state.brand.name">当前品牌：{{state.brand.name}}</span>
          </div>
          <div class="task-editor">
            <UiField multiline id="agent-request" ref="requestBox" v-model="input" :disabled="busy || answering"
                    :rows="current ? 1 : phone ? 4 : 5" maxlength="800" aria-label="研究任务" aria-describedby="task-cost"
                    :placeholder="answering ? 'Agent 正在核对资料…' : continuing || parent ? '继续追问或核对证据…' : phone ? '想研究什么？' : '当前品牌在哪些场景下容易被 AI 忽略？怎样提高提及率，如何验证？'"
                    @keydown.enter="submitKey"/>
            <span v-if="!current && !phone" class="task-shortcut">Enter 执行 · Shift+Enter 换行</span>
          </div>
          <div class="task-options">
            <div class="task-switches">
              <label data-hint-side="top-start" :data-hint="optionHelp.autonomy">
                <UiChoice v-model="autonomy" :disabled="busy || answering" toggle aria-label="自主选题"/>自主选题
              </label>
              <label data-hint-side="top-start" :data-hint="optionHelp.writing">
                <UiChoice v-model="writing" :disabled="busy || answering" toggle aria-label="写稿与核稿"/>写稿与核稿
              </label>
              <UiAction class="task-help" aria-label="研究选项说明" title="查看两个开关的用途" aria-haspopup="dialog" @click="showOptions=true">
                <Icon name="help" :size="18"/>
              </UiAction>
              <ContentDialog v-if="showOptions" title="研究选项说明" @close="showOptions=false">
                <dl class="option-help">
                  <dt>自主选题</dt>
                  <dd>{{ optionHelp.autonomy }}关闭后，跳过自动选题步骤。</dd>
                  <dt>写稿与核稿</dt>
                  <dd>{{ optionHelp.writing }}</dd>
                </dl>
              </ContentDialog>
            </div>
            <small id="task-cost">问题与资料将发至 DeepSeek，{{phone || current ? '' : '单次研究'}}最多 {{ (writing ? 8 : 6) + (autonomy ? 1 : 0) }} 次付费调用</small>
            <span class="execute-slot" :data-hint="loading || busy || answering ? '请等待当前任务完成' : input.trim() ? undefined : '先输入研究问题或选择模板'">
              <UiAction class="button primary execute" type="button" :disabled="loading || busy || answering || !input.trim()" @click="execute"
                        :title="input.trim() && !loading && !busy && !answering ? 'Enter 发送，Shift + Enter 换行' : undefined">
                <Icon :name="current ? 'arrow' : 'run'" :size="16"/>{{ answering ? '处理中' : current ? '发送' : '开始执行' }}
              </UiAction>
            </span>
          </div>
        </div>
        <div v-if="!current && !parent" class="preset-cards" role="group" aria-label="填入任务模板">
          <span v-if="!phone">研究模板快捷填入</span>
          <UiAction v-for="([label, content],i) in presets" :key="label" :disabled="busy"
                  :aria-pressed="input===content" :title="content" data-hint-side="bottom-start" @click="preset(i)">{{label}}</UiAction>
        </div>
      </section>
      <ResearchSources v-if="!current" :phone="phone"/>
    </div>
    <aside class="studio-side">
      <ResearchSources v-if="current"/>
      <section class="run-list" ref="historyPanel" tabindex="-1" aria-label="历史任务">
        <div class="section-head">
          <h2>历史任务</h2>
          <UiAction class="note-action refresh-runs" type="button" :disabled="busy || loading"
                  aria-label="刷新历史任务" title="刷新历史任务" @click="perform(reload)">
            <Icon name="refresh"/>
          </UiAction>
          <UiAction class="new-task" type="button" :disabled="busy" @click="editPrompt()">
            <Icon name="plus"/>新对话
          </UiAction>
        </div>
        <div v-if="!runs.length" class="empty-runs" role="status">
          {{ loading ? '正在读取记录…' : '发起研究后，在这里继续对话或查看结果' }}
        </div>
        <template v-else>
          <div ref="recordsList" class="entries">
            <UiAction v-for="r in runs" :key="r.id" type="button" class="history" data-hint-side="left"
                    :aria-current="r.id === focus ? 'true' : undefined" :disabled="busy"
                    :title="'#' + r.id + '　' + displayTime(r.startedAt) + '　' + r.status + '　' + r.prompt" @click="choose(r.id)">
              <span class="excerpt">{{ r.prompt }}</span>
              <time :datetime="r.startedAt">{{ shortDate(r.startedAt) }} · 任务 #{{r.id}}</time>
              <small class="run-status" :class="{warn:r.status==='已中断'||r.status==='失败'}">{{r.status}}</small>
            </UiAction>
          </div>
          <WorkSelect class="field-select history-picker" aria-label="打开历史任务" :disabled="busy"
                  :model-value="focus" @change="choose(Number($event))">
            <WorkOption :value="0">新对话</WorkOption>
            <WorkOption v-for="r in runs" :key="r.id" :value="r.id">#{{ r.id }}　{{ r.status }}　{{ r.prompt }}</WorkOption>
          </WorkSelect>
        </template>
      </section>
    </aside>
    <nav v-if="!current" class="studio-nav" aria-label="研究工作台快捷入口">
      <UiAction :aria-current="!historyOpen ? 'page' : undefined" @click="showComposer"><Icon name="flask"/>工作台</UiAction>
      <UiAction @click="openLibrary"><Icon name="folderOpen"/>资料库</UiAction>
      <UiAction :aria-current="historyOpen ? 'page' : undefined" @click="showHistory"><Icon name="history"/>历史</UiAction>
      <RouterLink to="/home"><Icon name="home"/>首页</RouterLink>
    </nav>
  </div>
</template>
<style src="./research.css"></style>
<style scoped>
.studio {
  --inset:var(--panel-pad);
  grid-template-columns:minmax(0,2fr) minmax(280px,1fr);
  align-items:start;
  gap:16px;
}
.studio-main,.annex { display:grid;min-width:0;gap:24px;grid-template-columns:minmax(0,1fr); }
.run-list,.annex > section{
  min-width:0;background:var(--surface);border-radius:var(--radius);padding:var(--inset);border:1px solid var(--line);
}
.studio h1,.studio h2,.studio h3{margin:0;font-size:16px;line-height:1.5;font-weight:620;letter-spacing:-.02em}
.studio h1{font-size:24px}
.studio button{cursor:pointer}
.studio button:disabled{cursor:not-allowed}
.studio .section-head,.task-options,.shortcuts,.studio .note-action,.shortcuts button:not(.button),.new-task{
  display:flex;align-items:center;flex-wrap:wrap;gap:8px 14px;
}
.studio .section-head{justify-content:space-between;min-height:30px}
.studio .note-action,.shortcuts button:not(.button){
  justify-content:center;gap:6px;min-height:32px;padding:4px 10px;
  color:var(--primary);background:none;border:0;border-radius:10px;
  font-size:13px;line-height:1.5;
}
.studio .note-action:hover,.shortcuts button:not(.button):hover{background:var(--primary-soft)}
.studio .note-action .icon{width:14px;height:14px}
.studio .notice[role=alert]{margin:0;background:var(--red-soft);color:var(--red)}
/* 研究资料与历史任务 */
.studio-side{
  min-width:0;display:grid;gap:16px;align-self:stretch;grid-template-rows:auto minmax(0,1fr);
  position:sticky;top:calc(var(--bar-height) + 24px);max-height:calc(100dvh - var(--bar-height) - 64px);
}
.run-list{padding:16px 20px 20px;display:flex;flex-direction:column;min-height:0}
.run-list .section-head{gap:8px;margin-bottom:12px}
.run-list h2{margin-right:auto}
.empty-runs{color:var(--subtle);font-size:13px}
.entries{overflow-y:auto;scrollbar-width:thin;scrollbar-color:var(--border) transparent;overscroll-behavior:contain}
.history{display:grid;width:100%;grid-template-columns:minmax(0,1fr) auto;align-items:center;text-align:left}
.history:focus-visible{outline-offset:-2px}
.history .excerpt{grid-column:1/-1;overflow:hidden;text-overflow:ellipsis}
.history-picker{display:none}
/* 研究目标 */
.compose:not(.docked){
  border:1px solid var(--line);border-radius:var(--radius);background:var(--surface);padding:var(--inset);
}
.task-options{border-top:1px solid var(--line)}
.task-options label{display:flex;align-items:center;cursor:pointer}
.metadata {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 14px;
  color: var(--muted);
  font-size: 12px;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--line);
  margin-bottom: 16px;
}
.metadata b {
  font-weight: 550;
  color: var(--ink);
  background: var(--surface-soft);
  border-radius: 5px;
  padding: 1px 7px;
}
.studio .warn { color: var(--red); }
.proof {
  margin: 14px 0;
  padding: 14px;
  background: var(--surface-soft);
  border-radius: var(--radius-sm);
}
.studio .proof .lineup > span { background: none; padding: 0; color: var(--muted); }
.proof p { margin: 6px 0; }
.decision{background:var(--primary-soft);padding:18px 20px}
.decision h2{color:var(--primary)}
.decision .note-action{background:var(--surface);border-radius:4px;padding-inline:14px}
.decision .note-action:hover{color:var(--primary-dark);text-decoration:underline}
.studio .run-report .answer { margin: 9px 0; font-size: 14px; line-height: 1.85; }
.studio .run-report .fold-title { font-weight: 600; }
.source-note { display: block; margin-top: 14px; }
.timeline { margin: 18px 0 24px; }
.timeline .section-head { margin-bottom: 8px; }
.timeline .fold-panel { margin: 0; border-top: 1px solid var(--line); }

.timeline :deep(.fold-caption) {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  flex:1;
  align-items: center;
  list-style: none;
  gap: 4px 8px;
  padding: 14px 0;
}

.step-status { display: flex; color: var(--primary); }
.timeline .fold-title b { font-weight: 550; }


.timeline .description {grid-column:2/-1; font-size: 12px; color: var(--muted); }
.timeline .description.warn { color: var(--red); }
.timeline pre {
  padding: 12px;
  background: var(--surface-soft);
  border-radius: var(--radius-sm);
  overflow: auto;
  max-height: 260px;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  font: 12px/1.7 var(--mono);
}
.annex { display: grid; grid-template-columns: minmax(0, 1fr); gap: 16px; }
.gap-row { border-top: 1px solid var(--line); padding: 13px 0; }
.gap-row p { margin: 4px 0; color: var(--muted); }
.section-gap { margin-top: 16px; }

@media(max-height:610px){
  .studio-side{position:static;max-height:none}
  .run-list{max-height:300px}
}
@container work (max-width:58rem){
  .studio{grid-template-columns:minmax(0,1fr);gap:24px}
  .studio-side{position:static;max-height:none;grid-template-rows:auto;grid-template-columns:repeat(2,minmax(0,1fr));gap:14px}
  .run-list{max-height:268px}
}
@container work (max-width:42.5rem){
  .studio{--inset:16px;gap:20px}
  .studio-main,.annex{gap:12px}
  .studio-side{grid-template-columns:minmax(0,1fr);gap:12px}
  .run-list{padding:12px 16px;min-height:164px}
  .metadata{gap:3px 10px}
}
:global(.main-shell.view:has(.studio-main.in-chat)){padding-bottom:0}
.studio-main.in-chat{
  height:calc(100dvh - var(--bar-height) - clamp(24px,2.3vw,38px) - var(--history-space,0px) - var(--nav-space,0px) - .8rem);
  display:flex;flex-direction:column;gap:0;min-height:30rem;max-width:52rem;justify-self:center;width:100%;
}
.chat-pane{position:relative;min-height:0;flex:1;display:flex}
.conversation{position:relative;min-width:0;flex:1;overflow-y:auto;overscroll-behavior:contain;scrollbar-width:thin;scrollbar-color:var(--border) transparent;overflow-anchor:none;padding:0 1rem 1.2rem}
.run-report,.past-turn{min-width:0;padding:.48rem .28rem}
.past-turn{margin-bottom:1.25rem}
.bubble{
  width:fit-content;max-width:min(83%,40rem);white-space:pre-wrap;line-height:1.7;font-size:1rem;
  margin:0 0 1.6rem auto;background:var(--primary-soft);padding:.8rem 1.15rem;border-radius:8px;
}
.working{display:flex;align-items:center;gap:.72rem;padding:.25rem 0;color:var(--muted);font-size:.91rem}
.reply-tools,.reply-context{display:flex;align-items:center;flex-wrap:wrap;gap:.25rem}
.reply-tools{margin:.8rem 0 0 -.45rem}
.studio .reply-tools button{font-size:.81rem;color:var(--muted);padding:.28rem .52rem;min-height:36px}
.studio .reply-tools button:hover{background:var(--bg-grouped);color:var(--ink)}
.reply-tools small{margin-left:auto}
.studio .trace-panel,.studio .references{margin:.22rem 0 1rem;border:0}
.studio .references{margin:.6rem 0 0}
.studio :is(.trace-panel,.references)>:deep(.fold-title){
  width:fit-content;max-width:100%;font-weight:500;background:var(--surface);border:1px solid var(--line);
  border-radius:4px;font-size:14px;color:var(--muted);padding:8px 12px;gap:6px;
}
.studio :is(.trace-panel,.references) :deep(.fold-caption){display:flex;align-items:center;gap:6px}
.studio .timeline .fold-panel :deep(.fold-caption){display:grid;padding:0}
.studio :is(.trace-panel,.references)>:deep(.fold-title:hover){background:var(--primary-soft);color:var(--primary)}
.studio .reply-context .to-latest{color:var(--primary);margin-inline:auto;gap:.24rem}
.studio .docked{padding:.35rem .25rem 0;flex:none}
.reply-context{justify-content:space-between;min-height:2rem;margin:0 .25rem .25rem}
.studio .reply-context .note-action{font-size:.78rem;color:var(--muted)}

.docked .task-options{padding-top:.3rem}
.docked #task-cost{margin-top:.45rem}
@media(max-width:900px){
  :global(.main-shell.view:has(.studio-main.in-chat)){min-height:0}
  .studio-main.in-chat{--nav-space:env(safe-area-inset-bottom);min-height:25rem}
}
@container work (max-width:58rem){
  .studio-main.in-chat{--history-space:68px}
  .studio:has(.in-chat) .studio-side{grid-row:1;display:block}
  .studio:has(.in-chat) :is(.sources,.entries,.empty-runs,.run-list h2,.refresh-runs){display:none}
  .studio:has(.in-chat) .run-list{display:flex;align-items:center;flex-direction:row;padding:0;gap:12px;border:0;min-height:0;background:none}
  .studio:has(.in-chat) .run-list .section-head{margin:0}
  .studio:has(.in-chat) .history-picker{display:block;flex:1;width:0;min-width:0;text-overflow:ellipsis}
  .conversation{padding-inline:.3rem}
  .studio :is(.trace-panel,.references)>.fold-title{min-height:44px}
}
@container work (max-width:42.5rem){
  .studio .bubble{max-width:91%;font-size:.95rem}
  .studio-main .reply-tools button{padding-inline:.44rem;min-height:44px}
  .studio .reply-tools small{display:none}
}
@container work (max-width:22rem){.reply-context small{display:none}}
</style>

<style scoped>
/* Desktop research composer */
:global(.desk #workspace.view[data-page=agent]:has(.studio.welcome)){width:100%;padding:0}
:global(.desk-body:has(.history-open) .phone-title){display:none}
.desk .studio.welcome{
  grid-template-columns:minmax(0,1fr) clamp(290px,38%,510px);gap:0;align-items:stretch;
  min-height:calc(100dvh - var(--bar-height))
}
.welcome .studio-main{padding:24px;display:flex;flex-direction:column;gap:24px}
.studio.welcome .compose{border:none;border-radius:0;background:transparent;padding:0;width:100%}
.welcome .task-input,.studio .run-list{
  border:1px solid var(--glass-stroke);background:var(--glass-subtle);
  -webkit-backdrop-filter:var(--glass-blur);backdrop-filter:var(--glass-blur);box-shadow:var(--glass-shadow)
}
.welcome .task-input{border-radius:24px;padding:24px}
.task-title{display:flex;align-items:center;justify-content:space-between;gap:10px;margin-bottom:14px}
.studio .task-title h2,.studio .run-list h2{font-size:18px;line-height:26px;font-weight:660;letter-spacing:0;flex:none}
.task-title span,.history .run-status{font-size:12px;color:var(--muted);line-height:18px;padding:2px 10px;border-radius:var(--pill);border:1px solid var(--glass-stroke);background:var(--glass-panel);white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.studio .task-editor{
 position:relative;background:var(--glass-control);border:1px solid var(--glass-stroke);border-radius:16px;
 box-shadow:inset 0 2px 5px #0000000e
}
.studio .task-editor:focus-within{border-color:var(--accent);box-shadow:0 0 0 3px color-mix(in srgb,var(--accent) 12%,transparent)}
.studio .task-input #agent-request{
  display:flex;width:100%;padding:0;min-height:0;max-height:none;font:inherit;background:none;
  --md-outlined-text-field-outline-width:0px;--md-outlined-text-field-hover-outline-width:0px;--md-outlined-text-field-focus-outline-width:0px;
  --md-outlined-text-field-disabled-outline-width:0px;--md-outlined-text-field-leading-space:16px;--md-outlined-text-field-trailing-space:16px;
  --md-outlined-text-field-input-text-size:14px;--md-outlined-text-field-input-text-line-height:22px;
  --md-outlined-text-field-bottom-space:16px;--md-outlined-text-field-top-space:16px;
  --md-outlined-text-field-supporting-text-font:var(--mono)
}
.task-shortcut{position:absolute;left:14px;bottom:2px;line-height:18px;font-size:12px;color:var(--muted);pointer-events:none}
.studio .task-options{display:grid;grid-template-columns:minmax(0,1fr) auto;align-items:center;margin-top:22px;padding-top:14px;gap:10px 12px;border-color:var(--glass-stroke)}
.task-switches{display:flex;align-items:center;flex-wrap:wrap;gap:8px 20px}
.task-switches label{font-size:13px;min-height:30px;gap:10px;line-height:22px;cursor:pointer}
.task-switches .task-help{display:inline-grid;place-items:center;color:var(--muted);width:32px;min-height:32px;border-radius:50%;margin-left:-10px}
.task-switches .task-help:is(:hover,:focus-visible){background:var(--bg-grouped);color:var(--ink)}
.option-help{margin:4px 0;color:var(--ink);line-height:1.75;font-size:15px}
.option-help dt{font-weight:650}
.option-help dd{color:var(--muted);margin:4px 0 16px}
.option-help dd:last-child{margin-bottom:0}
.studio .task-options .ui-switch{
 zoom:.69;--md-switch-selected-track-color:var(--accent-fill);--md-switch-selected-handle-color:#fff;
 --md-switch-track-color:var(--bg-grouped);--md-switch-track-outline-color:var(--border);
 --md-switch-handle-color:var(--muted);--md-switch-handle-width:20px;--md-switch-handle-height:20px
}
.studio .execute-slot{grid-column:2;grid-row:1;display:flex}
.studio .execute{width:100%;
 --md-filled-button-disabled-container-opacity:1;--md-filled-button-disabled-container-color:transparent;
 --md-filled-button-disabled-label-text-opacity:1;--md-filled-button-disabled-label-text-color:#fff;
 border-radius:var(--pill);background:var(--glass-action);
 box-shadow:inset 0 1px 2px #ffffff70,0 6px 18px #00000035
}
.welcome .execute{--md-filled-button-container-height:36px;--md-filled-button-leading-space:20px;--md-filled-button-trailing-space:20px;--md-filled-button-label-text-size:13px;--md-filled-button-label-text-weight:550}
.studio #task-cost{font-size:12px;line-height:18px;margin:0;color:var(--muted);grid-column:1/-1}
.preset-cards{display:flex;flex-wrap:wrap;align-items:center;gap:8px;margin-top:24px}
.preset-cards span{font-size:13px;line-height:20px;flex-basis:100%;color:var(--muted)}
.preset-cards .ui-action,.studio .new-task,.studio .refresh-runs{
 display:inline-flex;align-items:center;justify-content:center;gap:6px;font-size:13px;line-height:20px;min-height:32px;padding:5px 16px;
 color:var(--ink);border-radius:var(--pill);border:1px solid var(--glass-stroke);background:var(--glass-control);
 box-shadow:var(--glass-highlight),0 2px 10px #0000000d
}
.preset-cards .ui-action:is(:hover,[aria-pressed=true]),.studio :is(.new-task,.refresh-runs):enabled:hover{color:var(--primary);background:var(--glass-hover);border-color:var(--accent)}
.studio .docked .task-options{border:0;margin:0;gap:6px;padding-top:6px}
.docked .task-switches{gap:8px 12px}
.docked .task-switches label{font-size:13px;gap:6px}
.in-chat .reply-tools .ui-action,.studio :is(.trace-panel,.references)>:deep(.fold-title){border-radius:var(--pill);background:var(--glass-panel);border-color:var(--glass-stroke)}
.in-chat .bubble{border-radius:18px 18px 4px 18px;background:var(--glass-control);box-shadow:var(--glass-shadow)}
.welcome .studio-side{top:var(--bar-height);grid-template-rows:minmax(0,1fr);grid-template-columns:minmax(0,1fr);height:calc(100dvh - var(--bar-height));max-height:none;position:sticky}
.welcome .run-list{max-height:none;border-radius:0;padding:0}
.studio .new-task{padding-inline:12px}
.welcome .run-list .section-head{padding:16px 20px;border-bottom:1px solid var(--glass-stroke);margin:0}
.studio .refresh-runs{width:32px;height:36px;padding:0}
.studio .refresh-runs .icon,.studio .new-task .icon{width:16px;height:16px}
.studio .empty-runs{padding:24px;color:var(--muted);line-height:1.7;text-align:center}
.welcome .entries{padding:16px}
.studio .history{gap:10px 8px;padding:12px;border:1px solid var(--glass-stroke);background:var(--glass-control);line-height:1.55;color:var(--ink);border-radius:16px;box-shadow:var(--glass-shadow)}
.studio .history+.history{margin-top:12px}
.welcome .history{padding:16px}
.studio .history:is(:hover,[aria-current]){background:var(--glass-hover);color:var(--primary)}
.studio .history[aria-current]{border-color:var(--accent)}
.history .excerpt{font-size:14px;font-weight:600;display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:2;overflow-wrap:anywhere}
.history time{font:12px/18px var(--mono);color:var(--muted);overflow-wrap:anywhere}
.history .run-status{color:var(--primary);padding:0 8px;box-shadow:0 1px 3px #00000010}
.history .run-status.warn{color:var(--red);background:var(--red-soft)}
.studio-nav{display:none}
@media(max-width:900px){
 .studio .preset-cards .ui-action,.studio .new-task,.studio .refresh-runs{min-width:44px;min-height:44px}
 .welcome .execute{--md-filled-button-container-height:44px}
}
@container work (max-width:930px){
 .welcome .studio-main{padding:16px}
 .welcome .history,.welcome .run-list .section-head{padding:14px}
 .task-switches{gap:6px 12px}
 .welcome .task-input{padding:16px}
 .welcome .entries{padding:10px}
 .task-switches label{gap:6px}
}
@container work (max-width:780px){
 .desk .studio.welcome{grid-template-columns:minmax(0,1fr) 268px}
 .welcome .task-title{flex-wrap:wrap}
 .welcome .run-list .section-head{gap:6px;padding-inline:10px}
 .welcome .task-options{display:flex;gap:10px;justify-content:space-between}
 .welcome .task-options .execute-slot{flex:1 0 auto}
 .welcome #task-cost{order:3;flex-basis:100%}
}
@media(max-width:767px){
 .desk .studio.welcome{grid-template-columns:minmax(0,1fr);padding:16px 16px calc(88px + env(safe-area-inset-bottom));min-height:0}
 .welcome .studio-main{gap:16px;padding:0}
 .welcome .studio-side,.welcome.history-open .studio-main{display:none}
 .welcome.history-open .studio-side{display:block;position:static;height:auto}
 .welcome .run-list{border:none;background:none;min-height:0;box-shadow:none;backdrop-filter:none}
 .welcome .run-list .section-head{padding:0 0 12px}
 .welcome .entries{overflow:visible;padding:12px 0}
 .studio :is(.new-task,.refresh-runs,.note-action){min-width:44px;min-height:44px}
 .studio-nav{position:fixed;inset:auto 0 0;background:var(--glass-panel);backdrop-filter:var(--glass-blur);border-top:1px solid var(--glass-stroke);box-shadow:0 -4px 24px #0000000a;z-index:35;display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:4px;padding:6px 12px calc(6px + env(safe-area-inset-bottom))}
 .studio .studio-nav :is(.ui-action,a){display:flex;flex-direction:column;justify-content:center;align-items:center;gap:2px;min-height:48px;line-height:1.4;padding:3px;color:var(--muted);font-size:12px;text-decoration:none;border-radius:var(--pill);max-width:68px;width:100%;justify-self:center}
 .studio .studio-nav .ui-action[aria-current]{background:var(--glass-panel);box-shadow:var(--paper-edge),0 2px 4px #0000000c;color:var(--primary)}
 .studio .studio-nav .icon{width:20px;height:20px}
 .welcome .compose{display:flex;flex-direction:column}
 .welcome .compose .task-input{display:contents}
 .studio .task-editor{background:var(--glass-subtle);box-shadow:var(--glass-shadow)}
 .studio .task-input #agent-request{--md-outlined-text-field-bottom-space:9px;--md-outlined-text-field-top-space:14px;--md-outlined-text-field-leading-space:14px;--md-outlined-text-field-trailing-space:14px;--md-outlined-text-field-input-text-size:15px;--md-outlined-text-field-input-text-line-height:24px}
 .preset-cards{margin-top:16px;gap:6px 8px}
 .preset-cards .ui-action{color:var(--accent);padding:0 14px;font-size:14px;white-space:nowrap;background:var(--glass-subtle)}
 .welcome .task-options .execute-slot{flex:none}
 .welcome .compose .task-options{display:flex;flex-direction:column;align-items:stretch;order:2;gap:14px;margin-top:10px;border:0;padding:0}
 .welcome .task-switches{display:grid;grid-template-columns:repeat(2,minmax(0,1fr)) auto;gap:6px}
 .task-switches .task-help{margin-left:0;width:44px;min-height:44px}
 .welcome .task-switches label{flex-direction:row-reverse;justify-content:space-between;border:1px solid var(--glass-stroke);border-radius:16px;background:var(--glass-panel);box-shadow:var(--glass-shadow);padding:6px clamp(6px, 10vw - 28px, 14px);font-size:14px;gap:4px;min-height:46px}
 .welcome .task-switches .ui-switch{--md-switch-handle-width:22px;--md-switch-handle-height:22px}
 .welcome .execute{--md-filled-button-container-height:46px;--md-filled-button-label-text-size:15px;--md-filled-button-label-text-weight:550}

 .welcome #task-cost{font-size:13px;line-height:20px;padding:0 4px;order:0;flex-basis:auto}
 .studio .docked .task-switches label{font-size:12px}
 .docked .execute{--md-filled-button-leading-space:10px;--md-filled-button-trailing-space:10px}
}
@media(max-width:379px){
 .studio .docked .task-options{position:relative}
 .docked .task-switches .task-help{position:absolute;inset:auto 0 0 auto}
 .studio .docked #task-cost{min-height:44px;display:flex;align-items:center;padding-right:48px;margin-top:0}
 .docked .task-switches{gap:4px 8px}
}
@media(max-width:360px){
 .welcome .task-switches label{padding-inline:6px;font-size:12px}
 .welcome .task-options .ui-switch{zoom:.62}
 .preset-cards .ui-action{padding:0 10px;font-size:13px}
 .welcome #task-cost{font-size:12px;padding:0}
}
</style>
