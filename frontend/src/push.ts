/** Shares of the way to the rim that count as rest, and radians beside straight that count as straight.
 *  The same as in the apps, so that a thumb finds the same stick everywhere. */
const REST = 0.15
const STRAIGHT = Math.PI / 20

/** Where a thumb stands on a stick, in shares of the way to the rim, right and up. Gives back how much it asks for:
 *  0 around the middle, fine control beside it, and everything at the rim. */
export function shape(right: number, up: number): [right: number, up: number] {
  const reach = Math.min(1, Math.hypot(right, up))
  if (!(reach > REST)) return [0, 0]
  const angle = Math.atan2(up, right)
  const quarter = (Math.round(angle / (Math.PI / 2)) * Math.PI) / 2
  const way = Math.abs(angle - quarter) <= STRAIGHT ? quarter : angle
  const share = (reach - REST) / (1 - REST)
  const much = share * (0.6 + 0.4 * share)
  return [tidy(Math.cos(way) * much), tidy(Math.sin(way) * much)]
}

const tidy = (v: number) => Math.round(v * 1000) / 1000 || 0
