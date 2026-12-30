<script setup>
import { watch } from 'vue'
import { DialogRoot, DialogPortal, DialogOverlay, DialogContent, DialogTitle, DialogClose } from 'reka-ui'
import { confirmation } from '@/lib/confirm'
import { modal } from '@/ui'
import { focusDialogField } from '@/ui-kit/focus'
import Icon from '@/components/Icon.vue'

defineProps({ title: { type: String, required: true }, drawer: Boolean, wide: Boolean })
const emit = defineEmits(['close'])

// The full evidence viewer and search box take over the workspace focus trap.
watch(modal, current => { if (current) emit('close') })
function escape(event) {
  if (confirmation.value || document.querySelector('.pick-anchor.active')) event.preventDefault()
}
</script>

<template>
  <DialogRoot :open="true" @update:open="!$event && emit('close')">
    <DialogPortal>
      <DialogOverlay class="layer-mask" :class="{ 'drawer-mask': drawer }"/>
      <DialogContent class="dialog-pane content-dialog" :class="{ drawer, wide }" :aria-describedby="undefined"
                     @open-auto-focus="focusDialogField" @escape-key-down="escape">
        <header>
          <DialogTitle>{{ title }}</DialogTitle>
          <DialogClose as-child>
            <UiAction variant="icon" aria-label="关闭"><Icon name="close"/></UiAction>
          </DialogClose>
        </header>
        <div class="content-body"><slot/></div>
      </DialogContent>
    </DialogPortal>
  </DialogRoot>
</template>

<style scoped>
.content-dialog{display:flex;flex-direction:column;overflow:hidden}
.content-dialog.wide{width:min(736px,100vw - 32px)}
.content-dialog header{display:flex;justify-content:space-between;align-items:center;padding:12px 16px 0 24px}
.content-dialog h2{margin:0;font-size:18px;font-weight:600}
.content-body{overflow:auto;min-height:0;padding:16px 24px 24px;overscroll-behavior:contain;overflow-wrap:anywhere}
.drawer-mask{backdrop-filter:blur(3px);background:rgb(0 0 0 / 12%)}
.content-dialog.drawer{
 inset:10px 10px 10px auto;max-height:none;width:min(320px,100% - 20px);border-radius:20px;
 border:1px solid var(--glass-stroke);transform:none;animation:show-side .16s ease-out;
 background:color-mix(in srgb,var(--surface) 85%,transparent);-webkit-backdrop-filter:var(--glass-blur);backdrop-filter:var(--glass-blur)
}
.drawer header{padding:6px 8px 6px 16px;min-height:56px;border-bottom:1px solid var(--glass-stroke)}
.drawer h2{font-size:15px}
.drawer .content-body{padding:16px}
@keyframes show-side{from{transform:translateX(100%)}}
@media(max-width:600px){
  .content-dialog header{padding-inline:16px 10px}
  .content-body{padding:14px 16px 20px}
}
</style>
