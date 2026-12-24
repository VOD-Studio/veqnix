import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

test('AI 助手恢复服务端生成任务', async (t) => {
  const { server, baseUrl, browser } = await startBrowserTestServer('ai-generation')
  t.after(async () => {
    await browser.close()
    await server.close()
  })

  async function fixture(t, { loseAcknowledgement = false } = {}) {
    const context = await browser.newContext({ reducedMotion: 'reduce' })
    t.after(() => context.close())
    await context.addCookies([{ url: baseUrl, name: 'Admin-Token', value: 'ai-generation-fixture' }])
    await context.route('https://fonts.googleapis.com/**', route => route.abort())
    await context.routeWebSocket('**/ws/**', socket => socket.close())
    const user = { user: { userId: 501, emailVerified: '1' }, roles: ['admin'], permissions: ['*:*:*'] }
    const conversationId = 42
    const sessionName = '恢复测试'
    const turns = []
    const calls = { create: 0, cancel: 0, retry: 0, legacy: 0 }
    const reads = { snapshot: 0, detail: 0 }
    let acknowledgeCreate
    const created = new Promise(resolve => { acknowledgeCreate = resolve })

    function update(turn, status, content, error = '') {
      Object.assign(turn.job, { status, error, version: turn.job.version + 1 })
      turn.assistant.content = content
    }

    await context.route(/\/(?:screen-api|dev-api|prod-api)\//, async route => {
      const { pathname } = new URL(route.request().url())
      const method = route.request().method()
      const reply = data => route.fulfill({ json: { code: 200, data } })
      if (pathname === '/dev-api/system/user/getInfo') return route.fulfill({ json: { code: 200, ...user } })
      if (pathname.endsWith('/system/user/getInfo')) return reply(user)
      if (pathname.endsWith('/system/menu/getRouters')) {
        return reply([{
          name: 'Ai', path: '/ai', component: 'Layout', meta: { title: 'AI' }, children: [
            { name: 'AiChat', path: 'chat', component: 'ai/chat/index', meta: { title: 'AI 对话' } }
          ]
        }])
      }
      if (pathname.endsWith('/assistant/v1/stream')) {
        calls.legacy++
        return route.abort()
      }
      if (pathname.endsWith('/assistant/v1/sessions')) {
        return reply(turns.length ? [{ id: conversationId, sessionName }] : [])
      }
      if (pathname.endsWith(`/sessions/${conversationId}/generations`)) {
        reads.snapshot++
        return reply({
          messages: turns.flatMap(({ userMessage, assistant }) => [userMessage, assistant]),
          generations: turns.map(turn => turn.job),
          actions: []
        })
      }
      if (pathname.endsWith('/assistant/v1/generations') && method === 'POST') {
        calls.create++
        const { question, clientRequestId, attachments } = route.request().postDataJSON()
        assert.ok(clientRequestId)
        let turn = turns.find(turn => turn.job.clientRequestId === clientRequestId)
        if (!turn) {
          const userMessageId = turns.length * 2 + 1
          const messageId = userMessageId + 1
          turn = {
            job: { jobId: String(messageId), conversationId, sessionName, userMessageId, messageId,
              clientRequestId, status: 'pending', version: 0 },
            userMessage: { id: userMessageId, role: 'user', content: question,
              attachments: JSON.stringify(attachments), createTime: '2026-11-30 12:00:00' },
            assistant: { id: messageId, role: 'assistant', content: '', createTime: '2026-11-30 12:00:00' }
          }
          turns.push(turn)
        }
        if (loseAcknowledgement) {
          loseAcknowledgement = false
          await route.abort('failed')
          acknowledgeCreate(turn)
          return
        }
        acknowledgeCreate(turn)
        return reply(turn.job)
      }
      const key = pathname.match(/\/generations\/by-request\/([^/]+)$/)?.[1]
      if (key) return reply(turns.find(turn => turn.job.clientRequestId === key)?.job ?? null)
      const [, jobId, operation] = pathname.match(/\/generations\/([^/]+)(?:\/(cancel|retry))?$/) || []
      if (jobId) {
        const turn = turns.find(turn => turn.job.jobId === jobId)
        if (method === 'GET') {
          reads.detail++
          return reply(turn ? { ...turn.job, message: turn.assistant } : null)
        } else if (operation === 'cancel') {
          calls.cancel++
          update(turn, 'canceled', turn.assistant.content)
        } else if (operation === 'retry') {
          calls.retry++
          assert.equal(route.request().postDataJSON().version, turn.job.version)
          update(turn, 'pending', '')
        }
        return reply(turn?.job ?? null)
      }
      return reply([])
    })

    function openAssistant() {
      return context.newPage().then(async page => {
        await page.goto(`${baseUrl}/assistant`)
        return page
      })
    }

    return { context, conversationId, openAssistant, created, turns, calls, reads, update }
  }

  async function send(page, question) {
    await page.getByRole('textbox', { name: '输入你的问题或操作指令' }).fill(question)
    await page.getByRole('button', { name: '发送消息' }).click()
  }

  async function assertGenerating(page, partial) {
    await page.getByText(partial, { exact: true }).waitFor()
    await page.getByText('正在生成', { exact: true }).waitFor()
    await page.getByRole('button', { name: '停止生成' }).waitFor()
  }

  await t.test('增量轮询单条生成消息，完成时刷新会话快照', async (t) => {
    const run = await fixture(t)
    const page = await run.openAssistant()
    const isSnapshot = (response) => new URL(response.url()).pathname.endsWith(`/sessions/${run.conversationId}/generations`)
    const [turn] = await Promise.all([run.created, page.waitForResponse(isSnapshot), send(page, '增量轮询测试')])
    await page.getByText('等待生成', { exact: true }).waitFor()
    const snapshotCount = run.reads.snapshot
    run.update(turn, 'streaming', '仅更新当前答复')
    await assertGenerating(page, '仅更新当前答复')
    assert.ok(run.reads.detail > 0)
    assert.equal(run.reads.snapshot, snapshotCount)

    const fullResponse = page.waitForResponse(isSnapshot)
    run.update(turn, 'completed', '完整答复')
    await fullResponse
    await page.getByText('完整答复', { exact: true }).waitFor()
  })

  await t.test('切页、刷新、关闭重开及断网时继续生成，两标签读取同一个任务', async (t) => {
    const run = await fixture(t)
    const first = await run.openAssistant()
    const question = '继续完成生成回归测试'
    const partial = '生成片段甲'
    const complete = '生成片段甲和片段乙'
    await send(first, question)
    const turn = await run.created
    run.update(turn, 'streaming', partial)
    const sessionUrl = `${baseUrl}/assistant?sessionId=${run.conversationId}`
    await first.waitForURL(sessionUrl)
    await assertGenerating(first, partial)

    const second = await run.context.newPage()
    await second.goto(sessionUrl)
    await assertGenerating(second, partial)

    await first.locator('a[href="/jobs"]:visible').first().click()
    await first.waitForURL('**/jobs')
    await first.goBack()
    await assertGenerating(first, partial)
    await first.reload()
    await assertGenerating(first, partial)
    await first.close()
    const reopened = await run.openAssistant()
    await reopened.waitForURL(sessionUrl)
    await assertGenerating(reopened, partial)
    assert.deepEqual(run.calls, { create: 1, cancel: 0, retry: 0, legacy: 0 })

    await run.context.setOffline(true)
    run.update(turn, 'completed', complete)
    assert.equal(await reopened.getByText(partial, { exact: true }).isVisible(), true)
    await run.context.setOffline(false)
    for (const page of [second, reopened]) {
      await page.getByText(complete, { exact: true }).waitFor()
      await page.getByText('生成完成', { exact: true }).waitFor()
      assert.equal(await page.getByText(question, { exact: true }).count(), 1)
      assert.equal(await page.getByText(complete, { exact: true }).count(), 1)
    }
    await reopened.reload()
    await reopened.getByText(complete, { exact: true }).waitFor()

    await send(reopened, '点击停止才取消')
    await reopened.getByRole('button', { name: '停止生成' }).click()
    await reopened.getByText('已停止生成', { exact: true }).waitFor()
    await second.getByText('已停止生成', { exact: true }).waitFor()
    assert.deepEqual(run.calls, { create: 2, cancel: 1, retry: 0, legacy: 0 })
  })

  await t.test('发送回执丢失也能恢复，并在同一条失败消息上重试', async (t) => {
    const run = await fixture(t, { loseAcknowledgement: true })
    const first = await run.openAssistant()
    const question = '回执丢失后的问题只记录一次'
    await send(first, question)
    const turn = await run.created
    run.update(turn, 'streaming', '正在恢复的片段')
    await first.close()

    const reopened = await run.openAssistant()
    await assertGenerating(reopened, '正在恢复的片段')
    assert.equal(run.calls.create, 1)

    run.update(turn, 'failed', '正在恢复的片段', '服务重启，请重试')
    await reopened.getByText('服务重启，请重试', { exact: true }).waitFor()
    await reopened.getByRole('button', { name: '重试', exact: true }).click()
    await reopened.getByText('等待生成', { exact: true }).waitFor()
    run.update(turn, 'completed', '重试成功的内容')
    await reopened.getByText('重试成功的内容', { exact: true }).waitFor()
    assert.equal(await reopened.getByText(question, { exact: true }).count(), 1)
    assert.equal(await reopened.getByText('正在恢复的片段', { exact: true }).count(), 0)
    assert.equal(run.turns.length, 1)
    assert.deepEqual(run.calls, { create: 1, cancel: 0, retry: 1, legacy: 0 })
  })

  await t.test('后台恢复同一个会话，打字机只显示新增内容', async (t) => {
    const run = await fixture(t)
    const portal = await run.openAssistant()
    await send(portal, '后台和门户共用这个会话')
    const turn = await run.created
    run.update(turn, 'streaming', '后台片段甲')
    await assertGenerating(portal, '后台片段甲')

    const admin = await run.context.newPage()
    await admin.goto(`${baseUrl}/admin/ai/chat`)
    await assertGenerating(admin, '后台片段甲')
    run.update(turn, 'streaming', '后台片段甲和片段乙')
    await assertGenerating(admin, '后台片段甲和片段乙')
    await admin.reload()
    await assertGenerating(admin, '后台片段甲和片段乙')
    run.update(turn, 'completed', '后台片段甲和片段乙，已完成')
    await admin.getByText('后台片段甲和片段乙，已完成', { exact: true }).waitFor()
    assert.equal(await admin.getByText('后台和门户共用这个会话', { exact: true }).count(), 1)
    assert.deepEqual(run.calls, { create: 1, cancel: 0, retry: 0, legacy: 0 })
  })
})
