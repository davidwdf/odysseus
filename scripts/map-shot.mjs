// **Drive a real headless Chrome and look at the map** — the only harness in this repo that paints one.
//
// WHY IT HAD TO EXIST
// `docs/07` carried *"nothing exercises a map's markers or its camera, on either map screen"* as an open
// row for months, and the reason is that both of the harnesses we had are structurally blind to a map:
//
//  · **jsdom** lays nothing out and has no WebGL, so `MapView` catches `GPUInitializationError`, leaves
//    its host empty, and never calls `onReady`. Every painter is correctly a no-op and every suite is
//    correctly green.
//  · **The extension-driven browser tab is `hidden`**, so it never runs a frame — no `requestAnimationFrame`,
//    therefore no MapLibre `load`, therefore no markers and no camera, ever.
//
// So "the map works" was, until ADR-189, a claim with nothing behind it. Writing this found **three**
// defects that had all shipped, and every one of them looked perfect in both harnesses above: the Lands
// Department credit missing from two screens, a map layer computed to **nought pixels tall**, and screens
// painting an opaque background over it. The first is a licence breach and the other two mean nobody had
// ever actually seen the thing.
//
// HOW TO USE IT
//   pnpm dev                  # in another terminal — it drives the real app against the real edge
//   pnpm map:shot <url> [out.png]
//   pnpm map:shot http://localhost:8082/ /tmp/home.png
//
// Inside the page script, `__press(JSON.stringify({x, y}))` performs a **trusted** click at a viewport
// point — which is the only honest way to ask "can a rider reach this": `el.click()` skips hit-testing
// and fires through `pointer-events: none`. `__drag(JSON.stringify({x, y, dx, dy}))` is a **trusted** drag —
// the only way to move a MapLibre camera, since it ignores untrusted synthetic events. Await a tick
// after calling it.
//
// A third argument is a JS expression body evaluated in the page (with top-level `await`); its return
// value is printed as JSON alongside any console errors. `--enable-unsafe-swiftshader` is what gives a
// headless Chrome a WebGL2 context at all; without it MapLibre throws exactly as it does on a blocklisted
// GPU, which is a different thing worth knowing and not what this is for.
//
// It is **not** part of `pnpm test` and should not become so: it needs a browser on the machine and a dev
// server on a port, which is the same reason `pnpm dev:edge` is not a test either. What it is for is the
// moment a change touches the map, and the honest answer to "did you look at it".

