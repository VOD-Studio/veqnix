import assert from 'node:assert/strict'
import test from 'node:test'
import { commandDescription, commandTrigger, matchCommands } from '../src/screen/entities/im/commands.js'

const members = [{ userId: 701, nickName: 'Mofu' }, { userId: 702, nickName: '小站助手' }]
const bots = [
  { userId: 701, commands: [
    { name: '点歌', aliases: ['song'], description: '唱一首', source: '音乐', requiresMention: true },
    { name: 'help', description: '看看能做什么' }
  ] },
  { userId: 702, commands: [{ name: 'weather', description: '查天气' }] },
  { userId: 703, commands: [{ name: 'gone' }] }
]
const names = (trigger) => matchCommands(bots, members, trigger).map((item) => item.command.name)

test('只在消息开头触发，前面可以有提及', () => {
  assert.deepEqual(commandTrigger('/he'), { start: 0, query: 'he', mentioned: [] })
  assert.deepEqual(commandTrigger('  /'), { start: 2, query: '', mentioned: [] })
  assert.deepEqual(commandTrigger('@Mofu /点', [{ userId: 701, start: 0, end: 5 }]), { start: 6, query: '点', mentioned: ['701'] })
  for (const text of ['', '你好', '/help ', '看 /help', '2026/12', 'https://a.example/b', '@路人 /help']) {
    assert.equal(commandTrigger(text), null, text)
  }
})

test('按名称、别名和说明筛选，已经 @ 机器人时只列它的', () => {
  assert.deepEqual(names({ query: '', mentioned: [] }), ['点歌', 'help', 'weather'])
  assert.deepEqual(names({ query: 'SO', mentioned: [] }), ['点歌'])
  assert.deepEqual(names({ query: '天气', mentioned: [] }), ['weather'])
  assert.deepEqual(names({ query: '', mentioned: ['702'] }), ['weather'])
  assert.deepEqual(names({ query: '没有', mentioned: [] }), [])
})

test('说明写出用途、别名、来源和机器人', () => {
  assert.equal(commandDescription({ member: members[0], command: bots[0].commands[0] }), '唱一首 · /song · 音乐 · Mofu')
  assert.equal(commandDescription({ member: members[1], command: { name: 'x' } }), '小站助手')
})
