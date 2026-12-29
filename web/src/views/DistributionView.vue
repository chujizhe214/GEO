<script setup>
import { computed, ref } from 'vue'
import { canOperate, state } from '@/store'
import { openModal, toast } from '@/ui'
import { money, displayTime } from '@/lib/format'
import PageHeading from '@/components/PageHeading.vue'
import Tabs from '@/components/Tabs.vue'
import Icon from '@/components/Icon.vue'
import PublishConfirmModal from '@/components/modals/PublishConfirmModal.vue'
import OrderModal from '@/components/modals/OrderModal.vue'
import ChannelDetailModal from '@/components/modals/ChannelDetailModal.vue'

const query = ref('')
const TABS = ['渠道资源', '发布工单']
const localCount = computed(() => state.orders.filter(o => o.status === '本地已发布').length)

const filtered = computed(() => {
  const q = query.value.trim().toLowerCase()
  return state.channels.filter(channel =>
    (!q || `${channel.name} ${channel.type}`.toLowerCase().includes(q))
    && (state.channelType === '全部类型' || channel.type === state.channelType))
})

const types = computed(() => ['全部类型', ...new Set(state.channels.map(channel => channel.type))])

const selected = computed(() => state.channels.filter(channel => state.selectedChannels.includes(channel.id)))
const total = computed(() => selected.value.reduce((sum, channel) => sum + Number(channel.price || 0), 0))

const orders = computed(() => {
  const q = query.value.trim().toLowerCase()
  return state.orders.filter(order =>
    !q || `${order.code} ${order.articleTitle} ${order.channelName}`.toLowerCase().includes(q))
})
const orderTotal = computed(() => state.orders
  .filter(order => order.status !== '已作废')
  .reduce((sum, order) => sum + Number(order.cost || 0), 0))

const toneOf = status => ['已登记发布', '本地已发布'].includes(status) ? 'success' : status === '已作废' ? 'danger' : 'warning'

function toggle(id) {
  const index = state.selectedChannels.indexOf(id)
  if (index >= 0) state.selectedChannels.splice(index, 1)
  else state.selectedChannels.push(id)
}

function smartPlan() {
  state.selectedChannels = state.channels.filter(channel => channel.recommended).map(channel => channel.id)
  toast(`已选择 ${state.selectedChannels.length} 个推荐渠道，费用按渠道报价合计`)
}

function openPublish() {
  if (!canOperate()) { toast('当前账号无发稿权限', 'error'); return }
  if (!selected.value.length) return
  openModal(PublishConfirmModal, { channels: selected.value })
}
</script>

