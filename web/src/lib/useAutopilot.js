import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiCall } from '@/api'
import { state, canOperate } from '@/store'

export const names = {
  STRUCTURE: '结构化知识', SEMANTIC: '语义覆盖', SOURCE: '信源分析', SITE: '官网内容', RIVAL: '竞品逆向分析'
}
export const outcomes = {
  PENDING: '同题改善', INDEX: '仅检索', ACCEPT: '保留实验草案', REVERT: '撤回实验草案',
  HOLD: '停止优化', KEEP: '未确认增益', REVIEW: '不计入盲测', ERROR: '未完成', FROZEN:'已冻结'
}
export const stages = { WAITING:'待新题验证', ACCEPTED:'已通过新题验证', REVERTED:'已回退至原稿', OBSERVED:'已验证，未确认增益' }
export const toolLabel = tools => tools.map(t => names[t] || t).join(' + ')
export const draftTools = report => report.policy?.tools?.length ? report.policy.tools : report.draft ? [report.draft.tool] : []
export const score = value => value == null ? '—' : value.toFixed(3)

export function useAutopilot() {
  const route = useRoute(), router = useRouter(), brandId = state.brand.id
  const viewName = 'autopilot'
  const mode = computed(() => ['learn','lineup','check'].includes(route.query.mode) ? route.query.mode : 'single')
  const endpoint = '/api/strategy/agent', query = '?brandId=' + brandId
  const home = ref(null), run = ref(null), error = ref(''), working = ref(''), loading = ref(false)
  const question = ref(''), parent = ref(null), planId = ref(Number(route.query.plan) || 0), panel = ref(0)
  const plan = computed(() => home.value?.plans.find(p => p.id === planId.value))
  const learning = computed(() => home.value?.learning?.find(l => l.digest === (run.value?.digest || plan.value?.digest)))
  const busy = computed(() => !!working.value || loading.value || home.value?.busy || (run.value && !run.value.finishedAt))
  const report = computed(() => run.value?.snapshot ? JSON.parse(run.value.snapshot) : null)
  const canVerify = computed(() => canOperate() && !run.value?.parentId && run.value?.planId === plan.value?.id && run.value?.digest === plan.value?.digest &&
    (run.value?.learning ? run.value.stageState === 'WAITING' : ['WAITING','ACCEPTED'].includes(run.value?.stageState)))
  const latest = computed(() => {
    if (run.value?.finishedAt) return 4
    if (report.value?.draft && run.value?.step >= 3) return 3
    if (run.value?.learning && !run.value.parentId) return 2
    return report.value?.intent ? 2 : 1
  })
  const active = computed(() => panel.value || latest.value)
  let timer, seq = 0, disposed = false
  function schedule(id, wait) {
    if (!disposed) timer = window.setTimeout(() => refresh(id), wait)
  }
  async function refresh(id = run.value?.id, initial = false) {
    clearTimeout(timer)
    const request = ++seq
    loading.value = !!id && !run.value
    try {
      if (!home.value || !id || initial) {
        const view = await apiCall(endpoint + query)
        if (disposed || seq !== request) return
        home.value = view
        if (!plan.value) planId.value = view.plans[0]?.id || 0
        if (!id && view.busy && mode.value !== 'lineup' && mode.value !== 'check') id = view.history.find(t => !t.action)?.id
      }
      if (!id) {
        if (home.value.busy) schedule(0, 1500)
        return
      }
      const item = await apiCall(endpoint + '/' + id + query)
      if (disposed || seq !== request) return
      error.value = ''
      if (home.value.plans.some(p => p.id === item.planId)) planId.value = item.planId
      if (!item.finishedAt) {
        run.value = item
        schedule(id, 750)
      } else {
        const view = await apiCall(endpoint + query)
        if (disposed || seq !== request) return
        home.value = view
        run.value = item
        if (!item.parentId && item.stageState && view.retired?.[item.draftHash]) {
          run.value = {...item,stageState:'REVERTED',retiredBy:view.retired[item.draftHash]}
        }
        if (view.busy) schedule(id, 1500)
      }
    } catch (e) {
      if (disposed || seq !== request) return
      error.value = e.message
      if (id && ![401,403,404].includes(e.status)) schedule(id, 3200)
    } finally {
      if (seq === request) loading.value = false
    }
  }
  function reset() {
    clearTimeout(timer)
    seq++
    loading.value = false
    panel.value = 0
    error.value = ''
    parent.value = null
    question.value = ''
    run.value = null
  }
  // The sidebar, deep links and browser history can change the run without remounting the view.
  let selectedRun = Number(route.query.run) || 0
  watch(() => route.query.plan, raw => {
    if (route.name !== viewName || route.query.run) return
    const next = Number(raw) || home.value?.plans[0]?.id
    if (next && next !== planId.value) planId.value = next
  })
  watch(() => route.query.run, raw => {
    const id = Number(raw) || 0
    if (route.name !== viewName || id === selectedRun) return
    selectedRun = id
    reset()
    window.scrollTo({top:0, behavior:'instant'})
    refresh(id, true)
  })
  function location(nextMode, plan = planId.value) {
    return { name:viewName, query:{ brand:state.brand.name, plan:plan || undefined,
      mode:nextMode === 'single' ? undefined : nextMode } }
  }
  function selectPlan(id) {
    if (!busy.value) router.replace(location(mode.value, Number(id)))
  }
  async function open(id, nextMode = 'single') {
    selectedRun = id || 0
    reset()
    window.scrollTo({top:0, behavior:'instant'})
    const target = location(nextMode)
    if (id) {
      // The run owns its snapshot. A link opened from history may refer to another plan.
      target.query.run = id
      delete target.query.plan
    }
    await router.replace(target)
    if (disposed || selectedRun !== (id || 0)) return
    if (id) await refresh(id)
    else if (home.value?.busy) await refresh(0)
  }
  function prepareBlind() {
    if (!canVerify.value || busy.value) return
    const frozen = run.value
    reset()
    parent.value = frozen
  }
  async function submit(path, fields) {
    if (!canOperate() || busy.value || !plan.value) return
    working.value = path ? 'freeze' : 'question'
    error.value = ''
    try {
      const data = {brandId, planId:plan.value.id, digest:plan.value.digest, ...fields}
      const result = await apiCall(endpoint + path, {method:'POST',body:JSON.stringify(data)})
      if (!disposed) {
        await open(result.id)
        return result.id
      }
    } catch (e) { error.value = e.message }
    finally { working.value = '' }
  }
  function start(live, locked = parent.value) {
    if (question.value.trim().length < 4) return
    return submit('', {question:question.value.trim(), live, parentId:locked?.id || null})
  }
  function freeze() {
    if (parent.value || busy.value || (run.value && run.value.digest !== plan.value?.digest)) return
    if (learning.value?.readyId) return open(learning.value.readyId)
    return submit('/freeze', {})
  }
  onMounted(() => refresh(Number(route.query.run) || 0, true))
  onUnmounted(() => { disposed = true; seq++; clearTimeout(timer) })
  return {home, planId, plan, mode, location, selectPlan, run, report, busy, working, loading, question, error, parent, panel, active, latest,
    canVerify, refresh, open, prepareBlind, start, learning, freeze}
}

