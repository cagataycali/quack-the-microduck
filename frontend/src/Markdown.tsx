import { h, type ComponentChildren } from 'preact'
import { useMemo, useState } from 'preact/hooks'
import { decodeHTMLStrict as decode } from 'entities'
import remend from 'remend'
import { Lexer, type MarkedToken, type Token, type Tokens } from 'marked'

function Code({ text, lang }: Tokens.Code) {
  const [label, setLabel] = useState('Copy')
  async function copy() {
    try {
      await navigator.clipboard.writeText(text)
      setLabel('Copied')
    } catch {
      setLabel('Select to copy')
    }
    setTimeout(() => setLabel('Copy'), 1800)
  }
  return (
    <div class="snippet">
      <div>
        <span>{lang?.split(' ')[0] || 'Code'}</span>
        <button type="button" onClick={copy}>
          {label}
        </button>
      </div>
      <pre tabIndex={0}>
        <code>{text}</code>
      </pre>
    </div>
  )
}

function href(value: string) {
  const url = decode(value)
  if (!/^https?:\/\//i.test(url)) return
  try {
    const link = new URL(url)
    if (link.protocol === 'https:' || link.protocol === 'http:') return link.href
  } catch {
    return
  }
}

function plain(tokens: Token[]): string {
  return (tokens as MarkedToken[])
    .map(t => {
      if (t.type === 'table') return t.header.map(cell => plain(cell.tokens)).join(' · ')
      if (t.type === 'list') return plain(t.items)
      if (t.type === 'br' || t.type === 'space') return ' '
      if (t.type === 'code' || t.type === 'codespan' || t.type === 'escape') return t.text
      if ('tokens' in t && t.tokens) return plain(t.tokens)
      return 'text' in t ? decode(t.text) : ''
    })
    .join('')
}

function parse(text: string) {
  return Lexer.lex(text, { gfm: true, breaks: true })
}

export function Preview({ text }: { text: string }) {
  const summary = useMemo(() => {
    try {
      const first = parse(text).find(t => t.type !== 'space')
      return first && plain([first])
    } catch {
      return text
    }
  }, [text])
  return <div class="tool-preview">{summary}</div>
}

function nodes(tokens: Token[]): ComponentChildren {
  return (tokens as MarkedToken[]).map((t, i) => {
    switch (t.type) {
      case 'heading':
        return h('h' + t.depth, {}, nodes(t.tokens))
      case 'paragraph':
        return <p>{nodes(t.tokens)}</p>
      case 'strong':
        return <strong>{nodes(t.tokens)}</strong>
      case 'em':
        return <em>{nodes(t.tokens)}</em>
      case 'del':
        return <del>{nodes(t.tokens)}</del>
      case 'blockquote':
        return <blockquote>{nodes(t.tokens)}</blockquote>
      case 'code':
        return <Code key={i} {...t} />
      case 'codespan':
        return <code>{t.text}</code>
      case 'br':
        return <br />
      case 'hr':
        return <hr />
      case 'checkbox':
        return (
          <input
            type="checkbox"
            disabled
            checked={t.checked}
            aria-label={t.checked ? 'Complete' : 'Incomplete'}
          />
        )
      case 'list': {
        const items = t.items.map(item => <li class={item.task ? 'task' : ''}>{nodes(item.tokens)}</li>)
        return t.ordered ? (
          <ol start={typeof t.start === 'number' ? t.start : 1}>{items}</ol>
        ) : (
          <ul>{items}</ul>
        )
      }
      case 'table': {
        const labels = t.header.map(cell => plain(cell.tokens))
        const cells = (row: Tokens.TableCell[]) =>
          row.map((cell, j) =>
            cell.header ? (
              <th scope="col" style={{ textAlign: cell.align }}>
                {nodes(cell.tokens)}
              </th>
            ) : (
              <td style={{ textAlign: cell.align }}>
                <span aria-hidden="true" class="cell-label">
                  {labels[j]}
                </span>
                <div>{nodes(cell.tokens)}</div>
              </td>
            ),
          )
        return (
          <div class="table-scroll" tabIndex={0} role="region" aria-label="Table">
            <table class={labels.length >= 3 && t.rows.length ? 'wide' : ''}>
              <thead>
                <tr>{cells(t.header)}</tr>
              </thead>
              <tbody>
                {t.rows.map(row => (
                  <tr>{cells(row)}</tr>
                ))}
              </tbody>
            </table>
          </div>
        )
      }
      case 'link':
      case 'image': {
        const label = t.type === 'image' ? decode(t.text) || 'Image' : nodes(t.tokens)
        const url = href(t.href)
        return url ? (
          <a
            href={url}
            title={t.title ? decode(t.title) : undefined}
            target="_blank"
            rel="noopener noreferrer"
          >
            {label}
          </a>
        ) : (
          label
        )
      }
      case 'text':
        return t.tokens ? nodes(t.tokens) : decode(t.text)
      case 'escape':
        return t.text
      case 'html':
        return /^<br\s*\/?>$/i.test(t.raw.trim()) ? <br /> : t.raw
      default:
        return null
    }
  })
}
export function Markdown({ text, streaming = false }: { text: string; streaming?: boolean }) {
  const content = useMemo(() => {
    try {
      const source = streaming ? remend(text, { katex: false, linkMode: 'text-only' }) : text
      return nodes(parse(source))
    } catch {
      return <span style={{ whiteSpace: 'pre-wrap' }}>{text}</span>
    }
  }, [text, streaming])
  return <div class="markdown">{content}</div>
}
