<script setup>
import { computed, ref, useId } from 'vue'

const props = defineProps({ points: { type: Array, required: true } })
const volume = ref(false)
const ink = useId()
const peak = computed(() => volume.value ? Math.max(4, Math.ceil(Math.max(...props.points.map(p => p.sampleSize)) / 4) * 4) : 100)
const format = value => value + (volume.value ? '' : '%')
const series = computed(() => props.points.map((p, i) => {
  const value = volume.value ? p.sampleSize : p.mentionRate
  const n = props.points.length
  return { ...p, value, x: n === 1 ? 50 : 100 * i / (n - 1), y: 100 - 100 * value / peak.value,
    label: n <= 6 || i === n - 1 || (i % Math.ceil(n / 5) === 0 && n - 1 - i >= Math.ceil(n / 10)) }
}))
const coords = computed(() => series.value.map(d => d.x + ',' + d.y).join(' '))
</script>
<template>
  <article class="card trend-card">
    <div class="card-header">
      <div><h2 class="card-title">采集趋势</h2><p class="card-subtitle">{{ points.length }} 个采样日</p></div>
      <div class="trend-toggle">
        <UiAction :aria-pressed="!volume" @click="volume=false">问题提及率</UiAction>
        <UiAction :aria-pressed="volume" @click="volume=true">回答量</UiAction>
      </div>
    </div>
    <div class="plot" v-if="points.length">
      <div v-for="n in 5" :key="n" class="grid-rule" :style="{top:(n-1)*25+'%'}"><span>{{format(peak*(5-n)/4)}}</span></div>
      <svg v-if="!volume" viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true">
        <defs>
          <linearGradient :id="ink" x1="0%" y1="0%" x2="0%" y2="100%">
            <stop stop-color="var(--accent)" stop-opacity=".15"/>
            <stop offset="1" stop-color="var(--accent)" stop-opacity=".006"/>
          </linearGradient>
        </defs>
        <polygon :points="'0,100 '+coords+' 100,100'" :fill="'url(#'+ink+')'" v-if="points.length>1"/>
        <polyline :points="coords" fill="none" vector-effect="non-scaling-stroke" stroke="var(--accent)" stroke-linecap="round" stroke-linejoin="round" stroke-width="2.3"/>
      </svg>
      <div v-for="(d,i) in series" :key="d.date" class="column" tabindex="0"
           :style="{left:d.x+'%',width:'min(36px,'+(60/points.length)+'%)','--top':d.y+'%'}"
           :aria-label="d.date+' 问题提及率 '+d.mentionRate+'%，回答 '+d.sampleSize+' 条'">
        <i :class="volume?'bar':'spot'"/>
        <strong v-if="d.label">{{format(d.value)}}</strong>
        <div v-if="d.label" class="tick">{{d.date.slice(5).replace('-', '/')}}</div>
        <div class="readout" :class="{left:d.x<30,right:d.x>70}">
          {{d.date}}<br>问题提及率 {{d.mentionRate}}%<br>回答量 {{d.sampleSize}} 条
        </div>
      </div>
    </div>
    <div class="card-body" v-else>所选时段内没有采样记录。</div>
  </article>
</template>
<style scoped>
.trend-card{display:flex;flex-direction:column}
.trend-toggle{display:flex;gap:2px;background:var(--surface-soft);border-radius:8px;padding:3px}
.trend-toggle button{border:1px solid transparent;border-radius:6px;background:none;font-size:12px;cursor:pointer;color:var(--muted);padding:5px 10px;white-space:nowrap}
.trend-toggle button:hover{color:var(--ink)}
.trend-toggle button[aria-pressed=true]{background:var(--surface);border-color:var(--line);color:var(--ink);box-shadow:0 1px 2px #00000008;font-weight:600}
.plot{position:relative;margin:43px 47px 52px 79px;flex:1;min-height:142px;font:12px var(--numbers);font-variant-numeric:tabular-nums}
.plot svg{position:absolute;width:100%;height:100%;overflow:visible}
.grid-rule{position:absolute;left:-13px;right:-14px;border-top:1px dashed var(--line)}
.grid-rule span{position:absolute;right:calc(100% + 8px);color:var(--subtle);transform:translateY(-55%)}
.column{position:absolute;height:100%;transform:translateX(-50%);outline:0;cursor:crosshair}
.column i{position:absolute;top:var(--top);left:50%;background:var(--accent);transform:translate(-50%,-50%);border-radius:50%}
.column .spot{width:10px;height:10px;background:var(--surface);border:2.5px solid var(--accent)}
.column .bar{border-radius:5px 5px 0 0;transform:translate(-50%,0);width:100%;bottom:0;background:var(--accent)}
.column strong,.tick{position:absolute;left:50%;white-space:nowrap;transform:translateX(-50%)}
.column strong{bottom:calc(100% - var(--top) + 12px);font-weight:600;color:var(--ink);font-size:12px}
.tick{top:calc(100% + 13px);color:var(--muted)}
.readout{position:absolute;top:26%;left:50%;padding:9px 13px;line-height:1.8;color:var(--surface);background:var(--ink);border-radius:7px;white-space:nowrap;pointer-events:none;display:none;transform:translateX(-50%);box-shadow:var(--shadow-lg)}
.readout.left{transform:none}.readout.right{transform:translateX(-100%)}
.column:is(:hover,:focus){z-index:3}.column:is(:hover,:focus) .readout{display:block}
.column:is(:hover,:focus) i{box-shadow:0 0 0 6px #17181b16}
@media(max-height:800px) and (min-width:976px){.plot{min-height:116px;margin-top:37px;margin-bottom:46px}}
@media(max-width:600px){.plot{margin-left:62px;margin-right:35px;font-size:11px}.column strong{font-size:11px}.trend-toggle button{padding:5px 7px}.card-header{flex-direction:row;align-items:start;gap:5px}.card-subtitle{font-size:11px}}
</style>
