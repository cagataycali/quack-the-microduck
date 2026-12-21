import { titleCase, type Duck } from './api'
import { gameNews } from './Play'

export function mood(duck: Duck): { text: string; warn: boolean } {
  const { safety, control, online, policy, moves } = duck
  if (!online) return { text: 'Offline', warn: true }

  const performing = !!control.effect || !!control.combo
  if (safety?.fallen && !performing) return { text: 'Fallen', warn: true }
  if (safety?.picked_up) return { text: 'Held', warn: true }
  if (safety?.limp) return { text: 'Limp', warn: true }
  if (control.paused) return { text: 'Paused', warn: true }
  if (duck.petted) return { text: 'Petted', warn: false }
  return { text: moves.find(m => m.name === policy)?.label ?? titleCase(policy || 'ready'), warn: false }
}

export function playing(duck: Duck) {
  const { control, moves } = duck
  const { combo, effect } = control
  if (combo) return `${combo.at + 1} of ${combo.steps.length} · ${combo.steps[combo.at]}`
  if (effect) return moves.find(m => m.name === effect)?.label ?? titleCase(effect)
  return gameNews(duck)[0] ?? ''
}
