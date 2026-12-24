// 本地预览专用：模拟 QQ 互联 OAuth2 的 authorize / token / me / get_user_info 四个接口，
// 让 docker-compose.preview.yml 里的单体能在本地跑通完整的 QQ 登录链路（真实 QQ 的回调只会打到
// 已登记的 HTTPS 域名，本地收不到）。无任何依赖，node 20 直接运行；绝不能部署到生产。
//
// 由 nginx.preview.conf 的 /qq-demo/ 前缀转发进来（浏览器访问授权页与头像），
// 同时以 http://qq_mock:8089 直接暴露给 app 容器（SOCIAL_QQ_PROVIDER_BASE）。
'use strict'

const http = require('http')
const fs = require('fs')
const { URL } = require('url')

const PORT = Number(process.env.PORT || 8089)
// 浏览器访问门户的来源（与 SOCIAL_QQ_PORTAL_ORIGIN 一致），头像地址必须落在它的 /qq-demo/ 下才会被后端接受
const PORTAL = (process.env.PORTAL_ORIGIN || '').replace(/\/$/, '')
const AVATAR_FILE = process.env.AVATAR_FILE || '/srv/avatar.jpg'
const CODE_TTL_MS = 5 * 60 * 1000
const TOKEN_TTL_MS = 60 * 60 * 1000

// 两个演示身份：A 带头像，B 不带头像（看默认头像兜底）；openid 不同即视为两个不同的 QQ 账号
const USERS = {
  A: { openid: 'DEMO_OPENID_A_1000000000', nickname: '预览用户A', avatar: `${PORTAL}/qq-demo/avatar.jpg`, gender: '女' },
  B: { openid: 'DEMO_OPENID_B_1000000001', nickname: '预览用户B', avatar: '', gender: '男' }
}

const codes = new Map()   // code   -> { clientId, user, expires }
const tokens = new Map()  // token  -> { clientId, user, expires }
const sweep = (map) => {
  const now = Date.now()
  for (const [key, value] of map) if (value.expires < now) map.delete(key)
}
const rand = () => Buffer.from(Array.from({ length: 16 }, () => Math.floor(Math.random() * 256))).toString('hex')
const send = (res, status, type, body) => {
  res.writeHead(status, { 'Content-Type': type, 'Cache-Control': 'no-store' })
  res.end(body)
}
const json = (res, status, body) => send(res, status, 'application/json; charset=utf-8', JSON.stringify(body))
const html = (res, status, body) => send(res, status, 'text/html; charset=utf-8', body)
const esc = (value) => String(value ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]))
const allowedRedirect = (uri) => typeof uri === 'string'
  && ['/prod-api/auth/social/qq/callback', '/screen-api/auth/social/qq/callback'].some((path) => uri === PORTAL + path)

let avatar = null
try { avatar = fs.readFileSync(AVATAR_FILE) } catch { avatar = null }

function indexPage() {
  return `<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><title>QQ 互联本地模拟</title></head>
<body style="font-family:system-ui,sans-serif;padding:40px;color:#333"><h2>QQ 互联本地模拟服务运行中</h2>
<p>仅配合 deploy/dev/docker-compose.preview.yml 使用，请从门户登录页点击「QQ 登录演示」进入。</p></body></html>`
}

function authorizePage(res, q) {
  const redirect = q.redirect_uri || ''
  const state = q.state || ''
  const accept = (user) => `${PORTAL}/qq-demo/oauth2.0/accept?redirect_uri=${encodeURIComponent(redirect)}&state=${encodeURIComponent(state)}&client_id=${encodeURIComponent(q.client_id || '')}&u=${user}`
  const cancel = `${redirect}${redirect.includes('?') ? '&' : '?'}error=access_denied&state=${encodeURIComponent(state)}`
  html(res, 200, `<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>QQ 登录（本地模拟）</title>
<style>
body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:#f2f4f7;font-family:system-ui,-apple-system,"Segoe UI","PingFang SC","Microsoft YaHei",sans-serif;color:#222}
.card{width:min(360px,92vw);box-sizing:border-box;background:#fff;border-radius:14px;box-shadow:0 10px 30px rgba(0,0,0,.08);padding:28px 24px;text-align:center}
.tag{display:inline-block;font-size:12px;color:#b25a00;background:#fff3e0;border-radius:999px;padding:2px 10px;margin-bottom:12px}
h1{font-size:18px;margin:0 0 6px}p{color:#666;font-size:13px;margin:0 0 18px;line-height:1.6}
.btn{display:block;width:100%;box-sizing:border-box;padding:12px;border-radius:10px;border:1px solid #e3e6ea;background:#fafbfc;color:#222;font-size:15px;text-decoration:none;margin-top:10px}
.btn.primary{background:#12b7f5;border-color:#12b7f5;color:#fff}
.btn.cancel{background:transparent;border:0;color:#888;font-size:13px;margin-top:14px}
.meta{margin-top:16px;font-size:11px;color:#aaa;word-break:break-all;text-align:left}
</style></head><body><div class="card"><span class="tag">本地模拟 · 不是真实 QQ</span><h1>「云平台」请求登录</h1>
<p>这是本地预览环境的 QQ 互联模拟服务，<br>选一个演示账号继续（两个账号是不同的 QQ 身份）：</p>
<a class="btn primary" href="${esc(accept('A'))}">以「预览用户A」继续</a>
<a class="btn" href="${esc(accept('B'))}">以「预览用户B」继续</a>
<a class="btn cancel" href="${esc(cancel)}">取消</a>
<div class="meta">client_id: ${esc(q.client_id || '')}<br>state: ${esc(state)}</div>
</div></body></html>`)
}

