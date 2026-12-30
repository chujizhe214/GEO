// Read-only visual regression against the real operator workspace in Edge.
// This checks visible solid text and controls, not images, gradients or all accessibility requirements.
const {chromium}=require("playwright"),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
(async()=>{const out=path.resolve(__dirname,process.env.GEO_CHECK_OUTPUT || '../output/知域GEO/界面重构'),url='http://127.0.0.1:8085',browser=await chromium.launch({channel:'msedge',headless:true});
try{
fs.mkdirSync(out,{recursive:true})
const context=await browser.newContext({viewport:{width:1440,height:925},locale:'zh-CN',colorScheme:'light'});
const page=await context.newPage();const $=s=>page.locator(s), sleep=ms=>page.waitForTimeout(ms),shot=async(n,fullPage=false)=>{await sleep(300);await page.screenshot({path:path.join(out,n+'.png'),fullPage})}; const errors=[];page.on('pageerror',e=>errors.push(e.message));
page.on('console',m=>{if(m.type()==='error' && /TypeError|ReferenceError|Unhandled error/.test(m.text()))errors.push(m.text().slice(0,350))})
const login=async()=>{const key=process.env.GEO_OPERATOR_PASSWORD||fs.readFileSync(path.join(__dirname,'server/src/main/resources/application.yml'),'utf8').match(/GEO_OPERATOR_PASSWORD:([^}]+)/)?.[1];await $('#login-username input').fill('operator');await $('#login-password input').fill(key).catch(()=>{throw Error('failed to fill')}); await $('.login-card md-filled-button').click();await $('.brand-picker').waitFor()};await page.goto(url+'/#/home')
const pages=['home','agent','autopilot','quick','overview','monitoring','bench','insights','strategy','rewrite','optimization','lab','tasks','writing','distribution','site','field','attribution']
const mutations=[], broken=[]
async function checkHint(trigger) {
  const hint = $('[role="tooltip"]')
  await trigger.hover()
  await hint.waitFor({timeout:2500})
  assert.equal(await hint.textContent(),await trigger.getAttribute('data-hint'))
  const {contrast,inside,ink,paper,alpha,reduced}=await hint.evaluate(el=>{
    const style=getComputedStyle(el), box=el.getBoundingClientRect()
    const channels=rgb=>rgb.match(/[\d.]+/g).map(Number)
    const ink=channels(style.color), [r,g,b,alpha=1]=channels(style.backgroundColor)
    const paper=[r,g,b], reduced=matchMedia('(prefers-reduced-transparency: reduce)').matches
    const luminance=rgb=>rgb.map(v=>v/255)
      .map(v=>v<=.04045?v/12.92:((v+.055)/1.055)**2.4)
      .reduce((sum,v,i)=>sum+v*[.2126,.7152,.0722][i],0)
    // For black ink, a black backdrop gives the lowest contrast through the white surface.
    const contrast=(luminance(paper.map(v=>v*alpha))+.05)/(luminance(ink)+.05)
    return {contrast,ink,paper,alpha,reduced,
      inside:box.left>=0 && box.top>=0 && box.right<=innerWidth && box.bottom<=innerHeight && el.scrollWidth<=el.clientWidth+1}
  })
  assert.deepEqual(ink,[0,0,0])
  assert.deepEqual(paper,[255,255,255])
  assert.ok(reduced ? alpha===1 : alpha<1,'Unexpected tooltip opacity '+alpha)
  assert.ok(inside,'Tooltip exceeded viewport')
  assert.ok(contrast>=4.5,'Low tooltip contrast '+contrast)
  await page.keyboard.press('Escape')
  await hint.waitFor({state:'hidden'})
  await page.mouse.move(0,0)
}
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
await $('.login-dialog[data-state=open]').waitFor()
assert.ok(page.url().endsWith('/#/home'))
await page.waitForFunction(()=>document.activeElement?.id==='login-username',null,{timeout:1800})
await page.keyboard.press('Escape')
await $('.login-dialog').waitFor({state:'detached'})
await page.waitForFunction(()=>document.activeElement?.matches('.enter-studio'),null,{timeout:1600})
await $('.sign-in').click()
await $('.login-dialog').waitFor()
assert.equal(await $('.login-dialog h2').textContent(),'登录知域 GEO')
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
await lens.waitFor({state:'hidden',timeout:4500})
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
assert.equal(await $('#agent-request textarea').inputValue(),task)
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
assert.equal(await $('#agent-request textarea').inputValue(),'','A home draft must not carry over on re-entry')
await $('.compose #agent-request textarea').waitFor({ state:'visible' })
await page.emulateMedia({reducedMotion:'reduce'})
assert.equal(await $('.compose .sky-art, .compose .art-object').count(),0)
assert.equal(await $('.task-options md-switch').count(),2)
await checkHint($('.preset-cards button').first())
await checkHint($('.task-switches label').first())
await checkHint($('.task-switches label').last())
const budget=await $('#task-cost').innerText()
await $('.task-help').click()
await $('.option-help').waitFor()
assert.equal(await $('.option-help dt').count(),2)
await page.keyboard.press('Escape')
await $('.option-help').waitFor({state:'hidden'})
assert.equal(await $('#task-cost').innerText(),budget,'Opening help changed a research option')
await $('.task-options md-switch').last().click()
assert.notEqual(await $('#task-cost').innerText(),budget)
await page.emulateMedia({reducedMotion:'no-preference'})
await page.goto(url+'/#/autopilot')
await $('.autopilot').waitFor()
await $('.autopilot :is(.guide-brief,.learn-start,.run-head,.ask-panel)').first().waitFor({timeout:5000})
if(await $('.autopilot .guide-brief').count())await $('.autopilot .guide-brief a').first().waitFor({state:'visible'})
if(await $('.learn-start .optical-lens').count())await checkLens('.learn-start')
console.log('PASS · studio composer, task budget, and optimization workspace')
await page.mouse.move(0,1)
assert.equal(await $('a[href*="/defense"]').count(),0)
// A URL change alone does not prove the new page mounted. Check the actual
// components after the desktop toolbar is moved and the route changes.
for (const from of ['monitoring','tasks','writing','rewrite']) {
  await page.goto(url+'/#/'+from)
  await page.waitForFunction(r=>document.querySelector('main')?.dataset.page===r,from)
  await sleep(450)
  if (from==='monitoring') await $('#page-tools .monitor-actions').waitFor({timeout:3500})
  await page.goto(url+'/#/autopilot')
  await $('.autopilot .ask-panel, .autopilot .run-head').first().waitFor({timeout:4000})
  assert.equal(await $('#page-tools > *').count(),0)
}
console.log('PASS · desktop toolbar route changes')
// Changing the active route must not rearrange the user's sidebar.
const navState=()=>$('#main-nav .nav-trigger').evaluateAll(items=>items.map(el=>el.getAttribute('aria-expanded')))
const monitoringGroup=$('#main-nav .nav-trigger').filter({hasText:'品牌监测'})
await monitoringGroup.click()
await $('#main-nav a[href*="/overview"]').waitFor({state:'hidden'})
const chosen=await navState()
assert.equal(chosen.filter(v=>v==='false').length,1)
const dockBox=await $('.dock').boundingBox()
for(const route of ['agent','writing','rewrite','autopilot']){
  await $('#main-nav a[href*="/'+route+'"]').click()
  await page.waitForFunction(r=>document.querySelector('main')?.dataset.page===r,route)
  assert.deepEqual(await navState(),chosen,'Sidebar groups changed on '+route)
  assert.deepEqual(await $('.dock').boundingBox(),dockBox,'Sidebar moved on '+route)
}
await page.setViewportSize({width:1440,height:620})
const menu=$('#main-nav')
await menu.evaluate(el=>{el.scrollTop=88})
await page.waitForFunction(()=>document.querySelector('#main-nav').scrollTop===88)
await page.goto(url+'/#/overview')
await $('main[data-page=overview]').waitFor()
await sleep(320)
assert.deepEqual(await navState(),chosen,'A direct route opened a closed group')
assert.equal(await menu.evaluate(el=>el.scrollTop),88,'Route changed sidebar scroll')
await $('.sidebar-switch').click()
await $('#main-nav > a').first().waitFor()
await sleep(300)
await $('.sidebar-switch').click()
await monitoringGroup.waitFor()
await sleep(320)
assert.deepEqual(await navState(),chosen)
assert.equal(await menu.evaluate(el=>el.scrollTop),88,'Reopening the sidebar lost its scroll position')
await page.reload()
await monitoringGroup.waitFor()
assert.deepEqual(await navState(),chosen,'Reload lost sidebar preferences')
await monitoringGroup.click()
console.log('PASS · sidebar groups, position, scroll, toggle and reload')
for(const [width,height,dark] of [[1366,850,false],[1024,768,true],[390,850,true],[320,780,false]]){
  await page.emulateMedia({colorScheme:dark?'dark':'light',reducedMotion:'reduce'})
  await page.setViewportSize({width,height})
  for(const route of pages){
    await page.goto(url+'/#/'+route)
    await page.waitForFunction(r=>document.querySelector('main')?.dataset.page===r,route,{timeout:5000})
    await page.waitForLoadState('domcontentloaded')
    await sleep(340)
    if(route==='agent') await checkHint($('.preset-cards button').first())
    if(route!=='home'){
      assert.equal(await $('main .sky-art, main .art-object').count(),0,route+' contains a retired illustration')
      assert.equal(await $('main').first().evaluate(el=>el.querySelectorAll('select, input:not(.pick-input), textarea, dialog, details, progress').length),0,route+' uses a default browser control')
    }
    const result=await page.evaluate(()=>{
      const root=document.documentElement, main=document.querySelector('main')
      const overflow=root.scrollWidth>root.clientWidth+1
      const small=new Set(),fail=new Set(),bad=new Set()
      for(const input of document.querySelectorAll('.pick-input')){
        if(!input.offsetWidth)continue
        const shell=input.closest('.work-select')
        const trigger=shell.querySelector('.pick-trigger')
        const name=input.getAttribute('aria-label') || input.id || shell.className
        if(input.clientWidth<68 || trigger.offsetWidth<44 || trigger.offsetHeight<44)small.add('picker '+name+' '+input.clientWidth+'px')
      }
      const key=e=>e.tagName+'.'+e.className.toString().trim().split(' ').slice(0,2).join('.')
      const rgb=c=>{
        const parts=c.match(/[.\d]+/g)?.map(Number)||[]
        return c.startsWith('color(srgb ') ? parts.map(v=>Math.round(v*255)) : parts
      }
      const lum=color=>color.slice(0,3).map(t=>t/255).map(v=>v<=.04045?v/12.92:Math.pow((v+.055)/1.055,2.4)).reduce((n,v,i)=>n+v*[.2126,.7152,.0722][i],0)
      for(const el of document.querySelectorAll('body *')){
        if(!(el instanceof HTMLElement)||el.offsetWidth===0||el.offsetHeight===0||el.closest('details:not([open]) > :not(summary)'))continue
        const s=getComputedStyle(el)
        if(s.visibility!=='visible')continue
        const b=el.getBoundingClientRect()
        if(overflow&&(b.x<-1||b.right>root.clientWidth+1))bad.add(key(el))
        if(root.clientWidth<=900 && el.matches('a[href], button,select,summary,input:not([type=hidden],.pick-input),textarea,.pick-anchor,md-icon-button')&&(b.width<43.8||b.height<43.8)&&!el.closest('label'))small.add(key(el))
        if(![...el.childNodes].some(node=>node.nodeType===3&&node.nodeValue.trim()))continue
        // Material draws the button surface inside the shadow root, underneath the slotted label.
        const material=el.closest('md-filled-button,md-filled-tonal-button')
        let bg=material?.shadowRoot?.querySelector('.background')||el
        // A disabled Material button uses two translucent layers, not a pair of opaque colors.
        if(material?.disabled && Number(getComputedStyle(bg).opacity)<1)continue
        while(bg && getComputedStyle(bg).backgroundColor==='rgba(0, 0, 0, 0)' &&
          getComputedStyle(bg).backgroundImage==='none')bg=bg.parentElement
        if(!bg)continue
        const surface=getComputedStyle(bg),fg=rgb(s.color)
        // Include opaque gradient stops instead of comparing against a hidden ancestor.
        const colors=surface.backgroundImage.startsWith('linear-gradient(')
          ? surface.backgroundImage.match(/rgba?\([^)]+\)/g)||[] : [surface.backgroundColor]
        for(const color of colors){
          const base=rgb(color)
          if(base.length!==3||fg.length!==3)continue
          const ends=[lum(base),lum(fg)].sort((a,b)=>a-b)
          const ratio=(ends[1]+.05)/(ends[0]+.05)
          if(ratio<4.5)fail.add(key(el)+' '+fg.join()+'/'+base.join()+' '+ratio.toFixed(2))
        }
      }
      return {overflow,bad:[...bad],fail:[...fail],small:[...small],visible:main.innerText.trim().length}
    })
    if(result.overflow||!result.visible)layouts.push([width,route,result.bad.slice(0,6)])
    if(result.fail.length)pairs[route+'-'+width]=result.fail.slice(0,5)
    if(result.small.length)undersized[route]=result.small.slice(0,10)
    if(width===1366&&['home','agent','autopilot','monitoring','overview','strategy','writing','field'].includes(route))
      await page.screenshot({path:path.join(out,'页-'+route+'.png')})
  }
  await page.goto(url+'/#/autopilot')
  await $('.autopilot .ask-panel, .autopilot .run-head').first().waitFor()
  if(await $('#auto-source').count()){
    for (const mode of ['多轮学习','多型号选型','回退检查','单题探索']) {
      await $('.optimization-modes a').filter({hasText:mode}).click()
      await $('.optimization-modes [aria-current=page]').filter({hasText:mode}).waitFor({timeout:4500})
      await sleep(300)
      assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth+1),false,mode+' overflow at '+width)
      const selector = $('.source-picker .pick-trigger')
      const size=await selector.boundingBox()
      assert.ok(size.width>=44 && size.height>=44, 'Small snapshot trigger')
      assert.ok(await $('#auto-source').evaluate(el=>el.value.length>0 && el.clientWidth>120),'Snapshot must have a readable label')
      await selector.click()
      await $('.pick-option').first().waitFor()
      await page.keyboard.press('Escape')
      await $('.pick-menu').waitFor({state:'detached'})
    }
  }
  console.log('Viewport',width,pages.length,'routes')
}
console.log(JSON.stringify({layouts,pairs,undersized,errors,mutations,broken}))

