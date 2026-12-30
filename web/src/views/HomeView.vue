<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import HomeWalkthrough from '@/components/HomeWalkthrough.vue'
import { state } from '@/store'
import { apiCall } from '@/api'
import { productName, agentName } from '@/lib/product'
import LensMark from '@/components/LensMark.vue'
import { toolLabel, outcomes } from '@/lib/useAutopilot'
import Icon from '@/components/Icon.vue'
import { requestLogin } from '@/ui'
import OpticalLens from '@/components/OpticalLens.vue'

const props = defineProps({ guest: Boolean })
const brandName = computed(() => props.guest ? '你的品牌' : state.brand?.name)
const features = [
  { icon:'radar', title:'发现推荐缺口', text:'找出竞品上榜、你的品牌缺席的问题。', to:{name:'agent',query:{preset:'gaps'}} },
  { icon:'edit', title:'用证据写稿', text:'从原文提取事实，写出带来源的草稿。', to:{name:'agent',query:{preset:'write'}} },
  { icon:'compare', title:'验证优化效果', text:'用新题盲测，对比前后的回答和引用。', to:{name:'strategy'} }
]
const exposure = computed(() => state.overview?.exposure)
const hasSamples = computed(() => !props.guest && !state.demo && !state.overview?.seedSample && exposure.value?.answers > 0)
const rate = computed(() => Number((100 * exposure.value.hits / exposure.value.answers).toFixed(1)))
const experiments = ref(null)
const failed = ref(false)
const router = useRouter()
const prompt = ref('')
const walkthrough = ref(null)
const engines = computed(() => hasSamples.value
  ? [...(state.overview.engines || [])].filter(e => e.sampleSize > 0).sort((a,b) => b.score - a.score)
  : [])
const plan = computed(() => experiments.value?.plans?.[0])
const series = computed(() => experiments.value?.learning?.find(g => g.digest === plan.value?.digest))
const rounds = computed(() => series.value?.rounds || [])
const draft = computed(() => experiments.value?.history?.find(r => r.id === series.value?.readyId))
const details = id => ({name:'autopilot',query:{run:id}})
const count = key => rounds.value.filter(r=>r[key]).length
const statuses = { ACCEPT:'保留', REVERT:'回退', KEEP:'未确认' }
const questions = [
  ['回答里出现了品牌，就算推荐吗？', '回答可能在比较或排除某一选项时提到品牌。回答提及率是提到品牌的回答占全部回答的比例，每条回答只算一次。要判断是否被推荐，还要看原文、推荐理由和明确位次。'],
  ['为什么先冻结草案，再输入盲测题？', '先让 Agent 根据历史反馈选好策略、生成并冻结草案，再输入新题。这样 Agent 就无法针对这道题修改草案。系统还会检查新题与历史问题的相似度。'],
  ['本机盲测的提升能说明公网效果吗？', '本机盲测只比较指定资料下的回答。要观察公网变化，需要在公开发布后用相同问题、相同平台复测，对照原始回答和引用来源。'],
  ['在首页输入问题会直接调用模型吗？', '首页只读取已有记录。输入问题后可以先带到研究工作台，调整任务选项，点击「开始执行」后才会提交任务。']
]

// Keep the prompt out of the URL and discard it once the workbench has opened.
function openStudy() {
  const text = prompt.value.trim()
  if (!text) return
  async function enter() {
    state.researchDraft = { brandId:state.brand.id, text }
    try { await router.push({ name:'agent' }) }
    finally { state.researchDraft = null }
  }
  return props.guest ? requestLogin(enter) : enter()
}

const reduced = window.matchMedia('(prefers-reduced-motion: reduce)')
function jump(target) {
  const behavior = reduced.matches ? 'instant' : 'smooth'
  if (target) target.scrollIntoView({behavior, block:'start'})
  else window.scrollTo({top:0,behavior})
}

// Each section reveals once, without changing wheel, touch or keyboard scrolling.
const observer = 'IntersectionObserver' in window && new IntersectionObserver(entries => {
  for (const entry of entries) {
    if (!entry.isIntersecting) continue
    entry.target.classList.remove('awaiting')
    observer.unobserve(entry.target)
  }
}, { rootMargin: '0px 0px -5% 0px' })
const vReveal = {
  mounted(el) {
    if (!observer || reduced.matches) return
    el.classList.add('reveal', 'awaiting')
    observer.observe(el)
  },
  unmounted(el) { if (observer) observer.unobserve(el) }
}
onUnmounted(() => { if (observer) observer.disconnect() })

