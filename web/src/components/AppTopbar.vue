<script setup>
import WorkspaceSections from './WorkspaceSections.vue'
import BrandLogo from './BrandLogo.vue'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { DialogRoot,DialogPortal,DialogOverlay,DialogContent,DialogClose,DialogTitle } from 'reka-ui'
import { useRoute } from 'vue-router'
import { routeAllowed, state } from '@/store'
import { availableSections, sectionLabels } from '@/lib/nav'
import { productName } from '@/lib/product'
import { modal, openModal } from '@/ui'
import SearchModal from './modals/SearchModal.vue'
import BrandSwitcherModal from './modals/BrandSwitcherModal.vue'
import ProfileModal from './modals/ProfileModal.vue'
import Icon from './Icon.vue'
import LensMark from './LensMark.vue'

const route = useRoute()
const isHome = computed(() => route.name === 'home')
const desktop = window.matchMedia('(min-width: 1280px)')
const narrow = window.matchMedia('(max-width: 767px)')
const homeMenu = window.matchMedia('(max-width: 1023px)')
const expanded = ref(false)
const widthKey = 'geo:expanded-navigation'
function preferredWidth() {
  const saved = localStorage.getItem(widthKey)
  return !narrow.matches && (saved === null ? desktop.matches : saved === 'true')
}
const wide = ref(preferredWidth())
const animateDock = ref(false)
function toggleNav() {
  animateDock.value=true
  wide.value=!wide.value
  localStorage.setItem(widthKey,String(wide.value))
}
const localMenu = ref(null)
let menuScroll = 0
function rememberScroll({currentTarget}) {
  if (wide.value && currentTarget.clientHeight) menuScroll = currentTarget.scrollTop
}
const sections = computed(() => availableSections(routeAllowed))
const modules = computed(()=>sections.value.filter(group=>group.items[0][0]!=='home'))
const section = computed(() => sections.value.find(s => s.items.some(([name]) => name === route.name)))
const research = computed(() => sections.value.find(s => s.items.some(([name]) => name === 'agent')))
const operator = computed(() => state.user?.displayName || state.user?.username || '工作台用户')
const compactPage = computed(()=>['agent','overview','monitoring','autopilot','rewrite','writing','tasks','distribution'].includes(route.name))
const showPath = computed(()=>['agent','rewrite'].includes(route.name))
const groupNames = {agent:'研究',overview:'监测',strategy:'实验',tasks:'内容',field:'验证',commerce:'工具'}
const pageName = computed(()=>labels[route.name] || section.value?.items.find(([key])=>key===route.name)?.[2])
const labels = {...sectionLabels, lab:'检索对照', agent:'研究工作台'}
const first = group=>group.items[0][0]
const groupLabel = group=>group===research.value ? '智能研究' : group?.label
function destination(name) {
  if (name==='autopilot') return {name}
  if (name===route.name) return route.fullPath
  if (route.name==='strategy' && name==='rewrite' && route.query.study) return {name,query:{study:route.query.study}}
  return {name}
}
function skip() { document.getElementById('workspace')?.focus() }
function openDrawer() { expanded.value=true }
function resize(){expanded.value=false}
function adaptNav(){
  resize()
  animateDock.value=false
  wide.value=preferredWidth()
}
desktop.addEventListener('change',adaptNav)
narrow.addEventListener('change',adaptNav)
homeMenu.addEventListener('change',resize)
onBeforeUnmount(()=>{
  desktop.removeEventListener('change',adaptNav)
  narrow.removeEventListener('change',adaptNav)
  homeMenu.removeEventListener('change',resize)
})
watch([()=>route.fullPath,modal],resize)
// Keep the long list in place when returning from the icon rail or the landing page.
watch([wide,isHome], ([full,home])=>{
  if (full && !home) localMenu.value?.scrollTo({top:menuScroll})
}, {flush:'post'})
</script>

