import type { Shell } from './model'

/** What the owner can switch on for a friend, besides driving. */
export type Feature =
  'talk' | 'voice' | 'teach' | 'map' | 'photos' | 'care' | 'runs' | 'agents' | 'settings' | 'log'
/** A friend of the owner. They share the duck, the agent and the conversation, as far as the owner switched it on. */
export type Guest = {
  name: string
  control: boolean
  features: Feature[]
  expires: number
  /** A language model answers in the chat, not the short commands. */
  model: boolean
  /** Who runs that model. */
  provider: string
}
export type Session = {
  authenticated: boolean
  has_keys: boolean
  name: string
  color: Shell
  guest: Guest | null
}
export type Generation = {
  levels: string[]
  output: number | null
  can_set_verbosity: boolean
  fast_supported: boolean
  tier: string
  effort: string
  verbosity: string
}
export type Provider = {
  generation: Generation
  id: string
  label: string
  model: string
  key: '' | 'optional' | 'required'
  has_key: boolean
  url: string | null
  region: string | null
}
type Site = {
  name: string
  id: string
  origin: string
  mode: Mode
  sounds: string[]
  lights: string[]
  with_posture: string[]
  reach: Reach
}
type Range = [low: number, high: number]
/** How far the duck's head and body go, from its model and its trained range, and its top walking speed. */
export type Reach = {
  head: Record<'yaw' | 'pitch' | 'roll' | 'neck', Range>
  body: Record<'height' | 'roll' | 'pitch', Range>
  speed: number
}
export type Settings = Site & {
  guest: Guest | null
  agent: { provider: string; options: Provider[] }
  personality: string
  agent_gestures: boolean
  agent_moves: boolean
  agent_camera: boolean
  /** Whether an NFC tag held to a duck's head starts an answer. */
  agent_tags: boolean
}

/** Without its settings for a friend who has neither Settings nor Agents. */
export type Access = Settings | (Site & { guest: Guest; agent?: undefined })
/** Whether this is there for whoever looks: always for the owner, for a friend when the owner switched it on. */
export const can = ({ guest }: Access, what: Feature) => !guest || guest.features.includes(what)
/** Whether it answers only the computer it runs on, so that no phone and no friend can reach it. */
export const homebound = ({ origin }: Site) => ['127.0.0.1', 'localhost'].includes(new URL(origin).hostname)
/** Whether the dashboard was updated since this page was opened. An open page would leave out everything new. */
export async function outdated() {
  const mine = document.querySelector('script[type="module"][src]')?.getAttribute('src')
  try {
    const now = await (await fetch('/', { cache: 'no-store' })).text()
    return !!mine && now.includes('type="module"') && !now.includes(`src="${mine}"`)
  } catch {
    return false
  }
}
/** Whether a language model answers whoever looks, not the short commands. */
export const clever = (cfg: Access) =>
  cfg.guest ? can(cfg, 'talk') && cfg.guest.model : cfg.agent?.provider !== 'local'

export type Mode = 'sim' | 'robot'
export type Move = {
  name: string
  label: string
  seconds: number
  about: string
  source: string

  trusted: boolean
  /** It lay on the floor in its rehearsal, also when it got up again. */
  tipped: boolean
  travel: number
  height: number
}

export type About = {
  id: string
  name: string
  color: Shell
  mode: Mode
  allow_motion: boolean
  version: { daemon_version?: string; api_version?: number }
  client_version: number
  // The id other ducks hear this one's Bluetooth beacon by. Null for a simulated duck or before it
  // says its serial.
  beacon?: number | null
  expressions: string[]
  moves: Move[]
}

// Another duck heard over Bluetooth, loudest first: signal strength in dBm and how long ago, in ms.
export type Heard = { id: number; rssi: number | null; age: number | null; singing: boolean }

export type Spot = [number, number]
export type GameName = 'ball' | 'laser' | 'solo' | 'theremin' | 'follow'