onMounted(async()=>{
  if(props.guest || !state.online || !state.brand)return
  try { experiments.value=await apiCall('/api/strategy/agent?brandId='+state.brand.id) }
  catch { failed.value=true }
})
</script>

<template>
  <section class="home-hero" aria-labelledby="home-title">
    <div class="hero-copy">
      <p class="eyebrow">{{ agentName }}</p>
      <h1 id="home-title">AI 会推荐<br><span>你的品牌吗？</span></h1>
      <p class="home-intro">{{ productName }} 追踪品牌在 AI 回答中的提及和排名。<br>让 Agent 找出缺口，补充证据，再用新题验证。</p>
      <div class="home-actions">
        <RouterLink class="open-agent" to="/autopilot">开始自主优化 <Icon name="arrow"/></RouterLink>
        <RouterLink class="home-link enter-studio" to="/agent">进入研究工作台 <Icon name="chevron"/></RouterLink>
      </div>
    </div>
    <div class="lens-art">
      <OpticalLens/>
    </div>
  </section>

  <div class="reading-progress" aria-hidden="true"></div>
  <div v-if="guest" class="explore wrap">
    <button type="button" @click="jump(walkthrough)">探索 Agent 工作流 <Icon name="down"/></button>
  </div>
  <section v-else class="snapshot wrap" aria-label="品牌表现">
    <RouterLink v-if="hasSamples" v-reveal to="/overview" class="summary-copy cascade">
      <div class="summary-name"><b>{{state.brand.name}} <Icon name="diagonal"/></b><span>{{state.date}}</span></div>
      <div><b>{{exposure.questions}}</b><span>监测问题</span></div>
      <div><b>{{exposure.answers}}</b><span>模型回答</span></div>
      <div><b>{{exposure.hits}}</b><span>提到该品牌</span></div>
      <div><strong>{{rate}}%</strong><span>回答提及率</span></div>
    </RouterLink>
    <div v-else class="empty-copy">
      <p v-if="!state.overview">暂时无法读取监测数据，请前往品牌总览刷新。</p>
      <p v-else-if="state.demo || state.overview.seedSample">当前工作台含演示样本，首页只展示真实监测结果。</p>
      <p v-else-if="state.questions.length">{{ state.brand.name }}已配置 {{ state.questions.length }} 个监测问题，本期还没有模型回答。</p>
      <p v-else>尚未配置监测问题。添加问题后即可开始采集。</p>
      <RouterLink class="home-link" to="/overview">查看品牌总览 <Icon name="chevron"/></RouterLink>
    </div>
    <button type="button" class="round-link" aria-label="向下查看 Agent 工作步骤" @click="jump(walkthrough)"><Icon name="down"/></button>
  </section>

  <section ref="walkthrough" class="chapter flow" aria-labelledby="flow-title">
    <div class="wrap">
      <div v-reveal class="center-copy">
        <h2 id="flow-title">看 Agent 如何<span>做决定</span></h2>
        <p>{{ rounds.length ? '回看最近一轮盲测，了解 Agent 如何选择策略、核对证据和处理草案。' : '从整理资料到复核推荐理由，逐步了解一次独立盲测。' }}</p>
      </div>
      <div v-reveal>
        <HomeWalkthrough :key="rounds.at(-1)?.id" :round="rounds.at(-1)" :plan="plan"/>
      </div>
    </div>
  </section>

  <section class="chapter split wrap" aria-labelledby="engines-title">
    <div v-reveal class="story">
      <div class="kicker"><Icon name="radar"/> 多平台监测</div>
      <h2 id="engines-title">同一个问题，<br>谁提到了<span>{{brandName}}</span>？</h2>
      <p>把同一组问题交给不同模型，看看哪些回答提到了品牌，哪些把竞品排在前面。点开原始回答，还能核对模型引用了哪些资料。</p>
      <RouterLink class="home-link" to="/monitoring">查看中立监测 <Icon name="chevron"/></RouterLink>
    </div>
    <div v-if="guest" v-reveal class="sheet guide-sheet">
      <h3>逐条核对模型回答</h3>
      <div class="guide-row"><Icon name="columns"/><div><b>跨平台对比</b><p>对照 DeepSeek、通义千问和本地模型的原始回答。</p></div></div>
      <div class="guide-row"><Icon name="trophy"/><div><b>推荐位次</b><p>区分明确排名、仅提到品牌和完全缺席。</p></div></div>
      <div class="guide-row"><Icon name="link"/><div><b>引用来源</b><p>沿着引用链接，核对回答依据的原文。</p></div></div>
    </div>
    <div v-else v-reveal class="sheet engine-sheet">
      <div class="sheet-head"><h3>引擎可见性</h3><span>{{ state.date }}</span></div>
      <template v-if="engines.length">
        <p>按问题统计，满分 100 分</p>
        <div class="engine" v-for="(engine,i) in engines" :key="engine.name">
          <b>{{engine.name}}</b><span>{{engine.sampleSize}} 条回答</span>
          <div class="meter" aria-hidden="true"><i :style="{width:Math.min(100,Math.max(0,engine.score))+'%',transitionDelay:(.14+Math.min(i,6)*.07)+'s'}"></i></div>
          <strong>{{engine.score}}</strong>
        </div>
      </template>
      <p v-else>有真实回答后，这里会按平台展示回答数量和可见性得分。可以先去中立监测选择引擎、设置问题。</p>
    </div>
  </section>

  <section class="chapter learning" aria-labelledby="trial-title">
    <div class="wrap split">
      <div v-reveal class="story">
        <div class="kicker"><Icon name="flask"/> 独立盲测</div>
        <h2 id="trial-title">排名上升了，<br>该<span>保留改动</span>吗？</h2>
        <p>提及可能出现在排除理由中。Agent 会检查推荐依据，记录每轮得失，再用这些反馈调整下一轮策略。</p>
        <p>本机结果只反映指定资料下的变化，公网表现需要单独复测。</p>
        <RouterLink class="home-link" to="/field">查看公网验证 <Icon name="chevron"/></RouterLink>
      </div>
      <div v-if="guest" v-reveal class="sheet guide-sheet">
        <h3>草案的三种去向</h3>
        <div class="guide-row"><Icon name="circleCheck"/><div><b>保留草案</b><p>新题表现改善，推荐依据也通过了复核。</p></div></div>
        <div class="guide-row"><Icon name="compare"/><div><b>维持原稿</b><p>没有确认增益时，保留当前版本。</p></div></div>
        <div class="guide-row"><Icon name="rollback"/><div><b>撤回改动</b><p>推荐依据不足或表现退步，记录原因供后续实验参考。</p></div></div>
      </div>
      <div v-else v-reveal class="sheet trial-sheet-home">
        <div class="sheet-head"><h3>{{plan?.vehicle}} 本机实验</h3><RouterLink class="home-link" to="/autopilot">全部实验 <Icon name="chevron"/></RouterLink></div>
        <template v-if="rounds.length">
          <div class="trial-counts">
            <div><strong>{{rounds.length}}</strong><span>已完成轮次</span></div>
            <div><strong>{{count('brandBefore')}} <Icon name="arrow"/> {{count('brandAfter')}}</strong><span>品牌提及题数</span></div>
            <div><strong>{{rounds.filter(r=>r.action==='ACCEPT').length}}</strong><span>保留草案次数</span></div>
          </div>
          <RouterLink v-for="r in rounds.slice(-3).reverse()" :key="r.id" :to="details(r.id)" class="recent-round">
            <span>第 {{r.roundNo}} 轮</span>
            <div><b>{{r.question}}</b><small>{{toolLabel(r.tools)}}</small></div>
            <span class="judgment" :class="r.action">{{statuses[r.action] || outcomes[r.action]}}</span>
            <Icon name="chevron"/>
          </RouterLink>
        </template>
        <RouterLink v-if="series?.readyId" class="resume-study" :to="details(series.readyId)">
          <Icon name="lock"/><span>第 {{draft?.roundNo || rounds.length+1}} 轮草案已冻结</span>
          <b>继续验证 <Icon name="arrow"/></b>
        </RouterLink>
        <p v-else-if="failed">暂时无法读取记录，请在自主优化中重试。</p>
        <RouterLink v-else-if="experiments" class="resume-study" to="/autopilot">
          {{experiments.busy?'查看运行中的实验':series?'准备下一轮盲测':'准备实验资料'}} <Icon name="arrow"/>
        </RouterLink>
        <p v-else>{{state.online?'正在读取实验记录…':'连接工作台后查看独立盲测。'}}</p>
      </div>
    </div>
  </section>

  <section class="chapter home-tools" aria-labelledby="tools-title">
    <div class="wrap">
      <div v-reveal class="center-copy">
        <h2 id="tools-title">今天，想让 <span>Agent</span> 研究什么？</h2>
        <p>输入你的问题，或者从下面的任务开始。</p>
      </div>
      <form v-reveal class="ask" @submit.prevent="openStudy">
        <textarea v-model="prompt" aria-label="输入研究问题" aria-describedby="ask-hint" maxlength="800" rows="2"
                  :placeholder="'哪些问题里，竞品获得了推荐，'+brandName+' 却没有上榜？'"
                  @keydown.ctrl.enter.prevent="!$event.isComposing && openStudy()"></textarea>
        <div><small id="ask-hint">{{guest ? '登录后可继续编辑' : '进入工作台后确认执行'}}</small>
          <button type="submit" :disabled="!prompt.trim()">带入工作台 <Icon name="arrow"/></button>
        </div>
      </form>
      <div class="jobs cascade" v-reveal>
        <RouterLink v-for="item in features" :key="item.title" :to="item.to" class="home-tool">
          <Icon class="job-glyph" :name="item.icon"/>
          <span><b>{{item.title}}</b><small>{{item.text}}</small></span>
          <span class="job-arrow"><Icon name="diagonal"/></span>
        </RouterLink>
      </div>
      <RouterLink class="home-link history" :to="{name:'agent',query:{history:'latest'}}">历史任务 <Icon name="chevron"/></RouterLink>
    </div>
  </section>

  <section v-reveal class="chapter wrap faq" aria-labelledby="faq-title">
    <h2 id="faq-title">常见问题</h2>
    <div>
      <details v-for="[q,a] in questions" :key="q">
        <summary>{{ q }} <Icon name="plus"/></summary>
        <p>{{ a }}</p>
      </details>
    </div>
  </section>
  <footer class="wrap end">
    <LensMark/>
    <button type="button" class="home-link" @click="jump()">回到顶部 <Icon name="up"/></button>
  </footer>
