// preview.mjs: what the docs recorders (scenes.mjs, clips.mjs) share: a fresh local preview of the dashboard.
import { spawn } from 'node:child_process'
import { cpSync, existsSync, mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

export const ROOT = new URL('../..', import.meta.url).pathname
const PYTHON = join(ROOT, '.venv/bin/python')

export const sleep = ms => new Promise(done => setTimeout(done, ms))

// Starts the dashboard's local preview (make demo) on a port, with its data in a fresh folder that stop() removes.
// The arena's public model files are copied in from your own preview (.data/preview/arena) when you have them.
export async function preview(port) {
  const data = mkdtempSync(join(tmpdir(), 'duck-scene-'))
  const arena = join(ROOT, '.data/preview/arena')
  if (existsSync(arena)) cpSync(arena, join(data, 'preview/arena'), { recursive: true })
  const server = spawn(PYTHON, ['-m', 'app', '--preview', '--port', String(port)], {
    cwd: ROOT,
    env: { ...process.env, DUCK_DATA: data },
    stdio: 'ignore',
  })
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
    stop() {
      server.kill()
      rmSync(data, { recursive: true, force: true })
    },
  }
}
