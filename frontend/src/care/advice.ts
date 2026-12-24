import type { Duck } from '../api'

export type TopicId =
  | 'health'
  | 'power'
  | 'lifetime'
  | 'diagnostics'
  | 'moving'
  | 'recognition'
  | 'gamepad'
  | 'tags'
  | 'photos'
  | 'looks'
  | 'wifi'
  | 'account'
  | 'updates'
  | 'system'
  | 'services'
  | 'report'

type Part = {
  component: string
  installed?: string | null
  phase?: string
  healthy?: boolean
  reason?: string
}
type Os = {
  phase?: string
  progress?: number
  installed_build?: string | null
  available?: { version: string; build: string } | null
}
/** What was read from the robot so far. What is missing here is not guessed. */
export type Readings = {
  'robot.health'?: {
    healthy?: boolean
    degraded?: boolean
    reason?: string | null
    battery?: { percent: number } | null
    cpu_throttle?: { level: number } | null
    bus?: { missing?: number[] }
  }
  'update.status'?: Part[]
  'os.status'?: Os
  'system.services'?: { unit: string; state: string }[]
  'robot.policies'?: { slots: { slot: string; error?: string | null }[] }
  'net.status'?: { ssid?: string }
}
export const asked = [
  'robot.health',
  'update.status',
  'os.status',
  'system.services',
  'robot.policies',
  'net.status',
] as const

export type Advice = {
  /** `now` and `soon` mean the duck needs somebody. An `idea` can wait. */
  level: 'now' | 'soon' | 'idea'
  title: string
  text: string
  button?: string
  go?: TopicId | 'up' | 'retry' | 'edit'
}

const working = (phase: string | undefined) => !!phase && phase !== 'idle'
export const updating = (read: Readings) =>
  !!read['update.status']?.some(p => working(p.phase)) || working(read['os.status']?.phase)

/** Why the dashboard does not hear a duck, by the reason that the server gives. */
export const silent: Record<string, string> = {
  '': 'The dashboard cannot reach it. Is it switched on and near?',
  'Check the robot, LAN and setup code':
    'It does not answer. Is it switched on, and on the same network as the dashboard?',
  'Stale robot telemetry': 'It stopped answering. Is it still switched on and near its Wi-Fi?',
}

/**
 * What a person should know about the duck, the most urgent first. The same rules as in the phone apps, which do not
 * know about the list of networks yet.
 */
