const site = (import.meta.env?.VITE_SITE_ORIGIN
  // 纯 Node 下运行 scripts/verify-android-download.mjs 时没有 import.meta.env，退回到同名环境变量；浏览器里不求值。
  || (typeof process !== 'undefined' && process.env?.VITE_SITE_ORIGIN)
  || (typeof window !== 'undefined' && window.location.origin)
  || 'https://example.com').replace(/\/+$/, '')
const page = site + '/download'
const apk = site + '/downloads/yunmenhu-android-latest.apk'
export const appDownload = Object.freeze({
  site, page, apk, manifest: site + '/downloads/latest.json',
  qrTarget: import.meta.env?.VITE_APP_QR_TARGET === 'apk' ? apk : page
})

const positive = n => Number.isSafeInteger(n) && n > 0
export function parseRelease(value) {
  const { versionCode, versionName, size, minSdk, minAndroid, minWebView, publishedAt, sha256, apkUrl, changelog } = value || {}
  if (!positive(versionCode) || typeof versionName !== 'string' || !/^\d+\.\d+\.\d+$/.test(versionName)
    || !positive(size) || !positive(minSdk) || !positive(minWebView)
    || typeof minAndroid !== 'string' || !minAndroid.trim()
    || typeof sha256 !== 'string' || !/^[a-f0-9]{64}$/i.test(sha256)
    || typeof publishedAt !== 'string' || !/^\d{4}-\d{2}-\d{2}T.*(?:Z|[+-]\d\d:\d\d)$/.test(publishedAt)
    || !Number.isFinite(Date.parse(publishedAt))
    || apkUrl !== site + '/downloads/yunmenhu-android-v' + versionName + '-' + versionCode + '.apk'
    || !Array.isArray(changelog) || !changelog.length || changelog.length > 50
    || !changelog.every(s => typeof s === 'string' && s.trim() && s.length <= 500)) {
    throw new Error('版本信息格式异常，下载已暂停')
  }
  return value
}

// 始终在当前站点检查清单和文件，测试环境不向正式站发请求。
export async function loadRelease(signal) {
  const options = { signal, cache: 'no-cache', redirect: 'error', credentials: 'omit' }
  const response = await fetch(new URL(appDownload.manifest).pathname, options)
  if (response.status === 404) throw new Error('安卓安装包尚未发布')
  if (!response.ok) throw new Error('暂时无法读取版本信息')
  if (!response.headers.get('content-type')?.includes('application/json')) throw new Error('版本信息格式异常')
  const release = parseRelease(await response.json().catch(() => null))
  await Promise.all([release.apkUrl, apk].map(async url => {
    const file = await fetch(new URL(url).pathname, { ...options, method: 'HEAD' })
    if (file.status !== 200 || !file.headers.get('content-type')?.startsWith('application/vnd.android.package-archive')
      || Number(file.headers.get('content-length')) !== release.size) throw new Error('安装包缺失或正在更新')
  }))
  return release
}
