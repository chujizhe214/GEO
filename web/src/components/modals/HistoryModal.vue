<script setup>
import { closeModal } from '@/ui'
import { displayTime } from '@/lib/format'
import AgentReply from '../AgentReply.vue'
import ModalShell from '../ModalShell.vue'

defineProps({ records: { type: Array, default: () => [] } })
</script>

<template>
  <ModalShell title="对话记录" subtitle="当前账号在此品牌最近的 20 次对话" wide>
    <UiFold v-for="item in records" :key="item.id" class="evidence-card">
      <template #title>{{ item.prompt }} · {{ displayTime(item.createdAt) }}</template>
      <span class="status-pill" :class="item.outcome === '已回答' ? 'success' : 'warning'">{{ item.outcome }}</span>
      <AgentReply :text="item.reply"/>
    </UiFold>
    <p v-if="!records.length">当前品牌暂无对话记录。</p>
    <template #footer>
      <UiAction class="button" type="button" @click="closeModal">关闭</UiAction>
    </template>
  </ModalShell>
</template>
