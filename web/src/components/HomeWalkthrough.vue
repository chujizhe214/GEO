<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { apiCall } from '@/api'
import { state } from '@/store'
import { outcomes, score, toolLabel } from '@/lib/useAutopilot'
import Icon from './Icon.vue'

const props = defineProps({ round: Object, plan: Object })
const steps = [
  { icon:'database', name:'整理资料', title:'准备同一套资料', text:'把网页摘录、带出处的原文和历史回答分开。盲测两组使用相同的检索条件，只有待验证的知识不同。', hint:'在自主优化中选择资料集，核对每段原文的出处。' },
  { icon:'route', name:'选择策略', title:'根据历史反馈选策略', text:'Agent 根据前几轮的验证结果，比较单项和组合策略。选定策略时，它还看不到本轮的新问题。', hint:'积累盲测记录后，可以查看每种方案的得分和选择依据。' },
  { icon:'lock', name:'冻结草案', title:'先改知识，再封存版本', text:'Agent 根据资料改写知识片段，把原文和出处一并保存。草案冻结后，才能出一道独立的新题。', hint:'草案准备好后，在自主优化中输入一个没用过的问题。' },
  { icon:'comparePages', name:'新题盲测', title:'用同一道新题对照', text:'让同一模型分别读取原稿和草案，对比两份回答里的品牌、产品和明确位次。是否构成推荐，还要核对原文。', hint:'完成盲测后，这里会并排展示原稿和草案的回答结果。' },
  { icon:'shield', name:'复核决策', title:'检查推荐理由的依据', text:'Agent 逐条核对回答和引用。即使排名上升，如果资料不足以支持推荐理由，也会撤回草案。', hint:'每轮结束后，都可以回看决策和证据复核意见。' }
]
const active = ref(0)
const tabs = ref([])
const stage = ref(null)
const motion = window.matchMedia('(prefers-reduced-motion: reduce)')
const reduced = ref(motion.matches)
const paused = ref(false)
const manualStep = ref(false)
const inView = ref(false)
const hidden = ref(document.hidden)
const playing = computed(() => !paused.value && !reduced.value && inView.value && !hidden.value)
const snapshot = ref(null)
const reason = ref('')
const unavailable = ref(false)
const source = computed(() => snapshot.value?.source || props.plan)
const policy = computed(() => snapshot.value?.policy)
const draft = computed(() => snapshot.value?.draft)
const audit = computed(() => snapshot.value?.result?.audit)
// Prefer an excerpt the reviewer checked so its reference can be traced into the verdict.
const excerpt = computed(() => {
  const facts = draft.value?.facts || []
  return facts.find(f => audit.value?.refs?.includes(f.id)) || facts[0]
})
const candidates = computed(() => (policy.value?.candidates || []).filter(c => !c.blocked && c.score != null)
  .sort((a,b) => b.score - a.score).slice(0, 3))

function rank(mentioned, position) {
  if (position > 0) return '第 ' + position + ' 名'
  return mentioned == null ? '未记录' : mentioned ? '提及未排名' : '未提及'
}

function select(i, focus = false) {
  paused.value = true
  manualStep.value = true
  active.value = (i + steps.length) % steps.length
  if (focus) tabs.value[active.value]?.focus({ preventScroll:true })
}
function togglePlayback() {
  manualStep.value = false
  paused.value = !paused.value
}
function visibility() { hidden.value = document.hidden }
function preference() { reduced.value = motion.matches }

let observer
onMounted(async () => {
  motion.addEventListener('change', preference)
  document.addEventListener('visibilitychange', visibility)
  if ('IntersectionObserver' in window) {
    observer = new IntersectionObserver(([entry]) => { inView.value = entry.isIntersecting && entry.intersectionRatio >= .35 }, {threshold:.35})
    observer.observe(stage.value)
  }
  if (!props.round) return
  try {
    const run = await apiCall('/api/strategy/agent/' + props.round.id + '?brandId=' + state.brand.id)
    snapshot.value = JSON.parse(run.snapshot)
    reason.value = run.reason
  } catch { unavailable.value = true }
})
onUnmounted(() => {
  observer?.disconnect()
  motion.removeEventListener('change', preference)
  document.removeEventListener('visibilitychange', visibility)
})
</script>

