<script setup>
import { confirmAction } from '@/lib/confirm'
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
  if (!await confirmAction('确认开始同题监测？', '将向所选模型提交 ' + questions.value.length + ' 个问题，其中云端 ' + calls.value + ' 次可能付费，本机 ' + (total - calls.value) + ' 次。确认开始？', '开始监测')) return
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
  <PageHeading title="多模型监测" desc="用相同的问题对比不同模型的回答、品牌位次与引用。">
    <UiAction class="button" :disabled="loading || busy" @click="load()"><Icon name="refresh"/>刷新接入</UiAction>
    <UiAction v-if="canOperate()" class="button" @click="openModal(EngineKeysModal)"><Icon name="key"/>配置云端密钥</UiAction>
  </PageHeading>
  <div class="model-lab">
    <section v-if="canOperate()" class="card model-setup">
      <div class="selection">
        <div>
          <div class="lineup"><h2>选择模型</h2><small>已选 {{ enabled.length }} / 6</small></div>
          <div class="catalog" role="group" aria-label="选择模型">
            <label v-for="item in ready" :key="item.id" :class="{picked:selected.includes(item.id)}">
              <UiChoice v-model="selected" :aria-label="item.name" :value="item.id" :disabled="busy || (!selected.includes(item.id) && enabled.length >= 6)"/>
              <span><b>{{ item.name }}</b><small>{{ item.local ? '本机推理' : '云端 · ' + item.model }}{{ item.web ? ' · 联网' : '' }}</small></span>
            </label>
            <small v-if="!ready.length">{{ loading ? '正在检查接入…' : '暂无可用模型，请配置云端密钥或启动本机服务。' }}</small>
          </div>
          <UiFold v-if="!loading">
            <template #title>接入说明{{ missing.length ? ' · ' + missing.length + ' 项待配置' : '' }}</template>
            <small>本机推理顺序执行，不扣积分。联网模式会额外要求检索和标注。</small>
            <div v-if="!choices.some(x=>x.local)"><small>未发现 Ollama 模型。启动本机服务后刷新接入。</small></div>
            <div v-if="missing.length"><small>待配置　{{ missing.join('、') }}</small></div>
          </UiFold>
        </div>
        <div>
          <div class="lineup"><h2>选择监测问题</h2><small>已选 {{ questions.length }} / 20</small></div>
          <div class="questions" role="group" aria-label="选择监测问题">
            <label v-for="q in state.questions" :key="q.id" :class="{picked:questions.includes(q.id)}">
              <UiChoice v-model="questions" :aria-label="q.text" :value="q.id" :disabled="busy || (!questions.includes(q.id) && questions.length >= 20)"/>
              <b>Q{{ q.id }}</b><span>{{ q.text }}</span>
            </label>
            <small v-if="!state.questions.length">尚未配置问题。<RouterLink to="/monitoring" @click="state.monitorTab='排名监测'">前往中立监测</RouterLink></small>
          </div>
        </div>
      </div>
      <div class="lineup submit">
        <div class="call-budget"><span>预计调用</span><b>云端 {{ calls }} 次</b><small v-if="calls">可能收费</small><b>本机 {{ enabled.length * questions.length - calls }} 次</b></div>
        <UiAction class="button primary" :disabled="busy || loading || !questions.length || questions.length>20 || !enabled.length || enabled.length>6" @click="run">{{ busy ? '采集中，请稍候…' : '开始同题监测' }}</UiAction>
      </div>
      <div v-if="report" role="status" class="notice">{{ report }}</div>
    </section>
    <p role="alert" class="warn" v-if="error">{{ error }}</p>
    <section class="card compare">
      <div class="lineup"><h2>批次对照</h2>
        <WorkSelect v-model="batchId" class="batch-picker" v-if="batches.length" aria-label="采集批次">
          <WorkOption v-for="b in batches" :key="b.id" :value="b.id">{{ displayTime(b.rows[0].collectedAt) }}　{{ b.id.slice(0,8) }}</WorkOption>
        </WorkSelect>
      </div>
      <div class="notice" v-if="!rows.length">{{ loading ? '正在读取批次…' : '暂无同题监测批次。单独采集的回答可在中立监测中查看。' }}</div>
      <template v-else>
        <div class="lineup scope">
          <small>{{ platforms }} 个有效平台 · {{ modes.length }} 个模式 · {{ groups.length }} 道题，其中 {{ groups.filter(x=>x.split).length }} 道提及结果有分歧</small>
          <UiAction class="table-action" @click="router.push('/agent?decision=1')">分析最近批次 <Icon name="arrow" :size="15"/></UiAction>
        </div>
        <div class="metrics">
          <div v-for="mode in modes" :key="mode.modeKey" class="metric">
            <b>{{ mode.engine }}</b>
            <strong>{{ metric(mode.modeKey) }}</strong><small>提及数 / 有效回答</small>
          </div>
        </div>
        <UiFold class="method">
          <template #title>统计口径 · 品牌提及条数 / 成功回答数</template>
          <small>同平台多个模型或联网模式只计一个平台。失败项不进分母。Qwen3 使用 JSON 答案格式。推荐位次按原文列表识别，产品、参数与排序均需核对。</small>
        </UiFold>
        <div v-for="g in groups" :key="g.q" class="group">
          <div class="lineup"><b>Q{{ g.q }}　{{ g.question }}</b><span v-if="g.split" class="split">提及分歧</span></div>
          <UiFold v-for="r in g.samples" :key="r.id">
            <template #title><b>{{ r.engine }}</b>　{{ r.errorMessage ? '采集失败' : !r.brandMentioned ? '未提及' : r.mentionRank ? '第 ' + r.mentionRank + ' 位' : '已提及，未列位次' }}　
              <small>A{{ r.id }}　{{ r.model }}　{{ r.latencyMs }} ms　模型标注 {{ r.markedCitations ?? '—' }} 条</small></template>
            <p class="warn" v-if="r.errorMessage">{{r.errorMessage}}</p>
            <div class="answer" v-if="r.rawAnswer">{{r.rawAnswer}}</div>
            <UiFold v-if="r.structuredAnswer"><template #title>查看模型原始 JSON · 列表按返回顺序编号</template><div class="answer">{{r.structuredAnswer}}</div></UiFold>
          </UiFold>
        </div>
      </template>
    </section>
  </div>
