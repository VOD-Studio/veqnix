import assert from 'node:assert/strict'
import { test } from 'node:test'
import { attachActionsToMessages } from '../src/shared/ai/agentHistory.js'
import { applyHelperAction, syncHelperAction } from '../src/screen/veqnix/pages/helperActions.js'

function preview(status = 'PENDING') {
  return {
    sessionId: 8,
    actionToken: 'profile',
    domain: 'PROFILE',
    status,
    changes: [{ field: 'nickName', label: '昵称', oldValue: '小张', newValue: '小林' }]
  }
}

test('history resolves server IDs and generation tokens without assigning an unrelated reply', () => {
  const messages = [
    { id: 1, role: 'user' },
    { id: 2, role: 'assistant', actionToken: 'profile' },
    { id: 3, role: 'assistant' },
    { id: 4, role: 'assistant' }
  ]
  const unbound = { actionToken: 'legacy', status: 'EXPIRED' }
  const wrong = { actionToken: 'missing', messageId: 99, status: 'FAILED' }
  const user = { actionToken: 'user', messageId: 1, status: 'EXECUTED' }
  const byId = { actionToken: 'post', messageId: '3', status: 'CANCELLED' }
  const byJob = preview()
  attachActionsToMessages(messages, [unbound, wrong, user, byId, byJob], { allowTimeMatch: false })

  assert.equal(messages[0].action, undefined)
  assert.equal(messages[1].action, byJob)
  assert.equal(messages[2].action, byId)
  assert.equal(messages[3].action, undefined)
  assert.deepEqual(messages.slice(4).map(m => m.action), [unbound, wrong, user])
})

test('a token conflict cannot overwrite an existing preview or change another operation', () => {
  const messages = [{ role: 'assistant', id: 9, actionToken: 'profile' }]
  const wrong = { ...preview('EXECUTED'), messageId: 9, actionToken: 'other' }
  attachActionsToMessages(messages, [wrong, preview()], { allowTimeMatch: false })
  assert.equal(messages[0].action.status, 'PENDING')
  assert.equal(messages[1].action, wrong)
  assert.equal(applyHelperAction(messages[0], wrong), false)
  assert.equal(applyHelperAction(messages[0], { ...preview('EXECUTED'), sessionId: 91 }), false)
  assert.equal(messages[0].action.status, 'PENDING')
})

test('a resolved confirmation uses the actual server state and retains the field changes', async () => {
  for (const status of ['PENDING', 'EXECUTING', 'FAILED', 'CANCELLED', 'EXPIRED', 'EXECUTED']) {
    const message = { action: preview() }
    let queries = 0
    await syncHelperAction(message, () => { queries++ }, async token => ({
      actionToken: token, status, errorMessage: status === 'FAILED' ? '内容重复' : null
    }))
    assert.equal(queries, 0)
    assert.equal(message.action.status, status)
    assert.deepEqual(message.action.changes, preview().changes)
    assert.equal(message.actionBusy, false)
    assert.equal(message.actionUncertain, false)
    if (status === 'FAILED') assert.equal(message.action.errorMessage, '内容重复')
  }
})

test('a missing, unknown or mismatched result only triggers a status read', async () => {
  for (const response of [undefined, preview('CONFIRMED'), { ...preview('EXECUTED'), actionToken: 'other' }]) {
    const message = { action: preview() }
    let submitted = 0
    let queried = 0
    await syncHelperAction(message, async () => { queried++; return preview('FAILED') },
      async () => { submitted++; return response })
    assert.equal(submitted, 1)
    assert.equal(queried, 1)
    assert.equal(message.action.status, 'FAILED')
  }
})

test('lost response blocks duplicate writes until a status refresh succeeds', async () => {
  const message = { action: preview() }
  let sent = 0
  const read = async () => { throw new Error('offline') }
  const submit = async () => { sent++; throw new Error('timeout') }
  await Promise.all([syncHelperAction(message, read, submit), syncHelperAction(message, read, submit)])
  assert.equal(message.actionUncertain, true)
  assert.match(message.actionError, /查询状态/)
  await syncHelperAction(message, read, submit)
  assert.equal(sent, 1)
  await syncHelperAction(message, async () => preview('EXECUTING'))
  assert.equal(message.actionUncertain, false)
  await syncHelperAction(message, read, submit)
  assert.equal(sent, 1)
  await syncHelperAction(message, async () => preview('EXECUTED'))
  assert.equal(message.action.status, 'EXECUTED')
})

test('a pending preview without changes is not actionable', async () => {
  const message = {}
  applyHelperAction(message, { ...preview(), changes: [] })
  assert.equal(message.actionUncertain, true)
  let submitted = false
  await syncHelperAction(message, async () => preview(), () => { submitted = true })
  assert.equal(submitted, false)
})

test('a late pending read cannot undo a newer confirmation received in the stream', async () => {
  const message = { action: preview() }
  const pending = syncHelperAction(message, async () => preview())
  applyHelperAction(message, preview('EXECUTED'))
  await pending
  assert.equal(message.action.status, 'EXECUTED')
  assert.equal(message.actionUncertain, false)
  assert.equal(message.actionBusy, false)
})
