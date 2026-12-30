<script setup>
import { agentName } from '@/lib/product'
</script>

<template>
  <div class="signature">
    <b>{{ agentName }}</b>
    <slot/>
  </div>
</template>

<style scoped>
.signature{display:flex;gap:.55rem;align-items:center;margin:0 0 .65rem;min-width:0;color:var(--ink)}
.signature b{font-size:.96rem;font-weight:620;white-space:nowrap}
</style>
