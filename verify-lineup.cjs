// Runs against the local Rapoo demo. Requires a real frozen catalogue and completed trials.
// Default submissions are duplicates or directed questions (expected HTTP 409).
// --read-only verifies existing records without any experiment submissions.
// --live [folder] spends API credits on one locked Qwen batch. It will not overwrite saved results.
const {chromium}=require('playwright')
const assert=require('node:assert/strict')
const fs=require('node:fs')
const path=require('node:path')
const root='http://127.0.0.1:8085'
const folder=path.resolve(__dirname,process.env.GEO_CHECK_OUTPUT || '../output/知域GEO/雷柏多型号选型-验收')
async function run(){
  fs.mkdirSync(folder,{recursive:true})
  const browser=await chromium.launch({channel:'msedge',headless:true})
  const page=await browser.newPage({viewport:{width:1366,height:820},locale:'zh-CN',colorScheme:'light',reducedMotion:'reduce'})
  const $=s=>page.locator(s)
  const btn=name=>page.getByRole('button',{name,exact:true}).first()
  const shot=async name=>{
    // Resizing can cross the breakpoint that moves the workspace toolbar.
    await page.evaluate(async()=>{await document.fonts.ready;await new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(()=>resolve())))})
    const overflow=await page.evaluate(()=>document.documentElement.scrollWidth-innerWidth)
    assert.ok(overflow<=1,name+' overflow '+overflow)
    await page.screenshot({path:path.join(folder,name+'.png'),fullPage:true})
  }
  const err=[]
  const readOnly=process.argv[2]==='--read-only'
  page.setDefaultTimeout(readOnly?10000:45000)
  if(readOnly)await page.route('**/api/**',route=>{
    const req=route.request()
    if(req.method()==='GET'||new URL(req.url()).pathname==='/api/session/login')return route.continue()
    err.push('Blocked write to '+new URL(req.url()).pathname)
    return route.abort()
  })
  page.on('pageerror',e=>err.push(e.message))
  page.on('response',r=>{if(r.status()>=500)err.push(r.status()+' '+new URL(r.url()).pathname)})
  try{
    await page.goto(root+'/#/autopilot?brand='+encodeURIComponent('雷柏')+'&plan=5&mode=lineup')
    await $('#login-username').waitFor()
    const cfg=fs.readFileSync(path.join(__dirname,'server/src/main/resources/application.yml'),'utf8')
    const key=process.env.GEO_OPERATOR_PASSWORD || cfg.match(/GEO_OPERATOR_PASSWORD:([^}]+)/)?.[1]
    assert.ok(key)
    assert.equal(new URL(page.url()).origin,root)
    await $('#login-username input').fill('operator')
    await $('#login-password input').fill(key).catch(()=>{throw Error('Local login unavailable')})
    await $('.login-card md-filled-button').click()
    await $('#line-question textarea:enabled').waitFor()
    assert.equal(await $('.def-context b').innerText(),'雷柏')
    const current=await $('.def-context small').innerText()
    const interactive=await $('.rg-interactive').count()>0
    if(process.argv[2]==='--decisions'){
      assert.ok(interactive)
      const read=p=>JSON.parse(fs.readFileSync(p,'utf8'))
      const files=process.argv.slice(3).flatMap(folder=>fs.readdirSync(folder)
        .filter(f=>/^trial-\d\d\.json$/.test(f)).map(f=>path.join(folder,f)))
      assert.ok(files.length)
      let seen=0,checked=0
      const shots=new Set()
      for(const file of files){
        const receipt=read(file)
        if(!receipt.id)continue
        const live=await (await page.request.get(root+'/api/strategy/agent/lineup/'+receipt.id+'?brandId=12')).json()
        for(const key of ['id','stamp','model','question','action','product','payload'])assert.equal(live[key],receipt[key],key+' #'+receipt.id)
        checked++
        const log=JSON.parse(receipt.payload)
        if(!log.decision)continue
        await page.goto(root+'/#/autopilot?brand='+encodeURIComponent('雷柏')+'&plan=5&mode=lineup&case='+receipt.id)
        const result=$('.rg-final')
        await result.getByText(log.decisionHash,{exact:false}).waitFor()
        assert.equal(await $('.rg-question').innerText(),receipt.question)
        assert.equal(await $('.rg-gate').count(),2)
        assert.equal(await $('.rg-paired article').count(),2)
        const selected=log.decision.source
        assert.equal(await $('.rg-choice h1').innerText(),selected?log.arms[selected].product:'暂缓推荐')
        assert.equal(await result.locator('details').count(),selected?1:0)
        if(selected){
          await result.locator('.fold-title').click()
          await result.locator('.rg-answer').waitFor()
          assert.ok((await result.locator('.fold-title').innerText()).includes(selected==='auto'?'追问后选型':'按首问选型'))
          await result.locator('.fold-title').click()
        }
        if(!shots.has(receipt.action)){
          shots.add(receipt.action)
          await shot('decision-'+receipt.action)
          await page.setViewportSize({width:390,height:844})
          await shot('decision-mobile-'+receipt.action)
          await page.setViewportSize({width:1366,height:820})
        }
        seen++
      }
      assert.deepEqual(err,[])
      console.log('PASS server receipts',checked,'decisions',seen,'states',[...shots].join(','))
      return
    }
    if(process.argv[2]==='--reply'){
      const study=path.resolve(process.argv[3])
      const read=name=>JSON.parse(fs.readFileSync(path.join(study,name),'utf8'))
      const step=read('browser-step.json')
      const {id,data}=step
      assert.ok(interactive&&current.includes('#'+read('sealed.json').id+' '))
      const endpoint=root+'/api/strategy/agent/lineup/'+id
      const live=await (await page.request.get(endpoint+'?brandId=12')).json()
      assert.equal(live.action,'ASK')
      assert.ok(JSON.parse(live.payload).dialogue.token===data.token)
      await $('.rg-pending').filter({hasText:'#'+id+'　'}).first().click()
      await $('#agent-clarify textarea').waitFor()
      assert.equal(await $('.rg-question').innerText(),step.question)
      assert.ok(await btn('提交回答').isDisabled())
      await shot('interview')
      await page.reload()
      await $('#agent-clarify textarea').waitFor()
      await page.setViewportSize({width:390,height:844})
      await shot('interview-mobile')
      if(!data.skip)await $('#agent-clarify textarea').fill(data.text)
      const submission=page.waitForResponse(r=>r.url()===endpoint+'/reply' && r.request().method()==='POST')
      await btn(data.skip?'跳过剩余追问':'提交回答').click()
      const res=await submission
      assert.ok(res.ok())
      assert.equal((await res.json()).id,id)
      fs.writeFileSync(path.join(study,'browser-done.json'),JSON.stringify({id,at:new Date()}),{flag:'wx'})
      await $('.exchange .user').last().waitFor()
      if(!data.skip)assert.equal(await $('.exchange .user').last().innerText(),data.text)
      assert.deepEqual(err,[])
      console.log('PASS saved interview, mobile, reload, real reply',id)
      return
    }
    if(process.argv[2]==='--live'){
      const study=path.resolve(process.argv[3])
      const read=name=>JSON.parse(fs.readFileSync(path.join(study,name),'utf8'))
      const shelf=read('sealed.json')
      assert.ok(current.includes('#'+shelf.id+' ')&&current.includes(shelf.stamp.slice(0,12)))
      const questions=read('题目锁定.json').questions
      assert.ok([4,8,12].includes(questions.length))
      const locked=[]
      for(let n=1;n<=questions.length/4;n++){
        const draw=read('draw-'+n+'.json')
        assert.equal(shelf.stamp,draw.stamp)
        locked.push(...JSON.parse(draw.response.choices[0].message.content).questions)
      }
      assert.deepEqual(questions,locked)
      for(const [i,q] of questions.entries()){
        const receipt=path.join(study,'trial-0'+(i+1)+'.json')
        if(fs.existsSync(receipt))continue
        await $('#line-question textarea:enabled').waitFor()
        await $('#line-question textarea').fill(q)
        const submitted=page.waitForResponse(r=>r.url().endsWith('/strategy/agent/lineup')&&r.request().method()==='POST')
        await $('.def-ask md-filled-button[type=submit]').click()
        const response=await submitted
        let row
        if(response.status()===409){
          row={action:'REFUSED',question:q,reason:await response.text()}
        }else{
          assert.ok(response.ok())
          const id=(await response.json()).id
          console.log('submitted',i+1,id)
          await page.waitForURL(url=>url.hash.endsWith('case='+id))
          await $('.rg-question').waitFor()
          await $('.def-live').waitFor({state:'hidden',timeout:180000})
          const detail=await page.request.get(root+'/api/strategy/agent/lineup/'+id+'?brandId='+shelf.brandId)
          assert.ok(detail.ok())
          row=await detail.json()
          assert.equal(row.question,q.trim())
          assert.equal(row.stamp,shelf.stamp)
          assert.ok(row.finishedAt)
        }
        fs.writeFileSync(receipt,JSON.stringify(row,null,2),{flag:'wx'})
        console.log('saved',i+1,row.id,row.product,row.action)
        assert.notEqual(row.action,'ERROR')
        if(row.id){
          if(row.action!=='REVIEW'){
            await $('.rg-results').waitFor()
            if(await $('.rg-answer').count())await $('.reply-body').first().waitFor()
            if(row.shelfId===shelf.id && JSON.parse(shelf.payload).research)await $('.rg-review').first().waitFor()
            await shot('live-'+row.id)
          }
          await btn('提问').click()
          await $('#line-question textarea:enabled').waitFor()
        }
      }
      assert.deepEqual(err,[])
      return
    }
    await shot('entry')
    await $('.rg-catalog .fold-title').click()
    const size=await $('.rg-catalog .rg-pills button').count()
    assert.ok(size>=2)
    await btn('MT750').click()
    assert.match(await $('.rg-catalog article').innerText(),/MT750/)
    assert.equal(new URL(await $('.rg-catalog a').getAttribute('href')).hostname,'www.rapoo.cn')
    await $('.rg-catalog .fold-title').click()
    const cross=await $('.rg-web .fold-title').count()>0
    if(cross){
      await $('.rg-web .fold-title').click()
      assert.ok(await $('.rg-web a').count()>0)
      await $('.rg-web .fold-title').click()
    }
    const history=async()=>{
      await btn('历史记录').click()
      await $('.rg-history a').first().waitFor()
      return $('.rg-history a').count()
    }
    const split=await $('.rg-method').count()>0
    const count=await history()
    if(split){
      const currentId=Number(current.match(/#(\d+)/)[1])
      const recent=$('.rg-history a').filter({hasText:/确认增益|回退|放弃选型/}).first()
      assert.ok(currentId>0)
      await recent.click()
      await $('.rg-needs').waitFor()
      await $('.rg-needs > .fold-title').click()
      assert.ok(await $('.rg-needs .rg-kind').count()>0)
      await $('.rg-paired').waitFor()
      assert.equal(await $('.rg-paired article').count(),2)
      assert.match(await $('.rg-paired').innerText(),interactive?/按首问选型/:/原多源选型/)
      assert.match(await $('.rg-paired').innerText(),interactive?/追问后选型/:/需求拆解/)
      assert.equal(await $('.rg-check button').count(),0)
      assert.equal(await $('.rg-arm').count(),2)
      const question=(await $('.rg-question').innerText())+(await $('.exchange .user').allTextContents()).join(' ')
      for(const quote of await $('.rg-needs > .fold-content > .rg-need div small:first-of-type').allTextContents()){
        assert.ok(question.includes(quote.match(/「(.+)」/)[1]))
      }
      await shot('requirements-paired')
      await btn('查看 Agent 如何选型').click()
      await $('.rg-choice').waitFor()
      const check=$('.rg-assessment').first()
      if(await check.count()){
        assert.ok(await check.locator('.rg-need').count()>0)
        assert.ok(await check.locator('.rg-need').first().isVisible())
      }
      await page.setViewportSize({width:390,height:844})
      await shot('requirements-detail-mobile')
      await page.setViewportSize({width:1366,height:820})
      await history()
      if(interactive){
        const conversation=$('.rg-history a').filter({hasText:'平时在MacBook和Windows台式机之间来回切'}).first()
        if(await conversation.count()){
          await conversation.click()
          await $('.interview').waitFor()
          await btn('查看 Agent 如何选型').click()
          await $('.interview .exchange .user').first().waitFor()
          assert.ok(await $('.interview .exchange .prompt').count()>=1)
          await $('.interview .decision .fold-title').click()
          assert.match(await $('.interview .transcript').innerText(),/用户补充/)
          await shot('dialogue-replay')
          await history()
        }
      }
      const alt=$('.rg-history a').filter({hasText:'2.4G或蓝牙都行'}).first()
      if(await alt.count()){
        await alt.click()
        await $('.rg-notes').waitFor()
        assert.match(await $('.rg-notes').innerText(),/iPad/)
        await btn('查看 Agent 如何选型').click()
        await $('.rg-kind.OR').first().waitFor()
        assert.match(await $('.rg-assessment').first().innerText(),/采用「2.4G」/)
        await shot('requirements-choice')
        await history()
      }
    }
    if(cross){
      const record=$('.rg-history a').filter({hasText:'开会时总要低头找鼠标'}).last()
      if(await record.count()){
        await record.click()
        await $('.rg-review').waitFor()
        await $('.rg-review .fold-title').click()
        assert.ok(await $('.rg-review article').count()>0)
        for(const proof of await $('.rg-review article').all()){
          const urls=await proof.locator('a').evaluateAll(xs=>xs.map(a=>new URL(a.href).hostname))
          assert.equal(new Set(urls).size,2)
        }
        await shot('multi-source')
        await btn('对比原版官网').click()
        await btn('对比完整官网').click()
        await history()
      }
    }
    const old=$('.rg-history a').filter({hasText:'MT750'}).filter({hasText:'确认增益'}).last()
    const duplicate=await old.locator('span').innerText()
    await old.click()
    await $('.rg-arm').first().waitFor()
    assert.equal(await $('.rg-arm').count(),2)
    await btn('对比新版固定型号').click()
    assert.match(await $('.rg-arm h2').first().innerText(),/新版固定型号/)
    assert.equal(await $('.rg-answer').count(),2)
    await shot('compare')
    await btn('查看 Agent 如何选型').click()
    await $('.rg-candidates article').first().waitFor()
    assert.match(await $('.rg-choice h1').innerText(),/MT750/)
    await shot('selection')
    await history()
    await $('.rg-history a').filter({hasText:'放弃选型'}).first().click()
    await $('.rg-arm').first().waitFor()
    assert.ok(await $('.rg-answer').count()<=1)
    await btn('查看 Agent 如何选型').click()
    assert.match(await $('.rg-choice h1').innerText(),/暂不推荐/)
    await btn('提问').click()
    await $('#line-question textarea:enabled').waitFor()
    assert.equal(await $('.def-context small').innerText(),current)
    if(!readOnly)for(const question of ['雷柏无线办公鼠标有哪些值得推荐？',duplicate]){
      await $('#line-question textarea').fill(question)
      const post=page.waitForResponse(r=>r.url().endsWith('/strategy/agent/lineup')&&r.request().method()==='POST')
      await $('.def-ask md-filled-button[type=submit]').click()
      assert.equal((await post).status(),409)
      await $('.def-error').waitFor()
      assert.match(await $('.def-error').innerText(),/新题/)
    }
    assert.equal(await history(),count)
    const newest=$('.rg-history a').filter({hasText:'确认增益'}).first()
    await newest.click()
    await $('.rg-arm .rg-answer').first().waitFor()
    await page.reload()
    await $('.rg-arm .rg-answer').first().waitFor()
    await page.setViewportSize({width:390,height:844})
    await shot('mobile-result')
    await btn('查看 Agent 如何选型').click()
    await shot('mobile-selection')
    await btn('提问').click()
    await $('#line-question textarea:enabled').waitFor()
    await shot('mobile-entry')
    await page.getByRole('link',{name:'多轮学习',exact:true}).click()
    await $('.learn-start').waitFor()
    await page.getByRole('link',{name:'多型号选型',exact:true}).click()
    await $('#line-question textarea:enabled').waitFor()
    assert.deepEqual(err,[])
    console.log('PASS',current,size,'products',count,'records, history, desktop/mobile, navigation',readOnly?'read-only':'2 refusals')
  }catch(e){
    await page.screenshot({path:path.join(folder,'error.png')}).catch(()=>{})
    console.error(err)
    throw e
  }finally{await browser.close()}
}
run().catch(e=>{console.error(e.message);process.exitCode=1})
