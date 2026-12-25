import { useState } from 'preact/hooks'
import { Icon } from './icons'
import { has, toggle, type Named } from './mention'

/** The message to the duck, and the tags that somebody picked for it in the camera picture. */
export function useDraft(begun = '') {
  const [draft, write] = useState(begun)
  // Names of tags that were picked once. Which of them are picked now, only the message says.
  const [known, learn] = useState<Named[]>([])
  return {
    draft,
    write,
    picked: known.filter(tag => has(draft, tag)),
    picks: {
      has: (tag: Named) => has(draft, tag),
      toggle(tag: Named) {
        learn(old => [...old.filter(t => t.id !== tag.id), { id: tag.id, name: tag.name }])
        write(old => toggle(old, tag))
      },
    },
  }
}
type Draft = ReturnType<typeof useDraft>

export function PickedTags({ name, picked, picks }: { name: string } & Pick<Draft, 'picked' | 'picks'>) {
  if (!picked.length) return null
  return (
    <section class="game-bar tags-picked" aria-label="Picked tags">
      <Icon name="chat" size={20} />
      <div>
        <b>{picked.map(tag => tag.name ?? 'Tag ' + tag.id).join(', ')}</b>
      </div>
      {/* The field opens the conversation when it gets the focus. Only a press may bring up the keyboard of a phone. */}
      <button class="primary" onClick={() => document.getElementById('ask')?.focus()}>
        Ask {name}
      </button>
      <button
        class="icon"
        aria-label="Take them out of the message"
        title="Take them out of the message"
        onClick={() => picked.forEach(picks.toggle)}
      >
        <Icon name="close" size={18} />
      </button>
    </section>
  )
}
