import { useRef, useState } from 'preact/hooks'
import type { Frame, CallPart, Part } from './api'
import { Icon } from './icons'
import { StopButton } from './StopButton'
import { Markdown, Preview } from './Markdown'
import { told } from './story'
import './conversation.css'

function Picture({ image }: { image: Frame }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [failed, setFailed] = useState(false)
  const [open, setOpen] = useState(false)
  const url = '/api/chat/images/' + encodeURIComponent(image.key)
  if (failed) return <span class="expired">{image.label}. This picture is no longer kept.</span>
  return (
    <div class="chat-frame">
      <button
        type="button"
        onClick={() => {
          setOpen(true)
          dialog.current?.showModal()
        }}
        aria-label={'Enlarge ' + image.label}
      >
        <img src={url} alt="" onError={() => setFailed(true)} />
        <span>{image.label}</span>
      </button>
      <dialog
        class="lightbox"
        ref={dialog}
        aria-label={image.label}
        onClose={() => setOpen(false)}
        onClick={e => {
          if (e.target === e.currentTarget) e.currentTarget.close()
        }}
      >
        <div>
          <strong>{image.label}</strong>
          <StopButton />
          <button class="icon" aria-label="Close picture" onClick={() => dialog.current?.close()}>
            <Icon name="close" />
          </button>
        </div>
        {open && <img alt={image.label} src={url} onError={() => setFailed(true)} />}
      </dialog>
    </div>
  )
}
export function Frames({ images }: { images?: Frame[] }) {
  if (!images?.length) return null
  return (
    <div class="chat-frames">
      {images.map(image => (
        <Picture key={image.key} image={image} />
      ))}
    </div>
  )
}

/** One thing an agent did. It reads as a line of the story, and holds what was asked and answered. */
export function ToolCard({ part, preview = true }: { part: CallPart; preview?: boolean }) {
  const pending = part.type === 'tool_start'
  const bad = !pending && !part.ok
  const time =
    part.ms === undefined ? '' : part.ms < 1000 ? part.ms + ' ms' : (part.ms / 1000).toFixed(1) + ' s'
  return (
    <section
      class={'tool' + (bad ? ' warn' : '')}
      data-state={pending ? 'Running' : (bad ? 'Failed' : 'Done') + (time && ' · ' + time)}
    >
      <details>
        <summary>
          {pending ? <span class="pulse" /> : <Icon name={bad ? 'alert' : 'check'} size={16} />}
          <strong>
            {told(part.name, pending ? 'doing' : bad ? 'failed' : 'done') + (pending ? '…' : '')}
          </strong>
          <Icon name="chevron" size={14} />
        </summary>
        <div class="tool-body">
          {part.input && (
            <>
              <strong>What was asked</strong>
              <pre>{part.input}</pre>
            </>
          )}
          {!pending && part.text && (
            <>
              <strong>What came back{time && ', after ' + time}</strong>
              <Markdown text={part.text} />
            </>
          )}
          {pending && !part.input && 'No answer yet.'}
        </div>
      </details>
      {preview && !pending && part.text && <Preview text={part.text} />}
      <Frames images={part.images} />
    </section>
  )
}
/** How a model came to what it wrote below. */
export function Reasoning({ text }: { text: string }) {
  return (
    <section class="tool reasoning">
      <details>
        <summary>
          <Icon name="bulb" size={16} />
          <strong>Its reasoning</strong>
          <Icon name="chevron" size={14} />
        </summary>
        <div class="tool-body">
          <Markdown text={text} />
        </div>
      </details>
      <Preview text={text} />
    </section>
  )
}
export function Parts({
  parts,
  streaming = false,
  fallback,
}: {
  parts: Part[]
  streaming?: boolean
  fallback?: string
}) {
  return (
    <>
      {parts.map((part, i) => {
        if (part.type === 'frames') return <Frames images={part.images} key={i} />
        if (part.type === 'reasoning') return <Reasoning text={part.text} key={i} />
        if (part.type === 'text')
          return part.text.trim() ? (
            <div class="bubble reply" key={i}>
              <Markdown text={part.text} streaming={streaming && i === parts.length - 1} />
            </div>
          ) : null
        const next = parts[i + 1]
        const reply = next?.type === 'text' ? next.text : !next ? fallback : undefined
        const repeated = part.type === 'tool' && part.text.trim() === reply?.trim()
        return <ToolCard key={part.id || i} part={part} preview={!repeated} />
      })}
      {fallback && !parts.some(p => p.type === 'text' && p.text.trim()) && (
        <div class="bubble reply">
          <Markdown text={fallback} />
        </div>
      )}
    </>
  )
}
