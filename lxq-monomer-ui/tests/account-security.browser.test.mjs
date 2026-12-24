import assert from 'node:assert/strict'
import test from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

async function fixture(t, initial, width) {
  const { browser, server, baseUrl } = await startBrowserTestServer('account-security')
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const context = await browser.newContext({ viewport: { width, height: 864 }, reducedMotion: 'reduce' })
  await installPortalMotionFixtures(context, { baseUrl })
  const methods = { email: '', emailVerified: false, qqAvailable: true, ...initial }
  const writes = []
  await context.route('**/screen-api/**', (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.replace('/screen-api', '')
    const success = (data = true) => route.fulfill({ json: { code: 200, data } })
    if (path === '/auth/social/methods') {
      return success({ ...methods, canUnbindQq: methods.qqBound && methods.hasPassword,
        canUnbindGoogle: methods.googleBound && methods.hasPassword,
        canRemovePassword: (methods.qqBound || methods.googleBound) && methods.hasPassword })
    }
    const action = {
      '/auth/email/code': () => ({ resendIn: 60 }),
      '/system/user/profile/email': ({ email }) => Object.assign(methods, { email, emailVerified: true }),
      '/auth/password/set': () => Object.assign(methods, { hasPassword: true }),
      '/auth/password/reset': () => true,
      '/system/user/profile/updatePwd': () => true,
      '/auth/social/qq/bind-start': () => {
        methods.qqBound = true
        return { url: baseUrl + '/me?tab=security&method=qq&qq=bound' }
      },
      '/auth/social/qq/unlink': () => { methods.qqBound = methods.qqLinked = false; return true },
      '/auth/social/google/bind-start': () => {
        methods.googleBound = true
        return { url: baseUrl + '/me?tab=security&method=google&google=bound' }
      },
      '/auth/social/google/unlink': () => { methods.googleBound = false; return true },
      '/auth/password/remove': () => Object.assign(methods, { hasPassword: false })
    }[path]
    if (!action) return route.fallback()
    const payload = request.postDataJSON()
    writes.push({ path, payload })
    return success(action(payload))
  })
  const page = await context.newPage()
  return { page, writes, open: (query = '') => page.goto(baseUrl + '/me?tab=security' + query) }
}

test('手机和网页绑定合并为一行，解绑前提示两端都会移除', async t => {
  const { page, writes, open } = await fixture(t, { hasPassword: true, qqBound: true,
    qqandroidAvailable: true, qqUnionEnabled: true, qqLinked: true }, 360)
  await open()
  await page.getByText(/网页和手机可用同一 QQ 登录/).waitFor()
  assert.equal(await page.getByRole('heading', { name: /QQ 绑定/ }).count(), 1)
  await page.getByRole('button', { name: '解绑 QQ', exact: true }).click()
  await page.getByText(/同时移除网页和手机/).waitFor()
  await page.locator('#security-editor-qq input').fill('Existing1234')
  await page.getByRole('button', { name: '确认解绑 QQ' }).click()
  await page.getByRole('button', { name: '绑定 QQ', exact: true }).waitFor()
  await page.getByText(/绑定一次，即可在网页和 App/).waitFor()
  assert.deepEqual(writes.map(w => w.path), ['/auth/social/qq/unlink'])
})

test('历史网页 QQ 引导原渠道登录，不要求用户再绑一次', async t => {
  const { page, open } = await fixture(t, { hasPassword: true, qqBound: true, qqLegacyChannel: 'web',
    qqandroidAvailable: true, qqUnionEnabled: true, qqLinked: false }, 360)
  await open()
  await page.getByText(/用 QQ 网页登录一次/).waitFor()
  assert.equal(await page.getByRole('heading', { name: /QQ 绑定/ }).count(), 1)
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true)
})

test('仅在 App 绑定的旧账号在网页只显示一个 QQ 解绑入口', async t => {
  const { page, open } = await fixture(t, { hasPassword: true, qqBound: true, qqLegacyChannel: 'android',
    qqandroidAvailable: true, qqUnionEnabled: true, qqLinked: false }, 390)
  await open('&method=qqandroid')
  await page.getByText(/用手机 QQ 登录一次/).waitFor()
  await page.getByRole('button', { name: '确认解绑 QQ' }).waitFor()
  await page.locator('[data-security-action="qq"]').click()
  assert.equal(await page.getByRole('button', { name: '绑定 QQ', exact: true }).count(), 0)
  assert.equal(await page.getByRole('button', { name: '解绑 QQ', exact: true }).count(), 1)
})

