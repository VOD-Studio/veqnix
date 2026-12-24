import test from 'node:test'
import assert from 'node:assert/strict'
import { groupMemberName, publicMentionText, resolveTypedMentions, displayedMention } from '../src/screen/entities/im/mentions.js'

const bot = { userId: -2, bot: true, nickName: '云小助' }
const person = { userId: 124, groupNickname: '群称呼', nickName: '作者本人', remark: '我的备注' }
const remarks = { loaded: true, displayNameOf: (id, fallback) => id === 124 ? '我的备注' : fallback }
const other = { loaded: true, displayNameOf: (_, fallback) => fallback }

test('好友备注只在本地显示，手输的三种称呼最终得到同一成员 ID 和公开称呼', () => {
  assert.equal(groupMemberName(person, remarks), '我的备注')
  assert.equal(groupMemberName(person, other), '群称呼')
  assert.equal(groupMemberName({ ...person, customRemark: true }, other), '我的备注')
  assert.equal(groupMemberName({ ...person, customRemark: true, remark: '作者本人' }, other), '作者本人')
  assert.equal(groupMemberName({ ...person, customRemark: false, groupNickname: '  ' }, other), '作者本人')
  assert.equal(groupMemberName({ ...person, customRemark: true, remark: ' ' }, other), '群称呼')
  const initial = { ...other, loaded: false }
  assert.equal(groupMemberName({ ...person, remark: '作者本人', customRemark: true }, initial), '作者本人')
  assert.equal(groupMemberName({ ...person, remark: '作者本人', customRemark: false }, initial), '群称呼')
  assert.equal(groupMemberName({ ...person, groupNickname: '' }, other), '作者本人')
  for (const name of ['我的备注', '群称呼', '作者本人']) {
    const text = '🙂 @云小助 查@' + name + ' 的帖子'
    const mentions = resolveTypedMentions(text, [], [bot, person], remarks)
    const result = publicMentionText(text, mentions)
    assert.deepEqual(result.mentions.map(m => m.userId), [-2, 124])
    assert.equal(result.text, '🙂 @云小助 查@群称呼 的帖子')
    const target = result.mentions[1]
    assert.equal(result.text.slice(target.start,target.end),'@群称呼')
    assert.equal(displayedMention(target, '', [person], remarks), '@我的备注')
    assert.equal(displayedMention(target, '', [person], other), '@群称呼')
  }
})

test('同名、邮件、片段和机器人重名均不猜测，选择器绑定优先', () => {
  const members = [person, { ...person, userId: 125 }, bot, { userId: 126, nickName: '云小助' }]
  const text = '@群称呼 @云小助 user@群称呼 @群称呼xxx'
  assert.deepEqual(resolveTypedMentions(text, [], members, other), [])
  const chosen = { userId: 125, start: 0, end: 4, label: '@群称呼', nickName: '群称呼' }
  assert.deepEqual(resolveTypedMentions(text, [chosen], members, other), [chosen])
})