export function advise(
  duck: Duck,
  read: Readings,
  links: { radio: boolean; why: string; host: string; networks?: boolean },
) {
  const out: Advice[] = []
  const add = (...advice: Advice[]) => out.push(...advice)
  const { name, safety, readiness, health, control } = duck
  const real = duck.mode === 'robot'
  const busy = updating(read)
  if (busy)
    add({
      level: 'soon',
      title: name + ' is updating',
      text: 'Leave it switched on and on its charger. It goes on by itself, also when you close this.',
      button: 'See how far it is',
      go: working(read['os.status']?.phase) ? 'system' : 'updates',
    })
  if (!duck.online) {
    const { radio, host } = links
    if (real && !host)
      return [
        ...out,
        {
          level: 'now',
          title: name + ' has no address yet',
          text: 'Join it to your Wi-Fi over Bluetooth, then save the address it gets.',
          button: 'Set up Wi-Fi',
          go: 'wifi',
        },
      ] as Advice[]
    add({
      level: 'now',
      title: name + ' is offline',
      text: silent[duck.error] ?? duck.error,
      button: 'Check again',
      go: 'retry',
    })
    if (real && links.networks)
      add({
        level: 'idea',
        title: 'It is switched on',
        text: 'It tells its Wi-Fi networks, but its controls and camera do not answer. Give it a minute, then check again.',
        button: 'Look at its networks',
        go: 'wifi',
      })
    else if (real && radio)
      add({
        level: 'idea',
        title: 'Its settings still answer',
        text: 'Only the live link is down. Another app that shows its camera can hold it.',
        button: 'Look at its Wi-Fi',
        go: 'wifi',
      })
    else if (real)
      add({
        level: 'idea',
        title: 'Did its address change?',
        text: `The dashboard looks for it at ${host}.`,
        button: 'Check the address',
        go: 'edit',
      })
    return out
  }
  const body = read['robot.health']
  if (safety?.fallen && !control.effect && !control.combo)
    add({
      level: 'now',
      title: name + ' has fallen',
      text: 'It can stand up by itself when there is room around it.',
      button: 'Help it up',
      go: 'up',
    })
  const percent = body?.battery?.percent ?? health.battery?.percent
  if (real && percent != null && percent < 30)
    add({
      level: percent < 15 ? 'now' : 'soon',
      title: percent < 15 ? 'Charge it now' : 'Charge it soon',
      text: `${Math.round(percent)}% left.` + (percent < 15 ? ' Let it rest first.' : ''),
      button: percent < 15 ? 'Let it rest' : undefined,
      go: 'power',
    })
  if (body?.degraded)
    add({
      level: 'soon',
      title: 'Something works less well',
      text: body.reason || 'A part of its hardware is missing or failing.',
      button: 'See its health',
      go: 'health',
    })
  else if ((body?.healthy ?? health.healthy) === false)
    add({
      level: 'now',
      title: name + ' is not well',
      text: (body?.reason ?? health.reason) || 'It says something is wrong.',
      button: 'See its health',
      go: 'health',
    })
  const missing = body?.bus?.missing ?? []
  if (missing.length)
    add({
      level: 'now',
      title: missing.length > 1 ? missing.length + ' motors do not answer' : 'A motor does not answer',
      text: `No answer from motor ${missing.join(', ')}. Restarting the motors often brings them back.`,
      button: 'Open Power',
      go: 'power',
    })
  if (real && safety?.limp && !safety.fallen)
    add({
      level: 'soon',
      title: name + ' is limp',
      text: 'Its joints have no power. Start it when it stands on the floor.',
      button: 'Open Power',
      go: 'power',
    })
  else if (real && (readiness.homed === false || readiness.enabled === false))
    add({
      level: 'soon',
      title: name + ' has not started',
      text: 'Its joints are not ready to walk yet.',
      button: 'Open Power',
      go: 'power',
    })
  if (!real) return out
  for (const part of read['update.status'] ?? [])
    if (part.healthy === false)
      add({
        level: 'now',
        title: 'Its software has a problem',
        text: part.reason || 'It is not healthy.',
        button: 'Open updates',
        go: 'updates',
      })
  const bad = (read['system.services'] ?? []).filter(s => ['failed', 'restarting'].includes(s.state))
  // An update restarts the programs one by one, and is no moment for the next one.
  if (bad.length && !busy)
    add({
      level: 'soon',
      title:
        bad.length > 1
          ? bad.length + ' of its programs are not running'
          : 'One of its programs is not running',
      text: 'The log says why.',
      button: 'See the log',
      go: 'services',
    })
  for (const { slot, error } of read['robot.policies']?.slots ?? [])
    if (error)
      add({
        level: 'soon',
        title: 'It could not load how it does something',
        text: slot.replaceAll('_', ' ') + ': ' + error,
        button: 'Look at it',
        go: 'moving',
      })
  if (body?.cpu_throttle?.level)
    add({
      level: 'soon',
      title: 'It is hot',
      text: 'Its computer slowed down to cool off. A short rest helps.',
      button: 'See its health',
      go: 'health',
    })
  const system = read['os.status']
  if (system?.available && system.available.build !== system.installed_build && !busy)
    add({
      level: 'idea',
      title: 'A system update is ready',
      text: `Version ${system.available.version}. ${name} restarts for it.`,
      button: 'See the update',
      go: 'system',
    })
  if (!links.radio)
    add({
      level: 'idea',
      title: 'Some settings cannot be changed now',
      text: links.why + '.',
      button: 'Check again',
      go: 'retry',
    })
  if (!duck.allow_motion)
    add({
      level: 'idea',
      title: 'Movement is off',
      text: name + ' may not move until you allow it in its settings.',
      button: 'Open its settings',
      go: 'edit',
    })
  const order = ['now', 'soon', 'idea']
  return out.sort((a, b) => order.indexOf(a.level) - order.indexOf(b.level))
}
