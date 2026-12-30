<script setup>
defineProps({ items: { type: Array, required: true } })
const labels = { CITED: '模型标注', SEARCH_RESULT: '搜索候选', TEXT_URL: '正文链接' }
</script>
<template>
  <div class="reference-list">
    <b>模型标注 {{ items.filter(i => i.origin === 'CITED').length }} 条 · 全部链接 {{ items.length }} 条</b>
    <UiFold v-for="item in items" :key="item.id || item.url">
      <template #title>
        <span :class="{ cited: item.origin === 'CITED' }">{{ labels[item.origin] || '未分类' }} S{{ item.id }}</span>
        {{ item.title || item.domain }}
      </template>
      <p>{{ item.snippet || '无搜索摘要' }}</p>
      <a v-if="/^https?:\/\//i.test(item.url)" :href="item.url" target="_blank" rel="noreferrer">{{ item.url }}</a>
    </UiFold>
  </div>
</template>
<style scoped>
.reference-list { margin-top: 12px; font-size: 13px; line-height: 1.8; overflow-wrap: anywhere }
.fold-title { cursor: pointer; padding: 5px 0 }
span { color: var(--muted); margin-right: 6px }
.cited, a { color: var(--teal) }
</style>
