import type { AgentsInfo, Duck, Musing } from '../api'

/** How an agent stands, for its line in the list: the word beside its name, and what it means or needs. */
export type State = { value?: string; about: string; warn?: boolean }

type Named = Pick<Duck, 'id' | 'name'>
export type Thinker = AgentsInfo['thinkers'][string]

export const list = (names: string[]) =>
  names.length < 2 ? names.join('') : names.slice(0, -1).join(', ') + ' and ' + names.at(-1)

export function voiceState({ voice }: AgentsInfo, who: string): State {
  const calls = voice.devices.filter(d => d.active).map(d => d.name)
  if (voice.error) return { about: voice.error, warn: true }
  if (calls.length) return { value: 'On a call', about: 'Through ' + list(calls) }
  if (voice.active) return { value: 'On a call', about: 'In a browser' }
  if (voice.ready) return { value: 'Ready', about: `Press Speak under Talk to call ${who}` }
  const option = voice.options.find(o => o.id === voice.provider)
  return {
    about: option?.key
      ? `Talk with ${who} out loud. Needs a key from ${option.label}`
      : `Talk with ${who} out loud. Needs AWS credentials on the server`,
  }
}

export function telegramState({ telegram }: AgentsInfo, who: string): State {
  const { people, strangers } = telegram
  if (!telegram.has_token) return { about: `Write to ${who} from your phone. Needs a bot, which is free` }
  if (!telegram.on) return { value: 'Off', about: 'Nobody gets an answer there' }
  if (telegram.error) return { about: telegram.error, warn: true }
  if (telegram.state !== 'on') return { about: 'Connecting…' }
  if (strangers.length)
    return { value: 'On', about: `${list(strangers.map(p => p.name))} wrote and waits for your yes` }
  if (!people.length) return { value: 'On', about: 'Nobody can write yet. Add yourself first' }
  const names = people.map(p => (p.owner ? 'You' : p.name))
  return {
    value: 'On',
    about:
      names.length > 3
        ? names.length + ' people can write to ' + who
        : list(names.sort((a, b) => +(b === 'You') - +(a === 'You'))) + ' can write to ' + who,
  }
}

const clock = (ts: number) =>
  new Date(ts * 1000).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })

/** What one duck's Thinker does now, in a few words. */
export function thinkerState(t: Thinker | undefined) {
  if (!t) return 'Loading'
  if (t.live) return 'Live now'
  if (!t.on) return 'Off'
  if (t.error) return 'Needs a look'
  if (t.thinking) return 'Thinking'
  if (t.listening) return 'Watches and listens'
  return t.state === 'on' ? 'Next look at ' + clock(t.next) : 'Starting'
}

/** The line below Talk while one duck acts by itself: whether it hears what somebody says to it now. */
export const talkState = (name: string, t: Thinker) =>
  name +
  (t.live || t.listening
    ? ' listens to you'
    : t.senses && t.error
      ? ' cannot listen now'
      : ' acts by itself')

/** What a Thinker told itself last, in one line. Without a plan it is how its reasoning begins. */
export const musing = ({ plan, reasoning }: Musing) =>
  plan || (reasoning.split('\n').find(line => line.trim()) ?? '').replace(/[*#_`]/g, '').trim()

export function thinkersState({ thinkers, model }: AgentsInfo, ducks: Named[]): State {
  const all = ducks.flatMap(d => (thinkers[d.id] ? [{ name: d.name, t: thinkers[d.id] }] : []))
  const names = list(ducks.map(d => d.name))
  const error = all.find(d => d.t.error)
  if (error) return { about: error.t.error, warn: true }
  const awake = all.filter(d => d.t.on || d.t.live)
  if (awake.length === 1 && all.length === 1) {
    const now = thinkerState(awake[0].t)
    return { value: 'On', about: now + '. ' + names + ' also acts by itself' }
  }
  if (awake.length)
    return {
      value: 'On',
      about:
        list(awake.map(d => d.name)) +
        (awake.length === 1 ? ' also acts by itself' : ' also act by themselves'),
    }
  const one = all.length < 2
  if (!model) return { about: `Lets ${names} act by ${one ? 'itself' : 'themselves'}. Needs a model first` }
  return { value: 'Off', about: `${names} ${one ? 'acts' : 'act'} only when someone asks` }
}

export function memoryState({ memory, notes_total: count }: AgentsInfo): State {
  if (memory.error) return { about: memory.error, warn: true }
  if (memory.past || memory.reading) return { value: notes(count), about: 'Reading what was said' }
  return count
    ? { value: notes(count), about: 'What your ducks keep in mind' }
    : { about: 'Nothing yet. Say “Remember that…”' }
}

const notes = (count: number) => (count === 1 ? '1 note' : count + ' notes')
