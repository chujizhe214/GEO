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
  active.value = (i + steps.length) % steps.length
  if (focus) tabs.value[active.value]?.focus({ preventScroll:true })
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
    <div class="step-tabs" role="tablist" aria-label="Agent 工作步骤" @focusin="paused=true"
         @keydown.left.prevent="select(active-1,true)" @keydown.right.prevent="select(active+1,true)"
         @keydown.home.prevent="select(0,true)" @keydown.end.prevent="select(steps.length-1,true)">
      <button v-for="(step,i) in steps" :key="step.name" :ref="el=>tabs[i]=el" type="button"
              role="tab" :id="'step-'+i" :aria-controls="'example-'+i" :aria-selected="active===i"
              :tabindex="active===i ? 0 : -1" @click="select(i)">
        <Icon :name="step.icon"/><span aria-hidden="true">0{{ i+1 }}</span>
        <b>{{ step.name }}</b>
        <i v-if="active===i" aria-hidden="true" :class="{auto: !reduced && !paused, playing}"
           @animationend="!reduced && !paused && (active = (i+1) % steps.length)"></i>
      </button>
    </div>
    <div class="display-case">
      <div class="screen">
        <div class="screen-head">
          <b v-if="round">本机盲测 · {{ plan?.vehicle }} · 第 {{ round.roundNo }} 轮</b>
          <b v-else>自主优化流程</b>
          <RouterLink v-if="round" :to="{name:'autopilot',query:{run:round.id}}">原始记录 <Icon name="diagonal"/></RouterLink>
          <RouterLink v-else to="/autopilot">准备实验 <Icon name="arrow"/></RouterLink>
          <button v-if="!reduced" class="playback" type="button" :aria-label="paused?'继续播放步骤':'暂停播放步骤'" @click="paused=!paused">
            <svg viewBox="0 0 20 20" aria-hidden="true"><path :d="paused ? 'M6 4 16 10 6 16Z' : 'M5 4h3v12H5zM12 4h3v12h-3z'"/></svg>
          </button>
        </div>
        <div class="slides">
          <div v-for="(step,i) in steps" :key="step.name" :id="'example-'+i" role="tabpanel"
               :aria-labelledby="'step-'+i" :aria-hidden="active!==i" :inert="active!==i"
               class="slide" :class="{current:active===i}">
            <div class="step-copy">
              <span><Icon :name="step.icon"/> {{ step.name }}</span>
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
              <p v-else>{{step.hint}}</p>
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.walkthrough{margin-top:clamp(1.8rem,4.4vh,2.8rem)}
.step-tabs{display:grid;grid-template-columns:repeat(5,minmax(0,1fr));gap:clamp(.6rem,1.9vw,1.8rem)}
.step-tabs button{
  position:relative;display:grid;grid-template-columns:1fr auto;align-items:center;gap:.82rem;
  text-align:left;color:var(--muted);background:transparent;border:none;border-bottom:2px solid var(--border);padding:.5rem .15rem 1.1rem
}
.step-tabs .icon{width:1.6rem;height:1.6rem}
.step-tabs span{font:500 .88rem var(--numbers);letter-spacing:.03em}
.step-tabs b{grid-column:1/-1;font-size:clamp(1rem,1.45vw,1.28rem);font-weight:600;letter-spacing:-.02em}
.step-tabs button:hover{color:var(--ink)}
.step-tabs button[aria-selected=true]{color:var(--primary);border-color:color-mix(in srgb,var(--accent-graphic) 25%,transparent)}
.step-tabs i{position:absolute;inset:auto 0 -2px;height:3px;border-radius:var(--pill);background:var(--accent-graphic);transform-origin:left}
.step-tabs .auto{animation:advance 8s linear both;animation-play-state:paused}
.step-tabs .playing{animation-play-state:running}
@keyframes advance{from{transform:scaleX(0)}to{transform:scaleX(1)}}

