<script setup>
import { useRouter } from 'vue-router'
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { DropdownMenuRoot, DropdownMenuTrigger, DropdownMenuPortal, DropdownMenuContent, DropdownMenuItem } from 'reka-ui'
import { canOperate, collectResponses, runCollect, state } from '@/store'
import { openModal } from '@/ui'
import { classifyDomainType } from '@/lib/algorithms'
import { displayTime } from '@/lib/format'
import Tabs from '@/components/Tabs.vue'
import Icon from '@/components/Icon.vue'
import MonitorConfigModal from '@/components/modals/MonitorConfigModal.vue'
import EngineKeysModal from '@/components/modals/EngineKeysModal.vue'
import ResponsesModal from '@/components/modals/ResponsesModal.vue'
import ResponseDetailModal from '@/components/modals/ResponseDetailModal.vue'

const router = useRouter()
const reports = ['排名监测', '口碑监测', '引用分析', '竞品监测', '过程存证']
const reportTab = computed({
  get: () => state.monitorTab === '引用源分析' ? '引用分析' : state.monitorTab,
  set: value => { state.monitorTab = value === '引用分析' ? '引用源分析' : value }
})
const desktop = ref(false)
const viewport = window.matchMedia('(min-width: 1280px)')
function syncTools() {
  desktop.value = viewport.matches && !!document.getElementById('page-tools')
}
onMounted(() => {
  syncTools()
  viewport.addEventListener('change', syncTools)
})
onUnmounted(() => viewport.removeEventListener('change', syncTools))
const query = ref('')
const busyId = ref(null)

const questions = computed(() => {
  const q = query.value.trim().toLowerCase()
  return state.questions.filter(item => !q || item.text.toLowerCase().includes(q) || String(item.category || '').toLowerCase().includes(q) || ('q' + item.id).includes(q.replace(/^q-/, 'q')))
})

const sentiment = computed(() => state.overview?.sentiment?.score != null ? state.overview.sentiment : null)
const distribution = [
  { key: 'positive', name: '正面', weight: 1 },
  { key: 'neutral', name: '中性', weight: 0.6 },
  { key: 'negative', name: '负面', weight: 0 }
]

