<script setup>
import { computed, onMounted, ref, shallowRef } from 'vue'
import { apiCall } from '@/api'
import { state } from '@/store'
import { displayTime } from '@/lib/format'
import Icon from './Icon.vue'

const problem = ref(false)
const loading = ref(true)
const study = shallowRef(null)
const plan = computed(() => study.value?.plan)
const spec = computed(() => plan.value && JSON.parse(plan.value.snapshot))
const revision = computed(() => (study.value?.archives.length || 0) + 1)
const status = { ACTIVE: '试用中', READY: '待新题验证', ROLLED_BACK: '已回退' }
const index = ref(0)
const trials = computed(() => study.value?.history.filter(t => t.digest === plan.value?.digest
  && t.mode === 'LIVE' && t.status === '完成' && t.independent && t.snapshot) || [])
const trial = computed(() => trials.value[index.value])
const report = computed(() => trial.value && JSON.parse(trial.value.snapshot))
const rank = result => !result.vehicle ? '未提及' : result.rank ? '第 ' + result.rank + ' 位' : '提及未列位'
const experiment = computed(() => ({ name: 'strategy', query: { study: plan.value?.studyId, run: trial.value?.id } }))

async function refresh() {
  if (state.demo) { loading.value = false; return }
  problem.value = false
  try {
    index.value = 0
    study.value = await apiCall('/api/strategy?brandId=' + state.brand.id)
  } catch {
    problem.value = true
  } finally {
    loading.value = false
  }
}
onMounted(refresh)
defineExpose({ refresh })
</script>

<template>
  <section v-if="trial || problem || plan" class="card spotlight" aria-label="本机策略实验">
    <div class="current">
      <span class="lab-icon"><Icon name="flask"/></span>
      <div>
        <h2>{{trial && !problem && index===0 ? '最新本机盲测' : '本机盲测'}} <span v-if="trial && !problem">#{{trial.id}}</span></h2>
        <time v-if="trial && !problem">{{displayTime(trial.finishedAt)}}</time>
      </div>
    </div>
    <div class="summary" aria-live="polite">
      <p v-if="problem">实验状态暂时无法读取，请刷新后重试。</p>
      <template v-else-if="report?.before?.result && report?.after?.result">
        <div class="outcome">
          <span>{{spec.vehicle}} 回答位次</span>
          <div class="ranks"><span>{{rank(report.before.result)}}</span><Icon name="arrow"/><strong>{{rank(report.after.result)}}</strong></div>
        </div>
        <div class="decision">
          <span>知识库 R{{revision}} · Agent 决策</span>
          <p>{{trial.reason || trial.status}}</p>
        </div>
      </template>
      <div v-else>
        <b v-if="spec">{{spec.vehicle}} · 知识库 R{{revision}} · {{status[plan.state]}}</b>
        <p>{{loading?'正在读取实验记录…':spec?'输入独立问题，对比优化前后的回答。':'请先完成循证改写并冻结知识版本。'}}</p>
      </div>
    </div>
    <div class="spot-actions">
      <div v-if="trials.length>1 && !problem" class="turn">
          <UiAction aria-label="上一次盲测" title="上一次盲测" @click="index++" :disabled="index===trials.length-1"><Icon name="chevron"/></UiAction>
          <UiAction aria-label="下一次盲测" title="下一次盲测" @click="index--" :disabled="index===0"><Icon name="chevron"/></UiAction>
        </div>
      <RouterLink class="button small" :to="experiment">{{trial && !problem ? '查看前后回答':'进入策略实验室'}}<Icon name="arrow"/></RouterLink>
    </div>
  </section>
</template>

<style scoped>
.spotlight,.current,.summary,.spot-actions,.ranks,.turn{display:flex;align-items:center}
.spotlight{padding:20px 22px;gap:clamp(18px,2.3vw,40px)}
.current{gap:13px;flex-shrink:0}
.current h2{font-size:15px;font-weight:600;margin:0 0 5px}
.current h2 span{color:var(--muted);font:500 13px var(--numbers)}
.lab-icon{display:grid;place-items:center;width:38px;height:38px;border:1px solid var(--glass-stroke);border-radius:50%;background:var(--glass-control);box-shadow:var(--glass-highlight)}
time,.summary{font-size:12px;color:var(--muted)}
.summary{flex:1;min-width:0;overflow-wrap:anywhere;gap:clamp(22px,4vw,76px);padding-left:clamp(18px,2.3vw,40px);border-left:1px solid var(--line)}
.ranks{margin-top:4px;gap:9px;font-size:15px;color:var(--muted);white-space:nowrap}
.ranks .icon{width:17px;color:var(--subtle)}
.ranks strong{font-weight:650;color:var(--ink)}
p{line-height:1.6;color:var(--ink);font-size:13px;margin:5px 0 0}
.spot-actions{margin-left:auto;gap:14px}
.spot-actions a{text-decoration:none}
.spot-actions a .icon{width:15px;height:15px}
.turn{gap:2px;border-radius:var(--pill);background:var(--glass-control);box-shadow:var(--glass-highlight);padding:2px}
.turn button{display:grid;place-items:center;width:32px;height:32px;cursor:pointer;border:0;border-radius:50%;background:none;color:var(--ink)}
.turn button:hover:not(:disabled){background:var(--surface-soft)}
.turn button:disabled{opacity:.28;cursor:default}
.turn button:first-child .icon{transform:rotate(180deg)}
@media(max-width:1120px){
 .spotlight{gap:15px;padding:18px}
 .summary{padding-left:15px;gap:20px}
 .lab-icon{display:none}
 .spot-actions{gap:6px}
}
@media(max-width:1000px){
 .spotlight{display:grid;grid-template-columns:1fr auto;gap:15px}
 .summary{grid-column:1/-1;grid-row:2;padding:0;border:0}
 .current h2{font-size:14px}
}
@media(max-width:900px){
 .turn button{min-width:44px;min-height:44px}
 .spot-actions a.button{min-height:44px}
}
@container work (max-width:510px){
 .spotlight{grid-template-columns:minmax(0,1fr)}
 .spot-actions{justify-content:space-between;flex-wrap:wrap;width:100%;gap:8px}
 .summary{flex-wrap:wrap}
 .ranks{white-space:normal;flex-wrap:wrap}
}
@media(max-width:535px){
 .spotlight{padding:15px;gap:13px}
 .summary{align-items:flex-start;gap:16px;justify-content:space-between;border-top:1px solid var(--line);padding-top:12px}
 .spot-actions .button{padding:5px 8px}
 .spot-actions a .icon{display:none}
 .ranks{font-size:13px;gap:4px}
 .decision p{font-size:12px}
 .decision span,time{font-size:11px}
}
@media(max-width:369px){.spotlight{gap:8px;padding:12px}.spot-actions .button{font-size:11px;padding:4px 6px}.turn button{padding:0}.spotlight time{font-size:10px}}
</style>
