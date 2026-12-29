<script setup>
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { changeDate, state } from '@/store'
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
  <PageHeading title="洞察分析" desc="按问题统计品牌提及与推荐，结合原始回答核查异常。">
    <select class="select date-button" aria-label="统计周期" :value="state.date" @change="changeDate($event.target.value)">
      <option>近 7 天</option><option>近 30 天</option><option>近 90 天</option>
    </select>
    <button class="button" type="button" @click="changeDate(state.date)"><Icon name="refresh" />刷新指标</button>
    <button class="button" type="button" @click="router.push({ name: 'agent' })"><Icon name="agent" />打开 Agent</button>
  </PageHeading>

  <article v-if="!hasData" class="card">
    <div class="card-body">
      <h2 class="card-title">本期暂无真实回答</h2>
      <p class="form-help">工作台共 {{ questions.length }} 道题，{{ pending.length }} 道待采集。请先配置引擎并采集回答，或调整统计周期。</p>
      <button class="button primary" type="button" @click="router.push({ name: 'overview' })">前往总览采集</button>
    </div>
  </article>

  <template v-else>
    <article class="card report">
      <header>
        <h2 class="card-title">本期观察</h2>
        <span>{{ sample }} 条{{ state.demo ? '内置样例' : '真实回答' }}<template v-if="overview.exposure"> · {{ overview.exposure.questions }} 道去重问题</template></span>
      </header>
      <ol>
        <li v-for="item in findings" :key="item.label">
          <span class="section-label">{{ item.label }}</span>
          <div>
            <h3>{{ item.title }}</h3>
            <p>{{ item.detail }}</p>
          </div>
          <button type="button" class="table-action" @click="inspect(item)">{{ item.action }} <Icon name="chevron" :size="14" /></button>
        </li>
      </ol>
      <footer v-if="movement">{{ movement }}</footer>
    </article>

    <article v-if="stability" class="card mt-16">
      <div class="card-header">
        <div>
          <h2 class="card-title"><Icon name="activity" :size="16" />信源结构稳定性</h2>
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
              <button class="table-action" type="button" @click="openModal(StabilityModal, { stability })">查看逐日归因 →</button>
            </template>
            <template v-else>
              <strong>未发现异常跳变</strong>
              <p>各日信源份额变化均落在随机波动区间内。</p>
            </template>
          </div>
        </div>
      </div>
    </article>

    <details class="card breakdown">
      <summary>模型与引用明细　<small>{{ engines.length }} 个引擎 · {{ channels.length }} 类引用渠道</small></summary>
      <div class="tables">
        <div class="table-wrap">
          <table>
            <thead><tr><th>引擎</th><th>回答数</th><th>可见性 / 100</th></tr></thead>
            <tbody>
              <tr v-for="row in engines" :key="row.name">
                <td>{{ row.name }}</td><td>{{ row.sampleSize }}</td><td>{{ row.score }}</td>
              </tr>
              <tr v-if="!engines.length"><td colspan="3">尚无引擎数据</td></tr>
            </tbody>
          </table>
        </div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>渠道类型</th><th>引用次数</th><th>占比</th></tr></thead>
            <tbody>
              <tr v-for="row in channels" :key="row.type">
                <td>{{ row.type }}</td><td>{{ row.count }}</td><td>{{ row.share }}%</td>
              </tr>
              <tr v-if="!channels.length"><td colspan="3">尚未解析到引用源</td></tr>
            </tbody>
          </table>
          <button v-if="channels.length" class="table-action" @click="router.push({name:'attribution'})">查看归因明细 →</button>
        </div>
      </div>
    </details>
    <div v-if="state.demo" class="demo-note mt-16"><Icon name="info" />本页使用内置样例演示规则，不代表真实采集结果。</div>
  </template>
</template>

<style scoped>
.report,.breakdown{padding:0 clamp(15px,1.8vw,22px);font-variant-numeric:tabular-nums}
.report header{display:flex;justify-content:space-between;align-items:baseline;gap:8px;flex-wrap:wrap;padding:16px 0}
.report header span,.report footer,.report p,.breakdown small{font-size:13px;color:var(--muted);line-height:1.7}
.report ol{list-style:none;margin:0;padding:0}
.report li{display:grid;grid-template-columns:88px minmax(0,1fr) auto;gap:16px;align-items:baseline;padding:18px 0;border-top:1px solid var(--line)}
.section-label{justify-self:start;background:var(--surface-soft);border-radius:var(--radius-sm);padding:3px 9px;font-size:12px;color:var(--muted);line-height:1.6}
.report h3{font-size:15px;font-weight:600;line-height:1.5;margin:0}
.report p{margin:5px 0 0}
.report .table-action{display:inline-flex;align-items:center;gap:3px;font-size:13px}
.report .table-action .icon{height:14px;width:14px}
.report footer{border-top:1px solid var(--line);padding:14px 0}
.stability{display:grid;grid-template-columns:132px minmax(0,1fr) minmax(0,1.15fr);gap:24px;align-items:center}
.stability-score{text-align:center}
.stability-score strong{font-size:30px;font-weight:600;line-height:1.3}
.measures{display:grid;gap:14px}
.assessment{padding:14px 16px;font-size:13px;line-height:1.7;background:var(--surface-soft);border-radius:var(--radius-sm)}
.assessment p{color:var(--muted);margin:4px 0}
.breakdown{margin-top:16px}
.breakdown summary{font-size:14px;font-weight:600;cursor:pointer;padding:16px 0}
.breakdown small{font-weight:400;font-size:12px}
.tables{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:22px;align-items:start;padding-bottom:16px}
.tables .table-action{margin-top:10px}
@media(max-width:920px){
 .tables,.stability{grid-template-columns:minmax(0,1fr)}
 .report li{grid-template-columns:1fr auto;gap:8px;padding:15px 0}
 .report li>div{grid-column:1/-1;grid-row:2}
 .report .table-action{grid-area:1/2;min-height:30px}
}
</style>