</template>

<style scoped>
a{text-decoration:none}
.home-hero,.jobs,.recent-round{display:grid;align-items:center}
.home-hero{
  width:min(70rem,100% - 2 * var(--gutter));margin-inline:auto;
  grid-template-columns:1fr 1fr;gap:2%;padding:clamp(2.75rem,4.8vw,5.8rem) 0 clamp(2rem,3vw,3.5rem)
}
.hero-copy{padding:.5rem 0;min-width:0}
.eyebrow{margin:0 0 1.18rem;color:var(--muted);font:600 clamp(1.06rem,1.45vw,1.34rem)/1.25 var(--numbers);letter-spacing:-.02em}
h1{font-weight:720;margin:0;font-size:clamp(3.15rem,5.55vw,5rem);line-height:1.16;letter-spacing:-.055em}
@supports (background-clip:text){
  @media(forced-colors:none){
    h1 span{background:linear-gradient(112deg,var(--ink) 15%,var(--subtle));background-clip:text;color:transparent}
  }
}
.home-intro{font-size:clamp(.98rem,1.3vw,1.15rem);line-height:1.75;margin:1.45rem 0 2rem;color:var(--muted);text-wrap:pretty}
.home-actions,.home-link,.open-agent,.trial-counts,.resume-study,.resume-study b,.trial-counts strong{display:flex;align-items:center}
.home-actions{gap:clamp(.65rem,1vw,1rem);flex-wrap:wrap}
.home-actions a,.ask button{
  font-size:1rem;font-weight:550;min-height:3.2rem;gap:.55rem;
  border-radius:var(--pill);padding:.82rem 1.35rem;
  transition:transform .26s cubic-bezier(.2,.8,.2,1),box-shadow .25s
}
.open-agent,.ask button:enabled{
  background:var(--glass-action);color:white;
  box-shadow:inset 0 1px 2px #ffffff4d,0 3px 6px #00000016,0 8px 18px -7px #0002
}
.home-link{gap:.22rem;font-size:.94rem;color:var(--primary);min-height:max(44px,2.75rem)}
.home-link .icon{width:1em;height:1em}
.home-actions .home-link{color:var(--ink);background:var(--glass-control);box-shadow:var(--glass-shadow)}
.home-link:not(.enter-studio):hover{text-decoration:underline;text-underline-offset:4px}
.home-actions .icon,.ask button .icon,.story a .icon,.end .icon{transition:transform .25s}
.home-actions a:is(:hover,:focus-visible),.ask button:enabled:hover{transform:translateY(-2px);box-shadow:var(--shadow-lg)}
.home-actions a:active,.ask button:enabled:active{transform:scale(.97)}
.home-actions a:is(:hover,:focus-visible) .icon,.ask button:enabled:hover .icon,.story a:hover .icon{transform:translateX(3px)}
.end button:hover .icon{transform:translateY(-3px)}

