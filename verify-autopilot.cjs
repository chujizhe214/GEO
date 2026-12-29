// Read-only by default. --live explicitly starts paid runs with the supplied questions.
const {chromium} = require('playwright')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const {pathToFileURL} = require('node:url')
const url = 'http://127.0.0.1:8085'
const output = path.resolve(__dirname,process.env.GEO_CHECK_OUTPUT || '../output/知域GEO/自主优化')
const live = process.argv.includes('--live')
const tools = ['STRUCTURE','SEMANTIC','SOURCE','SITE','RIVAL']
const counted = row=>row.parentId && ['ACCEPT','KEEP','REVERT'].includes(row.action)
const selected = report=>report.policy?.tools || [report.draft.tool]

function checkFrozen(row,s) {
  assert.ok(row.learning && !row.parentId && !row.independent && !row.live && row.calls===0)
  assert.ok(row.finishedAt && row.roundNo>0 && s.draft && s.policy && !s.result)
  assert.ok(!s.intent && !s.analysis && !s.options)
  assert.match(row.draftHash,/^[a-f0-9]{64}$/i)
}

function checkChild(row,s,parent) {
  const frozen=JSON.parse(parent.snapshot)
  assert.ok(parent.id<row.id && parent.digest===row.digest && parent.planId===row.planId)
  assert.equal(parent.draftHash,row.draftHash)
  assert.equal(!!parent.learning,!!row.learning)
  for(const key of ['source','original','control','instruction','draft','policy']){
    assert.deepEqual(frozen[key]??null,s[key]??null,'Changed '+key+' in child #'+row.id)
  }
  assert.ok(s.intent==null && s.analysis==null && s.options==null)
  if(row.independent)assert.ok(s.similarity!=null && s.similarity<0.95)
  if(row.learning){
    assert.equal(parent.action,'FROZEN')
    assert.equal(parent.roundNo,row.roundNo)
    assert.ok(parent.question!==row.question && !parent.snapshot.includes(JSON.stringify(row.question)),
      'Blind question leaked into parent #'+parent.id)
  }
}

// Home measures the brand from raw answers using model aliases in addition to the brand name.
function checkBrand(text,mentioned,rank) {
  const normalized=text.normalize('NFKC').toLowerCase().replace(/[^\p{L}\p{N}]/gu,'')
  assert.equal(mentioned,/小米|xiaomi/.test(normalized) || /(?<![a-z0-9])[ys]u[\s-]*7(?![0-9])/i.test(text))
  assert.ok(rank===null || (mentioned && Number.isInteger(rank) && rank>0))
}

async function checkPolicy(row,report,load) {
  const p=report.policy
  assert.ok(p.reason.trim() && p.probes>0)
  assert.equal(p.samples,p.history.length)
  assert.deepEqual(p.weights.map(w=>w.tool).sort(),[...tools].sort())
  for(const w of p.weights){
    const samples=p.history.filter(h=>h.tools.includes(w.tool))
    assert.equal(w.uses,samples.length)
    const expected=0.5+samples.reduce((sum,h)=>sum+h.reward,0)/(2*(2+samples.length))
    assert.ok(Math.abs(w.weight-expected)<1e-10,'Incorrect historical weight for '+w.tool)
  }
  let previous=0
  const questions=new Set()
  for(const h of p.history){
    assert.ok(previous<h.id && h.id<row.id,'Unexpected training row for #'+row.id)
    previous=h.id
    const prior=await load(h.id)
    assert.ok(counted(prior) && prior.live && prior.independent && prior.finishedAt && prior.digest===row.digest)
    questions.add(prior.question)
    assert.equal(h.action,prior.action)
    assert.deepEqual(h.tools,selected(JSON.parse(prior.snapshot)))
    assert.ok(Number.isFinite(h.reward))
  }
  const historicalProbes=Math.min(12,questions.size)
  assert.equal(p.probes,row.learning?Math.max(1,historicalProbes):1+historicalProbes)
  for(const c of p.candidates){
    assert.ok(c.tools.length && c.tools.length<=3 && c.tools.every(t=>tools.includes(t)))
    assert.equal(new Set(c.tools).size,c.tools.length)
    assert.ok([c.score,c.feedback,c.retrieval,c.coverage].every(Number.isFinite))
  }
  if(report.draft){
    assert.deepEqual(p.candidates.find(c=>!c.blocked)?.tools,p.tools,'Unexpected selected candidate for #'+row.id)
    assert.equal(report.draft.tool,p.tools[0])
  }
}