import { spawn } from 'node:child_process'
import { mkdtempSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

const CHROME = '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'
const PORT = 9333
const url = process.argv[2]
const shotPath = process.argv[3]
const script = process.argv[4] ?? 'return null'
if (!url) {
  console.error('usage: pnpm map:shot <url> [out.png] ["<js body>"]')
  process.exit(2)
}

const profile = mkdtempSync(join(tmpdir(), 'nbhk-cdp-'))
const chrome = spawn(
  CHROME,
  [
    '--headless=new',
    `--remote-debugging-port=${PORT}`,
    `--user-data-dir=${profile}`,
    '--enable-unsafe-swiftshader',
    '--use-gl=angle',
    '--use-angle=swiftshader',
    '--window-size=430,932',
    '--no-first-run',
    '--disable-extensions',
    'about:blank',
  ],
  { stdio: ['ignore', 'pipe', 'pipe'] },
)

const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

async function endpoint() {
  for (let i = 0; i < 60; i++) {
    try {
      const list = await fetch(`http://127.0.0.1:${PORT}/json/list`).then((r) => r.json())
      const page = list.find((t) => t.type === 'page')
      if (page) return page.webSocketDebuggerUrl
    } catch {}
    await sleep(250)
  }
  throw new Error('chrome never came up')
}

const ws = new WebSocket(await endpoint())
await new Promise((r) => {
  ws.onopen = r
})
let id = 0
const pending = new Map()
ws.onmessage = (e) => {
  const msg = JSON.parse(e.data)
  if (msg.id && pending.has(msg.id)) {
    pending.get(msg.id)(msg)
    pending.delete(msg.id)
  }
}
const send = (method, params = {}) =>
  new Promise((res) => {
    const n = ++id
    pending.set(n, res)
    ws.send(JSON.stringify({ id: n, method, params }))
  })

const logs = []
await send('Runtime.enable')
await send('Page.enable')
ws.addEventListener('message', (e) => {
  const m = JSON.parse(e.data)
  if (m.method === 'Runtime.consoleAPICalled')
    logs.push(
      `${m.params.type}: ${m.params.args.map((a) => a.value ?? a.description ?? '').join(' ')}`,
    )
  if (m.method === 'Runtime.exceptionThrown')
    logs.push(
      `EXCEPTION: ${m.params.exceptionDetails.exception?.description ?? m.params.exceptionDetails.text}`,
    )
})

// A fresh headless profile denies geolocation, so Home has no board and correctly asks for no map.
// Grant it and stand the rider in Mong Kok — the interchange the axis was measured at.
await send('Browser.grantPermissions', {
  origin: 'http://localhost:8082',
  permissions: ['geolocation'],
})
await send('Emulation.setGeolocationOverride', {
  latitude: 22.3193,
  longitude: 114.1694,
  accuracy: 20,
})

await send('Page.navigate', { url })
await sleep(9000)

// **A real drag, as trusted input.** MapLibre binds to pointer events on its canvas and a synthetic
// `dispatchEvent` from page script is not trusted the same way — dragging is the one thing a page can
// ask for and cannot do to itself. `Input.dispatchMouseEvent` is the browser's own, so this is the only
// place in the repo that can answer "can a rider pan the map".
await send('Runtime.addBinding', { name: '__drag' })
await send('Runtime.addBinding', { name: '__press' })
ws.addEventListener('message', async (e) => {
  const m = JSON.parse(e.data)
  if (m.method !== 'Runtime.bindingCalled') return
  if (m.params.name === '__press') {
    // A **press at a point**, which is the only way to test that something is reachable. `el.click()`
    // dispatches straight at the element and skips hit-testing altogether, so it fires happily through
    // `pointer-events: none` — it would have called the dead action sheet healthy (ADR-190).
    const p = JSON.parse(m.params.payload)
    for (const type of ['mousePressed', 'mouseReleased'])
      await send('Input.dispatchMouseEvent', {
        type,
        x: p.x,
        y: p.y,
        button: 'left',
        clickCount: 1,
        buttons: type === 'mousePressed' ? 1 : 0,
      })
    return
  }
  if (m.params.name !== '__drag') return
  const { x, y, dx, dy } = JSON.parse(m.params.payload)
  await send('Input.dispatchMouseEvent', {
    type: 'mousePressed',
    x,
    y,
    button: 'left',
    clickCount: 1,
    buttons: 1,
  })
  for (let i = 1; i <= 6; i++)
    await send('Input.dispatchMouseEvent', {
      type: 'mouseMoved',
      x: x + (dx * i) / 6,
      y: y + (dy * i) / 6,
      button: 'left',
      buttons: 1,
    })
  await send('Input.dispatchMouseEvent', {
    type: 'mouseReleased',
    x: x + dx,
    y: y + dy,
    button: 'left',
    buttons: 0,
  })
})

const out = await send('Runtime.evaluate', {
  expression: `(async () => { ${script} })()`,
  awaitPromise: true,
  returnByValue: true,
})
console.log(
  JSON.stringify(
    {
      result: out.result?.result?.value ?? out.result?.exceptionDetails ?? null,
      logs: logs.filter((l) => /error|warn|EXCEPTION/i.test(l)).slice(0, 10),
    },
    null,
    1,
  ),
)

if (shotPath) {
  const shot = await send('Page.captureScreenshot', { format: 'png' })
  const { writeFileSync } = await import('node:fs')
  writeFileSync(shotPath, Buffer.from(shot.result.data, 'base64'))
  console.log(`wrote ${shotPath}`)
}

ws.close()
chrome.kill()
process.exit(0)
