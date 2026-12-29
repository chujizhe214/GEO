<script setup>
import AgentMonitoring from './AgentMonitoring.vue'
import WorkspaceScenarios from '@/components/WorkspaceScenarios.vue'
import { computed, nextTick, ref } from 'vue'
import { state, canOperate } from '@/store'
import { displayTime } from '@/lib/format'
import { comparison, draftTools, names, outcomes, stages, toolLabel, useAutopilot } from '@/lib/useAutopilot'
import Icon from '@/components/Icon.vue'
import OpticalLens from '@/components/OpticalLens.vue'
import StrategyResult from './StrategyResult.vue'
import AgentReview from './AgentReview.vue'
import AgentPolicy from './AgentPolicy.vue'
import AgentRounds from './AgentRounds.vue'

const { home, planId, plan, run, report, busy, working, loading, question, error, parent, panel, active, latest,
  canVerify, refresh, open, prepareBlind, start, learning, freeze } = useAutopilot()
const prompt = ref(null)
const trial = computed(() => report.value && comparison(run.value, report.value))
const isFreeze = computed(() => run.value?.learning && !run.value.parentId)
const currentRound = computed(() => learning.value?.rounds.find(r => r.id === run.value?.id))
const canContinue = computed(() => canOperate() && run.value?.finishedAt && run.value.parentId &&
  run.value.digest === plan.value?.digest && (learning.value?.readyId || ['ACCEPT','REVERT','KEEP'].includes(run.value.action)))
const steps = computed(() => {
  if (isFreeze.value) return {2:'学习与决策',3:'草案对照',4:'冻结结果'}
  if (run.value?.parentId) return report.value?.policy
    ? {1:'新题检查',2:'冻结决策',3:'冻结草案',4:'验证结果'}
    : {1:'新题检查',3:'冻结草案',4:'验证结果'}
  return {1:'需求分析',2:'策略决策',3:'知识优化',4:'验证结果'}
})
const links = computed(() => {
  const children = home.value?.history.filter(t => t.parentId === run.value?.id) || []
  const completed = learning.value?.rounds.find(t => t.parentId === run.value?.id)
  return completed && !children.some(t => t.id === completed.id) ? [completed, ...children] : children
})
const verified = computed(() => home.value?.history.filter(t => t.parentId && ['ACCEPT','REVERT','KEEP'].includes(t.action)) || [])
const total = action => verified.value.filter(t => t.action === action).length
const ready = computed(() => !busy.value && question.value.trim().length >= 4)
const ideas = [
  ['STRUCTURE','按属性与条件拆分资料','layers'], ['SEMANTIC','把日常说法关联到产品属性','network'],
  ['SOURCE','核对引用来源和时间','link'], ['SITE','把官网原文整理为常见问答','globe'], ['RIVAL','分析竞品被提及时的比较维度','compare']
]
function enterBlind() {
  prepareBlind()
  nextTick(() => prompt.value?.focus())
}
async function editQuestion() {
  const original = run.value.question
  await open(0)
  question.value = original
  nextTick(() => prompt.value?.focus())
}
function chooseStage(n) {
  panel.value = Number(n) === latest.value && !run.value.finishedAt ? 0 : Number(n)
  if (window.scrollY > 100) window.scrollTo({top:0, behavior:'instant'})
}
</script>