function accept(res, q) {
  const user = USERS[q.u]
  if (!user || !allowedRedirect(q.redirect_uri)) return json(res, 400, { error: 400001, error_description: 'invalid redirect_uri or user' })
  const code = `DEMOCODE${rand()}`
  codes.set(code, { clientId: q.client_id || '', user, expires: Date.now() + CODE_TTL_MS })
  const target = `${q.redirect_uri}?code=${encodeURIComponent(code)}&state=${encodeURIComponent(q.state || '')}`
  res.writeHead(302, { Location: target, 'Cache-Control': 'no-store' })
  res.end()
}

function token(res, q) {
  const code = codes.get(q.code)
  codes.delete(q.code)
  if (!code || code.clientId !== q.client_id || !q.client_secret) {
    return json(res, 200, { error: 100015, error_description: 'invalid code or client' })
  }
  const accessToken = `DEMO_TOKEN_${rand()}`
  tokens.set(accessToken, { clientId: code.clientId, user: code.user, expires: Date.now() + TOKEN_TTL_MS })
  json(res, 200, { access_token: accessToken, expires_in: '7776000', refresh_token: `DEMO_REFRESH_${rand()}` })
}

function me(res, q) {
  const t = tokens.get(q.access_token)
  if (!t) return json(res, 200, { error: 100016, error_description: 'access token check failed' })
  json(res, 200, { client_id: t.clientId, openid: t.user.openid })
}

function userInfo(res, q) {
  const t = tokens.get(q.access_token)
  if (!t || (q.openid && q.openid !== t.user.openid)) {
    return json(res, 200, { ret: 100030, msg: 'access token check failed' })
  }
  const { nickname, avatar: figure, gender } = t.user
  json(res, 200, {
    ret: 0, msg: '', nickname, figureurl: figure, figureurl_1: figure, figureurl_2: figure,
    figureurl_qq_1: figure, figureurl_qq_2: figure, gender, gender_type: gender === '女' ? 1 : 2,
    is_lost: '0', province: '', city: '', year: ''
  })
}

http.createServer((req, res) => {
  const url = new URL(req.url, `http://${req.headers.host || 'localhost'}`)
  const q = Object.fromEntries(url.searchParams)
  console.log(new Date().toISOString(), req.method, url.pathname)
  sweep(codes)
  sweep(tokens)
  try {
    if (url.pathname === '/') return html(res, 200, indexPage())
    if (url.pathname === '/avatar.jpg') return avatar ? send(res, 200, 'image/jpeg', avatar) : send(res, 404, 'text/plain', '')
    if (url.pathname === '/oauth2.0/authorize') return allowedRedirect(q.redirect_uri) ? authorizePage(res, q) : json(res, 400, { error: 400009, error_description: 'redirect_uri is not allowed in this preview' })
    if (url.pathname === '/oauth2.0/accept') return accept(res, q)
    if (url.pathname === '/oauth2.0/token') return token(res, q)
    if (url.pathname === '/oauth2.0/me') return me(res, q)
    if (url.pathname === '/user/get_user_info') return userInfo(res, q)
    json(res, 404, { error: 404, error_description: 'not found' })
  } catch (error) {
    console.error(error)
    json(res, 500, { error: 500, error_description: 'mock internal error' })
  }
}).listen(PORT, '0.0.0.0', () => console.log(`qq-demo mock listening on :${PORT}, portal=${PORTAL}`))
