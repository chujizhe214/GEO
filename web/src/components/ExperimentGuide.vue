<script setup>
import { computed } from 'vue'
import { state } from '@/store'
import Icon from './Icon.vue'

const props = defineProps({
  title: { type: String, required: true },
  hint: String,
  to: String,
  action: String,
  checks: Array,
  article: Object,
  flow: String,
  steps: { type: Array, required: true },
  current: { type: Number, default: 0 },
  currentLabel: { type: String, default: '待完成' },
  currentHint: String,
  refresh: Function,
  emptyHistory: String,
  historyHint: String
})

const requirements = computed(() => {
  if (!props.article) return props.checks
  const approved = state.documents.filter(doc => doc.status === '已通过').length
  return [
    {label:'品牌稿件', ready:state.documents.length > 0, detail:'当前品牌有 '+state.documents.length+' 篇稿件。'},
    {label:'稿件已通过运营审核', ready:approved > 0, detail:approved+' 篇稿件已通过审核。'},
    {label:props.article.label, ready:false, detail:props.article.detail}
  ]
})
const complete = computed(() => requirements.value.filter(check => check.ready).length)
const blocker = computed(() => requirements.value.findIndex(check => !check.ready))
function follow() {
  if (props.to === '/writing') state.writingTab = '稿件工作台'
  if (props.to === '/monitoring') state.monitorTab = '排名监测'
}
</script>

<template>
  <div class="experiment-guide" :class="{ 'with-history': emptyHistory }">
    <div class="guide-column">
      <section class="guide-brief">
        <div>
          <h1>{{ title }}</h1>
          <p>{{ hint }}</p>
        </div>
        <div class="guide-actions">
          <slot/>
          <RouterLink v-if="to" class="button primary" :to="to" @click="follow">{{ action }}</RouterLink>
          <UiAction v-if="refresh" class="button" @click="refresh()"><Icon name="refresh"/>刷新</UiAction>
        </div>
      </section>
      <section class="guide-requirements">
        <header>
          <h2>准备工作与前置条件</h2>
          <span>{{ complete }} / {{ requirements.length }} 已就绪</span>
        </header>
        <ol>
          <li v-for="(check, i) in requirements" :key="check.label">
            <div>
              <b>{{ i + 1 }}. {{ check.label }}</b>
              <p>{{ check.detail }}</p>
            </div>
            <span class="guide-status" :class="{ ready: check.ready, blocked: i === blocker }">
              {{ check.status || (check.ready ? '已就绪' : i === blocker ? '未满足' : '待准备') }}
            </span>
          </li>
        </ol>
      </section>
      <section class="guide-context">
        <header>
          <h2>{{ flow }}</h2>
          <span>{{ currentHint || '待完成第 ' + (current + 1) + ' 步' }}</span>
        </header>
        <ol>
          <li v-for="(step, i) in steps" :key="step" :aria-current="i === current ? 'step' : undefined">
            <div class="step-label">
              <span>STEP {{ String(i + 1).padStart(2, '0') }}</span>
              <Icon v-if="i < current" name="check" :size="16"/>
              <span v-else-if="i === current">{{ currentLabel }}</span>
            </div>
            {{ step }}
          </li>
        </ol>
      </section>
    </div>
    <aside v-if="emptyHistory" class="guide-history">
      <header>
        <h2>历史记录</h2>
        <UiAction v-if="refresh" variant="icon" aria-label="刷新历史记录" title="刷新历史记录" @click="refresh()"><Icon name="refresh"/></UiAction>
      </header>
      <div class="history-empty">
        <b>{{ emptyHistory }}</b>
        <p>{{ historyHint }}</p>
      </div>
    </aside>
  </div>
</template>