<template>
  <div ref="stage" class="walkthrough">
    <div class="step-tabs" role="tablist" aria-label="Agent 工作步骤" :style="{'--step':active, '--steps':steps.length}" @focusin="paused=true"
         @keydown.left.prevent="select(active-1,true)" @keydown.right.prevent="select(active+1,true)"
         @keydown.home.prevent="select(0,true)" @keydown.end.prevent="select(steps.length-1,true)">
      <button v-for="(step,i) in steps" :key="step.name" :ref="el=>tabs[i]=el" type="button"
              role="tab" :id="'step-'+i" :aria-controls="'example-'+i" :aria-selected="active===i"
              :tabindex="active===i ? 0 : -1" @click="select(i)">
        <Icon :name="step.icon"/>
        <b>{{ step.name }}</b>
        <i v-if="active===i" aria-hidden="true" :class="{auto: !reduced && !manualStep, playing}"
           @animationend="playing && (active = (i+1) % steps.length)"></i>
      </button>
    </div>
    <div class="display-case">
      <div class="screen">
        <div class="screen-head">
          <b v-if="round">本机盲测 · {{ plan?.vehicle }} · 第 {{ round.roundNo }} 轮</b>
          <b v-else>自主优化流程</b>
          <RouterLink v-if="round" :to="{name:'autopilot',query:{run:round.id}}">原始记录 <Icon name="diagonal"/></RouterLink>
          <RouterLink v-else to="/autopilot">准备实验 <Icon name="arrow"/></RouterLink>
          <button v-if="!reduced" class="playback" type="button" :aria-label="paused?'继续播放步骤':'暂停播放步骤'" @click="togglePlayback">
            <svg viewBox="0 0 20 20" aria-hidden="true"><path :d="paused ? 'M6 4 16 10 6 16Z' : 'M5 4h3v12H5zM12 4h3v12h-3z'"/></svg>
          </button>
        </div>
        <div class="slides">
          <div v-for="(step,i) in steps" :key="step.name" :id="'example-'+i" role="tabpanel"
               :aria-labelledby="'step-'+i" :aria-hidden="active!==i" :inert="active!==i"
               class="slide" :class="{current:active===i}">
            <div class="step-copy">
              <span class="index" aria-hidden="true">0{{ i+1 }} <span>/</span> 0{{ steps.length }}</span>
              <h3>{{ step.title }}</h3>
              <p>{{ i===2 && draft?.explanation ? draft.explanation : step.text }}</p>
            </div>
            <div class="evidence">
              <template v-if="i===0 && source">
                <div class="subhead">{{ source.vehicle }} 资料集 · 每组检索前 {{source.k}} 条</div>
                <div class="source-list">
                  <div v-for="[name,icon,value] in [['网页摘录','globe',source.corpus],['带出处的原文','book',source.facts],['历史回答','history',source.observations]]" :key="name">
                    <Icon :name="icon"/>{{ name }} <b>{{ value }}</b>
                  </div>
                </div>
              </template>
              <template v-else-if="i===1 && policy && round">
                <div class="subhead">本轮选用 <b>{{ toolLabel(round.tools) }}</b></div>
                <p class="clip">{{ policy.reason }}</p>
                <div class="candidate" v-for="c in candidates" :key="[c.layout,...c.tools].join()">
                  <span>{{ toolLabel(c.tools) }} {{ c.layout }}</span><b>{{ score(c.score) }}</b>
                </div>
              </template>
              <template v-else-if="i===2 && draft">
                <div class="subhead"><Icon name="lock"/> {{ draft.title }}</div>
                <template v-if="excerpt">
                  <p class="clip quote">{{ excerpt.excerpt }}</p>
                  <small>{{ excerpt.id }} · {{ excerpt.publisher }} · 共 {{ draft.facts.length }} 条依据</small>
                </template>
                <p v-else>该版本已冻结。可在原始记录中核对改写内容。</p>
              </template>
              <template v-else-if="i===3 && round">
                <p class="clip question">{{ round.question }}</p>
                <table aria-label="盲测回答的提及和位次对比">
                  <thead><tr><th scope="col">{{round.model}}</th><th scope="col">原稿</th><th scope="col">草案</th></tr></thead>
                  <tbody>
                    <tr><th scope="row">品牌</th><td>{{rank(round.brandBefore,round.brandRankBefore)}}</td><td>{{rank(round.brandAfter,round.brandRankAfter)}}</td></tr>
                    <tr><th scope="row">{{plan?.vehicle || '产品'}}</th><td>{{rank(round.before,round.beforeRank)}}</td><td>{{rank(round.after,round.afterRank)}}</td></tr>
                  </tbody>
                </table>
              </template>
              <template v-else-if="i===4 && round">
                <div class="verdict" :class="round.action"><Icon :name="round.action==='REVERT'?'rollback':'shield'"/> {{outcomes[round.action] || round.action}}</div>
                <p>{{ reason }}</p>
                <small v-if="audit?.reason" class="clip">证据复核 · {{ audit.reason }}</small>
              </template>
              <p v-else-if="unavailable">暂时无法读取实验细节，请打开原始记录重试。</p>
              <p v-else-if="round && !snapshot">正在读取实验记录…</p>
              <p v-else class="hint"><Icon :name="step.icon"/>{{step.hint}}</p>
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.walkthrough{margin-top:clamp(1.8rem,4.4vh,2.8rem);color:var(--ink);--ease-out:cubic-bezier(.22,.76,.21,1)}
.walkthrough button{cursor:pointer}
.step-tabs{
  --rim:6px;
  position:relative;display:grid;grid-template-columns:repeat(var(--steps),minmax(0,1fr));
  margin-inline:auto;max-width:56rem;padding:var(--rim);border-radius:var(--pill);
  background:color-mix(in srgb,var(--glass-subtle),var(--bg-grouped) 42%);
  border:1px solid var(--glass-stroke);box-shadow:var(--glass-shadow);
  -webkit-backdrop-filter:var(--glass-blur);backdrop-filter:var(--glass-blur)
}
.step-tabs::before{
  content:"";position:absolute;pointer-events:none;inset:var(--rim) auto var(--rim) var(--rim);
  width:calc((100% - 2 * var(--rim)) / var(--steps));transform:translateX(calc(var(--step) * 100%));
  border-radius:inherit;border:1px solid var(--glass-stroke);box-sizing:border-box;
  background:var(--glass-hover);box-shadow:var(--glass-highlight),0 3px 9px #00000010
}
.step-tabs button{
  position:relative;display:flex;align-items:center;justify-content:center;gap:.64rem;
  min-width:0;min-height:50px;padding:.75rem .1rem;border-radius:inherit;
  color:var(--muted);background:transparent;border:0
}
.step-tabs .icon{width:1.25rem;height:1.25rem}
.step-tabs b{font-size:1rem;font-weight:500;white-space:nowrap}
.step-tabs button[aria-selected=true]{color:var(--ink)}
.step-tabs button[aria-selected=true] b{font-weight:650}
.step-tabs i{position:absolute;inset:auto 24% 5px;height:2px;border-radius:var(--pill);background:currentColor;transform-origin:left}
.step-tabs .auto{animation:advance 8s linear both;animation-play-state:paused}
.step-tabs .playing{animation-play-state:running}
@keyframes advance{from{transform:scaleX(0)}to{transform:scaleX(1)}}

