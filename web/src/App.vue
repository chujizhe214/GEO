<script setup>
import { onMounted, onUnmounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { routeMeta, sectionLabels } from './lib/nav'
import { productName } from './lib/product'
import { hasWorkspace, state, routeAllowed } from './store'
import { loginRequest, modal, openModal, requestLogin } from './ui'
import AppTopbar from './components/AppTopbar.vue'
import GuestHeader from './components/GuestHeader.vue'
import LoginDialog from './components/LoginDialog.vue'
import HomeView from './views/HomeView.vue'
import ToastHost from './components/ToastHost.vue'
import ModalHost from './components/ModalHost.vue'
import SearchModal from './components/modals/SearchModal.vue'
import WorkspaceProvider from './components/WorkspaceProvider.vue'
import { confirmation } from './lib/confirm'
import { followSystem } from './lib/workspaceTheme'

const route = useRoute()
const router = useRouter()
// The landing page and portalled dialogs share the same appearance.
watch(followSystem, automatic => {
  document.body.dataset.workspaceTheme = automatic ? 'system' : 'white'
}, { immediate: true })
onUnmounted(() => { delete document.body.dataset.workspaceTheme })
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
  const title = signedIn ? sectionLabels[name] || routeMeta[name]?.[1] : '首页'
  document.title = (title || '品牌工作台') + ' · ' + productName
}, { immediate: true })

function onKeydown(event) {
  if (!hasWorkspace.value || loginRequest.value || confirmation.value || event.defaultPrevented ||
      document.querySelector('.trial-sheet.presenting, .pick-anchor.active')) return
  if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
    event.preventDefault()
    openModal(SearchModal)
  }
}

onMounted(() => window.addEventListener('keydown', onKeydown, true))
onUnmounted(() => window.removeEventListener('keydown', onKeydown, true))
</script>

<template>
  <WorkspaceProvider>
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
  </WorkspaceProvider>
</template>
