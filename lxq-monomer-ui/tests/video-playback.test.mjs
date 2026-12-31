import test from 'node:test'
import assert from 'node:assert/strict'
import { videoPath, videoEndpoint, bufferReady, bufferedAhead, claimPlayback, releasePlayback } from '../src/screen/shared/ui/videoPlayback.js'

test('only resolve local upload paths, preserve filenames and skip private or remote sources', () => {
  const origin = 'https://example.test'
  for (const prefix of ['', '/file', '/screen-api/file', '/prod-api/file']) {
    assert.equal(videoPath(prefix + '/statics/小%20+.mp4', origin), '小 +.mp4')
  }
  for (const url of ['https://else.test/statics/a.mp4', 'blob:https://example.test/name',
    '/statics/a.mp4?token=abc', '/file/statics/kizuna-video/token', '/api/files/1', '/statics/x.jpg']) {
    assert.equal(videoPath(url, origin), '')
  }
  assert.equal(videoEndpoint('cover', 'x +.mov', '123'), '/file/video/cover?path=x+%2B.mov&v=123')
})

test('buffer uses contiguous ranges, grows after stalls, handles seeks, short clips and limited preload', () => {
  const player = { currentTime: 8, duration: 60, readyState: 3,
    buffered: { length: 2, start: i => [0, 7][i], end: i => [3, 11][i] } }
  assert.equal(bufferedAhead(player), 3)
  assert.equal(bufferReady(player, 0, 0), true)
  assert.equal(bufferReady(player, 1, 0), false)
  assert.equal(bufferReady(player, 1, 8000), true)
  player.currentTime = 4
  assert.equal(bufferedAhead(player), 0)
  player.currentTime = 10
  player.duration = 11
  assert.equal(bufferReady(player, 3, 0), true)
  player.seeking = true
  assert.equal(bufferReady(player, 3, 9000), false)
})

test('starting another video stops only the active player', () => {
  const stopped = []
  const a = () => stopped.push('a')
  const b = () => stopped.push('b')
  claimPlayback(a)
  claimPlayback(a)
  claimPlayback(b)
  releasePlayback(a)
  claimPlayback(a)
  releasePlayback(a)
  assert.deepEqual(stopped, ['a','b'])
})
