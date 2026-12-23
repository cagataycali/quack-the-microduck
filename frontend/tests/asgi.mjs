import { spawn } from 'node:child_process'
import { once } from 'node:events'
import { existsSync } from 'node:fs'
import { createInterface } from 'node:readline'
import { fileURLToPath } from 'node:url'

export async function bridge(page, mode = 'preview') {
  const root = fileURLToPath(new URL('../../', import.meta.url))
  const python =
    process.env.PYTHON || (existsSync(root + '.venv/bin/python') ? '.venv/bin/python' : 'python3')
  const server = spawn(
    python,
    [
      'tests/browser_bridge.py',
      ...(mode === 'chat' ? ['--chat'] : []),
      ...(['live', 'independent'].includes(mode) ? ['--live'] : []),
      ...(![
        'preview',
        'monitor',
        'features',
        'gallery',
        'games',
        'navigation',
        'places',
        'suggestions',
      ].includes(mode)
        ? ['--' + (['lab', 'care', 'chat', 'memory'].includes(mode) ? 'lab' : 'owner')]
        : []),
    ],
    {
      cwd: root,
      stdio: ['pipe', 'pipe', 'inherit'],
    },
  )
  const lines = createInterface({ input: server.stdout, crlfDelay: Infinity })
  const sockets = new Map(),
    pending = new Map()
  let drives = 0
  let counter = 0,
    closing = false
  // What the server says while the page does not get it, see `late`.
  let held
  let ready
  const started = new Promise((resolve, reject) => {
    ready = resolve
    server.on('error', reject)
    server.on('exit', code => {
      if (closing) return
      const failure = new Error('ASGI bridge stopped (' + code + ')')
      for (const job of pending.values()) job.reject(failure)
      reject(failure)
    })
  })
  lines.on('line', line => {
    const packet = JSON.parse(line)
    if (packet.origin) return ready(packet)
    if (packet.socket) {
      const socket = sockets.get(packet.socket)
      if (held) return held.push(line)
      if (packet.closed) {
        sockets.delete(packet.socket)
        void socket?.close()
      } else socket?.send(packet.data ? Buffer.from(packet.data, 'base64') : packet.message)
      return
    }
    const job = pending.get(packet.id)
    pending.delete(packet.id)
    if (packet.error) {
      if (job) job.reject(new Error(packet.error))
      else console.error(packet.error)
    } else if (job) job.resolve(packet)
  })
  const send = data => {
    if (!closing) server.stdin.write(JSON.stringify(data) + '\n')
  }
  const rpc = data =>
    new Promise((resolve, reject) => {
      const id = ++counter
      pending.set(id, { resolve, reject })
      send({ id, ...data })
    })
  const { origin, owner } = await started

  async function attach(page) {
    await page.route('**/*', async route => {
      const req = route.request()
      const url = new URL(req.url())
      if (url.origin !== origin) return route.abort()
      const headers = await req.allHeaders()
      delete headers['accept-encoding']
      const r = await rpc({
        action: 'http',
        path: url.pathname + url.search,
        method: req.method(),
        headers,
        body: req.postDataBuffer()?.toString('base64') || '',
      })
      delete r.headers['content-encoding']
      delete r.headers['content-length']
      return route.fulfill({ status: r.status, headers: r.headers, body: Buffer.from(r.body, 'base64') })
    })
    await page.routeWebSocket(/\/ws(?:\/(?:video|voice|thinker))?(?:\?.*)?$/, async socket => {
      const key = 'socket-' + ++counter
      const url = new URL(socket.url())
      sockets.set(key, socket)
      const cookies = (await page.context().cookies(origin)).map(c => c.name + '=' + c.value).join('; ')
      send({ action: 'connect', key, cookies, path: url.pathname + url.search })
      socket.onMessage(message => {
        if (url.pathname === '/ws' && typeof message === 'string' && JSON.parse(message).action === 'drive')
          drives++
        send(
          typeof message === 'string'
            ? { action: 'send', key, message }
            : { action: 'send', key, data: message.toString('base64') },
        )
      })
      socket.onClose(() => {
        sockets.delete(key)
        send({ action: 'close', key })
        // The page waits for this before it connects again.
        void socket.close()
      })
    })
  }
  await attach(page)
  return {
    origin,
    owner,
    attach,
    drives: () => drives,
    // Hold back what the server says. The answer lets it through again.
    late: () => {
      held = []
      return () => {
        const waiting = held
        held = undefined
        waiting.forEach(line => lines.emit('line', line))
      }
    },
    camera: active => rpc({ action: 'camera', active }),
    bluetooth: on => rpc({ action: 'bluetooth', on }),
    fall: () => rpc({ action: 'fall' }),
    suggest: (duck, chips) => rpc({ action: 'suggest', duck, chips }),
    asked: async () => (await rpc({ action: 'asked' })).calls,
    telegram: message => rpc({ action: 'telegram', message }),
    state: async (duck = '') => (await rpc({ action: 'state', duck })).state,
    async close() {
      if (server.exitCode !== null) return
      const done = once(server, 'exit')
      send({ action: 'exit' })
      closing = true
      server.stdin.end()
      await done
    },
  }
}
