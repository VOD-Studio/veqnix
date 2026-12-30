const active = new WeakMap(), TAU = 2 * Math.PI
const clamp = n => Math.min(1, Math.max(0, n))
const ease = n => 1 - (1 - clamp(n)) ** 3
const palette = ['#fb577e','#ffad27','#ffd643','#20c995','#4599ff','#9864ff','#fc71dc']
const heart = new Path2D('M0 9 C-3 6 -12 0 -9 -6 Q-5 -12 0 -6 Q5 -12 9 -6 C12 0 3 6 0 9Z')
const star = new Path2D('M0 -11 Q1 -1 9 0 Q1 1 0 11 Q-1 1 -9 0 Q-1 -1 0 -11Z')
const drop = new Path2D('M0 -10 C-3 -5 -11 7 0 8 C11 7 3 -5 0 -10Z')
const petal = new Path2D('M0 9 Q-10 4 -6 -9 L-1 -6 L1 -10 Q10 -4 0 9Z')
const moon = new Path2D('M4 -10 A11 11 0 1 0 10 5 A10 10 0 0 1 4 -10Z')
const music = new Path2D('M-6 6 V-7 L7 -11 V3 H5 V-6 L-4 -3 V6Z M-4 6 a4 3 -20 1 1 -8 2 a4 3 -20 1 1 8 -2 M7 3 a4 3 -20 1 1 -8 2 a4 3 -20 1 1 8 -2')
const steam = new Path2D('M-3 7 Q-11 9 -9 2 C-16 -3 -9 -9 -5 -7 C-3 -14 5 -11 6 -6 C14 -6 14 4 8 4 Q8 10 0 8 L-6 13Z')

