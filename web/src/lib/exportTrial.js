import { productName } from './product'
import mark from '../assets/zhiyu.svg?inline'

// Create a script-free local record from the rendered, text-escaped evidence.
export function exportTrial(container, run, plan) {
  const title = productName + ' · 实验 #' + run.id
  const page = document.implementation.createHTMLDocument(title)
  page.documentElement.lang='zh-CN'
  const meta=page.createElement('meta')
  meta.setAttribute('charset','utf-8')
  page.head.prepend(meta)
  const viewport=page.createElement('meta')
  viewport.name='viewport'
  viewport.content='width=device-width,initial-scale=1'
  page.head.append(viewport)
  const favicon=page.createElement('link')
  favicon.rel='icon'
  favicon.href=mark
  page.head.append(favicon)
  const css=page.createElement('style')
  css.textContent=`
    body {
      --ink:#17181b; --muted:#676b74; --line:#e5e7eb; --soft:#f5f6f8;
      max-width:1180px; margin:32px auto; padding:0 clamp(16px,3vw,42px);
      color:var(--ink); background:#fafafa; font:14px/1.8 system-ui,"PingFang SC","Microsoft YaHei",sans-serif;
      font-variant-numeric:tabular-nums; overflow-wrap:anywhere
    }
    h1,h2,h3,p,.trial-question {margin:6px 0}
    h1,h2,.trial-question {font-weight:600;font-size:clamp(17px,1.65vw,21px);line-height:1.6;margin:12px 0}
    h1 {display:flex;align-items:center;gap:10px;font-size:clamp(21px,2.3vw,29px)}
    h1 img {width:1.55em;height:1.55em;flex:none}
    h2 {margin-top:24px}
    article {margin-top:16px;border:1px solid var(--line);border-radius:12px;background:white;padding:clamp(12px,2vw,24px)}
    small,.muted-text,.chosen,.title-status {color:var(--muted);font-size:13px;font-weight:400}
    body>small,.arm-materials,.chosen,.trial-meta small,.doc-ref {font-size:12px}
    .lineup,.tags,.arm-materials,.editor-note {display:flex;flex-wrap:wrap;gap:4px 12px;align-items:center}
    .lineup,.arm-materials {justify-content:space-between}
    .editor-note {padding:10px 14px;background:var(--soft);border-radius:7px}
    .editor-note small {margin-left:auto}
    .report-mode {font-size:13px;font-weight:600}
    a {color:var(--ink);text-underline-offset:3px}
    .vs {display:grid;grid-template-columns:repeat(2,minmax(0,1fr));margin:16px 0;border:1px solid var(--line);border-radius:7px}
    .tinted {padding:clamp(12px,1.5vw,20px)}
    .candidate {border-left:1px solid var(--line)}
    h3 {display:flex;align-items:center;gap:8px;font-size:16px}
    .arm-letter {display:inline-grid;place-items:center;width:23px;height:23px;background:var(--soft);font-size:13px;border-radius:6px}
    .candidate .arm-letter {background:var(--ink);color:white}
    .measures {display:flex;flex-wrap:wrap;gap:5px 15px;justify-content:space-between;border-bottom:1px solid var(--line);margin:8px 0;padding-bottom:10px}
    .measures b {display:block;font-size:clamp(17px,1.6vw,24px);font-weight:580;line-height:1.5}
    .delta b {font-weight:720}
    .answer,.source p,.trial-question,body>p:last-child {white-space:pre-wrap}
    .output {margin-top:14px}
    .doc-ref,li::marker {color:var(--muted)}
    .targetref,.doc-ref:hover {color:var(--ink);font-weight:650}
    details,.audit,.source {border-top:1px solid var(--line);padding:8px 0}
    summary {cursor:pointer;font-size:14px}
    .reasoning summary {font-weight:700;font-size:16px}
    .rounds {padding:16px;margin:16px 0;background:var(--soft);border-radius:8px}
    .rounds .auto-line,.round-metrics,.round-metric>div {display:flex;align-items:baseline;gap:6px 12px;flex-wrap:wrap}
    .rounds .auto-line,.round-metrics {justify-content:space-between}
    .round-metrics {margin:6px 0 14px;font-size:16px}
    .round-groups {width:100%;border-collapse:collapse;break-inside:avoid}
    .round-groups th,.round-groups td {border-top:1px solid var(--line);padding:5px 4px;text-align:left}
    .round-groups thead th {font-weight:400;color:var(--muted)}
    .round-row {display:grid;grid-template-columns:60px 1fr 165px;align-items:center;gap:12px;border-top:1px solid var(--line);padding:8px 0;break-inside:avoid}
    .round-row small {display:block}
    .round-row>span {display:none}
    .source {margin-top:8px;scroll-margin:16px;font-size:14px}
    .source:target {outline:2px solid var(--ink);outline-offset:4px;border-radius:4px}
    @media screen and (max-width:800px),print {
      .round-groups,.round-groups tbody,.round-groups tr,.round-groups th {display:block}
      .round-groups thead {display:none}
      .round-groups td {display:flex;justify-content:space-between;gap:6px;border:0;padding:2px 4px}
      .round-groups td::before {content:attr(data-label);color:var(--muted)}
      .vs {display:block}
      .candidate {border-top:1px solid var(--line);border-left:0}
      .editor-note small {margin-left:0}
      .round-row {display:block}
      body {margin:12px auto}
    }
    @media print {
      body {background:white;padding:0;font-size:11pt}
      article,.vs {padding:0;border:0}
      .tinted {padding-inline:0}
      .arm-letter,.candidate .arm-letter {color:black;background:none}
      h1,h2,h3,.lineup,.measures,summary {break-after:avoid}
      .source,li {break-inside:avoid}
    }
  `
  page.head.append(css)
  function append(tag,text) {
    const el=page.createElement(tag)
    el.textContent=text
    page.body.append(el)
  }
  append('h1',title+'　'+plan.vehicle)
  const logo=page.createElement('img')
  logo.src=mark
  logo.alt=''
  page.querySelector('h1').prepend(logo)
  append('p','基线与候选均在同一受控语料中检索。现场实验和模型复核不能代表公网表现。')
  append('small','知识版本 SHA-256　'+run.digest)
  const content=container.cloneNode(true)
  content.classList.remove('presenting')
  content.removeAttribute('role')
  content.removeAttribute('aria-modal')
  const threshold=container.querySelector('.title-study')?.dataset.threshold
  if (threshold) {
    const caption=page.createElement('small')
    caption.textContent='标题对照按前 '+threshold+' 条判断入选'
    content.querySelector('.title-study label')?.replaceWith(caption)
  }
  // Expand captured disclosures in the standalone, script-free report. Keep
  // their captions when removing live controls (the triggers are buttons).
  content.querySelectorAll('.fold-title').forEach(trigger=>{
    const heading=page.createElement('h3')
    heading.textContent=trigger.textContent.trim()
    trigger.replaceWith(heading)
  })
  content.querySelectorAll('.fold-content').forEach(body=>{
    body.hidden=false
    body.removeAttribute('style')
  })
  content.querySelectorAll('button,.material-action,.work-select,.ui-field,label,.presentbar,.progress3,script,iframe,md-ripple').forEach(n=>n.remove())
  // Keep local citation links only when the matching evidence is included in this report.
  const evidence=new Set()
  content.querySelectorAll('.source[id]').forEach(source=>{
    evidence.add('#'+source.id)
  })
  content.querySelectorAll('a').forEach(a=>{
    const href=a.getAttribute('href')||''
    if (a.matches('.doc-ref') && evidence.has(href)) return
    if (!/^https?:\/\//i.test(href)) a.removeAttribute('href')
  })
  page.body.append(content)
  append('h2','版本选择与测试口径')
  plan.trace.forEach(t=>append('p',t))
  append('p','每组取前 '+plan.k+' 条。')
  if(plan.instruction) append('p',plan.instruction)
  const url=URL.createObjectURL(new Blob(['<!doctype html>',page.documentElement.outerHTML],{type:'text/html;charset=utf-8'}))
  const a=document.createElement('a')
  a.href=url
  a.download=productName+'-实验-'+run.id+'.html'
  a.click()
  setTimeout(()=>URL.revokeObjectURL(url),30000)
}
