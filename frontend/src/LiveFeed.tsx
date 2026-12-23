import type { ComponentChildren } from 'preact'
import { useEffect, useRef, useState } from 'preact/hooks'
import { Icon } from './icons'

export function LiveFeed({
  duck,
  name,
  record,
  mini = false,
  onFresh,
  select,
  tools,
  children,
}: {
  duck: string
  name: string
  record?: (message: string) => void
  mini?: boolean
  onFresh: (duck: string, ok: boolean) => void
  select?: () => void
  /** What else can be done with this picture, beside recording it. */
  tools?: ComponentChildren
  children?: (size: [number, number]) => ComponentChildren
}) {
  const canvas = useRef<HTMLCanvasElement>(null)
  const [visible, setVisible] = useState(false)
  const [size, setSize] = useState<[number, number]>([4, 3])
  useEffect(() => {
    const image = canvas.current!
    const ctx = image.getContext('2d', { alpha: false })!
    let current: WebSocket | undefined
    let retry = 0,
      stale = 0,
      closed = false
    function clear() {
      window.clearTimeout(stale)
      window.clearTimeout(retry)
      ctx.clearRect(0, 0, image.width, image.height)
      setVisible(false)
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
      function request() {
        if (ws !== current || ws.readyState !== WebSocket.OPEN) return
        window.clearTimeout(stale)
        stale = window.setTimeout(fail, 1500)
        ws.send('next')
      }
      ws.onopen = request
      ws.onclose = fail
      ws.onmessage = async evt => {
        try {
          const frame = await createImageBitmap(evt.data)
          try {
            if (ws !== current || document.hidden || closed) return
            if (image.width !== frame.width || image.height !== frame.height) {
              image.width = frame.width
              image.height = frame.height
              setSize([frame.width, frame.height])
            }
            ctx.drawImage(frame, 0, 0)
            setVisible(true)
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
    <div class={'feed ' + (mini ? 'inset' : '')}>
      <canvas ref={canvas} class="video" role="img" aria-label={'Live view from ' + name} />
      {visible && children?.(size)}
      {!mini && tools && (
        <div class="camera-tools">
          {tools}
          {visible && record && canvas.current && (
            <Clip key={duck} duck={duck} canvas={canvas.current} notify={record} />
          )}
        </div>
      )}
      {!visible && (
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