export const playFX = (host, anchor, kind) => {
  active.get(host)?.()
  const counts = {fireworks:0, confetti:96, love:28, speed:31, music:9, sleep:8, steam:10, tears:25, sparkle:21, petals:40}
  if (!anchor || !Object.hasOwn(counts, kind)) return () => {}
  const canvas = host.ownerDocument.createElement('canvas')
  canvas.setAttribute('aria-hidden','true')
  canvas.style.cssText = 'position:absolute;inset:0;display:block;width:100%;height:100%;pointer-events:none;z-index:20'
  host.append(canvas)
  const ctx = canvas.getContext('2d'), width = host.clientWidth, height = host.clientHeight
  if (!ctx) { canvas.remove(); return () => {} }
  const px = Math.min(2, host.ownerDocument.defaultView.devicePixelRatio || 1)
  canvas.width = Math.ceil(width * px)
  canvas.height = Math.ceil(height * px)
  ctx.scale(px, px)
  ctx.lineCap = 'round'
  const small = Math.min(width,height) <= 199
  const particles = Array.from({length: Math.ceil(counts[kind] * (small ? .58 : 1))}, (_,i) => ({
    i, sign: i%2 ? 1 : -1, color: palette[i%7], a: Math.random(), b: Math.random(), c: Math.random()
  }))
  const rockets = kind !== 'fireworks' ? [] : [.35,.65,.51].slice(0,small ? 2 : 3).map((x,i) => ({
    x:width*x, y:height*[.31,.45,.22][i], start:i * .36,
    sparks: Array.from({length:small ? 22:54}, (_,j) => {
      const angle = TAU * (j + .55*Math.random()) / (small ? 22:54)
      const radius = Math.min(width,height) * (.08 + .2 * Math.random())
      return {vx: Math.cos(angle) * radius, vy: Math.sin(angle) * radius, color:palette[(2*i + j%3)%7]}
    })
  }))
  let id, start
  const stop = () => {
    cancelAnimationFrame(id)
    if (active.get(host) === stop) active.delete(host)
    canvas.remove()
  }
  active.set(host,stop)
  const line = (x,y,x1,y1,size,color) => {
    ctx.strokeStyle = color
    ctx.lineWidth = size
    ctx.beginPath()
    ctx.moveTo(x,y)
    ctx.lineTo(x1,y1)
    ctx.stroke()
  }
  function shape(path,x,y,size,angle,color,border = 'white') {
    if (size < .01) return
    ctx.save()
    ctx.translate(x,y)
    ctx.rotate(angle)
    ctx.scale(size,size)
    ctx.fillStyle = color
    ctx.strokeStyle = border
    ctx.lineWidth = 1.8
    ctx.lineJoin = 'round'
    ctx.stroke(path)
    ctx.fill(path)
    if (path === heart || path === drop) line(-4,-2,-3,-4,2,'#ffffffb3')
    ctx.restore()
  }
  function draw(now) {
    start ??= now
    const t = (now-start)/1000
    const r = canvas.getBoundingClientRect(), box = anchor.getBoundingClientRect()
    if (!r.width || !r.height || !anchor.isConnected || t > 2.42) return stop()
    const x = (box.left+box.width/2-r.left)*width/r.width
    const y = (box.top+box.height/2-r.top)*height/r.height
    const s = Math.min(Math.max(small ? .34 : .62,box.width * width/r.width / 98),1.4,Math.min(width,height)/131)
    const inward = x < width/2 ? 1 : -1
    const fade = clamp((2.4-t)*2.4)
    ctx.clearRect(0,0,width,height)
    if (kind === 'fireworks') {
      ctx.globalAlpha = .46 * Math.min(fade,ease(t*2))
      const bg = ctx.createRadialGradient(width/2,height*.32,0,width/2,height*.32,Math.max(width,height)*.65)
      bg.addColorStop(0,'#1b255f')
      bg.addColorStop(1,'#21285700')
      ctx.fillStyle = bg
      ctx.fillRect(0,0,width,height)
      for (const rocket of rockets) {
        const {x:bx,y:by,start:delay,sparks} = rocket
        const age = t-delay
        if (age < 0) continue
        if (age < .44) {
          for (let j=0;j<12;j++) {
            const u = clamp((age - j*.012)/.44)
            ctx.globalAlpha = 1-j/12
            const xx = x+(bx-x)*u, yy = y+(by-y)*u-34*s*4*u*(1-u)
            line(xx,yy,xx+.1,yy,Math.max(1,(7-.5*j)*s),'#ffbf38')
            if (!j) line(xx,yy,xx+.1,yy,4*s,'white')
          }
        } else {
          const u = (age-.44)/1.2
          if (u>1) continue
          const v = ease(u), last = ease(u-.055)
          for (const {vx,vy,color} of sparks) {
            const xx = bx+vx*v, yy = by+vy*v+38*s*u*u
            ctx.globalAlpha = clamp(2.1*(1-u))*fade
            line(bx+vx*last,by+vy*last+38*s*(u-.055)**2,xx,yy,Math.max(1,s*(4-2*u)),color)
            line(xx,yy,xx+.1,yy,Math.max(1,2*s),'#fff6cc')
          }
          shape(star,bx,by,3*s*(1-5*u),0,'#ffe353')
        }
      }
    }
    if (kind === 'love') {
      ctx.globalAlpha = clamp((1.18-t)*2.4)
      const pop = ease(t*6) * (1-.33*Math.sin(t*21)*Math.exp(-t*3))
      shape(heart,x+inward*50*s,y-(32+37*t)*s,2.6*s*pop,-.21,'#ff315f')
    }
    for (const {i,sign,color,a,b,c} of particles) {
      const quick = kind === 'speed' || kind === 'confetti' || kind === 'tears'
      const u = (t - a * (quick ? .32 : .99)) / ((quick ? .73 : 1) + .53*b)
      if (u<0 || u>1) continue
      const p = TAU*c, wave = Math.sin(u*7+p), v = ease(u)
      const k = s*(.53+.54*b), distance = (30+57*b)*s
      ctx.globalAlpha = Math.min(fade,clamp((1-u)*3.1),ease(u*8))
      switch(kind){
        case 'confetti': {
          ctx.save()
          ctx.globalAlpha*=.29+.71*ease(u*2)
          ctx.translate(x+(c-.5)*Math.min(490*s,width)*1.55*v, y+s*((-(160+390*b))*u+610*u*u))
          ctx.rotate(p+u*8)
          ctx.fillStyle = color
          ctx.fillRect(-3*k,-7*k,6*k,14*k*Math.cos(p+u*14))
          ctx.restore()
          break
        }
        case 'love':
        case 'petals': {
          const pet = kind==='petals'
          const burst = !pet && i%2
          const xx = burst ? x+sign*s*v*(30+c*105) : x + (width*c-x)*ease(u*3)+s*wave*16
          const yy = burst ? y-s*(42+120*b)*u : y + (-15-y)*ease(u*4) + (height+35)*u*u
          shape(pet?petal:heart,xx,yy,k*(pet ? .76 : .94),wave*.48+(pet?u*5:0),
            (pet ? ['#ff99c4','#ffccdd','#ff82ad'] : ['#ff4064','#ff8ead','#fa427f'])[i%3])
          break
        }
        case 'speed': {
          const angle = TAU*(i+b*.75)/particles.length, dx = Math.cos(angle), dy = Math.sin(angle)
          const end = (40+v*(56+45*b))*s, tail = end - 36*k*Math.sin(Math.PI*u)
          if (i%5) line(x+dx*tail,y+dy*tail,x+dx*end,y+dy*end,3.3*k,i%2?'#ffb02d':'#477aff')
          else shape(star,x+dx*end,y+dy*end,1.3*k,u,'#ffcf28')
          break
        }
        case 'sleep':
        case 'music': {
          const dir = x>width*.33 && x<width*.67 ? sign : inward
          const xx = x+dir*s*(34+46*u+wave*12)+(c-.5)*54*s
          const yy = y-s*(15+u*(74+66*b))
          if (kind === 'music') shape(music,xx,yy,1.1*k,.44*wave,color)
          else if (i%3===0) {
            ctx.save()
            ctx.translate(xx,yy)
            ctx.rotate(.23*wave)
            ctx.font = 'bold '+(24*k)+'px sans-serif'
            ctx.strokeStyle='white'
            ctx.lineWidth=3*k
            ctx.strokeText(i%2?'z':'Z',0,0)
            ctx.fillStyle='#7779eb'
            ctx.fillText(i%2?'z':'Z',0,0)
            ctx.restore()
          } else shape(i%4===1?moon:star,xx,yy,k*.85,wave*.23,'#ffce41')
          break
        }
        case 'steam':
          shape(steam,x+sign*s*(26+39*u+wave*6),y-s*(24+83*u),k*(.65+u),sign*.46,'#fdfcff','#dea6a4')
          break
        case 'tears': {
          const vx = sign*(46+83*c)
          shape(drop,x+s*(sign*17+vx*u),y+s*(-9-81*b*u+202*u*u),k*.73,Math.atan2(-vx,404*u-81*b),'#4abaff')
          break
        }
        case 'sparkle':
          shape(star,x+Math.cos(p)*distance,y+Math.sin(p)*distance-18*s*u,
            k*(.6+.86*Math.sin(Math.PI*u)),u*1.12,i%3?'#ffca31':'#7a90fc')
      }
    }
    id = requestAnimationFrame(draw)
  }
  id = requestAnimationFrame(draw)
  return stop
}
