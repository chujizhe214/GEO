<script setup>
import { productName } from '@/lib/product'
import mark from '@/assets/zhiyu.svg'
defineProps({ symbolOnly: Boolean })
</script>

<template>
  <span class="imprint">
    <img :src="mark" width="32" height="32" alt="" draggable="false">
    <span v-if="!symbolOnly">{{ productName }}</span>
  </span>
</template>

<style scoped>
.imprint{display:inline-flex;align-items:center;gap:8px;color:var(--ink);font:700 19px/1.1 var(--font);white-space:nowrap;letter-spacing:-.025em}
.imprint img{display:block;flex:none;width:1.75em;height:1.75em}
</style>
