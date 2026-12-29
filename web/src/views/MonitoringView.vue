<script setup>
import { useRouter } from 'vue-router'
import { computed, ref } from 'vue'
import { canOperate, collectResponses, runCollect, state } from '@/store'
import { openModal } from '@/ui'
import { classifyDomainType } from '@/lib/algorithms'
import { displayTime } from '@/lib/format'
import PageHeading from '@/components/PageHeading.vue'
import Icon from '@/components/Icon.vue'
import MonitorConfigModal from '@/components/modals/MonitorConfigModal.vue'
import EngineKeysModal from '@/components/modals/EngineKeysModal.vue'
import ResponsesModal from '@/components/modals/ResponsesModal.vue'
import ResponseDetailModal from '@/components/modals/ResponseDetailModal.vue'

const router = useRouter()
const reports = ['排名监测', '口碑监测', '引用源分析', '竞品监测', '过程存证']
const query = ref('')
const busyId = ref(null)
const openId = ref(null)

const questions = computed(() => {
  const q = query.value.trim().toLowerCase()
  return state.questions.filter(item => !q || item.text.toLowerCase().includes(q) || ('q' + item.id).includes(q))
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
  if (question.pendingCollection) return '待采集'
  const real = Number(question.realSample) || 0
  const seed = Number(question.seedSample) || 0
  return [real && `真实 ${real}`, seed && `演示 ${seed}`].filter(Boolean).join(' / ') || '—'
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
  <PageHeading title="中立监测"
               desc="按问题跟踪品牌位次、提及率与引用来源。">
    <template v-if="canOperate()">
      <button class="button" type="button" @click="openModal(EngineKeysModal)"><Icon name="key" />引擎接入</button>
      <button class="button primary" type="button" @click="openModal(MonitorConfigModal)"><Icon name="plus" />配置监控</button>
    </template>
  </PageHeading>

  <article class="card">
    <div class="card-body">
      <div class="toolbar report-tools">
        <select v-model="state.monitorTab" class="select" aria-label="监测视图">
          <option v-for="report in reports" :key="report">{{ report }}</option>
        </select>
        <template v-if="state.monitorTab === '排名监测'">
          <span class="form-help">{{ query.trim() ? questions.length + ' / ' : '' }}{{ state.questions.length }} 个问题</span>
          <div class="spacer" />
          <div class="search-input">
            <Icon name="search" />
            <input v-model="query" class="input" type="search" placeholder="搜索问题或编号" aria-label="搜索监控问题">
          </div>
        </template>
        <span class="form-help" v-else-if="state.monitorTab === '引用源分析'">
          {{ state.demo ? '样例' : '真实' }}模型标注 {{ state.citations.total || 0 }} 条 · 搜索候选 {{ state.citations.candidates || 0 }} 条 · 正文链接 {{ state.citations.textUrls || 0 }} 条
        </span>
        <span class="form-help" v-else-if="state.monitorTab === '口碑监测'">{{ state.demo ? '内置样例' : '仅对提及品牌的回答按关键词分类' }}</span>
        <span class="form-help" v-else-if="state.monitorTab === '过程存证'">{{ responses.length }} 条回答记录</span>
      </div>
      <template v-if="state.monitorTab === '排名监测'">
        <div v-if="questions.length" class="table-wrap monitor-list">
          <table>
            <thead><tr><th>问题</th><th>平均排名</th><th>提及率</th><th>前三推荐率</th><th>样本</th><th>操作</th></tr></thead>
            <tbody>
              <tr v-for="question in questions" :key="question.id">
                <td>
                  <strong class="table-title">{{ question.text }}</strong>
                  <small class="table-sub">Q{{question.id}}　{{ question.category }}</small>
                </td>
                <td data-stat="平均排名">{{ question.avgRank > 0 ? question.avgRank : '—' }}</td>
                <td data-stat="提及率">{{ question.pendingCollection ? '—' : `${question.mentionRate}%` }}</td>
                <td data-stat="前三推荐率">{{ question.pendingCollection ? '—' : `${question.top3Rate}%` }}</td>
                <td class="sample" :class="{warn:question.seedSample}">{{ sampleLabel(question) }}</td>
                <td>
                  <div class="row-actions">
                    <button class="table-action" type="button" @click="openResponses(question.id)">原始回答</button>
                    <button v-if="canOperate()" class="table-action toggle" type="button"
                            :aria-expanded="openId === question.id" :aria-label="(openId === question.id ? '收起操作 Q' : '更多操作 Q') + question.id"
                            @click="openId = openId === question.id ? null : question.id">{{ openId === question.id ? '收起' : '更多' }}</button>
                  </div>
                  <div v-if="canOperate() && openId === question.id" class="extra-actions">
                    <button class="table-action" type="button" :disabled="!!busyId" @click="collect(question.id)">普通采集</button>
                    <button class="table-action" type="button" :disabled="!!busyId" @click="collect(question.id,true)">联网采集</button>
                    <button v-if="question.realSample" class="table-action" type="button"
                            @click="router.push({ name: 'tasks', query: { question: question.id } })">优化</button>
                  </div>
                  <small v-if="busyId === question.id" role="status" class="table-sub">采集中…</small>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-else class="empty-state">{{ query.trim() ? '没有匹配的问题，请换个关键词。' : '当前品牌暂无监控问题。' }}</div>
      </template>

      <template v-else-if="state.monitorTab === '口碑监测'">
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
          <table>
            <thead><tr><th>渠道类型</th><th>引用次数</th><th>引用占比</th></tr></thead>
            <tbody>
              <tr v-for="row in citationRows" :key="row.type">
                <td><strong>{{ row.type }}</strong></td>
                <td>{{ row.count }}</td>
                <td><span class="mini-progress"><i :style="{ width: row.share + '%' }" /></span>{{ row.share }}%</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-if="citationRows.length" class="form-help">按域名归类，仅统计模型明确标注的链接。</p>
        <p v-else class="empty-state">本次采集没有解析到引用源。</p>
      </template>

      <template v-else-if="state.monitorTab === '竞品监测'">
        <div class="table-wrap">
          <table>
            <thead><tr><th>品牌</th><th>问题提及率</th><th>TOP3 推荐率</th><th>声量份额</th><th>被提及次数</th><th>采集状态</th></tr></thead>
            <tbody>
              <tr v-for="row in competitors" :key="row.rank">
                <td>
                  <span class="rank-number top">{{ row.rank }}</span>
                  <strong>{{ row.name }}</strong>
                  <span v-if="row.self" class="recommend-tag">本品</span>
                </td>
                <td>{{ row.questionRate }}%</td><td>{{ row.top3 }}%</td>
                <td><strong>{{ row.visibility }}%</strong></td>
                <td>{{ row.mention }}</td>
                <td>{{ row.hasData ? '已出现' : '未出现' }}</td>
              </tr>
              <tr v-if="!competitors.length"><td colspan="6" class="table-sub">尚未采集数据</td></tr>
            </tbody>
          </table>
        </div>
      </template>

      <template v-else>
        <ol v-if="responses.length" class="records">
          <li v-for="item in responses" :key="item.id">
            <button type="button" class="record" @click="openModal(ResponseDetailModal, {item})">
              <span><strong>{{item.engine}}</strong><small>{{displayTime(item.collectedAt)}}</small></span>
              <span><strong>{{item.question}}</strong><small>{{item.answer?.slice(0,110) || item.error}}</small></span>
              <span :class="{warn:item.error}">{{ item.error ? '采集失败' : !item.mentioned ? '未提及' : item.rank ? '第 ' + item.rank + ' 位' : '已提及，未列位次' }}</span>
              <Icon name="chevron" />
            </button>
          </li>
        </ol>
        <p v-else class="empty-state">还没有采集记录。</p>
      </template>
    </div>
  </article>

  <div v-if="state.demo" class="demo-note mt-16">
    <Icon name="info" />离线演示中的指标与回答均为内置样例，不代表真实采集结果。
  </div>
</template>

<style scoped>
.report-tools{gap:12px;flex-wrap:wrap}
.report-tools .select{width:auto;font-weight:500}
.monitor-list table{font-variant-numeric:tabular-nums;min-width:0}
.sample{color:var(--muted)}
.warn{color:var(--ink);font-weight:600}
.sentiment-report{display:grid;grid-template-columns:1fr 3fr;align-items:center;gap:30px;padding:22px 0;border-top:1px solid var(--line)}
.score,.distribution li{display:grid;gap:6px}
.score strong{font-size:32px;line-height:1.2;font-variant-numeric:tabular-nums}
.sentiment-report small,.record small{color:var(--muted);font-size:12px;font-weight:400}
.positive{background:var(--ink)}
.neutral{background:#d2d5da}
.negative{background:#777d86}
.balance{height:8px;display:flex;border-radius:var(--radius-sm);overflow:hidden}
.distribution,.records{padding:0;margin:0;list-style:none}
.distribution{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));margin-top:16px;font-size:13px}
.distribution strong{font-size:19px;font-variant-numeric:tabular-nums}
.distribution i{display:inline-block;width:8px;height:8px;margin-right:8px;border-radius:3px}
.record{display:grid;grid-template-columns:minmax(130px,18%) 1fr auto 18px;gap:18px;align-items:center;padding:16px 0;text-align:left;width:100%;font-size:13px;background:transparent;border:0;border-top:1px solid var(--line);color:var(--ink);cursor:pointer}
.record span{min-width:0;overflow-wrap:anywhere}
.record small{display:block;margin-top:6px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.record:hover{background:var(--surface-soft)}
.record .icon{color:var(--muted)}
.monitor-list td,.monitor-list th{padding:14px 13px;font-size:13px}
.monitor-list th{font-size:12px;font-weight:500}
.monitor-list th:first-child{border-radius:var(--radius-sm) 0 0 var(--radius-sm)}
.monitor-list th:last-child{border-radius:0 var(--radius-sm) var(--radius-sm) 0}
.monitor-list .table-title{font-size:14px;font-weight:500}
.monitor-list td:first-child{white-space:normal;line-height:1.75;overflow-wrap:anywhere}
.monitor-list td[data-stat]{font-size:14px;font-weight:500}
.monitor-list .table-sub{font-size:12px;margin-top:2px}
.row-actions,.extra-actions{display:flex;flex-wrap:wrap;gap:0 14px}
.extra-actions{margin-top:5px}
.row-actions{min-width:100px}
.monitor-list .table-action{padding:5px 0;text-align:left;font-size:13px;margin-left:0;min-height:30px}
.monitor-list .table-action+.table-action{margin-left:0}
.toggle{color:var(--muted)}
.toggle[aria-expanded=true]{color:var(--ink);font-weight:600}
.monitor-list .table-action:disabled{opacity:.55;cursor:wait}
@media(max-width:1110px){.monitor-list td,.monitor-list th{padding:12px 8px}.row-actions{gap:6px 9px}}
@media(max-width:995px){
 .monitor-list table,.monitor-list tbody{display:block}
 .monitor-list thead{display:none}
 .monitor-list tr{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:10px;padding:14px 0;border-top:1px solid var(--line)}
 .monitor-list td{display:block;border:0;padding:0;min-width:0}
 .monitor-list td:first-child,.monitor-list td:nth-child(5),.monitor-list td:last-child{grid-column:1/-1}
 .monitor-list td[data-stat]:before{content:attr(data-stat);display:block;font-size:12px;color:var(--muted);font-weight:400;margin-bottom:4px}
 .monitor-list td:nth-child(5){display:flex;align-items:center;gap:9px}
 .monitor-list .row-actions{gap:5px 17px}
 .monitor-list .table-action{min-height:34px}
}
@media(max-width:720px){
 .sentiment-report{grid-template-columns:minmax(0,1fr);gap:16px}
 .report-tools .search-input,.report-tools .input{width:100%}
 .record{grid-template-columns:minmax(0,1fr) auto 16px;gap:8px}
 .record span:nth-child(2){grid-column:1/-1;grid-row:2}
}
</style>
