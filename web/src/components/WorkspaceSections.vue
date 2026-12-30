<script setup>
import { ref, watch } from 'vue'
import { AccordionRoot, AccordionItem, AccordionHeader, AccordionTrigger, AccordionContent } from 'reka-ui'
import Icon from './Icon.vue'

const props = defineProps({
  groups: { type: Array, required: true },
  current: Object,
  expandAll: Boolean,
  labels: { type: Object, required: true },
  destination: { type: Function, required: true }
})
defineEmits(['navigate'])
const keyOf = group => group?.items[0][0]
const icons = { agent: 'flask', overview: 'barChart', tasks: 'article', field: 'shield' }
const open = ref([])
watch([() => keyOf(props.current), () => props.expandAll], ([key, all]) => {
  open.value = all ? props.groups.map(keyOf) : key ? [key] : []
}, { immediate: true })
</script>

<template>
  <AccordionRoot v-model="open" type="multiple" class="workspace-groups" :class="{'full-list':expandAll}">
    <AccordionItem v-for="group in groups" :key="keyOf(group)" :value="keyOf(group)" class="nav-group">
      <AccordionHeader as="h2">
        <AccordionTrigger as-child>
          <UiAction class="nav-trigger">
            <Icon :name="icons[keyOf(group)] || group.icon" :size="17"/>
            {{keyOf(group)==='agent' ? '智能研究' : group.label}}
            <Icon name="chevron" class="nav-chevron" :size="15"/>
          </UiAction>
        </AccordionTrigger>
      </AccordionHeader>
      <AccordionContent class="nav-items">
        <RouterLink v-for="[key,icon,title] in group.items" :key="key" :to="destination(key)" @click="$emit('navigate')">
          {{labels[key]||title}}
        </RouterLink>
      </AccordionContent>
    </AccordionItem>
  </AccordionRoot>
</template>

<style scoped>
.nav-group h2{margin:0;font-size:inherit}
.nav-trigger,.nav-items a{color:var(--muted);display:flex;width:100%;min-height:34px;align-items:center;gap:8px;text-align:left;padding:6px 12px;font-size:13px;line-height:20px;text-decoration:none;font-weight:450;border-radius:var(--pill);white-space:nowrap}
.nav-trigger{font-weight:500;padding:7px 10px}
.nav-trigger[data-state=open]{color:var(--ink);font-weight:600}
.full-list .nav-trigger[data-state=open]{color:var(--muted);font-weight:500}
.full-list .nav-trigger[data-state=open]:not(:hover,:focus-visible) .nav-chevron{opacity:0}
.full-list .nav-group+.nav-group{margin-top:2px}
.nav-items a{border:1px solid transparent}
.nav-trigger:hover,.nav-items a:hover{color:var(--primary);background:var(--fill-2)}
.nav-chevron{margin-left:auto}
.nav-trigger[data-state=open] .nav-chevron{transform:rotate(90deg)}
.nav-items a[aria-current]{font-weight:650;color:var(--primary);background:var(--glass-hover);box-shadow:var(--glass-highlight),0 2px 8px #00000010;border-color:var(--glass-stroke)}
.nav-items a[aria-current]::after{content:"";margin-left:auto;width:6px;height:6px;background:currentColor;border-radius:50%}
.desk:is([data-workspace=overview],[data-workspace=autopilot],[data-workspace=tasks],[data-workspace=writing]) .nav-items{padding-left:18px}
.nav-items a:focus-visible,.nav-trigger:focus-visible{outline-offset:-2px}
.net-drawer .nav-items a,.net-drawer .nav-trigger{min-height:46px;font-size:15px}
.net-drawer .nav-items a{padding-left:36px}
@media(prefers-reduced-motion:no-preference){
  .nav-trigger,.nav-items a{
    transition:background-color .16s,color .16s,box-shadow .2s,border-color .2s,scale .15s;
  }
  .nav-chevron{transition:transform .2s ease,opacity .14s}
  .nav-trigger:active,.nav-items a:active{scale:.97}
  .nav-items{overflow:clip}
  .nav-items[data-state=open]{animation:open-group .25s cubic-bezier(.22,.8,.3,1)}
  .nav-items[data-state=closed]{pointer-events:none;animation:close-group .18s ease-in}
  .nav-items a[aria-current]::after{animation:mark-current .25s cubic-bezier(.22,.8,.3,1)}
}
@keyframes open-group{
  from{height:0;opacity:0} to{height:var(--reka-accordion-content-height);opacity:1}
}
@keyframes close-group{
  from{height:var(--reka-accordion-content-height);opacity:1} to{height:0;opacity:0}
}
@keyframes mark-current{
  from{opacity:0;transform:scale(.4)} 70%{transform:scale(1.18)}
}
@media(max-width:900px){.nav-items a,.nav-trigger{min-height:44px}}
</style>
