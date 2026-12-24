/* ============================================================
   页面级粉末过渡 —— 当前页化粉散去 → 白场 → 粉末倒卷聚成新页
   退出登录 / 登录成功共用；任何一步失败都静默降级为普通跳转
   ============================================================ */
import { prefersReducedMotion, runGather, runPowder, snapshotPage } from './powder'

/**
 * @param {() => (void|Promise<void>)} navigate 真正执行跳转的动作（含清会话/提交等）
 * @param {object} opts
 * @param {'dissolve'|'gather'|'both'} opts.mode 双向（默认 both）；gather 仅回流（保留备用）
 */
export async function powderRedirect(navigate, { mode = 'both' } = {}) {
  if (prefersReducedMotion()) return navigate()

  const app = document.getElementById('app')
  const snapshotA = await snapshotPage(0.5)
  if (!snapshotA) return navigate()

  /* 全屏粒子层 */
  const overlay = document.createElement('canvas')
  overlay.width = snapshotA.width
  overlay.height = snapshotA.height
  overlay.style.cssText =
    'position:fixed;inset:0;width:100vw;height:100vh;z-index:99999;pointer-events:none;'
  document.body.appendChild(overlay)

  const cleanup = () => {
    overlay.remove()
    if (app) app.style.visibility = ''
  }

  try {
    /* 一散：当前页随风。散去动画自身的任何失败都不能吞掉导航 */
    try {
      if (app) app.style.visibility = 'hidden'
      const strideA = snapshotA.width > 700 ? 4 : 3
      await runPowder({ canvas: overlay, source: snapshotA, duration: 1500, stride: strideA, sweep: 480 })
    } catch { /* 散去失败直接跳过，导航照常 */ }

    /* 白场：遮住下方渲染中的新页，等它稳定 */
    overlay.style.background = '#ffffff'
    await navigate()
    await new Promise((resolve) => window.setTimeout(resolve, 380))

    /* 二聚：新页粉末倒卷归来；失败仅淡出交接 */
    try {
      if (app) app.style.visibility = ''
      const snapshotB = await snapshotPage(0.5)
      if (snapshotB) {
        const strideB = snapshotB.width > 700 ? 4 : 3
        await runGather({ canvas: overlay, source: snapshotB, duration: 1250, stride: strideB, sweep: 480 })
      }
    } catch { /* 聚集失败走通用淡出 */ }

    /* 真页面与粒子画面同构图，快速淡出完成交接 */
    overlay.style.transition = 'opacity 0.25s ease'
    overlay.style.opacity = '0'
    await new Promise((resolve) => window.setTimeout(resolve, 270))
  } finally {
    cleanup()
  }
}

/** 退出登录：清会话后散出并聚成登录页 */
export function powderLogout(auth, router, { to = '/login' } = {}) {
  return powderRedirect(async () => {
    auth.logout()
    await router.push(to)
  })
}
