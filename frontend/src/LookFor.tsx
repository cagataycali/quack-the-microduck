import { useEffect, useRef, useState } from 'preact/hooks'
import { api, err, type Duck, type Found } from './api'

/** What it found, in a few words. */
export function finding({ words, state, boxes, moved }: Found) {
  if (state === 'unavailable') return 'No answer. These are the usual boxes.'
  if (state === 'looking') return 'Looking…'
  if (moved) return 'Looking again…'
  const seen = new Map<string, number>()
  for (const { label } of boxes) seen.set(label, (seen.get(label) ?? 0) + 1)
  if (!seen.size) return words.length ? 'Not in the picture' : 'Nothing it knows'
  return [...seen].map(([label, count]) => (count > 1 ? `${count} × ${label}` : label)).join(', ')
}

/** The boxes to draw: the finder's, as long as it answers. */
export function boxesOf({ found, sees }: Pick<Duck, 'found' | 'sees'>) {
  if (!found || found.state === 'unavailable') return sees
  return found.moved ? [] : found.boxes
}

/** Opens the field below, and says what it was told to find. */
export function FindButton({ found, open, toggle }: { found: Found; open: boolean; toggle: () => void }) {
  const wanted = found.words.join(', ')
  return (
    <button
      class="find"
      aria-expanded={open}
      aria-pressed={!!wanted}
      title="Say what it should look for"
      onClick={toggle}
    >
      {wanted ? <span>Find: {wanted}</span> : 'Find'}
    </button>
  )
}

export function LookFor({
  duck,
  found,
  close,
  started,
  notify,
}: {
  duck: Duck
  found: Found
  close: () => void
  /** It looks for something now, and nobody wants to miss what it finds. */
  started: () => void
  notify: (text: string) => void
}) {
  const input = useRef<HTMLInputElement>(null)
  useEffect(() => input.current?.focus(), [])
  const kept = found.words.join(', ')
  const [typed, type] = useState<string | null>(null)
  async function look(text: string) {
    const words = text
      .split(',')
      .map(word => word.trim())
      .filter(Boolean)
    try {
      if (words.length) started()
      await api('look/' + duck.id, { words }, 'PUT')
      type(null)
    } catch (error) {
      notify(err(error))
    }
  }
  return (
    <form
      class="look-for"
      onSubmit={e => {
        e.preventDefault()
        void look(typed ?? kept)
      }}
      onKeyDown={e => {
        if (e.key !== 'Escape') return
        e.stopPropagation()
        close()
      }}
    >
      <div class="tag-row">
        <input
          ref={input}
          aria-label="Look for"
          placeholder="sock, white basket"
          enterKeyHint="search"
          autoComplete="off"
          maxLength={360}
          value={typed ?? kept}
          onInput={e => type(e.currentTarget.value)}
        />
        {typed != null && typed.trim() !== kept ? (
          <button class="go">Find</button>
        ) : (
          !!kept && (
            <button type="button" title="Back to everything" onClick={() => void look('')}>
              Clear
            </button>
          )
        )}
      </div>
      <span role="status">{finding(found)}</span>
    </form>
  )
}
