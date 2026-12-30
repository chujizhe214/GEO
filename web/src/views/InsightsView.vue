<script setup>
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { canOperate, changeDate, state } from '@/store'
import { openModal } from '@/ui'
import { computeStability, STABILITY_SERIES, classifyDomainType } from '@/lib/algorithms'
import PageHeading from '@/components/PageHeading.vue'
import Icon from '@/components/Icon.vue'
import StabilityModal from '@/components/modals/StabilityModal.vue'

const router = useRouter()

const overview = computed(() => state.overview)
const sample = computed(() => Number(overview.value?.sampleSize) || 0)
const hasData = computed(() => !!overview.value?.hasRealData)
const metricVal = key => Number((overview.value?.metrics || []).find(item => item.key === key)?.value) || 0
const metricDelta = key => Number((overview.value?.metrics || []).find(item => item.key === key)?.delta) || 0

const mention = computed(() => metricVal('mention'))
const top3 = computed(() => metricVal('top3'))
const health = computed(() => metricVal('health'))

const questions = computed(() => state.questions || [])
const pending = computed(() => questions.value.filter(item => item.pendingCollection))
const engines = computed(() => overview.value?.engines || [])

const channels = computed(() => {
  const byType = new Map()
  let total = 0
  ;(state.citations.domains || []).forEach(item => {
    const type = item.channelType || classifyDomainType(item.domain)
    const count = Number(item.count) || 0
    byType.set(type, (byType.get(type) || 0) + count)
    total += count
  })
  return Array.from(byType, ([type, count]) => ({
    type, count, share: total ? Math.round(count * 1000 / total) / 10 : 0
  })).sort((a, b) => b.count - a.count)
})

const findings = computed(() => {
  const items = []
  const change = metricDelta('mention')
  const counts = overview.value?.exposure
  if (mention.value > top3.value) {
    items.push({
      label: '推荐位次',
      title: counts ? `${counts.mentioned - counts.top3} 道题提及品牌，未进入前三` : '部分问题提及品牌，未进入前三',
      detail: `问题提及率 ${mention.value}%，前三推荐率 ${top3.value}%。可核对原文中品牌出现的位置和推荐理由。`,
      action: '核对原文', tab: '过程存证'
    })
  }
  if (overview.value?.hasComparison && change < 0) {
    items.push({
      label: '同期比较', title: `问题提及率下降 ${Math.abs(change)} 个百分点`,
      detail: '与上一个等长周期比较。可核对两期问题和引用来源是否一致。', action: '查找来源', route: 'attribution'
    })
  }
  if (top3.value < 30) {
    items.push({
      label: '推荐覆盖', title: `前三推荐率为 ${top3.value}%`,
      detail: '低于 30% 的经验阈值。可从未列位次或排名靠后的问题开始核查。', action: '查看排名', tab: '排名监测'
    })
  }
  if (counts?.hits && health.value < 70) {
    items.push({
      label: '品牌口碑', title: `口碑健康度为 ${health.value} 分`,
      detail: '低于 70 分的经验阈值。可检查中性和负面提及的样本规模及上下文。', action: '查看口碑', tab: '口碑监测'
    })
  }
  if (pending.value.length) {
    items.push({
      label: '样本覆盖', title: `${pending.value.length} 道题尚未采集`,
      detail: `当前工作台共 ${questions.value.length} 道题。请先采集缺失样本，再判断整体表现。`, action: '补齐采集', tab: '排名监测'
    })
  }
  if (!items.length) {
    items.push({
      label: '本期概况', title: '未触发监测提醒',
      detail: `问题提及率 ${mention.value}%，前三推荐率 ${top3.value}%。后续可保持同一组问题持续监测。`, action: '查看趋势', route: 'overview'
    })
  }
  return items
})

