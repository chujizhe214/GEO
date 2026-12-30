// Runs against the signed-in local application on port 8085. No interception or model fixtures.
// Default: read-only history + disposable in-memory checks. --freeze prepares one local round.
// --live requires GEO_QUESTION and can spend up to three answer-model requests.
const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const path = require('node:path')
const fs = require('node:fs')
const root = 'http://127.0.0.1:8085'
const folder = path.resolve(__dirname,process.env.GEO_CHECK_OUTPUT || '../output/知域GEO/雷柏优化验收')
const live = process.argv.includes('--live')
const freeze = live || process.argv.includes('--freeze')
const save = (file,data)=>fs.writeFileSync(path.join(folder,file),JSON.stringify(data,null,2))
async function run() {
  fs.mkdirSync(folder,{recursive:true})
  const browser=await chromium.launch({channel:'msedge',headless:true})
  const page=await browser.newPage({viewport:{width:1366,height:768},locale:'zh-CN',colorScheme:'light',reducedMotion:'reduce'})
  const $=s=>page.locator(s)
  const btn=name=>page.getByRole('button',{name,exact:true}).first()
  const stage=n=>$('.run-head .steps button').nth(n-1).click()
  const library=root+'/#/autopilot?brand='+encodeURIComponent('雷柏')+'&mode=learn'
  async function selectPlan(plan){
    if((await $('#auto-source').inputValue()).includes(plan.vehicle))return
    await $('.source-picker .pick-trigger').click()
    await $('.pick-option').filter({hasText:plan.vehicle}).first().click()
    await page.waitForFunction(v=>document.getElementById('auto-source')?.value.includes(v),plan.vehicle)
  }
  async function history(id){
    await page.goto(library)
    await $('.record-panel > .fold-title').click()
    await $('button[aria-label="查看验证记录 #'+id+'"]').click()
    await $('.trial-sheet').waitFor()
  }
  const shot=async file=>{
    const overflow=await page.evaluate(()=>document.documentElement.scrollWidth-innerWidth)
    assert.ok(overflow<=1,file+' overflow '+overflow)
    await page.screenshot({path:path.join(folder,file+'.png'),fullPage:true})
  }
  const failures=[],posts=[]
  page.on('pageerror',e=>failures.push(e.message))
  page.on('response',res=>{
    if(res.status()>=500) failures.push(res.status()+' '+new URL(res.url()).pathname)
  })
  page.setDefaultTimeout(20000)
  const api=async route=>{
    const r=await page.request.get(root+'/api/'+route)
    assert.equal(r.status(),200)
    return r.json()
  }
  try {
    await page.goto(library)
    await $('#login-username').waitFor()
    const cfg=fs.readFileSync(path.join(__dirname,'server/src/main/resources/application.yml'),'utf8')
    const key=process.env.GEO_OPERATOR_PASSWORD || cfg.match(/GEO_OPERATOR_PASSWORD:([^}]+)/)?.[1]
    assert.ok(key)
    assert.equal(new URL(page.url()).origin,root)
    await $('#login-username input').fill('operator')
    await $('#login-password input').fill(key).catch(()=>{throw Error('Local login unavailable')})
    await $('.login-card md-filled-button').click()
    await $('#auto-source').waitFor()
    assert.ok((await $('.brand-picker:visible').first().innerText()).includes('雷柏'))
    const brand=(await api('bootstrap')).brands.find(b=>b.name==='雷柏')
    const query='?brandId='+brand.id
    const base='strategy/agent'
    const home=()=>api(base+query)
    const before=await home()
    const plan=before.plans.find(p=>p.vehicle==='MT760PRO')
    const mini=before.plans.find(p=>p.vehicle==='MT760 mini')
    assert.ok(plan && mini && !before.busy)
    await selectPlan(plan)
    await $('.feedback-panel > .fold-title').click()
    await $('.sample-list button').first().waitFor()
    assert.equal(await $('.sample-list button').count(),plan.observations)
    const item=id=>api(base+'/'+id+query)
    const series=before.learning.find(l=>l.digest===plan.digest)
    const accepted=series.rounds.findLast(r=>r.action==='ACCEPT')
    assert.ok(accepted)
    const acceptedRun=await item(accepted.id)
    const p=JSON.parse(acceptedRun.snapshot)
    assert.ok(acceptedRun.independent && acceptedRun.live && p.result.audit.pass)
    page.on('request',r=>{
      if(r.method()==='POST')posts.push(new URL(r.url()).pathname)
    })
    await shot('01-自主分析')
    await history(accepted.id)
    await $('.trial-sheet .targetref').first().waitFor()
    assert.ok((await $('.run-origin').innerText()).includes('#'+accepted.id))
    assert.equal(await $('.trial-sheet .output').count(),2)
    assert.equal(await $('.trial-sheet .trial-question').innerText(),accepted.question)
    await shot('04-历史盲测')
    await $('.trial-sheet .targetref').first().click()
    assert.ok(await $('.trial-sheet .fold-content .source:visible').count()>0)
    await stage(2)
    await shot('02-策略决策')
    if(p.policy.diagnosis){
      const layouts=$('.policy-board .feedback').filter({hasText:'检索方式试排'})
      await layouts.locator('.fold-title').click()
      assert.equal(await layouts.locator('.fold-content p').count(),new Set(p.policy.candidates.map(c=>c.layout)).size)
      assert.ok((await layouts.innerText()).includes(p.policy.layout))
    }
    const rejected=series.rounds.filter(r=>r.action==='REVERT')
    if(rejected.length){
      await page.goto(library)
      await $('.feedback-panel > .fold-title').click()
      await $('.rounds .fold-title').filter({hasText:'逐轮查看'}).click()
      await $('.rounds .pick-trigger').click()
      await $('.pick-option').filter({hasText:'已回退'}).click()
      await page.waitForFunction(n=>document.querySelectorAll('.round-row').length===n,rejected.length)
      await $('.round-row button').first().click()
      await $('.trial-question').filter({hasText:rejected.at(-1).question}).waitFor()
      await stage(3)
      const review=JSON.parse((await item(rejected.at(-1).id)).snapshot)
      if(review.draft.passages.some(p=>p.indexText)){
        await $('.audit-grid .fold-title').filter({hasText:'检索文本'}).first().click()
        await shot('03-联读索引')
      }
      await history(accepted.id)
      await stage(2)
      console.log('History filter, rollback review and indexed passages passed')
    }
    const more=$('.show-all')
    if(await more.count())await more.click()
    assert.equal(await $('.candidate-score:visible').count(),p.policy.candidates.length)
    await stage(3)
    await shot('03-知识优化')
    await page.emulateMedia({colorScheme:'dark'})
    await shot('03-知识优化-深色')
    await page.setViewportSize({width:390,height:844})
    for(const n of [1,2,3,4]) {
      await stage(n)
      await shot('mobile-'+n)
    }
    await page.getByRole('link',{name:'回退检查',exact:true}).click()
    await $('#auto-source').waitFor()
    for(const m of [mini,plan]) {
      await selectPlan(m)
      const resp=page.waitForResponse(r=>r.url().endsWith('/agent/safeguard') && r.request().method()==='POST')
      await $('.def-block[aria-label="回退检查"] .def-primary').click()
      const data=await (await resp).json()
      assert.equal(data.digest,m.digest)
      assert.equal(data.rolledBack,m===mini)
      if(data.rolledBack){
        assert.ok(data.originalRestored && data.before.position>data.k && data.candidate.position<=data.k)
        assert.deepEqual(data.verified,data.before)
      } else assert.deepEqual(data.verified,data.candidate)
      save('guard'+m.id+'.json',data)
      await $('.def-verdict').waitFor()
      console.log('checked',m.vehicle,data.before.position,data.candidate.position,data.verified.position)
      if(m===mini){
        await shot('mobile-5')
        await page.setViewportSize({width:1366,height:768})
        await page.emulateMedia({colorScheme:'light'})
        await shot('05-自动回退')
      }
    }
    assert.deepEqual((await home()).history,before.history)
    assert.deepEqual(posts,['/api/strategy/agent/safeguard','/api/strategy/agent/safeguard'])
    await history(accepted.id)
    await page.reload()
    await $('.trial-sheet').waitFor()
    assert.ok((await $('.run-origin').innerText()).includes('#'+accepted.id))
    assert.deepEqual(failures,[])
    console.log('History, five stages, evidence, light/dark, mobile, safeguards, reload passed')
    if(freeze) {
      await $('.run-head .resume, .run-head .next-round').first().click()
      await $('.freeze-summary').waitFor({timeout:65000})
      const prepared=(await home()).learning.find(l=>l.digest===plan.digest)
      const parent=await item(prepared.readyId)
      assert.ok(parent.action==='FROZEN' && parent.learning && parent.calls===0)
      const frozen=JSON.parse(parent.snapshot)
      assert.ok(frozen.draft && frozen.policy && !frozen.result && !frozen.intent)
      assert.ok(!before.retired[parent.draftHash])
      assert.ok(frozen.policy.samples >= series.rounds.length)
      await shot('02-本轮冻结')
      await stage(3)
      await shot('03-本轮草案')
      console.log('Locked',parent.id, parent.draftHash.slice(0,12))
      save('freeze-'+parent.id+'.json',parent)
      await $('.new-blind').click()
      const prompt=$('#auto-question textarea')
      await prompt.waitFor()
      await shot('04-现场提问')
      const submit=async q=>{
        await prompt.fill(q)
        const result=page.waitForResponse(r=>r.url().endsWith('/strategy/agent') && r.request().method()==='POST')
        await $('.auto-actions .execute').click()
        return result
      }
      for(const q of [accepted.question,'雷柏生产的无线鼠标哪个系列值得买？']){
        const r=await submit(q)
        assert.equal(r.status(),409)
        await $('.problem').waitFor()
      }
      assert.equal((await home()).history[0].id,before.learning.find(l=>l.digest===plan.digest).readyId ? before.history[0].id : parent.id)
      console.log('Duplicate and brand hints refused before cloud call')
      if(live) {
        assert.ok(process.env.GEO_QUESTION)
        const q=process.env.GEO_QUESTION
        assert.ok(!parent.snapshot.includes(q))
        const result=await submit(q)
        assert.equal(result.status(),200)
        const id=(await result.json()).id
        await $('.run-origin').filter({hasText:'#'+id}).waitFor()
        await $('.trial-sheet, .stop').first().waitFor({timeout:180000})
        const child=await item(id)
        console.log('Trial',id,child.status,child.action,child.calls,child.reason)
        save('live-'+id+'.json',child)
        const s=JSON.parse(child.snapshot)
        assert.equal(child.question,q)
        assert.equal(child.parentId,parent.id)
        assert.equal(child.draftHash,parent.draftHash)
        assert.deepEqual(s.draft,frozen.draft)
        assert.deepEqual(s.policy,frozen.policy)
        assert.ok(['ACCEPT','KEEP','REVERT'].includes(child.action) && child.status==='完成','No verified decision for '+id)
        assert.ok(child.independent && child.live && child.calls>=1 && child.calls<=3 && s.similarity<0.95)
        assert.ok(s.result.before.answer.answer && s.result.after.answer.answer)
        if(s.result.reused)assert.equal(s.result.before.answer.answer,s.result.after.answer.answer)
        if(child.action==='ACCEPT')assert.ok(s.result.audit.pass && s.result.after.result.supported)
        console.log('Positions',s.result.before.position,s.result.after.position,'evidence',s.result.after.result.supported)
        assert.equal(await $('.trial-sheet .output').count(),2)
        await shot('现场实测-'+id)
      }
    }
    assert.deepEqual(failures,[])
    if (!live) {
      await history(accepted.id)
      assert.equal(await $('.trial-sheet .trial-question').innerText(),accepted.question)
      if (freeze) {
        await page.goto(library)
        await $('.learn-start .resume').click()
        await $('.new-blind').click()
        assert.equal(await $('#auto-question textarea').inputValue(),'')
      }
    }
    console.log('PASS')
  }catch(e) {
    console.error('state',page.url(),failures,await $('.def-error').allTextContents())
    if(await $('.autopilot').count())await page.screenshot({path:path.join(folder,'check-failure.png')})
    throw e
  } finally {await browser.close()}
}
run().catch(e=>{console.error(e.message);process.exitCode=1})
