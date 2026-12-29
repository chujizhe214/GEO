<script setup>
import Icon from '@/components/Icon.vue'
import { computed, ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiCall } from '@/api'
import { state, canOperate, openBrand, loadCredits } from '@/store'
import { openModal } from '@/ui'
import { displayTime } from '@/lib/format'
import EngineKeysModal from '@/components/modals/EngineKeysModal.vue'
import PageHeading from '@/components/PageHeading.vue'

const router = useRouter(), route = useRoute(), brandId = state.brand.id
const choices = ref([]), selected = ref([]), questions = ref([]), batches = ref([]), batchId = ref('')
const busy = ref(false), loading = ref(false), error = ref(''), report = ref('')
const enabled = computed(() => choices.value.filter(x => selected.value.includes(x.id) && x.ready))
const ready = computed(() => choices.value.filter(x => x.ready))
const missing = computed(() => choices.value.filter(x => !x.ready).map(x => x.name))
const calls = computed(() => enabled.value.filter(x => !x.local).length * questions.value.length)
const rows = computed(() => batches.value.find(x => x.id === batchId.value)?.rows || [])
const modes = computed(() => [...new Map(rows.value.map(r => [r.modeKey, r])).values()])
const platforms = computed(() => new Set(rows.value.filter(r => !r.errorMessage).map(r => r.platformKey)).size)
const groups = computed(() => [...new Set(rows.value.map(x => x.questionId))].sort((a,b) => a-b).map(q => {
  const samples = rows.value.filter(r => r.questionId === q)
  const valid = samples.filter(r => !r.errorMessage)
  return { question: samples[0].promptText, q, samples,
    split: valid.some(r => r.brandMentioned) && valid.some(r => !r.brandMentioned) }
}))
function metric(mode) {
  const ok = rows.value.filter(x => x.modeKey === mode && !x.errorMessage)
  return ok.length ? ok.filter(x => x.brandMentioned).length + ' / ' + ok.length : '无有效回答'
}
async function load(initial = false) {
  loading.value = true
  error.value = ''
  try {
    const data = await apiCall('/api/bench?brandId=' + brandId)
    choices.value = data.choices
    batches.value = data.batches
    if (!data.batches.some(x => x.id === batchId.value)) batchId.value = data.batches[0]?.id || ''
    if (initial) {
      const q = state.questions.find(x => x.id === Number(route.query.question))
      questions.value = q ? [q.id] : state.questions.slice(0,3).map(x => x.id)
      selected.value = data.choices.filter(x => x.ready && ['deepseek','ollama/qwen3:4b','ollama/llama3.2:3b'].includes(x.id)).map(x => x.id)
    } else selected.value = enabled.value.map(x => x.id)
  } catch (e) { error.value = e.message }
  finally { loading.value = false }
}
async function run() {
  const total = enabled.value.length * questions.value.length
  if (!confirm('将向所选模型提交 ' + questions.value.length + ' 个问题，其中云端 ' + calls.value + ' 次可能付费，本机 ' + (total - calls.value) + ' 次。确认开始？')) return
  busy.value = true
  report.value = ''
  error.value = ''
  try {
    const result = await apiCall('/api/collect', {method:'POST', body:JSON.stringify({
      brandId, questionIds: questions.value, engines: enabled.value.map(t => t.id)
    })})
    await load()
    batchId.value = result.batchKey
    report.value = '成功 ' + result.success + ' 条 · 失败 ' + result.failed + ' 条 · 扣除 ' + result.charged + ' 积分'
    if (state.brand.id === brandId) await Promise.all([openBrand(state.brand), loadCredits()])
  } catch(e) { error.value = e.message }
  finally { busy.value = false }
}
onMounted(() => load(true))
</script>
<template>
  <PageHeading title="多模型监测" desc="同一批问题交给多个模型，分开查看平台、模型和调用模式。">
    <button class="button" :disabled="loading || busy" @click="load()"><Icon name="refresh"/>刷新接入</button>
    <button v-if="canOperate()" class="button" @click="openModal(EngineKeysModal)"><Icon name="key"/>配置云端密钥</button>
  </PageHeading>
  <div class="research">
    <section v-if="canOperate()" class="paper">
      <div class="selection">
        <div>
          <div class="lineup"><h3>模型与模式</h3><small>已选 {{ enabled.length }} / 6</small></div>
          <div class="catalog">
            <label v-for="item in ready" :key="item.id">
              <input type="checkbox" v-model="selected" :value="item.id" :disabled="busy || (!selected.includes(item.id) && enabled.length >= 6)">
              <span><b>{{ item.name }}</b><br><small>{{ item.local ? '本机推理' : '云端 · ' + item.model }}{{ item.web ? ' · 联网' : '' }}</small></span>
            </label>
            <small v-if="!ready.length">{{ loading ? '正在检查接入…' : '暂无可用模型，请配置云端密钥或启动本机服务。' }}</small>
          </div>
          <details v-if="!loading">
            <summary>接入说明{{ missing.length ? ' · ' + missing.length + ' 项待配置' : '' }}</summary>
            <small>本机推理顺序执行，不扣积分。联网模式会额外要求检索和标注。</small>
            <div v-if="!choices.some(x=>x.local)"><small>未发现 Ollama 模型。启动本机服务后刷新接入。</small></div>
            <div v-if="missing.length"><small>待配置　{{ missing.join('、') }}</small></div>
          </details>
        </div>
        <div>
          <div class="lineup"><h3>同批问题</h3><small>已选 {{ questions.length }} / 20</small></div>
          <div class="questions">
            <label v-for="q in state.questions" :key="q.id">
              <input type="checkbox" v-model="questions" :value="q.id" :disabled="busy || (!questions.includes(q.id) && questions.length >= 20)">
              <b>Q{{ q.id }}</b><span>{{ q.text }}</span>
            </label>
            <small v-if="!state.questions.length">请先在中立监测中配置问题。</small>
          </div>
        </div>
      </div>
      <div class="lineup submit">
        <small>预计调用　云端 {{ calls }} 次 · 本机 {{ enabled.length * questions.length - calls }} 次</small>
        <button class="button primary" :disabled="busy || loading || !questions.length || questions.length>20 || !enabled.length || enabled.length>6" @click="run">{{ busy ? '采集中，请稍候…' : '开始同题监测' }}</button>
      </div>
      <div v-if="report" role="status" class="notice">{{ report }}</div>
    </section>
    <p role="alert" class="warn" v-if="error">{{ error }}</p>
    <section class="paper">
      <div class="lineup"><h3>批次对照</h3>
        <select v-model="batchId" class="input" v-if="batches.length" aria-label="采集批次">
          <option v-for="b in batches" :key="b.id" :value="b.id">{{ displayTime(b.rows[0].collectedAt) }}　{{ b.id.slice(0,8) }}</option>
        </select>
      </div>
      <div class="notice" v-if="!rows.length">尚无同批监测。旧回答保留在中立监测中，不会拼接成新批次。</div>
      <template v-else>
        <div class="lineup scope">
          <small>{{ platforms }} 个有效平台 · {{ modes.length }} 个模式 · {{ groups.length }} 道题，其中 {{ groups.filter(x=>x.split).length }} 道提及结果有分歧</small>
          <button class="table-action" @click="router.push('/agent?decision=1')">交给 Agent 分析最近批次 →</button>
        </div>
        <div class="metrics">
          <div v-for="mode in modes" :key="mode.modeKey" class="metric">
            <b>{{ mode.engine }}</b>
            <strong>{{ metric(mode.modeKey) }}</strong>
          </div>
        </div>
        <details class="method">
          <summary>统计口径 · 品牌提及条数 / 成功回答数</summary>
          <small>同平台多个模型或联网模式只计一个平台。失败项不进分母。Qwen3 使用 JSON 答案格式。推荐位次按原文列表识别，产品、参数与排序均需核对。</small>
        </details>
        <div v-for="g in groups" :key="g.q" class="group">
          <div class="lineup"><b>Q{{ g.q }}　{{ g.question }}</b><span v-if="g.split">提及分歧</span></div>
          <details v-for="r in g.samples" :key="r.id">
            <summary><b>{{ r.engine }}</b>　{{ r.errorMessage ? '采集失败' : !r.brandMentioned ? '未提及' : r.mentionRank ? '第 ' + r.mentionRank + ' 位' : '已提及，未列位次' }}　
              <small>A{{ r.id }}　{{ r.model }}　{{ r.latencyMs }} ms　模型标注 {{ r.markedCitations ?? '—' }} 条</small></summary>
            <p class="warn" v-if="r.errorMessage">{{r.errorMessage}}</p>
            <div class="answer" v-if="r.rawAnswer">{{r.rawAnswer}}</div>
            <details v-if="r.structuredAnswer"><summary>查看模型原始 JSON · 列表按返回顺序编号</summary><div class="answer">{{r.structuredAnswer}}</div></details>
          </details>
        </div>
      </template>
    </section>
  </div>
