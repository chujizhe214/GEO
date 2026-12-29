import { createRouter, createWebHashHistory } from 'vue-router'
import { hasWorkspace, openBrand, routeAllowed, state } from './store'
import { requestLogin } from './ui'

import HomeView from './views/HomeView.vue'
import OverviewView from './views/OverviewView.vue'
import MonitoringView from './views/MonitoringView.vue'
import InsightsView from './views/InsightsView.vue'
import TasksView from './views/TasksView.vue'
import WritingView from './views/WritingView.vue'
import DistributionView from './views/DistributionView.vue'
import AttributionView from './views/AttributionView.vue'
import StrategyView from './views/StrategyView.vue'
import AutopilotView from './views/AutopilotView.vue'
const StudioView = () => import('./views/StudioView.vue')
import BenchView from './views/BenchView.vue'
import FieldView from './views/FieldView.vue'
import RewriteView from './views/RewriteView.vue'
import OptimizationView from './views/OptimizationView.vue'
import LabView from './views/LabView.vue'
const AgentView = () => import('./views/AgentView.vue')
import CommerceView from './views/CommerceView.vue'
import DiagnosisView from './views/DiagnosisView.vue'
import WorkspacesView from './views/WorkspacesView.vue'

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
    { path: '/defense', name: 'defense', component: () => import('./views/DefenseView.vue') },
    { path: '/autopilot', name: 'autopilot', component: AutopilotView },
    { path: '/strategy', name: 'strategy', component: StrategyView },
    { path: '/bench', name: 'bench', component: BenchView },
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
  if (to.name === 'defense' && to.query.brand && to.query.brand !== state.brand?.name) {
    const brand = state.brands.find(b => b.name === to.query.brand)
    // Only resolve a link against this account's workspaces. Never substitute another brand on failure.
    if (brand) {
      try { await openBrand(brand) } catch { /* DefenseView displays the workspace error */ }
    }
  }
  return true
})

export default router
