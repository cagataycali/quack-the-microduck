// dashboard.mjs: what the docs recorders (scenes.mjs, clips.mjs) share: a fresh dashboard with a simulated duck.
import { spawn } from 'node:child_process'
import { cpSync, existsSync, mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

export const ROOT = new URL('../..', import.meta.url).pathname
const PYTHON = join(ROOT, '.venv/bin/python')

export const sleep = ms => new Promise(done => setTimeout(done, ms))

// Starts one as `make start` does, on a port, with its data in a fresh folder that stop() removes.
// The arena's public model files are copied in from your own (.data/local/arena) when you have them.
export async function dashboard(port) {
  const data = mkdtempSync(join(tmpdir(), 'duck-scene-'))
  const arena = join(ROOT, '.data/local/arena')
  if (existsSync(arena)) cpSync(arena, join(data, 'local/arena'), { recursive: true })
  const { DUCK_ORIGIN, DUCK_OWNER_TOKEN, ...env } = process.env
  const server = spawn(PYTHON, ['-m', 'app', '--port', String(port)], {
    cwd: ROOT,
    env: { ...env, DUCK_DATA: data },
    stdio: ['ignore', 'pipe', 'ignore'],
  })
  let said = ''
  server.stdout.on('data', text => (said += text))
  const url = `http://127.0.0.1:${port}`
  for (let i = 0; i < 120; i++) {
    if (
      await fetch(url + '/api/health').then(
        r => r.ok,
        () => false,
      )
    )
      break
    await sleep(250)
  }
  return {
    url,
    /** The link that signs in. */
    start: said.match(/http\S+#start=\S+/)[0],
    /** For requests beside the page. */
    headers: { Authorization: 'Bearer ' + readFileSync(join(data, 'local/owner-token'), 'utf8') },
    stop() {
      server.kill()
      rmSync(data, { recursive: true, force: true })
    },
  }
}
