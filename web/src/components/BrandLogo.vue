<script setup>
import { computed, ref, watch } from 'vue'
import Icon from './Icon.vue'

const props = defineProps({ brand: { type: Object, required: true } })
const failed = ref(false)
const icon = computed(() => {
  const { name, website } = props.brand
  if (name === '小米汽车') return '/brands/xiaomiev.ico'
  if (name === '华为手机') return '/brands/huawei.png'
  if (name === '雷柏') return '/brands/rapoo.svg'
  try {
    const site = new URL(website)
    if (site.protocol !== 'https:' || site.port || !/^[a-z0-9.-]+\.[a-z]{2,}$/i.test(site.hostname)) return ''
    return site.origin + '/favicon.ico'
  } catch { return '' }
})
watch(icon, () => { failed.value = false })
</script>

<template>
  <span class="brand-avatar brand-logo" aria-hidden="true">
    <img v-if="icon && !failed" :src="icon" alt="" referrerpolicy="no-referrer"
         :class="{ edge: icon.endsWith('/xiaomiev.ico') }" @error="failed=true">
    <Icon v-else name="globe" :size="19"/>
  </span>
</template>

<style scoped>
.brand-logo { flex: none; background: white; color: #515c6c; overflow: hidden; border-radius: 27%; }
.brand-logo img { display: block; width: 76%; height: 76%; object-fit: contain; }
.brand-logo img.edge { width: 100%; height: 100%; }
</style>
