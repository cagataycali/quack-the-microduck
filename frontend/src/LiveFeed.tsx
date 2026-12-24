import type { ComponentChildren } from 'preact'
import { useEffect, useRef, useState } from 'preact/hooks'
import { Icon } from './icons'
import { TagOverlay, TagData, tagStatus, type Look, type Picks, type Reading } from './AprilTags'
import { steady } from './steady'

type Header = {
  frame_time: number
  unavailable: boolean
  frame_age_ms: number
  wait_ms: number
  apriltags: Reading | null
}

const shown = 'duck-tags'
/** A picture older than SHORT is no live view any more. Only after LONG is its connection made anew, in ms. */
const SHORT = 1500
const LONG = 6500

export function LiveFeed({
  duck,
  name,
  record,
  mini = false,
  onFresh,
  select,
  layers,
  drawer,
  more,
  distances = false,
  tools,
  picks,
  look,
  children,
}: {
  duck: string
  name: string
  record?: (message: string) => void
  mini?: boolean
  onFresh: (duck: string, ok: boolean) => void
  select?: () => void
  /** Buttons for what else can be shown in the picture, beside the AprilTags. */
  layers?: ComponentChildren
  /** What such a button opens, below them. */
  drawer?: ComponentChildren
  /** Goes with the data of the tags. */
  more?: ComponentChildren
  /** Puts the distance of each tag behind its name. */
  distances?: boolean
  /** What else can be done with this picture, beside recording it. */
  tools?: ComponentChildren
  /** Lets somebody press a tag to write about it. */
  picks?: Picks
  /** Turns the duck's head to a tag, while it can. */
  look?: Look
  children?: (size: [number, number], tags: Reading | null) => ComponentChildren
}) {
  // On until somebody switches it off. This view goes away with a long gap, and comes back as it was.
  const [enabled, enable] = useState(() => localStorage.getItem(shown) !== 'false')
  const [expanded, expand] = useState(false)
  const [unavailable, setUnavailable] = useState(false)
  const [reading, show] = useState<{ data: Reading; age: number } | null>(null)
  const tags = useRef(false)
  tags.current = enabled && !mini
  const canvas = useRef<HTMLCanvasElement>(null)
  const [visible, setVisible] = useState(false)
  const [paused, pause] = useState(false)
  const [size, setSize] = useState<[number, number]>([4, 3])
  useEffect(() => {
    const image = canvas.current!
    const ctx = image.getContext('2d', { alpha: false })!
    let current: WebSocket | undefined
    let retry = 0,
      stale = 0,
      closed = false
    let held: Reading | null = null
    function clear() {
      held = null
      show(null)
      window.clearTimeout(stale)
      window.clearTimeout(retry)
      ctx.clearRect(0, 0, image.width, image.height)
      setVisible(false)
      pause(false)
      onFresh(duck, false)
      const previous = current
      current = undefined
      previous?.close()
    }
    function connect() {
      if (document.hidden || closed || current) return
      const ws = new WebSocket(
        (location.protocol === 'https:' ? 'wss://' : 'ws://') + location.host + '/ws/video?duck=' + duck,
      )
      current = ws
      function fail() {
        if (ws !== current || closed) return
        clear()
        retry = window.setTimeout(connect, 800)
      }
      let sent = 0
      let header: Header | undefined
      function request() {
        if (ws !== current || ws.readyState !== WebSocket.OPEN) return
        window.clearTimeout(stale)
        stale = window.setTimeout(() => {
          pause(true)
          onFresh(duck, false)
          stale = window.setTimeout(fail, LONG - SHORT)
        }, SHORT)
        sent = performance.now()
        ws.send(tags.current ? 'tags' : 'next')
      }
      ws.onopen = request
      ws.onclose = event => {
        if (ws === current && event.code === 1008) enable(false)
        fail()
      }
      ws.onmessage = async evt => {
        try {
          if (typeof evt.data === 'string') {
            header = JSON.parse(evt.data)
            return
          }
          const meta = header
          header = undefined
          const frame = await createImageBitmap(evt.data)
          try {
            if (ws !== current || document.hidden || closed) return
            if (image.width !== frame.width || image.height !== frame.height) {
              image.width = frame.width
              image.height = frame.height
              setSize([frame.width, frame.height])
            }
            ctx.drawImage(frame, 0, 0)
            setUnavailable(!!meta?.unavailable)
            const found = meta?.apriltags
            // Include transport and decoding, excluding the server's wait for a frame.
            const age = meta
              ? Math.ceil(meta.frame_age_ms + Math.max(0, performance.now() - sent - meta.wait_ms))
              : Infinity
            // The reading belongs to exactly this picture, so it stays as long as the picture does.
            const fits = found?.size[0] === frame.width && found.size[1] === frame.height
            held = tags.current ? steady(held, fits ? found : null, performance.now()) : null
            show(held && { data: held, age })
            setVisible(true)
            pause(false)
            onFresh(duck, true)
            request()
          } finally {
            frame.close()
          }
        } catch {
          fail()
        }
      }
    }
    function visibility() {
      if (document.hidden) clear()
      else connect()
    }
    document.addEventListener('visibilitychange', visibility)
    connect()
    return () => {
      closed = true
      document.removeEventListener('visibilitychange', visibility)
      clear()
    }
  }, [duck, onFresh])
  return (
    <div class={'feed ' + (mini ? 'inset ' : '') + (visible && paused ? 'paused' : '')}>
      <canvas ref={canvas} class="video" role="img" aria-label={'Live view from ' + name} />
      {visible && !paused && children?.(size, enabled && reading ? reading.data : null)}
      {visible && !mini && (
        <>
          {enabled && reading && !paused && (
            <TagOverlay reading={reading.data} picks={picks} look={look} distances={distances} />
          )}
          <div class="tag-panel">
            <div class="tag-row" role="group" aria-label="Show in the picture">
              <button
                aria-pressed={enabled}
                onClick={() => {
                  localStorage.setItem(shown, String(!enabled))
                  enable(!enabled)
                  show(null)
                  expand(false)
                }}
              >
                AprilTags
              </button>
              {layers}
              {(enabled || more) && (
                <button
                  aria-expanded={expanded}
                  title="Everything measured"
                  onClick={() => expand(!expanded)}
                >
                  Data
                </button>
              )}
            </div>
            {!expanded && drawer}
            {enabled && !expanded && unavailable && (
              <p class="tag-note">AprilTags cannot be read right now</p>
            )}
            {expanded && (enabled || more) && (
              <div class="tag-data">
                {enabled && (
                  <>
                    <b role="status">
                      {reading && !paused
                        ? tagStatus(reading.data)
                        : unavailable
                          ? 'Unavailable'
                          : 'Looking…'}
                    </b>
                    {reading ? (
                      <TagData reading={reading.data} age={reading.age} />
                    ) : (
                      <p>
                        {unavailable
                          ? 'The dashboard could not read the picture. Check that OpenCV is installed.'
                          : 'Waiting for the first reading.'}
                      </p>
                    )}
                  </>
                )}
                {more}
              </div>
            )}
          </div>
        </>
      )}
      {!mini && tools && (
        <div class="camera-tools">
          {tools}
          {visible && record && canvas.current && (
            <Clip key={duck} duck={duck} canvas={canvas.current} notify={record} />
          )}
        </div>
      )}
      {(!visible || paused) && (
        <div class="viewer-status">
          <Icon name="camera" size={25} />
          Waiting for the camera…
        </div>
      )}
      {mini && (
        <button class="swap-view" onClick={select} aria-label="Enlarge camera">
          <Icon name="camera" size={16} />
        </button>
      )}
    </div>
  )
}

