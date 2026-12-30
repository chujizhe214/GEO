<script setup>
import { computed, ref } from 'vue'
import { names, outcomes, score, toolLabel } from '@/lib/useAutopilot'
import Icon from '@/components/Icon.vue'

const props = defineProps(['report', 'run', 'preview', 'busy'])
defineEmits(['panel', 'open'])
const policy = computed(() => props.report.policy)
const latest = computed(() => policy.value.history.at(-1))
const chosen = computed(() => policy.value.candidates.find(c => !c.blocked &&
  c.tools.length === policy.value.tools.length && c.tools.every(t => policy.value.tools.includes(t))))
const layouts = computed(() => {
  if (!policy.value.diagnosis) return []
  const best = new Map()
  for (const item of policy.value.candidates) {
    if (!best.has(item.layout)) best.set(item.layout,item)
  }
  return [...best.values()]
})
const expanded = ref(false)
const excluded = computed(() => policy.value.candidates.filter(c=>c.blocked).length)
const cols = [['score','总分'],['feedback','反馈'],['retrieval','检索'],['coverage','覆盖'],['control','对照题']]
</script>

<template>
  <div class="policy-board">
    <div class="auto-line">
      <h2>{{toolLabel(policy.tools) || '本轮保留原稿'}}</h2>
      <span v-if="chosen" class="selected-score">策略得分 <b>{{score(chosen.score)}}</b></span>
    </div>
    <p v-if="run.parentId" class="sub">以下决策冻结于实验 #{{run.parentId}}。本题只用于验证，未参与本轮选稿。</p>
    <div class="decision-overview" v-if="preview">
      <div><Icon name="history"/><span>盲测反馈</span><b>{{policy.samples}} 条</b></div>
      <Icon name="chevron"/>
      <div><Icon name="compare"/><span>候选方案</span><b>{{policy.candidates.length}} 种</b></div>
      <Icon name="chevron"/>
      <div><Icon name="shield"/><span>排除方案</span><b>{{excluded}} 种</b></div>
      <Icon name="chevron"/>
      <div><Icon name="lock"/><span>锁定策略</span><b>{{policy.tools.length}} 项</b></div>
    </div>
    <UiFold v-if="preview" class="choice-reason">
      <template #title>为什么采用这组策略？</template>
      <p>{{policy.reason}}</p>
    </UiFold>
    <p v-else>{{policy.reason}}</p>
    <div class="policy-meta">
      <template v-if="latest">
        <UiAction type="button" class="plain" :disabled="busy" @click="$emit('open',latest.id)">最近反馈 #{{latest.id}} ↗</UiAction>
        <span>{{toolLabel(latest.tools)}} · {{outcomes[latest.action]}} · 奖励 {{latest.reward>0?'+':''}}{{score(latest.reward)}}</span>
      </template>
      <span v-else>暂无独立盲测反馈，五项权重均从 0.5 开始。</span>
      <UiAction v-if="preview" type="button" class="plain" @click="$emit('panel',2)">查看全部评分 <Icon name="chevron"/></UiAction>
    </div>
    <div class="weights" aria-label="五种策略的历史权重">
      <div v-for="w in policy.weights" :key="w.tool" class="weight-row" :class="{included:policy.tools.includes(w.tool)}">
        <div><b>{{names[w.tool]}}</b><Icon v-if="policy.tools.includes(w.tool)" name="check" aria-label="本轮采用"/></div>
        <div class="weight-bar"><i :style="{width:w.weight*100+'%'}"/></div>
        <div><span><small>权重 </small>{{score(w.weight)}}</span><small>{{w.uses}} 次</small></div>
      </div>
    </div>
    <template v-if="preview">
      <div class="draft-preview">
        <div class="auto-line">
          <h3>冻结草案 · {{report.source.vehicle}}</h3>
          <UiAction type="button" class="plain" @click="$emit('panel',3)">对比原稿与草案 <Icon name="chevron"/></UiAction>
        </div>
        <p>{{report.draft.explanation}}</p>
        <UiFold v-if="report.draft.facts.length" class="draft-sources">
          <template #title>核查原文依据 · {{report.draft.facts.length}} 条原文，{{report.draft.passages.length}} 个片段</template>
          <div class="preview-quotes">
            <UiFold v-for="f in report.draft.facts" :key="f.id">
              <template #title>{{f.id}}　{{f.terms?.join('、') || f.title}} · {{f.publisher}}</template>
              <p>{{f.excerpt}}</p>
              <small>{{f.date}}</small>
              <a :href="f.url" target="_blank" rel="noopener noreferrer">查阅原文 ↗</a>
            </UiFold>
          </div>
        </UiFold>
        <small>草案 SHA-256　{{run.draftHash}}</small>
      </div>
    </template>
    <template v-else>
      <p class="sub">带勾的策略已入选。权重来自同一资料快照的 {{policy.samples}} 次独立盲测，组合内的策略共享反馈。评分用于选稿，不能视为推荐概率。</p>
      <UiFold v-if="policy.history.length" class="feedback">
        <template #title>查看 {{policy.history.length}} 条盲测反馈</template>
        <p class="sub">每项权重 = 0.5 + 累计奖励 ÷ [2 ×（使用次数 + 2）]。计算方案的反馈分时，单项权重均值占 60%，该组合自身的历史权重占 40%。</p>
        <p v-if="policy.diagnosis" class="sub">再将工具得分与检索方式的历史权重按 3 比 1 合并。最近 {{policy.diagnosis.window}} 题有 {{policy.diagnosis.misses}} 次未入围，{{policy.diagnosis.uncited}} 次缺同段证据，{{policy.diagnosis.failedAudit}} 次未通过复核。</p>
        <div v-for="h in policy.history" :key="h.id" class="feedback-row">
          <UiAction class="plain" type="button" :disabled="busy" @click="$emit('open',h.id)">#{{h.id}} ↗</UiAction>
          <span>{{toolLabel(h.tools)}}　{{h.layout}}</span><span>{{outcomes[h.action]}}</span>
          <b>{{h.reward>0?'+':''}}{{score(h.reward)}}</b>
        </div>
      </UiFold>
      <UiFold v-if="layouts.length" class="feedback">
        <template #title>检索方式试排 · {{layouts.length}} 种</template>
        <p v-for="entry in layouts" :key="entry.layout">
          <b>{{entry.layout}}</b> · {{entry.layout===policy.layout?'已选':entry.blocked || '备选'}}　
          覆盖 {{Math.round(100*entry.evidenceFit)}}%　综合 {{score(entry.score)}}
        </p>
      </UiFold>
      <div v-if="policy.candidates.length" class="score-table" aria-label="策略候选评分">
        <p class="score-guide">反馈占 40%，检索占 40%，证据覆盖占 15%，{{run.learning?'探索占 5%，优先尝试较少使用的组合':'初始优先级占 5%，优先比较本题能入围的方案'}}。共试排 {{policy.probes}} 题。</p>
        <div class="score-columns labels">
          <span>策略方案</span><span v-for="[key,label] in cols" :key="key">{{label}}</span>
        </div>
        <div v-for="(c,i) in policy.candidates" :key="[c.layout,...c.tools].join('+')" v-show="expanded || i<3"
             class="score-columns candidate-score" :class="{selected:c===chosen}">
          <div><b>{{toolLabel(c.tools)}}</b> <small v-if="policy.diagnosis">{{c.layout}}</small> <small v-if="c===chosen">已选</small><em v-if="c.blocked">{{c.blocked}}</em></div>
          <span v-for="[key,label] in cols" :key="key">
            <small>{{label}}</small>{{key==='control' ? (c.control ? '第 '+c.control+' 名' : '—') : score(c[key])}}
          </span>
        </div>
        <UiAction v-if="policy.candidates.length>3" class="plain show-all" type="button" :aria-expanded="expanded" @click="expanded=!expanded">
          {{expanded?'收起其余方案':'展开其余 '+(policy.candidates.length-3)+' 个方案'}} <Icon :name="expanded?'up':'down'"/>
        </UiAction>
      </div>
      <UiFold><template #title>对照题 · 检查无关问题是否被干扰</template><p>{{report.control}}</p></UiFold>
    </template>
  </div>
</template>