const movement = computed(() => {
  const points = overview.value?.trendPoints || []
  if (points.length < 2) return ''
  const first = points[0], last = points.at(-1)
  const diff = Math.round((last.mentionRate - first.mentionRate) * 10) / 10
  const delta = diff ? `${diff > 0 ? '上升' : '下降'} ${Math.abs(diff)} 个百分点` : '持平'
  return `${first.date} 至 ${last.date} 共 ${points.length} 个采样日，首尾两日的问题提及率${delta}（${first.mentionRate}% → ${last.mentionRate}%）。`
})
function inspect(item) {
  if (item.tab) state.monitorTab = item.tab
  router.push({ name: item.route || 'monitoring' })
}

const stability = computed(() => (state.demo ? computeStability(STABILITY_SERIES) : null))
</script>

<template>
  <PageHeading title="洞察分析" desc="核对推荐变化、品牌口碑与引用来源。">
    <WorkSelect class="period-picker" aria-label="统计周期" :model-value="state.date" @change="changeDate($event)">
      <WorkOption value="近 7 天">近 7 天</WorkOption><WorkOption value="近 30 天">近 30 天</WorkOption><WorkOption value="近 90 天">近 90 天</WorkOption>
    </WorkSelect>
    <UiAction class="button" type="button" @click="changeDate(state.date)"><Icon name="refresh" />刷新指标</UiAction>
    <UiAction class="button primary" type="button" @click="router.push({ name: 'agent' })"><Icon name="agent" />打开 Agent</UiAction>
  </PageHeading>

  <template v-if="!hasData">
    <section class="card empty-insights">
      <div>
        <h2>本期暂无可分析的回答</h2>
        <p>共 {{questions.length}} 个问题，{{pending.length}} 个待采集。可切换统计周期，或在品牌总览查看采集情况。</p>
      </div>
      <RouterLink class="button" to="/overview">{{ canOperate() ? '前往总览采集' : '查看品牌总览' }}<Icon name="arrow" :size="16"/></RouterLink>
    </section>
    <section v-if="pending.length" class="card pending-list">
      <header>
        <h2 class="card-title">待采集问题 <span>{{pending.length}}</span></h2>
        <RouterLink to="/monitoring" @click="state.monitorTab='排名监测'">查看全部<Icon name="arrow" :size="16"/></RouterLink>
      </header>
      <article v-for="q in pending.slice(0,5)" :key="q.id">
        <span class="question-id">Q{{q.id}}</span>
        <div class="question-copy"><p>{{q.text}}</p><small v-if="q.category">{{q.category}}</small></div>
        <RouterLink v-if="canOperate()" :to="{name:'bench',query:{question:q.id}}">
          选择模型<Icon name="chevron" :size="16"/>
        </RouterLink>
      </article>
    </section>
  </template>
  <template v-else>
    <article class="card report">
      <header>
        <h2 class="card-title">本期观察</h2>
        <span>{{ sample }} 条{{ state.demo ? '内置样例' : '真实回答' }}<template v-if="overview.exposure"> · {{ overview.exposure.questions }} 道去重问题</template></span>
      </header>
      <ol>
        <li v-for="item in findings" :key="item.label">
          <span class="observation-type">{{ item.label }}</span>
          <div>
            <h3>{{ item.title }}</h3>
            <p>{{ item.detail }}</p>
          </div>
          <UiAction type="button" class="table-action" @click="inspect(item)">{{ item.action }} <Icon name="chevron" :size="14" /></UiAction>
        </li>
      </ol>
      <footer v-if="movement">{{ movement }}</footer>
    </article>

    <article v-if="stability" class="card mt-16 source-health">
      <div class="card-header">
        <div>
          <h2 class="card-title">信源结构稳定性</h2>
          <p class="card-subtitle">11-10 至 11-17 · {{ stability.dayTransitions }} 次日间跳变 · 集合距离与份额距离双指标</p>
        </div>
        <span class="status-pill" :class="stability.score >= 80 ? 'success' : stability.score >= 60 ? 'info' : 'warning'">
          {{ stability.score >= 80 ? '结构稳定' : stability.score >= 60 ? '轻度波动' : '波动明显' }}
        </span>
      </div>
      <div class="card-body">
        <div class="stability">
          <div class="stability-score">
            <strong>{{ stability.score }}</strong>
            <div class="form-help">稳定性分数</div>
            <div class="form-help">0 分剧烈震荡 · 100 分结构不变</div>
          </div>
          <div class="measures">
            <div>
              <div class="budget-row-head"><span>集合波动（信源进出）</span><strong>{{ stability.setVolatility.toFixed(3) }}</strong></div>
              <span class="mini-progress"><i :style="{ width: Math.round(Math.min(stability.setVolatility * 4, 1) * 100) + '%', background: 'var(--ink)' }" /></span>
            </div>
            <div>
              <div class="budget-row-head"><span>份额波动（权重偏移）</span><strong>{{ stability.weightedVolatility.toFixed(3) }}</strong></div>
              <span class="mini-progress"><i :style="{ width: Math.round(Math.min(stability.weightedVolatility * 4, 1) * 100) + '%', background: 'var(--primary)' }" /></span>
            </div>
            <div class="form-help">集合波动看信源名单的进出，份额波动看各信源引用占比的偏移。两者弱相关，故分开呈现，避免用单一指标掩盖真实变化。</div>
          </div>
          <div class="assessment">
            <template v-if="stability.anomaly">
              <strong>检测到异常跳变：{{ stability.anomaly.from }} → {{ stability.anomaly.to }}</strong>
              <p>份额偏移 {{ stability.anomaly.weightedDist }}，为日均 {{ stability.weightedVolatility }} 的
                {{ (stability.anomaly.weightedDist / stability.weightedVolatility).toFixed(1) }} 倍，超出随机波动区间，判定为信源结构突变。</p>
              <UiAction class="table-action" type="button" @click="openModal(StabilityModal, { stability })">查看逐日归因 <Icon name="arrow" :size="16"/></UiAction>
            </template>
            <template v-else>
              <strong>未发现异常跳变</strong>
              <p>各日信源份额变化均落在随机波动区间内。</p>
            </template>
          </div>
        </div>
      </div>
    </article>

    <UiFold class="card breakdown">
      <template #title>模型与引用明细　<small>{{ engines.length }} 个引擎 · {{ channels.length }} 类引用渠道</small></template>
      <div class="tables">
        <div class="table-wrap">
          <UiTable>
            <thead><tr><th>引擎</th><th>回答数</th><th>可见性 / 100</th></tr></thead>
            <tbody>
              <tr v-for="row in engines" :key="row.name">
                <td>{{ row.name }}</td><td>{{ row.sampleSize }}</td><td>{{ row.score }}</td>
              </tr>
              <tr v-if="!engines.length"><td colspan="3">尚无引擎数据</td></tr>
            </tbody>
          </UiTable>
        </div>
        <div class="table-wrap">
          <UiTable>
            <thead><tr><th>渠道类型</th><th>引用次数</th><th>占比</th></tr></thead>
            <tbody>
              <tr v-for="row in channels" :key="row.type">
                <td>{{ row.type }}</td><td>{{ row.count }}</td><td>{{ row.share }}%</td>
              </tr>
              <tr v-if="!channels.length"><td colspan="3">尚未解析到引用源</td></tr>
            </tbody>
          </UiTable>
          <UiAction v-if="channels.length" class="table-action" @click="router.push({name:'attribution'})">查看归因明细 <Icon name="arrow" :size="16"/></UiAction>
        </div>
      </div>
    </UiFold>
    <div v-if="state.demo" class="demo-note mt-16"><Icon name="info" />本页使用内置样例演示规则，不代表真实采集结果。</div>
  </template>