export type Playing = {
  ball?: {
    alone: boolean
    phase: string | null
    at: Spot | null
    r: number | null

    target: [number, number] | null
    kicks: number | null
    camera: string | null
  }
  laser?: { at: Spot | null; target: [number, number] | null; camera: string | null }
  theremin?: { hz: number | null; hand: number | null; note: string | null }
  solo?: object
  follow?: { target: [number, number] | null; what: string | null; camera: string | null }
  chorale?: { part: string | number | null; voices: number | null }
}
export type Pose = { x: number; y: number; yaw: number }
export type Place = { name: string; x: number; y: number }
/** What the camera recognised, and when last, in Unix seconds. An “obstacle” is what stood in the way of a trip. */
export type Sighting = {
  label: string
  x: number
  y: number
  last: number
  /** How often. Older dashboards do not tell. */
  seen?: number
}

export type Grid = {
  res_m: number
  origin: [number, number]
  width: number
  height: number
  cells: string
  keyframes: Pose[]
  pose?: Pose | null
}
type View<T> = {
  age?: number | null
  info?: Record<string, unknown>
  seen: T | null
  trouble: string | null
}
export type Sense = 'map' | 'depth' | 'pad' | 'updates' | 'diagnostics' | 'imu'
export type Progress = {
  component: string
  phase: string
  percent?: number
  detail?: string
  received: number
}

export type Live = {
  locomotion?: string | null
  updates?: { progress: Record<string, Progress>; error?: string }
  diagnostics?: Record<string, unknown>
  imu?: View<Record<string, unknown>>
  online: boolean
  error: string
  nearby?: Heard[]
  policy: string | null
  joints: number[] | null

  targets?: number[] | null
  velocities?: number[] | null
  currents_ma?: number[] | null
  readiness: { homed: boolean | null; enabled: boolean | null; sitting: boolean | null }
  head: number[] | null
  sim_pose: number[] | null

  sim_body: Body | null
  t: number
  loop: { hz: number; missed: number } | null
  move: { applied: number[]; requested: number[]; limited_by: string[]; source?: string } | null
  safety: { fallen: boolean; picked_up: boolean; limp: boolean; gravity: number[] } | null
  health: {
    healthy?: boolean
    reason?: string
    cpu_temp_c?: number
    cpu_throttle?: { level: number } | null
    motors?: { max_c: number; hottest?: string }
    battery?: { percent: number; volts: number }
  }
  seat: boolean | null
  /** Whether a real duck is on another network, so that the dashboard reaches it over the internet. */
  away: boolean
  games: GameName[]
  play: Playing

  sees: { label: string; box: [number, number, number, number]; score: number }[]
  /** What the finder sees: what somebody typed, or everything. Missing when no finder is set up. */
  found?: Found

  stance: { height: number; roll: number; pitch: number; open: number }
  light: { on: boolean; color: string; level: number } | null

  volume: number | null
  /** Whether a real duck glances around by itself while idle. Null for a simulated one. */
  glances: boolean | null
  /** The last NFC tag somebody held to it, or that is in its beak. */
  scanned?: {
    uid: string
    place: 'head' | 'beak'
    kind: 'text' | 'empty' | 'unreadable' | 'robot'
    records: { type: string; value: string }[]
    at: number
  } | null
  /** How far open the beak is (0 to 1), and whether it is shut on something. */
  beak?: { open: number | null; holds: boolean | null } | null
  petted: boolean

  sim_room: [number, number, number, number] | null

  map?: View<{ pose?: Pose; lost?: string; collecting: boolean; keyframes: number }> & {
    places?: Place[]
    route?: [number, number][]
    sightings?: Sighting[]
  }
  /** `at` has the place of each zone in the camera picture (0 to 1), or null when it is not in it. */
  depth?: View<{
    rows: number
    cols: number
    mm: (number | null)[]
    at?: ([number, number] | null)[] | null
  }>
  pad?: { imu?: View<Record<string, unknown>> } & View<{
    dropped?: number
    name: string
    held: string[]
    axes: Record<string, number>
    last: string
  }>
  camera: boolean

  collecting: boolean
  capture_error: boolean
  recording: number | null

  cue: [number, string] | null
  control: {
    epoch: number
    stamp: number
    /** Whoever looks may move it. */
    armed: boolean
    /** Its motion is off, for everybody. */
    paused: boolean
    /** Who else moves it now, and what comes after that. */
    by: string | null
    next: string[]
    driving: boolean
    blocked: string | null
    effect: string | null
    combo: { steps: string[]; at: number } | null
  }
}
export type Body = [number | null, number, number, number, number]
export type Found = {
  words: string[]
  state: 'looking' | 'ok' | 'unavailable'
  boxes: { label: string; box: [number, number, number, number] }[]
  age_ms: number | null
  /** The duck has moved since, so the boxes are not where the things are. */
  moved: boolean
}

