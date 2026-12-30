<script setup>
import { computed, ref } from 'vue'
import { canEdit } from '@/store'
import { displayTime } from '@/lib/format'
import AgentReply from './AgentReply.vue'

const props = defineProps({ answer: { type: Object, required: true }, animate:Boolean })
const emit = defineEmits(['use-draft', 'progress', 'done'])
const ready = ref(!props.animate)

const canUseDraft = computed(() => canEdit()
  && props.answer.outcome === '已回答'
  && props.answer.task === '优化计划'
  && String(props.answer.reply || '').includes('\n\n循证初稿\n标题｜'))
</script>

<template>
  <div class="agent-result">
    <span v-if="answer.outcome !== '已回答'" class="status-pill warning">{{ answer.outcome }}</span>
    <AgentReply :text="answer.reply" :animate="animate" @progress="emit('progress')" @done="ready=true; emit('done')" />
    <div v-if="ready" class="agent-answer-details">
      <UiFold v-if="answer.evidence && answer.evidence.length">
        <template #title>查看 {{ answer.evidence.length }} 项回答依据</template>
        <ul>
          <li v-for="item in answer.evidence" :key="`${item.source}-${item.id}`">
            <strong>{{ item.source }} #{{ item.id }} · {{ item.title }}</strong>
            <p>{{ item.excerpt }}</p>
            <a v-if="/^https:\/\//i.test(item.url || '')" :href="item.url" target="_blank" rel="noopener noreferrer">查看来源</a>
          </li>
        </ul>
      </UiFold>
      <UiAction v-if="canUseDraft" class="button agent-knowledge-prompt" type="button" @click="emit('use-draft', answer.id)">
        保存为草稿
      </UiAction>
      <p class="form-help">对话 #{{ answer.id }} · {{ answer.task }} · {{ displayTime(answer.createdAt) }}</p>
    </div>
  </div>
</template>
