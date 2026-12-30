<script setup>
import { computed, ref } from 'vue'
import { state } from '@/store'
import { outcomes, score, toolLabel } from '@/lib/useAutopilot'
import Icon from '@/components/Icon.vue'

const props = defineProps(['rounds', 'vehicle', 'current', 'busy'])
defineEmits(['open'])

// An older report should stop at that round, even after later runs have finished.
const rows = computed(() => props.rounds
  .filter(r => !props.current || r.roundNo <= props.current.roundNo)
  .sort((a,b) => b.roundNo - a.roundNo))
const groups = computed(() => [false,true].map(retained => ({
  label:retained ? '保留原稿增补' : '替换原稿',
  items:rows.value.filter(r => !!r.retained === retained)
})).filter(g => g.items.length))
const count = (key, items=rows.value) => items.filter(r => r[key]).length + '/' + items.length
const mrr = (key, items=rows.value) => score(items.reduce((n,r) => n + (r[key] > 0 ? 1/r[key] : 0), 0) / items.length)
const metrics = computed(() => [
  ['brand', state.brand.name + '提及', count('brandBefore'), count('brandAfter')],
  ['brandRank', '品牌 MRR', mrr('brandRankBefore'), mrr('brandRankAfter')],
  ['vehicle', props.vehicle + ' 提及', count('before'), count('after')],
  ['rank', '产品 MRR', mrr('beforeRank'), mrr('afterRank')],
  ['supported', '产品与引用同段', count('supportedBefore'), count('supportedAfter')]
])
const rank = (mention, n) => n ? '第 ' + n + ' 位' : mention ? '未列位' : '未提及'
const symbols = { ACCEPT:'check', REVERT:'rollback', KEEP:'minus' }
const verdict = ref('')
const filtered = computed(() => rows.value.filter(r => !verdict.value || r.action===verdict.value))
const recent = computed(() => rows.value.slice(0,12).reverse())
</script>

<template>
  <section v-if="rows.length" class="rounds" aria-label="多轮学习盲测汇总">
    <div class="auto-line">
      <strong class="round-number">{{rows.length}} 轮独立盲测</strong>
      <small>同一资料快照 · 每题对比原稿与当轮草案</small>
    </div>
    <div v-if="!current" class="track-wrap">
      <div class="outcome-track" aria-label="最近轮次，点击查看原始回答">
        <UiAction v-for="r in recent" :key="r.id" :class="r.action" :disabled="busy"
            :aria-label="'回放第 '+r.roundNo+' 轮，'+outcomes[r.action]"
            :title="outcomes[r.action]+' · '+r.question" @click="$emit('open',r.id)">
          <span>{{r.roundNo}}</span><Icon :name="symbols[r.action]"/>
        </UiAction>
      </div>
      <div class="track-legend">
        <span><Icon name="check"/>保留</span><span><Icon name="minus"/>无增益</span><span><Icon name="rollback"/>回退</span>
      </div>
    </div>
    <div class="round-metrics">
      <div v-for="[key,label,before,after] in metrics" :key="key" class="round-metric" :data-metric="key">
        <small>{{label}}</small>
        <div><b class="before">{{before}}</b><span>→</span><b class="after">{{after}}</b></div>
      </div>
    </div>
    <p class="scope">明确列位 {{count('brandRankBefore')}} → {{count('brandRankAfter')}}　·　草案保留 {{rows.filter(r=>r.action==='ACCEPT').length}} 轮，回退 {{rows.filter(r=>r.action==='REVERT').length}} 轮。排除或对比也可能计为提及。</p>
    <template v-if="groups.length>1">
      <UiTable class="round-groups" aria-label="按检索方式分组对照">
        <thead><tr><th>检索方式</th><th>品牌提及</th><th>品牌 MRR</th><th>{{vehicle}} 提及</th><th>实验保留</th></tr></thead>
        <tbody>
          <tr v-for="{label,items} in groups" :key="label">
            <th scope="row">{{label}} <small>n={{items.length}}</small></th>
            <td data-label="品牌提及">{{count('brandBefore',items)}} → {{count('brandAfter',items)}}</td>
            <td data-label="品牌 MRR">{{mrr('brandRankBefore',items)}} → {{mrr('brandRankAfter',items)}}</td>
            <td :data-label="vehicle+' 提及'">{{count('before',items)}} → {{count('after',items)}}</td>
            <td data-label="实验保留">{{items.filter(r=>r.action==='ACCEPT').length}} 次</td>
          </tr>
        </tbody>
      </UiTable>
      <p class="scope">两组样本不同，不能跨组推断效果。编号位次不代表推荐，实验保留只计通过复核并获采纳的草案。</p>
    </template>
    <UiFold>
      <template #title>逐轮查看问题、策略和位次</template>
      <p class="scope">提及按回答计数，品牌依据实验冻结时的名称和别名统计。MRR 是编号位次倒数的平均值，未列位计 0。提及可能来自对比或排除。各轮问题和草案可能不同，汇总只描述这些样本。</p>
      <WorkSelect aria-label="按验证结论筛选" v-model="verdict">
        <WorkOption value="">全部结论</WorkOption>
        <WorkOption value="ACCEPT">当轮保留</WorkOption>
        <WorkOption value="KEEP">未确认增益</WorkOption>
        <WorkOption value="REVERT">已回退</WorkOption>
      </WorkSelect>
      <p v-if="!filtered.length" class="scope">没有符合条件的记录。</p>
      <div v-for="r in filtered" :key="r.id" class="round-row" :class="{current:current?.id===r.id}">
        <b>第 {{r.roundNo}} 轮</b>
        <div>
          <span>{{r.question}}</span>
          <small><b class="round-kind">{{r.retained?'增补':'替换'}}</b> #{{r.id}} · {{r.model}} · {{toolLabel(r.tools)}} · {{outcomes[r.action]}}</small>
        </div>
        <div class="round-rank">
          <small>品牌　{{rank(r.brandBefore,r.brandRankBefore)}} → {{rank(r.brandAfter,r.brandRankAfter)}}</small>
          <small>产品　{{rank(r.before,r.beforeRank)}} → {{rank(r.after,r.afterRank)}}</small>
          <small v-if="r.beforePosition && r.afterPosition">检索　第 {{r.beforePosition}} → 第 {{r.afterPosition}} 位</small>
        </div>
        <span v-if="current?.id===r.id" class="primary-text">本轮</span>
        <UiAction v-else class="plain" type="button" :aria-label="'查看第 '+r.roundNo+' 轮结果'" :disabled="busy" @click="$emit('open',r.id)">
          查看<Icon name="chevron"/>
        </UiAction>
      </div>
    </UiFold>
  </section>
</template>
