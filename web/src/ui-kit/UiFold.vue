<script setup>
import { ref, watch } from 'vue'
import { CollapsibleRoot, CollapsibleTrigger, CollapsibleContent } from 'reka-ui'
import Icon from '@/components/Icon.vue'
const props = defineProps({open:Boolean, locked:Boolean})
const expanded = ref(props.open)
watch(()=>props.open, value=>expanded.value=value)
defineExpose({open:expanded})
</script>

<template>
  <CollapsibleRoot v-model:open="expanded" :disabled="locked" class="fold-panel" @reveal.stop="expanded=true">
    <CollapsibleTrigger class="fold-title">
      <Icon name="chevron" class="fold-arrow" :size="15"/>
      <span class="fold-caption"><slot name="title"/></span>
    </CollapsibleTrigger>
    <CollapsibleContent force-mount class="fold-content" :hidden="!expanded">
      <slot/>
    </CollapsibleContent>
  </CollapsibleRoot>
</template>
