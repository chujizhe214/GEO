// Usage: node verify-defense.cjs <downloaded HTML>. Requires Playwright and Edge, no HTTP service.
const assert = require('node:assert/strict')
const { pathToFileURL } = require('node:url')
const { resolve } = require('node:path')
const { chromium } = require('playwright')

async function check(browser, file) {
  const context = await browser.newContext({ offline: true, viewport: {width:1366, height:768} })
  const page = await context.newPage()
  const errors = [], network = []
  page.on('pageerror', error => errors.push(error.message))
  page.on('request', request => { if (!request.url().startsWith('file:')) network.push(request.resourceType()) })
  page.setDefaultTimeout(4000)
  await page.goto(pathToFileURL(resolve(file)).href)
  assert.ok((await page.title()).startsWith('知域 GEO'))
  assert.equal(await page.locator('.logo').textContent(),'知域 GEO')
  assert.ok(await page.locator('.logo img').evaluate(img=>img.naturalWidth>0 && img.src===document.querySelector('link[rel="icon"]').href))
  const click = (a, v) => page.locator('[data-act="'+a+'"]' + (v == null ? '' : '[data-val="'+v+'"]')).first().click()
  const dismiss = () => page.keyboard.press('Escape')
  await click('answer')
  await page.waitForSelector('#details pre')
  await dismiss()
  await page.keyboard.press('ArrowRight')
  await click('sources')
  assert(await page.locator('#details a').count() > 0)
  await dismiss()
  await page.click('#next')
  const versions = await page.evaluate(() => localScores.map(s=>s.version))
  for (const version of versions) {
    await click('test', version)
    const result=await page.evaluate(()=>{const {pos,match}=compute(test);return {version:test,pos,match}})
    assert.equal(result.version,version)
    assert(result.match,'Stored top passages differ from recomputed ones')
    console.log(result)
    await click('local')
    assert((await page.locator('#details pre').innerText()).length>0)
    await dismiss()
  }
  await click('pick')
  console.log(await page.locator('#recommendation').innerText())
  await dismiss()
  // Simulate a verification failure in browser memory. No writes to the archived experiment.
  const refused=await page.evaluate(()=>{
    const hit=localScores[0].answer.hits[0]
    const old=hit.score
    try { hit.score+=0.1;return !compute(-1).match } finally {hit.score=old}
  })
  assert(refused)
  await click('pairs')
  await click('pair')
  await page.waitForSelector('#details pre')
  await dismiss()
  await page.keyboard.press('ArrowRight')
  const n=await page.evaluate(()=>batch.length)
  if(n){
    await click('cloud')
    assert.equal(await page.locator('#details [data-act=answer]').count(),n)
    await page.locator('#details [data-act=answer]').first().click()
    await page.waitForSelector('#details pre')
    await dismiss()
  }
  if (await page.evaluate(()=>forumActive)) {
    await click('switch')
    assert.equal(await page.evaluate(()=>forumActive),false)
    await click('switch')
    assert.equal(await page.evaluate(()=>forumActive),true)
    assert.equal(await page.evaluate(()=>batch.length),n)
  }
  await click('submission')
  assert((await page.locator('#copy-body').innerText()).includes('https://'))
  await dismiss()
  for (const [width,height] of [[1280,720],[1366,768],[1536,864],[1920,1080],[390,844]]) {
    await page.setViewportSize({width,height})
    for(let i=0;i<4;i++) {
      await click('page',i)
      const size=await page.evaluate(()=>[document.documentElement.scrollWidth,document.documentElement.scrollHeight])
      assert(size[0]<=width && (width<1000 || size[1]<=height),width+'px page '+(i+1)+' measured '+size)
    }
  }
  assert.deepEqual(errors,[])
  assert.deepEqual(network,[])
  console.log('PASS: offline navigation, source evidence, selection, rankings, original answers and responsive layout')
}

;(async()=>{
  const browser=await chromium.launch({channel:'msedge',headless:true})
  try { await check(browser,process.argv[2] || '../期末答辩.html') } finally { await browser.close() }
})().catch(e=>{ console.error(e.message);process.exitCode=1 })
