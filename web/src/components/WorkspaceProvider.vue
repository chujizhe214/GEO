<script setup>
import { onBeforeUnmount, watch } from 'vue'
import { useRoute } from 'vue-router'
import { AlertDialogRoot, AlertDialogOverlay, AlertDialogContent, AlertDialogPortal, AlertDialogTitle, AlertDialogDescription, AlertDialogCancel } from 'reka-ui'
import { confirmation, finishConfirmation } from '@/lib/confirm'
import { state } from '@/store'
import Icon from './Icon.vue'
import ActionHint from '@/ui-kit/ActionHint.vue'

const route=useRoute()
watch(()=>[route.fullPath,state.brand?.id,state.user?.username],()=>finishConfirmation())
onBeforeUnmount(()=>finishConfirmation())
</script>

<template>
  <ActionHint/>
  <slot/>
  <AlertDialogRoot :open="!!confirmation" @update:open="!$event && finishConfirmation()">
    <AlertDialogPortal>
      <AlertDialogOverlay class="layer-mask confirm-mask"/>
      <AlertDialogContent class="dialog-pane confirm-pane" :class="{destructive:confirmation?.danger}">
        <div class="dialog-symbol"><Icon :name="confirmation?.danger?'alert':'shield'" :size="24"/></div>
        <AlertDialogTitle class="dialog-title">{{confirmation?.title}}</AlertDialogTitle>
        <AlertDialogDescription class="dialog-copy">{{confirmation?.content}}</AlertDialogDescription>
        <div class="dialog-options">
          <AlertDialogCancel as-child><UiAction variant="text">取消</UiAction></AlertDialogCancel>
          <!-- The controlled root closes when the result is recorded. A close
               trigger here would resolve the request as cancelled first. -->
          <UiAction variant="filled" @click="finishConfirmation(true)">{{confirmation?.okText}}</UiAction>
        </div>
      </AlertDialogContent>
    </AlertDialogPortal>
  </AlertDialogRoot>
</template>