.lens-art{position:relative;min-width:0;aspect-ratio:1.11}
.optical-lens{width:100%;height:100%}
.explore{display:flex;justify-content:center;padding:0 0 clamp(3rem,3.6vw,3.5rem)}
.explore button{display:inline-flex;align-items:center;gap:.65rem;border:none;background:none;color:var(--muted);min-height:44px;font-size:.9rem}
.explore button:hover{color:var(--primary)}
.explore .icon{width:1.05rem;height:1.05rem;transition:transform .25s}
.explore button:hover .icon{transform:translateY(3px)}
.guide-sheet h3{margin:0 0 1rem}
.guide-row{display:flex;gap:1rem;padding:1.15rem 0;align-items:flex-start}
.guide-row+.guide-row{border-top:1px solid var(--line)}
.guide-row:last-child{padding-bottom:0}
.guide-row .icon{color:var(--primary);background:var(--primary-soft);border-radius:.85rem;width:2.65rem;height:2.65rem;padding:.63rem}
.guide-row b{font-size:1.02rem;font-weight:570}
.guide-row p{margin:.35rem 0 0;font-size:.93rem}
.wrap{width:min(70rem,100% - 2 * var(--gutter));margin-inline:auto}
.chapter{padding-block:clamp(4rem,7vw,7rem);scroll-margin-top:calc(var(--bar-height) + env(safe-area-inset-top))}
.chapter h2{font-size:clamp(2rem,3.3vw,3.1rem);letter-spacing:-.045em;line-height:1.25;font-weight:680;color:var(--ink);margin:0;text-wrap:balance}
.chapter h2 span{color:var(--primary)}
.chapter p,.empty-copy p{margin:0;color:var(--muted);font-size:clamp(1rem,1.3vw,1.13rem);line-height:1.78;text-wrap:pretty}
.center-copy{text-align:center}
.center-copy p{margin-top:1rem;text-wrap:balance}
.snapshot,.summary-name b,.round-link,.kicker,.sheet-head,.ask>div,.ask button,summary,.end{display:flex;align-items:center}
.snapshot,.sheet,.ask,.home-tool,.faq>div{
  border:1px solid var(--glass-stroke);border-radius:1.75rem;
  background:linear-gradient(130deg,var(--glass-raised),var(--glass-subtle));
  box-shadow:var(--glass-shadow);-webkit-backdrop-filter:var(--glass-blur);backdrop-filter:var(--glass-blur)
}
.snapshot{gap:3%;padding:1.7rem clamp(1.25rem,3vw,3rem);margin-bottom:2rem}
.summary-copy{flex:1;display:grid;grid-template-columns:1.2fr repeat(4,1fr);align-items:center;gap:.4rem;text-align:center}
.summary-copy>div{display:grid;gap:.5rem;overflow-wrap:anywhere}
.summary-copy b,.summary-copy strong{font:640 clamp(1.9rem,2.9vw,2.65rem)/1.15 var(--numbers);letter-spacing:-.04em}
.summary-copy strong,.summary-copy:hover b{color:var(--primary)}
.summary-copy span{color:var(--muted);font-size:.91rem}
.summary-name{text-align:left}
.summary-name b{gap:.42rem;letter-spacing:-.02em;font:620 clamp(1.2rem,1.6vw,1.5rem)/1.5 var(--font)}
.summary-name .icon{width:1rem;height:1rem;color:var(--primary)}
.empty-copy{flex:1;display:flex;align-items:center;justify-content:space-between;gap:.5rem;flex-wrap:wrap}
.empty-copy p{font-size:1rem}
.empty-copy .home-link{font-weight:560}
.round-link{border-radius:50%;border:1px solid var(--line);width:46px;height:46px;color:var(--ink);background:var(--glass-control);justify-content:center;transition:background .25s}
.round-link .icon{width:1.35rem;height:1.35rem;transition:transform .25s}
.round-link:hover{background:var(--primary-soft);color:var(--primary)}
.round-link:hover .icon{transform:translateY(3px)}

