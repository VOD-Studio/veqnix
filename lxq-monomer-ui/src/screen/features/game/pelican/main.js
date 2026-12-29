import * as T from 'three'
import { createWorld } from './world.js'
import { createShore } from './shore.js'
import { makeGame } from './game.js'
import { makeAudio } from './audio.js'
import { makeHUD, $ } from './hud.js'
async function start() {
  await Promise.all(
    ['Race', 'Wave', 'Label', 'Body', 'Slant', 'Hei', 'Fun'].map((font) =>
      document.fonts.load('52px ' + font, '鹈鹕狂飙北')
    )
  )
  const scene = new T.Scene(),
    camera = new T.PerspectiveCamera(55, 1, 0.09, 780)
  const canvas = $('scene')
  const renderer = new T.WebGLRenderer({
    canvas,
    antialias: true,
    powerPreference: 'high-performance',
    alpha: false
  })
  const small = matchMedia('(pointer:coarse)').matches || innerWidth < 680
  renderer.shadowMap.enabled = true
  renderer.shadowMap.type = T.PCFSoftShadowMap
  let factor = 1
  function resize() {
    renderer.setPixelRatio(
      Math.max(
        0.72,
        Math.min(
          small ? 2 : 2.25,
          devicePixelRatio,
          Math.sqrt((small ? 2200000 : 5200000) / (innerWidth * innerHeight))
        ) * factor
      )
    )
    renderer.setSize(innerWidth, innerHeight, false)
    camera.aspect = innerWidth / innerHeight
    camera.updateProjectionMatrix()
  }
  resize()
  window.addEventListener('resize', resize)
  scene.fog = new T.FogExp2(0xfff2e5, 0.00307)
  const sky = new T.HemisphereLight(0xfffbfc, 0xffe2df, 1.8)
  const sun = new T.DirectionalLight(0xffefc9, 2.31)
  const bounce = new T.DirectionalLight(0xbcddff, 0.57)
  bounce.position.set(2, 1, -4)
  sun.castShadow = true
  const span = small ? 23 : 29
  const shadowSize = small ? 1024 : 2048
  sun.shadow.mapSize.set(shadowSize, shadowSize)
  Object.assign(sun.shadow.camera, {
    near: 0.6,
    far: 139,
    left: -span,
    right: span,
    top: span,
    bottom: -span
  })
  sun.shadow.camera.updateProjectionMatrix()
  sun.shadow.normalBias = 0.043
  sun.shadow.bias = -0.00028
  sun.shadow.radius = 2
  scene.add(sun, sun.target, sky, bounce)
  const obstacles = []
  function box(x, z, w, d, h = 3) {
    obstacles.push({ x1: x - w * 0.5, x2: x + w * 0.5, z1: z - d * 0.5, z2: z + d * 0.5, h })
  }
  box(-62, -104.9, 64, 0.23, 1.4)
  box(-62, -95.1, 64, 0.23, 1.4)
  box(-93.85, -100, 0.25, 10, 1.4)
  const world = createWorld(scene, box),
    shore = createShore(scene, box)
  const audio = makeAudio(),
    hud = makeHUD(),
    game = makeGame(scene, camera, obstacles, audio, hud)
  let last = performance.now(),
    rendered = false,
    slow = 0,
    fast = 0
  function frame(stamp) {
    let raw = (stamp - last) * 0.001
    last = stamp
    let dt = Math.min(0.105, Math.max(0.001, raw))
    game.update(dt)
    let p = game.p,
      t = game.state.time
    if (!((game.state.paused || game.state.busted) && rendered)) {
      world(t, p.x, p.z)
      shore(t, p.x, p.z)
      let x = Math.round((p.x + Math.sin(p.yaw) * 7) * 4) * 0.25,
        z = Math.round((p.z - Math.cos(p.yaw) * 7) * 4) * 0.25
      sun.position.set(x - 32, 49, z + 19)
      sun.target.position.set(x, 0, z)
      renderer.render(scene, camera)
      if (!rendered) {
        $('loading').hidden = true
        rendered = true
      }
      if (game.state.started && !document.hidden) {
        slow = raw > 1 / 29 ? slow + 1 : Math.max(0, slow - 1)
        fast = raw < 1 / 54 ? fast + 1 : 0
        if (slow > 64 && factor > 0.74) {
          factor -= 0.14
          resize()
          slow = 0
        }
        if (fast > 270 && factor < 1) {
          factor = Math.min(1, factor + 0.14)
          resize()
          fast = 0
        }
      }
    }
    requestAnimationFrame(frame)
  }
  frame(performance.now())
}
function exitGame() {
  window.parent.postMessage('pelican:exit', location.origin)
}
$('exit').addEventListener('click', exitGame)
$('loadExit').addEventListener('click', exitGame)
if (window.top === window.self) location.replace('/game/pelican')
else
  start().catch((err) => {
    $('loadExit').hidden = false
    console.error(err)
    $('loading').querySelector('span').textContent = '无法启动游戏，请开启浏览器的三维图形加速后刷新页面。'
  })
