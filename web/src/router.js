import { createRouter, createWebHashHistory } from 'vue-router'
import { hasWorkspace, openBrand, routeAllowed, state } from './store'
import { requestLogin, toast } from './ui'

import HomeView from './views/HomeView.vue'
const OverviewView = () => import('./views/OverviewView.vue')
const MonitoringView = () => import('./views/MonitoringView.vue')
const InsightsView = () => import('./views/InsightsView.vue')
const TasksView = () => import('./views/TasksView.vue')
const WritingView = () => import('./views/WritingView.vue')
const DistributionView = () => import('./views/DistributionView.vue')
const AttributionView = () => import('./views/AttributionView.vue')
const StrategyView = () => import('./views/StrategyView.vue')
const AutopilotView = () => import('./views/AutopilotView.vue')
const StudioView = () => import('./views/StudioView.vue')
const BenchView = () => import('./views/BenchView.vue')
const SiteView = () => import('./views/SiteView.vue')
const FieldView = () => import('./views/FieldView.vue')
const RewriteView = () => import('./views/RewriteView.vue')
const OptimizationView = () => import('./views/OptimizationView.vue')
const LabView = () => import('./views/LabView.vue')
const AgentView = () => import('./views/AgentView.vue')
const CommerceView = () => import('./views/CommerceView.vue')
const DiagnosisView = () => import('./views/DiagnosisView.vue')
const WorkspacesView = () => import('./views/WorkspacesView.vue')

const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: '/', redirect: '/home' },
    { path: '/home', name: 'home', component: HomeView },
    { path: '/overview', name: 'overview', component: OverviewView },
    { path: '/monitoring', name: 'monitoring', component: MonitoringView },
    { path: '/insights', name: 'insights', component: InsightsView },
    { path: '/tasks', name: 'tasks', component: TasksView },
    { path: '/writing', name: 'writing', component: WritingView },
    { path: '/distribution', name: 'distribution', component: DistributionView },
    { path: '/attribution', name: 'attribution', component: AttributionView },
    { path: '/agent', name: 'agent', component: StudioView },
    // Keep existing bookmarks for historical runs and product catalogs working.
    { path: '/defense', redirect: to => ({ name:'autopilot', query:{ ...to.query,
      mode:to.query.mode || (to.query.run ? undefined : 'learn') } }) },
    { path: '/autopilot', name: 'autopilot', component: AutopilotView },
    { path: '/strategy', name: 'strategy', component: StrategyView },
    { path: '/bench', name: 'bench', component: BenchView },
    { path: '/site', name:'site', component:SiteView },
    { path: '/field', name: 'field', component: FieldView },
    { path: '/rewrite', name: 'rewrite', component: RewriteView },
    { path: '/optimization', name: 'optimization', component: OptimizationView },
    { path: '/lab', name: 'lab', component: LabView },
    { path: '/quick', name: 'quick', component: AgentView },
    { path: '/commerce', name: 'commerce', component: CommerceView },
    { path: '/diagnosis', name: 'diagnosis', component: DiagnosisView },
    { path: '/workspaces', name: 'workspaces', component: WorkspacesView },
    { path: '/:pathMatch(.*)*', redirect: '/home' }
  ]
})

router.beforeEach(async (to, from) => {
  if (!hasWorkspace.value && to.name !== 'home') {
    // Keep the current scroll position for links on the public page. A fresh
    // deep link first loads the same public page underneath the dialog.
    requestLogin(() => router.push(to.fullPath))
    return from.name === 'home' ? false : { name:'home', replace:true }
  }
  if (state.ready && !routeAllowed(to.name)) return { name: 'home' }
  if (['autopilot','site','agent','writing'].includes(to.name) && to.query.brand && to.query.brand !== state.brand?.name) {
    const brand = state.brands.find(b => b.name === to.query.brand)
    // Only resolve a link against this account's workspaces. Never substitute another brand on failure.
    if (!brand) {
      toast('当前账号无法访问链接指定的品牌工作台', 'error')
      return {name:'home'}
    }
    try { await openBrand(brand) } catch { return {name:'home'} }
    if (state.brand?.id !== brand.id) return false
  }
  return true
})

export default router