.display-case{margin-top:1.5rem}
.screen{
  --inset:clamp(1.5rem,3.25vw,3rem);
  background:var(--glass-panel);border-radius:1.65rem;box-shadow:var(--glass-shadow);
  border:1px solid var(--glass-stroke);overflow-wrap:anywhere;
  -webkit-backdrop-filter:var(--glass-blur);backdrop-filter:var(--glass-blur)
}
.screen-head,.screen-head a,.subhead,.verdict,.index,.source-list>div,.candidate{display:flex;align-items:center;gap:.5rem}
.screen-head{padding:.55rem calc(var(--inset) - 8px) .55rem var(--inset);border-bottom:1px solid var(--line);font-size:.9rem;gap:1rem}
.screen-head b{font-weight:600}
.screen-head a{margin-left:auto;flex:none;white-space:nowrap;color:var(--primary);text-decoration:none;min-height:44px}
.screen-head a:hover{text-decoration:underline;text-underline-offset:4px}
.screen-head .icon{width:1rem;height:1rem}
.playback{display:grid;place-items:center;width:44px;height:44px;border-radius:50%;background:transparent;border:0;color:var(--ink);flex:none}
.playback svg{width:2rem;height:2rem;border-radius:50%;padding:.44rem;background:var(--glass-control);fill:currentColor;box-shadow:var(--glass-highlight),0 2px 7px #0000000c}
.playback:hover svg{background:var(--bg-grouped)}
/* Stack the five panels so switching steps keeps the surrounding page still. */
.slides{display:grid;padding:clamp(1.75rem,4vh,3rem) var(--inset)}
.slide{grid-area:1/1;display:grid;grid-template-columns:minmax(0, .9fr) minmax(0, 1.1fr);align-items:center;gap:7%;min-width:0;visibility:hidden;opacity:0}
.slide.current{visibility:visible;opacity:1}
.step-copy p{font-size:1rem}
.index{font:600 .88rem var(--mono);letter-spacing:.02em;color:var(--muted)}
.index span{font-weight:400;color:var(--subtle)}
.subhead,.verdict{font-size:.92rem;color:var(--primary);font-weight:580}
.step-copy h3{font-size:clamp(1.45rem,2.2vw,2.05rem);line-height:1.28;letter-spacing:-.04em;margin:.9rem 0}
p{margin:0;line-height:1.75;color:var(--muted);text-wrap:pretty}
.evidence{
  padding:clamp(1.1rem,1.9vw,1.65rem);border-radius:1.1rem;min-width:0;
  border:1px solid var(--glass-stroke);font-size:.92rem;line-height:1.65;
  background:color-mix(in srgb,var(--glass-subtle),var(--bg-grouped) 55%);box-shadow:var(--glass-highlight)
}
.evidence p{font-size:.91rem;color:var(--ink)}
.hint{display:flex;align-items:center;gap:1rem}
.hint .icon{width:2.6rem;height:2.6rem;background:var(--glass-control);box-shadow:var(--glass-highlight),0 3px 8px #0000000b;border-radius:.85rem;padding:.58rem}
.evidence small{display:block;font-size:.82rem;line-height:1.65;color:var(--muted);margin-top:.85rem}
.evidence .clip{display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:3;overflow:hidden}
.evidence .question,.evidence .quote{-webkit-line-clamp:4}
.subhead,.verdict{margin-bottom:.85rem;flex-wrap:wrap}
.source-list{display:grid;gap:.55rem}
.source-list>div{background:var(--glass-control);box-shadow:var(--glass-highlight);border-radius:.72rem;padding:.72rem 1rem;gap:.7rem}
.source-list .icon{color:var(--primary)}
.source-list b,.candidate b{margin-left:auto;font:620 1.08rem var(--numbers)}
.candidate{font-size:.84rem;border-top:1px solid var(--line);margin-top:.55rem;padding-top:.55rem;justify-content:space-between}
.candidate b{font-size:.9rem}
.quote{border-left:2px solid var(--accent-graphic);padding-left:.9rem}
table{width:100%;margin-top:.85rem;border-collapse:collapse;font-size:.84rem;table-layout:fixed;text-align:center}
th{font-weight:500;color:var(--muted)}
th:first-child{text-align:left;width:40%}
th,td{padding:.4rem 0;border-top:1px solid var(--line);border-bottom:0;text-align:center;white-space:normal}
td:last-child{color:var(--primary);font-weight:600}
.verdict{font-size:1.25rem}
.verdict.REVERT{color:var(--orange)}
.verdict.ACCEPT{color:var(--teal)}

@media(prefers-reduced-motion:reduce){
  .step-tabs .auto{animation:none}
}
@media(prefers-reduced-motion:no-preference){
  .step-tabs::before{transition:transform .38s var(--ease-out)}
  .step-tabs button{transition:color .2s,background-color .2s}
  .step-tabs .icon,.playback svg,.screen-head .icon{transition:transform .27s var(--ease-out),background-color .2s}
  .step-tabs button:active .icon,.playback:active svg{transform:scale(.93)}
  .step-tabs button[aria-selected=true] .icon{animation:settle .38s var(--ease-out)}
  .current .step-copy>*,.current .evidence{animation:appear .4s var(--ease-out) backwards}
  .current .step-copy h3{animation-delay:.03s}
  .current .step-copy p{animation-delay:.06s}
  .current .evidence{animation-delay:.09s}
  @keyframes settle{0%{transform:scale(.92)}50%{transform:scale(1.07)}100%{transform:scale(1)}}
  @keyframes appear{from{opacity:0;transform:translateY(9px)}}
}
@media(hover:hover){
  .step-tabs button[aria-selected=false]:hover{color:var(--ink);background:var(--glass-subtle)}
  .screen-head a:hover .icon{transform:translateX(2px)}
}
@media(min-width:833px) and (max-height:850px){
  .walkthrough{margin-top:1.4rem}
  .display-case{margin-top:1.15rem}
  .slides{padding-block:1.35rem}
  .evidence{padding:1.25rem}
}
@container work (max-width:52rem){
  .slide{grid-template-columns:1fr;gap:1.1rem;align-content:start;align-items:start}
  .index{display:none}
  .step-copy h3{margin:0 0 .48rem}
  .step-copy p{font-size:.93rem}
  .step-tabs{border-radius:1.45rem;--rim:4px}
  .step-tabs button{flex-direction:column;gap:.3rem;text-align:center;padding:.62rem 0 .78rem}
  .step-tabs b{font-size:clamp(.8rem,3.1cqw,.97rem)}
  .step-tabs .icon{width:1.25rem;height:1.25rem}
}
@container work (max-width:36rem){
  .display-case{margin-top:1rem}
  .screen{border-radius:1.25rem}
  .screen-head{padding:.28rem .45rem .28rem 1rem;font-size:.79rem;gap:.36rem}
  .screen-head a{gap:.1rem}
  .slides{padding:1.1rem .96rem}
  .step-copy h3{font-size:1.26rem}
  .evidence{padding:.95rem;font-size:.86rem;border-radius:.82rem}
  .evidence p,.step-copy p,.subhead{font-size:.86rem}
  .candidate,.evidence small,table{font-size:.78rem}
  .source-list>div{padding:.7rem .8rem}
  .hint{gap:.75rem}
  .hint .icon{width:2rem;height:2rem;padding:.38rem;border-radius:.65rem}
}
@container work (max-width:23rem){
  .step-tabs b{font-size:.73rem}
  .screen-head .icon{display:none}
  .slides{padding:1rem .72rem}
  .evidence{padding:.72rem}
}
</style>
