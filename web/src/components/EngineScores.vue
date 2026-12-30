<script setup>
import { computed } from 'vue'
import { routeAllowed } from '@/store'
import Icon from './Icon.vue'

const props = defineProps({ engines: { type: Array, required: true } })
const engineRows = computed(() => [...props.engines].sort((a,b) => b.score-a.score))
</script>

<template>
  <article class="card">
    <div class="card-header">
      <div><h2 class="card-title">引擎可见性</h2><p class="card-subtitle">按问题统计 · 满分 100 分</p></div>
      <RouterLink v-if="routeAllowed('monitoring')" class="explain" to="/monitoring">查看监测<Icon name="chevron" :size="14"/></RouterLink>
    </div>
    <div class="card-body">
      <div v-if="engineRows.length" class="engine-lines">
        <div v-for="engine in engineRows" :key="engine.name" class="engine-line">
          <span class="model-name" :data-hint="engine.name">{{ engine.name }}</span>
          <small>{{engine.sampleSize}} 条</small>
          <div class="score-track"><i :style="{ width: Math.min(100, engine.score) + '%' }" /></div>
          <strong>{{ engine.score }}</strong>
        </div>
      </div>
      <p v-else class="table-sub">尚未采集任何引擎数据。</p>
    </div>
  </article>
</template>

<style scoped>
.engine-lines{display:grid;gap:3px}
.engine-line{display:grid;grid-template-columns:minmax(0,1.6fr) 46px minmax(35px,1fr) 35px;align-items:center;gap:12px;min-height:33px;font-size:13px}
.model-name{overflow:hidden;white-space:nowrap;text-overflow:ellipsis;font-weight:500}
.engine-line small{font-size:12px;text-align:right;color:var(--muted)}
.score-track{height:7px;background:var(--primary-soft);border-radius:5px;overflow:hidden}
.score-track i{display:block;height:100%;background:var(--accent);border-radius:inherit}
.engine-line strong{text-align:right;font:600 14px var(--numbers)}
@media(max-height:800px) and (min-width:976px){.engine-line{min-height:29px}}
@media(max-width:1180px){.engine-line{gap:8px;grid-template-columns:minmax(0,1fr) 41px 19% 30px}}
@media(max-width:420px){.engine-line{gap:6px;grid-template-columns:minmax(0,1fr) 40px 16% 28px;font-size:12px}.engine-line strong{font-size:13px}}
</style>
