<script setup>
import { ref } from 'vue'
import { DialogRoot, DialogPortal, DialogOverlay, DialogContent, DialogTitle, DialogDescription } from 'reka-ui'
import { hasWorkspace, login, state } from '@/store'
import { loginRequest } from '@/ui'
import { productName, tagline } from '@/lib/product'
import Icon from './Icon.vue'
import { focusDialogField } from '@/ui-kit/focus'
import LensMark from './LensMark.vue'

const username = ref('')
const password = ref('')
const busy = ref(false)
const error = ref(state.loginMessage)


function dismiss() {
  if (!busy.value) loginRequest.value = null
}

async function submit() {
  if (busy.value) return
  if (!username.value.trim() || !password.value) {
    error.value = !username.value.trim() ? '请输入账号' : '请输入密码'
    return
  }
  const { resume } = loginRequest.value
  busy.value = true
  error.value = ''
  try {
    await login(username.value.trim(), password.value)
    if (!hasWorkspace.value) {
      error.value = state.loginMessage || '工作台暂时无法打开，请重试。'
      return
    }
  } catch (e) {
    error.value = e.status === 401 ? '账号或密码错误，请重新输入。' : '登录失败，请稍后重试。'
    return
  } finally {
    busy.value = false
  }
  password.value = ''
  dismiss()
  await resume?.()
}
</script>

<template>
  <DialogRoot :open="true" @update:open="!$event && dismiss()">
    <DialogPortal>
      <DialogOverlay class="layer-mask"/>
      <DialogContent class="dialog-pane login-dialog" @open-auto-focus="focusDialogField">
        <UiForm id="login-form" class="login-card" :aria-busy="busy" @submit.prevent="submit">
          <UiAction class="dismiss" variant="icon" aria-label="关闭登录弹窗" :disabled="busy" @click="dismiss"><Icon name="close"/></UiAction>
          <LensMark symbol-only/>
          <DialogTitle>登录{{ productName }}</DialogTitle>
          <DialogDescription>{{ tagline }}</DialogDescription>
          <UiField id="login-username" v-model="username" label="账号" name="username" :readonly="busy"
                   @input="error=''" autocomplete="username" maxlength="80" @keydown.enter.prevent="submit"/>
          <UiField id="login-password" v-model="password" label="密码" type="password" name="password"
                   :readonly="busy" @input="error=''" autocomplete="current-password" @keydown.enter.prevent="submit"/>
          <p v-if="error" role="alert">{{error}}</p>
          <UiAction type="submit" variant="filled" :disabled="busy">{{busy ? '正在登录…' : '登录'}}<Icon name="arrow"/></UiAction>
        </UiForm>
      </DialogContent>
    </DialogPortal>
  </DialogRoot>
</template>