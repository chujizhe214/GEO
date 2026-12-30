<script setup>
import { computed, ref } from 'vue'
import { ComboboxRoot, ComboboxAnchor, ComboboxTrigger, ComboboxContent, ComboboxInput, ComboboxPortal, ComboboxViewport, ComboboxEmpty, ComboboxItem, ComboboxItemIndicator } from 'reka-ui'
import Icon from './Icon.vue'

defineOptions({inheritAttrs:false})
const props = defineProps({
  modelValue: [String,Number], nullable:Boolean, searchable:Boolean, disabled:Boolean, id:String,
  placeholder:{ type:String, default:'请选择' }, ariaLabel:String
})
const emit = defineEmits(['update:modelValue','change'])
const open = ref(false)
const selected = computed(()=>props.nullable && props.modelValue===null ? '__none__' : props.modelValue)
const documentRoot = () => document.fullscreenElement || document.body
function openOptions(event) {
  if (!open.value && props.searchable) event.currentTarget.select()
  open.value = true
}
function choose(value) {
  if (value===undefined) return
  const next = props.nullable && value==='__none__' ? null : value
  emit('update:modelValue', next)
  emit('change',next)
}
// Options may be grouped by v-for fragments. Read their labels while rendering
// so a disabled, filtered or newly loaded item never leaves a stale caption.
function options(nodes) {
  return (nodes || []).flatMap(n=>{
    if (Array.isArray(n.children)) return options(n.children)
    if (!n.props || !('value' in n.props)) return []
    const text = n.children.default().map(t=>t.children).join('').trim()
    return [{ value:n.props.value, disabled:'disabled' in n.props && n.props.disabled!==false, text, label:n.props.label || text }]
  })
}
</script>
<template>
  <div v-bind="$attrs" class="work-select" :data-value="modelValue">
    <ComboboxRoot class="pick-root" v-for="items in [options($slots.default?.())]" :key="0" v-model:open="open"
      :disabled="disabled" :model-value="selected"
      :ignore-filter="!searchable" @update:model-value="choose">
      <ComboboxAnchor class="pick-anchor" :class="{active:open}">
        <ComboboxInput :id="id" :aria-label="ariaLabel" :readonly="!searchable" class="pick-input" :placeholder="placeholder"
          :display-value="val=>items.find(item=>item.value===val)?.text || ''"
          :data-hint="open ? undefined : items.find(item=>item.value===selected)?.text || placeholder"
          @click="openOptions" @focus="searchable && $event.currentTarget.select()" @keydown.enter.stop />
        <ComboboxTrigger class="pick-trigger" aria-label="展开选项"><Icon name="down" :size="15"/></ComboboxTrigger>
      </ComboboxAnchor>
      <ComboboxPortal :to="documentRoot()">
        <ComboboxContent position="popper" :side-offset="6" :collision-padding="12" class="pick-menu">
          <ComboboxViewport>
            <ComboboxEmpty class="pick-empty">{{searchable?'暂无匹配项':'暂无可选项'}}</ComboboxEmpty>
            <ComboboxItem v-for="item in items" :key="item.value" :value="item.value" :text-value="item.label" :disabled="item.disabled" class="pick-option">
              {{ item.text }}<ComboboxItemIndicator><Icon name="check" :size="16"/></ComboboxItemIndicator>
            </ComboboxItem>
          </ComboboxViewport>
        </ComboboxContent>
      </ComboboxPortal>
    </ComboboxRoot>
  </div>
</template>
