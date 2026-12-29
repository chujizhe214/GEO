// Read-only visual regression against the real operator workspace in Edge.
// This checks visible solid text and controls, not images, gradients or all accessibility requirements.
const {chromium}=require("playwright"),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
(async()=>{const out=path.resolve(__dirname,process.env.GEO_CHECK_OUTPUT || '../output/知域GEO/界面重构'),url='http://127.0.0.1:8085',browser=await chromium.launch({channel:'msedge',headless:true});
try{
fs.mkdirSync(out,{recursive:true})
const page=await browser.newPage({viewport:{width:1440,height:925},locale:'zh-CN',colorScheme:'light'});const $=s=>page.locator(s), sleep=ms=>page.waitForTimeout(ms),shot=async(n,fullPage=false)=>{await sleep(300);await page.screenshot({path:path.join(out,n+'.png'),fullPage})}; const errors=[];page.on('pageerror',e=>errors.push(e.message));
const login=async()=>{const key=process.env.GEO_OPERATOR_PASSWORD||fs.readFileSync(path.join(__dirname,'server/src/main/resources/application.yml'),'utf8').match(/GEO_OPERATOR_PASSWORD:([^}]+)/)?.[1];await $('#login-username').fill('operator');await $('#login-password').fill(key).catch(()=>{throw Error('failed to fill')}); await $('.login-card button[type=submit]').click();await $('.brand-picker').waitFor()};await page.goto(url+'/#/home')
const pages=['home','agent','autopilot','quick','overview','monitoring','bench','insights','strategy','rewrite','optimization','lab','tasks','writing','distribution','field','attribution']
const mutations=[], broken=[]
async function checkLens(container) {
  const lens = $(container+' .optical-lens canvas')
  await lens.waitFor({state:'visible', timeout:5000})
  const before = await lens.screenshot()
  await sleep(450)
  assert.ok(!before.equals(await lens.screenshot()), container+' should animate')
  assert.equal(await $(container+' .optical-lens button').count(),0)
}
await page.emulateMedia({reducedMotion:'no-preference'})
await $('.visitor-bar').waitFor()
assert.equal(await $('.brand-home .imprint').innerText(),'知域 GEO')
assert.equal(await $('.eyebrow').first().innerText(),'知域 Agent')
const logo=await $('.brand-home .imprint img').evaluate(async img=>{
  await img.decode()
  const favicon=new Image()
  favicon.src=document.querySelector('link[rel="icon"]').href
  await favicon.decode()
  return img.currentSrc
})
assert.equal(await $('.login-dialog,.summary-copy,.engine-sheet,.trial-sheet-home').count(),0)
await $('.optical-lens canvas').waitFor({state:'visible'})
await $('.enter-studio').hover()
assert.equal(await $('.lens-art .agent-loop,.lens-art button').count(),0)
await shot('访客首页')
await $('.enter-studio').click()
await $('.login-dialog[open]').waitFor()
assert.ok(page.url().endsWith('/#/home'))
assert.equal(await page.evaluate(()=>document.activeElement.id),'login-username')
await page.keyboard.press('Escape')
await $('.login-dialog').waitFor({state:'detached'})
assert.ok(await $('.enter-studio').evaluate(el=>el===document.activeElement))
await $('.sign-in').click()
assert.equal(await $('#login-title').textContent(),'登录知域 GEO')
assert.equal(await $('.login-card .imprint img').evaluate(img=>img.src),logo)
await shot('登录')
await login()
page.on('request',r=>{if(!['GET','HEAD','OPTIONS'].includes(r.method()))mutations.push(new URL(r.url()).pathname)})
page.on('response',r=>{if(r.status()>=400)broken.push(r.status()+' '+new URL(r.url()).pathname)})
const layouts=[],pairs={},undersized={}
// Compare composited frames in Edge. WebGL does not retain its drawing buffer.
const lens=$('.optical-lens canvas')
await lens.waitFor({state:'visible',timeout:5000})
await sleep(420)
const box=await lens.boundingBox()
const lensFrame=()=>page.screenshot({clip:{x:box.x+32,y:box.y+4,width:box.width-64,height:box.height-8}})
const initial=await lensFrame()
await sleep(480)
assert.ok(!initial.equals(await lensFrame()), 'Optical stack should float')
assert.equal(await $('.optical-lens button').count(),0)
// Check the actual glass highlight rather than confusing idle motion with pointer input.
const lightPosition = () => lens.evaluate(canvas => {
  const gl=canvas.getContext('webgl2'), program=gl.getParameter(gl.CURRENT_PROGRAM)
  return gl.getUniform(program,gl.getUniformLocation(program,'highlight'))[0]
})
await page.mouse.move(box.x+box.width*.25,box.y+box.height*.42)
await sleep(650)
const left=await lightPosition()
await page.mouse.move(box.x+box.width*.75,box.y+box.height*.42)
await sleep(650)
assert.ok((await lightPosition())-left>1,'The highlight should follow the pointer')
await lens.click()
const clicked=await lensFrame()
await sleep(420)
assert.ok(!clicked.equals(await lensFrame()),'A click should not pause the floating glass')
await page.mouse.move(0,1)
await page.emulateMedia({reducedMotion:'reduce'})
await $('.optical-lens img').evaluate(img=>img.decode())
assert.ok(await lens.isHidden())
assert.equal(await $('.optical-lens button').count(),0)
await page.emulateMedia({reducedMotion:'no-preference'})
await lens.waitFor({state:'visible'})
console.log('PASS · public homepage, login dialog, optical stack pointer response and static alternative')

// Exercise the scroll-in sections on the live workspace, without submitting a task.
const steps = $('.step-tabs [role=tab]')
assert.equal(await steps.count(),5)
await page.waitForFunction(()=>getComputedStyle(document.querySelector('.engine-sheet')).opacity==='0',null,{timeout:2500})
await $('.round-link').click()
await $('.step-tabs i.playing').waitFor({timeout:3500})
await $('#step-1[aria-selected=true]').waitFor({timeout:11000})
await steps.nth(1).press('ArrowRight')
await $('#step-2[aria-selected=true]').waitFor({timeout:1500})
await page.getByRole('button',{name:'继续播放步骤'}).waitFor()
await page.keyboard.press('End')
await $('#example-4').waitFor()
assert.equal(await $('.slide:visible').count(),1)
const panel = await $('.screen').boundingBox()
assert.ok(panel.height < 650,'The desktop replay should fit on one screen')
await $('.playback').click()
await $('.engine-sheet').evaluate(el=>el.scrollIntoView({block:'center',behavior:'instant'}))
await page.waitForFunction(()=>getComputedStyle(document.querySelector('.engine-sheet')).opacity==='1')
assert.equal(await $('.step-tabs i').evaluate(el=>getComputedStyle(el).animationPlayState),'paused')
await $('.faq summary').first().click()
await $('.faq details[open] p').waitFor()
await $('.end button').click()
await page.waitForFunction(()=>window.scrollY===0)
await page.emulateMedia({reducedMotion:'reduce'})
await $('.playback').waitFor({state:'detached',timeout:2500})
assert.equal(await $('.step-tabs i').evaluate(el=>getComputedStyle(el).animationName),'none')
const task = '找出竞品上榜但品牌缺席的问题，列出对应的回答。'
await $('.ask textarea').fill(task)
await $('.ask button').click()
await $('#agent-request').waitFor()
assert.equal(await $('#agent-request').inputValue(),task)
assert.ok(page.url().endsWith('/#/agent'))
await page.goto(url+'/#/home')
await $('.home-hero').waitFor()
await page.emulateMedia({reducedMotion:'no-preference'})
await lens.waitFor({state:'visible'})
console.log('PASS · home scroll, replay, keyboard navigation, FAQ and draft handoff')
await $('.enter-studio').hover()
await sleep(440)
assert.ok(await lens.isVisible())
assert.equal(await $('.lens-art .agent-loop,.lens-art button').count(),0)
await $('.open-agent').focus()
await page.keyboard.press('Tab')
assert.ok(await $('.enter-studio').evaluate(el=>el===document.activeElement))
assert.ok(await lens.isVisible())
await page.keyboard.press('Enter')
await $('#agent-request').waitFor({timeout:5000})
assert.equal(await $('#agent-request').inputValue(),'','A home draft must not carry over on re-entry')
await checkLens('.composer-heading')
await page.emulateMedia({reducedMotion:'reduce'})
await $('.composer-heading .optical-lens img').waitFor({state:'visible',timeout:5000})
await $('.composer-heading .optical-lens canvas').waitFor({state:'hidden',timeout:2000})
await page.emulateMedia({reducedMotion:'no-preference'})
await page.goto(url+'/#/autopilot')
await checkLens('.learn-start')
console.log('PASS · shared lens in studio and autopilot · reduced motion')
await page.mouse.move(0,1)
for(const [width,height,dark] of [[1366,850,false],[1024,768,true],[390,850,true],[320,780,false]]){
  await page.emulateMedia({colorScheme:dark?'dark':'light',reducedMotion:'reduce'})
  await page.setViewportSize({width,height})
  for(const route of pages){
    await page.goto(url+'/#/'+route)
    await page.waitForFunction(r=>document.querySelector('main')?.dataset.page===r,route,{timeout:5000})
    await page.waitForLoadState('domcontentloaded')
    await sleep(340)
    const result=await page.evaluate(()=>{
      const root=document.documentElement, main=document.querySelector('main')
      const overflow=root.scrollWidth>root.clientWidth+1
      const small=new Set(),fail=new Set(),bad=new Set()
      const key=e=>e.tagName+'.'+e.className.toString().trim().split(' ').slice(0,2).join('.')
      const rgb=c=>c.match(/[.\d]+/g)?.map(Number)||[]
      const lum=color=>color.slice(0,3).map(t=>t/255).map(v=>v<=.04045?v/12.92:Math.pow((v+.055)/1.055,2.4)).reduce((n,v,i)=>n+v*[.2126,.7152,.0722][i],0)
      for(const el of document.querySelectorAll('body *')){
        if(!(el instanceof HTMLElement)||el.offsetWidth===0||el.offsetHeight===0||el.closest('details:not([open]) > :not(summary)'))continue
        const s=getComputedStyle(el)
        if(s.visibility!=='visible')continue
        const b=el.getBoundingClientRect()
        if(overflow&&(b.x<-1||b.right>root.clientWidth+1))bad.add(key(el))
        if(root.clientWidth<=900 && el.matches('a[href], button,select,summary,input:not([type=hidden]),textarea')&&(b.width<43.8||b.height<43.8)&&!el.closest('label'))small.add(key(el))
        if(![...el.childNodes].some(node=>node.nodeType===3&&node.nodeValue.trim()))continue
        let bg=el
        while(bg && getComputedStyle(bg).backgroundColor==='rgba(0, 0, 0, 0)')bg=bg.parentElement
        if(!bg)continue
        const base=rgb(getComputedStyle(bg).backgroundColor),fg=rgb(s.color)
        if(base.length!==3||fg.length!==3)continue
        const ends=[lum(base),lum(fg)].sort((a,b)=>a-b)
        const ratio=(ends[1]+.05)/(ends[0]+.05)
        if(ratio<4.5)fail.add(key(el)+' '+fg.join()+'/'+base.join()+' '+ratio.toFixed(2))
      }
      return {overflow,bad:[...bad],fail:[...fail],small:[...small],visible:main.innerText.trim().length}
    })
    if(result.overflow||!result.visible)layouts.push([width,route,result.bad.slice(0,6)])
    if(result.fail.length)pairs[route+'-'+width]=result.fail.slice(0,5)
    if(result.small.length)undersized[route]=result.small.slice(0,10)
    if(width===1366&&['home','agent','autopilot','monitoring','overview','strategy','writing','field'].includes(route))
      await page.screenshot({path:path.join(out,'页-'+route+'.png')})
  }
  console.log('Viewport',width,pages.length,'routes')
}
console.log(JSON.stringify({layouts,pairs,undersized,errors,mutations,broken}))

assert.deepEqual({layouts,pairs,undersized,errors,mutations,broken},{layouts:[],pairs:{},undersized:{},errors:[],mutations:[],broken:[]})
console.log('PASS · 17 routes · four sizes · light/dark · read only')
}finally{await browser.close()}
})().catch(e=>{console.error(e.stack);process.exitCode=1})
