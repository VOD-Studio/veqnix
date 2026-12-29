// Pelican Vice • The two scores run on sample-accurate loops. Foley is generated
// directly on the Web Audio clock so it follows speed and input, even on touch.
import cruise from './cruise.mp3'
import chaseTrack from './chase.mp3'

export function makeAudio() {
  let ctx, master, fx, score, sceneFx, eq, noise, surf, wind, tires, brake, siren, squeal
  let musicOn = true,
    soundOn = true,
    busted = false,
    paused = false,
    chase = false
  let cycle = 0,
    nextTooth = 0,
    nextBird = 4,
    nextChirp = 0,
    alarm = 0,
    brakeHeld = false
  let lastMove = 0
  const tracks = [cruise, chaseTrack].map((url, i) => ({
    level: i ? 0.36 : 0.43,
    gain: null,
    source: null,
    bytes: fetch(url)
      .then((r) => (r.ok ? r.arrayBuffer() : null))
      .catch(() => null)
  }))
  const recent = {}
  const clamp = (x) => Math.max(0, Math.min(1, x))
  const rng = (a, b) => a + (b - a) * Math.random()
  function smooth(param, value, t = 0.055) {
    param.setTargetAtTime(value, ctx.currentTime, t)
  }
  function gain(to, value = 1) {
    const g = ctx.createGain()
    g.gain.value = value
    g.connect(to)
    return g
  }
  function filter(to, type, hz, q = 0.7) {
    const f = ctx.createBiquadFilter()
    f.type = type
    f.frequency.value = hz
    f.Q.value = q
    f.connect(to)
    return f
  }
  function oscillator(to, type, freq) {
    const osc = ctx.createOscillator()
    osc.type = type
    osc.frequency.value = freq
    osc.connect(to)
    return osc
  }
  function invisible() {
    if (!ctx) return
    if (document.hidden) ctx.suspend().catch(() => {})
    else if (ctx.state !== 'running') ctx.resume().catch(() => {})
  }
  // Keep the automation independent of the render loop. The pause menu can
  // freeze simulation updates, and still silence movement and music immediately.
  function mix() {
    if (!ctx) return
    smooth(fx.gain, soundOn ? 0.84 : 0, 0.012)
    smooth(sceneFx.gain, soundOn && !paused && !busted ? 0.84 : 0, 0.015)
    smooth(eq.frequency, paused ? 950 : 18500, 0.08)
    smooth(score.gain, musicOn && !busted ? (paused ? 0.47 : 1) : 0, musicOn ? 0.09 : 0.018)
    for (const [i, t] of tracks.entries()) {
      smooth(t.gain.gain, chase === !!i ? t.level : 0, i ? 0.12 : 0.21)
      if (t.source) smooth(t.source.playbackRate, busted ? 0.17 : 1, busted ? 0.12 : 0.025)
    }
  }
  function noiseLoop(hz, q, type = 'bandpass') {
    const amp = gain(sceneFx, 0),
      f = filter(amp, type, hz, q)
    const s = ctx.createBufferSource()
    s.buffer = noise
    s.loop = true
    s.connect(f)
    s.start(0, rng(0, noise.duration))
    return { amp: amp.gain, freq: f.frequency }
  }
  function toneLoop(freq, type) {
    const amp = gain(sceneFx, 0),
      s = oscillator(amp, type, freq)
    s.start()
    return { amp: amp.gain, freq: s.frequency }
  }
  async function soundtrack(t) {
    try {
      const bytes = await t.bytes
      if (!bytes) return
      const s = ctx.createBufferSource()
      s.buffer = await ctx.decodeAudioData(bytes)
      s.loop = true
      s.connect(t.gain)
      s.start()
      t.source = s
    } catch (_) {
      /* Devices without an MP3 decoder can still play with effects. */
    }
  }
  function unlock() {
    if (!ctx) {
      const Audio = window.AudioContext || window.webkitAudioContext
      if (!Audio) return
      try {
        ctx = new Audio({ latencyHint: 'interactive' })
      } catch (_) {
        return
      }
      master = ctx.createDynamicsCompressor()
      master.threshold.value = -9
      master.knee.value = 6
      master.ratio.value = 6
      master.attack.value = 0.002
      master.release.value = 0.16
      master.connect(ctx.destination)
      fx = gain(master)
      sceneFx = gain(master)
      eq = filter(master, 'lowpass', 18500, 0.6)
      score = gain(eq, 0)
      for (const t of tracks) {
        t.gain = gain(score, 0)
        soundtrack(t)
      }
      noise = ctx.createBuffer(1, ctx.sampleRate * 3, ctx.sampleRate)
      const samples = noise.getChannelData(0)
      for (let i = 0; i < samples.length; i++) samples[i] = Math.random() * 2 - 1
      surf = noiseLoop(680, 0.58, 'lowpass')
      wind = noiseLoop(200, 0.42)
      tires = noiseLoop(1080, 1.1)
      brake = noiseLoop(1850, 1.55)
      siren = toneLoop(600, 'triangle')
      squeal = toneLoop(1240, 'sine')
      document.addEventListener('visibilitychange', invisible)
      mix()
    }
    if (ctx.state !== 'running') ctx.resume().catch(() => {})
  }

  // Short virtual instruments. Pitch paths use positive, exponentially spaced
  // frequencies. The endpoint fades all the way out before disconnecting.
  function env(to, start, dur, peak, attack = 0.004, hold = 0.04) {
    const g = gain(to, 0),
      p = g.gain
    p.setValueAtTime(0, start)
    p.linearRampToValueAtTime(peak, start + attack)
    p.linearRampToValueAtTime(peak * 0.85, start + attack + hold * dur)
    p.exponentialRampToValueAtTime(0.00001, start + dur)
    return g
  }
  function glide(p, start, dur, path) {
    p.setValueAtTime(path[0], start)
    for (let i = 1; i < path.length; i++)
      p.exponentialRampToValueAtTime(path[i], start + (dur * i) / (path.length - 1))
  }
  function note(path, dur, v, delay = 0, type = 'sine', hold = 0.05, to = fx, attack = 0.004) {
    const start = ctx.currentTime + delay
    const g = env(to, start, dur, v, attack, hold)
    const o = oscillator(g, type, path[0])
    glide(o.frequency, start, dur, path)
    o.start(start)
    o.stop(start + dur + 0.005)
  }
  function burst(path, dur, v, delay = 0, q = 1, attack = 0.002, to = fx) {
    const start = ctx.currentTime + delay
    const g = env(to, start, dur, v, attack, 0.045)
    const f = filter(g, 'bandpass', path[0], q)
    const b = ctx.createBufferSource()
    b.buffer = noise
    b.connect(f)
    glide(f.frequency, start, dur, path)
    b.start(start, Math.random() * (noise.duration - dur), dur)
  }
  function bell(base, vol, delay) {
    burst([5100, 1200], 0.038, vol * 0.87, delay, 1.5)
    // Inharmonic partials and a second strike just after the first.
    for (const [ratio, level, dur] of [
      [1, 1, 0.68],
      [1.006, 0.48, 0.39],
      [2.49, 0.25, 0.32],
      [3.73, 0.16, 0.14]
    ]) {
      note([base * ratio], dur, vol * level, delay, 'sine', 0.006, fx, 0.001)
    }
  }
  function honk(pitch, delay, len, mul = 1) {
    const nose = filter(fx, 'bandpass', pitch * 3.1, 2)
    const path = [0.82, 1.17, 1.14, 1.08, 0.78, 0.48].map((r) => pitch * r)
    note(path, len, 0.34 * mul, delay, 'sawtooth', 0.51, nose, 0.015)
    note(
      path.map((r) => r * 0.972),
      len,
      0.09 * mul,
      delay,
      'triangle',
      0.5,
      fx,
      0.012
    )
    burst([1550, 670], len, 0.1 * mul, delay, 1.8, 0.02)
  }
  function thump(pitch, vol) {
    note([pitch, pitch * 0.4, 48, 31], 0.25, vol, 0, 'triangle', 0.12)
    burst([2450, 500, 180], 0.18, vol * 0.82, 0, 0.5)
  }
  function play(event) {
    if (!ctx || !soundOn) return
    const now = ctx.currentTime
    if (now - (recent[event] ?? -1) < (event === 'crash' ? 0.22 : 0.045)) return
    recent[event] = now
    switch (event) {
      case 'kick':
        burst([270, 1800, 3200, 430], 0.215, 0.48, 0, 0.7, 0.06)
        note([220, 72, 38], 0.17, 0.12, 0.005, 'sine', 0.13)
        break
      case 'hit':
        thump(rng(210, 300), 0.62)
        burst([6400, 2300, 600], 0.15, 0.41, 0.029, 1.2)
        honk(rng(260, 375), 0.065, 0.27)
        note([560, 1460, 830, 245, 105], 0.87, 0.065, 0.11, 'sine', 0.5)
        break
      case 'steal':
        thump(330, 0.36)
        honk(rng(245, 300), 0.035, 0.22, 0.85)
        bell(1440, 0.15, 0.16)
        bell(1870, 0.115, 0.249)
        burst([1200, 5080, 395], 0.48, 0.16, 0.17, 0.92, 0.08)
        break
      case 'bust':
        thump(185, 0.55)
        honk(233, 0.05, 0.32, 1.14)
        honk(182, 0.33, 0.67, 1.1)
        burst([5000, 170], 0.68, 0.29, 0.01, 1.5)
        break
      case 'escape':
        burst([770, 4750, 510], 0.62, 0.2, 0, 0.72, 0.11)
        bell(1220, 0.13, 0.035)
        bell(1850, 0.12, 0.138)
        break
      case 'boost':
        burst([195, 2320, 320], 0.63, 0.39, 0, 0.61, 0.1)
        note([49, 104, 166, 380], 0.51, 0.18, 0, 'triangle', 0.27)
        break
      case 'crash':
        thump(184, 0.53)
        for (let i = 0; i < 4; i++) {
          burst([rng(1250, 4500), 380], 0.19, 0.27 - i * 0.04, 0.053 * i, 1.2)
          note([rng(770, 1350), 115], 0.107, 0.067 - i * 0.01, 0.053 * i, 'triangle')
        }
        break
      case 'bell':
        bell(1210, 0.133, 0)
        bell(1280, 0.106, 0.089)
        break
      case 'select':
        note([410, 900], 0.105, 0.095, 0, 'sine', 0.06)
        break
      case 'splash':
        burst([210, 2600, 460], 0.82, 0.48, 0, 0.48, 0.06)
        for (let i = 0; i < 13; i++) {
          const pitch = rng(220, 680)
          note([pitch, pitch * rng(1.4, 3)], 0.125, 0.04, 0.07 + rng(0, 0.52))
        }
        break
      case 'pickup':
        note([630, 1710, 1800], 0.21, 0.108, 0, 'sine', 0.16)
        bell(1910, 0.059, 0.085)
        break
      case 'warn':
        note([540, 1220, 660], 0.28, 0.065, 0, 'triangle', 0.66)
        note([570, 1340, 610], 0.25, 0.058, 0.219, 'triangle', 0.63)
        break
    }
  }
  function update(
    dt,
    { speed = 0, boost, brake: braking, heat = 0, danger = 0, paused: p, busted: b, sand }
  ) {
    if (!ctx) return
    if (chase !== heat > 0 || paused !== !!p || busted !== !!b) {
      chase = heat > 0
      paused = !!p
      busted = !!b
      if (chase) alarm = 0
      mix()
    }
    if (paused || busted || !soundOn || ctx.state !== 'running') return
    const t = ctx.currentTime
    if (t - lastMove < 0.016) return
    const elapsed = Math.min(0.1, t - lastMove)
    lastMove = t
    const v = Math.abs(speed),
      k = clamp(v / 18)
    const skid = braking && speed > 1
    cycle += v * elapsed
    const tide = (1 + Math.sin(t * 0.73 + Math.sin(t * 1.4))) * 0.5
    smooth(surf.amp, (0.027 + 0.034 * tide) * (sand ? 2.2 : 1))
    smooth(surf.freq, 420 + 510 * tide)
    smooth(wind.amp, 0.008 + 0.14 * k * k + (boost ? 0.128 : 0))
    smooth(wind.freq, 145 + k * 398 + (boost ? 270 : 0) + 32 * Math.sin(t * 2))
    smooth(tires.amp, k * (sand ? 0.195 : 0.105) * (1 + 0.17 * Math.sin(cycle * 2.6)))
    smooth(tires.freq, (sand ? 420 : 970) + 310 * k)
    smooth(brake.amp, skid ? 0.22 * k : 0, 0.022)
    smooth(squeal.amp, skid && !sand ? 0.03 * k * (1 + Math.sin(cycle * 2.4) * 0.56) : 0, 0.022)
    smooth(squeal.freq, 907 + v * 33 + 105 * Math.sin(cycle * 2.48), 0.016)
    if (skid && !brakeHeld && v > 4) burst([3700, 1480, 875], 0.31, 0.19, 0, 1.46, 0.009, sceneFx)
    brakeHeld = skid
    if (v > 0.65 && t >= nextTooth) {
      nextTooth = t + Math.max(0.047, 0.61 / v)
      burst([3100, 1170], 0.026, 0.056 + 0.027 * k, 0, 1.2, 0.001, sceneFx)
      if (t >= nextChirp) {
        nextChirp = t + Math.max(0.197, 2.5 / v)
        note([rng(420, 560), 110], 0.068, 0.037, 0, 'triangle', 0.07, sceneFx)
      }
    }
    if (chase) {
      alarm += elapsed
      const urgent = clamp(danger)
      const phase = alarm % 6
      const gain = phase < 2.55 ? 1 : phase > 4.7 ? 0.41 : 0
      smooth(siren.amp, (gain + 0.32 * urgent) * (0.019 + heat * 0.003 + 0.046 * urgent), 0.086)
      smooth(siren.freq, 860 + 268 * Math.sin(alarm * (phase < 2.55 ? 6 : 15.8)), 0.024)
    } else {
      smooth(siren.amp, 0, 0.15)
      if (t > nextBird && k < 0.7) {
        nextBird = t + rng(11, 26)
        const base = rng(990, 1320)
        for (let i = 0; i < 2; i++)
          note(
            [base * 0.73, base * 1.21, base, base * 0.69],
            0.49,
            0.017 - i * 0.005,
            0.28 * i,
            'triangle',
            0.35,
            sceneFx,
            0.056
          )
      }
    }
  }
  return {
    unlock,
    update,
    play,
    setMusic(enabled) {
      musicOn = !!enabled
      mix()
    },
    setSound(enabled) {
      soundOn = !!enabled
      mix()
    }
  }
}