.flow,.learning{background:linear-gradient(transparent,var(--surface-soft) 25%,var(--glass-shade) 72%,transparent)}
.flow{padding-block:clamp(3rem,8vh,6rem);scroll-margin-top:calc(var(--bar-height) - 1.75rem + env(safe-area-inset-top))}
@media(min-width:833px) and (max-height:850px){
  .flow{padding-block:clamp(2rem,5vh,2.75rem)}
  .flow h2{font-size:2.4rem}
  .flow .center-copy p{font-size:1rem;margin-top:.68rem}
}
.split{display:grid;grid-template-columns: .85fr 1.15fr;align-items:center;gap:clamp(2rem,6.7vw,6.5rem)}
.story,.sheet{min-width:0;overflow-wrap:anywhere}
.story h2{font-size:clamp(2rem,3vw,2.8rem)}
.story p{font-size:clamp(.96rem,1.24vw,1.08rem);margin:1.15rem 0 .7rem}
.story p+p{margin-top:0}
.story .home-link{width:fit-content;font-size:1rem;font-weight:530}
.kicker{font-size:.96rem;font-weight:560;color:var(--primary);gap:.46rem;margin-bottom:1rem}
.kicker .icon{width:1.28rem;height:1.28rem}
.sheet{padding:clamp(1.5rem,2.6vw,2.3rem)}
.sheet-head,.end,summary,.ask>div{justify-content:space-between;gap:.6rem}
.sheet h3{margin:0;letter-spacing:-.03em;font-size:1.3rem;line-height:1.35;font-weight:620}
.sheet .sheet-head span,.sheet p,.engine span{font-size:.85rem;color:var(--muted)}
.sheet p{margin:.32rem 0 .96rem}
.engine{display:grid;align-items:center;grid-template-columns:minmax(0,1.45fr) auto minmax(3rem,1fr) 2rem;gap:1rem;min-height:2.85rem}
.engine+.engine{border-top:1px solid var(--line)}
.engine b{font-size:.9rem;font-weight:510}
.engine span,.engine strong{text-align:right;font-variant-numeric:tabular-nums}
.engine strong{font:620 1.05rem var(--numbers)}
.meter{border-radius:var(--pill);height:.53rem;background:var(--primary-soft)}
.meter i{display:block;border-radius:inherit;height:100%;background:linear-gradient(90deg,var(--accent-graphic),var(--accent));transform-origin:left}
.learning .split{grid-template-columns:1.15fr .85fr}
.learning .story{order:2}
.trial-counts{margin:1.2rem 0 1.55rem;gap:4%}
.trial-counts>div{flex:1;display:grid;gap:6px;font-size:.8rem;color:var(--muted)}
.trial-counts>div+div{border-left:1px solid var(--line);padding-left:5%}
.trial-counts strong{font:620 clamp(1.4rem,2.5cqw,1.85rem)/1.2 var(--numbers);letter-spacing:-.035em;gap:.5rem;color:var(--ink)}
.trial-counts .icon{color:var(--muted)}
.resume-study{background:var(--bg-grouped);padding:.8rem .9rem;font-size:.84rem;border-radius:12px;gap:.55rem;flex-wrap:wrap;margin-top:.85rem}
.resume-study .icon{width:16px;height:16px}
.resume-study b{margin-left:auto;font-weight:550;color:var(--primary);gap:.4rem}
.resume-study:hover{background:var(--primary-soft)}
.recent-round{grid-template-columns:3.75rem minmax(0,1fr) auto auto;padding:.85rem 0;gap:.7rem;border-top:1px solid var(--line)}
.recent-round>span:first-child,.recent-round small{color:var(--muted);font-size:.8rem}
.recent-round b{font-weight:550;display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;font-size:.92rem;margin-bottom:.23rem}
.recent-round:hover b{color:var(--primary)}
.recent-round .icon{width:.9rem;color:var(--muted)}
.judgment{background:var(--surface-soft);color:var(--muted);font-size:.78rem;padding:.27rem .72rem;border-radius:var(--pill)}
.ACCEPT{background:var(--teal-soft);color:var(--teal)}
.REVERT{background:var(--orange-soft);color:var(--orange)}

