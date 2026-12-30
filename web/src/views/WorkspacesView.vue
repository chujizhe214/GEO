<script setup>
import BrandLogo from '@/components/BrandLogo.vue'
import { onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { loadBrandStats, openBrand, state } from '@/store'
import { openModal, toast } from '@/ui'
import PageHeading from '@/components/PageHeading.vue'
import Icon from '@/components/Icon.vue'
import AddWorkspaceModal from '@/components/modals/AddWorkspaceModal.vue'
import SimpleInfoModal from '@/components/modals/SimpleInfoModal.vue'

const router = useRouter()

onMounted(() => {
  if (state.online) loadBrandStats()
})

function statsOf(brand) {
  const overview = state.brandStats[brand.id]
  if (!overview) return null
  const visibility = (overview.metrics || []).find(item => item.key === 'visibility')
  return {
    score: visibility ? Number(visibility.value).toFixed(1) : '0.0',
    questionCount: overview.questionCount,
    total: Number(overview.sampleSize) || 0,
    seed: Number(overview.seedSample) || 0,
    real: Number(overview.realSample) || 0
  }
}

function statusOf(brand) {
  const stats = statsOf(brand)
  if (!stats) return { cls: '', text: '加载中' }
  if (stats.total) return { cls: state.demo ? 'warning' : 'success', text: state.demo ? '离线样例' : '有真实采集' }
  return { cls: 'neutral', text: '待采集' }
}

function footOf(brand) {
  const stats = statsOf(brand)
  if (!stats) return '—'
  if (!stats.total) return '尚无采集记录'
  if (state.demo) return `样例 ${stats.total} 条 · 不落库`
  return `真实 ${stats.real} · 演示 ${stats.seed}`
}

async function enter(brand) {
  try {
    await openBrand(brand)
    router.push({ name: 'overview' })
  } catch (error) {
    toast(error.message, 'error')
  }
}

const notReady = title => openModal(SimpleInfoModal, {
  title,
  message: '该能力尚未接入后端存储，当前为界面演示；接入后可在这里完成对应操作。'
})

const detail = item => openModal(SimpleInfoModal, { title: item[0], message: item[1] })
</script>

<template>
  <PageHeading title="多品牌工作台" desc="在隔离的品牌空间中统一运营，共享积分钱包并批量交付报告。">
    <UiAction class="button" type="button" @click="notReady('批量生成交付报告')"><Icon name="download" />批量生成交付报告</UiAction>
    <UiAction class="button primary" type="button" @click="openModal(AddWorkspaceModal)"><Icon name="plus" />添加品牌</UiAction>
  </PageHeading>

  <div v-if="state.brands.length" class="brand-grid">
    <article v-for="brand in state.brands" :key="brand.id" class="card brand-card" :class="{current:brand.id===state.brand?.id}">
      <div class="brand-card-head">
        <BrandLogo :brand="brand"/>
        <div><h3>{{ brand.name }}</h3><p>{{ brand.industry }} · 独立数据空间</p></div>
        <span class="status-pill" :class="statusOf(brand).cls">{{ statusOf(brand).text }}</span>
      </div>
      <div class="brand-card-metrics">
        <div><strong>{{ statsOf(brand)?.score ?? '—' }}</strong><small>AI 可见性</small></div>
        <div><strong>{{ statsOf(brand)?.questionCount ?? '—' }}</strong><small>监控问题</small></div>
        <div><strong>{{ statsOf(brand)?.total ?? '—' }}</strong><small>采集样本</small></div>
      </div>
      <div class="brand-card-actions">
        <span class="subtle">{{ footOf(brand) }}</span>
        <UiAction class="button small" :class="{ soft: brand.id === state.brand?.id }" type="button"
                @click="enter(brand)">
          {{ brand.id === state.brand?.id ? '当前工作台' : '进入工作台' }}<Icon name="chevron" />
        </UiAction>
      </div>
    </article>
  </div>
  <article v-else class="card">
    <div class="card-body"><p>当前账号还没有品牌工作台，点右上角「添加品牌」创建第一个。</p></div>
  </article>

  <div class="main-grid equal-grid">
    <article class="card wallet-card">
      <h2 class="card-title">共享积分钱包</h2>
      <p class="card-subtitle">所有品牌工作台共享，按任务透明结算</p>
      <div class="wallet-value">
        {{ state.demo ? '7,240' : '—' }} <small style="font-size:12px">积分</small>
      </div>
      <p>{{ state.demo ? '本月已消耗 2,760 积分' : `当前环境未接入计费，余额不作展示 · ${state.brands.length} 个品牌共享` }}</p>
      <UiAction class="button" type="button"
              @click="notReady('积分消耗明细')">查看消耗明细<Icon name="arrow" /></UiAction>
    </article>

    <article class="card">
      <div class="card-header">
        <div><h2 class="card-title">对外交付报告</h2><p class="card-subtitle">汇总品牌监测、优化动作与归因结果</p></div>
        <UiAction class="card-link" type="button" @click="notReady('交付报告')">批量生成<Icon name="chevron" /></UiAction>
      </div>
      <div class="card-body">
        <div class="check-list">
          <div v-for="brand in state.brands.slice(0, 3)" :key="brand.id" class="check-row">
            <Icon name="file" /><span>{{ brand.name }} · 交付月报</span><small>待生成</small>
          </div>
        </div>
      </div>
    </article>
  </div>

  <article class="card mt-16">
    <div class="card-header">
      <div>
        <h2 class="card-title">权限与数据隔离</h2>
        <p class="card-subtitle">品牌成员仅能访问所属工作台，所有操作完整留痕</p>
      </div>
      <UiAction class="button small" type="button"
              @click="detail(['成员与权限', '系统管理员、品牌运营、内容编辑与管理层按品牌授权；越权访问由后端 WorkspaceAccess 直接拒绝。'])">
        <Icon name="settings" />管理成员权限
      </UiAction>
    </div>
    <div class="card-body">
      <div class="grid grid-3">
        <div class="check-row"><Icon name="shield" /><span>品牌级数据隔离</span><small>已启用</small></div>
        <div class="check-row"><Icon name="users" /><span>角色权限控制</span><small>按账号授权</small></div>
        <div class="check-row"><Icon name="file" /><span>操作审计日志</span><small>完整留存</small></div>
      </div>
    </div>
  </article>

  <div class="demo-note mt-16">
    <Icon name="info" />{{ state.demo
      ? '离线界面演示：卡片指标为内置样例，新建的品牌没有采样记录，因此显示「待采集」；所有操作都不落库。'
      : '卡片指标来自当前账号可见品牌的真实聚合结果；标记「仅演示样本」的品牌还没有调用过引擎。' }}
  </div>
</template>
<style scoped>
.brand-grid{grid-template-columns:repeat(auto-fit,minmax(min(320px,100%),1fr));gap:16px}
.brand-card,.main-grid .card,.card.mt-16{backdrop-filter:var(--glass-blur)}
.brand-card{padding:var(--panel-pad);display:flex;flex-direction:column;gap:20px}
.brand-grid .brand-card.current{background:var(--glass-control);box-shadow:inset 0 0 0 1px var(--border),var(--glass-shadow)}
.brand-card-head{display:grid;grid-template-columns:auto minmax(0,1fr) auto;overflow-wrap:anywhere}
.brand-card h3{font-size:16px;margin-bottom:2px;line-height:1.4}
.brand-card-head p,.brand-card-actions .subtle,.brand-card-metrics small{font-size:12px;color:var(--muted)}
.brand-card-metrics{margin:0;gap:6px;border-block:1px solid var(--line);padding:16px 0}
.brand-card-metrics strong{font-size:21px;font-weight:600;line-height:1.45;overflow-wrap:anywhere}
.brand-card-actions{margin-top:auto;flex-wrap:wrap;gap:10px;padding:0;border:0}
.main-grid .wallet-card{padding:var(--panel-pad);color:var(--ink)}
.wallet-card :is(p,.card-subtitle){color:var(--muted);font-size:13px}
.wallet-card .wallet-value{font-weight:600;margin-top:20px}
.wallet-card .wallet-value small{color:var(--muted);font-weight:500}
.card-header{flex-wrap:wrap}
.check-list{display:grid;gap:8px}
.check-row{font-size:14px;gap:10px;min-width:0;padding:12px 14px;background:var(--glass-control);border-radius:14px;box-shadow:var(--paper-edge)}
.check-row .icon{color:var(--primary);flex:none;width:16px;height:16px}
.check-row span{overflow-wrap:anywhere}
.check-row small{font-size:12px;color:var(--muted)}
.demo-note{align-items:flex-start;gap:8px;color:var(--muted)}
.demo-note .icon{flex:none;margin-top:4px}
@container work (max-width:850px){
  .main-grid,.grid-3{grid-template-columns:minmax(0,1fr)}
  .grid-3{gap:8px}
}
@container work (max-width:420px){
  .brand-card{gap:16px}
  .brand-card-head{grid-template-columns:auto minmax(0,1fr)}
  .brand-card-head .status-pill{grid-column:1/-1;justify-self:start}
}
</style>
