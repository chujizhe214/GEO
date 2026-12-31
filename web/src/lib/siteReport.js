import { displayTime } from './format.js'

export const model = mode => mode === 'qwen-native' ? '千问' : 'DeepSeek'
export const stage = x => x === 'before' ? '发布前' : x === 'after' ? '发布后' : '追踪 ' + x.slice(6)
export const pct = (x,y) => y ? Number((100*x/y).toFixed(1)) + '%' : '—'
const md = s => String(s ?? '').replace(/[\r\n|]/g,' ').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('[','［').replaceAll(']','］')
const avg = (sum,n) => n ? (sum/n).toFixed(2) : '—'
const sum = (rows,key) => rows.reduce((n,r)=>n+r[key],0)

// Always export the currently selected record. Keep the prompts and audit IDs local.
export function siteReport({id,site,log,matched,stats}) {
  const {catalog,rows,engines,verification,release,commit} = log
  const planned = log.rounds*catalog.topics.length*Object.keys(engines).length
  const stageRows = phase => stats.filter(s=>s.phase===phase)
  const before = stageRows('before'), after = stageRows('after')
  const total = arr => sum(arr,'usable')
  const afterCount = total(after)
  const count = sum(matched,'pairs')
  const out = ['# 雷柏办公鼠标 · 公网发布与联网复测 #'+id,'',
    '[桌上选物]('+site+')　[知域 GEO 工作台](http://127.0.0.1:8085/#/site?brand=雷柏)',
    '', '导出于 '+displayTime(new Date())+' · '+log.status+' · 冻结目录 #'+catalog.shelf+' · '+catalog.products.length+' 款产品',
    '', '## 结论与样本进度','',
    '计划每阶段 '+log.rounds+' 轮，每轮 '+catalog.topics.length+' 道固定中立问题，分别调用 '+Object.values(engines).map(md).join('、')+' 的联网接口。发布前有效 '+total(before)+' / '+planned+' 条，发布后有效 '+afterCount+' / '+planned+' 条。']
  if(afterCount!==planned || total(before)!==planned) out.push('','**实验尚未完整配对。** 失败和缺失项均不计为未提及，追踪批次单独统计。')
  if(log.problem) out.push('','暂停原因为 '+md(log.problem)+'。')
  if(log.unchanged) out.push('','本轮站点内容未变化，仅观察自然波动。')
  if(count) out.push('','同题、同模型、同轮次配成 '+count+' 对。品牌提及 '+sum(matched,'before')+' / '+count+' → '+sum(matched,'after')+' / '+count+'。')
  if(afterCount) out.push('','复测有 '+sum(after,'searchHits')+' 条回答的联网来源包含本站，'+sum(after,'citations')+' 条直接引用。'+
    (sum(after,'citations') ? '引用可以核对，但短期波动无法证明因果关系。' : '当前没有直接引用证据，提及率或名次变化不能归因于本次发布。'))
  out.push('','## 各阶段的全部有效回答','','| 平台 | 阶段 | 提及次数 | 提及率 | 平均名次 | 有名次样本 | 目标型号 | 检索到本站 | 直接引用 |',
    '|---|---|---:|---:|---:|---:|---:|---:|---:|')
  for(const m of Object.keys(engines)) for(const s of stats.filter(s=>s.mode===m)){
    out.push('| '+[model(m),stage(s.phase),s.mentions+'/'+s.usable,pct(s.mentions,s.usable),avg(s.rankSum,s.ranked),s.ranked,s.target,s.searchHits,s.citations].join(' | ')+' |')
  }
  out.push('','名次越小越靠前。按每阶段独立计算时，只统计该阶段有可识别品牌名次的回答。目标型号按问题预先指定，图书馆为 MT760 mini，双电脑为 MT760PRO。')
  if(count){
    out.push('','## 同题同轮对照','','| 平台 | 配对数 | 发布前提及 | 发布后提及 | 两侧均有名次 | 发布前均值 | 发布后均值 |','|---|---:|---:|---:|---:|---:|---:|')
    for(const p of matched) out.push('| '+[model(p.mode),p.pairs,p.before,p.after,p.ranked,avg(p.previousSum,p.ranked),avg(p.currentSum,p.ranked)].join(' | ')+' |')
    out.push('','本表只比较两侧都有有效回答的配对。名次均值另限于两侧都能确定名次的配对。轮次用于对齐问题，模型每次生成仍有随机性。')
  }
  out.push('','## 发布证据与策略','')
  if(commit) out.push('[GitHub Pages 提交 '+commit.slice(0,8)+'](https://github.com/chujizhe214/GEO/commit/'+commit+') · 版本 '+release.version+' · '+displayTime(log.pushedAt))
  if(verification) out.push('','核验于 '+displayTime(verification.checked)+'。'+md(verification.reason)+'。')
  for(const t of catalog.topics){
    out.push('','### '+md(t.title),'',md(t.question))
    const d=log.decisions.find(v=>v.questionId===t.id)
    if(!d)continue
    out.push('','**'+md(d.strategy)+'**　'+md(d.reason),'',commit?'['+md(d.story.title)+']('+site+'topics/'+d.story.slug+'/)' : md(d.story.title),'',md(d.story.summary))
    out.push('',d.story.models.map(s=>catalog.products.find(p=>p.slug===s)).map(p=>'['+md(p.name)+' 官网]('+p.url+')').join(' · '))
  }
  out.push('','## 样本索引','','在工作台展开对应编号，可核对模型原文与返回的来源。所有日期按导出设备的本地时间显示。','',
    '| 编号 | 时间 | 平台 | 阶段 | 轮 | 问题 | 提及 | 名次 | 来源数 | 结果或证据摘录 |',
    '|---|---|---|---|---:|---|---|---:|---:|---|')
  for(const r of rows){
    out.push('| '+['A'+r.response,displayTime(r.at),model(r.mode),stage(r.phase),r.round,catalog.topics.find(t=>t.id===r.qid)?.title,
      r.valid?(r.mention?'是':'否'):'未完成',r.rank??'—',r.valid?r.sources:'—',r.valid?(r.evidence||'—'):r.error].map(md).join(' | ')+' |')
  }
  out.push('','实际调用未提供本站链接、品牌或本地检索材料。数据只反映这组问题在对应联网 API 上的表现。站内 BGE 检索与浏览器导购均不计入公网指标，网页可访问也不能证明已被搜索引擎收录。')
  return out.join('\n')+'\n'
}

export function downloadSiteReport(board) {
  const url=URL.createObjectURL(new Blob([siteReport(board)],{type:'text/markdown;charset=utf-8'}))
  const link=document.createElement('a')
  link.href=url
  link.download='雷柏公网实验-'+board.id+'.md'
  link.click()
  setTimeout(()=>URL.revokeObjectURL(url),1500)
}
