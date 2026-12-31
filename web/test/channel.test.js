import test from 'node:test'
import assert from 'node:assert/strict'
import { classifyDomainType } from '../src/lib/algorithms.js'

test('特定子站优先于所属门户的通用分类', () => {
  assert.equal(classifyDomainType('mp.weixin.qq.com'), '自媒体')
  assert.equal(classifyDomainType('news.qq.com'), '综合门户')
  assert.equal(classifyDomainType('zhidao.baidu.com'), '问答社区')
  assert.equal(classifyDomainType('baidu.com'), '综合门户')
})

test('根域、子域与大小写变体归入同一渠道', () => {
  for (const name of ['zhihu.com', 'WWW.ZHIHU.COM', 'zhuanlan.zhihu.com']) {
    assert.equal(classifyDomainType(name), '问答社区', name)
  }
})

test('相似拼写和缺失域名不计入已知渠道', () => {
  for (const name of ['notzhihu.com', 'zhihu.com.example.org', '', null]) {
    assert.equal(classifyDomainType(name), '其他', String(name))
  }
})
