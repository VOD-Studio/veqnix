import assert from 'node:assert/strict'
import test from 'node:test'
import { checkPlan, noticePayload } from '../../scripts/site-release.mjs'

const entry = version => ({ version, title: '新玩法', summary: '先骑 & 再玩', sections: [{ title: '游戏', items: ["<骑行> '"] }] })
const old = { currentVersion: '1.0.0', releases: [entry('1.0.0')] }
const next = { currentVersion: '1.1.0', releases: [entry('1.1.0'), ...old.releases] }

test('正式发布要求新版本、最新公告和完整历史，同一提交允许重试', () => {
  const full = { mode: 'full' }
  assert.throws(() => checkPlan(old, old, full), /递增版本/)
  assert.throws(() => checkPlan({ ...next, currentVersion: '1.0.0' }, old, full), /最新/)
  assert.throws(() => checkPlan({ ...next, releases: [entry('1.1.0')] }, old, full), /不可改写/)
  assert.doesNotThrow(() => checkPlan(next, old, full))
  assert.doesNotThrow(() => checkPlan(old, old, { ...full, retry: true }))
})

test('各端正式发布必须升级并生成公告，只有显式热修复能沿用旧版本', () => {
  for (const mode of ['frontend-only', 'backend-only', 'full']) {
    assert.equal(checkPlan(next, old, { mode }), noticePayload(next.releases[0]))
    assert.throws(() => checkPlan(old, old, { mode }), /递增版本/)
    assert.throws(() => checkPlan(old, null, { mode, hotfix: true }), /热修复/)
    assert.equal(checkPlan(old, old, { mode, retry: true }), noticePayload(old.releases[0]))
    assert.throws(() => checkPlan(next, old, { mode, hotfix: true }), /热修复/)
    assert.doesNotThrow(() => checkPlan(old, old, { mode, hotfix: true }))
  }
})

test('系统公告与最新日志同源，标题限长，正文转义并以十六进制传输', () => {
  const [version, title, content] = noticePayload(next.releases[0]).trim().split('\n')
  assert.equal(version, '1.1.0')
  assert.equal(Buffer.from(title, 'hex').toString(), 'v1.1.0 新玩法')
  assert.match(content, /^[a-f0-9]+$/)
  assert.equal(Buffer.from(content, 'hex').toString(), "<p>先骑 &amp; 再玩</p><h3>游戏</h3><ul><li>&lt;骑行&gt; '</li></ul>")
  assert.throws(() => noticePayload({ ...entry('1.2.0'), title: '长'.repeat(50) }), /50/)
})
