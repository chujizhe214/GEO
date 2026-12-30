<script setup>
import { computed, ref } from 'vue'
import { canOperate, state } from '@/store'
import { openModal, toast } from '@/ui'
import { money, displayTime } from '@/lib/format'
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
  <div class="publish-shell" :class="{ 'has-cart':state.distributionTab===TABS[0] }">
    <header class="publish-heading">
      <Tabs label="发稿工作区" class="publish-switch" :items="TABS" :model-value="state.distributionTab" @update:model-value="state.distributionTab = $event; query = ''"/>
      <a class="publication" href="/read" target="_blank" rel="noopener" aria-label="查看智行观察文章列表">
        <span>智行观察</span> · 本机已发布 <b>{{ localCount }}</b> 篇<Icon name="arrow" :size="16"/>
      </a>
    </header>

    <template v-if="state.distributionTab === TABS[0]">
      <section class="channel-table" aria-label="渠道资源">
        <div class="filters">
          <UiField v-model="query" class="input" placeholder="按渠道名称搜索…" aria-label="搜索渠道">
            <template #leading><Icon name="search"/></template>
          </UiField>
          <template v-if="types.length>1">
            <Tabs v-if="types.length<=5" label="渠道类型" class="publish-switch type-tabs" :items="types" v-model="state.channelType"/>
            <WorkSelect v-model="state.channelType" aria-label="渠道类型" :class="{ 'compact-types': types.length<=5 }">
              <WorkOption v-for="type in types" :key="type" :value="type">{{ type }}</WorkOption>
            </WorkSelect>
          </template>
          <UiAction class="button" v-if="state.channels.some(c => c.recommended)" @click="smartPlan"><Icon name="check"/>选中全部推荐渠道</UiAction>
        </div>
        <div v-if="filtered.length" class="channels">
          <UiTable>
            <thead><tr>
              <th>选择</th><th>渠道名称及认证</th><th>类型</th><th>近30天引用</th><th>出稿率</th><th>单篇报价</th><th>操作</th>
            </tr></thead>
            <tbody>
              <tr v-for="channel in filtered" :key="channel.id" class="channel-option"
                  :class="{chosen:state.selectedChannels.includes(channel.id)}">
                <td class="check">
                  <label>
                    <UiChoice :id="'channel-'+channel.id" :checked="state.selectedChannels.includes(channel.id)"
                              :aria-label="'选择 '+channel.name" @change="toggle(channel.id)"/>
                  </label>
                </td>
                <td>
                  <label class="channel-title" :for="'channel-'+channel.id">
                    <strong>{{ channel.name }}</strong>
                    <span class="cert" v-if="channel.auth && channel.auth!==channel.type"><Icon name="shield" :size="14"/>{{ channel.auth }}</span>
                    <small v-if="channel.recommended">推荐</small>
                  </label>
                </td>
                <td class="channel-kind">{{ channel.type }}</td>
                <td data-label="近30天引用">{{ channel.type==='自有渠道' ? '—' : channel.citations+' 次' }}</td>
                <td data-label="出稿率">{{ channel.rate || '—' }}</td>
                <td data-label="单篇报价" class="quote">¥{{ money(channel.price) }}</td>
                <td><UiAction class="table-action" :aria-label="'查看'+channel.name+'详情'" @click="openModal(ChannelDetailModal,{channel})">查看详情</UiAction></td>
              </tr>
            </tbody>
          </UiTable>
        </div>
        <div v-else-if="state.channels.length" class="card empty-state">没有匹配的渠道。</div>
        <div v-else class="card empty-state">
          <h2>暂无已核验渠道</h2>
          <p>录入已授权渠道及报价后可创建工单。</p>
        </div>
      </section>

      <aside class="chosen-channels" aria-label="已选渠道">
        <header>
          <h2>已选渠道</h2>
          <UiAction v-if="selected.length" class="table-action" @click="state.selectedChannels = []">清空</UiAction>
        </header>
        <div class="chosen-list">
          <div v-for="channel in selected" :key="channel.id" class="chosen-item">
            <span>{{ channel.name }}</span><small>¥{{ money(channel.price) }}</small>
            <UiAction class="table-action" :aria-label="'移除 '+channel.name" @click="toggle(channel.id)">移除</UiAction>
          </div>
          <p v-if="!selected.length">选择渠道后可查看预估费用。</p>
        </div>
        <footer>
          <div aria-live="polite">
            <p>工单 <span>{{ selected.length }} 个</span></p>
            <p>预计 <strong>¥{{ money(total) }}</strong></p>
          </div>
          <UiAction class="button primary" :disabled="!selected.length" @click="openPublish">审核并创建工单</UiAction>
          <small>仅内部登记，需人工发布并回填公开链接</small>
        </footer>
      </aside>
    </template>

    <article class="card order-panel" v-else>
      <div class="card-body">
        <div class="toolbar">
          <div class="search-input">
            <UiField v-model="query" class="input" aria-label="按编号、稿件或渠道搜索" placeholder="搜索工单、稿件或渠道">
              <template #leading><Icon name="search"/></template>
            </UiField>
          </div>
          <div class="spacer"/>
          <span class="form-help">有效工单预计费用 ¥{{ money(orderTotal) }}</span>
        </div>
        <div v-if="orders.length" class="table-wrap orders">
          <UiTable>
            <thead><tr><th>稿件 / 工单编号</th><th>渠道</th><th>预计费用</th><th>状态</th><th>创建时间</th><th>操作</th></tr></thead>
            <tbody>
              <tr v-for="order in orders" :key="order.id">
                <td>
                  <strong class="table-title">{{ order.articleTitle }}</strong>
                  <a v-if="order.status === '本地已发布'" :href="order.publicationUrl" target="_blank" rel="noopener">查看本机文章 <Icon name="external" :size="14"/></a>
                  <small class="table-sub mono">{{ order.code }}</small>
                </td>
                <td data-label="渠道">{{ order.channelName }}</td>
                <td data-label="预计费用">¥{{ money(order.cost) }}</td>
                <td data-label="状态"><span class="status-pill" :class="toneOf(order.status)">{{ order.status }}</span></td>
                <td data-label="创建时间">{{ displayTime(order.createdAt) }}</td>
                <td>
                  <UiAction class="table-action" @click="openModal(OrderModal, { order })">
                    {{ order.status === '待处理' ? '处理' : '详情' }}
                  </UiAction>
                </td>
              </tr>
            </tbody>
          </UiTable>
        </div>
        <div v-else-if="query.trim()" class="empty-state">没有匹配的工单。</div>
        <div v-else class="empty-state orders-blank">
          <h2>当前品牌暂无发布工单</h2>
          <p>为已审核的稿件选择渠道，即可创建发布工单。</p>
          <UiAction class="button" @click="state.distributionTab=TABS[0];query=''">选择渠道<Icon name="arrow"/></UiAction>
        </div>
      </div>
    </article>
  </div>