</template>

<style scoped>
.empty-insights, .pending-list, .report, .breakdown, .source-health {
  font-variant-numeric:tabular-nums;overflow-wrap:anywhere;
  -webkit-backdrop-filter:var(--glass-blur);backdrop-filter:var(--glass-blur)
}
.empty-insights, .report header, .pending-list :is(header, article) {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px 16px;
}
.empty-insights { padding: var(--panel-pad, 24px) }
.empty-insights h2, .pending-list .card-title, .report .card-title { font-size: 17px; margin: 0; font-weight: 600; line-height: 1.5 }
.empty-insights p, .report p, .report footer, .report header span, .pending-list small, .breakdown small {
  margin: 4px 0 0;
  line-height: 1.7;
  font-size: 13px;
  color: var(--muted);
}
.empty-insights a, .pending-list a, .table-action { display: inline-flex; align-items: center; gap: 5px }
.pending-list a { color: var(--primary); font-size: 14px; font-weight: 550; text-decoration: none }
.pending-list header a:hover { text-decoration: underline }
.pending-list article a, .report li .table-action, .empty-insights a.button {
  border:1px solid var(--glass-stroke);border-radius:var(--pill);background:var(--glass-control);
  box-shadow:var(--glass-highlight),0 2px 8px rgb(0 0 0 / .045);text-decoration:none
}
.pending-list article a, .report li .table-action { padding:6px 12px;font-size:13px;font-weight:500 }
.pending-list article a:hover, .report li .table-action:hover, .empty-insights a.button:hover { background:var(--glass-hover);border-color:var(--border) }
.pending-list, .breakdown { margin-top: 16px }
.pending-list, .report, .breakdown { padding: 0 var(--panel-pad, 24px) }
.pending-list header, .report header { padding: 18px 0 }
.pending-list .card-title span, .question-id, .observation-type {
  display:inline-flex;align-items:center;justify-content:center;
  background:var(--glass-control);border-radius:var(--pill);border:1px solid var(--glass-stroke);
  padding:2px 9px;color:var(--muted);font-size:12px;font-weight:500
}
.pending-list .card-title span { margin-left: 4px; vertical-align:2px }
.pending-list article, .report li { padding: 16px 0; border-top: 1px solid var(--line) }
.question-id { min-width: 42px; font-family:var(--mono) }
.question-copy { flex: 1; min-width: 0 }
.question-copy p { margin: 0; font-size: 14px; line-height: 1.65 }
.report ol { list-style: none; margin: 0; padding: 0 }
.report li { display: grid; grid-template-columns: 78px minmax(0, 1fr) auto; align-items: center; gap: 16px }
.observation-type { justify-self:start }
.report h3 { font-size: 15px; font-weight: 600; line-height: 1.5; margin: 0 }
.report footer { border-top: 1px solid var(--line); padding: 14px 0; margin: 0 }
.stability { display: grid; grid-template-columns: 132px minmax(0, 1fr) minmax(0, 1.15fr); gap: 24px; align-items: center }
.stability-score strong { font-size: 30px; font-weight: 600; line-height: 1.3 }
.measures { display: grid; gap: 14px }
.assessment { padding: 14px 16px; font-size: 13px; line-height: 1.7; background: var(--glass-control); border-radius:16px;box-shadow:var(--paper-edge) }
.assessment p { color: var(--muted); margin: 4px 0 }
.breakdown :deep(.fold-title) { font-size: 15px; font-weight: 600; padding: 18px 0 }
.breakdown small { font-weight: 400 }
.tables { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; align-items: start; padding-bottom: 16px }
.tables .table-wrap{min-width:0;border-radius:16px;background:var(--glass-subtle)}
.tables .table-action { margin-top: 10px }
@container work (max-width: 800px) {
  .tables, .stability { grid-template-columns: minmax(0, 1fr) }
  .source-health .card-header { flex-wrap: wrap }
}
@container work (max-width: 580px) {
  .pending-list article { display: grid; grid-template-columns: auto minmax(0, 1fr); gap: 8px 10px; align-items: baseline; padding: 14px 0 }
  .pending-list article a { grid-column: 2; justify-self: start }
  .report li { grid-template-columns: 1fr auto; gap: 0 10px; padding: 6px 0 16px }
  .report li > div { grid-column: 1/-1; grid-row: 2 }
  .report .table-action { grid-area: 1/2 }
  .breakdown small { display: block }
}
@media (max-width: 900px) {
  .pending-list a, .empty-insights a, .table-action, .breakdown :deep(.fold-title) { min-height: 44px; min-width: 44px }
}
</style>
