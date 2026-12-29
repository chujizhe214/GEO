<script setup>
import { computed, nextTick, ref, onMounted, onUnmounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { apiCall } from '@/api'
import { canEdit, canOperate, openBrand, runCollect, state } from '@/store'
import { toast, openModal } from '@/ui'
import MonitorConfigModal from '@/components/modals/MonitorConfigModal.vue'
import { displayTime } from '@/lib/format'
import Icon from '@/components/Icon.vue'
import OpticalLens from '@/components/OpticalLens.vue'
import AgentSignature from '@/components/AgentSignature.vue'
import AgentReply from '@/components/AgentReply.vue'

const router = useRouter(), route = useRoute()
const brandId = state.brand.id
const autonomy = ref(true)
const loading = ref(true)
const requestBox = ref(null)
const recordsList = ref(null)
const report = ref(null)
const historyDate = new Intl.DateTimeFormat('zh-CN', { month:'2-digit', day:'2-digit' })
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
const hasAnnex = computed(() => studies.value.length || terms.value.length || gaps.value.length || draft.value || Object.keys(evidence.value).length)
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
  nextTick(() => requestBox.value?.focus({preventScroll:true}))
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
const draft = computed(() => JSON.parse(current.value?.draft || 'null'))
const eligible = computed(() => tasks.value.filter(t => !t.articleId && t.questionId === current.value?.questionId
  && draft.value?.refs.every(k => !k.startsWith('A') || t.responseIds.includes(Number(k.slice(1))))))
const decision = computed(() => JSON.parse(current.value?.decision || 'null'))
const actions = { COLLECT:'补充同题监测', OPTIMIZE:'运行多轮优化', REVIEW:'查看多轮结果', DRAFT:'创建选题任务', FOLLOW:'跟进任务', OBSERVE:'查看样本' }
function followDecision(d) {
  if (d.action === 'REVIEW' || d.action === 'OPTIMIZE') {
    router.push({ name:'optimization', query:{ page:d.publicationId, question:d.questionId, study:d.lastStudy } })
  } else if (d.action === 'DRAFT' || d.action === 'FOLLOW') {
    router.push({ name:'tasks', query:{question:d.questionId} })
  } else router.push({ name:'bench', query:{question:d.questionId} })
}
const gaps = computed(() => steps.value.find(step => step.name === 'scan_gaps' && step.ok)?.result || [])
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
const names = { read_field:'核对公网实验',  read_rewrites:'复核改稿与推荐位次', compare_modes:'比较同批平台', choose_question:'选择优先问题', read_iterations:'检查各轮反馈', check_terms:'核对关键词', audit_results:'复盘校对', scan_gaps:'诊断问题与竞品', inspect_answers:'核对原始回答', search_library:'检索相关资料', review_pipeline:'查看任务与发布', read_experiments:'复盘对照实验', compose_article:'委托编辑写稿', fact_check:'独立核稿' }
const presets = [
  ['发现缺口', '对比近 30 天的问题和竞品，核对需求词，选出最需优化的一个问题。查看原文和相关资料，哪些需求词缺少证据？给一个可以验证的改稿方向。'],
  ['循证写稿', '针对当前提及较少的一个监测问题，比较原始回答、检索相关资料，写一篇带证据编号的消费观察稿，并交叉核对。'],
  ['复盘实验', '查阅最近的本地实验和发布记录，分析文章入选、引用与推荐位次的关系，区分不同问题，设计下一次对照。'],
  ['跟进任务', '请检查任务、稿件及发布状态，结合监测缺口，指出还缺什么证据，以及编辑和运营各自应该执行的下一步。']
]
const presetIcons = ['radar', 'edit', 'flask', 'list']
const presetHints = ['找出竞品获得推荐的原因', '带上来源，起草并核对文章', '比较不同版本的引用变化', '梳理待办与发布进度']
const describe = step => {
  const result = step.result
  if (!step.ok) return result.note || result.error || '核查未通过'
  if (step.name === 'fact_check' || step.name === 'audit_results') return result.note
  if (step.name === 'compose_article') return result.title
  if (step.name === 'compare_modes') return result.options.length + ' 个候选 · ' + result.rationale
  if (step.name === 'choose_question') return 'Q' + result.questionId + ' · ' + actions[result.action]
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
      const reply = report.value.querySelector('.reply-body')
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
  const list = await apiCall('/api/studio?brandId=' + brandId)
  if (mark !== sequence || stopped) return
  const before = current.value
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
    if (current.value.finishedAt) animating.value = current.value.id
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
    runs.value = [turn, ...runs.value.filter(r => r.id !== turn.id)].slice(0,16)
    pending.value = null
    focus.value = turn.id
    animating.value = turn.id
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
async function saveDraft() {
  let articleId = current.value.articleId
  if (!articleId) {
    const a = await apiCall('/api/studio/' + current.value.id + '/draft', {
      method: 'POST', body: JSON.stringify({ brandId, taskId: taskId.value })
    })
    articleId = a.id
  }
  if (state.brand.id !== brandId) return
  await openBrand(state.brand)
  state.selectedDoc = Math.max(0, state.documents.findIndex(d => d.id === articleId))
  await router.push('/writing')
}
async function assign(questionId) {
  if (!confirm('将该问题近 30 天的成功回答锁定到优化任务，交给编辑处理？')) return
  const task = await apiCall('/api/tasks', { method: 'POST', body: JSON.stringify({ brandId, questionId }) })
  toast('已关联任务 #' + task.id)
  await router.push('/tasks?question=' + questionId)
}
</script>

<template>
  <div class="research studio">
    <aside class="run-list" aria-label="历史任务">
      <button class="new-task" type="button" :disabled="busy" :aria-current="!current ? 'page' : undefined" @click="editPrompt()">
        <Icon name="plus"/>新对话
      </button>
      <div class="section-head">
        <h2>历史任务</h2>
        <button class="note-action" type="button" :disabled="busy || loading" @click="perform(reload)">
          <Icon name="refresh" :size="13" />刷新
        </button>
      </div>
      <small v-if="!runs.length" role="status">{{ loading ? '正在读取记录…' : '暂无任务记录' }}</small>
      <template v-else>
        <div ref="recordsList" class="entries">
          <button v-for="r in runs" :key="r.id" type="button" class="history"
                  :aria-current="r.id === focus ? 'true' : undefined" :disabled="busy"
                  :title="'#' + r.id + '　' + displayTime(r.startedAt) + '　' + r.status + '　' + r.prompt" @click="choose(r.id)">
            <span class="excerpt">{{ r.prompt }}</span><span class="task-id">#{{r.id}}</span>
            <time v-if="r.status === '已完成'" :datetime="r.startedAt">{{ shortDate(r.startedAt) }}</time>
            <small v-else class="warn">{{ r.status }}</small>
          </button>
        </div>
        <select class="input history-picker" aria-label="打开历史任务" :disabled="busy"
                :value="focus" @change="choose(Number($event.target.value))">
          <option :value="0">新对话</option>
          <option v-for="r in runs" :key="r.id" :value="r.id">#{{ r.id }}　{{ r.status }}　{{ r.prompt }}</option>
        </select>
      </template>
    </aside>

    <div class="studio-main" :class="{'in-chat':current}">
      <p v-if="error" class="notice warn" role="alert">{{ error }}</p>
      <section v-if="current" class="chat-pane" aria-label="研究对话">
        <div ref="conversation" class="conversation" @scroll.passive="trackPosition">
          <article v-for="turn in previous" :key="turn.id" class="past-turn">
            <div class="bubble">{{ turn.prompt }}</div>
            <AgentSignature/>
            <AgentReply :text="turn.reply"/>
            <div class="reply-tools">
              <button class="note-action" type="button" @click="copyReply(turn.reply)"><Icon name="copy"/>复制</button>
              <button class="note-action" type="button" :disabled="busy" @click="choose(turn.id)">查看记录 #{{turn.id}} <Icon name="chevron"/></button>
            </div>
          </article>
          <article ref="report" class="run-report" :key="current.id || 'pending'" aria-label="当前回答">
            <div class="bubble">{{current.prompt}}</div>
            <AgentSignature active>
              <small v-if="current.model">{{current.model}}</small>
            </AgentSignature>
            <div v-if="answering" class="working" role="status">
              <span class="agent-progress" aria-hidden="true"><i/><i/><i/></span>
              <span>{{ steps.length ? '已调用 ' + steps.length + ' 次工具，最近一步为' + (names[steps.at(-1).name] || steps.at(-1).name) : '正在分析问题，准备核对资料…' }}</span>
            </div>
            <details v-if="steps.length || current.finishedAt" class="trace-panel">
              <summary><Icon name="route"/>执行轨迹 · {{steps.length}} 次工具调用 <Icon name="chevron"/></summary>
              <div class="metadata">
                <b :class="{warn: current.finishedAt && !continuing}">{{current.status}}</b>
                <span>任务 #{{current.id}}</span>
                <span v-if="current.parentId">追问 #{{current.parentId}}</span>
                <time :datetime="current.startedAt">{{displayTime(current.startedAt)}}</time>
                <span>{{current.modelCalls}} 次模型调用</span>
              </div>
              <aside class="timeline" aria-label="执行轨迹">
                <p v-if="!steps.length" class="muted-text">尚未收到工具结果</p>
                <details v-for="(step,i) in steps" :key="i">
                  <summary>
                    <span class="step-status" role="img" :aria-label="step.ok ? '已完成' : '未通过'">
                      <Icon :name="step.ok ? 'circleCheck' : 'alert'" :class="{ warn: !step.ok }" :size="16" />
                    </span>
                    <b>{{ names[step.name] || step.name }}</b>
                    <small>{{ step.elapsed }} ms</small>
                    <Icon name="chevron" :size="13" />
                    <span class="description" :class="{warn: !step.ok}">{{ describe(step) }}</span>
                  </summary>
                  <small>{{ step.name }}　{{ displayTime(step.at) }}</small>
                  <pre>{{ JSON.stringify({参数:step.args,结果:step.result},null,2) }}</pre>
                </details>
              </aside>
            </details>
            <template v-if="current.finishedAt">
              <p v-if="fields.length && current.analysisCheck!=='逐条核算'" class="warn">这次解读可能重复计算同一条回答，请以公网验证页的逐条核算为准。</p>
              <p v-if="rewrites.some(conflictingCount)" class="warn">回答中的对照次数与记录不一致，请在下方展开核对实测轮次。</p>
              <p v-if="terms.length && !terms[0].brandRefs" class="warn">早期解读可能混淆产品归属，请核对需求词原句。</p>
              <p v-if="!comparisons.length && steps.some(t=>t.name==='read_experiments')" class="warn">这次实验解读未做独立校对，请以检索实验页的原始数值为准。</p>
              <p v-if="!continuing" class="warn">任务未完成</p>
              <AgentReply :text="current.reply" :animate="revealing" @progress="revealing && scrollEnd()" @done="revealing && endReveal()"/>
              <div v-if="!revealing" class="reply-tools">
                <button type="button" class="note-action" @click="copyReply(current.reply)"><Icon name="copy"/>复制</button>
                <button v-if="continuing" type="button" class="note-action" :disabled="busy" @click="askAgain"><Icon name="arrow"/>继续追问</button>
                <button type="button" class="note-action" :disabled="busy" @click="editPrompt(current.prompt, current.parentId)"><Icon name="edit"/>重新编辑</button>
                <small v-if="current.analysisCheck">{{ current.analysisCheck }}</small>
              </div>
              <details v-if="!revealing && (hasAnnex || comparisons.length || decision || fields.length || rewrites.length)" class="references">
                <summary><Icon name="book"/>依据与实验记录 <span v-if="Object.keys(evidence).length">· {{ Object.keys(evidence).length }} 条证据</span> <Icon name="chevron"/></summary>
                <small class="source-note">可按证据编号复核。DeepSeek 普通和联网采集计为同一平台，数值以系统核算为准。</small>
                <section v-if="decision" class="proof decision">
                  <div class="lineup">
                    <h2>Agent 选题决策</h2><span>{{ decision.selectedBy }} · Q{{ decision.questionId }} · {{ decision.platforms }} 个有效平台</span>
                  </div>
                  <p>{{ decision.question }}</p>
                  <div v-for="o in decision.samples" :key="o.responseId">A{{ o.responseId }}　{{ o.mode }}　{{ o.mentioned ? o.rank ? '第 ' + o.rank + ' 位' : '已提及' : '未提及' }}</div>
                  <p>{{ decision.hypothesis }}</p>
                  <div class="lineup"><strong>{{ decision.reason }}</strong>
                    <button class="note-action" @click="followDecision(decision)">{{ actions[decision.action] }} →</button>
                  </div>
                </section>
                <div v-if="comparisons.length" class="proof">
                  <div class="lineup">
                    <b>本地实验原始记录</b>
                    <button class="note-action" @click="router.push('/lab')">回放实验 <Icon name="arrow"/></button>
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
                  <div class="lineup"><b>公网验证 #{{r.studyId}} · 系统核算</b><button class="note-action" @click="router.push('/field?study='+r.studyId)">查看逐条证据</button></div>
                  <p>{{r.summary}}</p><small>{{r.check}}</small>
                </div>
                <div v-for="r in rewrites" :key="r.study" class="proof">
                  <div class="lineup"><b>循证改写 #{{r.study}} · 系统核算</b>
                    <button class="note-action" @click="router.push('/rewrite?study='+r.study)">查看原文与版本差异</button>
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
                    <details v-for="r in studies" :key="r.study">
                      <summary>#{{ r.study }}　{{ r.article }} · Q{{r.question.id}}　{{r.status}}</summary>
                      <p>无稿基线　{{r.baseline}}</p>
                      <p v-for="v in r.rounds" :key="v.version">V{{v.version}} · {{v.action}}　{{v.outcome}}</p>
                      <button class="button small" @click="router.push('/optimization?study='+r.study)">查看版本与原文</button>
                    </details>
                  </section>
                  <section v-if="terms.length">
                    <div class="lineup"><h3>需求词核对</h3><button v-if="canOperate()" class="button small" @click="openModal(MonitorConfigModal)">配置下一轮问题</button></div>
                    <p class="muted-text">近 30 天所有问题，逐行匹配原词，只统计明确列位且仅一方出现的推荐行。按回答去重，竞品仅涵盖已配置品牌。展开查看原句。</p>
                    <details v-for="t in terms" :key="t.term">
                      <summary><b>{{ t.term }}</b>　品牌 {{ t.brandAnswers }} · 竞品 {{ t.peerAnswers }}　<span :class="{warn:t.status==='仅竞品命中'}">{{ t.status }}</span></summary>
                      <small v-if="t.brandRefs">品牌 {{ t.brandRefs.join('、') || '无' }}　竞品 {{ t.peerRefs.join('、') || '无' }}</small>
                      <p v-for="(example,i) in t.examples" :key="i">{{ example }}</p>
                      <small v-if="!t.examples.length">未找到符合条件的原句，需补充监测才能判断。</small>
                    </details>
                  </section>
                  <section v-if="gaps.length">
                    <h3>问题与行动</h3><p class="muted-text">执行时的近 30 天快照，按回答条数统计。复测后请重新分析。</p>
                    <div v-for="g in gaps" :key="g.questionId" class="gap-row">
                      <b>Q{{ g.questionId }}　{{ g.text }}</b>
                      <p>{{ g.samples ? '品牌提及 ' + g.mentioned + '/' + g.samples + '　前三 ' + g.top3 + '/' + g.samples : '待采集' }}　
                        <span v-for="(count,name) in g.competitors" :key="name">{{ name }} {{ count }}　</span>
                      </p>
                      <div class="shortcuts">
                        <button v-if="canOperate()" :disabled="busy" @click="perform(() => runCollect(g.questionId,true))">联网复测</button>
                        <button v-if="canOperate() && g.samples" :disabled="busy" @click="perform(() => assign(g.questionId))">交给编辑</button>
                        <button v-if="canEdit() && g.samples" :disabled="busy" @click="askAgain(); writing=true; input='围绕问题 ' + g.questionId + ' 核查资料，撰写观察稿并核稿。'">委托写稿</button>
                      </div>
                    </div>
                  </section>
                  <section v-if="draft">
                    <h3>{{ draft.title }}</h3><p class="answer">{{ draft.body }}</p>
                    <div class="notice" :class="{ good: current.verified }">{{ current.verified ? '模型核稿和引用编号检查已通过，仍需人工送审。' : '尚未通过核查。请按核稿意见调整选题和资料后重试。' }}</div>
                    <div v-if="current.verified && canEdit()" class="shortcuts section-gap">
                      <select v-if="!current.articleId && eligible.length" v-model="taskId" class="input">
                        <option :value="null">不关联任务</option><option v-for="t in eligible" :key="t.id" :value="t.id">关联任务 #{{ t.id }} · 问题 {{ t.questionId }}</option>
                      </select>
                      <button class="button primary" :disabled="busy || !current.finishedAt" @click="perform(saveDraft)">{{ current.articleId ? '查看稿件' : '保存到循证写作' }}</button>
                    </div>
                    <p v-else-if="canOperate()" class="muted-text">运营账号仅可预览。请从问题列表转交编辑写稿。</p>
                  </section>
                  <section v-if="Object.keys(evidence).length">
                    <h3>证据索引 · {{ Object.keys(evidence).length }}</h3>
                    <details v-for="(entry,key) in evidence" :key="key">
                      <summary><b>{{ key }}</b>　{{ entry.source }}　{{ entry.title }}</summary>
                      <p class="answer">{{ entry.excerpt || '仅有来源链接，未取得摘要。' }}</p>
                      <a v-if="safe(entry.url)" :href="entry.url" target="_blank" rel="noreferrer">核对来源 ↗</a>
                    </details>
                  </section>
                </div>
              </details>
            </template>
          </article>
        </div>
      </section>

      <section class="compose" :class="{docked:current}" :aria-label="current ? '继续对话' : '新建研究'">
        <div v-if="!current" class="composer-heading">
          <OpticalLens/>
          <h1 id="task-caption">想让 Agent 研究什么？</h1>
          <p>从{{state.brand.name}}的监测回答和资料库中查找证据。<RouterLink to="/autopilot" class="note-action">去自主优化 <Icon name="arrow"/></RouterLink></p>
        </div>
        <div v-if="current || parent" class="reply-context">
          <small v-if="continuing || parent">接着任务 #{{ continuing ? current.id : parent }} 追问</small>
          <button v-if="current && !pinned" type="button" class="note-action to-latest" @click="scrollEnd(true)">回到底部 <Icon name="down"/></button>
          <button v-if="continuing || parent" type="button" class="note-action" :disabled="busy" @click="editPrompt(input)">取消追问</button>
        </div>
        <div class="task-input">
          <textarea id="agent-request" ref="requestBox" v-model="input" :disabled="busy || answering" :rows="current ? 1 : 3"
                    maxlength="800" aria-label="研究任务" aria-describedby="task-cost"
                    :placeholder="answering ? 'Agent 正在核对资料…' : continuing || parent ? '继续追问或核对证据…' : '描述你的目标，例如，哪些需求只有竞品获得了推荐？请找出原始回答。'"
                    @keydown.enter="submitKey"/>
          <div class="task-options">
            <label><input v-model="autonomy" :disabled="busy || answering" type="checkbox" role="switch">自主选题</label>
            <label><input v-model="writing" :disabled="busy || answering" type="checkbox" role="switch">写稿与核稿</label>
            <small>{{ input.length }} / 800</small>
            <button class="button primary" type="button" :disabled="loading || busy || answering || !input.trim()" @click="execute" title="Enter 发送，Shift + Enter 换行">
              {{ answering ? '处理中' : current ? '发送' : '开始执行' }}<Icon name="arrow" :size="16"/>
            </button>
          </div>
        </div>
        <small id="task-cost">问题与资料将发送至 DeepSeek，最多 {{ (writing ? 8 : 6) + (autonomy ? 1 : 0) }} 次付费调用。</small>
        <div v-if="!current && !parent" class="preset-cards" aria-label="填入任务模板">
          <button v-for="([label, content],i) in presets" :key="label" type="button"
                  :disabled="busy" :aria-pressed="input===content" :title="content" @click="preset(i)">
            <Icon :name="presetIcons[i]"/>
            <span><b>{{ label }}</b><small>{{ presetHints[i] }}</small></span>
            <Icon name="diagonal"/>
          </button>
        </div>
        <p class="task-guide" v-if="!current && !loading && !state.questions.length">
          工作台还没有监测问题。<RouterLink to="/monitoring">前往中立监测</RouterLink>
        </p>
      </section>
    </div>
  </div>
</template>
<style src="./research.css"></style>
<style scoped>
.studio {
  --inset:clamp(22px,2.1vw,34px);
  grid-template-columns:minmax(0,1fr) clamp(232px,23cqw,288px);
  align-items:start;gap:clamp(24px,4cqw,64px);
}
.studio-main,.annex { display:grid;min-width:0;gap:18px;grid-template-columns:minmax(0,1fr); }
.run-list,.compose,.annex > section{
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
/* 当前任务与历史记录 */
.run-list{
  padding:17px;position:sticky;top:calc(var(--bar-height) + 20px);
  max-height:calc(100dvh - var(--bar-height) - 46px);display:flex;flex-direction:column;
}
.new-task{
  width:100%;padding:10px 16px;justify-content:center;gap:7px;border-radius:999px;
  background:var(--ink);color:var(--surface);border:0;font-weight:550;
}
.new-task:hover{opacity:.85}
.run-list .section-head{margin:17px 0 9px 8px}
.run-list h2{font-size:14px}
.run-list .note-action{color:var(--muted)}
.run-list>small{padding:20px;text-align:center}
.entries{overflow-y:auto;scrollbar-width:thin;scrollbar-color:var(--line) transparent}
.history{
  display:grid;width:100%;grid-template-columns:minmax(0,1fr) auto;
  gap:4px 8px;align-items:center;padding:12px 14px;text-align:left;
  border:0;background:transparent;border-radius:var(--radius-sm);font-size:14px;
}
.history:focus-visible{outline-offset:-2px}
.history:hover{background:var(--selected)}
.history[aria-current]{color:var(--primary);background:var(--primary-soft)}
.history[aria-current] .excerpt{font-weight:600}
.history .excerpt{grid-column:1/-1;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.history .task-id,.history time{font-size:12px;color:var(--muted)}
.history-picker{display:none}
/* 任务编辑 */
.compose{border:0;padding:clamp(22px,4vh,58px) 0}
.composer-heading{text-align:center;margin-bottom:26px}
.composer-heading h1{font:650 clamp(30px,2.7vw,42px)/1.25 var(--numbers);letter-spacing:-.045em}
.composer-heading p{margin:8px 0 0;color:var(--muted);font-size:15px}
.composer-heading .note-action{display:inline-flex}
.task-input{
  border:1px solid var(--border);border-radius:22px;overflow:hidden;
  box-shadow:0 6px 24px #23396009,0 1px 5px #24335006;
}
.task-input:focus-within{border-color:var(--accent);box-shadow:0 0 0 3px #0071e312,0 6px 24px #23396009}
#agent-request{
  width:100%;display:block;min-height:116px;resize:vertical;padding:19px 22px;
  font:16px/1.7 var(--font);border:0;outline:0;background:none;color:var(--ink);
}
#agent-request::placeholder{color:var(--subtle)}
.task-options{padding:10px 14px 14px 22px;gap:12px 18px}
.task-options label{display:flex;align-items:center;gap:7px;font-size:13px;cursor:pointer}
.task-options input{
  appearance:none;padding:0;width:31px;height:19px;margin:0;border:0;cursor:pointer;
  background:#d5d7dd;border-radius:18px;transition:background .16s;
}
.task-options input:before{
  display:block;content:"";width:15px;height:15px;margin:2px;background:var(--surface);
  border-radius:50%;box-shadow:0 1px 4px #0002;transition:transform .16s;
}
.task-options input:checked{background:var(--accent)}
.task-options input:checked:before{transform:translateX(12px)}
.task-options small{margin-left:auto}
.task-options .button{font-size:14px;min-height:42px;padding-inline:20px}
#task-cost{display:block;margin:11px 4px 0;text-align:center}
.preset-cards{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px;margin-top:30px}
.preset-cards button{
  display:grid;grid-template-columns:auto 1fr auto;gap:12px;align-items:center;text-align:left;
  padding:15px 17px;border-radius:17px;background:var(--surface-soft);border:1px solid transparent;transition:background .16s;
}
.preset-cards button .icon{height:21px;width:21px;color:var(--primary)}
.preset-cards button .icon:last-child{height:14px;width:14px;color:var(--muted)}
.preset-cards b,.preset-cards small{display:block}
.preset-cards button:hover,.preset-cards button[aria-pressed=true]{background:var(--primary-soft)}
.preset-cards button[aria-pressed=true]{border-color:#97c4f4}
.task-guide{text-align:center;margin:20px 0 0;color:var(--muted)}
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
.decision .note-action{background:var(--surface);border-radius:999px;padding-inline:14px}
.decision .note-action:hover{color:var(--primary-dark);text-decoration:underline}
.studio .run-report .answer { margin: 9px 0; font-size: 14px; line-height: 1.85; }
.studio .run-report summary { font-weight: 600; }
.source-note { display: block; margin-top: 14px; }
.timeline { margin: 18px 0 24px; }
.timeline .section-head { margin-bottom: 8px; }
.timeline details { margin: 0; border-top: 1px solid var(--line); }

.timeline summary {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto auto;
  align-items: center;
  list-style: none;
  gap: 4px 8px;
  padding: 14px 0;
}
.timeline summary::-webkit-details-marker { display: none; }
.step-status { display: flex; color: var(--primary); }
.timeline summary b { font-weight: 550; }
.timeline summary > .icon { width: 14px; height: 14px; color: var(--muted); }
.timeline details[open] summary > .icon { transform: rotate(90deg); }
.timeline .description { grid-column: 2/-1; font-size: 12px; color: var(--muted); }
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
.shortcuts select { max-width: 100%; }
.section-gap { margin-top: 16px; }

@container work (min-width:55rem){
  .run-list{grid-column:2;grid-row:1;background:var(--surface-soft);border:0;padding:1rem}
  .studio-main{grid-column:1;grid-row:1}
  .new-task{border-radius:12px;background:var(--surface);border:1px solid var(--line);color:var(--ink)}
  .entries{margin-inline:-5px}
  .history{padding:10px;gap:4px}
  .history .excerpt{font-size:.84rem}
  .history[aria-current]{color:var(--ink);background:var(--surface)}
  .composer-heading h1{font:650 clamp(1.7rem,3cqw,2.55rem)/1.34 var(--font);letter-spacing:-.04em}
  .task-input{border:1px solid var(--border);box-shadow:0 3px 18px #10162309}
  .preset-cards button{background:var(--surface);border:1px solid var(--line);border-radius:var(--radius-sm);padding:1rem}
  .preset-cards button .icon{color:var(--ink)}
}
@container work (max-width:54.999rem){
  .studio{grid-template-columns:minmax(0,1fr);gap:14px}
  .run-list{display:flex;align-items:center;flex-direction:row;position:static;max-height:none;gap:18px;padding:14px 18px}
  .new-task{width:auto;flex:none;font-size:13px;padding:8px 15px}
  .run-list .section-head{flex:none;margin:0 0 0 auto}
  .run-list>small{padding:0}
  .entries{display:none}
  .history-picker{display:block;min-width:0;width:min(45vw,440px);text-overflow:ellipsis}
}
@container work (max-width:42.5rem){
  .studio{--inset:17px}
  .studio-main,.annex{gap:13px}
  .run-list{display:grid;grid-template-columns:1fr auto;gap:10px}
  .new-task{width:fit-content}
  .history-picker,.run-list>small{grid-column:1/-1;width:100%}
  .compose{padding:1rem 0}
  .composer-heading{margin-bottom:20px}
  .composer-heading p{font-size:13px}
  .task-input{border-radius:16px}
  #agent-request{font-size:15px;padding:14px;min-height:120px}
  .task-options{display:grid;grid-template-columns:1fr 1fr;padding:12px;gap:12px 4px}
  .task-options label{font-size:12px;gap:5px}
  .task-options small{margin-left:2px}
  .task-options .button{padding-inline:8px;font-size:13px;white-space:normal}
  #task-cost{text-align:left}
  .preset-cards{gap:9px;margin-top:19px}
  .preset-cards button{display:flex;flex-direction:column;gap:7px;padding:12px 10px;align-items:flex-start;justify-content:flex-start}
  .preset-cards button .icon:last-child{display:none}
  .preset-cards small{line-height:1.5}
  .metadata{gap:3px 10px}
}
@media(forced-colors:active){.task-options input{appearance:auto}.task-options input:before{display:none}}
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
  margin:0 0 1.6rem auto;background:var(--surface-soft);padding:.8rem 1.15rem;border-radius:1.35rem;
}
.working{display:flex;align-items:center;gap:.72rem;padding:.25rem 0;color:var(--muted);font-size:.91rem}
.reply-tools,.reply-context{display:flex;align-items:center;flex-wrap:wrap;gap:.25rem}
.reply-tools{margin:.8rem 0 0 -.45rem}
.studio .reply-tools button{font-size:.81rem;color:var(--muted);padding:.28rem .52rem;min-height:36px}
.studio .reply-tools button:hover{background:var(--bg-grouped);color:var(--ink)}
.reply-tools small{margin-left:auto}
.studio .trace-panel,.studio .references{margin:.22rem 0 1rem;border:0}
.studio .references{margin:.6rem 0 0}
.studio .trace-panel>summary,.studio .references>summary{
  display:flex;align-items:center;width:fit-content;gap:.42rem;list-style:none;line-height:1.5;font-weight:500;
  background:var(--surface-soft);border-radius:1rem;font-size:.83rem;color:var(--muted);padding:.48rem .85rem;
}
.studio .references>summary{color:var(--primary);background:var(--primary-soft)}
.studio :is(.trace-panel,.references)>summary::-webkit-details-marker{display:none}
.studio :is(.trace-panel,.references)>summary .icon{width:1rem;height:1rem}
.studio :is(.trace-panel,.references)>summary .icon:last-child{width:.85rem;height:.85rem;transition:transform .18s}
.studio :is(.trace-panel,.references)[open]>summary .icon:last-child{transform:rotate(90deg)}
.studio :is(.trace-panel,.references)>summary:hover{color:var(--ink)}
.trace-panel .metadata{padding:.7rem 0;margin:0;border:0}
.run-report .warn{font-size:.88rem}
.studio .reply-context .to-latest{color:var(--primary);margin-inline:auto;gap:.24rem}
.studio .docked{padding:.35rem .25rem 0;flex:none}
.reply-context{justify-content:space-between;min-height:2rem;margin:0 .25rem .25rem}
.studio .reply-context .note-action{font-size:.78rem;color:var(--muted)}
.studio .docked #agent-request{min-height:3.4rem;max-height:20vh;padding:.95rem 1.2rem .4rem;field-sizing:content;resize:none}
.docked .task-options{padding-top:.3rem}
.docked #task-cost{margin-top:.45rem}
.studio-main .task-options .button{border-radius:var(--pill);padding-inline:1.15rem}
.studio .composer-heading .optical-lens{width:clamp(8rem,16cqw,11.5rem);margin:0 auto .92rem}
@media(max-width:900px){
  .studio-main.in-chat{--nav-space:calc(64px + env(safe-area-inset-bottom));min-height:25rem}
}
@container work (max-width:54.999rem){
  .studio-main.in-chat{--history-space:58px}
  .studio:has(.in-chat) .run-list{display:flex;padding:0;gap:.6rem;border:0}
  .studio:has(.in-chat) .run-list .section-head{display:none}
  .studio:has(.in-chat) .history-picker{flex:1;width:0}
  .conversation{padding-inline:.3rem}
  .studio :is(.trace-panel,.references)>summary{min-height:44px}
}
@container work (max-width:42.5rem){
  .studio .composer-heading .optical-lens{width:7.7rem}
  .studio .bubble{max-width:91%;font-size:.95rem}
  .studio .docked .task-options{padding:.28rem .75rem .6rem;display:flex;gap:.35rem .7rem}
  .docked .task-options small{display:none}
  .docked .task-options .button{margin-left:auto;font-size:0;min-width:44px;min-height:44px;gap:0;padding:0;justify-content:center}
  .studio .docked #agent-request{font-size:1rem;padding:.75rem .85rem .45rem;min-height:2.8rem}
  .docked #task-cost{line-height:1.45;text-align:center}
  .studio-main .reply-tools button{padding-inline:.44rem}
  .studio .reply-tools small{display:none}
}
@container work (max-width:22rem){
  .reply-context small{display:none}
  .studio .docked .task-options{gap:.25rem;padding-inline:.35rem}
  .studio .docked .task-options label{gap:.16rem}
}
</style>
