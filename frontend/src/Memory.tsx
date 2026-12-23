import { useEffect, useState } from 'preact/hooks'
import { api, titleCase, type Note, type NotesPage } from './api'
import { Icon } from './icons'
import { Group, Page, sure, Toggle } from './sheet'
import type { Card } from './useAgents'

const SIZE = 20

const origins: Record<string, string> = { page: 'Written here', reflection: 'Thought over' }

function day(ts: number) {
  const date = new Date(ts * 1000)
  const now = new Date()
  if (date.toDateString() === now.toDateString()) return 'today'
  const year = date.getFullYear() === now.getFullYear() ? undefined : 'numeric'
  return date.toLocaleDateString([], { day: 'numeric', month: 'short', year })
}

const facts = (n: Note) =>
  [
    n.about,
    'Learned ' + day(n.ts),
    n.confirmed - n.ts > 60 && day(n.confirmed) !== day(n.ts) && 'Confirmed ' + day(n.confirmed),
    n.channel && (origins[n.channel] ?? titleCase(n.channel)),
    n.duck,
    n.private && 'Only for ' + n.private,
  ]
    .filter(Boolean)
    .join(' · ')

function NoteLine({ note, act, busy }: { note: Note } & Pick<Card, 'act' | 'busy'>) {
  const [draft, setDraft] = useState<Note | null>(null)
  const path = 'notes/' + note.id
  if (!draft)
    return (
      <li class="line note">
        <span>
          {note.text}
          <small>
            {note.important && <b>Important · </b>}
            {facts(note)}
          </small>
        </span>
        <button class="text-btn" aria-label={'Edit: ' + note.text} onClick={() => setDraft(note)}>
          Edit
        </button>
        <button
          class="icon"
          aria-label={'Forget: ' + note.text}
          title="Forget"
          disabled={busy}
          onClick={async () => {
            if (await sure(`Forget “${note.text}”? This cannot be undone.`, 'Forget', true))
              void act(path, undefined, 'DELETE')
          }}
        >
          <Icon name="close" size={15} />
        </button>
      </li>
    )
  const { text, about, important } = draft
  return (
    <li class="note-form">
      <form
        onSubmit={e => {
          e.preventDefault()
          const open = note.private && !draft.private ? { private: false } : {}
          void act(path, { text, about, important, ...open }, 'PUT').then(done => done && setDraft(null))
        }}
      >
        <label class="field">
          Note
          <textarea
            rows={3}
            value={text}
            onInput={e => setDraft({ ...draft, text: e.currentTarget.value })}
          />
        </label>
        <label class="field">
          About
          <input
            value={about}
            placeholder="A person, a place or a thing"
            onInput={e => setDraft({ ...draft, about: e.currentTarget.value })}
          />
        </label>
        <Toggle
          title="Important"
          about="Every agent always has it in mind"
          on={important}
          change={value => setDraft({ ...draft, important: value })}
        />
        {note.private && (
          <Toggle
            title={'Only for ' + note.private + ' on Telegram'}
            on={!!draft.private}
            change={value => setDraft({ ...draft, private: value ? note.private : '' })}
          />
        )}
        <div class="access-row">
          <button class="primary" disabled={busy || !text.trim()}>
            Save note
          </button>
          <button type="button" class="secondary" onClick={() => setDraft(null)}>
            Cancel
          </button>
        </div>
      </form>
    </li>
  )
}

