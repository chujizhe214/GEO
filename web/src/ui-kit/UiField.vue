<script setup>
import { ref } from 'vue'
defineOptions({inheritAttrs:false})
const props = defineProps({
  modelValue:[String,Number], value:[String,Number], type:{type:String,default:'text'},
  rows:[Number,String], maxlength:[Number,String], readonly:Boolean, multiline:Boolean
})
const emit = defineEmits(['update:modelValue'])
const field = ref(null)
function update(event) {
  if (!event.isComposing) emit('update:modelValue',event.currentTarget.value)
}
defineExpose({
  focus:(options)=>field.value?.focus(options),
  scrollIntoView:options=>field.value?.scrollIntoView(options),
  getBoundingClientRect:()=>field.value.getBoundingClientRect()
})
</script>

<template>
  <md-outlined-text-field ref="field" class="ui-field" :class="{multiline}" v-bind="$attrs"
    :type="multiline?'textarea':type" :rows.prop="Number(rows)||3" :readOnly.prop="readonly"
    :maxLength.prop="maxlength ? Number(maxlength) : -1"
    :value.prop="modelValue ?? value ?? ''" @input="update" @compositionend="update">
    <span v-if="$slots.leading" slot="leading-icon" class="field-icon"><slot name="leading"/></span>
    <span v-if="$slots.trailing" slot="trailing-icon" class="field-icon"><slot name="trailing"/></span>
  </md-outlined-text-field>
</template>
