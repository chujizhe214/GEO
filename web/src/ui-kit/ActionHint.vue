<script setup>
import { nextTick, onBeforeUnmount, onMounted, ref, shallowRef, useId, watch } from 'vue'
import { useRoute } from 'vue-router'
import { autoUpdate, computePosition, flip, offset, shift } from '@floating-ui/dom'

const route = useRoute()
const id = useId()
const text = ref(''), tip = ref(null)
const target = shallowRef(document.body)
const chart = ref(false)
let anchor, owner, timer, leaveTimer, stopPositioning
let keyboardFocus = true
const within = (el, node) => node instanceof Node && el?.contains(node)

function hide() {
  clearTimeout(timer)
  clearTimeout(leaveTimer)
  stopPositioning?.()
  stopPositioning = null
  if (owner) {
    const ids = (owner.getAttribute('aria-describedby') || '').split(/\s+/).filter(v => v && v !== id)
    if (ids.length) owner.setAttribute('aria-describedby', ids.join(' '))
    else owner.removeAttribute('aria-describedby')
  }
  owner = anchor = null
  text.value = ''
}

async function reveal(el, source) {
  if (anchor !== el) return
  if (!el.isConnected || !el.dataset.hint || !el.getClientRects().length) return hide()
  chart.value = el.hasAttribute('data-hint-plot')
  text.value = el.dataset.hint
  await nextTick()
  const box = tip.value
  if (!box || anchor !== el) return
  // Labels wrap Material switches. Associate the description with the focused control.
  owner = source.closest('md-switch,md-checkbox') || el
  const existing = owner.getAttribute('aria-describedby')
  owner.setAttribute('aria-describedby', existing ? existing + ' ' + id : id)
  stopPositioning = autoUpdate(el, box, async () => {
    if (!el.isConnected || !el.dataset.hint) return hide()
    const { x, y } = await computePosition(el, box, {
      placement: el.dataset.hintSide || 'top', strategy: 'fixed',
      middleware: [offset(9), flip({padding:12, fallbackAxisSideDirection:'end'}), shift({padding:12, crossAxis:true})]
    })
    if (el === anchor && box === tip.value) {
      Object.assign(box.style, { left:x + 'px', top:y + 'px', visibility:'visible' })
    }
  }, { ancestorScroll:false })
}

function show(event) {
  if (event.pointerType === 'touch' || event.buttons) return
  if (within(tip.value, event.target)) { clearTimeout(leaveTimer); return }
  const el = event.target.closest?.('[data-hint]')
  if (!el?.dataset.hint) return
  if (event.type === 'focusin' && !keyboardFocus && !el.hasAttribute('data-hint-plot')) return
  clearTimeout(leaveTimer)
  if (el === anchor) return
  hide()
  anchor = el
  const delay = el.hasAttribute('data-hint-plot') ? 0 : event.type === 'focusin' ? 100 : 350
  timer = setTimeout(() => reveal(el, event.target), delay)
}

function leave(event) {
  if (!anchor || within(anchor, event.relatedTarget) || within(tip.value, event.relatedTarget)) return
  if (!within(anchor, event.target) && !within(tip.value, event.target)) return
  clearTimeout(timer)
  // Allow travel across the small gap so even a long, scrollable tip can be read.
  if (event.type === 'focusout' || !text.value || chart.value) return hide()
  clearTimeout(leaveTimer)
  leaveTimer = setTimeout(hide, 140)
}
function dismiss(event) {
  if (event.type === 'pointerdown') keyboardFocus = false
  if (!within(tip.value, event.target)) hide()
}
function keydown(event) {
  keyboardFocus = event.key === 'Tab' || event.key.startsWith('Arrow')
  hide()
}
function fullscreen() {
  hide()
  target.value = document.fullscreenElement || document.body
}
// Closing a dialog also fires pointerover on the control underneath a stationary mouse.
const events = { pointermove:show, pointerout:leave, focusin:show, focusout:leave,
  pointerdown:dismiss, keydown, scroll:dismiss, fullscreenchange:fullscreen, visibilitychange:hide }
watch(() => route.fullPath, hide)
onMounted(() => {
  for (const [name, fn] of Object.entries(events)) document.addEventListener(name, fn, true)
  window.addEventListener('resize', hide)
  window.addEventListener('blur', hide)
})
onBeforeUnmount(() => {
  hide()
  for (const [name, fn] of Object.entries(events)) document.removeEventListener(name, fn, true)
  window.removeEventListener('resize', hide)
  window.removeEventListener('blur', hide)
})
</script>

<template>
  <Teleport :to="target">
    <div v-if="text" :id="id" ref="tip" class="ui-tip" :class="{ 'plot-tip':chart }" role="tooltip">{{ text }}</div>
  </Teleport>
</template>

<style scoped>
/* The hint owns its foreground and surface together, outside Material's text reset. */
.ui-tip {
  position:fixed;top:0;left:0;visibility:hidden;z-index:2500;
  box-sizing:border-box;width:max-content;max-width:min(360px,100vw - 24px);
  max-height:min(420px,50dvh);overflow:auto;overscroll-behavior:contain;
  padding:8px 13px;border-radius:11px;border:1px solid rgb(0 0 0 / 9%);
  background:rgb(255 255 255 / 96%);color:#000;color-scheme:light;
  font:400 14px/1.6 var(--font);font-variant-numeric:tabular-nums;
  text-align:start;white-space:pre-line;overflow-wrap:anywhere;
  box-shadow:0 2px 5px rgb(0 0 0 / 5%),0 8px 24px rgb(0 0 0 / 10%)
}
.plot-tip{pointer-events:none}
@supports (backdrop-filter:blur(1px)) or (-webkit-backdrop-filter:blur(1px)){
  .ui-tip{
    background:rgb(255 255 255 / 82%);
    -webkit-backdrop-filter:blur(18px);backdrop-filter:blur(18px)
  }
}
@media(prefers-reduced-transparency:reduce){
  .ui-tip{background:#fff;-webkit-backdrop-filter:none;backdrop-filter:none}
}
@media(forced-colors:active){
  .ui-tip{border-color:CanvasText;color:CanvasText;background:Canvas;box-shadow:none;-webkit-backdrop-filter:none;backdrop-filter:none}
}
</style>