<template>
  <div class="work-frame" :data-workspace="isHome ? undefined : route.name" :class="isHome?'landing rail-hidden':['desk',{'desk-wide':wide,'dock-animated':animateDock}]">
    <a class="skip-rail" href="#workspace" @click.prevent="skip">跳至内容</a>
    <div v-if="isHome" class="workspace-body">
      <header class="topbar">
        <div class="global-bar">
            <RouterLink class="brand-home" to="/home" :aria-label="productName + ' 首页'"><LensMark/></RouterLink>
            <nav class="home-nav" aria-label="主导航">
              <RouterLink v-for="group in sections" :key="group.label" :to="destination(group.items[0][0])">
                {{ group===research ? '研究工作台' : group.label }}
              </RouterLink>
            </nav>

          <div class="topbar-actions">
            <small class="mode-note" v-if="state.demo || !state.defenseMode">{{ state.demo ? '离线演示' : '演示环境' }}</small>
            <UiAction type="button" aria-label="搜索工作台功能" title="搜索功能 (Ctrl + K)" class="search-trigger" @click="openModal(SearchModal)">
              <Icon name="search"/><span>搜索</span><kbd>Ctrl K</kbd>
            </UiAction>
            <UiAction class="brand-picker" type="button" aria-label="切换品牌工作台" :title="state.brand?.name" @click="openModal(BrandSwitcherModal)">
              <BrandLogo v-if="state.brand" :brand="state.brand" class="picker-logo"/><Icon v-else name="layers"/><span>{{state.brand?.name || '选择品牌'}}</span><Icon name="down"/>
            </UiAction>
            <UiAction class="rail-icon floating-profile" aria-label="账号设置" @click="openModal(ProfileModal)"><Icon name="user"/></UiAction>
            <UiAction type="button" class="rail-icon home-menu" aria-label="打开菜单"
                    :aria-expanded="expanded" :aria-controls="expanded ? 'drawer-nav' : undefined" @click="openDrawer"><Icon name="menu"/></UiAction>
          </div>
        </div>
      </header>
      <slot/>
    </div>
    <template v-else>
      <aside class="dock" aria-label="工作区">
        <UiAction class="brand-picker" aria-label="切换品牌工作台" :title="state.brand?.name" @click="openModal(BrandSwitcherModal)">
          <BrandLogo v-if="state.brand" :brand="state.brand" class="dock-logo"/>
          <span v-if="wide">{{state.brand?.name || '选择品牌'}}<small>切换品牌</small></span>
          <Icon v-if="wide" name="chevrons"/>
        </UiAction>
        <nav id="main-nav" ref="localMenu" class="dock-links" aria-label="工作区导航" @scroll="rememberScroll">
          <WorkspaceSections v-if="wide" :groups="modules" :labels="labels" :destination="destination"/>
          <template v-else>
            <RouterLink v-for="group in modules" :key="first(group)" :to="destination(first(group))" :class="{chosen:group===section}" :aria-label="groupLabel(group)" :data-hint="groupLabel(group)" data-hint-side="right">
              <Icon :name="group.icon"/>{{groupNames[first(group)]||groupLabel(group).slice(0,2)}}
            </RouterLink>
          </template>
        </nav>
        <div class="dock-base">
          <UiAction class="account-mark" :title="wide ? operator : '账号设置 · ' + operator" aria-label="账号设置" @click="openModal(ProfileModal)">
            <Icon name="settings"/><span v-if="wide">账号设置</span>
          </UiAction>
          <UiAction class="sidebar-switch" :title="wide?'折叠导航':'展开导航'" :aria-label="wide?'折叠导航':'展开导航'"
            :aria-expanded="wide" aria-controls="main-nav" @click="toggleNav"><Icon name="panel"/><span v-if="wide">折叠导航</span></UiAction>
        </div>
      </aside>
      <div class="desk-body">
        <header class="desk-bar">
          <div class="bar-wrap">
            <UiAction class="open-drawer" aria-label="全部功能" @click="openDrawer"><Icon name="menu" :size="21"/></UiAction>
            <nav v-if="!wide" class="module-tabs" :aria-label="groupLabel(section)">
              <RouterLink v-for="[key,icon,title] in section?.items" :key="key" :to="destination(key)">{{labels[key]||title}}</RouterLink>
            </nav>
            <h1 v-else-if="compactPage && !showPath" class="desk-title">{{pageName}}</h1>
            <div v-else class="desk-path">
              <span>{{groupLabel(section)}}</span><span aria-hidden="true">/</span>
              <h1 v-if="showPath" class="desk-title">{{pageName}}</h1><strong v-else>{{pageName}}</strong>
              <RouterLink v-if="route.name==='agent' && routeAllowed('autopilot')" :to="destination('autopilot')">前往自主优化 →</RouterLink>
            </div>
            <div v-if="route.name==='writing'" id="writing-tabs"/>
            <UiAction class="mobile-brand" aria-label="切换品牌工作台" @click="openModal(BrandSwitcherModal)">
              <span>{{state.brand?.name || '选择品牌'}}</span><Icon name="down" :size="15"/>
            </UiAction>
            <div class="desk-tools">
              <small v-if="state.demo||!state.defenseMode">{{state.demo?'离线演示':'演示环境'}}</small>
              <UiAction class="desk-search" aria-label="搜索工作台功能" title="搜索功能 (Ctrl + K)" @click="openModal(SearchModal)">
                <Icon name="search"/><span>全局搜索…</span><kbd>Ctrl K</kbd>
              </UiAction>
              <div id="page-tools"/>
              <UiAction class="mobile-account" aria-label="账号设置" @click="openModal(ProfileModal)"><Icon name="accountSettings" :size="21"/></UiAction>
            </div>
          </div>
        </header>
        <h1 v-if="compactPage" class="phone-title">{{pageName}}</h1>
        <div v-else-if="['optimization','strategy','lab','field','attribution'].includes(route.name)" class="desk-path phone-path">
          <span>{{groupLabel(section)}}</span><span aria-hidden="true">/</span><strong>{{pageName}}</strong>
        </div>
        <slot/>
      </div>
    </template>
    <DialogRoot v-model:open="expanded">
      <DialogPortal>
        <DialogOverlay class="layer-mask net-mask"/>
        <DialogContent class="mobile-drawer net-drawer" :aria-describedby="undefined">
          <div class="drawer-heading"><DialogTitle>全部功能</DialogTitle><DialogClose as-child><UiAction variant="icon" class="drawer-close" aria-label="关闭菜单"><Icon name="close"/></UiAction></DialogClose></div>
          <nav id="drawer-nav" aria-label="所有工作区">
            <WorkspaceSections :groups="modules" :labels="labels" :destination="destination" @navigate="resize"/>
          </nav>
          <UiAction class="drawer-profile" @click="openModal(ProfileModal)"><Icon name="user"/>{{operator}}<Icon name="settings"/></UiAction>
        </DialogContent>
      </DialogPortal>
    </DialogRoot>
  </div>
</template>
