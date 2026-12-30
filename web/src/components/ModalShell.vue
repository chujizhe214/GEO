<script setup>
import { DialogRoot, DialogPortal, DialogOverlay, DialogContent, DialogTitle, DialogDescription, DialogClose } from 'reka-ui'
import { closeModal } from '@/ui'
import { confirmation } from '@/lib/confirm'
import Icon from './Icon.vue'
import { focusDialogField } from '@/ui-kit/focus'
defineProps({title:String,subtitle:String,wide:Boolean})
function escape(event) {
  if (confirmation.value || document.querySelector('.pick-anchor.active')) event.preventDefault()
}
</script>
<template>
  <DialogRoot :open="true" @update:open="!$event && closeModal()">
    <DialogPortal>
      <DialogOverlay class="layer-mask"/>
      <DialogContent class="dialog-pane modal" :class="{wide}" @open-auto-focus="focusDialogField" @escape-key-down="escape">
        <div class="modal-header">
          <div>
            <DialogTitle>{{title}}</DialogTitle>
            <DialogDescription :class="{'visually-hidden':!subtitle}">{{subtitle || title}}</DialogDescription>
          </div>
          <DialogClose as-child><UiAction variant="icon" class="modal-close" aria-label="关闭"><Icon name="close" :size="18"/></UiAction></DialogClose>
        </div>
        <div class="modal-body"><slot/></div>
        <div v-if="$slots.footer" class="modal-footer"><slot name="footer"/></div>
      </DialogContent>
    </DialogPortal>
  </DialogRoot>
</template>