.ask{max-width:48rem;margin:2.2rem auto 3rem;padding:1.2rem 1.3rem 1rem;transition:box-shadow .25s,border-color .25s}
.ask:focus-within{border-color:var(--muted);box-shadow:var(--shadow-lg)}
.ask textarea{
  display:block;resize:none;field-sizing:content;width:100%;padding:.25rem .3rem;
  min-height:4.3rem;max-height:14rem;background:none;color:var(--ink);
  border:none;outline:0;font:400 1.04rem/1.6 var(--font)
}
.ask textarea::placeholder{color:var(--placeholder)}
.ask>div{margin:.65rem 0 0 .3rem}
.ask small{font-size:.84rem;color:var(--muted)}
.ask button{font-size:.92rem;min-height:44px;border:none;padding:.6rem 1.2rem;flex:none}
.ask button:disabled{background:var(--bg-grouped);color:var(--muted)}
.home-tools .wrap .history{display:flex;width:max-content;margin:1.65rem auto 0}
.jobs{grid-template-columns:repeat(3,minmax(0,1fr));gap:clamp(1rem,1.35vw,1.4rem);margin-top:1.3rem}
.home-tool{position:relative;padding:clamp(1.3rem,2.1vw,2rem);align-self:stretch;transition:translate .26s ease,box-shadow .26s ease}
.home-tool:is(:hover,:focus-visible){translate:0 -3px;box-shadow:var(--shadow-lg)}
.home-tool .job-glyph{display:block;width:1.95rem;height:1.95rem;margin:.18rem 0 1.5rem;color:var(--primary);stroke-width:1.6}
.job-arrow{position:absolute;top:1.45rem;right:1.45rem;background:var(--fill-2);border-radius:50%;width:2.15rem;aspect-ratio:1;display:grid;place-items:center;transition:color .2s,background-color .2s}
.home-tool:is(:hover,:focus-visible) .job-arrow{background:var(--ink);color:var(--surface)}
.home-tool b{display:block;line-height:1.45;font-size:clamp(1.23rem,1.7vw,1.5rem);font-weight:650;letter-spacing:-.03em}
.home-tool small{display:block;margin:.42rem 0 0;line-height:1.65;color:var(--muted);font-size:clamp(.94rem,1.15vw,1rem);text-wrap:balance}

