<script setup>
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { closeModal, openModal, toast } from '@/ui'
import { logout, state } from '@/store'
import { agentName } from '@/lib/product'
import { followSystem } from '@/lib/workspaceTheme'
import ModalShell from '../ModalShell.vue'
import CreditsModal from './CreditsModal.vue'
import Icon from '../Icon.vue'

const props = defineProps({ kind: { type: String, default: '' } })
const router = useRouter()

const title = computed(() => props.kind === 'upgrade' ? '企业版' : '账号与角色')
const isUpgrade = computed(() => props.kind === 'upgrade')

async function signOut() {
  await logout()
  closeModal()
  router.replace({ name: 'home' })
  toast('已退出登录')
}
</script>

<template>
  <ModalShell :title="title">
    <template v-if="isUpgrade">
      <p class="form-help" style="line-height:1.9">
        企业版提供高阶分析、API 对接、多品牌管理、私有化部署与 OEM 定制能力。
      </p>
    </template>
    <template v-else-if="state.online">
      <p>{{ state.user?.displayName }} · {{ state.user?.username }}</p>
      <p class="form-help">角色：{{ state.user?.role === 'OPERATOR' ? '品牌运营（可审核与发稿）' : '内容编辑（可写稿与送审）' }}</p>
    </template>
    <template v-else>
      <p class="form-help" style="line-height:1.9">当前是离线界面演示，没有后端会话。从后端地址登录后可查看账号与角色。</p>
    </template>
    <template v-if="!isUpgrade">
      <UiAction v-if="state.credits && state.online" type="button" class="button balance" aria-label="查看积分消耗明细" @click="openModal(CreditsModal)">
        <Icon name="wallet"/>可用积分 {{ Number(state.credits.balance ?? 0).toLocaleString('zh-CN') }}<Icon name="chevron"/>
      </UiAction>
      <RouterLink v-if="router.currentRoute.value.name !== 'home'" class="home-return" to="/home" @click="closeModal()">
        <Icon name="home"/>返回首页<Icon name="chevron"/>
      </RouterLink>
      <label class="theme-setting">
        外观跟随系统
        <UiChoice v-model="followSystem" toggle aria-label="外观跟随系统"/>
      </label>
      <UiFold class="guide">
        <template #title>使用帮助</template>
        <p>先在品牌监测中采集回答，再让{{ agentName }} 分析推荐缺口、核查资料或起草内容。</p>
        <p>在策略实验室冻结知识版本，输入新问题后对比两组回答。可全屏对比回答、核对引用和导出记录。公开网页的引用情况请单独到公网验证中查看。</p>
        <p>按 Ctrl + K 或 ⌘ + K 搜索功能。</p>
      </UiFold>
    </template>
    <template #footer>
      <UiAction class="button" type="button" @click="closeModal">关闭</UiAction>
      <UiAction v-if="state.online && !isUpgrade" class="button primary" type="button" @click="signOut">退出登录</UiAction>
    </template>
  </ModalShell>
</template>

<style scoped>
.balance { margin: 10px 0 18px; }
.home-return{display:flex;align-items:center;gap:10px;min-height:46px;text-decoration:none;color:var(--ink);border-top:1px solid var(--line)}
.home-return .icon:last-child{margin-left:auto;color:var(--subtle)}
.home-return:hover{color:var(--primary);text-decoration:underline;text-underline-offset:4px}
.theme-setting { display:flex; align-items:center; justify-content:space-between; gap:12px; min-height:48px; margin:0 0 12px; cursor:pointer }
.guide { padding-top: 16px; border-top: 1px solid var(--line); line-height: 1.7; }
.guide .fold-title { cursor: pointer; }
.guide p { color: var(--muted); font-size: 13px; }
</style>
