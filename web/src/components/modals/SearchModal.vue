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
      <span><Icon name="search" /></span>
      <input v-model="query" class="input" data-search-row @keydown.enter.prevent="!$event.isComposing && items.length && go(items[0][0])" placeholder="搜索功能…" aria-label="搜索功能" autocomplete="off">
    </div>
    <div class="command-results">
      <button v-for="[route, meta] in items" :key="route" class="command-item" type="button" @click="go(route)">
        <span class="muted"><Icon :name="glyphOf(route)" /></span>
        <span><strong>{{ meta[1] }}</strong><small v-if="meta[0] !== meta[1] || sectionLabels[route]">{{sectionLabels[route] || meta[0]}}</small></span>
        <Icon name="arrow"/>
      </button>
      <p v-if="!items.length" class="form-help">没有匹配的功能。</p>
    </div>
  </ModalShell>
</template>
