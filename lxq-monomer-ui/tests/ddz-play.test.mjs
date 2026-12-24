import test from 'node:test'
import assert from 'node:assert/strict'
import { combo, playError, completeRun, targetFor } from '../src/screen/pages/game/ddzPlay.js'

test('按牌局规则识别普通牌、带牌、两副炸弹及歧义飞机', () => {
  for (const [type, cards] of [
    ['单张',[53]], ['对子',[52,106]], ['三张',[48,49,50]], ['三带一',[1,2,3,8]],
    ['三带二',[1,2,3,8,9]], ['顺子',[0,4,8,12,16]], ['连对',[1,2,4,5,8,9]],
    ['飞机',[0,1,2,5,6,7]], ['飞机带单',[0,1,2,3,4,5,6,7]],
    ['飞机带对',[0,1,2,4,5,6,8,9,12,13]], ['四带二',[0,1,2,3,5,6]],
    ['四带两对',[0,1,2,3,4,5,8,9]], ['炸弹',[0,1,2,3]],
    ['八张炸弹',[0,1,2,3,54,55,56,57]], ['王炸',[52,53]], ['四王炸',[52,53,106,107]]
  ]) assert.equal(combo(cards)?.type, type)
  for (const cards of [[],[0,0],[1,8],[32,36,40,44,48],[52,53,106],[0,1,4,5]]) assert.equal(combo(cards), null)
})

test('按座次找上手，过牌跳过，首出重置，比较类型、长度、点数和炸弹', () => {
  const room = { mySeat: 1, playerMode: 4, myTurn: true, lastActions: [
    { seatNo: 2, cards: [4] }, { seatNo: 3, cards: [8,9] }, { seatNo: 0, pass: true }
  ] }
  const target = targetFor(room)
  assert.equal(target.type, '对子')
  for (const cards of [[12],[4,5],[0,5]]) assert.ok(playError(cards,target))
  for (const cards of [[12,13],[0,1,2,3],[52,53]]) assert.equal(playError(cards,target),'')
  assert.ok(playError([4,8,12,16,20,24],combo([0,4,8,12,16])))
  assert.ok(playError([0,1,2,3,54,55,56,57],combo([52,53])))
  assert.equal(targetFor({...room,mustLead:true}),null)
})

test('首尾自动补齐顺子、连对、飞机，保留点中的实体牌，缺点数不补', () => {
  const hand = [1,2,3,4,5,6,8,9,12,16]
  assert.deepEqual(completeRun(hand,[2,16]),[2,4,8,12,16])
  assert.deepEqual(completeRun(hand,[3,9]),[1,3,4,5,8,9])
  assert.deepEqual(completeRun(hand,[1,5]),hand.slice(0,6))
  assert.deepEqual(completeRun(hand,[1,16],combo([0,4,8,12,16])),[1,4,8,12,16])
  assert.deepEqual(completeRun([1,2,4,12,16],[1,16]),[1,16])
})
