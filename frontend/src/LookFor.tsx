import { useState } from 'preact/hooks'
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

export function LookFor({
  duck,
  found,
  notify,
}: {
  duck: Duck
  found: Found
  notify: (text: string) => void
}) {
  const kept = found.words.join(', ')
  const [typed, type] = useState<string | null>(null)
  async function look(text: string) {
    const words = text
      .split(',')
      .map(word => word.trim())
      .filter(Boolean)
    try {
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
    >
      <div class="tag-row">
        <input
          aria-label="Look for"
          placeholder="Everything, or type: sock"
          enterKeyHint="search"
          autoComplete="off"
          maxLength={360}
          value={typed ?? kept}
          onInput={e => type(e.currentTarget.value)}
        />
        {typed != null && typed.trim() !== kept ? (
          <button>Look</button>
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