// Export the frozen evidence, including discarded options. Later feedback must not rewrite old decisions.
function policyTrace(p) {
  if (!p) return []
  return [
    '冻结时的策略评分　历史盲测 ' + p.samples + ' 次，检索试排 ' + p.probes + ' 题。' + p.reason,
    ...p.weights.map(w => names[w.tool] + '　历史使用 ' + w.uses + ' 次　权重 ' + score(w.weight)),
    ...p.history.map(h => '盲测 #' + h.id + '　' + toolLabel(h.tools) + '　' + outcomes[h.action] + '　反馈 ' + score(h.reward)),
    ...p.candidates.map(c => toolLabel(c.tools) + (c.layout?' · '+c.layout:'') + '　总分 ' + score(c.score) + '　反馈 ' + score(c.feedback) +
      '　检索 ' + score(c.retrieval) + '　覆盖 ' + score(c.coverage) + '　对照题 ' + (c.control ? '第 ' + c.control + ' 名' : '—') +
      (c.blocked ? '　未采用　' + c.blocked : ''))
  ]
}

// Adapt the exact before/after measurements to the same citation viewer and offline report as the lab.
export function comparison(run, report) {
  const {draft, intent, result, source} = report
  if (!draft || !result) return null
  const label = toolLabel(draftTools(report))
  const trace = [
    run.parentId ? '复用实验 #' + run.parentId + ' 的草案，未用本题选策略。' : '本题参与策略选择，仅作探索。',
    '草案 SHA-256　' + run.draftHash,
    ...(intent ? [intent.need, intent.reason, intent.gap] : []),
    ...(report.options || []).map(o => o.label + '　' + o.description +
      (o.position ? ' 目标页第 ' + o.position + '，对照题第 ' + o.control + '。' : '') + o.blocked),
    ...policyTrace(report.policy),
    '采用「' + label + '」　' + (report.why || draft.explanation),
    draft.title, ...draft.passages.filter(p => p.indexText).map(p => '检索文本　' + p.indexText),
    ...new Set(draft.passages.map(p => p.text)),
    ...draft.facts.map(f => f.id + '　' + f.publisher + '　' + f.url + '　' + f.excerpt)
  ].filter(Boolean)
  const reason = run.action === 'PENDING' && run.stageState !== 'WAITING'
    ? '本轮仅确认同题改善。草案后续状态为“' + stages[run.stageState] + '”，可查看关联的新题记录。'
    : run.reason
  const steps = [run.parentId ? '复用实验 #' + run.parentId + ' 的冻结草案，未再次选策略。' : intent?.reason,
    report.policy?.reason, report.why, draft.explanation, ...result.trace, reason].filter((s,i,a) => s && a.indexOf(s) === i)
  return {
    trial:{...run, reason, scope:run.learning ? '第 ' + run.roundNo + ' 轮 · 独立新题' :
      run.parentId ? (run.independent?'独立新题':'新题检查') : run.live?'同题探索':'本机检索',
      snapshot:JSON.stringify({...result,trace:steps})},
    plan:{...source, draftLabel:label, control:report.control, facts:draft.facts,
      target:report.original[0].key, instruction:report.instruction, trace}
  }
}