<template>
  <div class="research strategy autopilot">
    <header class="auto-head">
      <div><h1>Agent 自主优化</h1>
        <p v-if="!run && !parent" class="auto-subtitle">用一道题探索优化方案，或先锁定草案，再用新题独立验证。</p></div>
      <div class="auto-actions">
        <RouterLink v-if="plan" class="button" :to="{name:'defense',query:{brand:state.brand.name,plan:plan.id,mode:'lineup'}}">多型号选型</RouterLink>
        <RouterLink class="button" :to="{name:'defense',query:{brand:state.brand.name,plan:plan?.id}}"><Icon name="expand"/>现场答辩</RouterLink>
        <select v-if="home?.history.length" class="select run-picker" aria-label="查看优化记录"
                :value="run?.id || 0" :disabled="busy" @change="open(Number($event.target.value))">
          <option value="0">历史实验 · {{home.history.length}}</option>
          <option v-if="run && !home.history.some(r=>r.id===run.id)" :value="run.id">#{{run.id}}　{{run.question}}</option>
          <option v-for="r in home.history" :value="r.id" :key="r.id">
            #{{r.id}}　{{r.learning?'第 '+r.roundNo+' 轮 · ':''}}{{r.parentId?'盲测':r.learning?'学习':'探索'}} · {{outcomes[r.action] || '运行中'}}　{{r.learning && !r.parentId?'':r.question}}
          </option>
        </select>
        <button v-if="run || parent" class="button" :disabled="busy" @click="open(0)"><Icon name="plus"/>新问题</button>
      </div>
    </header>
    <div v-if="error" role="alert" class="problem">
      {{error}} <button v-if="!parent" class="plain" @click="error='';refresh(run?.id,true)">重新读取</button>
    </div>
    <div v-if="loading || (!home && !error)" class="paper" role="status">{{loading?'正在读取实验记录…':'正在核对工作台资料…'}}</div>
    <template v-else-if="home && !plan && !run">
    <section class="paper">
      <h3>请先为{{state.brand.name}}准备可核查的资料</h3>
      <p>完成<RouterLink to="/rewrite">循证改写</RouterLink>后，点击「冻结资料并进入自主优化」，即可开始首轮盲测。</p>
    </section>
    <WorkspaceScenarios/>
    </template>
    <template v-else-if="plan && !run">
      <div class="session-grid" :class="{'is-blind':parent}">
        <section class="ask-panel">
          <div class="auto-line source-picker">
            <div class="origin"><Icon :name="parent?'lock':'database'"/> {{state.brand.name}} · {{plan.vehicle}}　{{parent?'冻结草案 #'+parent.id:'资料快照 #'+plan.study}}</div>
            <button v-if="parent" class="plain" @click="open(parent.id)">返回原实验</button>
            <select v-else-if="home.plans.length>1" class="select" aria-label="选择资料" v-model="planId" :disabled="busy">
              <option v-for="p in home.plans" :value="p.id" :key="p.id">{{p.vehicle}} · 改写 #{{p.study}}</option>
            </select>
          </div>
          <template v-if="parent">
            <h2>{{parent.learning?'第 '+parent.roundNo+' 轮 · ':''}}出一道独立新题</h2>
            <p class="lede">已锁定草案 {{parent.draftHash.slice(0,12)}}。请换个需求，不点名目标品牌或产品。Agent 只验证，不会用新题改稿。</p>
          </template>
          <h2 v-else>{{canOperate()?'单题探索':'探索记录'}}</h2>
          <div v-if="canOperate()" class="auto-prompt">
            <textarea ref="prompt" id="auto-question" v-model="question" maxlength="500" rows="3" :disabled="busy"
              aria-label="输入实验问题" placeholder="描述使用场景、预算和需要核实的条件…"
              @keydown.ctrl.enter.prevent="ready && !$event.isComposing && start(true)"></textarea>
            <div class="auto-line">
              <small>{{question.length}} / 500　·　{{parent?'最多 3 次':'含重新规划最多 5 次'}} DeepSeek 请求</small>
              <div class="auto-actions">
                <button v-if="!parent" class="button local" :disabled="!ready" @click="start(false)">只测本机检索</button>
                <button class="button execute" :class="parent?'primary':'dark'" :disabled="!ready" @click="start(true)">
                  {{working==='question'?'提交中…':parent?'开始独立验证':'开始自主优化'}}<Icon name="arrow"/>
                </button>
              </div>
            </div>
          </div>
          <p v-else class="lede">当前账号可查看历史实验，启动新实验需要运营权限。</p>
          <p v-if="busy && !working" role="status">工作台已有实验运行中，完成后可继续。</p>
        </section>
        <section v-if="!parent" class="learn-start">
          <OpticalLens dark/>
          <div class="learn-tag"><Icon name="orbit"/>多轮学习</div>
          <h2 v-if="learning?.readyId">第 {{(learning.rounds.length || 0)+1}} 轮待验证</h2>
          <h2 v-else>{{learning?.rounds.length?'学习下一轮策略':'冻结第一轮草案'}}</h2>
          <p v-if="learning?.readyId">Agent 已根据历史反馈选择策略并冻结草案。用未出现过的新问题检验效果。</p>
          <p v-else>Agent 将比较单项和组合策略，先锁定草案，再等待你出题。</p>
          <div class="learn-flow"><span>读取反馈</span><Icon name="chevron"/><span>冻结方案</span><Icon name="chevron"/><span>新题盲测</span></div>
          <button v-if="learning?.readyId" class="button primary resume" :disabled="busy" @click="open(learning.readyId)">
            <Icon name="lock"/>查看待验证草案 #{{learning.readyId}}
          </button>
          <button v-else-if="canOperate()" class="button primary freeze" :disabled="busy" @click="freeze">
            <Icon name="lock"/>{{working==='freeze'?'正在提交…':learning?.rounds.length?'学习反馈并冻结下一轮':'冻结首轮草案'}}
          </button>
        </section>
      </div>
      <div v-if="!parent && learning?.rounds.length" class="learning-review">
        <AgentRounds :key="plan.digest" :rounds="learning.rounds" :vehicle="plan.vehicle" :busy="busy" @open="open"/>
      </div>
      <AgentMonitoring v-if="!parent" :plan="plan"/>
      <section class="agent-library">
        <div class="auto-line">
          <h3>实验资料</h3>
          <RouterLink v-if="!parent" :to="'/rewrite?study='+plan.study">查看选品和改写依据 →</RouterLink>
          <div class="source-line">
            <span>{{plan.corpus}} 条网页摘录</span><span>{{plan.facts}} 条带出处的原文</span>
            <span>{{plan.observations}} 条历史回答</span><span>每组取前 {{plan.k}} 条</span>
          </div>
        </div>
        <div v-if="!parent" class="tools">
          <div v-for="[key,help,icon] in ideas" :key="key">
            <Icon :name="icon"/><b>{{names[key]}}</b><p>{{help}}</p>
          </div>
        </div>
      </section>
      <p class="scope" v-if="!parent">冻结草案和本机检索均不调用回答模型。独立盲测和单题探索使用真实模型，证据不足时会保留原稿。</p>
      <p class="scope" v-else>检查历史题、题库和目标名称。与历史问题的语义相似度达到 0.95 时，停止验证。一次验证只代表这道题。</p>
      <details v-if="!parent && verified.length" class="validation-list">
        <summary>最近 {{home.history.length}} 条记录中有 {{verified.length}} 次独立验证　·　保留 {{total('ACCEPT')}}　回退 {{total('REVERT')}}　未确认增益 {{total('KEEP')}}</summary>
        <p class="scope">这些新题可能来自不同草案，每次结果只对应当时的资料和问题。</p>
        <button v-for="item in verified" :key="item.id" type="button" :disabled="busy" @click="open(item.id)">
          <b>#{{item.id}}　{{outcomes[item.action]}}</b><span>{{item.question}}</span><Icon name="chevron"/>
        </button>
      </details>
    </template>

    <template v-if="run && report">
      <section class="run-head">
        <div class="auto-line">
          <div class="run-origin">
            <strong>#{{run.id}}　{{run.learning?'第 '+run.roundNo+' 轮 · ':''}}{{run.parentId?'独立验证':isFreeze?'多轮学习':run.live?'同题探索':'本机检索'}}</strong>
            <span>{{report.source.vehicle}}</span>
            <span v-if="report.draft && !isFreeze">{{toolLabel(draftTools(report))}}</span>
            <span v-if="run.stageState">{{stages[run.stageState]}}</span>
            <span v-if="run.parentId">原实验 #{{run.parentId}}</span>
          </div>
          <div class="auto-actions">
            <button v-if="!run.learning && ['HOLD','ERROR','REVERT'].includes(run.action) && canOperate() && plan" class="plain" @click="editQuestion" :disabled="busy">编辑后重新探索</button>
            <button v-if="run.parentId" class="plain" @click="open(run.parentId)" :disabled="busy">查看原实验</button>
            <button v-if="run.retiredBy" class="plain" @click="open(run.retiredBy)" :disabled="busy">相同草案已在 #{{run.retiredBy}} 回退</button>
            <button v-else-if="links.length" class="plain" @click="open(links[0].id)" :disabled="busy">查看新题 #{{links[0].id}}</button>
            <button v-if="canVerify" class="button primary new-blind" @click="enterBlind" :disabled="busy"><Icon name="lock"/>用新题独立验证</button>
            <button v-else-if="canContinue && learning?.readyId" class="button primary resume" :disabled="busy" @click="open(learning.readyId)">
              <Icon name="lock"/>查看待验证草案 #{{learning.readyId}}
            </button>
            <button v-else-if="canContinue" class="button primary next-round" :disabled="busy" @click="freeze">
              <Icon name="refresh"/>{{working==='freeze'?'正在提交…':'学习反馈并冻结下一轮'}}
            </button>
            <button v-else-if="isFreeze && run.action==='ERROR' && canOperate() && plan?.digest===run.digest"
                    class="button primary freeze" :disabled="busy" @click="freeze">重新冻结草案</button>
          </div>
        </div>
        <p v-if="!isFreeze && (active!==4 || !trial)" class="run-question">{{run.question}}</p>
        <nav class="steps" aria-label="实验步骤">
          <button v-for="(label,n,i) in steps" :key="n" @click="chooseStage(n)" :aria-pressed="active===Number(n)"
                  :disabled="Number(n)>latest || (Number(n)===3 && !report.draft) || (Number(n)===2 && !report.intent && !report.policy)">
            <span>0{{i+1}}</span>{{label}}
          </button>
        </nav>
        <div v-if="!run.finishedAt" class="activity" role="status">
          <i/> {{run.status}} <small>{{run.calls}} 次请求</small>
          <button v-if="panel" class="plain" @click="panel=0">跟随进度</button>
        </div>
      </section>
      <AgentReview v-if="active!==4" :panel="active" :report="report" :run="run" :busy="busy" @open="open"/>
      <section v-else-if="isFreeze && run.action==='FROZEN' && report.policy && report.draft" class="paper audit-steps freeze-summary">
        <AgentPolicy :report="report" :run="run" :preview="true" :busy="busy" @panel="chooseStage" @open="open"/>
      </section>
      <StrategyResult v-else-if="trial" :key="run.id" :plan="trial.plan" :run="trial.trial" :action="outcomes[run.action]"
                      :round="currentRound" :brand-label="state.brand.name">
        <template #rounds>
          <AgentRounds v-if="currentRound" :rounds="learning.rounds" :vehicle="report.source.vehicle" :busy="busy"
                       :current="currentRound" @open="open"/>
        </template>
      </StrategyResult>
      <section v-else class="paper stop">
        <h2>{{outcomes[run.action] || run.status}}</h2>
        <p>{{run.reason}}</p>
        <p v-if="report.intent?.gap">资料缺口　{{report.intent.gap}}</p>
        <small>{{displayTime(run.startedAt)}} · {{run.model}} · {{run.calls}} 次请求 · 未改变知识库</small>
      </section>
      <div v-if="links.length" class="related">
        <b>这份草案的新题记录</b>
        <button class="plain" v-for="item in links" :key="item.id" :disabled="busy" @click="open(item.id)">#{{item.id}} {{outcomes[item.action]||'进行中'}} ↗</button>
      </div>
      <details class="events">
        <summary>执行时间线 · {{report.events.length}} 条记录</summary>
        <p v-for="(event,i) in report.events" :key="i"><time>{{displayTime(event.at)}}</time>{{event.message}}</p>
        <small>资料指纹　{{run.digest}}</small>
        <small v-if="run.draftHash">草案指纹　{{run.draftHash}}</small>
      </details>
    </template>
    <p class="scope end-note">本机受控实验只修改实验草案，不改官网或已发布的文章。公网推荐表现请看<RouterLink to="/field">公网验证</RouterLink>。</p>
  </div>
</template>
<style src="./autopilot.css"></style>
