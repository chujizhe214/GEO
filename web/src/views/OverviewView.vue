<script setup>
import { computed, ref } from 'vue'
import { canOperate, changeDate, refreshOverview, routeAllowed, runCollect, state } from '@/store'
import { openModal } from '@/ui'
import { agentName } from '@/lib/product'
import { useRouter } from 'vue-router'
import { DropdownMenuRoot, DropdownMenuTrigger, DropdownMenuPortal, DropdownMenuContent, DropdownMenuItem } from 'reka-ui'
import ExperimentSpotlight from '@/components/ExperimentSpotlight.vue'
import EngineScores from '@/components/EngineScores.vue'
import DetectionTrend from '@/components/DetectionTrend.vue'
import Icon from '@/components/Icon.vue'
import MonitorConfigModal from '@/components/modals/MonitorConfigModal.vue'
import EngineKeysModal from '@/components/modals/EngineKeysModal.vue'
import AddCompetitorModal from '@/components/modals/AddCompetitorModal.vue'

const router = useRouter()
const busy = ref(false)
const definitions = ref(false)
const showAllQuestions = ref(false)
const periods = [7, 30, 90]

const overview = computed(() => state.overview)
const metrics = computed(() => overview.value?.metrics || [])
const metricMap = computed(() => Object.fromEntries(metrics.value.map(item => [item.key, item])))
const sample = computed(() => Number(overview.value?.sampleSize) || 0)
const seedSample = computed(() => Number(overview.value?.seedSample) || 0)
const realSample = computed(() => Number(overview.value?.realSample) || 0)
const hasData = computed(() => !!overview.value?.hasRealData)
const valueOf = key => {
  const item = metricMap.value[key]
  return (!item || !hasData.value || (key === 'health' && !overview.value?.exposure?.hits && overview.value?.sentiment?.score == null)) ? '—' : String(item.value)
}
const deltaOf = key => {
  const item = metricMap.value[key]
  if (!overview.value?.hasComparison || item?.delta == null || valueOf(key) === '—') return ''
  return `${item.delta > 0 ? '+' : ''}${item.delta}${item.unit === '%' ? ' 个百分点' : ' 分'}`
}

const spotlight = ref(null)
const coverage = computed(() => overview.value?.exposure || {})
const ratio = (hits, n) => n && hits != null ? String(Number((100 * hits / n).toFixed(1))) : '—'
const stats = computed(() => {
  const { questions, mentioned, first, answers, hits } = coverage.value
  return [
    ['回答提及率', ratio(hits, answers), '%', answers ? hits+' / '+answers+' 条回答提及' : '暂无统计', 'answer'],
    ['问题提及率', valueOf('mention'), '%', questions ? mentioned+' / '+questions+' 个问题曾提及' : '暂无统计', 'mention'],
    ['首位推荐率', ratio(first, questions), '%', questions ? first+' / '+questions+' 个问题曾居首' : '暂无统计', 'first'],
    ['口碑健康度', valueOf('health'), '分', hits ? hits+' 条提及 · 规则估计' : overview.value?.sentiment ? '规则估计' : '暂无提及', 'health']
  ]
})
function refreshAll() {
  refreshOverview()
  spotlight.value?.refresh()
}

const engineRows = computed(() => overview.value?.engines || [])

const competitorRows = computed(() => overview.value?.competitors || [])

const channels = computed(() => overview.value?.channels || [])
const totalRefs = computed(() => channels.value.reduce((sum, channel) => sum + (Number(channel.count) || 0), 0))
const note = computed(() => {
  if (state.demo) {
    return '离线界面演示：本页数字为内置样例，只用于展示界面与聚合逻辑，不代表任何真实采集结果。'
  }
  if (!sample.value) return '本期没有可用的模型回答，暂不显示指标和环比。'
  const source = seedSample.value
    ? `样本 ${sample.value} 条，其中真实调用 ${realSample.value} 条、演示样本 ${seedSample.value} 条（演示样本不调用引擎，只用于跑通聚合链路）`
    : `样本 ${sample.value} 条，全部来自真实调用`
  const comparison = overview.value?.hasComparison ? '环比为与上一等长周期的对比。' : '尚无上一周期数据，暂不显示环比。'
  return `本页指标由原始回答聚合得出：${source}。${comparison}`
})