export type Duck = About & Live

export type DuckSettings = {
  id: string
  name: string
  color: Shell
  mode: Mode
  host: string
  robot_id: string
  has_setup: boolean
  allow_motion: boolean
  locked: boolean
}
export type Friend = {
  id: number
  name: string
  ducks: string[]
  control: boolean
  features: Feature[]
  supervised: boolean
  hours: number
  joined: boolean
  expires: number
  seen: number
  online: boolean
}

export type Policy = {
  video: string
  slot: string
  mode: string
  id: string
  sha: string
  name: string
  label: string
  about: string
  author: string
  url: string
  likes: number
  official: boolean
  seconds: number | null
  seated: boolean
  command: number[]
  problem: string
}
export type Result = { id: string; name: string; ok: boolean; text: string }
export type Channel = 'chat' | 'voice' | 'telegram' | 'thinker' | 'mcp'
export type Row = {
  id: number
  ts: number
  kind: string
  parts?: Part[]
  actor: string
  text: string
  channel: Channel
  duck: string
}
export type VoiceOption = {
  id: string
  label: string
  model: string
  voice: string
  voices: string[]
  key: boolean
  has_key: boolean
}
type Service = { on: boolean; state: 'off' | 'starting' | 'on' | 'error'; error: string }
export type DuckAudio = {
  slug: string
  name: string
  paired: boolean
  listening: boolean
  recording: boolean
  connected: boolean
  active: boolean
  error: string
}
export type Note = {
  id: number
  ts: number
  text: string
  about: string
  confirmed: number
  channel: string
  duck: string
  important: boolean
  private: string
}
export type NotesPage = { notes: Note[]; found: number; total: number; page: number; more: boolean }
export type AgentsInfo = {
  model: boolean
  voice: {
    provider: string
    active: boolean
    error: string
    ready: boolean
    devices: DuckAudio[]
    options: VoiceOption[]
  }
  telegram: Service & {
    has_token: boolean
    username: string
    people: { id: number; name: string; owner: boolean }[]
    // Who wrote lately without being allowed.
    strangers: { id: number; name: string }[]
  }
  thinkers: Record<
    string,
    Service & {
      senses: boolean
      listening: boolean
      live: string
      video: boolean
      minutes: number
      gestures: boolean
      telegram: boolean
      photos: boolean
      speak: boolean
      thinking: boolean
      next: number
      last: string
      last_at: number
      /** What it told itself in its last turns, oldest first, and how the model came to that. */
      mind: Musing[]
      /** Whether it was ever on. The first time goes through its page, which says what it costs. */
      set_up?: boolean
      thoughts: Row[]
    }
  >
  // The newest ones. GET /api/notes has them all.
  notes: Note[]
  notes_total: number
  max_notes: number
  memory: {
    reflect: boolean
    reading: boolean
    last_at: number
    past: boolean
    piece: number
    pieces: number
    error: string
  }
}
export type Musing = { ts: number; plan: string; reasoning: string }
/** One turn of a Thinker, also while it still goes on. */
export type ThinkerTurn = {
  id: number
  ts: number
  plan: string
  over: boolean
  /** Its row in the conversation when it wrote something, or 0. */
  row: number
  parts: Part[]
}
export type KeyInfo = { id: string; label: string; created: number }
export type PhoneInfo = { id: string; name: string; created: number; seen: number }
export type Frame = { key: string; label: string }
type Tool = { id?: string; name: string; input?: string; images?: Frame[]; ms?: number }
export type ToolEvent = Tool & { type: 'tool'; ok: boolean; text: string }
export type CallPart = ToolEvent | (Tool & { type: 'tool_start' })
export type Part =
  | CallPart
  | { type: 'frames'; images: Frame[] }
  | { type: 'text'; text: string }
  | { type: 'reasoning'; text: string }