</template>
<style scoped>
.model-lab {
  display: grid;
  gap: 16px;
  grid-template-columns: minmax(0, 1fr);
  font-size: 14px;
  line-height: 1.6;
  font-variant-numeric: tabular-nums;
  overflow-wrap: anywhere;
}
.model-lab .card {
  -webkit-backdrop-filter:var(--glass-blur);
  backdrop-filter:var(--glass-blur);
  overflow:clip;
}
.model-lab h2 { margin: 0; font-size: 17px; font-weight: 620 }
.model-lab small, .notice { color: var(--muted); font-size: 13px }
.selection { display: grid; grid-template-columns: minmax(270px, 35%) minmax(0, 1fr) }
.selection > div { min-width: 0; padding: var(--panel-pad, 24px) }
.selection > div + div { border-left: 1px solid var(--line) }
.lineup, .call-budget { display: flex; align-items: center; gap: 8px 14px; flex-wrap: wrap }
.lineup { justify-content: space-between }
.selection .lineup { padding-bottom: 12px }
.selection .lineup small, .questions label b, .split, .call-budget small {
  border-radius:var(--pill);padding:2px 9px;font-size:12px;white-space:nowrap;
  background:var(--glass-control);box-shadow:var(--paper-edge);
}
.catalog, .questions {
  max-height:346px;overflow:auto;scrollbar-width:thin;scrollbar-color:var(--border) transparent;
  display:grid;gap:8px;padding:2px;grid-template-columns:minmax(0,1fr);overscroll-behavior:contain
}
.selection label {
  display: flex;
  align-items: flex-start;
  min-height: 48px;
  padding: 12px;
  gap: 10px;
  border-radius:16px;
  border:1px solid var(--glass-stroke);
  background:var(--glass-subtle);
  cursor: pointer;
}
.selection .ui-check { margin-top: 2px; --md-checkbox-container-shape:50% }
.selection label:hover { background: var(--glass-hover) }
.selection label.picked {
  background:var(--glass-raised);box-shadow:var(--glass-highlight),0 1px 4px rgb(0 0 0 / .035);
  border-color:var(--line)
}
.selection label:focus-within { outline: 2px solid var(--accent); outline-offset: -2px }
.selection label:has([disabled]) { cursor: default }
.selection label span { min-width: 0 }
.catalog label b { display: block; font-weight: 600 }
.questions label b { flex: none; color: var(--muted); font-weight: 500; font-family:var(--mono); background:var(--surface-soft) }
.selection :is(.catalog, .questions) > small { display: block; padding: 20px 0 }
.selection small a { display: inline-flex; align-items: center; color: var(--primary) }
.selection .fold-panel, .method { margin-top: 12px; color: var(--muted); font-size: 13px }
.submit { background:var(--glass-subtle);border-top:1px solid var(--line);padding:16px var(--panel-pad,24px) }
.call-budget { color: var(--muted); column-gap: 12px }
.call-budget b { color: var(--ink); font-weight: 600 }
.call-budget small, .split { color: var(--orange);background:var(--orange-soft) }
.warn { color: var(--red); margin: 0 }
.model-setup .notice { padding: 0 var(--panel-pad, 24px) 16px; background:var(--glass-subtle) }
.compare { padding: var(--panel-pad, 24px) }
.compare .notice { margin-top: 12px }
.compare .batch-picker { width: min(100%, 260px); min-width: 0 }
.scope { margin-top: 12px }
.table-action { display: inline-flex; align-items: center; gap: 6px }
.metrics {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(154px, 100%), 1fr));
  gap: 16px;
  padding: 4px 0;
  margin-top: 14px;
}
.metric {
  display:grid;gap:4px;grid-template-rows:1fr auto auto;padding:14px 16px;
  border-radius:16px;background:var(--glass-control);box-shadow:var(--paper-edge)
}
.metric b { font-size: 14px; font-weight: 500 }
.metric strong { font-size: 21px; font-weight: 600 }
.group { margin-top: 20px }
.group .lineup { padding: 12px 14px; background: var(--glass-control); border-radius: 14px;box-shadow:var(--paper-edge) }
.group > .fold-panel { padding: 0 12px; border-bottom: 1px solid var(--line) }
.group :deep(.fold-caption) { white-space: normal; overflow-wrap: anywhere }
.answer { padding: 16px; white-space: pre-wrap; background: var(--glass-control); border-radius:14px; margin-bottom:12px }
@container work (max-width: 730px) {
  .selection { grid-template-columns: minmax(0, 1fr) }
  .selection > div + div { border-left: 0; border-top: 1px solid var(--line) }
  .submit .material-action, .compare .batch-picker { width: 100% }
  .metrics { grid-template-columns: repeat(2, minmax(0, 1fr)) }
  .group small { display: block }
  .questions label{display:grid;grid-template-columns:auto minmax(0,1fr);gap:4px 10px}
  .questions .ui-check{grid-row:1/3}
  .questions label b{justify-self:start}
}
@media (max-width: 900px) {
  .model-lab :is(.table-action, a, .material-action), .model-lab :deep(.fold-title) { min-height: 44px; min-width: 44px }
}
</style>
