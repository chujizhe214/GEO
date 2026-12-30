<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { replyContent, revealText } from '@/lib/reply'

const props = defineProps({ text:String, animate:Boolean })
const emit = defineEmits(['progress','done'])
const body = ref(null)
const writing = ref(false)
const reduced = window.matchMedia('(prefers-reduced-motion: reduce)')
const cursor = document.createElement('span')
cursor.className = 'reply-caret'
cursor.setAttribute('aria-hidden','true')
let frame
let content

function finish() {
  cancelAnimationFrame(frame)
  cursor.remove()
  if (content) body.value.replaceChildren(content)
  content = null
  writing.value = false
  emit('progress')
  emit('done')
}

function display() {
  cancelAnimationFrame(frame)
  cursor.remove()
  content = replyContent(props.text)
  if (!props.animate || reduced.matches || !content.textContent.trim()) return finish()
  writing.value = true
  body.value.replaceChildren()
  const chunks = revealText(content,body.value)
  const speed = Math.min(105, 38 + content.textContent.length / 19)
  const segmenter = typeof Intl.Segmenter === 'function' ? new Intl.Segmenter('zh',{granularity:'grapheme'}) : null
  let run, chars, index = 0, last = performance.now(), credit = 1
  function step(now) {
    // Bound catch-up after a background tab or a long frame.
    credit += Math.min(65, now-last) * speed / 1000
    last = now
    if (credit >= 1) {
      while (credit >= 1) {
        if (!run || index === chars.length) {
          run = chunks.next().value
          if (!run) {
            content = null
            return finish()
          }
          chars = segmenter ? Array.from(segmenter.segment(run.text), part => part.segment) : Array.from(run.text)
          index = 0
          run.node.after(cursor)
        }
        const char = chars[index++]
        run.node.appendData(char)
        credit -= /[。！？!?]/.test(char) ? 3.4 : /[，、,]/.test(char) ? 1.65 : 1
      }
      emit('progress')
    }
    frame = requestAnimationFrame(step)
  }
  frame = requestAnimationFrame(step)
}

function checkMotion() {
  if (writing.value && (!props.animate || reduced.matches)) finish()
}
watch(() => props.text, display, {flush:'post'})
watch(() => props.animate, checkMotion)
onMounted(() => {
  reduced.addEventListener('change',checkMotion)
  display()
})
onBeforeUnmount(() => {
  cancelAnimationFrame(frame)
  reduced.removeEventListener('change',checkMotion)
})
</script>

<template>
  <div class="agent-reply">
    <div ref="body" class="reply-body" :aria-busy="writing"></div>
    <UiAction v-if="writing" class="show-full" type="button" @click="finish">显示全文</UiAction>
  </div>
</template>

<style scoped>
.agent-reply{min-width:0;overflow-wrap:anywhere}
.reply-body{font-size:1rem;line-height:1.86;color:var(--ink);user-select:text}
.reply-body :deep(p){margin:0 0 .88em}
.reply-body :deep(:is(h1,h2,h3,h4,h5,h6)){font-size:1.12em;line-height:1.52;font-weight:650;letter-spacing:-.015em;margin:1.25em 0 .5em}
.reply-body :deep(strong){font-weight:650;color:var(--ink)}
.reply-body :deep(:is(ul,ol)){margin:-.25em 0 1em;padding-left:1.5em}
.reply-body :deep(li){margin:.3em 0;padding-left:.15em}
.reply-body :deep(li::marker){color:var(--muted)}
.reply-body :deep(blockquote){margin:.8em 0;padding-left:1em;color:var(--muted);border-left:3px solid var(--border)}
.reply-body :deep(hr){margin:1.45em 0;border:0;border-top:1px solid var(--line)}
.reply-body :deep(a){color:var(--primary);text-underline-offset:3px}
.reply-body :deep(code){border-radius:.35em;background:var(--surface-soft);padding:.12em .35em;font: .91em/1.6 var(--mono)}
.reply-body :deep(pre){white-space:pre-wrap;padding:1em;border-radius:1rem;background:var(--surface-soft)}
.reply-body :deep(pre code){padding:0}
.reply-body :deep(table){display:block;max-width:100%;overflow-x:auto;margin:1em 0;font-size:.92em}
.reply-body :deep(:is(th,td)){white-space:normal;min-width:6em;padding:.55em .85em;border:1px solid var(--line);font-size:inherit;text-align:left}
.reply-body :deep(th){background:var(--surface-soft);font-weight:580;color:var(--ink)}
.reply-body :deep(> :first-child){margin-top:0}
.reply-body :deep(> :last-child){margin-bottom:0}
.reply-body :deep(.reply-caret){display:inline-block;vertical-align:middle;background:var(--primary);height:.68em;width:.68em;border-radius:50%;margin-left:.3em;animation:breathe .95s ease-in-out infinite alternate}
@keyframes breathe{to{opacity:.42}}
.show-full{color:var(--primary);background:none;padding:.3rem .12rem;border:0;min-height:40px;font-size:.86rem;margin-top:.55rem;cursor:pointer}
.show-full:hover{text-decoration:underline;text-underline-offset:3px}
@media(max-width:640px){.reply-body{font-size:.96rem;line-height:1.8}}
</style>
