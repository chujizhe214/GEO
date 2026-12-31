import test from 'node:test'
import assert from 'node:assert/strict'
import { computeStability } from '../src/lib/algorithms.js'

function stability(...samples) {
  return computeStability(samples.map((sources, i) => ({ date: 'D' + (i + 1), sources })))
}

test('不足两个有效采样日时不生成稳定性分数', () => {
  const result = stability({}, { a: 3 }, { a: 0, b: -1 })
  assert.equal(result.score, null)
  assert.equal(result.dayTransitions, 0)
  assert.deepEqual(result.jumps, [])
})

test('同比例增加引用量不影响稳定性，空白日不当作信源流失', () => {
  const result = stability({ a: 1, b: 3 }, {}, { a: 2, b: 6 })
  assert.equal(result.score, 100)
  assert.equal(result.dayTransitions, 1)
  assert.deepEqual(result.jumps[0], {
    from: 'D1', to: 'D3', setDist: 0, weightedDist: 0, entered: [], left: []
  })
})

test('信源相同但引用占比互换时只计入份额波动', () => {
  const result = stability({ a: 1, b: 3 }, { a: 3, b: 1 })
  assert.equal(result.setVolatility, 0)
  assert.equal(result.weightedVolatility, 0.5)
  assert.equal(result.score, 50)
  assert.equal(result.anomaly, null)
})

test('稳定期后替换全部信源时标记发生跳变的日期和来源', () => {
  const result = stability({ a: 1 }, { a: 2 }, { a: 3 }, { b: 1 })
  assert.deepEqual(result.anomaly, {
    from: 'D3', to: 'D4', setDist: 1, weightedDist: 1, entered: ['b'], left: ['a']
  })
})
