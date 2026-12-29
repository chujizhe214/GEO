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
      <button class="button" type="button" @click="showKnowledge">品牌知识库</button>
      <button class="button" type="button" @click="showHistory">对话记录</button>
    </template>
  </PageHeading>

  <div class="agent-layout">
    <section class="card agent-chat">
      <div v-if="state.chat.length" ref="scroller" class="chat-scroll" role="log" aria-label="智能体对话" @scroll.passive="trackScroll">
        <template v-for="(message, index) in state.chat" :key="index">
          <div v-if="message.role === 'user'" class="chat-message user">
            <div class="message-bubble">{{ message.text }}</div>
          </div>
          <div v-else class="chat-message">
            <div class="message-bubble">
              <AgentSignature :active="index === state.chat.length-1"/>
              <div v-if="message.pending" class="agent-waiting">
                <span class="agent-progress" aria-hidden="true"><i /><i /><i /></span>
                <span role="status">正在查询品牌资料…</span>
              </div>
              <template v-else-if="message.error">
                <p role="status">{{ message.error }}</p>
                <button class="table-action" type="button" @click="retry(index)">重试</button>
              </template>
              <AgentAnswer v-else-if="message.answer" :answer="message.answer"
                           :animate="!message.viewed && index === state.chat.length-1"
                           @use-draft="useDraft" @progress="scrollBottom" @done="message.viewed=true;scrollBottom()" />
            </div>
          </div>
        </template>
      </div>

      <div v-if="state.online" class="chat-input-area">
        <label v-if="!state.chat.length" class="query-label" for="quick-question">查询{{ state.brand?.name }}的资料</label>
        <div class="chat-input-box">
          <textarea id="quick-question" v-model="input" maxlength="1000" placeholder="例如，TOP3 推荐率怎么算？"
                    aria-label="给 Agent 发送任务" @keydown="onKeydown" />
          <div class="chat-input-tools">
            <label class="form-help"><input type="checkbox" v-model="smart"> 用 DeepSeek 理解任务（发送提问并产生 API 费用）</label>
            <button class="chat-send" type="button" aria-label="发送" :disabled="busy || !input.trim()" @click="send">
              发送<Icon name="arrow" :size="15" />
            </button>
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
          <button v-for="[glyph,prompt] in prompts" :key="prompt" class="prompt-card" type="button"
                  :disabled="!state.online || busy" @click="sendPrompt(prompt)">
            <Icon :name="glyph" :size="16" />{{ prompt }}<Icon name="arrow" :size="15" />
          </button>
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
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius);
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
  background: var(--surface-soft);
  color: var(--ink);
  border-radius: var(--radius);
  padding: 10px 15px;
  width:fit-content;max-width: 86%;
}
.agent-layout .chat-input-area, .agent-layout .task-panel-section { border: 0; padding: 20px; }
.chat-scroll + .chat-input-area { border-top: 1px solid var(--line); }
.agent-layout h3, .query-label { font-size: 15px; font-weight: 620; display: block; margin: 0 0 14px; }
.chat-input-box {
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius-sm);
  padding: 0;
}
.chat-input-box:focus-within { border-color: var(--ink); box-shadow: none; }
.chat-input-box textarea {
  display: block;
  font-size: 14px;
  line-height: 1.7;
  min-height: 70px;
  padding: 12px 14px;
  color: var(--ink);
  background: none;
  resize: vertical;
}
.chat-input-box textarea::placeholder { color: var(--muted); }
.chat-input-tools { border-top: 1px solid var(--line); padding: 10px 12px; gap: 12px; }
.chat-input-tools .form-help { font-size: 12px; display: flex; align-items: center; gap: 7px; margin: 0; cursor: pointer; }
.chat-input-tools input { flex-shrink: 0; margin: 0; width: 14px; height: 14px; }
.chat-send {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  width: auto;
  height: 33px;
  padding: 0 12px;
  font-size: 13px;
  border-radius: var(--radius-sm);
  flex-shrink: 0;
}
.chat-send:enabled:hover { background: var(--primary-dark); }
.agent-layout .task-panel { display: block; }
.agent-prompt-list { display: grid; gap: 2px; margin: 0 -9px -6px; }
.prompt-card {
  font-size: 13px;
  display: flex;
  align-items: center;
  gap: 10px;
  border: 0;
  background: none;
  padding: 10px;
  color: var(--ink);
  border-radius: var(--radius-sm);
}
.prompt-card .icon { color: var(--muted); flex-shrink: 0; }
.prompt-card .icon:last-child { margin-left: auto; }
.prompt-card:enabled:hover { background: var(--surface-soft); }
@media (max-width: 960px) {
  .agent-layout { grid-template-columns: minmax(0, 1fr); gap: 12px; }
  .agent-prompt-list { grid-template-columns: repeat(auto-fit, minmax(min(275px, 100%), 1fr)); gap: 2px 16px; }
}
@media (max-width: 600px) {
  .agent-layout .chat-scroll, .agent-layout .chat-input-area, .agent-layout .task-panel-section { padding: 14px; }
  .chat-input-tools { flex-wrap: wrap; padding: 10px; }
  .chat-send { margin-left: auto; }
}
</style>
