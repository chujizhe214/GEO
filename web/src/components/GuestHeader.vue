<script setup>
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { requestLogin } from '@/ui'
import { productName } from '@/lib/product'
import LensMark from './LensMark.vue'
import Icon from './Icon.vue'

const sections = [
  ['home-title','首页'], ['flow-title','Agent 工作流'], ['engines-title','多平台监测'],
  ['trial-title','独立盲测'], ['tools-title','研究工作台'], ['faq-title','常见问题']
]
const current = ref('home-title')
const expanded = ref(false)
const menu = ref(null)
const reduced = window.matchMedia('(prefers-reduced-motion: reduce)')
const nav = ref(null)
let resize, frame, requested
let anchors = []

// A tall screen can fit both final sections at the end of the page.
function syncLocation() {
  frame = 0
  const atEnd = Math.ceil(window.scrollY + window.innerHeight) >= document.documentElement.scrollHeight
  const line = Math.min(240, window.innerHeight * .3)
  const active = atEnd
    ? (requested?.getBoundingClientRect().top > 0 ? requested : anchors.at(-1))
    : anchors.findLast(el => el.getBoundingClientRect().top <= line)
  current.value = active?.getAttribute('aria-labelledby') || 'home-title'
  if (requested && requested.getBoundingClientRect().top < 0) requested = null
}
function scheduleSync() {
  if (!frame) frame = requestAnimationFrame(syncLocation)
}

function placeIndicator() {
  const item = nav.value?.querySelector('button[aria-current]')
  if (!item?.offsetWidth) return
  nav.value.style.setProperty('--left', item.offsetLeft + 'px')
  nav.value.style.setProperty('--width', item.offsetWidth + 'px')
}
watch(current, placeIndicator, {flush:'post'})

function go(id) {
  dismiss()
  const behavior = reduced.matches ? 'instant' : 'smooth'
  requested = document.getElementById(id)?.closest('section')
  if (id === 'home-title') window.scrollTo({top:0,behavior})
  else requested?.scrollIntoView({block:'start',behavior})
  scheduleSync()
}
function dismiss() {
  if (expanded.value) {
    expanded.value = false
    menu.value?.focus()
  }
}

onMounted(() => {
  placeIndicator()
  resize = new ResizeObserver(placeIndicator)
  resize.observe(nav.value)
  anchors = sections.map(([id]) => document.getElementById(id)?.closest('section')).filter(Boolean)
  window.addEventListener('scroll', scheduleSync, {passive:true})
  window.addEventListener('resize', scheduleSync)
  scheduleSync()
})
onUnmounted(() => {
  window.removeEventListener('scroll', scheduleSync)
  window.removeEventListener('resize', scheduleSync)
  cancelAnimationFrame(frame)
  resize?.disconnect()
})
</script>

<template>
  <header class="topbar visitor-bar" @keydown.esc="dismiss" @focusout="!$event.currentTarget.contains($event.relatedTarget) && (expanded=false)">
    <div class="global-bar">
      <button class="brand-home" type="button" :aria-label="productName + ' 首页'" @click="go('home-title')"><LensMark/></button>
      <div class="topbar-actions">
        <button type="button" class="sign-in" aria-haspopup="dialog" @click="expanded=false;requestLogin()">登录 <Icon name="arrow"/></button>
        <button type="button" class="home-menu rail-icon" ref="menu" :aria-label="expanded?'关闭菜单':'打开菜单'"
                :aria-expanded="expanded" aria-controls="sections-nav" @click="expanded=!expanded">
          <Icon :name="expanded?'close':'menu'"/>
        </button>
      </div>
      <nav ref="nav" id="sections-nav" :class="{expanded}" aria-label="首页导航">
        <button v-for="[id,label] in sections" :key="id" type="button"
                :aria-current="current===id?'location':undefined" @click="go(id)">{{label}}</button>
      </nav>
    </div>
  </header>
</template>

<style scoped>
.brand-home{padding:0}
.topbar-actions{order:1}
.topbar .sign-in{
  border-radius:var(--pill);color:white;background:var(--glass-action);
  font-size:.9rem;font-weight:550;gap:.55rem;min-height:38px;padding:0 1.12rem;
  box-shadow:inset 0 1px 1px #ffffff40,0 2px 5px #0001;
  transition:box-shadow .22s,scale .2s
}
.sign-in:hover{box-shadow:inset 0 1px 1px #ffffff40,0 4px 10px #0002}
.sign-in:active{scale:.96}
.sign-in .icon{width:1rem;height:1rem;transition:transform .2s}
.sign-in:hover .icon{transform:translateX(2px)}
nav{display:flex;position:relative;isolation:isolate;align-items:center;gap:clamp(.1rem,.65vw,.8rem)}
nav button{border-radius:var(--pill);color:var(--muted);font-size:.9rem;height:38px;padding:0 clamp(.65rem,1vw,1.25rem);transition:color .2s,background-color .2s}
nav button:not([aria-current]):hover{background:var(--fill-2)}
nav button:hover,nav button[aria-current]{color:var(--ink)}
nav button[aria-current]{font-weight:600}
@media(min-width:901px){
  nav::before{
    content:"";position:absolute;z-index:-1;left:0;top:0;bottom:0;
    width:var(--width,0);transform:translateX(var(--left,0));border-radius:var(--pill);
    background:var(--glass-hover);box-shadow:var(--glass-shadow);
    transition:transform .38s cubic-bezier(.22,.8,.2,1),width .35s ease
  }
}
@media(max-width:1024px){nav button{font-size:.84rem;padding-inline:.58rem}}
@media(max-width:900px){
  .topbar .sign-in{min-height:44px;padding-inline:1rem}
  nav{display:none}
  nav.expanded{
    display:grid;gap:4px;position:absolute;inset:calc(100% + 8px) 0 auto;
    padding:8px;box-shadow:var(--shadow-lg);background:var(--glass-control);
    -webkit-backdrop-filter:var(--glass-blur);backdrop-filter:var(--glass-blur);
    border:1px solid var(--glass-stroke);border-radius:24px;overflow:auto;
    max-height:calc(100dvh - var(--bar-height) - env(safe-area-inset-top) - 8px);
    transform-origin:top right;animation:menu-in .23s cubic-bezier(.2,.8,.2,1)
  }
  nav button{font-size:.95rem;padding:0 1rem;border-radius:1rem;justify-content:flex-start}
  nav button[aria-current]{background:var(--fill-2)}
}
@media(prefers-reduced-transparency:reduce),(prefers-contrast:more){
  nav.expanded{background:var(--surface);backdrop-filter:none}
}
@keyframes menu-in{from{opacity:0;transform:translateY(-5px) scale(.98)}}
</style>