</template>

<style scoped>
:global(.desk #workspace.view[data-page=distribution]){width:100%;max-width:1536px;padding:0}
.publish-shell{padding:24px;min-width:0;font-variant-numeric:tabular-nums}
.publish-shell.has-cart{
  display:grid;grid-template-columns:minmax(0,1fr) 320px;grid-template-rows:auto 1fr;
  column-gap:24px;row-gap:20px;align-items:start;padding:0 0 0 24px
}
.publish-heading,.filters,.channel-title{display:flex;flex-wrap:wrap;align-items:center;gap:12px}
.publish-heading{justify-content:space-between}
.has-cart .publish-heading{padding-top:24px}
.publish-heading .publication,.orders a{display:inline-flex;align-items:center;gap:6px;font-size:14px;color:var(--muted);text-decoration:none}
.publication,.publish-switch.material-tabs,.filters .ui-field{
 background:var(--glass-panel);border:1px solid var(--glass-stroke);border-radius:999px;
 box-shadow:0 2px 12px rgb(0 0 0 / 4%);-webkit-backdrop-filter:blur(16px);backdrop-filter:blur(16px)
}
.publication{min-height:36px;padding:6px 16px}
.publication b{font-weight:600;color:var(--ink)}
.publication span,.orders a{color:var(--primary);font-weight:500}
.publication:hover,.orders a:hover{border-color:var(--primary);text-decoration:underline}
.publish-switch.material-tabs{
  margin:0;padding:4px;width:fit-content;gap:4px;
  --md-secondary-tab-container-height:34px;--md-divider-color:transparent;--md-secondary-tab-active-indicator-color:transparent;
}
.publish-switch :deep(md-secondary-tab){border-radius:999px;overflow:hidden;flex:initial;min-width:0;padding:0 16px}
.publish-switch :deep(md-secondary-tab[active]){background:var(--surface);box-shadow:0 1px 4px rgb(0 0 0 / 6%);--md-secondary-tab-label-text-weight:600}
.channel-table{padding-bottom:24px;min-width:0;container: channels / inline-size}
.filters{margin-bottom:20px;gap:12px 10px}
.channel-table .filters .ui-field{min-width:0;width:240px;--md-outlined-text-field-container-shape:18px;--md-outlined-text-field-outline-color:transparent;--md-outlined-text-field-top-space:6px;--md-outlined-text-field-bottom-space:6px}
.filters .material-action{--md-outlined-button-leading-space:16px;--md-outlined-button-trailing-space:16px}
.filters .compact-types{display:none}
.type-tabs.material-tabs{--md-secondary-tab-container-height:26px;--md-secondary-tab-label-text-size:13px}
.type-tabs :deep(md-secondary-tab){padding-inline:12px}
.channels{
 background:var(--glass-panel);border:1px solid var(--glass-stroke);border-radius:16px;
 box-shadow:var(--glass-shadow);-webkit-backdrop-filter:var(--glass-blur);backdrop-filter:var(--glass-blur);overflow:hidden
}
.channels table{font-size:14px;table-layout:auto}
.channels th,.channels td{padding:12px;white-space:normal;line-height:1.55;overflow-wrap:anywhere}
.channels th{background:color-mix(in srgb,var(--surface) 40%,transparent);font-size:13px;color:var(--muted);padding-block:14px;line-height:18px;white-space:nowrap}
.channels th,.channels tr:not(:last-child) td{border-bottom:1px solid var(--glass-stroke)}
.channels th:first-child{width:48px;text-align:center}
.channels :is(th,td):nth-child(n+4){text-align:right;white-space:nowrap}
.channels .check{padding:0;width:48px}
.channels .check label{display:grid;place-items:center;cursor:pointer;min-height:44px}
.channels .ui-check{--md-checkbox-container-shape:50%;--md-checkbox-container-size:16px;--md-checkbox-outline-width:1px}
.channel-option.chosen{background:color-mix(in srgb,var(--primary-soft) 60%,transparent)}
.channel-option:hover{background:var(--glass-panel)}
.channel-title{gap:6px 8px;min-width:0;cursor:pointer}
.channel-title strong{font-weight:550}
.channel-kind{color:var(--muted)}
.channel-title .cert{color:var(--primary);font-size:12px;background:var(--selected);padding:1px 9px;display:inline-flex;align-items:center;gap:4px;border-radius:999px}
.channel-title small{color:var(--primary);font-size:12px}
.quote{font-family:var(--mono);font-weight:600;white-space:nowrap}
.chosen-channels{
  grid-row:1/3;grid-column:2;display:flex;flex-direction:column;min-width:0;background:var(--glass-panel);border-left:1px solid var(--glass-stroke);
  box-shadow:-8px 0 24px rgb(0 0 0 / 4%);-webkit-backdrop-filter:var(--glass-blur);backdrop-filter:var(--glass-blur);
  position:sticky;top:var(--bar-height);height:max(400px,100dvh - var(--bar-height))
}
.chosen-channels header,.chosen-item,.chosen-channels footer p{display:flex;align-items:center;justify-content:space-between;gap:8px}
.chosen-channels header{min-height:56px;padding:8px 20px;border-bottom:1px solid var(--glass-stroke)}
.chosen-channels h2{font-size:14px;font-weight:600;margin:0}
.chosen-channels .table-action{font-size:13px;color:var(--muted);flex:none}
.chosen-list{flex:1;min-height:0;overflow:auto;scrollbar-width:thin;padding:12px 20px}
.chosen-list p{margin:10px 0;color:var(--muted);font-size:13px}
.chosen-item{padding:6px 0;gap:16px;overflow-wrap:anywhere}
.chosen-item+.chosen-item{border-top:1px solid var(--glass-stroke)}
.chosen-item small{margin-left:auto;font:500 14px/20px var(--mono);color:var(--muted);white-space:nowrap}
.chosen-channels footer{padding:20px;background:var(--glass-panel);border-top:1px solid var(--glass-stroke);color:var(--muted)}
.chosen-channels footer p{margin:0 0 6px}
.chosen-channels footer strong{font:600 18px/26px var(--mono);color:var(--primary)}
.chosen-channels footer .primary{width:100%;margin-top:6px;--md-filled-button-container-height:40px}
.chosen-channels footer small{display:block;text-align:center;margin-top:12px;font-size:12px}
.order-panel{margin-top:20px}
.orders a{margin-left:10px}
.orders td{white-space:normal;overflow-wrap:anywhere}
.empty-state h2{font-size:17px;color:var(--ink);margin:0}
.empty-state p{margin:8px 0 0}
.orders-blank .material-action{margin-top:16px}
@container channels (min-width:840px){
 .channels :is(th,td){padding-inline:16px}
}
@container channels (min-width:620px) and (max-width:739px){
 .channels :is(th,td){padding-inline:8px}
 .channels :is(th,td):first-child{padding-inline:0}
}
@container channels (max-width:619px){
 .channels table,.channels tbody{display:block;min-width:0}
 .channels thead{display:none}
 .channels tr{display:grid;grid-template-columns:minmax(0,1fr) auto;gap:8px 12px;align-items:center;padding:12px 14px;position:relative}
 .channels tr+tr{border-top:1px solid var(--glass-stroke)}
 .channels tr td,.channels tr:not(:last-child) td{padding:0;border:0;font-size:13px}
 .channels .check{position:absolute;top:1px;left:0}
 .channels .channel-title{margin-left:30px;font-size:14px}
 .channels tr td:nth-child(n+4){text-align:left}
 .channels tr td:last-child{text-align:right}
 .channels [data-label]::before{content:attr(data-label) ' ';color:var(--muted);font-size:12px;font-weight:400}
}
@container work (max-width:979px){
 .publish-shell.has-cart{grid-template-columns:minmax(0,1fr) 268px;column-gap:16px;padding-left:16px}
 .chosen-channels header,.chosen-list,.chosen-channels footer{padding-inline:16px}
}
@container work (max-width:860px){
 .publish-shell,.publish-shell.has-cart{display:grid;grid-template-columns:minmax(0,1fr);gap:16px;padding:16px}
 .has-cart .publish-heading{padding-top:0}
 .channel-table{padding-bottom:0}
 .chosen-channels{position:static;grid-column:1;grid-row:auto;height:auto;border:1px solid var(--glass-stroke);border-radius:16px;box-shadow:var(--glass-shadow);overflow:hidden}
 .chosen-list{max-height:320px}
 .filters .ui-field{flex:1 1 180px}
 .filters .type-tabs{display:none}
 .filters .compact-types{display:block}
 .publish-switch.material-tabs{--md-secondary-tab-container-height:44px}
 .publish-heading .publication,.orders a{min-height:44px}
 .publish-heading .publication{font-size:13px}
 .order-panel{margin-top:0}
}
@container work (max-width:840px){
 .orders table,.orders tbody{display:block;min-width:0}
 .orders thead{display:none}
 .orders tr{display:grid;gap:6px 12px;grid-template-columns:1fr 1fr;align-items:start;border-top:1px solid var(--line);padding:12px 0}
 .orders tr:last-child{padding-bottom:0}
 .orders tr td{min-width:0;border:0;padding:0;white-space:normal;overflow-wrap:anywhere}
 .orders td:first-child{grid-column:1/-1}
 .orders td[data-label]::before{content:attr(data-label);display:block;color:var(--muted);font-size:12px}
 .orders tr td:last-child{grid-column:1/-1;justify-self:end}
}
@media(max-width:900px){
 .publish-heading .publication,.orders a{min-height:44px}
 .chosen-channels .table-action{min-width:44px}
 .channel-table .filters .ui-field{--md-outlined-text-field-container-shape:22px;--md-outlined-text-field-top-space:11px;--md-outlined-text-field-bottom-space:11px}
 .chosen-channels footer .primary{--md-filled-button-container-height:44px}
}
</style>
