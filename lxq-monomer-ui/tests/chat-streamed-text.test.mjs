import assert from 'node:assert/strict'
import test from 'node:test'
import { effectScope, nextTick, ref } from 'vue'
import { isJustArrived, nextPosition, useStreamedText, visibleLength } from '../src/screen/features/im/streamedText.js'

const settle = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

test('网址、表情名和代理对不会写到一半', () => {
  const text = '看 https://example.com/a?b=1 吧'
  assert.equal(text.slice(0, visibleLength(text, 4)), '看 https://example.com/a?b=1')
  assert.equal(text.slice(0, visibleLength(text, 1)), '看')
  assert.equal('好:cat:呀'.slice(0, visibleLength('好:cat:呀', 3)), '好:cat:')
  assert.equal('a🙂b'.slice(0, visibleLength('a🙂b', 2)), 'a🙂')
  assert.equal(visibleLength('短', 9), 1)
})

test('积压越多写得越快，短回复也能看出过程', () => {
  assert.equal(nextPosition(0, 6, 100), 3)
  assert.ok(nextPosition(0, 600, 100) >= 100)
  assert.equal(nextPosition(5, 6, 1000), 6)
})

test('只有刚到达的消息从头写', () => {
  assert.equal(isJustArrived({ arrivedAt: 1000 }, 2000), true)
  assert.equal(isJustArrived({ arrivedAt: 1000 }, 9000), false)
  assert.equal(isJustArrived({}, 2000), false)
})

test('草稿持续更新，换成正式消息后写完剩余部分', async () => {
  const text = ref('可以，')
  const live = ref(true)
  const reducedMotion = ref(false)
  const scope = effectScope()
  const { shown, writing } = scope.run(() => useStreamedText({
    text: () => text.value, live: () => live.value, fromStart: true, reducedMotion
  }))
  assert.equal(shown.value, '')
  await settle(300)
  assert.equal(shown.value, '可以，')
  text.value = '可以，绿萝很耐阴，放在没有窗的房间也能活。'
  live.value = false
  await nextTick()
  assert.equal(writing.value, true)
  assert.ok(shown.value.startsWith('可以，') && shown.value.length < text.value.length)
  await settle(1500)
  assert.equal(shown.value, text.value)
  assert.equal(writing.value, false)
  // 写完后的编辑直接显示。
  text.value = '可以，绿萝很耐阴，放在没有窗的房间也能活。每周浇一次水。'
  assert.equal(shown.value, text.value)
  scope.stop()
})

test('历史消息和减少动态效果时直接显示全文', () => {
  const scope = effectScope()
  const run = (fromStart, reduced) => scope.run(() => useStreamedText({
    text: () => '完整回复', live: () => false, fromStart, reducedMotion: ref(reduced)
  })).shown.value
  assert.equal(run(false, false), '完整回复')
  assert.equal(run(true, true), '完整回复')
  scope.stop()
})
