import { test } from 'node:test'
import assert from 'node:assert/strict'
import { rangeStart, summarize, trend } from '../src/views/ai/model/usage.mjs'

const row = { day: '2026-12-31', provider: 'OpenAI', model: 'gpt', tokens: '105', input: 95, cached: 90, output: 10, calls: 1, cost: 0.05 }
const entries = [row, { ...row, day: '2027-01-01' }, { ...row, provider: 'legacy', cost: null }]

test('month and rolling periods handle New Year, do not add cache hits or bill legacy data', () => {
  assert.equal(rangeStart('2027-01-01', 7), '2026-12-26')
  assert.equal(summarize(entries, rangeStart('2027-01-01', 'month')).tokens, 105)
  const all = summarize(entries, '')
  assert.equal(all.tokens, 315)
  assert.equal(all.rows[0].cached, 180)
  assert.deepEqual(all.cost, { OpenAI: 0.1 })
  assert.deepEqual(trend(entries, '2027-01-01', 3).map(p => p.tokens), [0, 210, 105])
})