const headingDesc = computed(() => {
  if (!sample.value) return ''
  const answered = coverage.value.questions
  const caption = answered == null ? '' : ' · ' + answered + ' 个有回答'
  const seed = seedSample.value ? '（演示 ' + seedSample.value + '）' : ''
  return state.questions.length + ' 个监测问题' + caption + ' · ' + sample.value + ' 条模型回答' + seed
})
const visibleQuestions = computed(() => showAllQuestions.value ? state.questions : state.questions.slice(0, 5))

async function collect(questionId, web = false) {
  if (busy.value) return
  busy.value = true
  try {
    const result = await runCollect(questionId, web)
    if (result === 'need-key') openModal(EngineKeysModal)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="overview">
    <div class="observation">
      <div class="filters">
        <div class="period-picker" role="group" aria-label="统计周期">
          <UiAction v-for="days in periods" :key="days" :aria-pressed="state.date === '近 ' + days + ' 天'"
                    @click="changeDate('近 ' + days + ' 天')">{{days}}天</UiAction>
        </div>
        <UiAction class="explain" aria-controls="definitions" :aria-expanded="definitions" @click="definitions=!definitions">
          <Icon name="help" :size="18"/>指标说明
        </UiAction>
        <UiAction variant="icon" class="refresh" aria-label="刷新" title="刷新" @click="refreshAll"><Icon name="refresh"/></UiAction>
      </div>
      <div class="page-actions overview-actions" v-if="canOperate()">
        <UiAction class="button" @click="openModal(AddCompetitorModal)"><Icon name="plus"/>添加竞品</UiAction>
        <UiAction class="button primary" v-if="state.questions.length" :disabled="busy" @click="collect()">
          <Icon name="run"/>{{busy ? '正在采集…' : '立即采集'}}
        </UiAction>
        <UiAction class="button primary" v-else @click="openModal(MonitorConfigModal)"><Icon name="settings"/>配置问题</UiAction>
        <span v-if="state.questions.length && !state.demo">模型采集会产生费用，执行前确认</span>
      </div>
    </div>
    <p v-if="!overview" class="table-sub">正在读取监测指标…</p>
    <template v-else>
      <section class="card definitions" id="definitions" v-if="definitions">
        <b>AI 可见性 {{ valueOf('visibility') }}{{valueOf('visibility')==='—'?'':' 分'}} {{ deltaOf('visibility') }}　·　前三推荐率 {{ valueOf('top3') }}{{valueOf('top3')==='—'?'':'%'}} {{ deltaOf('top3') }}</b>
        <p>回答提及率逐条统计。问题提及率、首位和前三推荐率按问题去重，同一问题在周期内命中一次即计入。可见性按问题提及率 60% 与前三推荐率 40% 加权。</p>
        <p>{{ note }}</p>
      </section>
      <section class="card first-metrics" aria-label="品牌资料">
        <RouterLink to="/monitoring" @click="state.monitorTab='排名监测'">监测问题 <strong>{{state.questions.length}}</strong></RouterLink>
        <RouterLink to="/monitoring" @click="state.monitorTab='过程存证'">模型回答 <strong>{{sample}}</strong></RouterLink>
        <RouterLink to="/writing" @click="state.writingTab='稿件工作台'">品牌稿件 <strong>{{state.documents.length}}</strong></RouterLink>
        <span v-if="sample" class="sample-note">{{headingDesc}}</span>
      </section>
      <template v-if="!sample">
        <section v-if="state.questions.length" class="card questions">
          <header>
            <h2>已配置监测问题 ({{state.questions.length}})</h2>
            <div>
              <UiAction v-if="state.questions.length > 5" :aria-expanded="showAllQuestions" @click="showAllQuestions=!showAllQuestions">
                {{showAllQuestions ? '收起问题' : '查看全部问题'}}
              </UiAction>
              <RouterLink v-else to="/monitoring" class="all-questions" @click="state.monitorTab='排名监测'">查看全部问题</RouterLink>
              <RouterLink to="/monitoring" @click="state.monitorTab='排名监测'">进入中立监测 <Icon name="arrow" :size="15"/></RouterLink>
            </div>
          </header>
          <div v-for="q in visibleQuestions" :key="q.id" class="question">
            <div class="question-meta">
              <span class="query-stamp">Q-{{q.id}}</span>
              <span v-if="q.category">{{q.category}}</span>
            </div>
            <p>{{q.text}}</p>
            <DropdownMenuRoot v-if="canOperate()" :modal="false">
              <DropdownMenuTrigger class="question-trigger model-select-btn" :disabled="busy">选择模型</DropdownMenuTrigger>
              <DropdownMenuPortal>
                <DropdownMenuContent class="pick-menu question-menu" align="end" :side-offset="4" :collision-padding="10">
                  <DropdownMenuItem @select="router.push({name:'bench',query:{question:q.id}})"><Icon name="layers" :size="16"/>选择模型监测</DropdownMenuItem>
                  <DropdownMenuItem @select="collect(q.id)"><Icon name="play" :size="16"/>普通采集</DropdownMenuItem>
                  <DropdownMenuItem @select="collect(q.id,true)"><Icon name="globe" :size="16"/>联网采集</DropdownMenuItem>
                </DropdownMenuContent>
              </DropdownMenuPortal>
            </DropdownMenuRoot>
          </div>
        </section>
        <p class="card empty-state" v-else>{{canOperate() ? '请先配置监测问题，再采集模型回答。' : '运营配置问题并采集后，即可查看品牌推荐情况。'}}</p>
      </template>
      <section v-else class="geo-stats">
        <article v-for="[label,num,unit,caption,key] in stats" :key="key" class="card geo-stat" :data-metric="key">
          <div class="stat-label">{{label}}</div>
          <strong>{{num}}<small v-if="num!=='—'">{{unit}}</small></strong>
          <div class="stat-caption">{{caption}} <span v-if="deltaOf(key)">环比 {{deltaOf(key)}}</span></div>
        </article>
      </section>
      <div v-if="sample" class="data-pair charts">
        <DetectionTrend :points="overview.trendPoints || []"/>
        <EngineScores :engines="engineRows"/>
      </div>
    </template>
    <div class="agent-brief" v-if="coverage.answers && routeAllowed('agent')">
      <div><h2>{{ agentName }}</h2><p>找出未提及{{state.brand.name}}的问题，核对竞品获得推荐的原因。</p></div>
      <RouterLink class="button" :to="{ name: 'agent', query: { preset: 'gaps' } }">分析推荐缺口 <Icon name="arrow"/></RouterLink>
    </div>
    <ExperimentSpotlight v-if="routeAllowed('strategy')" ref="spotlight"/>
    <div v-if="overview && sample" class="data-pair secondary">
      <article class="card">
        <div class="card-header">
          <div>
            <h2 class="card-title">品牌声量</h2>
            <p class="card-subtitle">同一批回答中本品牌及所选竞品的表现</p>
          </div>
        </div>
        <div class="table-wrap">
          <UiTable>
            <thead><tr><th>排名与品牌</th><th>声量份额</th><th>提及次数</th><th>采集状态</th></tr></thead>
            <tbody>
              <tr v-for="row in competitorRows" :key="row.rank">
                <td>
                  <span class="rank-number" :class="{ top: row.rank <= 3 }">{{ row.rank }}</span>
                  <span class="table-title">{{ row.name }}</span>
                  <span v-if="row.self" class="recommend-tag">本品</span>
                </td>
                <td data-stat="声量份额"><strong>{{ row.visibility }}%</strong></td>
                <td data-stat="提及次数">{{ row.mention }}</td>
                <td data-stat="采集状态">{{ row.hasData ? '已出现' : '未出现' }}</td>
              </tr>
              <tr v-if="!competitorRows.length"><td colspan="4" class="table-sub">尚未采集数据</td></tr>
            </tbody>
          </UiTable>
        </div>
      </article>
      <article class="card sources">
        <div class="card-header">
          <div><h2 class="card-title">引用来源</h2><p class="card-subtitle">共记录 {{totalRefs}} 次有效引用</p></div>
        </div>
        <div v-if="channels.length" class="card-body">
          <div class="share" v-for="c in channels" :key="c.type">
            <span>{{c.type}}</span><div><i :style="{width: c.share+'%'}"/></div><span>{{c.count}} 次</span><b>{{c.share}}%</b>
          </div>
        </div>
        <p v-else class="table-sub">暂无明确标注的引用，可在中立监测中发起联网采集。</p>
      </article>
    </div>
  </div>
</template>
<style scoped src="./monitorMenus.css"></style>
<style scoped>
.overview {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  max-width: 1152px;
  margin-inline: auto;
  gap: 20px;
  font-variant-numeric: tabular-nums;
  overflow-wrap: anywhere;
}
.observation, .filters, .overview-actions, .first-metrics, .first-metrics a {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}
.observation { justify-content: space-between; gap: 16px }
.observation .overview-actions { justify-content: flex-start; gap: 10px }
.overview-actions span, .sample-note { font-size: 13px; color: var(--muted) }
@media (min-width: 901px) {
  .overview-actions .material-action { height: 36px }
}
.filters :is(.period-picker, .explain, .refresh) {
  border: 1px solid var(--glass-stroke);
  border-radius: 999px;
  background: var(--glass-panel);
  backdrop-filter: var(--glass-blur);
  box-shadow: var(--monitor-shadow);
}
.observation .refresh { height: 36px; width: 36px }
.period-picker {
  display: inline-flex;
  padding: 4px;
  gap: 2px;
}
.period-picker .ui-action {
  min-width: 48px;
  border-radius: 999px;
  padding: 5px 14px;
  font-size: 12px;
  font-weight: 500;
  line-height: 16px;
  color: var(--muted);
  background: transparent;
}
.period-picker .ui-action[aria-pressed=true] { color: var(--ink); background: var(--raised); box-shadow: 0 2px 8px rgb(0 0 0 / 8%) }
.explain {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--muted);
  min-height: 36px;
  padding-inline: 14px;
  font-size: 13px;
  font-weight: 500;
}
.filters .explain:is(:hover, [aria-expanded=true]), .filters .refresh:hover { color: var(--primary); background: var(--monitor-pill) }
.definitions { padding: 16px 20px; font-size: 13px; line-height: 1.75; color: var(--muted) }
.definitions b { color: var(--ink) }
.definitions p { margin: 4px 0 0 }
.first-metrics { gap: 8px 32px; padding: 14px 24px }
.first-metrics a { color: var(--muted); text-decoration: none; font-size: 13px; line-height: 18px; font-weight: 500; gap: 10px }
.first-metrics a:hover { color: var(--primary); text-decoration: underline }
.first-metrics strong { font: 600 16px/24px var(--numbers); color: var(--ink) }
.sample-note { margin-left: auto }
.geo-stats { display: grid; gap: 16px }
.geo-stat { padding: 20px; font-size: 13px; color: var(--muted) }
.geo-stat strong { display: block; font: 600 30px/1.4 var(--numbers); color: var(--ink) }
.geo-stat small { font: 500 14px var(--font); margin-left: 6px }
.agent-brief { display: flex; align-items: center; gap: 12px; color: var(--muted); font-size: 13px; background: var(--glass-panel); border: 1px solid var(--glass-stroke); backdrop-filter: var(--glass-blur); box-shadow: var(--glass-shadow); border-radius: 16px }
.overview .questions.card { border-radius: 24px; overflow: hidden }
.questions header, .question, .questions header div, .questions header a {
  display: flex;
  align-items: center;
  gap: 12px;
}
.questions header { padding: 16px 24px; justify-content: space-between; flex-wrap: wrap; background: color-mix(in srgb, var(--raised) 35%, transparent) }
.questions h2, .agent-brief h2 { font-size: 16px; line-height: 24px; font-weight: 600; margin: 0; color: var(--ink) }
.questions header div { gap: 16px; font-size: 13px; flex-wrap: wrap }
.questions header :is(a, .ui-action) { line-height: 18px; font-weight: 500; border-radius: 999px; padding: 4px 10px }
.questions header .all-questions, .questions header .ui-action { font-size: inherit; color: var(--muted) }
.questions header a { color: var(--accent); text-decoration: none; gap: 4px }
.questions header :is(a, .ui-action):hover { background: var(--monitor-pill) }
.charts :deep(.explain:hover) { text-decoration: underline }
.question { padding: 16px 24px; border-top: 1px solid var(--monitor-hairline) }
.question:hover { background: var(--glass-subtle) }
.question-meta { max-width: 34% }
.question p { flex: 1; min-width: 0; margin: 0; line-height: 22px; font-size: 14px }
.question .model-select-btn { flex: none; min-width: 102px; gap: 6px; font-size: 12px }
.charts :deep(.grid-rule span) { white-space: nowrap }
.geo-stats { grid-template-columns: repeat(4, minmax(0, 1fr)) }
.geo-stat strong { margin: 8px 0 }
.stat-caption span { display: block; margin-top: 4px }
.data-pair { display: grid; grid-template-columns: minmax(0, 1.35fr) minmax(340px, 1fr); gap: 16px }
.charts :deep(.card-header) { flex-wrap: wrap }
.charts :deep(.explain) { display: inline-flex; align-items: center; color: var(--primary); font-size: 13px; text-decoration: none }
.charts :deep(.trend-toggle) { border-radius: 999px; border: 1px solid var(--glass-stroke); padding: 3px; background: var(--glass-subtle) }
.charts :deep(.trend-toggle .ui-action) { border-radius: 999px; box-shadow: none }
.charts :deep(.plot polygon) { display: none }
.charts :deep(.score-track) { border-radius: 999px }
.agent-brief { justify-content: space-between; flex-wrap: wrap; padding: 16px 20px }
.agent-brief p { margin: 4px 0 0 }
.agent-brief a.button { background: var(--surface) }
.overview :deep(.spotlight .lab-icon) { display: none }
.overview :deep(.spotlight .summary) { min-width: 0 }
.secondary .table-wrap { margin-top: 16px }
.secondary .rank-number { background: none; color: var(--muted); justify-content: flex-start; width: 20px; margin-right: 4px }
.secondary .recommend-tag { font-size: 12px; color: var(--primary); background: var(--primary-soft); margin-left: 6px; border-radius: 999px }
.sources .table-sub { margin: 20px }
.share { display: grid; grid-template-columns: 76px minmax(0, 1fr) 60px 55px; gap: 8px; align-items: center; min-height: 42px; font-size: 13px }
.share div { height: 7px; background: var(--primary-soft); border-radius: 999px; overflow: hidden }
.share i { display: block; height: 100%; background: var(--accent) }
.share span + div + span, .share b { text-align: right }
.share span + div + span { color: var(--muted) }
@container work (max-width: 850px) {
  .overview { gap: 16px }
  .data-pair { grid-template-columns: minmax(0, 1fr) }
  .geo-stats { grid-template-columns: repeat(2, minmax(0, 1fr)) }
  .geo-stat { padding: 16px }
  .question-meta { gap: 6px }
}
@container work (max-width: 680px) {
  .filters { width: 100%; gap: 8px }
  .questions header, .question { padding: 12px 16px }
  .questions header { gap: 4px 10px }
  .question { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 6px 10px }
  .question-meta { max-width: none }
  .question p { grid-area: 2 / 1 / auto / -1 }
  .question .model-select-btn { grid-area: 1 / 2; min-height: 44px; padding-inline: 10px }
  .geo-stats { gap: 10px }
  .geo-stat strong { font-size: 24px }
  .sample-note { width: 100% }
}
@container work (max-width: 560px) {
  .observation .overview-actions { display: grid; grid-template-columns: 1fr 1fr; width: 100% }
  .overview-actions span { grid-column: 1/-1 }
  .explain { margin-left: auto; padding-inline: 10px }
  .questions header div { gap: 0 8px }
  .questions header :is(a, .ui-action) { padding-inline: 3px }
  .first-metrics { justify-content: space-between; gap: 0 6px; padding: 4px 12px }
  .first-metrics a { font-size: 12px; gap: 4px }
  .first-metrics strong { font-size: 15px }
  .sample-note { padding-bottom: 10px; font-size: 12px }
  .secondary .table-wrap table, .secondary .table-wrap tbody { display: block }
  .secondary .table-wrap thead { display: none }
  .secondary .table-wrap tr { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; padding: 12px 16px; border-top: 1px solid var(--line) }
  .secondary .table-wrap tr td { display: block; border: 0; padding: 0; white-space: normal }
  .secondary .table-wrap td:first-child { grid-column: 1/-1 }
  .secondary .table-wrap td[data-stat]::before { content: attr(data-stat); display: block; font-size: 12px; color: var(--muted) }
  .geo-stat { padding: 13px; font-size: 12px }
  .share { grid-template-columns: 64px minmax(0, 1fr) 54px 46px; gap: 5px }
  .overview :deep(.spotlight) { grid-template-columns: minmax(0, 1fr) }
  .overview :deep(.spot-actions) { margin-left: 0; justify-content: space-between; flex-wrap: wrap }
  .overview :deep(.spotlight .summary) { flex-wrap: wrap }
}
@container work (max-width: 319px) {
  .filters { gap: 4px }
  .filters .explain { font-size: 12px; padding-inline: 6px; gap: 4px }
  .filters .period-picker { padding-inline: 2px }
  .first-metrics { padding-inline: 8px }
}
@media (max-width: 900px) {
  .overview :is(.ui-action, .material-action, a), .overview :deep(.ui-action), .overview :deep(a) { min-height: 44px; min-width: 44px }
  .period-picker .ui-action { padding-inline: 4px; min-width: 44px }
  .overview .observation .period-picker { min-width: 142px }
}
</style>
