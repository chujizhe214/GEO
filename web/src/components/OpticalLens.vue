<script setup>
import { computed, onMounted, onBeforeUnmount, ref } from 'vue'
import { createLensRenderer } from '@/lib/lens'
import { followSystem } from '@/lib/workspaceTheme'
import poster from '@/assets/lens.png'

const motion = window.matchMedia('(prefers-reduced-motion: reduce)')
const scheme = window.matchMedia('(prefers-color-scheme: dark)')
const prefersDark = ref(scheme.matches)
const night = computed(() => followSystem.value && prefersDark.value)
const canvas = ref(null)
const ready = ref(false)
const fallback = ref(motion.matches)
let renderer, resize, visibility, frame
let inView = false
let lost = false
let elapsed = 0
let lastFrame = null
let x = 0, y = 0, targetX = 0, targetY = 0, proximity = 0, hovered = false

function follow(event) {
  if (!ready.value || event.pointerType === 'touch') return
  hovered = true
  const rect = canvas.value.getBoundingClientRect()
  targetX = 2 * (event.clientX - rect.left) / rect.width - 1
  targetY = 2 * (event.clientY - rect.top) / rect.height - 1
}

function ripple(event) {
  if (!ready.value) return
  const rect = canvas.value.getBoundingClientRect()
  renderer.ripple(elapsed, 2*(event.clientX-rect.left)/rect.width-1, 2*(event.clientY-rect.top)/rect.height-1)
}

function recenter() {
  hovered = false
  targetX = targetY = 0
}

function animate(now) {
  if (lastFrame === null) lastFrame = now
  const delta = now - lastFrame
  if (delta >= 1000 / 60 - 1) {
    const dt = Math.min(delta, 80)
    elapsed += dt
    lastFrame = now
    // Frame-rate independent damping keeps trackpad movement from jerking the glass.
    const ease = 1 - Math.exp(-dt / (hovered ? 125 : 335))
    proximity += (Number(hovered) - proximity) * ease
    x += (targetX - x) * ease
    y += (targetY - y) * ease
    renderer.render(elapsed, x, y, night.value, proximity)
  }
  frame = requestAnimationFrame(animate)
}

function sync() {
  prefersDark.value = scheme.matches
  cancelAnimationFrame(frame)
  lastFrame = null
  if (motion.matches || lost) {
    fallback.value = true
    ready.value = false
    return
  }
  const el = canvas.value
  if (!el || !inView || document.hidden || !el.clientWidth || !el.clientHeight) {
    recenter()
    return
  }
  // Keep the fine strokes and polished edges smooth on standard displays.
  const width = Math.round(el.clientWidth * 2)
  const height = Math.round(el.clientHeight * 2)
  if (el.width !== width || el.height !== height) {
    el.width = width
    el.height = height
  }
  renderer ??= createLensRenderer(el)
  if (!renderer) {
    fallback.value = true
    return
  }
  renderer.render(elapsed, x, y, night.value, proximity)
  fallback.value = false
  ready.value = true
  frame = requestAnimationFrame(animate)
}

function contextLost(event) {
  event.preventDefault()
  lost = true
  renderer = null
  sync()
}
function contextRestored() {
  lost = false
  sync()
}

onMounted(() => {
  resize = new ResizeObserver(sync)
  resize.observe(canvas.value)
  visibility = new IntersectionObserver(([entry]) => {
    inView = entry.isIntersecting
    sync()
  })
  visibility.observe(canvas.value)
  document.addEventListener('visibilitychange', sync)
  motion.addEventListener('change', sync)
  scheme.addEventListener('change', sync)
})

onBeforeUnmount(() => {
  cancelAnimationFrame(frame)
  resize.disconnect()
  visibility.disconnect()
  document.removeEventListener('visibilitychange', sync)
  motion.removeEventListener('change', sync)
  scheme.removeEventListener('change', sync)
  renderer?.dispose?.()
})
</script>

<template>
  <span class="optical-lens" :class="{night}" aria-hidden="true" @pointerenter="follow" @pointermove="follow" @click="ripple" @pointerleave="recenter" @pointercancel="recenter">
    <img v-if="fallback" :src="poster" alt="" draggable="false">
    <canvas ref="canvas" aria-hidden="true" :class="{ready}"
            @webglcontextlost="contextLost" @webglcontextrestored="contextRestored"></canvas>
  </span>
</template>

<style scoped>
.optical-lens{display:block;position:relative;min-width:0;aspect-ratio:1.11;isolation:isolate}
canvas,img{position:absolute;inset:0;width:100%;height:100%}
img{object-fit:cover;filter:grayscale(1) contrast(1.05) brightness(1.02)}
canvas:not(.ready){visibility:hidden}
/* Blend the static poster into the workspace in reduced motion and WebGL fallback. */
.optical-lens:has(img){mix-blend-mode:multiply}
.optical-lens.night:has(img){mix-blend-mode:screen}
.night img{filter:grayscale(1) invert(1) contrast(1.08) brightness(1.15)}
</style>
