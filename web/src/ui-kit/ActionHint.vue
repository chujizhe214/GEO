<script setup>
import {onMounted,onBeforeUnmount,nextTick,ref} from 'vue'
const text=ref(''),tip=ref(null)
let timer,anchor
function hide() {
  clearTimeout(timer)
  text.value=''
  anchor=null
}
function show(event) {
  const element=event.target.closest?.('[data-hint]')
  if (!element || element===anchor || event.pointerType==='touch') return
  hide()
  anchor=element
  timer=setTimeout(async()=>{
    if (!element.isConnected) return hide()
    text.value=element.dataset.hint
    await nextTick()
    if (!tip.value) return
    const {left,width,top,bottom}=element.getBoundingClientRect()
    const gutter=tip.value.offsetWidth/2+10
    tip.value.style.left=Math.max(gutter,Math.min(left+width/2,innerWidth-gutter))+'px'
    const above=top-tip.value.offsetHeight-10
    tip.value.style.top=(above>=8?above:bottom+10)+'px'
  },420)
}
function leave(e){if(anchor && !anchor.contains(e.relatedTarget)) hide()}
const events={pointerover:show,pointerout:leave,focusin:show,focusout:leave,pointerdown:hide,keydown:hide,scroll:hide}
onMounted(()=>Object.entries(events).forEach(([name,fn])=>document.addEventListener(name,fn,true)))
onBeforeUnmount(()=>{
  hide()
  Object.entries(events).forEach(([name,fn])=>document.removeEventListener(name,fn,true))
})
</script>
<template><Teleport to="body"><div v-if="text" ref="tip" class="ui-tip" role="tooltip">{{ text }}</div></Teleport></template>
