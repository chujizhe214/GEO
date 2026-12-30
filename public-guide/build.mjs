import { readFileSync, writeFileSync, mkdirSync, existsSync, lstatSync } from 'node:fs'
import { resolve, dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import assert from 'node:assert/strict'
const base = dirname(fileURLToPath(import.meta.url))
const dist = resolve(process.argv[2])
const data = JSON.parse(readFileSync(0,'utf8'))
const {version, created, semantic, edition:{products, stories}}=data
const root='https://chujizhe214.github.io/GEO/'
assert(/^[0-9a-f]{16}$/.test(version))
assert(products.length && stories.length && products.every(p=>/^https:\/\/www\.rapoo\.cn\/zh-CN\/product\/[a-z0-9-]+$/i.test(p.url)))
for(const map of Object.values(semantic))assert(map.length===products.length)
for(const p of [...products,...stories])assert(/^[a-z0-9-]+$/.test(p.slug))
for(const story of stories)assert(story.models.length && story.models.every(slug=>products.some(p=>p.slug===slug)))
const pages=[]
function output(name,content) {
  let loc=dist
  for(const part of name.split('/')){
    loc=join(loc,part)
    if(existsSync(loc))assert(!lstatSync(loc).isSymbolicLink())
  }
  mkdirSync(dirname(loc),{recursive:true})
  writeFileSync(loc,content)
}
const esc=x=>String(x??'').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;')
const logo='<svg width="30" height="30" viewBox="0 0 32 32" fill="none" aria-hidden="true"><rect x="6" y="2" width="20" height="28" rx="10" stroke="currentColor" stroke-width="2.5"/><path d="M6 14H26M16 3V14" stroke="currentColor" stroke-width="2.5"/><path d="M16 8V12" stroke="#ef572b" stroke-width="3.5" stroke-linecap="round"/></svg>'
const arrow='<svg width="20" height="20" viewBox="0 0 20 20" fill="none" aria-hidden="true"><path d="M3 10h14m-6-6 6 6-6 6" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round" stroke-linecap="round"/></svg>'
// Original editorial illustration. It is deliberately unbranded and never used as a product photograph.
const art=`<svg viewBox="0 0 560 426" fill="none" role="img" aria-label="办公鼠标结构示意图，非产品实拍">
<defs>
 <linearGradient id="shell" x1="0" y1="0.1" x2=".9" y2=".9"><stop stop-color="#fdfcf7"/><stop offset=".35" stop-color="#efeee7"/><stop offset=".76" stop-color="#deddd8"/><stop offset="1" stop-color="#95978e"/></linearGradient>
 <linearGradient id="edge"><stop stop-color="#fefefe"/><stop offset="1" stop-color="#989a92"/></linearGradient>
 <linearGradient id="rubber"><stop stop-color="#161813"/><stop offset=".48" stop-color="#52554e"/><stop offset="1" stop-color="#1b1f18"/></linearGradient>
 <pattern id="ticks" width="20" height="4" patternUnits="userSpaceOnUse"><path d="M0 0H20" stroke="#090b0a" stroke-width="1.3"/></pattern>
 <filter id="blur" x="-55%" width="220%" y="-50%" height="220%"><feGaussianBlur stdDeviation="15"/></filter>
 <pattern id="grid" width="16" height="16" patternUnits="userSpaceOnUse"><circle cx="1.3" cy="1.3" r=".8" fill="#6b7765" opacity=".3"/></pattern>
</defs>
<rect x="0" y="0" width="560" height="426" fill="url(#grid)"/>
<g stroke="#98a397" opacity=".64"><circle cx="280" cy="207" r="185"/><circle cx="280" cy="207" r="151" stroke-dasharray="1 6"/><path d="M15 207h528M280 7v404" stroke-dasharray="4 7"/></g>
<g transform="translate(277 202) rotate(26)">
<rect x="-89" y="-131" width="220" height="323" rx="99" fill="#263027" opacity=".38" filter="url(#blur)"/>
<path d="M-101-42 Q-102-157-14-161 C85-166 102-120 103-47 L113 81 Q117 155 26 169 C-75 181-126 126-122 78Z" fill="#30362f"/>
<path d="M-103-57 Q-101-157-13-164 C89-170 101-121 100-47 L106 76 Q106 146 23 160 C-68 170-121 120-120 74Z" fill="url(#edge)"/>
<path d="M-93-60 Q-94-159-14-164 C66-168 92-148 94-53 L98 51 Q103 132 31 150 Q-70 170-94 84 Q-100 58-93-60Z" fill="url(#shell)" stroke="#ebebe5" stroke-width="2"/>
<path d="M-93-32Q-24-11 94-32 M0-164V-21" stroke="#5e615a" stroke-width="1.9"/>
<path d="M-89-34 Q-19-15 94-34" stroke="white" stroke-width="1.2"/>
<rect x="-15" y="-126" width="30" height="74" rx="15" fill="#bbbeb6"/><rect x="-13.5" y="-124" width="27" height="70" rx="13.5" fill="#212420"/>
<rect x="-10" y="-117" width="20" height="53" rx="9" fill="url(#rubber)"/><rect x="-9" y="-116" width="18" height="50" rx="9" fill="url(#ticks)"/>
<rect x="-6" y="-12" width="12" height="22" rx="6" fill="#aaafa7"/><rect x="-5" y="-11" width="10" height="19" rx="5" fill="#ecede7"/>
<rect x="-104" y="-18" width="7" height="34" rx="3.5" fill="#30362f" transform="rotate(6 -104 -18)"/>
<rect x="-108" y="20" width="7" height="32" rx="3.5" fill="#fb6030" transform="rotate(6 -108 20)"/>
<circle cx="1" cy="25" r="2.4" fill="#e45b32"/>
</g>
<g stroke="#e3562b" stroke-width="1.4"><path d="M320 117 401 64h102M165 184 109 143H47"/><circle cx="320" cy="117" r="5" fill="#ff672f"/><circle cx="165" cy="184" r="5" fill="#ff672f"/></g>
<g font-family="monospace" font-size="13" fill="#3b4438"><text x="403" y="55">01 / 滚轮</text><text x="48" y="133">02 / 侧键</text><text x="401" y="393" fill="#667365" font-size="11">结构示意 · 非实拍</text></g></svg>`
const labels={large:'手型',small:'手型',symmetry:'对称',grip:'握持',vertical:'形态',quiet:'按键',weight:'重量',size:'尺寸',wheel:'滚轮',side:'横向滚动',bluetooth:'连接',wireless:'接收器',cable:'有线',switch:'设备数',keys:'按键',battery:'续航'}
const short=p=>['small','large','vertical','switch','quiet','wheel','side','grip','bluetooth','wireless','weight'].map(k=>p.traits[k]).filter(Boolean).slice(0,4)
const compact=(p,pre)=>`<article class="product" data-slug="${p.slug}" data-keys="${Object.keys(p.traits).join(' ')}" data-price="${p.price}">
 <div><a class="name" href="${pre}products/${p.slug}/">${esc(p.name)}</a><span class="type">雷柏 · 无线鼠标</span></div>
 <div class="tags">${short(p).map(x=>'<span>'+esc(x)+'</span>').join('')}</div>
 <div class="price">¥${p.price}</div><button class="compare" type="button" aria-pressed="false" data-pick="${p.slug}" aria-label="对比 ${esc(p.name)}">＋ 对比</button>
 <a href="${pre}products/${p.slug}/" class="detail" aria-label="查看 ${esc(p.name)}">${arrow}</a></article>`
function frame(path,name,description,content,schema){
 const pre=path?'../../':'./'
 const url=root+path
 pages.push(url)
 const html=`<!DOCTYPE html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
 <meta name="edition" content="${version}"><title>${esc(name)} · 桌上选物</title><meta name="description" content="${esc(description)}">
 <link rel="canonical" href="${url}"><meta property="og:title" content="${esc(name)}"><meta property="og:description" content="${esc(description)}"><meta property="og:url" content="${url}">
 <meta name="theme-color" content="#f8f8f4"><link rel="icon" href="data:image/svg+xml,${encodeURIComponent(logo.replace('<svg','<svg xmlns="http://www.w3.org/2000/svg"'))}">
 <link rel="stylesheet" href="${pre}guide.css?v=${version}">
 <script type="application/ld+json">${JSON.stringify({'@context':'https://schema.org',...schema,url}).replaceAll('<','\\u003c')}</script></head>
 <body data-pre="${pre}"><header><div class="limit top"><a class="brand" href="${pre}">${logo}桌上选物</a><nav><a href="${pre}#list">型号库</a><a href="${pre}#read">选购指南</a><button data-advisor>AI 导购 ${arrow}</button></nav></div></header>
 <main class="limit">${content}</main>
 <footer><div class="limit"><a href="${pre}" class="brand">${logo}桌上选物</a><p>独立选购资料站 · 仅覆盖雷柏部分办公鼠标，与品牌方无隶属关系。<br>基于公开资料经 AI 辅助整理，未经实物测试。价格为目录快照，购买前请核实。</p><small>资料日期 ${esc(products[0].sourceDate)}<br>版本 ${version.slice(0,8)}</small></div></footer>
 <aside id="tray" hidden><span></span><button data-show>并排比较</button><button data-reset>清空</button></aside>
 <dialog id="advisor" aria-labelledby="ask-title"><div class="dialog-head"><b id="ask-title">AI 选购助手</b><button data-close aria-label="关闭">×</button></div>
 <div id="messages" aria-live="polite"></div><form id="ask"><input name="need" maxlength="280" autocomplete="off" placeholder="补充预算、手型或使用场景" aria-label="输入选购需求" required><button>发送</button></form>
 <div class="note"><button id="clear-chat">重新选购</button> BGE 预计算语义匹配 · 需求只在本页处理</div></dialog>
 <dialog id="sheet" aria-label="并排比较"><div class="dialog-head"><b>型号对照</b><button data-close aria-label="关闭比较">×</button></div><div id="compare"></div></dialog>
 <script src="${pre}guide.js?v=${version}" defer></script></body></html>`
 assert(!/undefined|\[object Object\]|sk-[a-zA-Z0-9]{14}/.test(html))
 output(path+'index.html',html)
}
const models=products.map(p=>compact(p,'./')).join('')
const topics=stories.map((s,i)=>`<a class="story" href="topics/${s.slug}/"><small>选购指南　/　0${i+1}</small><h3>${esc(s.title)}</h3><p>${s.models.map(m=>esc(products.find(p=>p.slug===m).name)).join('　·　')}</p>${arrow}</a>`).join('')
frame('','雷柏办公鼠标选购指南与型号对比','核对雷柏鼠标的手型、滚轮、重量与连接，按预算和使用场景选型。',`
<section class="hero"><div class="hero-copy"><div class="eyebrow"><i></i> 桌面研究室　/　办公鼠标</div>
<h1>选一只<br>顺手的鼠标<span>。</span></h1><p>从 ${products.length} 款雷柏办公鼠标中，找到适合你的一款。<br>说说你怎么用，按官网参数逐项比较。</p>
<form id="quick"><input name="need" aria-label="向 AI 导购提问" placeholder="比如，小手，图书馆用，预算 200 元" maxlength="280"><button>帮我选 ${arrow}</button></form>
<div class="prompts">${['小手轻音','双电脑切换','表格横向滚动'].map(x=>'<button data-say="'+x+'">'+x+' ↗</button>').join('')}</div></div><div class="art">${art}</div></section>
<section id="read">${topics}</section>
<section id="list"><div class="sectionhead"><h2>型号库 <sup id="count">${products.length}</sup></h2><label class="search">⌕ <input type="search" placeholder="搜索型号" aria-label="搜索型号" id="search"></label></div>
<div class="controls"><div id="filters">${Object.entries({'':'全部',small:'小手',large:'大手',quiet:'轻音',switch:'多设备',side:'侧滚轮',bluetooth:'蓝牙'}).map(([k,v])=>'<button type="button" data-filter="'+k+'" aria-pressed="'+(!k)+'">'+v+'</button>').join('')}</div>
<select aria-label="产品排序" id="sort"><option value="natural">目录顺序</option><option value="asc">价格从低到高</option><option value="desc">价格从高到低</option></select></div>
<p class="hint">价格为官网目录采集时的标价，选择 2 至 3 款即可逐项比较。</p><div id="rows">${models}</div><p id="empty" hidden>没有对应型号，试试减少筛选条件。</p></section>`,{'@type':'ItemList',name:'雷柏办公鼠标型号库',itemListElement:products.map((p,i)=>({'@type':'ListItem',position:i+1,name:p.name,url:root+'products/'+p.slug+'/'}))})
for(const p of products){
 const attrs=Object.entries(p.traits)
 const desc='雷柏 '+p.name+' 的资料包括'+short(p).join('、')+'。官网目录标价 ¥'+p.price+'，以实际销售页面为准。'
 const related=stories.filter(s=>s.models.includes(p.slug))
 frame('products/'+p.slug+'/', '雷柏 '+p.name+' 参数与适用场景', desc,`<article class="single"><a href="../../#list">← 返回型号库</a><div class="eyebrow"><i></i>雷柏 / 无线办公鼠标</div><h1>${esc(p.name)}</h1><p class="lead">${esc(desc)}</p>
 <div class="actions"><a class="primary" href="${esc(p.url)}" rel="noreferrer" target="_blank">核对官网原页 ↗</a><button data-advisor>咨询 AI 导购</button></div>
 <h2>已核对的规格</h2><dl>${attrs.map(([k,v])=>'<div><dt>'+esc(labels[k])+'</dt><dd>'+esc(v)+'</dd></div>').join('')}</dl>
 <p class="hint">来源为雷柏官网在 ${esc(p.sourceDate)} 的产品资料。没有列出的属性尚未核实。</p>
 ${related.map(s=>'<a class="more" href="../../topics/'+s.slug+'/">'+esc(s.title)+' →</a>').join('')}</article>`,
 {'@type':'Product',brand:{'@type':'Brand',name:'雷柏'},name:'雷柏 '+p.name,model:p.name,category:'办公鼠标',description:desc,sameAs:p.url,additionalProperty:attrs.map(([k,value])=>({'@type':'PropertyValue',name:labels[k],value}))})
}
for(const s of stories){
 const choices=s.models.map(slug=>products.find(p=>p.slug===slug))
 frame('topics/'+s.slug+'/',s.title,s.summary,`<article class="single"><a href="../../#read">← 返回选购指南</a><div class="eyebrow"><i></i> 桌上选物 / 场景研究</div><h1>${esc(s.title)}</h1><p class="lead">${esc(s.summary)}</p><button class="primary" data-advisor>换个条件问 AI 导购 ${arrow}</button>
 <h2>逐款看取舍</h2>${choices.map(p=>{let yes=s.needs.filter(k=>p.traits[k]),no=s.needs.filter(k=>!p.traits[k]);return `<section class="case"><h3><a href="../../products/${p.slug}/">雷柏 ${esc(p.name)} →</a></h3><p>目录标价 ¥${p.price}，官网列有${esc(yes.map(k=>p.traits[k]).join('、'))}。</p><p class="hint">${no.length?'还需核对'+no.map(k=>({quiet:'按键轻音设计',wheel:'纵向飞梭滚动',large:'大手适配'}[k]||labels[k])).join('、')+'。':'手感与使用噪声需结合实际体验判断。'}</p><a target="_blank" rel="noreferrer" href="${esc(p.url)}">查看官网依据 ↗</a></section>`}).join('')}</article>`,{'@type':'Article',headline:s.title,description:s.summary,datePublished:created,citation:choices.map(p=>p.url)})
}
output('catalog.json',JSON.stringify({products,semantic,labels,version}))
output('version.json',JSON.stringify({version,created,pages:pages.length}))
output('sitemap.xml','<?xml version="1.0" encoding="UTF-8"?><urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">'+pages.map(u=>'<url><loc>'+u+'</loc><lastmod>'+created.slice(0,10)+'</lastmod></url>').join('')+'</urlset>')
output('robots.txt','User-agent: *\nAllow: /GEO/\nSitemap: '+root+'sitemap.xml\n')
output('.nojekyll','')
for(const file of ['guide.css','guide.js'])output(file,readFileSync(join(base,file),'utf8'))
