import { createContext, type ComponentChildren } from 'preact'
import { useContext, useEffect, useLayoutEffect, useRef, useState } from 'preact/hooks'
import { Icon, type IconName } from './icons'

type Head = { title: string; back: () => void }
/** What a screen inside a dialog can ask of the dialog around it. */
export type Frame = {
  head: (head: Head | null) => void
  guard: (question: string) => void
  /** True when nothing typed would be lost, or the person agreed to lose it. */
  leave: () => Promise<boolean>
}
export const FrameContext = createContext<Frame>({
  head: () => {},
  guard: () => {},
  leave: async () => true,
})

/** Puts a page's own title and way back in the dialog's header while the page is open. */
function useHead(title: string, back: () => void) {
  const { head } = useContext(FrameContext)
  const latest = useRef(back)
  latest.current = back
  useLayoutEffect(() => {
    head({ title, back: () => latest.current() })
    return () => head(null)
  }, [title])
}

/** Asks `question` before the dialog closes over something that was typed and not saved. The answer
 *  is a way to ask it also before leaving a page. */
export function useUnsaved(question: string) {
  const { guard, leave } = useContext(FrameContext)
  useLayoutEffect(() => {
    guard(question)
    return () => guard('')
  }, [question])
  return leave
}

export function Page({
  title,
  back,
  children,
}: {
  title: string
  back: () => void
  children: ComponentChildren
}) {
  useHead(title, back)
  return <div class="page">{children}</div>
}

type Question = { text: string; yes: string; danger: boolean; answer: (yes: boolean) => void }
/** Who can ask: the page, and over it the open dialog. */
const askers: ((question: Question) => void)[] = []

/** Asks in the open dialog or on the page. The browser's own question would freeze the page, and Stop with it. */
export const sure = (text: string, yes: string, danger = false) =>
  new Promise<boolean>(answer => {
    const ask = askers[askers.length - 1]
    if (ask) ask({ text, yes, danger, answer })
    else answer(confirm(text))
  })

export function useQuestion() {
  const [question, setQuestion] = useState<Question | null>(null)
  const open = useRef<Question | null>(null)
  open.current = question
  function answer(yes: boolean) {
    open.current?.answer(yes)
    setQuestion(null)
  }
  useEffect(() => {
    const mine = (next: Question) => {
      open.current?.answer(false)
      setQuestion(next)
    }
    askers.push(mine)
    return () => {
      askers.splice(askers.indexOf(mine), 1)
      open.current?.answer(false)
    }
  }, [])
  return { question, answer }
}

export function Asking({ question, answer }: ReturnType<typeof useQuestion>) {
  const no = useRef<HTMLButtonElement>(null)
  useEffect(() => {
    if (!question) return
    const before = document.activeElement as HTMLElement | null
    no.current?.focus()
    return () => before?.isConnected && before.focus({ preventScroll: true })
  }, [question])
  if (!question) return null
  return (
    <div class="asking" role="alertdialog" aria-labelledby="asking">
      <p id="asking">{question.text}</p>
      <div>
        <button type="button" class="secondary" ref={no} onClick={() => answer(false)}>
          Cancel
        </button>
        <button type="button" class={question.danger ? 'danger' : 'primary'} onClick={() => answer(true)}>
          {question.yes}
        </button>
      </div>
    </div>
  )
}

/** The same for the page itself. The header stays free, for Stop. A Stop answers no, and so does choosing another
 *  duck: `about` names the ducks that the question is about, each with the number that grows with every Stop. */
export function PageQuestion({
  question,
  answer,
  about,
}: ReturnType<typeof useQuestion> & { about: string }) {
  useEffect(() => answer(false), [about])
  // At once, or an Escape right after the question would go past it to the panel.
  useLayoutEffect(() => {
    if (!question) return
    const key = (e: KeyboardEvent) => {
      if (e.key !== 'Escape') return
      e.stopPropagation()
      answer(false)
    }
    window.addEventListener('keydown', key, true)
    return () => window.removeEventListener('keydown', key, true)
  }, [question])
  return (
    <div
      class="page-question"
      hidden={!question}
      onPointerDown={e => e.target === e.currentTarget && answer(false)}
    >
      <Asking question={question} answer={answer} />
    </div>
  )
}

export function Group({ title, children }: { title?: string; children: ComponentChildren }) {
  return (
    <section class="group">
      {title && <h3>{title}</h3>}
      <div class="rows">{children}</div>
    </section>
  )
}

/** One line of a list that opens something. */
export function Row({
  icon,
  color,
  title,
  about,
  value,
  warn,
  plain,
  danger,
  disabled,
  open,
}: {
  icon?: IconName
  color?: string
  title: string
  about?: string
  value?: ComponentChildren
  warn?: boolean
  /** It does something here instead of opening a page. */
  plain?: boolean
  danger?: boolean
  disabled?: boolean
  open: () => void
}) {
  return (
    <button
      type="button"
      class={'row' + (plain ? ' plain' : '') + (danger ? ' dangerous' : '')}
      disabled={disabled}
      onClick={open}
    >
      {icon && <Icon name={icon} size={20} />}
      {color && <i class="shell" style={{ backgroundColor: color }} />}
      <span class="row-text">
        <b>{title}</b>
        {about && <small class={warn ? 'warn' : ''}>{about}</small>}
      </span>
      {value && <span class="row-value">{value}</span>}
      {!plain && <Icon name="chevron" rotate={-90} size={16} />}
    </button>
  )
}

export function Toggle({
  icon,
  title,
  about,
  on,
  disabled,
  change,
}: {
  icon?: IconName
  title: string
  about?: string
  on: boolean
  disabled?: boolean
  change: (on: boolean) => void
}) {
  return (
    <label class="row switch">
      {icon && <Icon name={icon} size={20} />}
      <span class="row-text">
        <b>{title}</b>
        {about && <small>{about}</small>}
      </span>
      <input
        type="checkbox"
        role="switch"
        aria-label={title}
        checked={on}
        disabled={disabled}
        onChange={e => {
          e.currentTarget.checked = on
          change(!on)
        }}
      />
    </label>
  )
}

/** A few answers of which one is chosen, all visible. */
export function Choice<T extends string | number>({
  label,
  options,
  value,
  disabled,
  change,
}: {
  label: string
  options: readonly (readonly [value: T, label: string])[]
  value: T
  disabled?: boolean
  change: (value: T) => void
}) {
  return (
    <fieldset class="choice" disabled={disabled}>
      <legend>{label}</legend>
      <div>
        {options.map(([key, text]) => (
          <label key={key}>
            <input type="radio" name={label} checked={value === key} onChange={() => change(key)} />
            <span>{text}</span>
          </label>
        ))}
      </div>
    </fieldset>
  )
}
