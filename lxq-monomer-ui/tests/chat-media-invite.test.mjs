import assert from 'node:assert/strict'
import test from 'node:test'
import { canInvite, qqShareUrl, inviteUser, qqInstallResult } from '../src/screen/features/im/qqInvite.js'

test('安装查询只展示已知结果，错误和空回调不能推断是否安装', () => {
  assert.equal(qqInstallResult({ code: 0, installed: 'true' }), '已识别云门户')
  assert.equal(qqInstallResult({ code: 0, isInstalled: 0 }), '未识别到云门户')
  assert.equal(qqInstallResult({ code: -1, msg: '', message: 'Permission Denied' }), '查询权限被拒绝')
  assert.equal(qqInstallResult({ code: -1, result: false }), '查询返回错误')
  assert.equal(qqInstallResult('error'), '查询返回错误')
  for (const value of [null, undefined, { code: 0 }, 'unexpected']) {
    assert.equal(qqInstallResult(value), '返回值无法识别')
  }
})

test('邀请链接只接受单个正整数用户编号', () => {
  for (const id of ['0', '01', '-4', '9223372036854775808', ['1','2'], '1&redirect=evil', null]) {
    assert.equal(inviteUser(id), null)
  }
  assert.equal(inviteUser('9223372036854775807'), '9223372036854775807')
})

test('QQ 邀请只面向本站离线已绑定的好友，卡片字段编码一次', () => {
  const peer = { peerUserId: 2, online: false, qqBound: true }
  assert.ok(canInvite(peer))
  for (const patch of [{ online: true }, { qqBound: false }, { chatType: 'group' }, { federationId: '2@site' }]) {
    assert.equal(canInvite({ ...peer, ...patch }), false)
  }
  const card = { targetUrl: 'https://example.org/app/qq-invite?user=1', title: '小云 & 好友', summary: '聊天', appName: '云门户', imageUrl: 'https://example.org/icon.png' }
  const url = new URL(qqShareUrl(card))
  assert.equal(url.origin, 'https://connect.qq.com')
  assert.equal(url.searchParams.get('title'), card.title)
  assert.equal(url.searchParams.get('url'), card.targetUrl)
  // 网页分享页不支持定向：卡片里的 OpenID 不能进 URL。
  const targeted = new URL(qqShareUrl({ ...card, targetOpenid: 'target-openid', userOpenid: 'user-openid' }))
  assert.equal(targeted.href, url.href)
})

import { chatImageLayout } from '../src/screen/features/im/chatImageLayout.js'

test('原比例图片的最大边由方向决定，超长截图有角标', () => {
  const layout = (width, height) => chatImageLayout({ width, height })
  assert.equal(layout(1920, 1080).style['--photo-width'], '300px')
  assert.equal(layout(900, 1600).style['--photo-width'], '180px')
  assert.equal(layout(500, 500).style['--photo-width'], '240px')
  assert.equal(layout(0, 0).style['--photo-width'], '180px')
  assert.equal(layout(100, 1500).label, '长图')
  assert.equal(layout(1200, 200).label, '宽图')
})
