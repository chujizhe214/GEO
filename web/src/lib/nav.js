import { agentName } from './product'

// 一级入口只表达工作目的。组内链接与全局搜索共用原路由和权限。
export const navSections = [
  { label:'首页', icon:'home', items:[['home','home','首页']] },
  { label:agentName, icon:'compass', items:[
    ['agent','compass',agentName], ['autopilot','route','自主优化'], ['defense','expand','现场答辩'], ['quick','zap','数据快查']
  ] },
  { label:'品牌监测', icon:'radar', items:[
    ['overview','dashboard','品牌总览'], ['monitoring','radar','中立监测'],
    ['bench','layers','多模型监测'], ['insights','insight','洞察分析']
  ] },
  { label:'策略实验室', icon:'flask', items:[
    ['strategy','flask','策略实验室'], ['rewrite','book','循证改写'], ['optimization','activity','多轮优化'], ['lab','scan','检索实验']
  ] },
  { label:'内容管理', icon:'edit', items:[
    ['tasks','list','优化任务'], ['writing','edit','循证写作'], ['distribution','megaphone','精准发稿']
  ] },
  { label:'公网验证', icon:'globe', items:[
    ['field','globe','公网验证'], ['attribution','route','公网归因']
  ] },
  { label:'其他工具', icon:'layers', items:[
    ['commerce','cart','电商商品卡'], ['diagnosis','compass','单次诊断'], ['workspaces','layers','多品牌工作台']
  ] }
]

export const sectionLabels = { strategy:'独立盲测', agent:'研究工作台', field:'发布复测' }

export const routeMeta = Object.fromEntries(navSections.flatMap(section =>
  section.items.map(([name, , title]) => [name, [section.label, title]])
))
export function availableSections(allowed) {
  return navSections.map(section => ({ ...section, items: section.items.filter(item => allowed(item[0])) }))
    .filter(section => section.items.length)
}

export const engineColors = {
  豆包: '#1a73e8',
  DeepSeek: '#a142f4',
  腾讯元宝: '#188038',
  通义千问: '#f9ab00',
  文心一言: '#12b5cb'
}

export const engineClass = {
  豆包: 'doubao',
  DeepSeek: 'deepseek',
  腾讯元宝: 'yuanbao',
  通义千问: 'qwen',
  文心一言: 'wenxin'
}
