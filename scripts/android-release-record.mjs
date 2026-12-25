#!/usr/bin/env node
// 生成云门户 Android 发布记录（record.json，发布后即 latest.json 与 .history/<编号>.json），
// 字段与校验规则和 scripts/publish-android.ps1 一致，供 .github/workflows/android.yml 的发布作业使用。
// Node 20+。证书、包名、版本和可调试标记在这里用 apksigner / aapt2 独立复核，不信任构建日志。
//
// 用法：node scripts/android-release-record.mjs --apk <yunmenhu-android-vX.Y.Z-N.apk> --site <https://站点源>
//        --cert <证书SHA-256> [--notes release/android.json] [--build-tools <build-tools/35.0.0>] [--out record.json]
//        [--published-at <2026-01-01T00:00:00Z>]
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { readFileSync, statSync, writeFileSync } from 'node:fs'
import { basename, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const options = {}
for (let i = 2; i < process.argv.length; i += 2) {
    const key = process.argv[i]
    assert.ok(/^--[a-z-]+$/.test(key) && process.argv[i + 1] !== undefined, `参数无效：${key}`)
    options[key.slice(2)] = process.argv[i + 1]
}
const required = ['apk', 'site', 'cert']
for (const key of required) assert.ok(options[key], `缺少 --${key}`)
const repoRoot = resolve(fileURLToPath(new URL('.', import.meta.url)), '..')
const apk = resolve(options.apk)
const site = options.site.replace(/\/+$/, '')
assert.match(site, /^https:\/\/[a-zA-Z0-9.-]+(:\d+)?$/, '--site 必须是 HTTPS 站点源')
const expected = options.cert.replace(/:/g, '').toUpperCase()
assert.match(expected, /^[0-9A-F]{64}$/, '--cert 必须是证书 SHA-256')
const buildTools = resolve(options['build-tools'] ?? join(process.env.ANDROID_HOME ?? '', 'build-tools', '35.0.0'))
const notesPath = resolve(options.notes ?? join(repoRoot, 'release', 'android.json'))
const publishedAt = options['published-at'] ?? new Date().toISOString().replace(/\.\d{3}Z$/, 'Z')
assert.match(publishedAt, /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$/, '--published-at 必须是 UTC ISO 8601')

const run = (command, args) => execFileSync(command, args, { encoding: 'utf8', maxBuffer: 16 * 1024 * 1024 })
const badging = run(join(buildTools, process.platform === 'win32' ? 'aapt2.exe' : 'aapt2'), ['dump', 'badging', apk])
const report = run('java', ['-jar', join(buildTools, 'lib', 'apksigner.jar'), 'verify', '--verbose', '--print-certs', apk])

const metadata = badging.match(/^package: name='([^']+)' versionCode='(\d+)' versionName='(\d+\.\d+\.\d+)'/m)
assert.ok(metadata, '缺少包名或版本信息')
const [, pkg, codeText, version] = metadata
const code = Number(codeText)
assert.equal(pkg, 'com.lxq.yunmenhu', '包名不符')
assert.ok(code >= 1, 'versionCode 无效')
assert.ok(!/^application-debuggable/m.test(badging), '正式包不能带可调试标记')
const minSdk = Number(badging.match(/^(?:minSdkVersion|sdkVersion):'(\d+)'/m)?.[1])
assert.ok(Number.isInteger(minSdk) && minSdk >= 1, '缺少 minSdk')
assert.match(report, /^Verifies/m, '签名验证失败')
assert.match(report, /^Verified using v2 scheme \(APK Signature Scheme v2\): true/m, '缺少 v2 签名')
assert.match(report, /^Verified using v3 scheme \(APK Signature Scheme v3\): true/m, '缺少 v3 签名')
assert.match(report, /^Number of signers: 1\s*$/m, '需要唯一有效的签名证书')
const cert = report.match(/^Signer #1 certificate SHA-256 digest: ([a-f0-9]{64})\s*$/m)?.[1]?.toUpperCase()
assert.equal(cert, expected, '签名证书与预期指纹不符')
assert.ok(!/^Signer #1 certificate DN: .*CN=Android Debug/m.test(report), '禁止发布测试证书签署的安装包')

const notes = JSON.parse(readFileSync(notesPath, 'utf8'))[String(code)]
assert.ok(notes && notes.versionName === version && notes.minSdk === minSdk, '缺少与 APK 一致的 Android 版本记录')
assert.ok(typeof notes.minAndroid === 'string' && notes.minAndroid.trim(), 'minAndroid 无效')
assert.equal(notes.minWebView, 111, 'minWebView 无效')
assert.ok(Array.isArray(notes.changelog) && notes.changelog.length >= 1 && notes.changelog.length <= 50
    && notes.changelog.every(item => typeof item === 'string' && item.trim() && item.length <= 500), 'changelog 无效')

const name = `yunmenhu-android-v${version}-${code}.apk`
assert.equal(basename(apk), name, `安装包文件名应为 ${name}`)
const size = statSync(apk).size
const sha256 = createHash('sha256').update(readFileSync(apk)).digest('hex')
const record = {
    versionCode: code,
    versionName: version,
    apkUrl: `${site}/downloads/${name}`,
    size,
    sha256,
    publishedAt,
    minSdk,
    minAndroid: notes.minAndroid,
    minWebView: notes.minWebView,
    changelog: notes.changelog,
    certificateSha256: cert.replace(/(.{2})(?!$)/g, '$1:'),
}
const json = `${JSON.stringify(record, null, 2)}\n`
if (options.out) writeFileSync(resolve(options.out), json)
else process.stdout.write(json)
console.error(`${name}  ${size} 字节  ${sha256}`)