// Derive the series from the actual measurements, including rows older than the recent history picker.
async function checkLearning(home,load) {
  assert.deepEqual(new Set(home.learning.map(g=>g.digest)),new Set(home.plans.map(p=>p.digest)))
  const seen=new Set()
  for(const {digest,readyId,rounds} of home.learning){
    const previous=new Set()
    async function checkParent(parent) {
      const frozen=JSON.parse(parent.snapshot)
      checkFrozen(parent,frozen)
      await checkPolicy(parent,frozen,load)
      const priorRounds=frozen.policy.history.filter(h=>previous.has(h.id))
      assert.equal(priorRounds.length,previous.size,'Missing prior round for #'+parent.id)
    }
    for(const round of rounds){
      const row=await load(round.id), parent=await load(round.parentId)
      assert.ok(row.learning && counted(row) && row.independent && row.live && row.digest===digest)
      assert.equal(parent.id,row.parentId)
      assert.ok(round.roundNo===previous.size+1 && round.roundNo===row.roundNo && !seen.has(row.id))
      seen.add(row.id)
      const report=JSON.parse(row.snapshot), {before,after}=report.result
      await checkParent(parent)
      previous.add(row.id)
      checkChild(row,report,parent)
      assert.equal(round.action,row.action)
      assert.equal(round.model,row.model)
      assert.equal(round.question,row.question,'Wrong question for #'+row.id)
      assert.deepEqual(round.tools,report.policy.tools)
      assert.deepEqual([round.before,round.after,round.beforeRank,round.afterRank,round.supportedBefore,round.supportedAfter],
        [before.result.vehicle,after.result.vehicle,before.result.rank,after.result.rank,before.result.supported,after.result.supported])
      checkBrand(before.answer.answer,round.brandBefore,round.brandRankBefore)
      checkBrand(after.answer.answer,round.brandAfter,round.brandRankAfter)
    }
    if(readyId){
      const ready=await load(readyId)
      assert.ok(ready.action==='FROZEN' && ready.digest===digest && ready.roundNo===previous.size+1)
      await checkParent(ready)
    }
  }
  for(const row of home.history.filter(counted)){
    assert.equal(seen.has(row.id),!!row.learning,'Learning series membership #'+row.id)
  }
  return seen.size
}

