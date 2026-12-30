<script setup>
import RollbackCheck from './RollbackCheck.vue'
import UiFold from '@/ui-kit/UiFold.vue'
import AgentMonitoring from './AgentMonitoring.vue'
import WorkspaceScenarios from '@/components/WorkspaceScenarios.vue'
import { computed, defineAsyncComponent, nextTick, ref, watch } from 'vue'
import { state, canOperate } from '@/store'
import { displayTime } from '@/lib/format'
import { comparison, draftTools, names, outcomes, stages, toolLabel, useAutopilot } from '@/lib/useAutopilot'
import Icon from '@/components/Icon.vue'
import StrategyResult from './StrategyResult.vue'
import AgentReview from './AgentReview.vue'
import AgentPolicy from './AgentPolicy.vue'
import AgentRounds from './AgentRounds.vue'

const LineupView = defineAsyncComponent(() => import('./LineupView.vue'))
const modes = [['single','单题探索'],['learn','多轮学习'],['lineup','多型号选型'],['check','回退检查']]
const { home, planId, plan, mode, location, selectPlan, run, report, busy, working, loading, question, error, parent, panel, active, latest,
  canVerify, refresh, open, prepareBlind, start, learning, freeze } = useAutopilot()
const prompt = ref(null)
const checking = ref(false)
watch(mode, () => { checking.value=false })
const researchMode = computed(() => mode.value === 'single' || mode.value === 'learn')
const withdrawn = computed(() => home.value?.retired?.[run.value?.draftHash])
const passages = computed(() => {
  const hit = report.value?.result?.after?.hits?.find(h => h.passage.key === report.value.original?.[0]?.key)
  return report.value?.draft?.facts.filter(f => hit?.passage.text.includes(f.excerpt)) || []
})
const feedback = ref(null)
function showFeedback() {
  if (!feedback.value) return
  feedback.value.open = true
  nextTick(() => feedback.value?.$el.scrollIntoView({ block:'nearest' }))
}
function newQuestion(){
  open(0)
}
const trial = computed(() => report.value && comparison(run.value, report.value))
const isFreeze = computed(() => run.value?.learning && !run.value.parentId)
const currentRound = computed(() => learning.value?.rounds.find(r => r.id === run.value?.id))
const canContinue = computed(() => canOperate() && run.value?.finishedAt && run.value.parentId &&
  run.value.digest === plan.value?.digest && (learning.value?.readyId || ['ACCEPT','REVERT','KEEP'].includes(run.value.action)))
