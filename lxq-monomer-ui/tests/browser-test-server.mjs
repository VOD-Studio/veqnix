import { once } from 'node:events'
import { randomInt } from 'node:crypto'
import { chromium } from 'playwright'
import { createServer } from 'vite'

export async function startBrowserTestServer(cacheName, browserOptions = {}) {
  const host = '127.0.0.1'
  const server = await createServer({
    cacheDir: `node_modules/.vite-browser-tests/${cacheName}`,
    server: { host, open: false, hmr: false },
    plugins: [{
      name: 'browser-test-no-backend',
      configResolved(config) {
        config.server.proxy = undefined
      }
    }]
  })
  try {
    // Use the dynamic port range explicitly. Some Windows hosts assign browser-blocked ports to listen(0).
    for (let attempt = 0; attempt < 8; attempt += 1) {
      try {
        const listening = once(server.httpServer, 'listening')
        server.httpServer.listen(randomInt(49152, 65536), host)
        await listening
        break
      } catch (error) {
        if (error.code !== 'EADDRINUSE' || attempt === 7) throw error
      }
    }
    const baseUrl = `http://${host}:${server.httpServer.address().port}`
    // launch: false 时不启动默认浏览器，由调用方自管（如 Document PiP 需要有头 Edge）
    if (browserOptions.launch === false) return { browser: null, server, baseUrl }
    const browser = await chromium.launch({
      headless: true,
      channel: process.env.LXQ_BROWSER_CHANNEL || undefined,
      executablePath: process.env.LXQ_BROWSER_EXECUTABLE || undefined,
      ...browserOptions
    })
    return { browser, server, baseUrl }
  } catch (error) {
    await server.close()
    throw error
  }
}
