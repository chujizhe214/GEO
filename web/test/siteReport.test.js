import test from 'node:test'
import assert from 'node:assert/strict'
import { siteReport } from '../src/lib/siteReport.js'

const mode = 'qwen-native'
const phaseStats = (phase, values = {}) => ({
  mode, phase, usable: 1, mentions: 0, ranked: 0, rankSum: 0,
  target: 0, searchHits: 0, citations: 0, ...values
})

function report(stats, { rows = [], matched = [] } = {}) {
  return siteReport({
    id: 21, site: 'https://example.org/', stats, matched,
    log: {
      status: '测试', engines: { [mode]: '千问' }, rounds: 1,
      catalog: { shelf: 8, products: [], topics: [{ id: 1, title: '图书馆', question: '怎么选鼠标？' }] },
      decisions: [], rows
    }
  })
}

test('追踪批次单列，不能填补发布后缺失的回答', () => {
  const text = report([
    phaseStats('before'), phaseStats('after', { usable: 0 }),
    phaseStats('follow1', { mentions: 1, citations: 1, searchHits: 1 })
  ])
  assert.ok(text.includes('发布前有效 1 / 1 条，发布后有效 0 / 1 条'))
  assert.ok(text.includes('实验尚未完整配对'))
  assert.ok(text.includes('| 千问 | 发布后 | 0/0 | — | — |'))
  assert.ok(text.includes('| 千问 | 追踪 1 | 1/1 | 100% |'))
  assert.ok(!text.includes('复测有'))
})

test('检索命中与直接引用分开报告，单侧名次不进入配对均值', () => {
  const text = report([
    phaseStats('before'),
    phaseStats('after', { mentions: 1, searchHits: 1, ranked: 1, rankSum: 2 })
  ], { matched: [{ mode, pairs: 1, before: 0, after: 1, ranked: 0, previousSum: 0, currentSum: 0 }] })
  assert.ok(text.includes('1 条回答的联网来源包含本站，0 条直接引用'))
  assert.ok(text.includes('当前没有直接引用证据'))
  assert.ok(text.includes('| 千问 | 发布后 | 1/1 | 100% | 2.00 |'))
  assert.ok(text.includes('| 千问 | 1 | 0 | 1 | 0 | — | — |'))
  assert.ok(!text.includes('实验尚未完整配对'))
})

test('失败记录显示未完成，错误文本不会拆开 Markdown 表格', () => {
  const text = report([], { rows: [{
    mode, phase: 'before', round: 1, qid: 1, response: 12, valid: false,
    error: '请求超时|重试\n[详情]<备注>'
  }] })
  const row = text.split('\n').find(line => line.startsWith('| A12 |'))
  assert.ok(row.includes('| 未完成 | — | — | 请求超时 重试 ［详情］&lt;备注&gt; |'))
  assert.equal(row.split('|').length, 12)
})