assert.deepEqual({layouts,pairs,undersized,errors,mutations,broken},{layouts:[],pairs:{},undersized:{},errors:[],mutations:[],broken:[]})
console.log('PASS ·',pages.length,'routes and optimization modes · four sizes · read only')
// Exercise the shared confirmation dialog in a separate tab. Only read requests
// may reach the local service. Intercept the billable action inside Playwright.
const probe=await context.newPage()
const attempts=[]
await probe.route('**/*', route=>{
  const req=route.request()
  if(['GET','HEAD','OPTIONS'].includes(req.method()))return route.continue()
  const path=new URL(req.url()).pathname
  attempts.push(path)
  if(path==='/api/topics' && req.method()==='POST')return route.fulfill({json:['界面回归测试样本']})
  return route.abort()
})
await probe.goto(url+'/#/monitoring')
await probe.locator('.page-actions .primary').click()
const suggest=probe.locator('.modal-body md-filled-tonal-button')
await suggest.click()
await probe.locator('.confirm-pane md-text-button').click()
await probe.locator('.confirm-pane').waitFor({state:'detached'})
assert.deepEqual(attempts,[])
await suggest.click()
await probe.locator('.confirm-pane md-filled-button').click()
await probe.waitForFunction(()=>document.querySelector('#monitor-questions')?.value.includes('界面回归测试样本'),null,{timeout:3000})
assert.deepEqual(attempts,['/api/topics'])
await probe.close()
console.log('PASS · cancel and accept nested confirmation · writes intercepted')

}finally{await browser.close()}
})().catch(e=>{console.error(e.stack);process.exitCode=1})
