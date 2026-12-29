<script setup>
import BrandLogo from './BrandLogo.vue'
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { routeAllowed, state } from '@/store'
import { availableSections, routeMeta, sectionLabels } from '@/lib/nav'
import { productName } from '@/lib/product'
import { modal, openModal } from '@/ui'
import SearchModal from './modals/SearchModal.vue'
import BrandSwitcherModal from './modals/BrandSwitcherModal.vue'
import ProfileModal from './modals/ProfileModal.vue'
import Icon from './Icon.vue'
import LensMark from './LensMark.vue'

const route = useRoute()
const router = useRouter()
const isHome = computed(() => route.name === 'home')
const compact = window.matchMedia('(max-width: 900px)')
const expanded = ref(false)
const collapsed = ref(localStorage.getItem('geo:compact-rail') === 'true')
const toggle = ref(null)
function skip() { document.getElementById('workspace')?.focus() }
const drawer = ref(null)
const sections = computed(() => availableSections(routeAllowed))
const section = computed(() => sections.value.find(s => s.items.some(([name]) => name === route.name)))
const research = computed(() => sections.value.find(s => s.items.some(([name]) => name === 'agent')))
const currentTitle = computed(() => sectionLabels[route.name] || routeMeta[route.name]?.[1])
const showTabs = computed(() => section.value?.items.length > 1 && section.value !== research.value)
const tabs = [['home','home','首页'],['autopilot','orbit','自主优化'],['agent','compass','研究'],['overview','columns','监测']]
const agentNav = computed(() => [['autopilot','orbit','自主优化'],['defense','expand','现场答辩'],['quick','zap','数据快查']].filter(([key])=>routeAllowed(key)))
const operator = computed(() => state.user?.displayName || state.user?.username || '工作台用户')

function destination(name) {
  if (name === 'autopilot') return { name }
  if (name === route.name) return route.fullPath
  if (route.name === 'strategy' && name === 'rewrite' && route.query.study) return { name, query: { study: route.query.study } }
  return { name }
}
function openSection(group) {
  expanded.value = false
  router.push(destination(group.items[0][0]))
}
function dismiss() {
  if (!expanded.value) return
  expanded.value = false
  nextTick(() => toggle.value?.focus())
}
function openDrawer() {
  expanded.value = true
  nextTick(() => drawer.value?.querySelector('button[aria-current], a[aria-current]')?.focus())
}
function resize() { expanded.value = false }
compact.addEventListener('change',resize)
onBeforeUnmount(()=>compact.removeEventListener('change',resize))
watch(collapsed, value => localStorage.setItem('geo:compact-rail', String(value)))
watch([() => route.fullPath, modal], resize)
</script>