function Clip({
  duck,
  canvas,
  notify,
}: {
  duck: string
  canvas: HTMLCanvasElement
  notify: (message: string) => void
}) {
  const recorder = useRef<MediaRecorder | null>(null)
  const [active, setActive] = useState(false)
  const stop = () => {
    if (recorder.current?.state === 'recording') recorder.current.stop()
  }
  useEffect(() => stop, [])
  if (!window.MediaRecorder || !canvas.captureStream) return null
  function start() {
    const chunks: Blob[] = []
    let stream: MediaStream | undefined
    try {
      stream = canvas.captureStream(12)
      const media = new MediaRecorder(stream, { videoBitsPerSecond: 2500000 })
      recorder.current = media
      const timer = window.setTimeout(stop, 60000)
      media.ondataavailable = e => {
        if (e.data.size) chunks.push(e.data)
      }
      media.onerror = () => notify('Could not record video')
      media.onstop = () => {
        window.clearTimeout(timer)
        stream?.getTracks().forEach(t => t.stop())
        setActive(false)
        recorder.current = null
        if (!chunks.length) return notify('No video frames recorded')
        const link = document.createElement('a')
        link.href = URL.createObjectURL(new Blob(chunks, { type: media.mimeType }))
        link.download = duck + '-' + Date.now() + (media.mimeType.includes('mp4') ? '.mp4' : '.webm')
        link.click()
        window.setTimeout(() => URL.revokeObjectURL(link.href), 30000)
      }
      media.start(1000)
      setActive(true)
    } catch {
      stream?.getTracks().forEach(t => t.stop())
      notify('Video recording unavailable')
    }
  }
  return (
    <button
      class="clip"
      aria-label={active ? 'Stop and save' : 'Record clip'}
      title={active ? 'Stop and save' : 'Record a clip without sound, up to a minute'}
      onClick={active ? stop : start}
    >
      <i class={active ? 'recording' : ''} />
      {active && 'Save'}
    </button>
  )
}