<template>
  <PageHeading title="精准发稿" desc="本机文章在循证写作中发布。外部渠道先创建工单，发布后登记公开链接。">
    <a class="button" href="/read" target="_blank" rel="noopener">智行观察 · 本机已发布 {{ localCount }} 篇 ↗</a>
  </PageHeading>
  <Tabs :items="TABS" :model-value="state.distributionTab" @update:model-value="state.distributionTab = $event; query = ''" />

  <template v-if="state.distributionTab === '渠道资源'">
    <div class="channel-layout">
      <article class="card channel-table">
        <div class="card-body">
          <div class="toolbar">
            <div class="search-input">
              <Icon name="search" />
              <input v-model="query" class="input" placeholder="搜索渠道" aria-label="搜索渠道">
            </div>
            <select v-model="state.channelType" class="select" aria-label="渠道类型">
              <option v-for="type in types" :key="type">{{ type }}</option>
            </select>
            <button class="button small" v-if="state.channels.some(c => c.recommended)" type="button" @click="smartPlan">选中全部推荐渠道</button>
            <span class="form-help">所有品牌共用渠道</span>
          </div>
          <div v-if="state.channels.length" class="table-wrap">
            <table>
              <thead>
                <tr><th /><th>渠道</th><th>类型</th><th>AI 引用</th><th>出稿率</th><th>收录引擎</th><th>价格</th><th /></tr>
              </thead>
              <tbody>
                <tr v-for="channel in filtered" :key="channel.id">
                  <td>
                    <label class="check-target">
                      <input class="checkbox" type="checkbox" :checked="state.selectedChannels.includes(channel.id)"
                             :aria-label="`选择 ${channel.name}`" @change="toggle(channel.id)">
                    </label>
                  </td>
                  <td>
                    <div class="channel-name">
                      <span class="channel-logo">{{ channel.name.slice(0, 1) }}</span>
                      <div>
                        <span class="table-title">{{ channel.name }}</span>
                        <span v-if="channel.recommended" class="recommend-tag">推荐</span>
                        <small class="table-sub">{{ channel.auth }}</small>
                      </div>
                    </div>
                  </td>
                  <td>{{ channel.type }}</td>
                  <td><strong>{{ channel.type === '自有渠道' ? '—' : channel.citations }}</strong><small class="table-sub">近 30 天</small></td>
                  <td><span class="positive">{{ channel.rate }}</span></td>
                  <td><div class="engine-pref"><span v-for="engine in channel.engines" :key="engine" class="engine-chip">{{ engine }}</span></div></td>
                  <td><strong>¥{{ money(channel.price) }}</strong><small class="table-sub">/ 篇</small></td>
                  <td>
                    <button class="table-action" type="button"
                            @click="openModal(ChannelDetailModal, { channel })">详情</button>
                  </td>
                </tr>
                <tr v-if="!filtered.length"><td colspan="8" class="table-sub">没有匹配的渠道。</td></tr>
              </tbody>
            </table>
          </div>
          <div v-else class="empty-state">
            <h2>暂无已核验渠道</h2>
            <p>录入已授权渠道及报价后可创建工单。</p>
          </div>
        </div>
      </article>

      <aside class="card selection-cart">
        <div class="card-header">
          <div>
            <h3 class="card-title">已选渠道 <span class="cart-count">{{ selected.length }}</span></h3>
          </div>
          <button v-if="selected.length" class="card-link" type="button" @click="state.selectedChannels = []">清空</button>
        </div>
        <div class="card-body">
          <div v-for="channel in selected" :key="channel.id" class="cart-item">
            <span>{{ channel.name }}</span>
            <strong>¥{{ money(channel.price) }}</strong>
            <button type="button" aria-label="移除" @click="toggle(channel.id)"><Icon name="close" /></button>
          </div>
          <div v-if="!selected.length" class="cart-empty">
            <p>选择渠道后可查看预估费用。</p>
          </div>
          <div class="cart-summary">
            <div class="cart-summary-row"><span>内容发布</span><span>{{ selected.length }} 个工单</span></div>
            <div class="cart-summary-row"><span>发布结果</span><span>人工登记</span></div>
            <div class="cart-summary-row total"><span>合计</span><strong>¥{{ money(total) }}</strong></div>
            <button class="button primary" type="button" :disabled="!selected.length" @click="openPublish">
              <Icon name="send" />审核并创建工单
            </button>
            <p class="form-help">创建工单只做内部登记，不会自动发布。</p>
          </div>
        </div>
      </aside>
    </div>
  </template>

  <template v-else>
    <article class="card">
      <div class="card-body">
        <div class="toolbar">
          <div class="search-input">
            <input v-model="query" class="input" aria-label="按编号、稿件或渠道搜索" placeholder="搜索工单、稿件或渠道">
          </div>
          <div class="spacer" />
          <span class="form-help">有效工单预计费用 ¥{{ money(orderTotal) }}</span>
        </div>
        <div v-if="orders.length" class="table-wrap">
          <table>
            <thead><tr><th>稿件 / 工单编号</th><th>渠道</th><th>预计费用</th><th>状态</th><th>创建时间</th><th>操作</th></tr></thead>
            <tbody>
              <tr v-for="order in orders" :key="order.id">
                <td>
                  <strong class="table-title">{{ order.articleTitle }}</strong>
                  <a v-if="order.status === '本地已发布'" :href="order.publicationUrl" target="_blank" rel="noopener">查看本机文章 ↗</a>
                  <small class="table-sub mono">{{ order.code }}</small>
                </td>
                <td>{{ order.channelName }}</td>
                <td>¥{{ money(order.cost) }}</td>
                <td><span class="status-pill" :class="toneOf(order.status)">{{ order.status }}</span></td>
                <td>{{ displayTime(order.createdAt) }}</td>
                <td>
                  <button class="table-action" type="button" @click="openModal(OrderModal, { order })">
                    {{ order.status === '待处理' ? '处理' : '详情' }}
                  </button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-else class="empty-state">{{ query.trim() ? '没有匹配的工单。' : '当前品牌暂无发布工单。' }}</div>
      </div>
    </article>
  </template>
</template>

<style scoped>
.channel-layout .channel-logo { border-radius: var(--radius-sm); color: var(--ink); background: var(--surface-soft); }
.channel-layout .recommend-tag { border-radius: 5px; font-size: 11px; }
.selection-cart .cart-count { font-size: 12px; color: var(--muted); background: var(--surface-soft); }
.selection-cart .cart-summary-row, .selection-cart .cart-item > span, .selection-cart .cart-empty { font-size: 13px; }
.selection-cart .cart-item strong { font-size: 13px; font-weight: 600; }
.selection-cart .cart-summary-row.total strong { font-size: 19px; color: var(--ink); }
.selection-cart .cart-empty { padding: 16px 0; color: var(--muted); }
</style>