function Learning({ info, act, busy, choose }: Card & { choose: () => void }) {
  const { reflect, past, piece, pieces, last_at, error } = info.memory
  const [unread, setUnread] = useState<number | null>(null)
  useEffect(() => {
    let live = true
    if (!past)
      api<{ unread: number }>('memory')
        .then(next => live && setUnread(next.unread))
        .catch(() => live && setUnread(null))
    return () => {
      live = false
    }
  }, [past, reflect, last_at, info.model])
  return (
    <Group title="Learn more, with your chat model">
      <Toggle
        icon="bulb"
        title="Learn after each conversation"
        about={
          info.model
            ? 'When nobody has talked for 10 minutes, your chat model reads what is new and saves what is worth keeping. That usually costs one request per conversation.'
            : 'This needs a model.'
        }
        on={reflect}
        disabled={busy || (!info.model && !reflect)}
        change={value => void act('memory', { reflect: value }, 'PUT')}
      />
      {!info.model && (
        <button class="secondary" onClick={choose}>
          Choose a model
        </button>
      )}
      {error && <p class="error">{error}</p>}
      {past ? (
        <div class="line">
          <span role="status">
            {pieces ? `Reading part ${Math.max(piece, 1)} of ${pieces}` : 'Looking through the history'}
          </span>
          <button
            class="secondary"
            disabled={busy}
            onClick={() => void act('memory/past', undefined, 'DELETE')}
          >
            Stop reading
          </button>
        </div>
      ) : (
        info.model &&
        !!unread && (
          <div class="past">
            <button class="secondary" disabled={busy} onClick={() => void act('memory/past', {})}>
              Learn from what happened so far
            </button>
            <p>
              Reads the earlier history once. That costs about{' '}
              {unread === 1 ? '1 request' : unread + ' requests'} to the model.
            </p>
          </div>
        )
      )}
    </Group>
  )
}

export function Memory({ info, act, busy, back, choose }: Card & { back: () => void; choose: () => void }) {
  const [text, setText] = useState('')
  const [query, setQuery] = useState('')
  const [pages, setPages] = useState(1)
  const [list, setList] = useState<NotesPage | null>(null)
  const [failed, setFailed] = useState(false)
  const count = info.notes_total
  // Changes with every note that is added, corrected, confirmed or forgotten.
  const state = count + '/' + info.notes.reduce((last, n) => Math.max(last, n.confirmed), 0)
  useEffect(() => {
    let live = true
    const load = async () => {
      const ask = (page: number) =>
        api<NotesPage>(`notes?q=${encodeURIComponent(query)}&page=${page}&size=${SIZE}`)
      try {
        const all = await Promise.all(Array.from({ length: pages }, (_, i) => ask(i + 1)))
        // A note that was added meanwhile may push another one onto the next page.
        const notes = new Map(all.flatMap(p => p.notes).map(n => [n.id, n]))
        if (live) setList({ ...all[all.length - 1], notes: [...notes.values()] })
        if (live) setFailed(false)
      } catch {
        if (live) setFailed(true)
      }
    }
    const id = window.setTimeout(() => void load(), query ? 200 : 0)
    return () => {
      live = false
      clearTimeout(id)
    }
  }, [query, pages, state])
  return (
    <Page title="Memory" back={back}>
      <p class="lead">
        Your ducks note by themselves what is worth remembering, and keep each note until you delete it
        here.
      </p>
      <form
        class="access-row"
        onSubmit={e => {
          e.preventDefault()
          void act('notes', { text }).then(done => done && setText(''))
        }}
      >
        <input
          value={text}
          aria-label="New note"
          placeholder="A new note"
          onInput={e => setText(e.currentTarget.value)}
        />
        <button class="secondary" disabled={busy || !text.trim()}>
          Add note
        </button>
      </form>
      {(count > 5 || query) && (
        <input
          class="search"
          type="search"
          value={query}
          aria-label="Search notes"
          placeholder="Search notes"
          onInput={e => {
            setQuery(e.currentTarget.value)
            setPages(1)
          }}
        />
      )}
      {failed && <p class="error">The notes could not be loaded.</p>}
      {list && query.trim() && (
        <p role="status">
          {list.found ? `${list.found} of ${list.total} notes, the best match first` : 'No note fits.'}
        </p>
      )}
      <ul class="notes">
        {list?.notes.map(n => (
          <NoteLine key={n.id} note={n} act={act} busy={busy} />
        ))}
      </ul>
      {list?.more && (
        <button class="secondary" onClick={() => setPages(pages + 1)}>
          Show more
        </button>
      )}
      {list && !list.total && !query && (
        <p>Nothing noted yet. Say “Remember that my keys hang by the door”, or write it above.</p>
      )}
      {!info.locked && <Learning info={info} act={act} busy={busy} choose={choose} />}
      <p>
        What you say also stays in the chat history, so do not tell your ducks passwords or codes.
        {info.model && ' The notes that fit go to your model provider together with a question.'}
      </p>
    </Page>
  )
}