async function main() {
  const browser = await chromium.launch({channel:'msedge',headless:true})
  try {
    fs.mkdirSync(output,{recursive:true})
    const page = await browser.newPage({viewport:{width:1366,height:820},locale:'zh-CN'})
    const errors = [], changes = [], observed = new Set()
    page.on('pageerror',e=>errors.push(e.message))
    page.setDefaultTimeout(12000)
    const $ = sel=>page.locator(sel)
    const btn = name=>page.getByRole('button',{name,exact:true}).first()
    await page.goto(url+'/#/home')
    await $('.sign-in').click()
    await $('#login-username').waitFor()
    assert.equal(new URL(page.url()).origin,url)
    const cfg = fs.readFileSync(path.join(__dirname,'server/src/main/resources/application.yml'),'utf8')
    const key = process.env.GEO_OPERATOR_PASSWORD || cfg.match(/GEO_OPERATOR_PASSWORD:([^}]+)/)?.[1]
    assert.ok(key)
    await $('#login-username').fill('operator')
    await $('#login-password').fill(key).catch(()=>{throw Error('Failed to fill operator password')})
    await $('.login-card button[type=submit]').click()
    await $('.brand-picker').waitFor()
    page.on('request',req=>{
      if (!['GET','HEAD','OPTIONS'].includes(req.method())) changes.push(new URL(req.url()).pathname)
    })
    page.on('response',async res=>{
      if (/\/strategy\/agent\/\d+\?/.test(res.url()) && res.ok()) {
        const row = await res.json().catch(()=>null)
        if (row) observed.add(row.status)
      }
    })
    await $('.open-agent').click()
    await $('#auto-question').waitFor()
    await page.waitForURL('**/#/autopilot')
    const api = tail=>page.evaluate(async tail=>{
      const res=await fetch('/api/strategy/agent'+tail+'?brandId=1')
      if(!res.ok)throw Error('GET failed '+res.status)
      return res.json()
    },tail)
    const get = id=>api('/'+id)
    const snapshots = new Map()
    const load = async id=>{
      if(!snapshots.has(id))snapshots.set(id,await get(id))
      return snapshots.get(id)
    }
    const home = await api('')
    assert.ok(home.plans.length && !home.busy)
    const completed = home.history.filter(counted)
    assert.equal(await $('.validation-list button').count(),completed.length)
    assert.equal(await $('.tools>div').count(),5)
    assert.ok(await $('.execute').isDisabled())
    const fit = async (width,shot)=>{
      await page.setViewportSize({width,height:820})
      await page.waitForTimeout(150)
      assert.ok(await page.evaluate(()=>document.body.scrollWidth<=document.documentElement.clientWidth),'Overflow at '+width)
      assert.ok(await $('.auto-quote').evaluateAll(rows=>rows.every(el=>el.offsetWidth>200 && el.scrollHeight<=el.offsetHeight+1)))
      if(shot) await page.screenshot({path:path.join(output,shot+'.png'),fullPage:true})
    }
    async function checkRounds(rounds,context=page) {
      const n=rounds.length, board=context.locator('.rounds')
      assert.equal(await board.locator('.round-row').count(),n)
      if(!n)return
      assert.equal((await board.locator('.round-number').innerText()).trim(),n+' 轮独立盲测')
      const questions=await board.locator('.round-row > div > span').allTextContents()
      assert.deepEqual(questions,[...rounds].reverse().map(r=>r.question),'Incorrect round order or question')
      const rate=key=>rounds.filter(r=>r[key]).length+'/'+n
      const mrr=key=>(rounds.reduce((sum,r)=>sum+(r[key]?1/r[key]:0),0)/n).toFixed(3)
      const groups=[false,true].map(mode=>rounds.filter(r=>r.retained===mode)).filter(g=>g.length)
      const table=board.locator('.round-groups tbody tr')
      assert.equal(await table.count(),groups.length>1?groups.length:0)
      if(groups.length>1)for(const [i,items] of groups.entries()){
        const groupRate=key=>items.filter(r=>r[key]).length+'/'+items.length
        const groupMrr=key=>(items.reduce((sum,r)=>sum+(r[key]?1/r[key]:0),0)/items.length).toFixed(3)
        assert.deepEqual(await table.nth(i).locator('td').allTextContents(),[
          groupRate('brandBefore')+' → '+groupRate('brandAfter'),
          groupMrr('brandRankBefore')+' → '+groupMrr('brandRankAfter'),
          groupRate('before')+' → '+groupRate('after'),
          items.filter(r=>r.action==='ACCEPT').length+' 次'
        ])
      }
      for(const [metric,before,after,measure] of [
        ['vehicle','before','after',rate],['rank','beforeRank','afterRank',mrr],
        ['supported','supportedBefore','supportedAfter',rate],
        ['brand','brandBefore','brandAfter',rate],['brandRank','brandRankBefore','brandRankAfter',mrr]
      ]){
        const item=board.locator('[data-metric="'+metric+'"]')
        assert.equal((await item.locator('.before').innerText()).trim(),measure(before),metric+' before')
        assert.equal((await item.locator('.after').innerText()).trim(),measure(after),metric+' after')
      }
    }
    async function checkBoard(policy) {
      const board=$('.policy-board')
      await board.waitFor()
      assert.equal(await board.locator('.weight-row').count(),policy.weights.length)
      assert.equal(await board.locator('.weight-row.included').count(),policy.tools.length)
      assert.equal(await board.locator('.feedback-row').count(),policy.history.length)
      assert.equal(await board.locator('.candidate-score').count(),policy.candidates.length)
      assert.equal(await board.locator('.candidate-score.selected').count(),policy.tools.length?1:0)
      if(policy.candidates.length>3)await board.locator('.show-all').click()
      assert.equal(await board.locator('.candidate-score:visible').count(),policy.candidates.length)
      await fit(390)
      await fit(1366)
      if(policy.candidates.length>3)await board.locator('.show-all').click()
    }
    await fit(390)
    await fit(1366,'自主优化入口')
    for(const plan of home.plans){
      if(home.plans.length>1)await $('select[aria-label="选择资料"]').selectOption(String(plan.id))
      const group=home.learning.find(g=>g.digest===plan.digest)
      assert.equal(await $('.resume').count(),group?.readyId?1:0)
      assert.equal(await $('.freeze').count(),group?.readyId?0:1)
      await checkRounds(group?.rounds || [])
      if(group?.rounds.length){
        const track=$('.outcome-track button')
        assert.deepEqual(await track.locator('span').allTextContents(),group.rounds.slice(-12).map(r=>String(r.roundNo)))
        assert.deepEqual(await track.evaluateAll(nodes=>nodes.map(t=>t.className)),group.rounds.slice(-12).map(r=>r.action))
        const expand=$('.rounds details:not([open]) summary')
        if(await expand.count())await expand.first().click()
        assert.equal(await $('.rounds .round-row:visible').count(),group.rounds.length)
        await fit(390)
        await fit(1366,'学习轨迹-'+plan.id)
      }
      if(group?.readyId){
        await $('.resume').click()
        await $('.freeze-summary').waitFor()
        assert.ok((await $('.run-origin strong').innerText()).startsWith('#'+group.readyId+'　'))
        await $('.new-blind').click()
        assert.equal(await $('#auto-question').inputValue(),'')
        assert.ok(await $('.execute').isDisabled())
        assert.equal(await $('.auto-prompt .local,.freeze').count(),0)
        await btn('新问题').click()
      }
    }
    if(home.plans.length>1)await $('select[aria-label="选择资料"]').selectOption(String(home.plans[0].id))
    async function submit(q) {
      await $('#auto-question').fill(q)
      const post = page.waitForResponse(r=>r.request().method()==='POST' && r.url()===url+'/api/strategy/agent')
      await $('.execute').click()
      const res=await post
      assert.equal(res.status(),200,'POST failed, check engine configuration or question eligibility')
      const {id}=await res.json()
      await page.waitForFunction(id=>document.querySelector('.run-origin strong')?.textContent.startsWith('#'+id+'　') &&
        document.querySelector('.trial-sheet,.stop') && !document.querySelector('.activity'),id,{timeout:420000})
      const r=await get(id)
      assert.ok(r.finishedAt)
      assert.notEqual(r.action,'ERROR',r.reason)
      console.log('Live',r.id,r.action,r.model,r.calls,r.reason)
      return r
    }
    if(live){
      assert.ok(process.env.GEO_QUESTION,'Set GEO_QUESTION for --live')
      const run = await submit(process.env.GEO_QUESTION)
      assert.ok(!run.independent && run.calls<=5)
      if(process.env.GEO_BLIND_QUESTION && run.stageState==='WAITING'){
        await $('.new-blind').click()
        const child=await submit(process.env.GEO_BLIND_QUESTION)
        assert.equal(child.parentId,run.id)
        assert.equal(child.draftHash,run.draftHash)
        assert.equal((await get(run.id)).snapshot,run.snapshot,'Blind validation changed the original snapshot')
        assert.ok(child.calls<=3 && child.independent)
        console.log('Verified frozen draft',run.id,child.id)
      }
      console.log('Observed updates',Array.from(observed))
    }
    const current=live?await api(''):home
    const roundCount=await checkLearning(current,load)
    const records=current.history.filter(row=>row.action)
    assert.ok(records.length)
    const offline=await browser.newContext({offline:true})
    for(const summary of records){
      const r=await load(summary.id), s=JSON.parse(r.snapshot)
      const group=current.learning.find(g=>g.digest===r.digest)
      const rounds=r.learning && counted(r)?group.rounds.filter(t=>t.roundNo<=r.roundNo):[]
      assert.equal(s.source.digest,r.digest)
      await $('.run-picker').selectOption(String(r.id))
      await page.waitForFunction(id=>document.querySelector('.run-origin strong')?.textContent.startsWith('#'+id+'　'),r.id)
      if(r.action==='ERROR'){
        assert.ok((await $('.autopilot').innerText()).includes(r.reason))
        assert.ok(!r.stageState)
        console.log('Verified failed run preserved',r.id)
        continue
      }
      if(r.learning && !r.parentId && r.action==='HOLD'){
        assert.ok(!r.calls && !r.live && !s.draft && !s.result)
        if(s.policy)await checkPolicy(r,s,load)
        assert.equal(await $('.stop').count(),1)
        assert.equal(await $('.trial-sheet').count(),0)
        console.log('Verified',r.id,r.action)
        continue
      }
      if(r.action==='FROZEN'){
        checkFrozen(r,s)
        await checkPolicy(r,s,load)
        await $('.freeze-summary').waitFor()
        assert.equal(await $('.trial-sheet').count(),0)
        await fit(390)
        await fit(1366,'冻结草案-'+r.id)
        await $('.steps button').first().click()
        await checkBoard(s.policy)
        await fit(1366,'学习决策-'+r.id)
        await $('.steps button').nth(1).click()
        assert.equal(await $('.audit-grid>div:nth-child(2) .passage').count(),s.draft.passages.length)
        await fit(390)
        await fit(1366)
        await $('.steps button').last().click()
        await $('.freeze-summary').waitFor()
        assert.equal(await $('.new-blind').count(),group?.readyId===r.id?1:0)
        console.log('Verified',r.id,r.action,r.roundNo,s.policy.tools.join('+'),s.policy.samples,'prior samples')
        continue
      }
      if(r.parentId){
        checkChild(r,s,await load(r.parentId))
        if(s.policy){
          await $('.steps button').nth(1).click()
          await checkBoard(s.policy)
          await $('.steps button').last().click()
        }
        if(rounds.length){
          await checkRounds(rounds)
          assert.equal(await $('.round-row.current').count(),1)
          assert.equal(await $('.resume').count(),group.readyId?1:0)
          assert.equal(await $('.next-round').count(),group.readyId?0:1)
        }
      } else {
        assert.ok(!r.independent)
        if(s.policy)await checkPolicy(r,s,load)
        assert.equal(s.options.length,5)
        assert.ok(s.analysis.evidence.every(e=>/^[a-f0-9]{64}$/i.test(e.fact.sha256) && e.fact.url.startsWith('https://')))
        await $('.steps button').nth(0).click()
        await fit(390)
        await fit(1366)
        await $('.steps button').nth(1).click()
        assert.equal(await $('.option:not(.labels)').count(),5)
        if(s.policy)await checkBoard(s.policy)
        await fit(1366,'策略决策-'+r.id)
        if(s.draft) {
          const picked=await $('.option.chosen b').allTextContents()
          assert.equal(picked.length,selected(s).length)
          for(const o of s.options)assert.equal(picked.some(label=>label.includes(o.label)),selected(s).includes(o.tool))
          await $('.steps button').nth(2).click()
          assert.equal(await $('.audit-grid>div:nth-child(2) .passage').count(),s.draft.passages.length)
        }
        await $('.steps button').last().click()
      }
      if(!s.result){
        assert.ok(['HOLD','REVIEW'].includes(r.action))
        assert.equal(await $('.stop').count(),1)
        assert.equal(await $('.trial-sheet').count(),0)
        console.log('Verified',r.id,r.action)
        continue
      }
      if(!r.live)assert.equal(r.calls,0)
      if(!r.parentId && current.retired?.[r.draftHash]){
        await page.locator('.run-origin').getByText('已回退至原稿').waitFor()
        assert.equal(await $('.new-blind').count(),0)
      }
      if(r.action==='ACCEPT')assert.ok(r.independent && s.result.audit?.pass)
      if(r.action==='PENDING')assert.ok(!r.independent && s.result.audit?.pass)
      await fit(390)
      await fit(1366)
      await btn('答辩模式').click()
      await $('.presenting').waitFor()
      for (const [i,side] of [s.result.before,s.result.after].entries()){
        const col=$('.presenting .arm').nth(i)
        assert.ok((await col.innerText()).includes('第 '+side.position+' 名'))
        assert.equal(side.hits.length,s.source.k)
        assert.equal(new Set(side.hits.map(h=>h.passage.key)).size,side.hits.length)
        if(rounds.length){
          const round=rounds.at(-1), suffix=i?'After':'Before', rank=round['brandRank'+suffix]
          const label=rank?'第 '+rank+' 位':round['brand'+suffix]?'提及未列位':'未提及'
          assert.equal(await col.locator('.with-brand > div:nth-child(2) b').innerText(),label)
        }
        if (r.live) assert.equal((await col.locator('.raw-answer').textContent()).trim(),side.answer.answer.trim())
        else assert.equal(await col.locator('.output').count(),0)
      }
      await page.screenshot({path:path.join(output,'本机对照-'+r.id+'.png')})
      const [download]=await Promise.all([page.waitForEvent('download'),btn('导出实验').click()])
      const file=path.join(output,'自主优化实验-'+r.id+'.html')
      await download.saveAs(file)
      const proof=await offline.newPage()
      await proof.goto(pathToFileURL(file).href)
      const text=await proof.locator('body').innerText()
      assert.ok(text.includes(r.digest)&&text.includes(r.draftHash))
      assert.ok(s.draft.facts.every(f=>text.includes(f.excerpt)))
      if(s.policy){
        assert.ok(text.includes(s.policy.reason))
        assert.ok(s.policy.history.every(h=>text.includes('盲测 #'+h.id+'　')))
        assert.ok(s.policy.candidates.every(c=>text.includes('总分 '+c.score.toFixed(3))))
      }
      assert.equal(await proof.locator('script,iframe').count(),0)
      assert.equal(await proof.locator('.output').count(),r.live?2:0)
      await checkRounds(rounds,proof)
      await proof.close()
      await page.keyboard.press('Escape')
      console.log('Verified',r.id,r.action,selected(s).join('+'),s.result.before.position,'->',s.result.after.position)
    }
    assert.deepEqual((await api('')).learning,current.learning,'Replay changed the learning series')
    for(const r of snapshots.values()){
      if(r.action==='FROZEN')assert.equal((await get(r.id)).snapshot,r.snapshot,'Replay changed frozen snapshot #'+r.id)
    }
    if(!live)assert.deepEqual(changes,[])
    else assert.ok(changes.every(p=>p==='/api/strategy/agent'))
    assert.deepEqual(errors,[])
    console.log('PASS',records.length,'records,',roundCount,'learning rounds, responsive UI and offline reports')
  }finally{await browser.close()}
}
main().catch(e=>{
  console.error(e.stack?.match(/verify-autopilot\.cjs:\d+:\d+/)?.[0] || 'Verification failed',e.message)
  process.exitCode=1
})
