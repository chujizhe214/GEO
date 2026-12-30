// Read-only checks against a real generated directory: node public-guide/check.mjs <folder>
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import { resolve, join } from 'node:path'
import assert from 'node:assert/strict'
const require=createRequire(import.meta.url)
const advise=require('./guide.js')
assert(process.argv[2],'请指定真实构建产物目录')
const dir=resolve(process.argv[2])
const text=file=>readFileSync(join(dir,file),'utf8').replaceAll('\r\n','\n')
const {version,pages}=JSON.parse(text('version.json'))
const catalog=JSON.parse(text('catalog.json'))
const base='https://chujizhe214.github.io/GEO/'
assert.equal(version,catalog.version)
assert.match(version,/^[0-9a-f]{16}$/)
assert.equal(text('guide.js'),readFileSync(new URL('./guide.js',import.meta.url),'utf8').replaceAll('\r\n','\n'))
const addresses=[...text('sitemap.xml').matchAll(/<loc>([^<]+)<\/loc>/g)].map(m=>m[1])
assert.equal(new Set(addresses).size,pages)
assert.equal(pages,catalog.products.length+3)
assert.ok(addresses.includes(base))
for(const address of addresses){
  assert.ok(address.startsWith(base))
  const route=address.slice(base.length)
  assert.match(route,/^(?:(?:topics|products)\/[a-z0-9-]+\/)?$/)
  const html=text(route+'index.html')
  const m=html.match(/<script type="application\/ld\+json">(.+?)<\/script>/)
  assert.equal(JSON.parse(m[1]).url,address)
  assert.ok(html.includes('<link rel="canonical" href="'+address+'">'))
  assert.ok(html.includes('name="edition" content="'+version+'"'))
  assert.doesNotMatch(html,/localhost|127\.0\.0\.1|\/api\/|oc_sk_|sk-[a-zA-Z0-9.]{12}/)
}
assert.deepEqual(new Set(Object.keys(catalog)),new Set(['products','labels','version','semantic']))
for(const product of catalog.products){
  assert.ok(addresses.includes(base+'products/'+product.slug+'/'))
  assert.match(product.url,/^https:\/\/www\.rapoo\.cn\/zh-CN\/product\/[a-z0-9-]+$/i)
  assert.ok(text('products/'+product.slug+'/index.html').includes(product.url))
  assert.ok(Object.keys(product.traits).length>0)
}
for(const weights of Object.values(catalog.semantic)){
  assert.equal(weights.length,catalog.products.length)
  assert.ok(weights.every(n=>Number.isInteger(n)&&Math.abs(n)<=10000))
}
assert.ok(advise(['小手轻音'],catalog).choices.includes('200 元以内'))
const compact=advise(['小手轻音','预算100至200元，图书馆自习，需要蓝牙'],catalog).ranked
assert.ok(compact.length>0&&compact.every(x=>x.price>=100&&x.price<=200&&x.traits.small&&x.traits.quiet&&x.traits.bluetooth))
const office=advise(['预算200至350元，右手偏大，两台电脑切换办公，每天浏览长文档'],catalog).ranked
assert.ok(office.length>0&&office.every(x=>x.price>=200&&x.price<=350&&x.traits.large&&parseInt(x.traits.switch)>=2))
assert.match(advise(['必须支持统信 UOS，5秒切换'],catalog).ask,/暂缓推荐/)
assert.equal(advise(['预算10元以内，静音鼠标'],catalog).ranked,undefined)
assert.equal(advise(['键盘推荐'],catalog).ranked,undefined)
console.log('PASS · '+pages+' pages · '+catalog.products.length+' products · '+Object.keys(catalog.semantic).length+' semantic intents · clarification, budget, evidence and abstention')
