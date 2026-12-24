import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import { publishReleases, releaseNotes } from '../../scripts/github-release.mjs'

const entry = (version) => ({ version, title: `标题 ${version}`, summary: '摘要', sections: [{ type: 'fix', title: '聊天', items: ['修复一', '修复二'] }] })
const changelog = { currentVersion: '1.2.0', releases: [entry('1.2.0'), entry('1.1.0'), entry('1.0.0')] }

function harness(overrides = {}) {
  const calls = []
  const warnings = []
  return { calls, warnings, ports: {
    hasRelease: () => false, tagCommit: () => '', releaseCommit: (version) => `sha-${version}`,
    create: (item) => calls.push(item), warn: (message) => warnings.push(message), ...overrides
  } }
}

test('从旧到新补齐缺失的 Release，只有当前版本标为最新，优先沿用已有标签', () => {
  const { calls, ports } = harness({
    hasRelease: (tag) => tag === 'v1.0.0', tagCommit: (tag) => (tag === 'v1.1.0' ? 'sha-tag' : '')
  })
  assert.deepEqual(publishReleases(changelog, ports), ['v1.1.0', 'v1.2.0'])
  assert.deepEqual(calls.map(({ tag, target, latest }) => [tag, target, latest]),
    [['v1.1.0', 'sha-tag', false], ['v1.2.0', 'sha-1.2.0', true]])
})

test('历史版本失败只告警，当前版本失败则报错', () => {
  const old = harness({ create: ({ tag }) => { if (tag !== 'v1.2.0') throw new Error('拒绝') } })
  assert.deepEqual(publishReleases(changelog, old.ports), ['v1.2.0'])
  assert.equal(old.warnings.length, 2)
  assert.throws(() => publishReleases(changelog, harness({ releaseCommit: () => undefined }).ports), /v1\.2\.0/)
})

test('更新日志能生成发布说明', () => {
  assert.equal(releaseNotes(entry('1.0.0')), '摘要\n\n### 修复：聊天\n\n- 修复一\n- 修复二\n')
  const real = JSON.parse(readFileSync(new URL('../../release/changelog.json', import.meta.url), 'utf8'))
  real.releases.forEach((release) => assert.doesNotMatch(releaseNotes(release), /undefined|更新：/))
})
