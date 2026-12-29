// Read-only integration checks on real workspaces. Never initiate an experiment or a paid request.
const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')

async function check() {
  const browser = await chromium.launch({channel:'msedge',headless:true})
  try {
    const page = await browser.newPage({viewport:{width:1440,height:960},locale:'zh-CN',colorScheme:'dark'})
    page.setDefaultTimeout(12000)
    const issues = []
    const out = process.env.GEO_CHECK_OUTPUT
    if(out) fs.mkdirSync(out,{recursive:true})
    const url = 'http://127.0.0.1:8085/#/'
    const $ = selector => page.locator(selector)
    const capture = async (label) => {
      await page.waitForTimeout(300)
      assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),label+' overflow')
      if(out) await page.screenshot({path:path.join(out,label+'.png')})
    }
    page.on('pageerror',e=>issues.push(e.message))
    await page.goto(url+'home')
    await $('.sign-in').click()
    const key=process.env.GEO_OPERATOR_PASSWORD||fs.readFileSync(path.join(__dirname,'server/src/main/resources/application.yml'),'utf8').match(/GEO_OPERATOR_PASSWORD:([^}]+)/)?.[1]
    await $('#login-username').fill('operator')
    await $('#login-password').fill(key).catch(()=>{throw Error('Password not configured')})
    await $('.login-card button[type=submit]').click()
    await $('.brand-picker').waitFor()
    page.on('request',r=>{if(!['GET','HEAD','OPTIONS'].includes(r.method()))issues.push(r.method()+' '+new URL(r.url()).pathname)})
    page.on('response',r=>{if(r.status()>=400 && r.url().startsWith('http://127.0.0.1:8085'))issues.push(r.status()+' '+new URL(r.url()).pathname)})
    await page.goto(url+'overview')
    await $('.brand-picker').click()
    for (const brand of ['小米汽车','华为手机']) {
      const item=$('.brand-option').filter({hasText:brand})
      assert.ok(await item.locator('.brand-logo img').evaluate(async e=>{await e.decode();return e.naturalWidth>=16}))
    }
    if(out)await $('.brand-options').screenshot({path:path.join(out,'品牌图标.png')})
    await $('.brand-option').filter({hasText:'华为手机'}).click()
    await $('.brand-picker').filter({hasText:'华为手机'}).waitFor()
    await page.goto(url+'field')
    await $('.workspace-scenarios article').first().waitFor()
    assert.doesNotMatch(await $('.workspace-scenarios').innerText(),/YU7|车企/)
    await $('.workspace-scenarios article a[href*="rewrite"]').first().click()
    await $('.config .setup').waitFor()
    assert.match(await $('.config').innerText(),/华为手机/)
    assert.doesNotMatch(await $('.config').innerText(),/小米汽车|YU7|SU7/)
    assert.equal(await $('.setup button.button').isEnabled(),!(await $('.research button').filter({hasText:/停止实验/}).count()))
    await capture('手机循证改写')
    await page.goto(url+'autopilot')
    await $('.origin').filter({hasText:'华为手机'}).waitFor()
    await $('.round-number').first().waitFor()
    const select=$('select[aria-label="选择资料"]')
    if(await select.count()){
      for(const value of await select.locator('option').evaluateAll(options=>options.map(o=>o.value))){
        await select.selectOption(value)
        await $('.web-followup tbody tr').first().waitFor()
        assert.ok(await $('.web-followup .entry').count()>=2)
        assert.doesNotMatch(await $('.autopilot').innerText(),/YU7|SU7|选车|车型/)
        console.log(await $('.origin').innerText(),await $('.round-number').first().innerText())
      }
    }
    await capture('手机自主优化')
    await $('.web-followup').scrollIntoViewIfNeeded()
    await capture('手机联网复测')
    await page.evaluate(()=>window.scrollTo(0,0))
    await page.setViewportSize({width:390,height:844})
    await capture('手机窄屏')
    await page.setViewportSize({width:1440,height:960})
    await $('.brand-picker').click()
    await $('.brand-option').filter({hasText:'小米汽车'}).click()
    await $('.origin').filter({hasText:'小米汽车'}).waitFor()
    assert.doesNotMatch(await $('.origin').innerText(),/HUAWEI/i)
    assert.deepEqual(issues,[])
    console.log('PASS · brand logos, isolated workspaces, source selection, agent history and narrow layout')
  } finally { await browser.close() }
}
check().catch(e=>{console.error(e);process.exitCode=1})