.faq{display:grid;grid-template-columns:1fr 2fr;gap:2rem;padding-top:1rem}
.faq>div{padding:0 clamp(1.1rem,2.4vw,2.25rem)}
.faq h2{font-size:clamp(1.8rem,2.65vw,2.45rem)}
.faq details+details{border-top:1px solid var(--line)}
.faq summary{list-style:none;cursor:pointer;font-size:clamp(1rem,1.45vw,1.16rem);padding:1.32rem 0;font-weight:540;line-height:1.55}
summary::-webkit-details-marker{display:none}
summary:hover{color:var(--primary)}
summary .icon{flex:none;width:1.3rem;height:1.3rem;transition:transform .24s}
details[open] .icon{transform:rotate(45deg)}
@supports (interpolate-size:allow-keywords){
  details::details-content{
    interpolate-size:allow-keywords;block-size:0;overflow:clip;opacity:0;
    transition:block-size .3s ease,opacity .24s,content-visibility .3s allow-discrete
  }
  details[open]::details-content{block-size:auto;opacity:1}
}
.faq p{padding:0 2rem 1.32rem 0;font-size:.97rem}
.end{border-top:1px solid var(--line);padding:1.35rem 0;color:var(--muted)}
.end .imprint{font-size:1rem}
.end button{border:0;background:none;font-size:.9rem;padding:0 .2rem}

