<script setup>
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { closeModal } from '@/ui'
import { routeAllowed } from '@/store'
import { navSections, routeMeta, sectionLabels } from '@/lib/nav'
import ModalShell from '../ModalShell.vue'
import Icon from '../Icon.vue'

const router = useRouter()
const query = ref('')

const glyphOf = route => navSections.flatMap(section => section.items).find(item => item[0] === route)?.[1] || 'dashboard'

const items = computed(() => {
  const q = query.value.trim().toLowerCase()
  return Object.entries(routeMeta)
    .filter(([route]) => routeAllowed(route))
    .filter(([key, meta]) => !q || [...meta, sectionLabels[key] || '', key === 'agent' ? 'GEO Agent' : '']
      .some(label => label.toLowerCase().includes(q)))
})

function go(route) {
  closeModal()
  router.push({ name: route })
}
</script>

<template>
  <ModalShell title="全局搜索">
    <div class="command-search">
      <UiField v-model="query" class="input" data-search-row @keydown.enter.prevent="!$event.isComposing && items.length && go(items[0][0])" placeholder="输入功能名称，按回车打开" aria-label="搜索功能" autocomplete="off">
        <template #leading><Icon name="search"/></template>
      </UiField>
    </div>
    <div class="command-results">
      <UiAction v-for="[route, meta] in items" :key="route" class="command-item" type="button" @click="go(route)">
        <span class="muted"><Icon :name="glyphOf(route)" /></span>
        <span><strong>{{ meta[1] }}</strong><small v-if="meta[0] !== meta[1] || sectionLabels[route]">{{sectionLabels[route] || meta[0]}}</small></span>
        <Icon name="arrow"/>
      </UiAction>
      <p v-if="!items.length" class="form-help">没有匹配的功能。</p>
    </div>
  </ModalShell>
</template>
<style scoped>
.command-search .ui-field {width:100%}
.command-results {max-height:min(54dvh,460px);overflow:auto;scrollbar-width:thin;margin-top:14px}
.command-results .command-item {width:100%;display:grid;grid-template-columns:36px minmax(0,1fr) auto;gap:12px;align-items:center;
  padding:10px;border-radius:16px;color:var(--ink);text-align:left;line-height:1.5}
.command-item .muted {display:grid;place-items:center;width:36px;height:36px;border-radius:13px;background:var(--primary-soft);color:var(--primary)}
.command-item strong {font-size:14px;font-weight:600}
.command-item small {display:block;color:var(--muted);font-size:12px}
.command-item:first-child,.command-item:hover {background:var(--surface-soft)}
.command-item>.icon {color:var(--subtle)}
.command-results .form-help {text-align:center;padding:24px 0}
</style>