const citationRows = computed(() => {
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

const competitors = computed(() => state.overview?.competitors || [])
const responses = computed(() => state.responses.items || [])

function sampleLabel(question) {
  if (busyId.value === question.id) return '正在采集'
  if (question.pendingCollection) return '待采集'
  const real = Number(question.realSample) || 0
  const seed = Number(question.seedSample) || 0
  if (real && seed) return '真实 ' + real + ' · 演示 ' + seed
  return real ? '已有真实回答' : seed ? '演示回答' : '已采集'
}

async function openResponses(questionId) {
  const items = await collectResponses(questionId)
  openModal(ResponsesModal, { items })
}

async function collect(questionId, web = false) {
  if (busyId.value) return
  busyId.value = questionId
  try {
    const result = await runCollect(questionId, web)
    if (result === 'need-key') openModal(EngineKeysModal)
  } finally {
    busyId.value = null
  }
}
</script>

<template>
  <Teleport to="#page-tools" :disabled="!desktop" v-if="canOperate()">
    <div class="page-actions monitor-actions">
      <UiAction class="button" @click="openModal(EngineKeysModal)"><Icon name="key"/>引擎接入</UiAction>
      <UiAction class="button primary" @click="openModal(MonitorConfigModal)"><Icon name="settings"/>配置问题</UiAction>
    </div>
  </Teleport>

  <div class="monitoring-console">
    <Tabs class="report-tabs" label="监测视图" :items="reports" v-model="reportTab"/>
    <template v-if="state.monitorTab === '排名监测'">
      <div class="report-tools">
        <div class="search-input">
          <UiField v-model="query" class="input" type="text" inputmode="search" @keydown.esc="query=''"
                   placeholder="搜索问题文本或编号，如 Q1…" aria-label="搜索监测问题">
            <template #leading><Icon name="search" :size="16"/></template>
            <template v-if="query" #trailing>
              <UiAction variant="icon" class="clear-query" aria-label="清空搜索" @click="query=''"><Icon name="close"/></UiAction>
            </template>
          </UiField>
        </div>
        <span v-if="canOperate() && !state.demo" class="fee-note">
          <Icon name="info" :size="16"/>普通和联网采集均收费，执行前确认
        </span>
        <span v-else class="result-count" role="status">{{questions.length}} 个问题</span>
      </div>
      <p v-if="query.trim() && canOperate() && !state.demo" class="result-count" role="status">
        匹配 {{questions.length}} / {{state.questions.length}} 个问题
      </p>

      <section v-if="questions.length" class="monitor-list collect-list" :aria-label="'监测问题，共 ' + questions.length + ' 个'">
        <UiTable>
          <thead>
            <tr>
              <th>编号与类别</th><th>监测问题</th><th>平均排名</th><th>提及率</th>
              <th>前三推荐率</th><th>样本数</th><th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="q in questions" :key="q.id" class="question-row">
              <td>
                <div class="question-meta">
                  <span class="query-stamp">Q{{q.id}}</span>
                  <span v-if="q.category">{{q.category}}</span>
                </div>
              </td>
              <td class="question-copy">{{q.text}}</td>
              <td v-if="q.pendingCollection" class="pending" colspan="4">
                <span role="status">{{busyId === q.id ? '正在采集' : '待采集'}}</span>
              </td>
              <template v-else>
                <td data-stat="平均排名">{{q.avgRank > 0 ? '第 ' + q.avgRank + ' 名' : '—'}}</td>
                <td data-stat="提及率">{{q.mentionRate == null ? '—' : q.mentionRate + '%'}}</td>
                <td data-stat="前三推荐率">{{q.top3Rate == null ? '—' : q.top3Rate + '%'}}</td>
                <td data-stat="样本数">{{q.sampleSize}} 条<small v-if="q.seedSample || busyId===q.id">{{sampleLabel(q)}}</small></td>
              </template>
              <td>
                <div class="row-actions">
                  <DropdownMenuRoot v-if="q.realSample && canOperate()" :modal="false">
                    <DropdownMenuTrigger class="question-trigger">详情</DropdownMenuTrigger>
                    <DropdownMenuPortal>
                      <DropdownMenuContent class="pick-menu question-menu" align="end" :side-offset="4" :collision-padding="10">
                        <DropdownMenuItem @select="openResponses(q.id)"><Icon name="eye" :size="16"/>查看原始回答</DropdownMenuItem>
                        <DropdownMenuItem @select="router.push({name:'tasks',query:{question:q.id}})"><Icon name="circleCheck" :size="16"/>创建优化任务</DropdownMenuItem>
                      </DropdownMenuContent>
                    </DropdownMenuPortal>
                  </DropdownMenuRoot>
                  <UiAction v-else-if="!q.pendingCollection" class="question-trigger" @click="openResponses(q.id)">详情</UiAction>
                  <DropdownMenuRoot v-if="canOperate()" :modal="false">
                    <DropdownMenuTrigger class="question-trigger collect-menu-btn" :disabled="!!busyId">采集</DropdownMenuTrigger>
                    <DropdownMenuPortal>
                      <DropdownMenuContent class="pick-menu question-menu" align="end" :side-offset="4" :collision-padding="10">
                        <DropdownMenuItem @select="collect(q.id)"><Icon name="play" :size="16"/>普通采集</DropdownMenuItem>
                        <DropdownMenuItem @select="collect(q.id,true)"><Icon name="globe" :size="16"/>联网采集</DropdownMenuItem>
                      </DropdownMenuContent>
                    </DropdownMenuPortal>
                  </DropdownMenuRoot>
                  <span v-else-if="q.pendingCollection" class="table-sub">等待运营采集</span>
                </div>
              </td>
            </tr>
          </tbody>
        </UiTable>
      </section>
      <div v-else class="card empty-state">{{ query.trim() ? '没有匹配的问题，请换个关键词。' : '当前品牌暂无监测问题。' }}</div>
    </template>

    <section v-else class="card report-panel">
      <p v-if="state.monitorTab === '引用源分析'" class="report-info">
        {{ state.demo ? '样例' : '真实' }}模型标注 {{ state.citations.total || 0 }} 条 · 搜索候选 {{ state.citations.candidates || 0 }} 条 · 正文链接 {{ state.citations.textUrls || 0 }} 条
      </p>
      <p v-else-if="state.monitorTab === '口碑监测'" class="report-info">{{ state.demo ? '内置样例' : '仅对提及品牌的回答按关键词分类' }}</p>
      <p v-else-if="state.monitorTab === '过程存证'" class="report-info">{{ responses.length }} 条回答记录</p>

      <template v-if="state.monitorTab === '口碑监测'">
        <div v-if="sentiment" class="sentiment-report">
          <div class="score">
            <span>口碑健康度</span>
            <strong>{{ sentiment.score }}<small> 分</small></strong>
            <small>{{ sentiment.score >= 70 ? '健康' : '需关注' }}{{ sentiment.sampleSize ? ' · ' + sentiment.sampleSize + ' 条提及' : '' }}</small>
          </div>
          <div>
            <div class="balance" aria-hidden="true">
              <i v-for="d in distribution" :key="d.key" :class="d.key" :style="{flexGrow:sentiment[d.key]}" />
            </div>
            <ul class="distribution">
              <li v-for="d in distribution" :key="d.key">
                <span><i :class="d.key" />{{ d.name }}</span>
                <strong>{{ sentiment[d.key] }}%</strong>
                <small>每条计 {{ d.weight }} 分</small>
              </li>
            </ul>
          </div>
        </div>
        <p v-else class="empty-state">本期没有可用于口碑分析的品牌提及。</p>
        <p v-if="sentiment" class="form-help">
          健康度按情感分值加权，仅反映本期样本。{{ sentiment.negative ? '有负面提及，建议核对原始回答和引用来源。' : '' }}
        </p>
      </template>

      <template v-else-if="state.monitorTab === '引用源分析'">
        <div v-if="citationRows.length" class="table-wrap">
          <UiTable>
            <thead><tr><th>渠道类型</th><th>引用次数</th><th>引用占比</th></tr></thead>
            <tbody>
              <tr v-for="row in citationRows" :key="row.type">
                <td><strong>{{ row.type }}</strong></td>
                <td>{{ row.count }}</td>
                <td><span class="mini-progress"><i :style="{ width: row.share + '%' }" /></span>{{ row.share }}%</td>
              </tr>
            </tbody>
          </UiTable>
        </div>
        <p v-if="citationRows.length" class="form-help">按域名归类，仅统计模型明确标注的链接。</p>
        <p v-else class="empty-state">还没有引用记录。联网采集后，可在这里查看引用来源。</p>
      </template>

      <template v-else-if="state.monitorTab === '竞品监测'">
        <div class="table-wrap">
          <UiTable>
            <thead><tr><th>品牌</th><th>问题提及率</th><th>TOP3 推荐率</th><th>声量份额</th><th>被提及次数</th><th>采集状态</th></tr></thead>
            <tbody>
              <tr v-for="row in competitors" :key="row.rank">
                <td>
                  <span class="rank-number top">{{ row.rank }}</span>
                  <strong>{{ row.name }}</strong>
                  <span v-if="row.self" class="recommend-tag">本品</span>
                </td>
                <td>{{ row.questionRate == null ? '—' : row.questionRate + '%' }}</td><td>{{ row.top3 }}%</td>
                <td><strong>{{ row.visibility }}%</strong></td>
                <td>{{ row.mention }}</td>
                <td>{{ row.hasData ? '已出现' : '未出现' }}</td>
              </tr>
              <tr v-if="!competitors.length"><td colspan="6" class="table-sub">尚未采集数据</td></tr>
            </tbody>
          </UiTable>
        </div>
      </template>

      <template v-else>
        <ol v-if="responses.length" class="records">
          <li v-for="item in responses" :key="item.id">
            <UiAction type="button" class="record" @click="openModal(ResponseDetailModal, {item})">
              <span><strong>{{item.engine}}</strong><small>{{displayTime(item.collectedAt)}}</small></span>
              <span><strong>{{item.question}}</strong><small>{{item.answer?.slice(0,110) || item.error}}</small></span>
              <span :class="{warn:item.error}">{{ item.error ? '采集失败' : !item.mentioned ? '未提及' : item.rank ? '第 ' + item.rank + ' 位' : '已提及，未列位次' }}</span>
              <Icon name="chevron" />
            </UiAction>
          </li>
        </ol>
        <p v-else class="empty-state">还没有采集记录。</p>
      </template>
    </section>
  </div>

  <div v-if="state.demo" class="demo-note mt-16">
    <Icon name="info" />离线演示中的指标与回答均为内置样例，不代表真实采集结果。
  </div>
</template>

<style scoped src="./monitorMenus.css"></style>
<style scoped>
.monitor-actions { gap: 12px }
@media (min-width: 1280px) {
  .monitor-actions .material-action { height: 32px; --md-outlined-button-container-height: 32px; --md-filled-button-container-height: 32px }
  .monitoring-console { margin-top: -4px }
}
@media (max-width: 1279px) {
  .monitor-actions { margin-bottom: 14px; justify-content: flex-start }
}
.monitoring-console { min-width: 0; max-width: 1140px; margin-inline: auto; font-variant-numeric: tabular-nums }
.report-tabs {
  --md-secondary-tab-container-height: 44px;
  --md-secondary-tab-label-text-weight: 400;
  --md-secondary-tab-active-indicator-color: var(--primary);
  --md-divider-color: transparent;
  border-bottom: 0;
  box-shadow: inset 0 -1px color-mix(in srgb, var(--border) 50%, transparent);
  margin-bottom: 16px;
}
.report-tabs :deep(md-secondary-tab) { flex: none; min-width: 0; padding: 0; margin-right: 24px; white-space: nowrap }
.report-tabs :deep(md-secondary-tab:last-child) { margin-right: auto }
.report-tabs :deep(md-secondary-tab[active]) { --md-secondary-tab-label-text-weight: 600 }
.report-tools { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 16px; margin-bottom: 16px }
.report-tools .search-input {
  width: min(42%, 320px);
  min-width: 0;
  position: relative;
  border-radius: 999px;
  box-shadow: var(--monitor-shadow);
}
.report-tools .search-input .input {
  width: 100%;
  padding: 0;
  background: var(--glass-panel);
  border-radius: 999px;
  --md-outlined-text-field-container-shape: 18px;
  --md-outlined-text-field-outline-color: var(--glass-stroke);
  --md-outlined-text-field-input-text-placeholder-color: var(--muted);
  --md-outlined-text-field-top-space: 7px;
  --md-outlined-text-field-bottom-space: 7px;
}
.report-tools .search-input .input:focus-within { background: var(--monitor-pill) }
.fee-note, .result-count, .report-info { font-size: 13px; color: var(--muted) }
.fee-note { display: flex; align-items: center; gap: 6px }
.fee-note .icon { flex: none }
p.result-count { margin: -6px 0 14px }
.monitor-list { overflow: hidden }
.monitor-list table { table-layout: fixed; font-size: 14px }
.monitor-list th {
  background: color-mix(in srgb, var(--raised) 45%, transparent);
  padding: 14px 12px;
  border-bottom: 1px solid var(--glass-stroke);
  line-height: 16px;
  color: var(--muted);
  font-size: 12px;
  font-weight: 500;
}
.monitor-list td { padding: 16px 12px; line-height: 1.625; vertical-align: top; white-space: normal; overflow-wrap: anywhere }
.monitor-list tr:not(:last-child) td { border-bottom: 1px solid var(--monitor-hairline) }
.monitor-list .question-row:hover td { background: var(--glass-subtle) }
.monitor-list :is(td, th):first-child { padding-left: 16px; width: 160px }
.monitor-list :is(td, th):last-child { text-align: right; padding-right: 16px; width: 176px }
.monitor-list th:nth-child(3), .monitor-list th:nth-child(5) { width: 112px }
.monitor-list th:nth-child(4), .monitor-list th:nth-child(6) { width: 96px }
.monitor-list td[data-stat] { font-weight: 600; line-height: 20px }
.monitor-list td small { display: block; color: var(--muted); font-weight: 400; line-height: 1.55 }
.monitor-list .question-meta { flex-direction: column; align-items: flex-start; gap: 6px }
.monitor-list .question-meta span { max-width: 100%; padding-inline: 10px }
.monitor-list .query-stamp { color: var(--ink) }
.row-actions { display: flex; align-items: center; justify-content: end; gap: 8px }
.row-actions .collect-menu-btn { color: var(--primary); background: var(--glass-panel) }
.row-actions .collect-menu-btn:is(:hover, [data-state=open]) { background: var(--raised) }
.report-panel { padding: var(--panel-pad, 24px); overflow-wrap: anywhere }
.report-info { margin: 0 0 16px }
.sentiment-report { display: grid; grid-template-columns: 1fr 3fr; align-items: center; gap: 24px; padding: 22px 0; border-top: 1px solid var(--line) }
.score, .distribution li { display: grid; gap: 6px }
.score strong { font-size: 30px; line-height: 1.25; font-weight: 600 }
.sentiment-report small, .record small { color: var(--muted); font-size: 13px; font-weight: 400 }
.positive { background: var(--accent) }
.neutral { background: var(--border) }
.negative { background: var(--red) }
.balance { height: 8px; display: flex; border-radius: 999px; overflow: hidden }
.distribution, .records { padding: 0; margin: 0; list-style: none }
.distribution { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; margin-top: 16px; font-size: 13px }
.distribution strong { font-size: 18px }
.distribution i { display: inline-block; width: 8px; height: 8px; margin-right: 8px; border-radius: 50% }
.record {
  display: grid;
  grid-template-columns: minmax(136px, 18%) minmax(0, 1fr) auto 18px;
  gap: 18px;
  align-items: center;
  padding: 16px 0;
  text-align: left;
  width: 100%;
  font-size: 14px;
  background: transparent;
  border: 0;
  border-top: 1px solid var(--line);
  color: var(--ink);
  cursor: pointer;
}
.record span { min-width: 0; overflow-wrap: anywhere }
.record small { display: block; margin-top: 6px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis }
.record:hover { background: var(--surface-soft) }
.record .icon { color: var(--muted) }
.record .warn { color: var(--red) }
@container work (min-width: 851px) and (max-width: 965px) {
  .monitor-list :is(td, th):first-child { width: 14% }
  .monitor-list th:nth-child(3), .monitor-list th:nth-child(5) { width: 96px }
  .monitor-list th:nth-child(4), .monitor-list th:nth-child(6) { width: 80px }
}
@container work (max-width: 850px) {
  .monitor-list table, .monitor-list tbody { display: block }
  .monitor-list thead { display: none }
  .monitor-list .question-row {
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    gap: 12px 6px;
    padding: 16px;
  }
  .monitor-list .question-row + .question-row { border-top: 1px solid var(--monitor-hairline) }
  .monitor-list .question-row td:nth-child(n) { min-width: 0; width: auto; border: 0; padding: 0 }
  .monitor-list .question-meta { flex-flow: row wrap; align-items: center }
  .question-row td:first-child, .question-copy { grid-column: 1/-1 }
  .question-row td[data-stat]::before { content: attr(data-stat); display: block; color: var(--muted); font-size: 12px; font-weight: 400 }
  .question-row td.pending { grid-column: 1/3; align-self: center }
  .question-row td:last-child { grid-column: 1/-1 }
  .question-row td.pending + td:last-child { grid-column: 3/-1 }
  .report-tools .search-input { width: 100% }
  .report-tools { gap: 10px }
  .report-tabs :deep(md-secondary-tab) { margin-right: 18px }
  .sentiment-report { grid-template-columns: minmax(0, 1fr); gap: 16px }
  .record { grid-template-columns: minmax(0, 1fr) auto 16px; gap: 8px }
  .record span:nth-child(2) { grid-column: 1/-1; grid-row: 2 }
}
@container work (max-width: 590px) {
  .report-tabs :deep(md-secondary-tab) { flex: 1 0 auto; margin-right: 0; padding-inline: 5px; --md-secondary-tab-label-text-size: 12px }
  .report-tabs :deep(md-secondary-tab:first-child) { padding-left: 0 }
  .fee-note { align-items: flex-start; font-size: 12px }
  .fee-note .icon { margin-top: 2px }
  .row-actions .question-trigger { flex: 1 }
  .distribution small { font-size: 12px }
}
@container work (max-width: 330px) {
  .report-tabs :deep(md-secondary-tab) { padding-inline: 2px }
  .monitor-list .question-row { grid-template-columns: repeat(2, minmax(0, 1fr)) }
  .question-row td.pending { grid-column: 1 }
  .question-row td.pending + td:last-child { grid-column: 2 }
  .distribution { grid-template-columns: minmax(0, 1fr) }
  .distribution li { grid-template-columns: 1fr 1fr auto; align-items: center }
}
@media (max-width: 900px) {
  .monitoring-console :is(.material-action, .ui-action) { min-height: 44px; min-width: 44px }
  .report-tools .search-input .input {
    --md-outlined-text-field-container-shape: 22px;
    --md-outlined-text-field-top-space: 11px;
    --md-outlined-text-field-bottom-space: 11px;
  }
}
</style>