@media(prefers-reduced-transparency:reduce),(prefers-contrast:more){
  .snapshot,.sheet,.ask,.home-tool,.faq>div{background:var(--surface);backdrop-filter:none}
}
@media screen and (prefers-reduced-motion:no-preference){
  .hero-copy>*,.lens-art,.explore,.snapshot{animation:hero-enter .65s cubic-bezier(.2,.8,.25,1) backwards}
  .hero-copy h1{animation-delay:.05s}
  .home-intro,.lens-art{animation-delay:.12s}
  .home-actions{animation-delay:.18s}
  .explore,.snapshot{animation-delay:.25s}
  @keyframes hero-enter{from{opacity:0;translate:0 14px}}
  .reveal,.cascade>*{transition:opacity .58s ease,transform .58s cubic-bezier(.22,.68,.26,1),box-shadow .24s,translate .26s}
  .awaiting:not(:focus-within),.cascade.awaiting:not(:focus-within)>*{opacity:0;transform:translateY(22px)}
  .cascade.reveal{transform:none;transition:none;opacity:1}
  .cascade:not(:focus-within)>:nth-child(2){transition-delay:.07s}
  .cascade:not(:focus-within)>:nth-child(3){transition-delay:.14s}
  .cascade:not(:focus-within)>:nth-child(4){transition-delay:.21s}
  .cascade:not(:focus-within)>:nth-child(5){transition-delay:.28s}
  .cascade .home-tool:hover{transition-delay:0s}
  .reveal:focus-within,.reveal:focus-within>*{transition:none}
  .engine-sheet .meter i{transition:transform .85s cubic-bezier(.2,.7,.24,1)}
  .engine-sheet.awaiting .meter i{transform:scaleX(0)}
  @supports (animation-timeline:scroll()){
    .reading-progress{height:2px;background:var(--accent-graphic);position:fixed;inset:auto 0 0;pointer-events:none;z-index:33;transform-origin:left;animation:read-page linear both;animation-timeline:scroll(root block)}
    @keyframes read-page{from{transform:scaleX(0)}to{transform:scaleX(1)}}
  }
}
@container work (max-width:62rem){
  .home-actions{gap:.65rem}
  .home-actions a{font-size:.94rem;padding:.76rem 1rem;gap:.4rem}
  .home-hero{grid-template-columns:1.05fr 1fr}
  .trial-counts{gap:3%}
  .engine{gap:.65rem;grid-template-columns:minmax(0,1.55fr) auto minmax(2rem,.85fr) 2rem}
  .sheet{padding:1.25rem}
  .recent-round{grid-template-columns:minmax(0,1fr) auto auto;gap:.6rem}
  .recent-round>span:first-child{display:none}
  .split,.learning .split{gap:2rem}
}
@container work (max-width:52rem){
  .split,.learning .split,.faq{grid-template-columns:minmax(0,1fr)}
  .story{max-width:35rem}
  .learning .story{order:0}
  .story br{display:none}
  .sheet{padding:1.65rem}
  .faq{gap:1.1rem}
}
@container work (max-width:48rem){
  .home-hero{grid-template-columns:1fr;padding-block:2.65rem 1.5rem;text-align:center;gap:1.6rem;justify-items:center}
  .eyebrow{margin-bottom:.82rem;font-size:1.12rem}
  h1{font-size:clamp(2.9rem,12.6cqw,3.95rem)}
  .home-intro{font-size:clamp(.83rem,3.85cqw,1.03rem);margin:1.1rem auto 1.25rem}
  .home-actions{justify-content:center}
  .home-actions a{min-height:46px;font-size:.93rem}
  .lens-art{width:clamp(16rem,83%,22rem)}
  .chapter{padding-block:3.5rem}
  .chapter h2{font-size:clamp(1.72rem,6.45cqw,2rem)}
  .chapter .center-copy p,.story p{font-size:.94rem;margin-top:.78rem}
  .snapshot{position:relative;padding:1rem 1rem 1.35rem;margin-bottom:0}
  .empty-copy{gap:0}
  .empty-copy p{font-size:.88rem}
  .summary-copy{grid-template-columns:repeat(4,minmax(0,1fr));gap:.48rem}
  .summary-copy>div{gap:.36rem}
  .summary-copy b,.summary-copy strong{font-size:clamp(1.4rem,5.6cqw,1.85rem)}
  .summary-copy span{font-size:clamp(.75rem,2.8cqw,.9rem)}
  .summary-copy .summary-name{grid-column:1/-1;display:flex;align-items:center;gap:.8rem;text-align:left;min-height:46px;padding-right:3rem;margin-bottom:.85rem}
  .summary-name b{font-size:1.1rem;min-width:0}
  .summary-name span{flex-shrink:0}
  .summary-copy+.round-link{position:absolute;right:1rem;top:1rem}
  .jobs{grid-template-columns:1fr;gap:.8rem;margin-top:.96rem}
  .home-tool{display:flex;align-items:center;gap:.94rem;border-radius:1.3rem;padding:1.25rem 1rem}
  .home-tool .job-glyph{width:1.6rem;height:1.6rem;flex:none;margin:0}
  .job-arrow{position:static;flex:none;margin-left:auto;background:none;width:1.2rem}
  .home-tool b{font-size:1.08rem}
  .home-tool small{font-size:.86rem;margin-top:.2rem}
  .trial-counts strong{font-size:1.35rem}
  .ask{margin:1.6rem auto 1.9rem;padding:1rem}
}
@container work (max-width:32rem){
  .story br{display:initial}
  .sheet{padding:1.2rem;border-radius:1.2rem}
  .sheet h3{font-size:1.1rem}
  .sheet .home-link{font-size:.83rem}
  .engine{grid-template-columns:1fr auto;gap:.5rem;padding-block:.6rem}
  .engine span{font-size:.78rem}
  .engine strong{font-size:.9rem}
  .trial-counts>div{font-size:.75rem}
  .resume-study{font-size:.79rem;padding:.7rem;gap:.42rem}
  .ask>div{margin-left:0}
  .ask small{font-size:.76rem}
  .ask button{font-size:.84rem;padding:.52rem .88rem;gap:.32rem}
}
@container work (max-width:24rem){
  .home-hero{padding-top:1.7rem}
  .home-actions{gap:.5rem}
  .home-actions a{font-size:.82rem;padding-inline:.68rem;gap:.28rem}
  .home-tool{gap:.65rem;padding:1rem .75rem}
  .summary-copy{grid-template-columns:repeat(2,1fr);row-gap:1rem}
  .summary-copy .summary-name{margin-bottom:0}
  .trial-counts strong{gap:.25rem;font-size:1.18rem}
  .trial-counts strong .icon{width:1rem}
  .sheet{padding:1rem .85rem}
  .recent-round{gap:.45rem}
  .trial-counts{margin-top:.7rem}
  .chapter h2{font-size:1.55rem}
}
</style>