test('mobile QQ-only account can set a password only after verifying an email', { timeout: 60_000 }, async (t) => {
  const { page, writes, open } = await fixture(t, { hasPassword: false, qqBound: true }, 390)
  await open()
  const methods = page.getByRole('list', { name: '管理登录方式和邮箱' })
  await methods.waitFor()
  assert.equal(await methods.getByRole('listitem').count(), 4)
  assert.equal(await page.getByRole('button', { name: '绑定 Google', exact: true }).isDisabled(), true)
  assert.equal(await page.getByRole('button', { name: '解绑 QQ', exact: true }).isDisabled(), true)
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true)
  assert.equal(await page.getByRole('textbox', { name: '常用邮箱', exact: true }).count(), 0)

  await page.getByRole('button', { name: '设置密码', exact: true }).click()
  await page.getByText('请先绑定并验证邮箱，再设置账号密码。', { exact: true }).waitFor()
  await page.getByText(/登录账号不可修改/).waitFor()
  assert.equal(await page.getByLabel('账号密码', { exact: true }).count(), 0)
  assert.equal(await page.getByRole('button', { name: /QQ 验证/ }).count(), 0)
  assert.deepEqual(writes, [])
  await page.getByRole('button', { name: '去绑定邮箱', exact: true }).click()
  await page.getByLabel('常用邮箱', { exact: true }).fill('fixture@example.test')
  await page.getByRole('button', { name: '发送验证码' }).click()
  await page.getByText('验证码已发送，请在 5 分钟内使用。', { exact: true }).waitFor()
  await page.getByLabel('邮箱验证码', { exact: true }).fill('123456')
  const verified = page.waitForResponse('**/screen-api/system/user/profile/email')
  await page.getByRole('button', { name: '验证并绑定' }).click()
  await verified
  await page.getByRole('button', { name: '更换邮箱', exact: true }).waitFor()
  assert.equal(await page.getByRole('button', { name: '解绑邮箱' }).count(), 0)
  await page.getByLabel('账号密码', { exact: true }).fill('Example1234')
  await page.getByLabel('确认密码', { exact: true }).fill('Example5678')
  await page.getByRole('button', { name: '设置密码', exact: true }).click()
  await page.getByRole('alert').filter({ hasText: '两次输入的密码不一致' }).waitFor()
  assert.equal(writes.length, 2)

  await page.getByLabel('确认密码', { exact: true }).fill('Example1234')
  assert.equal(await page.getByLabel('邮箱验证码', { exact: true }).count(), 0)
  await page.getByRole('button', { name: '设置密码', exact: true }).click()
  await page.getByText('已设置 · 可使用密码登录', { exact: true }).waitFor()
  assert.equal(await page.getByRole('button', { name: '解绑 QQ', exact: true }).isEnabled(), true)
  assert.deepEqual(writes, [
    { path: '/auth/email/code', payload: { email: 'fixture@example.test', scene: 'CHANGE_EMAIL' } },
    { path: '/system/user/profile/email', payload: { email: 'fixture@example.test', emailCode: '123456' } },
    { path: '/auth/password/set', payload: { password: 'Example1234', confirmPassword: 'Example1234' } }
  ])
})

test('existing users can change a password with the old password and use email recovery', { timeout: 60_000 }, async (t) => {
  const { page, writes, open } = await fixture(t, { hasPassword: true, qqBound: true, email: 'motion@example.test',
    emailVerified: true }, 1440)
  await open()
  await page.getByRole('button', { name: '修改密码', exact: true }).click()
  const recovery = page.getByRole('link', { name: '忘记密码？', exact: true })
  await recovery.click()
  await page.waitForURL('**/forgot-password')
  assert.equal(await page.getByLabel(/绑定邮箱/).inputValue(), 'motion@example.test')
  await page.getByRole('link', { name: '返回账户安全', exact: true }).click()

  await page.getByRole('button', { name: '修改密码', exact: true }).click()
  await page.getByLabel('旧密码', { exact: true }).fill('Existing1234')
  await page.getByLabel('新密码', { exact: true }).fill('Updated1234')
  await page.getByLabel('确认新密码', { exact: true }).fill('Updated1234')
  assert.equal(await page.getByLabel('邮箱验证码', { exact: true }).count(), 0)
  await page.getByRole('button', { name: '保存新密码', exact: true }).click()
  await page.getByText('密码已更新，请重新登录。', { exact: true }).waitFor()
  assert.deepEqual(writes, [
    { path: '/system/user/profile/updatePwd',
      payload: { oldPassword: 'Existing1234', newPassword: 'Updated1234', confirmPassword: 'Updated1234' } }
  ])
})

test('resetting the signed-in account by email returns to login', { timeout: 60_000 }, async (t) => {
  const { page, writes, open } = await fixture(t, { hasPassword: true, qqBound: false, email: 'motion@example.test',
    emailVerified: true }, 390)
  await open('&method=password')
  await page.getByRole('link', { name: '忘记密码？', exact: true }).click()
  await page.getByLabel(/邮箱验证码/).fill('123456')
  await page.getByLabel(/^新密码/).fill('Recovered1234')
  await page.getByLabel(/确认新密码/).fill('Recovered1234')
  await page.getByRole('button', { name: '重置密码', exact: true }).click()
  await page.getByText('密码已重置，请使用新密码登录。', { exact: true }).waitFor()
  assert.deepEqual(writes, [
    { path: '/auth/password/reset',
      payload: { email: 'motion@example.test', code: '123456', password: 'Recovered1234', confirmPassword: 'Recovered1234' } }
  ])
})

