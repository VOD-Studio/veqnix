import { test } from 'node:test'
import assert from 'node:assert/strict'
import { imageOriginal, imageVariant } from '../src/utils/imageVariant.js'

test('only rewrites known provider thumbnails, preserving signed URLs', () => {
  assert.equal(imageVariant('https://p1.music.126.net/a.jpg', 's'), 'https://p1.music.126.net/a.jpg?param=128y128')
  assert.equal(imageVariant('https://p1.music.126.net/a.jpg?sig=aa'), 'https://p1.music.126.net/a.jpg?sig=aa')
  assert.equal(imageOriginal('http://localhost:9300/statics/a.jpg?t=2', '/dev-api'), '/dev-api/file/statics/a.jpg?t=2')
})

test('maps old and new storage paths into one gateway URL', () => {
  assert.equal(imageVariant('/file/statics/stickers/cheer.png', 'm', '/prod-api'), '/prod-api/file/statics/stickers/cheer.png')
  assert.equal(imageOriginal('/file/statics/stickers/cheer.png', '/prod-api'), '/prod-api/file/statics/stickers/cheer.png')
  for (const url of ['/statics/a+b.png', '/file/statics/a+b.png', 'http://localhost:9300/statics/a+b.png',
    'https://example.com/screen-api/file/statics/a+b.png', '/prod-api/file/statics/a+b.png']) {
    assert.equal(imageVariant(url, 's', '/screen-api'), '/screen-api/file/thumb/a+b.png?size=s&v=2')
  }
  assert.equal(imageVariant('/statics/图 片.webp?t=11', 'l', '/dev-api'), '/dev-api/file/thumb/%E5%9B%BE%20%E7%89%87.webp?size=l&v=2&t=11')
})
test('leaves local previews, external URLs, private routes, stickers and already mapped URLs intact', () => {
  for (const url of ['blob:abc', 'data:image/png;base64,abc', 'https://external.example/file/statics/test.jpg',
    '/file/statics/stickers/test.png', '/im/files/12', '/screen-api/file/thumb/a.jpg?size=s&v=2', '/logo.png']) {
    assert.equal(imageVariant(url), url)
  }
})

test('serves AVIF as the original because the thumbnail service cannot decode it', () => {
  assert.equal(imageVariant('/file/statics/kizuna/a.avif', 'm', '/screen-api'), '/screen-api/file/statics/kizuna/a.avif')
})
