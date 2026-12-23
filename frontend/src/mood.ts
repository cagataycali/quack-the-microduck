import { titleCase, type Duck } from './api'
import { explore } from './map'
import { gameDetails, gameNews } from './Play'
import { stepName } from './moves'

/** How a duck is doing, in one or two words for the person beside it. */
export function mood(duck: Duck): { text: string; warn: boolean } {
  const { safety, control, online, policy, moves, health, readiness } = duck
  if (!online) return { text: 'Offline', warn: true }

  const performing = !!control.effect || !!control.combo
  if (safety?.fallen && !performing) return { text: 'Needs help', warn: true }
  if (safety?.picked_up) return { text: 'In your hands', warn: true }
  if (safety?.limp) return { text: 'Motors off', warn: true }
  if (readiness.enabled === false || readiness.homed === false) return { text: 'Not started', warn: true }
  if (control.paused) return { text: 'Paused', warn: true }
  if (low(duck)) return { text: 'Battery low', warn: true }
  if (health.healthy === false) return { text: 'Needs help', warn: true }
  if (duck.petted) return { text: 'Being petted', warn: false }
  const step = control.combo?.steps[control.combo.at] ?? ''
  const still = duck.mode === 'robot' && !control.armed && !control.busy ? 'Controls off' : 'Ready'
  const text =
    moves.find(m => m.name === policy)?.label ??
    gameDetails(duck)[0]?.title ??
    (step === explore || step.startsWith('go to')
      ? 'On its way'
      : control.driving
        ? 'Walking'
        : duck.seat
          ? 'Sitting'
          : still)
  return { text, warn: false }
}

export const low = (duck: Duck) => (duck.health.battery?.percent ?? 100) < 20

export function playing(duck: Duck) {
  const { control, moves } = duck
  const { combo, effect } = control
  if (combo) {
    const step = stepName(combo.steps[combo.at], moves)
    return combo.steps.length > 1 ? `${combo.at + 1} of ${combo.steps.length} · ${step}` : step
  }
  if (effect) return moves.find(m => m.name === effect)?.label ?? titleCase(effect)
  return gameNews(duck)[0] ?? ''
}
