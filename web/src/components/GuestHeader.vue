<script setup>
import { onMounted, onUnmounted, ref } from 'vue'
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
let observer

function go(id) {
  expanded.value = false
  const behavior = reduced.matches ? 'instant' : 'smooth'
  if (id === 'home-title') window.scrollTo({top:0,behavior})
  else document.getElementById(id)?.closest('section')?.scrollIntoView({block:'start',behavior})
}
function dismiss() {
  if (expanded.value) {
    expanded.value = false
    menu.value?.focus()
  }
}

onMounted(() => {
  if (!('IntersectionObserver' in window)) return
  observer = new IntersectionObserver(entries => {
    for (const entry of entries) {
      if (entry.isIntersecting) current.value = entry.target.getAttribute('aria-labelledby')
    }
  }, {rootMargin:'-20% 0px -48% 0px'})
  for (const [id] of sections) {
    const section = document.getElementById(id)?.closest('section')
    if (section) observer.observe(section)
  }
})
onUnmounted(() => observer?.disconnect())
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
      <nav id="sections-nav" :class="{expanded}" aria-label="首页导航">
        <button v-for="[id,label] in sections" :key="id" type="button"
                :aria-current="current===id?'location':undefined" @click="go(id)">{{label}}</button>
      </nav>
    </div>
  </header>
</template>

<style scoped>
.brand-home{padding:0}
.topbar-actions{order:1}
.topbar .sign-in{border-radius:var(--pill);color:var(--surface);background:var(--ink);font-size:.9rem;font-weight:550;gap:.6rem;min-height:2.3rem;padding:0 1.08rem;transition:opacity .22s}
.sign-in:hover{opacity:.84}
.sign-in .icon{width:1rem;height:1rem;transition:transform .2s}
.sign-in:hover .icon{transform:translateX(2px)}
nav{display:flex;align-self:stretch;gap:clamp(1.25rem,2.65vw,2.3rem)}
nav button{color:var(--muted);font-size:.9rem;padding:2px 0 0;border-bottom:2px solid transparent}
nav button:hover,nav button[aria-current]{color:var(--ink)}
nav button[aria-current]{border-bottom-color:currentColor;font-weight:600}
@media(max-width:1024px){nav{gap:1.55vw}nav button{font-size:.84rem}}
@media(max-width:900px){
  .topbar .sign-in{min-height:44px;padding-inline:1rem}
  nav{display:none}
  nav.expanded{display:grid;gap:0;position:absolute;inset:100% 0 auto 0;padding:1rem var(--gutter);box-shadow:0 16px 24px #09132b13;background:var(--surface);border-block:1px solid var(--line);overflow:auto;max-height:calc(100dvh - var(--bar-height))}
  nav button{font-size:.95rem;padding:.7rem 1rem;border-radius:.65rem}
  nav button[aria-current]{background:var(--bg-grouped);border:0}
}
</style>
