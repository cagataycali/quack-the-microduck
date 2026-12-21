import type { Duck } from './api'

// How near another duck is, from how strongly its Bluetooth beacon is heard. Walls, bodies and
// the way the ducks face move it by several dB, so it is said in words rather than metres.
export function nearness(rssi: number | null) {
  if (rssi == null) return 'in range'
  if (rssi >= -60) return 'right beside it'
  if (rssi >= -70) return 'nearby'
  if (rssi >= -80) return 'across the room'
  return 'far away'
}

// The other ducks this one hears, loudest first, by name when they are on this dashboard. Robots
// before firmware API 91 list nobody.
export function neighbours(duck: Duck, flock: Duck[]) {
  return (duck.nearby ?? []).map(heard => ({
    ...heard,
    name:
      flock.find(d => d.id !== duck.id && d.beacon === heard.id)?.name ??
      'Duck ' + heard.id.toString(16).toUpperCase().padStart(4, '0'),
    near: nearness(heard.rssi),
  }))
}

export function hearing(duck: Duck, flock: Duck[]) {
  const heard = neighbours(duck, flock)
  return heard.length ? 'Hears ' + heard.map(d => `${d.name} ${d.near}`).join(', ') : null
}