</template>
<style src="./research.css"></style>
<style scoped>
.selection{display:grid;grid-template-columns:minmax(220px,29%) minmax(0,1fr);gap:clamp(16px,3vw,42px)}
.catalog,.questions{max-height:270px;overflow:auto;margin-top:12px;scrollbar-width:thin;scrollbar-color:var(--line) transparent}
.selection label{display:flex;align-items:start;gap:10px;padding:10px;cursor:pointer;font-size:13px;line-height:1.65;border-radius:var(--radius-sm)}
.selection label+label{margin-top:2px}
.selection label:has(:checked){background:var(--surface-soft)}
.selection label:has(:disabled){cursor:not-allowed;opacity:.6}
.selection label:hover{background:var(--primary-soft)}
.selection label b{color:var(--muted);white-space:nowrap;font-weight:500}
.catalog label b{white-space:normal}
.selection label:has(:checked) b{color:var(--ink);font-weight:600}
input[type=checkbox]{accent-color:var(--primary);width:15px;height:15px;margin:4px 0 0;flex-shrink:0}
.submit{border-top:1px solid var(--line);padding-top:14px;margin-top:14px}
.scope{margin-top:12px}
.metrics{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(154px,100%),1fr));gap:14px 0;border-top:1px solid var(--line);padding-top:16px;margin-top:12px}
.metric{display:grid;gap:4px;align-content:space-between;padding:0 16px;border-left:1px solid var(--line)}
.metric:first-child{padding-left:0;border-left:0}
.metric b{font-size:13px;font-weight:500;color:var(--muted)}
.metric strong{font-size:21px;font-weight:600;font-variant-numeric:tabular-nums;color:var(--ink)}
.method summary{color:var(--muted)}
.group{margin-top:22px}
.input{width:auto;max-width:100%}
.answer{padding:12px;background:var(--surface-soft);border-radius:var(--radius-sm);margin-bottom:9px}
@media(max-width:750px){
 .selection{grid-template-columns:minmax(0,1fr)}
 .metrics{grid-template-columns:repeat(2,minmax(0,1fr))}
 .metric:nth-child(odd){padding-left:0;border-left:0}
 .submit button{width:100%}
}
</style>
