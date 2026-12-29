<script setup>
import { computed, ref } from 'vue'
import { canOperate, changeDate, refreshOverview, routeAllowed, runCollect, state } from '@/store'
import { openModal } from '@/ui'
import { agentName } from '@/lib/product'
import PageHeading from '@/components/PageHeading.vue'
import ExperimentSpotlight from '@/components/ExperimentSpotlight.vue'
import EngineScores from '@/components/EngineScores.vue'
import DetectionTrend from '@/components/DetectionTrend.vue'
import Icon from '@/components/Icon.vue'
import EngineKeysModal from '@/components/modals/EngineKeysModal.vue'
import AddCompetitorModal from '@/components/modals/AddCompetitorModal.vue'

const busy = ref(false)
const definitions = ref(false)

const overview = computed(() => state.overview)
const metrics = computed(() => overview.value?.metrics || [])
const metricMap = computed(() => Object.fromEntries(metrics.value.map(item => [item.key, item])))
const sample = computed(() => Number(overview.value?.sampleSize) || 0)
const seedSample = computed(() => Number(overview.value?.seedSample) || 0)
const realSample = computed(() => Number(overview.value?.realSample) || 0)
const hasData = computed(() => !!overview.value?.hasRealData)
const valueOf = key => {
  const item = metricMap.value[key]
  return (!item || !hasData.value || (key === 'health' && !overview.value?.exposure?.hits)) ? '—' : String(item.value)
}
const deltaOf = key => {
  const item = metricMap.value[key]
  if (!overview.value?.hasComparison || !item) return ''
  return `${item.delta > 0 ? '+' : ''}${item.delta}${item.unit === '%' ? '%' : ''}`
}