const steps = computed(() => {
  if (isFreeze.value) return {1:'缺口分析',2:'学习与决策',3:'草案对照',4:'冻结结果'}
  if (run.value?.parentId) return report.value?.policy
    ? {1:'缺口与新题',2:'冻结决策',3:'冻结草案',4:'验证结果'}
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
const learningState = computed(() => {
  if (learning.value?.readyId) return '第 ' + (learning.value.rounds.length + 1) + ' 轮待验证'
  return learning.value?.rounds.length ? '等待下一轮' : '首轮草案待冻结'
})
const ideas = [
  ['STRUCTURE','按属性与条件拆分资料','layers'], ['SEMANTIC','把日常说法关联到产品属性','network'],
  ['SOURCE','核对引用来源和时间','link'], ['SITE','把官网原文整理为常见问答','globe'], ['RIVAL','分析竞品被提及时的比较维度','compare']
]
function enterBlind() {
  prepareBlind()
  nextTick(() => prompt.value?.focus())
}
async function beginRoundTest() {
  const id=learning.value?.readyId
  if (busy.value || !id || !canOperate()) return
  await open(id)
  if (run.value?.id === id && canVerify.value) enterBlind()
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
    <div v-if="error" role="alert" class="problem">
      {{error}} <UiAction v-if="!parent" class="plain" @click="error='';refresh(run?.id,true)">重新读取</UiAction>
    </div>
    <div v-if="loading || (!home && !error)" class="paper" role="status">{{loading?'正在读取实验记录…':'正在核对工作台资料…'}}</div>
    <section v-else-if="home && !run" class="ask-panel" aria-label="自主优化工作区">
      <nav class="optimization-modes" v-if="!parent" aria-label="优化模式">
        <RouterLink v-for="[key,label] in modes" :key="key" :to="location(key)" custom v-slot="{href,navigate}">
          <a :href="href" :aria-current="mode===key?'page':null" :class="{selected:mode===key}" @click="navigate">{{label}}</a>
        </RouterLink>
      </nav>
      <h2 v-else class="blind-title">{{parent.learning?'第 '+parent.roundNo+' 轮 · ':''}}出一道独立新题</h2>
      <div v-if="!plan" class="guide-brief">
        <div>
          <h3>先准备一版可验证的稿件</h3>
          <p>{{mode==='single' ? '在循证改写中冻结资料，再用同题比较原稿和改写稿。' : '完成循证改写并冻结资料后，就可以学习反馈、冻结草案并用新题验证。'}}</p>
        </div>
        <RouterLink class="button primary" to="/rewrite">前往循证改写</RouterLink>
      </div>
      <template v-else>
        <div class="source-picker">
          <div class="auto-line" v-if="parent">
            <span>冻结草案 #{{parent.id}} · {{plan.vehicle}}</span>
            <UiAction class="plain" @click="open(parent.id)">返回原实验</UiAction>
          </div>
          <template v-else>
            <label for="auto-source">资料快照</label>
            <WorkSelect id="auto-source" aria-label="资料快照" :model-value="planId" :disabled="busy || checking" @change="selectPlan">
              <WorkOption v-for="p in home.plans" :value="p.id" :key="p.id">{{p.vehicle}} · 改写 #{{p.study}}</WorkOption>
            </WorkSelect>
          </template>
        </div>
        <LineupView v-if="!parent && mode==='lineup'" :key="plan.digest" :plan="plan" :brand="state.brand" :ready="learning?.readyId"/>
        <RollbackCheck v-else-if="!parent && mode==='check'" :key="plan.digest" @checking="checking=$event"
                       :home="home" :busy="!!busy" :version="plan"/>
        <template v-else>
        <p v-if="parent" class="lede">已锁定草案 {{parent.draftHash.slice(0,12)}}。请换个需求，不点名目标品牌或产品。Agent 只验证，不会用新题改稿。</p>
        <div v-if="canOperate()" v-show="parent || mode==='single'" class="auto-prompt">
          <UiField class="question-input" multiline ref="prompt" id="auto-question" v-model="question" maxlength="500" rows="6" :disabled="busy"
              aria-label="输入实验问题" aria-describedby="model-usage" placeholder="描述想验证的场景或问题"
              @keydown.ctrl.enter.prevent="ready && !$event.isComposing && start(true)"/>
          <div class="session-actions auto-actions">
            <small id="model-usage">调用外部模型会产生费用 · DeepSeek {{parent?'最多 3 次调用':'含重新规划最多 5 次调用'}}</small>
            <UiAction v-if="!parent" class="button local" :disabled="!ready" @click="start(false)">只测本机检索</UiAction>
            <UiAction class="button execute primary" :disabled="!ready" @click="start(true)">
              {{working==='question'?'提交中…':parent?'开始独立验证':'开始自主优化'}}
            </UiAction>
          </div>
        </div>
        <section v-if="!parent" class="learn-start" v-show="mode==='learn'">
          <div class="source-summary">
            <b>多轮学习流程</b>
            <p>先冻结草案，再用新题验证</p>
          </div>
          <div class="session-actions">
            <small>{{learningState}}</small>
            <UiAction class="button" @click="showFeedback">查看缺口与反馈</UiAction>
            <UiAction v-if="learning?.readyId" class="button primary resume" :disabled="busy" @click="open(learning.readyId)">
              查看待验证草案 #{{learning.readyId}}
            </UiAction>
            <UiAction v-else-if="canOperate()" class="button primary freeze" :disabled="busy" @click="freeze">
              {{working==='freeze'?'正在提交…':learning?.rounds.length?'学习反馈并冻结下一轮':'冻结首轮草案'}}
            </UiAction>
            <UiAction v-if="canOperate()" class="button" :disabled="busy || !learning?.readyId" @click="beginRoundTest">新题盲测</UiAction>
          </div>
        </section>
        <p v-if="!canOperate()" class="lede">当前账号可查看历史实验，启动新实验需要运营权限。</p>
        <p v-if="busy && !working" role="status">工作台已有实验运行中，完成后可继续。</p>
        <div v-if="parent" class="source-line">
          <b>实验资料</b>
          <span>{{plan.corpus}} 条网页摘录</span><span>{{plan.facts}} 条带出处的原文</span>
          <span>{{plan.observations}} 条历史回答</span><span>每组取前 {{plan.k}} 条</span>
        </div>
        <p class="scope" v-if="parent">检查历史题、题库和目标名称。与历史问题的语义相似度达到 0.95 时，停止验证。一次验证只代表这道题。</p>
        </template>
      </template>
    </section>

    <UiFold v-if="home && !parent && !run && !loading && researchMode" ref="feedback" class="session-section feedback-panel">
      <template #title>缺口分析与反馈监测</template>
      <template v-if="plan">
        <AgentMonitoring :plan="plan"/>
        <div v-if="learning?.rounds.length" class="learning-review">
          <AgentRounds :key="plan.digest" :rounds="learning.rounds" :vehicle="plan.vehicle" :busy="busy" @open="open"/>
        </div>
        <section class="paper agent-library">
          <div class="auto-line">
            <h3>实验资料</h3>
            <RouterLink :to="'/rewrite?study='+plan.study">查看选品和改写依据 →</RouterLink>
            <div class="source-line">
              <span>{{plan.corpus}} 条网页摘录</span><span>{{plan.facts}} 条带出处的原文</span><span>{{plan.observations}} 条历史回答</span>
              <span>每组取前 {{plan.k}} 条</span>
            </div>
          </div>
          <div class="tools">
            <div v-for="[key,help,icon] in ideas" :key="key">
              <Icon :name="icon"/><b>{{names[key]}}</b><p>{{help}}</p>
            </div>
          </div>
        </section>
        <p class="scope">冻结草案和本机检索均不调用回答模型。独立盲测和单题探索使用真实模型，证据不足时会保留原稿。</p>
      </template>
      <WorkspaceScenarios v-else/>
    </UiFold>
    <component v-if="home && !loading && (researchMode || run || parent)" :is="run || parent ? 'header' : UiFold"
        :class="run || parent ? 'auto-head' : 'session-section record-panel'">
      <template #title>已验证记录</template>
      <div class="auto-actions">
        <RouterLink v-if="run && plan" class="button" :to="location('lineup')">多型号选型</RouterLink>
        <RouterLink v-if="run && plan" class="button" :to="location('check')">回退检查</RouterLink>
        <WorkSelect v-if="home?.history.length" class="run-picker" aria-label="查看优化记录"
                :model-value="run?.id || 0" :disabled="busy" @change="open(Number($event))">
          <WorkOption :value="0">历史实验 · {{home.history.length}}</WorkOption>
          <WorkOption v-if="run && !home.history.some(r=>r.id===run.id)" :value="run.id">#{{run.id}}　{{run.question}}</WorkOption>
          <WorkOption v-for="r in home.history" :value="r.id" :key="r.id">
            #{{r.id}}　{{r.learning?'第 '+r.roundNo+' 轮 · ':''}}{{r.parentId?'盲测':r.learning?'学习':'探索'}} · {{outcomes[r.action] || '运行中'}}　{{r.learning && !r.parentId?'':r.question}}
          </WorkOption>
        </WorkSelect>
        <UiAction v-if="run || parent" class="button" :disabled="busy" @click="newQuestion"><Icon name="plus"/>新问题</UiAction>
      </div>
      <template v-if="!run && !parent">
        <section v-if="verified.length" class="paper validation-list">
          <header class="auto-line">
            <small>最近 {{home.history.length}} 条记录中有 {{verified.length}} 次独立验证　·　保留 {{total('ACCEPT')}}　回退 {{total('REVERT')}}　未确认增益 {{total('KEEP')}}</small>
          </header>
          <div class="table-wrap">
            <UiTable>
              <thead><tr><th>记录编号</th><th>研究问题</th><th>关联草案</th><th>验证结论</th><th>操作</th></tr></thead>
              <tbody>
                <tr v-for="item in verified" :key="item.id">
                  <td>#{{item.id}}</td>
                  <td>{{item.question}}</td>
                  <td>#{{item.parentId}}</td>
                  <td>{{outcomes[item.action]}}</td>
                  <td><UiAction class="table-action" :aria-label="'查看验证记录 #'+item.id" :disabled="busy" @click="open(item.id)">查看详情</UiAction></td>
                </tr>
              </tbody>
            </UiTable>
          </div>
          <p class="scope">这些新题可能来自不同草案，每次结果只对应当时的资料和问题。</p>
        </section>
        <p class="scope" v-else>暂无已验证记录</p>
        <p class="scope">本机受控实验只修改实验草案，不改官网或已发布的文章。公网推荐表现请看<RouterLink to="/field">公网验证</RouterLink>。</p>
      </template>
    </component>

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
            <UiAction v-if="!run.learning && ['HOLD','ERROR','REVERT'].includes(run.action) && canOperate() && plan" class="plain" @click="editQuestion" :disabled="busy">编辑后重新探索</UiAction>
            <UiAction v-if="run.parentId" class="plain" @click="open(run.parentId)" :disabled="busy">查看原实验</UiAction>
            <UiAction v-if="run.retiredBy" class="plain" @click="open(run.retiredBy)" :disabled="busy">相同草案已在 #{{run.retiredBy}} 回退</UiAction>
            <UiAction v-else-if="links.length" class="plain" @click="open(links[0].id)" :disabled="busy">查看新题 #{{links[0].id}}</UiAction>
            <UiAction v-if="canVerify" class="button primary new-blind" @click="enterBlind" :disabled="busy"><Icon name="lock"/>用新题独立验证</UiAction>
            <UiAction v-else-if="canContinue && learning?.readyId" class="button primary resume" :disabled="busy" @click="open(learning.readyId)">
              <Icon name="lock"/>查看待验证草案 #{{learning.readyId}}
            </UiAction>
            <UiAction v-else-if="canContinue" class="button primary next-round" :disabled="busy" @click="freeze">
              <Icon name="refresh"/>{{working==='freeze'?'正在提交…':'学习反馈并冻结下一轮'}}
            </UiAction>
            <UiAction v-else-if="isFreeze && run.action==='ERROR' && canOperate() && plan?.digest===run.digest"
                    class="button primary freeze" :disabled="busy" @click="freeze">重新冻结草案</UiAction>
          </div>
        </div>
        <p v-if="!isFreeze && (active!==4 || !trial)" class="run-question">{{run.question}}</p>
        <p class="scope" v-if="run.parentId && withdrawn && withdrawn!==run.id">记录保留当轮判定。同一草案已在实验 #{{withdrawn}} 撤回，不再参与选稿。</p>
        <p class="scope" v-if="run.action==='REVERT'">候选草案已撤回。下方保留原始回答，候选的提及和位次不计入确认增益。</p>
        <nav class="steps" aria-label="实验步骤">
          <UiAction v-for="(label,n,i) in steps" :key="n" @click="chooseStage(n)" :aria-pressed="active===Number(n)"
                  :disabled="Number(n)>latest || (Number(n)===3 && !report.draft) || (Number(n)===2 && !report.intent && !report.policy)">
            <span>0{{i+1}}</span>{{label}}
          </UiAction>
        </nav>
        <div v-if="!run.finishedAt" class="activity" role="status">
          <i/> {{run.status}} <small>{{run.calls}} 次请求</small>
          <UiAction v-if="panel" class="plain" @click="panel=0">跟随进度</UiAction>
        </div>
      </section>
      <AgentMonitoring v-if="active===1 && run.learning && run.digest===plan?.digest" :plan="plan" :key="plan.digest"/>
      <AgentReview v-if="active!==4 && !(active===1 && isFreeze)"  :panel="active" :report="report" :run="run" :busy="busy" @open="open"/>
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
      <UiFold v-if="active===4 && passages.length" class="events">
        <template #title>本题采用的来源摘录 · {{passages.length}} 条</template>
        <p v-for="f in passages" :key="f.id"><b>{{f.id}}</b>　{{f.excerpt}} <small v-if="report.result.audit?.refs?.includes(f.id)">· 复核涉及</small></p>
      </UiFold>
      <div v-if="links.length" class="related">
        <b>这份草案的新题记录</b>
        <UiAction class="plain" v-for="item in links" :key="item.id" :disabled="busy" @click="open(item.id)">#{{item.id}} {{outcomes[item.action]||'进行中'}} ↗</UiAction>
      </div>
      <UiFold class="events">
        <template #title>执行时间线 · {{report.events.length}} 条记录</template>
        <p v-for="(event,i) in report.events" :key="i"><time>{{displayTime(event.at)}}</time>{{event.message}}</p>
        <small>资料指纹　{{run.digest}}</small>
        <small v-if="run.draftHash">草案指纹　{{run.draftHash}}</small>
      </UiFold>
    </template>
    <p v-if="run || parent" class="scope end-note">本机受控实验只修改实验草案，不改官网或已发布的文章。公网推荐表现请看<RouterLink to="/field">公网验证</RouterLink>。</p>
  </div>
</template>
<style src="./research.css"></style>
<style src="./autopilot.css"></style>
<style src="./selection.css"></style>