<template>
  <div class="work-frame" :class="{landing:isHome,'rail-hidden':isHome || collapsed,'drawer-open':expanded}" @keydown.esc="dismiss">
    <a v-if="!expanded" class="skip-rail" href="#workspace" @click.prevent="skip">跳至内容</a>
    <aside v-if="!isHome || expanded" ref="drawer" class="rail" aria-label="工作台导航">
      <div class="rail-heading">
        <RouterLink to="/home" class="brand-home" :aria-label="productName + ' 首页'" @click="resize"><LensMark/></RouterLink>
        <button type="button" class="rail-icon drawer-close" aria-label="关闭菜单" @click="dismiss"><Icon name="close"/></button>
      </div>
      <nav id="main-nav" aria-label="主导航">
        <template v-for="group in sections" :key="group.label">
          <small v-if="group===research" class="nav-label">Agent 工具</small>
          <small v-if="group.items[0][0]==='overview'" class="nav-label">工作空间</small>
          <button class="nav-item" type="button" :aria-label="group===research?'研究工作台':group.label"
            :aria-current="section===group && (group!==research || route.name==='agent') ? 'page' : undefined"
            @click="openSection(group)">
            <Icon :name="group===research?'compass':group.icon"/>
            {{group===research?'研究工作台':group.label}}
            <Icon v-if="group!==research && group.items.length>1" class="nav-next" name="chevron"/>
          </button>
          <template v-if="group===research">
            <RouterLink v-for="[key,icon,label] in agentNav" :key="key"
              class="nav-item" :to="destination(key)" @click="resize">
              <Icon :name="icon"/>{{ label }}
            </RouterLink>
          </template>
        </template>
      </nav>
      <div class="rail-foot">
        <button type="button" class="profile-trigger" aria-label="账号设置" @click="openModal(ProfileModal)">
          <span class="user-mark"><Icon name="user"/></span>
          <span class="user-copy"><b>{{ operator }}</b><small>{{ state.user?.role==='OPERATOR'?'运营账号':'编辑账号' }}</small></span>
          <Icon name="settings"/>
        </button>
      </div>
    </aside>
    <div v-if="expanded" class="nav-shade" @click="dismiss" aria-hidden="true"></div>
    <div class="workspace-body" :inert="expanded">
      <header class="topbar">
        <div class="global-bar">
          <template v-if="isHome">
            <RouterLink class="brand-home" to="/home" :aria-label="productName + ' 首页'"><LensMark/></RouterLink>
            <nav class="home-nav" aria-label="主导航">
              <RouterLink v-for="group in sections" :key="group.label" :to="destination(group.items[0][0])">
                {{ group.label }}
              </RouterLink>
            </nav>
          </template>
          <div v-else class="where">
            <button class="rail-icon sidebar-switch" type="button" :aria-label="collapsed?'显示侧栏':'收起侧栏'"
                    :title="collapsed?'显示侧栏':'收起侧栏'" aria-controls="main-nav" :aria-expanded="!collapsed" @click="collapsed=!collapsed">
              <Icon name="panel"/>
            </button>
            <RouterLink class="mobile-home" to="/home"><LensMark/></RouterLink>
            <span class="trail">
              <RouterLink v-if="collapsed" to="/home">首页</RouterLink>
              <Icon v-if="collapsed" name="chevron"/>
              <span>{{ section?.label }}</span>
              <Icon name="chevron"/><strong>{{ currentTitle }}</strong>
            </span>
          </div>
          <div class="topbar-actions">
            <small class="mode-note" v-if="state.demo || !state.defenseMode">{{ state.demo ? '离线演示' : '演示环境' }}</small>
            <button type="button" aria-label="搜索工作台功能" title="搜索功能 (Ctrl + K)" class="search-trigger" @click="openModal(SearchModal)">
              <Icon name="search"/><span>搜索</span><kbd>Ctrl K</kbd>
            </button>
            <button class="brand-picker" type="button" aria-label="切换品牌工作台" :title="state.brand?.name" @click="openModal(BrandSwitcherModal)">
              <BrandLogo v-if="state.brand" :brand="state.brand" class="picker-logo"/><Icon v-else name="layers"/><span>{{state.brand?.name || '选择品牌'}}</span><Icon name="down"/>
            </button>
            <button v-if="isHome || collapsed" class="rail-icon floating-profile" aria-label="账号设置" @click="openModal(ProfileModal)"><Icon name="user"/></button>
            <button v-if="isHome" ref="toggle" type="button" class="rail-icon home-menu" aria-label="打开菜单"
                    :aria-expanded="expanded" :aria-controls="expanded ? 'main-nav' : undefined" @click="openDrawer"><Icon name="menu"/></button>
          </div>
        </div>
        <nav v-if="showTabs" class="section-links" :aria-label="section.label+'栏目'">
          <RouterLink v-for="[key,,title] in section.items" :key="key" :to="destination(key)">
            {{sectionLabels[key] || title}}
          </RouterLink>
        </nav>
      </header>
      <slot/>
      <nav v-if="!isHome" class="mobile-tabs" aria-label="常用功能">
        <template v-for="[key,icon,title] in tabs" :key="key">
          <RouterLink v-if="routeAllowed(key)" :to="destination(key)"><Icon :name="icon"/>{{ title }}</RouterLink>
        </template>
        <button ref="toggle" type="button" aria-label="打开菜单" :aria-expanded="expanded" aria-controls="main-nav" @click="openDrawer"><Icon name="menu"/>菜单</button>
      </nav>
    </div>
  </div>
</template>
