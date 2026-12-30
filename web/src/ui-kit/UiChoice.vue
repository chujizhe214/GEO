<script setup>
import { computed } from 'vue'
const props = defineProps({
  modelValue:[Boolean,Array], checked:Boolean, value:[String,Number], toggle:Boolean
})
const emit = defineEmits(['update:modelValue','change'])
const chosen = computed(()=>Array.isArray(props.modelValue)
  ? props.modelValue.includes(props.value) : props.modelValue || props.checked)
function update(event) {
  const next = props.toggle ? event.target.selected : event.target.checked
  const list = props.modelValue
  emit('update:modelValue', Array.isArray(list)
    ? next ? [...list, props.value] : list.filter(v=>v!==props.value) : next)
  emit('change',event)
}
</script>

<template>
  <md-switch v-if="toggle" class="ui-switch" :selected.prop="chosen" @change="update"/>
  <md-checkbox v-else class="ui-check" :checked.prop="chosen" @change="update"/>
</template>