test('existing password user can connect and disconnect QQ on desktop', { timeout: 60_000 }, async (t) => {
  const { page, writes, open } = await fixture(t, { hasPassword: true, qqBound: false, email: 'legacy@example.test',
    emailVerified: true }, 1440)
  await open()
  await page.getByRole('button', { name: '绑定 QQ', exact: true }).click()
  await page.getByLabel('当前密码', { exact: true }).fill('Existing1234')
  await page.getByRole('button', { name: '前往 QQ 授权' }).click()
  await page.getByText('QQ 已绑定，下次可以使用 QQ 登录。', { exact: true }).waitFor()
  await page.getByRole('button', { name: '解绑 QQ', exact: true }).click()
  await page.getByLabel('当前密码', { exact: true }).fill('Existing1234')
  await page.getByRole('button', { name: '确认解绑 QQ' }).click()
  await page.getByRole('button', { name: '绑定 QQ', exact: true }).waitFor()
  assert.deepEqual(writes, [
    { path: '/auth/social/qq/bind-start', payload: { password: 'Existing1234' } },
    { path: '/auth/social/qq/unlink', payload: { password: 'Existing1234' } }
  ])
})

test('mobile Google binding handles callbacks and can replace a password', { timeout: 60_000 }, async (t) => {
  const { page, writes, open } = await fixture(t, { hasPassword: true, googleAvailable: true }, 390)
  await open('&method=google&google=conflict')
  await page.getByText(/这个 Google 账户已绑定到其他账号/).waitFor()
  await page.waitForURL(url => !url.searchParams.has('google') && !url.searchParams.has('method'))
  await open('&method=google')
  await page.getByLabel('当前密码', { exact: true }).fill('Existing1234')
  await page.getByRole('button', { name: '前往 Google 授权' }).click()
  await page.getByText('Google 已绑定，下次可以使用 Google 登录。', { exact: true }).waitFor()
  await page.getByRole('button', { name: '修改密码', exact: true }).click()
  await page.getByRole('button', { name: '移除密码登录' }).waitFor()
  await page.getByRole('button', { name: '解绑 Google', exact: true }).click()
  await page.getByLabel('当前密码', { exact: true }).fill('Existing1234')
  await page.getByRole('button', { name: '确认解绑 Google' }).click()
  await page.getByRole('button', { name: '绑定 Google', exact: true }).waitFor()
  assert.deepEqual(writes.map(item => item.path), ['/auth/social/google/bind-start', '/auth/social/google/unlink'])
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true)
})

test('a disabled Google client does not advertise a stored binding as usable', { timeout: 60_000 }, async (t) => {
  const { page, open } = await fixture(t, { hasPassword: true, googleAvailable: false, googleBound: true }, 390)
  await open('&method=google')
  await page.getByText('已绑定 · Google 登录暂未开放', { exact: true }).waitFor()
  assert.equal(await page.getByRole('button', { name: '解绑 Google', exact: true }).isDisabled(), true)
  assert.equal(await page.locator('#security-editor-google').count(), 0)
})

test('可以在登录设备里让丢失的手机退出登录', { timeout: 60_000 }, async (t) => {
  const { page, open } = await fixture(t, { hasPassword: true }, 390)
  const at = new Date(2026, 11, 24, 9, 30).getTime()
  let devices = [
    { id: 'a1', current: true, app: false, deviceName: 'Chrome · Windows', ip: '203.0.113.8', signInTime: at },
    { id: 'b2', current: false, app: true, deviceName: '小米 15', ip: '203.0.113.9', signInTime: at },
    { id: 'c3', current: false, app: false, deviceName: 'Safari · iPhone', ip: null, signInTime: at }
  ]
  const removals = []
  await page.route('**/screen-api/auth/sessions**', (route) => {
    const request = route.request()
    if (request.method() === 'GET') return route.fulfill({ json: { code: 200, data: devices } })
    const id = new URL(request.url()).pathname.split('/sessions')[1].slice(1)
    removals.push(id)
    if (removals.length === 1) return route.fulfill({ json: { code: 500, msg: '暂时无法退出' } })
    devices = devices.filter((device) => device.current || (id && device.id !== id))
    return route.fulfill({ json: { code: 200, data: null } })
  })
  await open()
  const list = page.getByRole('list', { name: '已登录的设备' })
  const row = (name) => list.getByRole('listitem').filter({ hasText: name })
  await row('小米 15').getByText('2026/12/24 09:30 登录 · 203.0.113.9').waitFor()
  assert.equal(await row('Chrome · Windows').getByText('当前设备').count(), 1)
  assert.equal(await row('Chrome · Windows').getByRole('button').count(), 0)
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true)

  const signOut = page.getByRole('button', { name: '让 小米 15 退出登录', exact: true })
  await signOut.click()
  await page.getByText('暂时无法退出').first().waitFor()
  await signOut.click()
  await row('小米 15').waitFor({ state: 'detached' })
  assert.equal(await list.getByRole('listitem').count(), 2)
  await page.getByRole('button', { name: '退出其他设备', exact: true }).click()
  await row('Safari · iPhone').waitFor({ state: 'detached' })
  assert.equal(await page.getByRole('button', { name: '退出其他设备', exact: true }).count(), 0)
  assert.deepEqual(removals, ['b2', 'b2', ''])
})
