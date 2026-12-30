<script setup>
import SourceLinks from '../SourceLinks.vue'
import { closeModal } from '@/ui'
import { displayTime, textLines } from '@/lib/format'
import ModalShell from '../ModalShell.vue'

defineProps({
  items: { type: Array, default: () => [] }
})
</script>

<template>
  <ModalShell title="监控问题原始回答" wide>
    <UiFold v-for="item in items" :key="item.id" class="evidence-card">
      <template #title>#{{ item.id }} · {{ item.engine }} · {{ item.model }} · {{ displayTime(item.collectedAt) }}</template>
      <p v-if="item.error">{{ item.error }}</p>
      <template v-else>
        <p v-for="(line, index) in textLines(item.answer)" :key="index">{{ line }}</p>
      </template>
      <SourceLinks v-if="item.citations?.length" :items="item.citations" />
    </UiFold>
    <p v-if="!items.length">当前问题暂无采集记录。</p>
    <template #footer>
      <UiAction class="button" type="button" @click="closeModal">关闭</UiAction>
    </template>
  </ModalShell>
</template>
