import assert from 'node:assert/strict'
import test from 'node:test'
import { readFileSync } from 'node:fs'
import { faces, faceByToken, splitFaces, spriteStyle } from '../src/screen/features/im/faces/catalog.js'
import { tracks } from '../src/screen/features/im/faces/tracks.js'
import { propArt } from '../src/screen/features/im/faces/props.js'

test('120 款表情对应唯一的可读标记、有效的图集位置和动作', () => {
  const catalog = JSON.parse(readFileSync(new URL('../../lxq-modules/lxq-modules-im/src/main/resources/im-faces/catalog.json', import.meta.url), 'utf8'))
  assert.deepEqual(catalog, Object.fromEntries(faces.map(face => [face.token, face.sheet + '-' + face.cell])))
  assert.equal(faces.length, 120)
  assert.equal(faces.filter(face => face.inline).length, 92)
  for (const face of faces) {
    assert.equal(faceByToken(face.token), face)
    assert.equal(splitFaces(face.token)[0].face, face)
    if (face.pack === 'prop') {
      assert.match(propArt(face.cell), /^<svg /)
      continue
    }
    assert.ok(face.cell >= 0 && face.cell < (face.pack === 'mini' ? 20 : 12))
    assert.doesNotMatch(spriteStyle(face).backgroundPosition, /NaN/)
    const [ms, changes, frames] = tracks[face.motion]
    assert.ok(ms > 0 && ms <= 2500)
    assert.equal(changes.length % 2, 0)
    assert.equal(frames.at(-1)[0], 1)
  }
})

test('文字、换行、连续表情及未识别标记可原样往返', () => {
  const source = '早安\n[表情·狗头][日常·偷笑] [表情·未知] [云朵·抱抱]'
  const parts = splitFaces(source)
  assert.equal(parts.map(item => item.text).join(''), source)
  assert.deepEqual(parts.filter(item => item.face).map(item => item.face.name), ['狗头', '偷笑', '抱抱'])
  assert.equal(splitFaces('[表情·<img>]')[0].face, undefined)
})
