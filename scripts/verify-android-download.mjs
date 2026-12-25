// Node 22+。隔离测试仅接受显式的 HTTPS 回环地址。不跟随清单中的外部链接。
import assert from 'node:assert/strict'
import {createHash} from 'node:crypto'
import {parseRelease, appDownload} from '../lxq-monomer-ui/src/screen/shared/config/appDownload.js'

const server = process.argv[2] ?? appDownload.site
// Vite 构建时取 import.meta.env；在 CI/Node 中直接运行时取同名环境变量。
const site = import.meta.env?.VITE_SITE_ORIGIN || process.env.VITE_SITE_ORIGIN || appDownload.site
assert.ok(server === site || /^https:\/\/127\.0\.0\.1:\d+$/.test(server))
async function request(path, status = 200, headers = {}) {
  const response = await fetch(server + path, {redirect: 'error', signal: AbortSignal.timeout(90000), headers})
  assert.equal(response.status, status, path)
  console.log(status, path)
  return response
}
const manifest = await request('/downloads/latest.json')
assert.match(manifest.headers.get('content-type'), /^application\/json\b/)
assert.equal(manifest.headers.get('content-disposition'), null)
assert.match(manifest.headers.get('cache-control'), /no-cache/)
const record = parseRelease(await manifest.json())
const fixed = new URL(record.apkUrl).pathname
for (const path of [fixed, new URL(appDownload.apk).pathname]) {
  const response = await request(path)
  const header = name => response.headers.get(name)
  assert.match(header('content-type'), /^application\/vnd\.android\.package-archive\b/)
  assert.equal(header('content-disposition'), 'attachment; filename="' + path.split('/').pop() + '"')
  assert.equal(Number(header('content-length')), record.size)
  assert.match(header('cache-control'), path === fixed ? /immutable/ : /no-cache/)
  const hash = createHash('sha256')
  for await (const bytes of response.body) hash.update(bytes)
  assert.equal(hash.digest('hex'), record.sha256)
  const part = await request(path, 206, {Range: 'bytes=0-15'})
  assert.equal(part.headers.get('content-range'), 'bytes 0-15/' + record.size)
  assert.equal((await part.arrayBuffer()).byteLength, 16)
}
for (const path of ['.history/pending.json', '.history/1.json', 'latest.json.tmp', 'yunmenhu-android-v0.0.0-2147483647.apk', '']) {
  await (await request('/downloads/' + path, 404)).body.cancel()
}
console.log('Verified', record.versionCode, record.size, record.sha256)
