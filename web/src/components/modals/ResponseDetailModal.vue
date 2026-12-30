<script setup>
import SourceLinks from '../SourceLinks.vue'
import { closeModal } from '@/ui'
import { displayTime, textLines } from '@/lib/format'
import ModalShell from '../ModalShell.vue'

defineProps({
  item: { type: Object, required: true }
})
</script>

<template>
  <ModalShell title="原始问答与采集记录" wide
              :subtitle="`${item.engine} · ${item.model} · ${displayTime(item.collectedAt)}`">
    <div class="response-meta">
      <span class="status-pill" :class="item.mentioned ? 'success' : 'neutral'">
        {{ item.mentioned ? (item.rank ? `提及 #${item.rank}` : '已提及，未列位次') : '未提及' }}
      </span>
      <span class="status-pill" :class="item.sentiment === 'positive' ? 'success' : item.sentiment === 'negative' ? 'danger' : 'neutral'">
        {{ item.sentiment === 'positive' ? '正面' : item.sentiment === 'negative' ? '负面' : '中性' }}
      </span>
      <span class="table-sub">{{ item.id ? '回答 #' + item.id + ' · ' : '' }}采集原文</span>
    </div>

    <div class="response-copy">
      <h3>{{ item.question }}</h3>
      <p v-for="(line, index) in textLines(item.answer)" :key="index">
        {{ line }}
      </p>
      <p v-if="!textLines(item.answer).length" class="table-sub">这条记录没有返回正文{{ item.error ? `：${item.error}` : '' }}。</p>

      <SourceLinks v-if="item.citations?.length" :items="item.citations" />
    </div>

    <template #footer>
      <UiAction class="button primary" type="button" @click="closeModal">关闭</UiAction>
    </template>
  </ModalShell>
</template>
<style scoped>
.response-meta{display:flex;align-items:center;flex-wrap:wrap;gap:8px;margin-bottom:14px}
.response-meta .table-sub{margin:0}
.response-copy{background:var(--glass-panel);border-radius:18px;padding:18px;border:1px solid var(--glass-stroke);box-shadow:var(--glass-highlight);overflow-wrap:anywhere}
.response-copy h3{font-size:16px;line-height:1.55;margin:0 0 14px}
.response-copy p{font-size:14px;line-height:1.85;margin:0 0 10px;color:var(--muted)}
.response-copy p:last-child{margin-bottom:0}
</style>
