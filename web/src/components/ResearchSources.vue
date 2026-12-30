<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { CollapsibleRoot, CollapsibleTrigger, CollapsibleContent } from 'reka-ui'
import { agentKnowledge, state } from '@/store'
import { openModal } from '@/ui'
import Icon from './Icon.vue'
import KnowledgeModal from './modals/KnowledgeModal.vue'
import ResponsesModal from './modals/ResponsesModal.vue'

defineProps({phone:Boolean})
const expanded = ref(false)
const router = useRouter()
const entries = ref(null)
const failed = ref(false)
// The workspace loads up to 100 recent records, including failed requests.
const answers = computed(() => state.responses.items.filter(item => !item.error && item.answer?.trim()))
const limited = computed(() => state.responses.total > state.responses.items.length)

async function readKnowledge() {
  failed.value = false
  try {
    entries.value = await agentKnowledge()
  } catch {
    failed.value = true
  }
}
onMounted(readKnowledge)

function monitor() {
  state.monitorTab = '排名监测'
  router.push({ name: 'monitoring' })
}
function showAnswers() {
  if (!answers.value.length) return monitor()
  openModal(ResponsesModal, { items: answers.value })
}
function showKnowledge() {
  if (failed.value) return readKnowledge()
  if (!entries.value.length) return router.push({ name: 'tasks', query: { materials: 'add' } })
  openModal(KnowledgeModal, { entries: entries.value, readOnly: true })
}
</script>

<template>
  <CollapsibleRoot as="section" class="sources" :class="{'source-sheet':phone}" aria-label="研究资料"
    :open="!phone || expanded" @update:open="expanded=$event">
    <CollapsibleTrigger v-if="phone" as-child>
      <UiAction class="source-summary">
        <strong>研究资料</strong>
        <span>问题 {{ state.questions.length }} · 回答 {{answers.length}} · 知识 {{ entries?.length ?? (failed?'—':'…') }}</span>
        <Icon name="down" :size="16"/>
      </UiAction>
    </CollapsibleTrigger>
    <CollapsibleContent>
      <div v-if="!phone" class="source-heading">
        <strong>“{{state.brand.name}}”研究资料上下文</strong>
        <span v-if="failed">同步失败</span><span v-else>{{entries ? '实时同步' : '同步中…'}}</span>
      </div>
      <div class="shelf">
        <UiAction @click="monitor" title="查看监测问题">监测问题 <b>{{state.questions.length}} 条</b></UiAction>
        <UiAction @click="showAnswers" :title="answers.length?'查看模型回答':'去监测'">模型回答 <b>{{answers.length}} 条</b><span v-if="!answers.length">去监测 →</span></UiAction>
        <UiAction :disabled="!entries && !failed" @click="showKnowledge" :title="failed?'重试':entries?.length?'查看知识条目':'去录入'">
          知识条目 <b>{{failed?'重试':entries ? entries.length + ' 条' : '…'}}</b><span v-if="!failed && entries && !entries.length">去录入 →</span>
        </UiAction>
      </div>
      <p v-if="limited">模型回答仅统计最近 {{ state.responses.items.length }} 条记录中的有效回答。</p>
    </CollapsibleContent>
  </CollapsibleRoot>
</template>
<style scoped>
.sources{min-width:0;padding:20px;border-radius:24px;background:var(--glass-subtle);border:1px solid var(--glass-stroke);box-shadow:var(--glass-shadow);backdrop-filter:var(--glass-blur)}
.source-heading{display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:12px}
.source-heading strong{font-size:14px;line-height:21px;font-weight:620;overflow-wrap:anywhere}
.source-heading span{flex:none;font-size:12px;color:var(--muted)}
.shelf{display:grid;grid-template-columns:.93fr 1fr 1fr;gap:12px}
.shelf .ui-action{display:flex;align-items:center;min-width:0;padding:8px 12px;gap:6px;min-height:42px;color:var(--muted);font-size:13px;line-height:20px;border-radius:16px;background:var(--glass-control);border:1px solid var(--glass-stroke);box-shadow:var(--glass-highlight)}
.shelf .ui-action:hover{color:var(--primary);background:var(--glass-hover)}
.shelf b{margin-left:auto;font-weight:600;color:var(--ink);font-size:13px;white-space:nowrap}
.shelf span{font-size:12px;color:var(--primary);white-space:nowrap}
.sources p{font-size:12px;margin:5px 0 0;color:var(--subtle)}
.studio-side .sources{padding:14px 16px;border-radius:18px}
.studio-side .shelf,.source-sheet .shelf{grid-template-columns:1fr;gap:6px}
.studio-side .source-heading span{display:none}
.source-sheet{padding:12px 0 0;border:none;border-top:1px solid var(--glass-stroke);background:none;box-shadow:none;backdrop-filter:none;border-radius:0}
.source-summary{display:flex;align-items:center;width:100%;min-height:46px;gap:8px;text-align:left;padding:8px 14px;border:1px solid var(--glass-stroke);background:var(--glass-subtle);border-radius:16px;box-shadow:var(--glass-shadow);color:var(--muted);font-size:13px}
.source-summary strong{margin-right:auto;color:var(--ink);font-weight:500;font-size:14px}
.source-summary[data-state=open] .icon{transform:rotate(180deg)}
.source-sheet .shelf{margin-top:8px}
@container work (max-width:1000px){.shelf{grid-template-columns:1fr;gap:6px}}
@media(max-width:900px){.shelf .ui-action{min-height:44px}}
@media(max-width:355px){.source-summary{font-size:12px;padding:8px;gap:4px}}
</style>