const spotlight = ref(null)
const coverage = computed(() => overview.value?.exposure || {})
const ratio = (hits, n) => n ? String(Number((100 * hits / n).toFixed(1))) : '—'
const metricIcons = {answer:'eye',mention:'target',first:'trophy',health:'pulse'}
const stats = computed(() => {
  const { questions, mentioned, first, answers, hits } = coverage.value
  return [
    ['回答提及率', ratio(hits, answers), '%', answers ? hits+' / '+answers+' 条回答提及' : '等待采集', 'answer'],
    ['问题提及率', valueOf('mention'), '%', questions ? mentioned+' / '+questions+' 个问题曾提及' : '等待采集', 'mention'],
    ['首位推荐率', ratio(first, questions), '%', questions ? first+' / '+questions+' 个问题曾居首' : '等待采集', 'first'],
    ['口碑健康度', valueOf('health'), '分', hits ? hits+' 条提及 · 规则估计' : '暂无提及', 'health']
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
  const source = seedSample.value
    ? `样本 ${sample.value} 条，其中真实调用 ${realSample.value} 条、演示样本 ${seedSample.value} 条（演示样本不调用引擎，只用于跑通聚合链路）`
    : `样本 ${sample.value} 条，全部来自真实调用`
  const comparison = overview.value?.hasComparison ? '环比为与上一等长周期的对比。' : '尚无上一周期数据，暂不显示环比。'
  return `本页指标由原始回答聚合得出：${source}。${comparison}`
})

const headingDesc = computed(() => `${coverage.value.questions || 0} 个问题 · ${sample.value} 条模型回答 · ${engineRows.value.length} 个引擎`
  + (seedSample.value ? `（演示 ${seedSample.value}）` : ''))

async function collect() {
  if (busy.value) return
  busy.value = true
  try {
    const result = await runCollect()
    if (result === 'need-key') openModal(EngineKeysModal)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="overview">
  <div class="observation">
    <PageHeading title="品牌总览" :desc="state.brand.name + ' · ' + headingDesc">
      <button class="explain" aria-controls="definitions" :aria-expanded="definitions" @click="definitions=!definitions">
        指标说明 <Icon :name="definitions?'up':'down'" :size="14"/>
      </button>
      <div class="period">
        <Icon name="calendar"/>
        <select class="select date-button" aria-label="统计周期" :value="state.date" @change="changeDate($event.target.value)">
        <option>近 7 天</option><option>近 30 天</option><option>近 90 天</option>
        </select>
        <Icon name="down"/>
      </div>
      <button class="button refresh" aria-label="刷新" title="刷新" @click="refreshAll"><Icon name="refresh"/></button>
      <button class="button primary" v-if="canOperate()" :disabled="busy" @click="collect"><Icon name="play"/>{{busy ? '正在采集…' : '立即采集'}}</button>
    </PageHeading>
  </div>
  <p v-if="!overview" class="table-sub">正在读取监测指标…</p>
  <template v-else>
    <section class="card definitions" id="definitions" v-if="definitions">
      <b>AI 可见性 {{ valueOf('visibility') }}{{valueOf('visibility')==='—'?'':' 分'}} {{ deltaOf('visibility') }}　·　前三推荐率 {{ valueOf('top3') }}{{valueOf('top3')==='—'?'':'%'}} {{ deltaOf('top3') }}</b>
      <p>回答提及率逐条统计。问题提及率、首位和前三推荐率按问题去重，同一问题在周期内命中一次即计入。可见性按问题提及率 60% 与前三推荐率 40% 加权。</p>
      <p>{{ note }}</p>
    </section>
    <section class="geo-stats">
      <article v-for="[label,num,unit,caption,key] in stats" :key="key" class="card geo-stat" :data-metric="key">
        <div class="stat-label">{{label}}<Icon :name="metricIcons[key]"/></div>
        <strong>{{num}}<small v-if="num!=='—'">{{unit}}</small></strong>
        <div class="stat-caption">{{caption}} <span v-if="deltaOf(key)">环比 {{deltaOf(key)}}</span></div>
      </article>
    </section>
    <div class="data-pair charts">
      <DetectionTrend :points="overview.trendPoints || []"/>
      <EngineScores :engines="engineRows"/>
    </div>

  </template>
  <div class="agent-brief" v-if="coverage.answers && routeAllowed('agent')">
    <div><h2>{{ agentName }}</h2><p>查看哪些问题遗漏了{{state.brand.name}}，对比竞品在原始回答中获得推荐的原因。</p></div>
    <RouterLink class="button" :to="{ name: 'agent', query: { preset: 'gaps' } }">分析推荐缺口 <Icon name="arrow"/></RouterLink>
  </div>
  <ExperimentSpotlight v-if="routeAllowed('strategy')" ref="spotlight"/>
  <div v-if="overview" class="data-pair secondary">
      <article class="card">
        <div class="card-header">
          <div>
            <h2 class="card-title">品牌声量</h2>
            <p class="card-subtitle">同一批回答中本品牌及所选竞品的表现</p>
          </div>
          <button v-if="canOperate()" class="button small" type="button"
                  @click="openModal(AddCompetitorModal)"><Icon name="plus" />添加竞品</button>
        </div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>排名与品牌</th><th>声量份额</th><th>提及次数</th><th>采集状态</th></tr></thead>
            <tbody>
              <tr v-for="row in competitorRows" :key="row.rank">
                <td>
                  <span class="rank-number" :class="{ top: row.rank <= 3 }">{{ row.rank }}</span>
                  <span class="table-title">{{ row.name }}</span>
                  <span v-if="row.self" class="recommend-tag">本品</span>
                </td>
                <td><strong>{{ row.visibility }}%</strong></td>
                <td>{{ row.mention }}</td>
                <td>{{ row.hasData ? '已出现' : '未出现' }}</td>
              </tr>
              <tr v-if="!competitorRows.length"><td colspan="4" class="table-sub">尚未采集数据</td></tr>
            </tbody>
          </table>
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
<style scoped>
.overview{--gap:18px;display:grid;grid-template-columns:minmax(0,1fr);gap:var(--gap)}
.observation :deep(.page-heading){margin-bottom:2px}
.observation .explain{margin-right:8px}
.observation .refresh{padding:7px;width:36px}
.period{position:relative}
.period .date-button{appearance:none;height:36px;min-height:36px;background:var(--surface);padding:6px 30px 6px 35px;color:var(--ink);box-shadow:var(--shadow)}
.period .icon{position:absolute;left:11px;top:10px;width:16px;height:16px;color:var(--muted);pointer-events:none}
.period .icon:last-child{right:9px;left:auto}
.definitions{font-size:13px;color:var(--muted);line-height:1.7;padding:14px 18px}
.definitions b{color:var(--ink)}
.definitions p{margin:4px 0}
.geo-stats{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:1px;background:var(--line);border:1px solid var(--line);border-radius:var(--radius);overflow:hidden}
.geo-stats .geo-stat{border:none;box-shadow:none;border-radius:0}
.geo-stat{padding:1.35rem 1.45rem}
.geo-stat[data-metric="answer"] strong{color:var(--ink)}
.agent-brief{display:flex;justify-content:space-between;align-items:center;gap:15px;flex-wrap:wrap;padding:19px 24px;background:var(--surface-soft);color:var(--ink);border-radius:var(--radius)}
.agent-brief h2{font-size:21px;margin:0;letter-spacing:-.025em}
.agent-brief p{margin:4px 0 0;color:var(--muted);font-size:.87rem;line-height:1.6}
.agent-brief a{color:var(--ink);text-decoration:none}
.stat-label{display:flex;justify-content:space-between;align-items:center;font-size:13px;color:var(--muted);font-weight:500}
.stat-label .icon{width:17px;height:17px;color:var(--subtle)}
.geo-stat strong{display:block;font:650 clamp(28px,2.15vw,38px)/1.26 var(--numbers);letter-spacing:-.035em;margin:9px 0 5px}
.geo-stat small{font-size:.68em;letter-spacing:0;margin-left:2px;font-weight:600}
.geo-stat[data-metric="health"] small{font:500 14px var(--font);margin-left:5px}
.stat-caption{font-size:12px;color:var(--muted);line-height:1.55}
.stat-caption span{display:inline-block;margin-left:5px}
.data-pair{display:grid;grid-template-columns:minmax(0,1.35fr) minmax(358px,1fr);gap:var(--gap)}
.data-pair :deep(.card-header){align-items:center}
.data-pair .table-wrap{margin-top:17px}
.data-pair td,.data-pair th{padding:13px 12px}
.data-pair td:first-child,.data-pair th:first-child{padding-left:21px}
.data-pair .rank-number{background:none;color:var(--muted);font:500 13px var(--numbers);justify-content:flex-start;margin-right:3px;width:18px}
.recommend-tag{font-size:11px;background:var(--primary-soft);color:var(--ink);margin-left:5px;padding:2px 5px}
.share{display:grid;grid-template-columns:76px minmax(0,1fr) 60px 55px;gap:9px;align-items:center;min-height:44px;font-size:13px}
.share div{height:7px;background:var(--primary-soft);border-radius:6px;overflow:hidden}
.share i{background:var(--accent);height:100%;display:block;border-radius:inherit}
.share span+div+span,.share b{text-align:right}
.share span+div+span{color:var(--muted);font-size:12px}
.sources .table-sub{margin:20px}
@media (max-height:800px) and (min-width:976px){
 .overview{--gap:15px}
 .geo-stat{padding:15px 18px}
 .geo-stat strong{margin:6px 0 4px}
}
@media(max-width:1150px){
 .overview{--gap:14px}
 .geo-stat{padding:16px}
 .data-pair{grid-template-columns:minmax(0,1.14fr) minmax(330px,1fr)}
 .data-pair .table-wrap :is(th,td){padding:12px 8px}
}
@media(max-width:975px){
 .data-pair{grid-template-columns:minmax(0,1fr)}
 .charts{order:1}
 .secondary{order:2}
 .geo-stats{grid-template-columns:repeat(2,minmax(0,1fr))}
 .geo-stat{padding:15px 18px}
}
@media(max-width:720px){
 .overview{--gap:12px}
 .observation :deep(.page-actions){justify-content:flex-start;width:100%;gap:8px}
 .observation :deep(.page-heading){align-items:flex-start;flex-direction:column;gap:12px}
 .observation .explain{order:2;margin:0 0 0 auto}
 .geo-stat{padding:14px}
 .stat-caption{font-size:11px}
 .geo-stat strong{font-size:26px;margin:6px 0 3px}
 .share{grid-template-columns:60px minmax(0,1fr) 48px 46px;gap:7px}
}
@media(max-width:460px){
 .stat-label .icon{width:15px;height:15px}
 .period .date-button{padding-left:29px;padding-right:23px}
 .period .icon{left:8px}.period .icon:last-child{right:5px}
 .observation .explain{font-size:11px}
 .observation :deep(.page-actions){gap:6px}
 .data-pair .table-wrap :is(th,td){padding:11px 8px;font-size:12px;white-space:nowrap}
 .data-pair .table-wrap :is(th,td):first-child{padding-left:13px}
}
@media(max-width:375px){
 .geo-stat{padding:12px 10px}
 .observation .button.primary>.icon,.observation .explain .icon{display:none}
}
</style>