export type ChatEvent =
  | { type: 'error'; text: string; unsent?: boolean }
  | { type: 'busy' }
  /** Without a number for what no agent answered, such as Stop. */
  | { type: 'done'; id?: number }
  | Part

/** The dashboard did not take the message, so it is in no conversation. */
export class Unsent extends Error {}

export const err = (e: unknown) => (e instanceof Error ? e.message : 'Connection interrupted')
export const titleCase = (s: string) => s.charAt(0).toUpperCase() + s.slice(1).replaceAll('_', ' ')
export const nowLabel = (ts: number) =>
  new Date(ts * 1000).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
export const fmt = (value: number | null | undefined, unit = '', digits = 0) =>
  value == null || !Number.isFinite(value) ? '—' : value.toFixed(digits) + unit

const patience = (path: string) =>
  path.startsWith('moves') ? 150_000 : path.startsWith('firmware') ? 35_000 : 8000

async function request(path: string, body?: unknown, method?: string, signal?: AbortSignal) {
  const r = await fetch('/api/' + path, {
    method: method || (body === undefined ? 'GET' : 'POST'),
    headers: body === undefined ? {} : { 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body),
    signal: signal ?? AbortSignal.timeout(patience(path)),
  })
  if (r.status === 401 && !['auth/token', 'auth/status', 'auth/join'].includes(path))
    window.dispatchEvent(new Event('locked'))
  if (!r.ok) {
    const detail = (await r.json().catch(() => ({}))).detail
    throw new Error(typeof detail === 'string' ? detail : 'Request failed (' + r.status + ')')
  }
  return r
}
export async function api<T>(path: string, body?: unknown, method?: string): Promise<T> {
  return (await request(path, body, method)).json()
}

export type Answer<T> = { result: T; job?: undefined } | { job: string }

export async function settle<T>(duck: string, answer: Answer<T>): Promise<T> {
  while (answer.job !== undefined) answer = await api<Answer<T>>(`firmware/${duck}/jobs/${answer.job}`)
  return answer.result
}

export const tell = async <T>(duck: string, call: string, params: object = {}, peer = '') =>
  settle(duck, await api<Answer<T>>('firmware/' + duck, { call, params, peer }))

export const getUp = async (duck: string, peer = '') =>
  settle(
    duck,
    await api<Answer<{ accepted: boolean; reason: string }>>(`firmware/${duck}/get-up`, { peer }),
  )

export const fill = async (duck: string, slot: string, id: string, sha: string) =>
  settle(duck, await api<Answer<{ text: string }>>(`firmware/${duck}/slot`, { slot, id, sha }))

export async function ask(
  message: string,
  peer: string,
  picture: boolean,
  onEvent: (e: ChatEvent) => void,
) {
  const controller = new AbortController()
  const watchdog = () => window.setTimeout(() => controller.abort(), 60_000)
  let timer = watchdog()
  let reader: ReadableStreamDefaultReader<string> | undefined
  let buffer = ''
  try {
    const response = await request('chat/stream', { message, peer, picture }, 'POST', controller.signal)
    reader = response.body!.pipeThrough(new TextDecoderStream()).getReader()
    for (;;) {
      const { value, done } = await reader.read()
      window.clearTimeout(timer)
      timer = watchdog()
      if (done) throw new Error('Agent connection closed')
      buffer += value
      const lines = buffer.split('\n')
      buffer = lines.pop()!
      for (const line of lines) {
        if (!line) continue
        const event: ChatEvent = JSON.parse(line)
        if (event.type === 'busy') continue
        if (event.type === 'error') throw new (event.unsent ? Unsent : Error)(event.text)
        onEvent(event)
        if (event.type === 'done') return
      }
    }
  } finally {
    window.clearTimeout(timer)
    await reader?.cancel()
  }
}
