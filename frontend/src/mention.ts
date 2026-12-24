/** AprilTags in a message to the duck. A tag is picked exactly while its mention stands in the message, so there is no
 *  second list that could say something else. The phone apps write mentions the same way, and the agents read them. */
export type Named = { id: number; name?: string | null }

export const mention = ({ id, name }: Named) => (name ? `${name} (tag ${id})` : `tag ${id}`)

/** Where the mention starts and ends. “tag 1” is neither in “tag 12” nor in “Waypoint (tag 1)” or “Crown tag 1 (tag 140)”. */
function find(draft: string, tag: Named) {
  const text = mention(tag).replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  const at = new RegExp(`(?<![\\w(])${text}(?!\\w| \\(tag )`).exec(draft)
  return at && ([at.index, at.index + at[0].length] as const)
}

export const has = (draft: string, tag: Named) => !!find(draft, tag)

/** Puts the mention at the end of the message, or takes it out with the comma or space that belonged to it. */
export function toggle(draft: string, tag: Named) {
  const at = find(draft, tag)
  if (!at) {
    if (/(^|\W)tag \d+\)?\s*$/.test(draft)) return `${draft.trimEnd()}, ${mention(tag)} `
    return `${draft}${!draft || /\s$/.test(draft) ? '' : ' '}${mention(tag)} `
  }
  const [before, after] = [draft.slice(0, at[0]), draft.slice(at[1])]
  if (after.startsWith(', ')) return before + after.slice(2)
  if (before.endsWith(', ')) return before.slice(0, -2) + after
  return before + after.replace(/^ /, '')
}