<style scoped>
:global(.desk #workspace.view:has(.experiment-guide.with-history)){padding-block:0;width:100%}
.experiment-guide{color:var(--ink);font-size:14px;line-height:1.6;overflow-wrap:anywhere}
.with-history{display:grid;grid-template-columns:minmax(0,1fr) 320px;min-height:calc(100dvh - var(--bar-height))}
.guide-column{
  width:min(944px,100%);margin-inline:auto;display:grid;align-content:start;
  grid-template-columns:minmax(0,1fr);container:experiment / inline-size;gap:var(--gutter,24px)
}
.with-history .guide-column{padding:var(--gutter,24px)}
section,.guide-history{
  background:var(--glass-panel);box-shadow:var(--glass-shadow);
  -webkit-backdrop-filter:var(--glass-blur);backdrop-filter:var(--glass-blur)
}
section{border:1px solid var(--glass-stroke);border-radius:var(--radius);overflow:hidden}
.guide-brief,.guide-actions,header,.guide-requirements li,.step-label{display:flex;align-items:center;justify-content:space-between}
.guide-brief{padding:var(--panel-pad);gap:16px}
.guide-brief h1{display:flex;align-items:center;gap:10px;margin:0;font-weight:600;font-size:16px;line-height:24px;letter-spacing:0;text-wrap:balance}
.guide-brief h1:before{content:"";width:9px;height:9px;flex:none;background:var(--red);border-radius:50%;box-shadow:0 0 0 4px var(--red-soft)}
.guide-brief p{line-height:22px;margin:4px 0 0 19px;max-width:42em;color:var(--muted);text-wrap:pretty}
.guide-actions{flex-shrink:0;justify-content:start;gap:10px;flex-wrap:wrap}
.guide-actions .button.primary{border-radius:var(--pill);min-height:36px;padding:7px 19px;font-size:13px}
.guide-actions .material-action{
  --md-outlined-button-label-text-size:13px;--md-outlined-button-leading-space:15px;--md-outlined-button-trailing-space:15px;
}
header{gap:12px;min-height:53px;padding:8px var(--panel-pad);background:var(--glass-subtle);border-bottom:1px solid var(--glass-stroke)}
header h2{margin:0;line-height:22px;font-size:14px;font-weight:600;letter-spacing:0}
header span,.guide-requirements p,.guide-history p{color:var(--muted);font-size:13px;line-height:20px;margin:2px 0 0}
header span{margin:0;font-size:12px;font-variant-numeric:tabular-nums}
.guide-requirements header span,.step-label span:first-child{font:500 12px/16px var(--mono)}
ol{list-style:none;padding:0;margin:0}
.guide-requirements li{gap:16px;padding:16px var(--panel-pad);font-size:14px;line-height:20px}
.guide-requirements li+li{border-top:1px solid var(--line)}
.guide-requirements li:hover{background:var(--glass-subtle)}
b{font-weight:600}
.guide-status,.guide-context li{border:1px solid var(--glass-stroke);background:var(--glass-control);box-shadow:var(--glass-highlight);color:var(--muted)}
.guide-status{font-size:12px;line-height:16px;padding:4px 12px;border-radius:var(--pill);white-space:nowrap}
.guide-status.ready{color:var(--primary);font-weight:550}
.guide-status.blocked,.guide-context li[aria-current]{border-color:color-mix(in srgb,var(--red) 26%,var(--glass-stroke))}
.guide-status.blocked{background:var(--red-soft)}
.guide-status.blocked,.guide-context li[aria-current] .step-label{color:var(--red)}
.guide-context ol{padding:var(--panel-pad);display:grid;gap:12px;grid-auto-flow:column;grid-auto-columns:minmax(0,1fr)}
.guide-context li{display:flex;flex-direction:column;justify-content:space-between;gap:10px;min-height:116px;padding:14px;border-radius:16px;box-shadow:var(--glass-shadow);font-size:13px;line-height:20px;text-wrap:pretty}
.guide-context li[aria-current]{font-weight:550;color:var(--ink);background:color-mix(in srgb,var(--red-soft) 42%,var(--glass-control));box-shadow:none}
.step-label{font-size:12px;gap:2px 6px;flex-wrap:wrap;font-weight:500}
.step-label span:first-child{white-space:nowrap}
.guide-history{min-width:0;display:grid;grid-template-rows:auto 1fr;border-left:1px solid var(--glass-stroke)}
.guide-history header{min-height:68px;padding:12px 16px 12px 20px;background:transparent}
.history-empty{display:grid;gap:6px;align-content:center;max-width:256px;margin:auto;padding:32px 18px;text-align:center}
@container work (max-width:940px){
  .experiment-guide.with-history{grid-template-columns:minmax(0,1fr);min-height:0}
  .guide-history{border-left:0;border-top:1px solid var(--glass-stroke)}
  .guide-history header{min-height:52px;padding:4px 12px 4px var(--panel-pad)}
  .history-empty{max-width:320px}
}
@container experiment (max-width:650px){
  .guide-brief{flex-direction:column;align-items:start}
  .guide-brief p{margin-left:0}
  .guide-actions{flex-shrink:1}
  .guide-context ol{grid-auto-flow:row;gap:8px}
  .guide-context li{flex-direction:row;align-items:center;justify-content:start;min-height:40px;padding:10px 12px}
  .step-label{flex:none;justify-content:start;gap:8px}
  .step-label span+span{display:none}
}
@container experiment (max-width:390px){
  .guide-requirements li{align-items:start;gap:8px}
  .guide-status{padding:2px 6px}
  header{flex-wrap:wrap;gap:4px 12px}
  .guide-actions{gap:6px}
  .guide-actions .button.primary{padding-inline:12px}
}
@media(max-width:900px){.guide-actions .button.primary{min-height:44px}}
</style>
