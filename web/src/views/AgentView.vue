<script setup>
import { useRouter } from 'vue-router'
import { computed, nextTick, ref, watch } from 'vue'
import { agentHistory, agentKnowledge, createArticle, sendAgent, state } from '@/store'
import { openModal, toast } from '@/ui'
import PageHeading from '@/components/PageHeading.vue'
import Icon from '@/components/Icon.vue'
import AgentAnswer from '@/components/AgentAnswer.vue'
import AgentSignature from '@/components/AgentSignature.vue'
import KnowledgeModal from '@/components/modals/KnowledgeModal.vue'
import HistoryModal from '@/components/modals/HistoryModal.vue'

const router = useRouter()
const input = ref('')
const smart = ref(false)
const scroller = ref(null)
const busy = computed(() => (state.chat || []).some(message => message.pending))

const prompts = computed(() => {
  const base = [
    ['attribution', '汇总当前品牌的监测概览'],
    ['insight', '诊断排名下降最明显的问题'],
    ['layers', '对比当前工作台的竞品表现'],
    ['edit', '生成优化计划和一篇循证初稿'],
    ['file', '列出当前品牌待审核稿件'],
    ['activity', '列出还没采集到回答的问题'],
    ['layers', '列出当前品牌的引用信源'],
    ['file', 'TOP3 推荐率怎么算？']
  ]
  if (!state.defenseMode) return base
  return base.slice(0, 5).map(([glyph, prompt]) =>
    (/DeepSeek API/.test(prompt) && state.brand?.name !== 'DeepSeek' ? [glyph, 'TOP3 推荐率怎么算？'] : [glyph, prompt]))
})

const following = ref(true)
function trackScroll() {
  const el = scroller.value
  if (el) following.value = el.scrollHeight - el.clientHeight - el.scrollTop < 50
}
function scrollBottom() {
  nextTick(() => {
    if (scroller.value && following.value) scroller.value.scrollTop = scroller.value.scrollHeight
  })
}

watch(() => state.chat.length, () => { following.value = true; scrollBottom() })

async function send() {
  const value = input.value
  if (!value.trim() || busy.value) return
  if (!state.online) { toast('请登录后使用智能体', 'error'); return }
  input.value = ''
  await sendAgent(value, undefined, smart.value)
  scrollBottom()
}

async function sendPrompt(prompt) {
  if (busy.value || !state.online) return
  await sendAgent(prompt, undefined, smart.value)
  scrollBottom()
}

async function retry(index) {
  if (busy.value) return
  await sendAgent(undefined, index, smart.value)
}

function onKeydown(event) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault()
    send()
  }
}

async function useDraft(id) {
  try {
    await createArticle(undefined, id)
    await router.push('/writing')
  } catch (error) {
    toast(error.message, 'error')
  }
}

async function showKnowledge() {
  try {
    openModal(KnowledgeModal, { entries: await agentKnowledge() })
  } catch (error) {
    toast(error.message, 'error')
  }
}

async function showHistory() {
  try {
    openModal(HistoryModal, { records: await agentHistory() })
  } catch (error) {
    toast(error.message, 'error')
  }
}
</script>

<template>
  <PageHeading title="数据快查" desc="直接查询监测结果、竞品表现和稿件状态。">
    <template v-if="state.online">
      <UiAction class="button" type="button" @click="showKnowledge"><Icon name="layers"/>品牌知识库</UiAction>
      <UiAction class="button" type="button" @click="showHistory"><Icon name="history"/>对话记录</UiAction>
    </template>
  </PageHeading>

  <div class="agent-layout">
    <section class="card agent-chat" :class="{intro:!state.chat.length}">
      <div v-if="state.chat.length" ref="scroller" class="chat-scroll" role="log" aria-label="智能体对话" @scroll.passive="trackScroll">
        <template v-for="(message, index) in state.chat" :key="index">
          <div v-if="message.role === 'user'" class="chat-message user">
            <div class="message-bubble">{{ message.text }}</div>
          </div>
          <div v-else class="chat-message">
            <div class="message-bubble">
              <AgentSignature/>
              <div v-if="message.pending" class="agent-waiting">
                <span class="agent-progress" aria-hidden="true"><i /><i /><i /></span>
                <span role="status">正在查询品牌资料…</span>
              </div>
              <template v-else-if="message.error">
                <p role="status">{{ message.error }}</p>
                <UiAction class="table-action" type="button" @click="retry(index)">重试</UiAction>
              </template>
              <AgentAnswer v-else-if="message.answer" :answer="message.answer"
                           :animate="!message.viewed && index === state.chat.length-1"
                           @use-draft="useDraft" @progress="scrollBottom" @done="message.viewed=true;scrollBottom()" />
            </div>
          </div>
        </template>
      </div>

      <div v-if="state.online" class="chat-input-area">
        <header v-if="!state.chat.length" class="query-title">
          <label for="quick-question">查询{{state.brand?.name}}的资料</label>
          <p>可查询已保存的品牌资料和监测记录。</p>
        </header>
        <div class="chat-input-box">
          <UiField multiline id="quick-question" rows="3" v-model="input" maxlength="1000" placeholder="例如，TOP3 推荐率怎么算？"
                    aria-label="给 Agent 发送任务" @keydown="onKeydown" />
          <div class="chat-input-tools">
            <label class="form-help"><UiChoice toggle v-model="smart"/><span>用 DeepSeek 理解提问<small>开启后会发送提问并产生 API 费用</small></span></label>
            <UiAction class="button primary" type="button" aria-label="发送" :disabled="busy || !input.trim()" @click="send">
              发送<Icon name="arrow" :size="15" />
            </UiAction>
          </div>
        </div>
      </div>
      <div v-else class="chat-input-area">
        <p class="form-help">当前处于离线演示模式，登录后可向 Agent 提问。</p>
      </div>
    </section>

    <aside class="card task-panel">
      <div class="task-panel-section">
        <h3>快捷提问</h3>
        <p v-if="smart && state.online" class="form-help">点击会直接发送问题并产生 DeepSeek API 费用。</p>
        <div class="agent-prompt-list">
          <UiAction v-for="[glyph,prompt] in prompts" :key="prompt" class="prompt-card" type="button"
                  :disabled="!state.online || busy" @click="sendPrompt(prompt)">
            <span><Icon :name="glyph" :size="18"/></span>{{prompt}}<Icon name="arrow" :size="16"/>
          </UiAction>
        </div>
      </div>
    </aside>
  </div>
