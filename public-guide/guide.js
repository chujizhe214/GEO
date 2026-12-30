// Runs entirely in the browser. The semantic matrix is rebuilt from the signed-off catalog locally.
// Free text stays in memory. Attribute filters are applied before semantic ranking.
'use strict'
function advise(messages, catalog) {
  const q=messages.join('，').toLowerCase().normalize('NFKC')
  const patterns={
    small:/小手|手小|手.{0,3}(偏小|较小|很小)|中小手/,large:/大手|手大|手.{0,3}(偏大|较大|宽|很大)/,
    quiet:/安静|轻音|静音|宿舍|自习|图书馆|别吵|低噪|噪声|不吵/,switch:/切换|两台|双电脑|多台|多设备|笔记本.{0,4}台式|跨电脑|[2-9]台/,
    side:/横向|横滚|左右滚|侧滚|宽表|表格|excel|时间线/,wheel:/快速滚|长文|长网页|飞梭|长页|滚动省力/,
    bluetooth:/蓝牙|bluetooth|不带接收器|不用接收器/,wireless:/2[.]4g|2[.]4 g/,grip:/人体工学|支撑|拇指|承托/,
    weight:/便携|出差|通勤|轻便|轻巧|重量|轻一点|随身/,vertical:/立式|垂直/,keys:/可编程|自定义按键/,
    symmetry:/对称|左手/,cable:/有线连接|有线模式/,battery:/续航|充电|电池/
  }
  let min=0,max=Infinity
  for(const s of messages) {
    let m=s.match(/(\d{2,4})\s*(?:元|块)?\s*(?:至|到|~|-|—)\s*(\d{2,4})/)
    if(m){min=+m[1];max=+m[2];continue}
    m=s.match(/(?:预算|不超|最多|低于|上限|封顶|不超过|不高于)\D{0,4}(\d{2,4})(?![a-zA-Z\d克台])/)
      ||s.match(/(?:^|[^\da-zA-Z])(\d{2,4})\s*(?:元|块|以内|以下|左右|预算)/)||s.match(/^\s*(\d{2,4})\s*$/)
    if(m){min=0;max=+m[1]}
    if(/预算不限|不限预算|不限制预算|不看预算|预算无所谓/.test(s)){min=0;max=Infinity}
  }
  const soft=new Set()
  let needs=Object.keys(patterns).filter(k=>patterns[k].test(q))
  if(needs.includes('small')&&needs.includes('large')){
    const later=messages.findLast(m=>patterns.large.test(m)!==patterns.small.test(m))
    if(!later)return {ask:'大手和小手同时出现了，这次以哪种手型为主？',choices:['小手','大手']}
    needs=needs.filter(k=>k!==(patterns.large.test(later)?'small':'large'))
  }
  for(const k of needs){
    const match=patterns[k].exec(q)
    if(/最好|希望|尽量|偏好|优先|加分/.test(q.slice(Math.max(0,match.index-4),match.index)))soft.add(k)
  }
  if(/静音(不是必须|可选|无所谓)|不(需要|用)(轻音|静音)|不在意噪音/.test(q))needs=needs.filter(k=>k!=='quiet')
  if(/不是小手|不要小手/.test(q))needs=needs.filter(k=>k!=='small')
  const all=catalog.products
  const specific=all.filter(p=>q.replace(/[\s-]/g,'').includes(p.name.replace(/\s/g,'').toLowerCase()))
    .filter(p=>!all.some(a=>a.name.startsWith(p.name)&&a.name!==p.name&&q.replace(/[\s-]/g,'').includes(a.name.replace(/\s/g,'').toLowerCase())))
  if(/键盘|显示器|耳机|手机推荐|打印机/.test(q)&&!q.includes('鼠标'))return {ask:'这里只收录了办公鼠标，暂时不能推荐其他品类。',choices:[]}
  if(!specific.length && !needs.length && max===Infinity && !/鼠标|推荐|选购|都行/.test(q))return {ask:'目前只核对雷柏办公鼠标。你更关注哪一项？',choices:['图书馆小手','双电脑办公','表格横向滚动']}
  const unsupported=[[/统信|uos|linux|国产系统|macos|苹果系统|ipad|鸿蒙|windows/i,'指定系统兼容性'],[/\d+\s*秒|毫秒|延迟/,'切换时间或延迟'],[/分贝|完全无声|绝对静音/,'实测噪声'],[/底部.*切换|物理切换/,'切换键的位置和结构'],[/不漂移|抗干扰/,'抗干扰表现'],[/半年|一年|个月|\d+\s*小时/,'指定续航时长'],[/免费试用|终身保修/,'售后服务'],[/左手/,'左手专用适配'],[/可编程侧键|侧键.{0,5}编程/,'指定侧键编程能力']].filter(([r])=>r.test(q)).map(([,t])=>t)
  if(unsupported.length&&!/只看已知参数/.test(q))return {ask:'现有官网摘录无法确认'+unsupported.join('、')+'。这些条件若必须满足，我会暂缓推荐。也可以只比较能核实的属性。',choices:['只看已知参数']}
  const devices=q.match(/([2-9两二三四五六七八九])\s*台/)
  const limit=devices?(Number(devices[1])||'零一二三四五六七八九'.indexOf(devices[1].replace('两','二'))):2
  const grams=q.match(/(?<![.\d])(\d{2,3})\s*(?:g|克)/)
  const hard=needs.filter(k=>!soft.has(k)&&(!['weight','battery','grip','wheel'].includes(k)||/必须|一定要|硬条件/.test(q)))
  if(/横向|侧滚/.test(q)&&!soft.has('side')&&!hard.includes('side'))hard.push('side')
  const eligible=all.map((p,i)=>({...p,i})).filter(p=>p.price>=min&&p.price<=max&&(!specific.length||specific.some(a=>a.slug===p.slug))
      &&hard.every(k=>p.traits[k])&&(!needs.includes('switch')||parseInt(p.traits.switch)>=limit)
      &&(!grams||Number(p.traits.weight?.match(/\d+\.?\d*/)?.[0])<=+grams[1]))
  const choices=['小手','大手','手型不限']
  if(!eligible.length)return {ask:'当前条件下，目录里没有资料足够的型号。'+(max<Infinity?'如果预算可调整，可以给出新的上限。':'可以重新选购，减少非必要条件。'),choices:max<Infinity?['预算不限']:[]}
  if(!specific.length&&eligible.length>1&&messages.length<=2&&!/直接推荐|直接比较|跳过/.test(q)){
    if(!isFinite(max)&&!/预算不限|不限预算|不看预算|预算无所谓/.test(q))return {ask:'为避免推荐超预算的型号，你的预算上限是多少？按官网目录标价筛选。',choices:['100 元以内','200 元以内','350 元以内','预算不限']}
    if(!/手型不限|小手|大手/.test(q)&&!needs.some(k=>k==='small'||k==='large')&&eligible.some(p=>p.traits.small||p.traits.large))
      return {ask:'你偏好哪种手型？这会影响候选范围。',choices}
    if(!needs.length)return {ask:'最想改善哪种使用体验？',choices:['安静自习','多设备切换','表格横向滚动','直接比较']}
  }
  const ranked=eligible.map(p=>{
    const sims=needs.map(k=>catalog.semantic[k]?.[p.i]??0)
    const semantic=sims.reduce((a,b)=>a+b,0)/Math.max(sims.length,1)/10000
    const attrs=needs.filter(k=>p.traits[k])
    const missing=needs.filter(k=>!p.traits[k]).map(k=>catalog.labels[k])
    const evidence=attrs.length?attrs.map(k=>p.traits[k]):Object.values(p.traits).slice(0,3)
    return {...p,score:attrs.length+semantic,evidence,missing}
  }).sort((a,b)=>b.score-a.score||a.price-b.price).slice(0,3)
  return {ranked,ask:(unsupported.length?'仅看已知参数。'+unsupported.join('、')+'仍未核实。\n':'')+
    (isFinite(max)?'预算上限 ¥'+max+'。':'')+'按官网记录筛出 '+eligible.length+' 款，'+(needs.length?'优先展示条件覆盖更完整、语义更接近的型号。':'以下按目录标价排列。')}
}
if(typeof module!=='undefined')module.exports=advise
if(typeof document!=='undefined')init()
function init(){
 const $=s=>document.querySelector(s), $$=s=>Array.from(document.querySelectorAll(s))
 const pre=document.body.dataset.pre, v=$('meta[name=edition]').content
 const key='compare-'+v
 const advisor=$('#advisor'),sheet=$('#sheet'),box=$('#messages'),form=$('#ask')
 const log=[], picked=new Set()
 let catalog
 const ready=fetch(pre+'catalog.json?v='+v).then(r=>r.json()).then(d=>{
   if(v!==d.version)throw Error('version')
   catalog=d
   try{JSON.parse(sessionStorage.getItem(key)||'[]').filter(s=>d.products.some(p=>p.slug===s)).slice(0,3).forEach(s=>picked.add(s))}catch{}
   paint()
 }).catch(()=>{catalog=null})
 function element(parent,tag,text,cls){
   const n=document.createElement(tag);n.textContent=text||''
   if(cls)n.className=cls
   parent.append(n);return n
 }
 function say(text,choices=[],list=[]){
   const turn=element(box,'div','','bot')
   element(turn,'label','桌上选物  /  AI 导购')
   element(turn,'p',text)
   for(const item of list){
     const block=element(turn,'div')
     element(block,'a','雷柏 '+item.name+'　¥'+item.price+' ↗').href=pre+'products/'+item.slug+'/'
     element(block,'small','官网可查　'+item.evidence.join(' · '))
     if(item.missing.length)element(block,'small','还需核对　'+item.missing.join('、'))
   }
   if(choices.length){
     const row=element(turn,'div','','row')
     for(const c of choices)element(row,'button',c).onclick=()=>{row.remove();ask(c)}
   }
   box.scrollTop=box.scrollHeight
 }
 async function ask(input=''){
   if(!advisor.open)advisor.showModal()
   const q=input.trim().slice(0,280)
   await ready
   if(!catalog)return say('目录加载失败或站点刚刚更新，请刷新后重试。')
   if(!q){if(!box.children.length)say('说说预算和使用场景，我会核对同一款产品的官网信息。',['小手轻音','双电脑切换','表格横向滚动']);return}
   log.push(q)
   element(box,'div',q,'user')
   const answer=advise(log,catalog)
   say(answer.ask,answer.choices,answer.ranked)
 }
 $('#clear-chat').onclick=()=>{log.length=0;box.replaceChildren();ask()}
 for(const node of $$('[data-close]'))node.onclick=()=>node.closest('dialog').close()
 for(const node of $$('[data-advisor],[data-say]'))node.onclick=()=>ask(node.dataset.say||'')
 for(const f of [form,$('#quick')].filter(Boolean))f.onsubmit=e=>{e.preventDefault();ask(f.elements.need.value);f.reset()}
 const rows=$$('#rows .product')
 let filter=''
 function update(){
   const value=$('#search').value.toLowerCase().replace(/\s+/g,'')
   let count=0
   const sorted=[...rows],dir=$('#sort').value
   if(dir!=='natural')sorted.sort((a,b)=>(+a.dataset.price- +b.dataset.price)*(dir==='desc'?-1:1))
   for(const node of sorted){
     const show=(!filter||node.dataset.keys.split(' ').includes(filter))&&node.dataset.slug.replace(/-/g,'').includes(value)
     node.hidden=!show
     if(show)count++
     $('#rows').append(node)
   }
   $('#count').textContent=count
   $('#empty').hidden=count!==0
 }
 if(rows.length){
   $('#search').oninput=$('#sort').onchange=update
   for(const b of $$('[data-filter]'))b.onclick=()=>{
     filter=b.dataset.filter
     for(const x of $$('[data-filter]'))x.setAttribute('aria-pressed',x===b)
     update()
   }
 }
 function paint(){
   $('#tray').hidden=!picked.size
   $('#tray span').textContent='已选 '+picked.size+' / 3'
   $('[data-show]').disabled=picked.size<2
   for(const b of $$('[data-pick]')){
     const on=picked.has(b.dataset.pick)
     b.setAttribute('aria-pressed',on)
     b.textContent=on?'✓ 已选':'＋ 对比'
     b.disabled=!on&&picked.size>=3
   }
   try{sessionStorage.setItem(key,JSON.stringify([...picked]))}catch{}
 }
 for(const b of $$('[data-pick]'))b.onclick=()=>{
   const id=b.dataset.pick
   if(picked.has(id))picked.delete(id);else if(picked.size<3)picked.add(id)
   paint()
 }
 $('[data-reset]').onclick=()=>{picked.clear();paint()}
 $('[data-show]').onclick=()=>{
   if(!catalog)return
   const c=$('#compare');c.replaceChildren()
   const table=element(c,'table')
   const selected=catalog.products.filter(p=>picked.has(p.slug))
   const row=(values,tag='td')=>{let tr=element(table,'tr');values.forEach(value=>element(tr,tag,value))}
   row(['参数',...selected.map(p=>p.name)],'th')
   row(['目录价',...selected.map(p=>'¥'+p.price)])
   for(const [k,label] of Object.entries(catalog.labels))if(selected.some(p=>p.traits[k]))row([label,...selected.map(p=>p.traits[k]||'未核实')])
   sheet.showModal()
 }
}
