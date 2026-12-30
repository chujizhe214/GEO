<script setup>
defineProps({items:{type:Array,required:true},modelValue:String,label:String})
defineEmits(['update:modelValue'])
</script>
<template>
  <md-tabs class="material-tabs" :aria-label="label" :activeTabIndex.prop="Math.max(0,items.indexOf(modelValue))"
    @change="$emit('update:modelValue',items[$event.target.activeTabIndex])">
    <md-secondary-tab v-for="item in items" :key="item">{{item}}</md-secondary-tab>
  </md-tabs>
</template>
