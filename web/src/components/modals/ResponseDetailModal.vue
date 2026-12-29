<script setup>
import SourceLinks from '../SourceLinks.vue'
import { closeModal } from '@/ui'
import { displayTime, textLines } from '@/lib/format'
import ModalShell from '../ModalShell.vue'
import Icon from '../Icon.vue'

defineProps({
  item: { type: Object, required: true }
})
</script>

<template>
  <ModalShell title="原始问答与采集记录" wide
              :subtitle="`${item.engine} · ${item.model} · ${displayTime(item.collectedAt)}`">
    <div style="display:flex;align-items:center;gap:9px;margin-bottom:16px">
      <span class="status-pill" :class="item.mentioned ? 'success' : 'neutral'">
        {{ item.mentioned ? (item.rank ? `提及 #${item.rank}` : '已提及，未列位次') : '未提及' }}
      </span>
      <span class="status-pill" :class="item.sentiment === 'positive' ? 'success' : item.sentiment === 'negative' ? 'danger' : 'neutral'">
        {{ item.sentiment === 'positive' ? '正面' : item.sentiment === 'negative' ? '负面' : '中性' }}
      </span>
      <span class="table-sub">回答 #{{ item.id }} · 采集原文</span>
    </div>

    <div style="background:var(--surface-soft);border-radius:11px;padding:16px">
      <div class="fake-question" style="background:var(--surface);padding:10px;border-radius:8px;font-size:11px;margin-bottom:13px">
        Q：{{ item.question }}
      </div>
      <p v-for="(line, index) in textLines(item.answer)" :key="index" style="font-size:11px;line-height:1.9;margin:0 0 8px;color:#465064">
        {{ line }}
      </p>
      <p v-if="!textLines(item.answer).length" class="table-sub">这条记录没有返回正文{{ item.error ? `：${item.error}` : '' }}。</p>

      <SourceLinks v-if="item.citations?.length" :items="item.citations" />
    </div>

    <template #footer>
      <button class="button primary" type="button" @click="closeModal">关闭</button>
    </template>
  </ModalShell>
</template>
