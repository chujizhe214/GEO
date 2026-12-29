<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { hasWorkspace, login, state } from '@/store'
import { loginRequest } from '@/ui'
import { productName, tagline } from '@/lib/product'
import Icon from './Icon.vue'
import LensMark from './LensMark.vue'

const dialog = ref(null)
const username = ref('')
const password = ref('')
const busy = ref(false)
const error = ref(state.loginMessage)

onMounted(() => dialog.value.showModal())
onBeforeUnmount(() => dialog.value.close())

function dismiss() {
  if (!busy.value) loginRequest.value = null
}

async function submit() {
  if (busy.value || !username.value.trim() || !password.value) return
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
  <dialog ref="dialog" class="login-dialog" aria-labelledby="login-title"
          @cancel.prevent="dismiss" @click.self="dismiss">
    <form id="login-form" class="login-card" :aria-busy="busy" @submit.prevent="submit">
      <button class="dismiss" type="button" aria-label="关闭登录弹窗" :disabled="busy" @click="dismiss"><Icon name="close"/></button>
      <LensMark symbol-only/>
      <h2 id="login-title">登录{{ productName }}</h2>
      <p class="description">{{ tagline }}</p>
      <label for="login-username">账号</label>
      <div class="control">
        <Icon name="user"/>
        <input id="login-username" v-model="username" name="username" autofocus :readonly="busy" @input="error=''"
               autocomplete="username" placeholder="请输入账号" maxlength="80" required>
      </div>
      <label for="login-password">密码</label>
      <div class="control">
        <Icon name="lock"/>
        <input id="login-password" v-model="password" type="password" name="password" :readonly="busy" @input="error=''"
               autocomplete="current-password" placeholder="请输入密码" required>
      </div>
      <p v-if="error" class="login-error" role="alert">{{error}}</p>
      <button type="submit" :disabled="busy">
        {{busy ? '正在登录…' : '登录'}} <Icon name="arrow"/>
      </button>
    </form>
  </dialog>
</template>

<style scoped>
:global(body:has(.login-dialog[open])){overflow:hidden}
.login-dialog{
  position:fixed;inset:0;width:min(26.25rem,100% - 2rem);max-width:none;max-height:calc(100dvh - 2rem);
  padding:0;border:1px solid var(--line);border-radius:1.65rem;margin:auto;
  background:var(--surface);color:var(--ink);box-shadow:0 28px 100px #050f292b,0 3px 18px #020b220d
}
.login-dialog::backdrop{background:rgb(12 18 30 / 34%);backdrop-filter:blur(12px) saturate(115%)}
.login-card{padding:clamp(1.45rem,5vw,2.35rem);text-align:left}
.dismiss{position:absolute;right:1rem;top:1rem;width:44px;height:44px;border:0;background:none;display:grid;place-items:center}
.dismiss .icon{background:var(--bg-grouped);width:2rem;height:2rem;padding:.48rem;border-radius:50%;color:var(--muted)}
.dismiss:hover .icon{background:var(--selected);color:var(--ink)}
button:not(:disabled){cursor:pointer}
.imprint{display:flex;justify-content:center;margin:0 auto .95rem}
.imprint :deep(img){width:3.15rem;height:3.15rem}
h2{font-size:clamp(1.54rem,5vw,1.78rem);letter-spacing:-.04em;font-weight:650;margin:0;text-align:center}
.description{font-size:.94rem;line-height:1.55;text-align:center;color:var(--muted);margin:.52rem 0 1.8rem}
label{display:block;font-size:.9rem;font-weight:550;margin:1.1rem 0 .52rem}
.control{position:relative}
.control .icon{position:absolute;color:var(--muted);left:1rem;top:calc(50% - 9px);pointer-events:none}
input{background:var(--bg-grouped);border:1px solid var(--line);color:var(--ink);height:3.18rem;padding:0 .95rem 0 2.85rem;width:100%;font-size:1rem;border-radius:.88rem}
input:focus{background:var(--surface);outline:2px solid var(--accent-graphic);outline-offset:1px}
input::placeholder{color:var(--placeholder)}
.login-error{margin:1rem 0 0;color:var(--red);line-height:1.5}
button[type=submit]{display:flex;justify-content:center;align-items:center;gap:.75rem;background:var(--ink);color:var(--surface);border:0;font-size:1rem;font-weight:600;border-radius:var(--pill);width:100%;min-height:3.15rem;margin-top:1.75rem}
button[type=submit]:not(:disabled):hover{opacity:.86}
button:disabled{opacity:.62}
@media(prefers-color-scheme:dark){.login-dialog::backdrop{background:rgb(3 5 12 / 57%)}}
@media(prefers-reduced-motion:no-preference){
  .login-dialog[open]{animation:rise .26s cubic-bezier(.16,.78,.28,1)}
  .login-dialog[open]::backdrop{animation:shade .2s ease-out}
  @keyframes rise{from{opacity:0;transform:translateY(9px) scale(.975)}}
  @keyframes shade{from{opacity:0}}
}
@media(prefers-reduced-transparency:reduce){.login-dialog::backdrop{backdrop-filter:none;background:#111a}}
</style>
