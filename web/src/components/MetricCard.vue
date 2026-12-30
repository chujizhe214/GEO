<script setup>
import { computed } from 'vue'
import Icon from './Icon.vue'
import Sparkline from './Sparkline.vue'

const props = defineProps({
  label: { type: String, default: '' },
  value: { type: [String, Number], default: '—' },
  unit: { type: String, default: '' },
  delta: { type: String, default: '' },
  iconName: { type: String, default: 'dashboard' },
  spark: { type: Array, default: null },
  metricKey: { type: String, default: '' }
})

const deltaClass = computed(() => (
  props.delta.startsWith('+') ? 'positive' : props.delta.startsWith('-') ? 'negative' : ''
))
</script>

<template>
  <article class="card metric-card" :data-metric="metricKey || undefined">
    <div class="metric-top">
      <span>{{ label }}</span>
      <span class="metric-icon"><Icon :name="iconName" /></span>
    </div>
    <div class="metric-value-row">
      <div>
        <div class="metric-value">{{ value }}<small>{{ unit }}</small></div>
        <div class="metric-delta" :class="deltaClass" :style="delta ? '' : 'visibility:hidden'">
          <Icon v-if="delta.startsWith('+')" name="up" :size="11" />
          <Icon v-else-if="delta.startsWith('-')" name="down" :size="11" />
          {{ delta }}<span>较上期</span>
        </div>
      </div>
      <Sparkline v-if="spark" :values="spark" color="var(--muted)" />
    </div>
  </article>
</template>

<style scoped>
.metric-icon{color:var(--primary);background:var(--glass-control);box-shadow:var(--paper-edge);width:32px;height:32px}
.metric-value{font-weight:550;font-size:clamp(24px,2.3cqw,32px)}
.metric-top{font-size:13px}
.metric-value-row{flex-wrap:wrap;align-items:center;gap:6px}
.metric-value-row .sparkline{width:clamp(58px,6cqw,84px)}
</style>
