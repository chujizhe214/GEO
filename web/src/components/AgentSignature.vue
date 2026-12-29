<script setup>
import lens from '@/assets/lens.png'
import OpticalLens from './OpticalLens.vue'
import { agentName } from '@/lib/product'
defineProps({ active:Boolean })
</script>

<template>
  <div class="signature">
    <OpticalLens v-if="active"/>
    <img v-else :src="lens" alt="" draggable="false">
    <b>{{ agentName }}</b>
    <slot/>
  </div>
</template>

<style scoped>
.signature{display:flex;gap:.55rem;align-items:center;margin:0 0 .65rem;min-width:0;color:var(--ink)}
.signature b{font-size:.96rem;font-weight:620;white-space:nowrap}
.signature img,.signature .optical-lens{width:2.8rem;height:2.52rem;object-fit:contain;margin-left:-.3rem;flex:none}
.signature img{mix-blend-mode:multiply}
@media(prefers-color-scheme:dark){.signature img{mix-blend-mode:screen;filter:invert(1) hue-rotate(184deg) saturate(1.3) contrast(1.06)}}
</style>