.display-case{
  margin-top:1.45rem;padding:clamp(1.25rem,4vh,3.25rem);border-radius:2rem;
  background:radial-gradient(ellipse at 10% 10%,#e3f6ff,transparent 66%),linear-gradient(122deg,#b8d6ff 3%,#cedfff 50%,#e5ddff 86%,#ffe9ef)
}
@media(prefers-color-scheme:dark){
  .display-case{background:radial-gradient(ellipse at 12% 15%,#24486b,transparent 70%),linear-gradient(120deg,#172b51,#2a3668 55%,#413058)}
}
.screen{background:var(--surface);border-radius:1.25rem;box-shadow:0 16px 44px -20px #152d7c45,0 2px 5px #182e6408;overflow-wrap:anywhere}
.screen-head,.screen-head a,.subhead,.verdict,.step-copy span,.source-list>div,.candidate{display:flex;align-items:center;gap:.5rem}
.screen-head{padding:.4rem 1.3rem .4rem 1.9rem;border-bottom:1px solid var(--line);font-size:.9rem;gap:1rem}
.screen-head b{font-weight:550}
.screen-head a{margin-left:auto;white-space:nowrap;color:var(--primary);text-decoration:none;min-height:44px}
.screen-head a:hover{text-decoration:underline}
.screen-head .icon{width:1rem;height:1rem}
.playback{display:grid;place-items:center;width:44px;height:44px;border-radius:50%;background:transparent;border:0;color:var(--ink);flex:none}
.playback svg{width:2rem;height:2rem;border-radius:50%;padding:.44rem;background:var(--surface-soft);fill:currentColor}
.playback:hover svg{background:var(--primary-soft);color:var(--primary)}
/* Stack the five panels so switching steps keeps the surrounding page still. */
.slides{display:grid;padding:clamp(1.45rem,3.75vh,3rem) clamp(1.5rem,3.25vw,3rem)}
.slide{grid-area:1/1;display:grid;grid-template-columns:minmax(0, .9fr) minmax(0, 1.1fr);align-items:center;gap:7%;min-width:0;visibility:hidden;opacity:0}
.slide.current{visibility:visible;opacity:1}
.step-copy p{font-size:1rem}
.step-copy span,.subhead,.verdict{font-size:.92rem;color:var(--primary);font-weight:580}
.step-copy h3{font-size:clamp(1.45rem,2.2vw,2.05rem);line-height:1.28;letter-spacing:-.04em;margin:.9rem 0}
p{margin:0;line-height:1.75;color:var(--muted);text-wrap:pretty}
.evidence{padding:clamp(1.1rem,1.9vw,1.65rem);border-radius:1.1rem;background:var(--bg-grouped);font-size:.92rem;line-height:1.65;min-width:0}
.evidence p{font-size:.91rem;color:var(--ink)}
.evidence small{display:block;font-size:.82rem;line-height:1.65;color:var(--muted);margin-top:.85rem}
.evidence .clip{display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:3;overflow:hidden}
.evidence .question,.evidence .quote{-webkit-line-clamp:4}
.subhead,.verdict{margin-bottom:.85rem;flex-wrap:wrap}
.source-list{display:grid;gap:.55rem}
.source-list>div{background:var(--surface);border:1px solid var(--line);border-radius:.72rem;padding:.72rem 1rem;gap:.7rem}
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
  .current .step-copy,.current .evidence{animation:appear .42s cubic-bezier(.2,.65,.32,1) both}
  .current .evidence{animation-delay:.06s}
  @keyframes appear{from{opacity:0;transform:translateY(8px)}}
}
@media(min-width:833px) and (max-height:850px){
  .walkthrough{margin-top:1.4rem}
  .step-tabs button{padding-bottom:.82rem;gap:.52rem}
  .display-case{margin-top:1.15rem;padding:1.5rem 2.25rem}
  .slides{padding-block:1.35rem}
  .evidence{padding:1.25rem}
}
@container work (max-width:52rem){
  .slide{grid-template-columns:1fr;gap:1.1rem;align-content:start;align-items:start}
  .step-copy span{display:none}
  .step-copy h3{margin:0 0 .48rem}
  .step-copy p{font-size:.93rem}
  .step-tabs button{justify-items:center;grid-template-columns:1fr;gap:.58rem;text-align:center;padding:.3rem 0 .85rem}
  .step-tabs span{display:none}
  .step-tabs b{font-size:clamp(.8rem,3.1cqw,1rem)}
  .step-tabs .icon{width:1.35rem;height:1.35rem}
}
@container work (max-width:36rem){
  .step-tabs{gap:.3rem}
  .display-case{padding:.62rem;border-radius:1.4rem;margin-top:1.05rem}
  .screen{border-radius:.92rem}
  .screen-head{padding:.28rem .45rem .28rem 1rem;font-size:.79rem;gap:.36rem}
  .screen-head a{gap:.1rem}
  .slides{padding:1.1rem .96rem}
  .step-copy h3{font-size:1.26rem}
  .evidence{padding:.95rem;font-size:.86rem;border-radius:.82rem}
  .evidence p,.step-copy p,.subhead{font-size:.86rem}
  .candidate,.evidence small,table{font-size:.78rem}
  .source-list>div{padding:.7rem .8rem}
}
@container work (max-width:23rem){
  .step-tabs b{font-size:.74rem}
  .screen-head .icon{display:none}
  .slides{padding:1rem .72rem}
  .evidence{padding:.72rem}
}
</style>