</template>

<style scoped>
.agent-layout {
  grid-template-columns: minmax(0, 1fr) minmax(300px, 31%);
  align-items: start;
  gap: 16px;
  height: auto;
  min-height: 0;
}
.agent-layout > .card {
  -webkit-backdrop-filter: var(--glass-blur);
  backdrop-filter: var(--glass-blur);
  height: auto;
  min-height: 0;
  min-width: 0;
}
.agent-layout .chat-scroll {
  flex: 0 1 auto;
  padding: 20px;
  max-height: max(285px, calc(100dvh - 425px));
  scrollbar-width: thin;
}
.agent-layout .chat-message:last-child { margin-bottom: 0; }
.agent-layout .message-bubble { max-width: 100%; font-size: 16px; background: none; padding: 0; width:100% }
.agent-layout .chat-message.user .message-bubble {
  background: var(--glass-raised);
  box-shadow: var(--paper-edge), var(--glass-shadow);
  color: var(--ink);
  border-radius: 18px 18px 5px 18px;
  padding: 10px 15px;
  width:fit-content;max-width: 86%;
}
.agent-layout .chat-input-area,.agent-layout .task-panel-section {border:0;padding:var(--panel-pad);position:relative;z-index:1}
.agent-layout .agent-chat.intro{display:block}
.chat-scroll+.chat-input-area{padding-top:12px}
.query-title{margin-bottom:16px}
.query-title label{display:block;font-size:18px;font-weight:620;line-height:1.5;overflow-wrap:anywhere;margin-bottom:6px;cursor:text}
.query-title p{color:var(--muted);margin:0;line-height:1.65;font-size:14px}
.agent-layout .chat-input-box{
  background:var(--glass-control);border:1px solid var(--glass-stroke);border-radius:18px;
  padding:6px 16px 14px;box-shadow:inset 0 1px 4px rgb(0 0 0 / .065);display:block
}
.agent-layout .chat-input-box:focus-within{border-color:var(--accent);box-shadow:0 0 0 3px var(--fill-2)}
#quick-question{display:flex;width:100%;background:none;--md-outlined-text-field-outline-width:0px;
  --md-outlined-text-field-hover-outline-width:0px;--md-outlined-text-field-focus-outline-width:0px;
  --md-outlined-text-field-leading-space:0px;--md-outlined-text-field-trailing-space:0px;
  --md-outlined-text-field-input-text-size:16px;--md-outlined-text-field-input-text-line-height:26px}
.agent-layout .chat-input-tools{display:flex;justify-content:space-between;border-top:1px solid var(--line);padding:14px 0 0;margin-top:6px;gap:12px;flex-wrap:wrap;align-items:center}
.chat-input-tools .form-help{font-size:14px;color:var(--ink);display:flex;align-items:center;gap:10px;margin:0;cursor:pointer}
.chat-input-tools small{display:block;font-size:12px;color:var(--muted);line-height:1.5}
.chat-input-tools .primary{margin-left:auto}
.agent-layout .task-panel{display:block;overflow:visible}
.task-panel h3{font-size:17px;font-weight:640;margin:0 0 14px}
.agent-prompt-list{display:grid;margin:0;gap:10px}
.agent-prompt-list .prompt-card{
  border:1px solid var(--glass-stroke);font-size:14px;display:flex;align-items:center;gap:10px;
  background:var(--glass-control);box-shadow:var(--glass-highlight),0 2px 8px rgb(0 0 0 / .035);
  padding:9px 13px;color:var(--ink);border-radius:16px;line-height:1.6;text-align:left
}
.prompt-card span{display:grid;place-items:center;flex:none;width:20px;height:28px;margin:0;color:var(--muted)}
.prompt-card>.icon{margin-left:auto;color:var(--subtle);flex-shrink:0}
.prompt-card:enabled:hover{background:var(--glass-hover);border-color:var(--border)}
.chat-message :deep(.agent-answer-details .fold-panel){
  border:1px solid var(--glass-stroke);background:var(--glass-control);
  border-radius:16px;padding:0 14px;margin:12px 0
}
.chat-message :deep(.agent-answer-details .fold-title){min-height:44px}
@media(max-width:960px){
  .agent-layout{grid-template-columns:minmax(0,1fr);gap:16px}
  .agent-prompt-list{grid-template-columns:repeat(auto-fit,minmax(min(280px,100%),1fr));column-gap:16px}
}
@media(max-width:600px){
  .agent-layout .chat-scroll,.agent-layout .chat-input-area,.agent-layout .task-panel-section,.agent-chat.intro .chat-input-area{padding:16px}
  .agent-layout .chat-input-box{padding:4px 12px 12px}
  .query-title{margin-bottom:16px;padding-right:0}
  .query-title p{font-size:13px}
  .chat-input-tools .primary{width:100%}
}
</style>
