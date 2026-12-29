<script setup>
import { onMounted, onUnmounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { routeMeta } from './lib/nav'
import { productName } from './lib/product'
import { hasWorkspace, state, routeAllowed } from './store'
import { closeModal, loginRequest, modal, openModal, requestLogin } from './ui'
import AppTopbar from './components/AppTopbar.vue'
import GuestHeader from './components/GuestHeader.vue'
import LoginDialog from './components/LoginDialog.vue'
import HomeView from './views/HomeView.vue'
import ToastHost from './components/ToastHost.vue'
import ModalHost from './components/ModalHost.vue'
import SearchModal from './components/modals/SearchModal.vue'

const route = useRoute()
const router = useRouter()
watch(() => [hasWorkspace.value, state.defenseMode, state.user?.role], () => {
  if (hasWorkspace.value && route.name && !routeAllowed(route.name)) router.replace('/home')
})
watch(hasWorkspace, available => {
  if (available) {
    window.scrollTo({ top: 0, behavior: 'instant' })
  } else if (state.loginMessage) {
    const destination = route.fullPath
    requestLogin(() => router.push(destination))
    router.replace('/home')
  }
})

watch(() => route.name, () => {
  window.scrollTo({ top: 0, behavior: 'instant' })
})

watch(() => [route.name, hasWorkspace.value], ([name, signedIn]) => {
  const title = signedIn ? routeMeta[name]?.[1] : '首页'
  document.title = (title || '品牌工作台') + ' · ' + productName
}, { immediate: true })

function onKeydown(event) {
  if (!hasWorkspace.value || loginRequest.value || document.querySelector('.trial-sheet.presenting')) return
  if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
    event.preventDefault()
    openModal(SearchModal)
  }
  if (event.key === 'Escape') {
    if (modal.value) closeModal()
  }
}

onMounted(() => window.addEventListener('keydown', onKeydown))
onUnmounted(() => window.removeEventListener('keydown', onKeydown))
</script>

<template>
  <div v-if="!hasWorkspace" class="work-frame landing rail-hidden">
    <GuestHeader/>
    <main id="workspace" class="main-shell home-shell" data-page="home" tabindex="-1">
      <HomeView guest/>
    </main>
  </div>
  <main v-else-if="route.name==='defense'" id="workspace" tabindex="-1" :inert="!!modal">
    <router-view :key="state.brand.id" />
  </main>
  <AppTopbar v-else :inert="!!modal">
    <main id="workspace" class="main-shell" :data-page="route.name"
          :class="route.name === 'home' ? 'home-shell' : 'view'" tabindex="-1">
      <router-view v-if="routeAllowed(route.name)" :key="state.brand.id" />
    </main>
  </AppTopbar>
  <LoginDialog v-if="loginRequest"/>
  <ToastHost />
  <ModalHost />
</template>
