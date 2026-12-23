import { capture, releaseMedia, resampler, toPcm, inputError, listen } from './media'

type Ready = {
  type: 'ready'
  fps: number
  rate: number
  seconds: number
  chunk_bytes: number
  jpeg_bytes: number
  microphone?: 'duck' | 'browser'
}

// At once, not with toBlob: that waits for an idle moment, and on a busy machine the picture then comes seconds late.
function encodeFrame(canvas: HTMLCanvasElement, limit: number) {
  for (const quality of [0.8, 0.6, 0.4, 0.25]) {
    const text = atob(canvas.toDataURL('image/jpeg', quality).split(',')[1] ?? '')
    if (text && text.length <= limit) return Uint8Array.from(text, c => c.charCodeAt(0))
  }
}

export type Reaction = {
  type: 'reaction'
  turn: number
  expression: string
  message: string
  frames: number
  tier?: string
  analyzing?: boolean
}
type Packet =
  | Reaction
  | Ready
  | { type: 'thinking'; turn: number }
  | { type: 'confirm'; id: string }
  | { type: 'retry'; seconds: number }
  | { type: 'stale' }
  | { type: 'end'; text: string }

type Options = {
  peer: string
  duck: string
  epoch: number
  seconds: number
}

export class Interaction {
  private context = new AudioContext()
  private stream?: MediaStream
  private tap?: AudioWorkletNode
  private consume?: (samples: Float32Array) => void
  private startup = 0
  private heard = false
  private socket?: WebSocket
  private ended = false
  private ticker = 0
  private canvas = document.createElement('canvas')
  private video: HTMLVideoElement | null
  private update: (status: string, reaction?: Reaction) => void
  private meter: (level: number) => void
  private stopped: (reason: string) => void

  constructor(
    video: HTMLVideoElement | null,
    update: (status: string, reaction?: Reaction) => void,
    meter: (level: number) => void,
    stopped: (reason: string) => void,
  ) {
    this.video = video
    this.update = update
    this.meter = meter
    this.stopped = stopped
  }

  get preview() {
    return this.stream
  }

  async start(options: Options) {
    void this.context.resume().catch(() => {})
    if (this.video) return this.listenHere(options)
    // A physical duck: the dashboard says whether its own microphone is available before this browser's opens.
    this.update('Connecting to the duck')
    this.startup = window.setTimeout(
      () => this.close('Could not connect to the dashboard. Start live interaction again.'),
      15000,
    )
    this.connect(options)
  }

  private async listenHere(options: Options) {
    try {
      const stream = await capture(!!this.video)
      if (this.ended) {
        releaseMedia(stream)
        return
      }
      this.stream = stream
      this.startup = window.setTimeout(() => {
        const camera =
          this.video &&
          (!this.video.videoWidth || this.video.readyState < 2 || stream.getVideoTracks()[0].muted)
        this.close(
          camera
            ? 'No camera frames arrived. Select a different camera.'
            : !this.heard || stream.getAudioTracks()[0].muted
              ? 'No microphone samples arrived. Select a different microphone.'
              : 'Could not connect to the dashboard. Start live interaction again.',
        )
      }, 15000)
      this.update(this.video ? 'Starting camera and microphone' : 'Starting microphone')
      await this.context.resume()
      if (this.ended) return
      stream.getTracks().forEach(t => (t.onended = () => this.close('A media device disconnected.')))
      if (this.video) {
        this.video.srcObject = stream
        await this.video.play()
      }
      if (this.ended) return
      await this.context.audioWorklet.addModule(new URL('./mic.worklet.js', import.meta.url).href)
      if (this.ended) return
      this.tap = listen(
        this.context,
        stream,
        data => {
          if (this.ended || !data.length) return
          this.heard = true
          if (stream.getTracks().some(track => track.muted || track.readyState !== 'live')) return
          if (this.video && (!this.video.videoWidth || this.video.readyState < 2)) return
          if (!this.socket) this.connect(options)
          else if (this.consume) window.clearTimeout(this.startup)
          this.consume?.(data)
        },
        () => this.close('Microphone processing stopped. Choose another input.'),
      )
    } catch (e) {
      this.close(inputError(e))
    }
  }

  private connect(options: Options) {
    const ws = (this.socket = new WebSocket(
      (location.protocol === 'https:' ? 'wss://' : 'ws://') + location.host + '/ws/thinker',
    ))
    ws.onopen = () => ws.send(JSON.stringify(options))
    ws.onclose = ({ code }) => {
      if (code === 1009)
        return this.close('Live media exceeded the connection limit. Reload the dashboard and try again.')
      if (code === 4401) return this.close('Sign in again to start live interaction.')
      const stage = this.consume ? 'The live feed stopped' : 'Could not start the live feed'
      this.close(`${stage} (connection ${code}). Check your connection and start again.`)
    }
    ws.onmessage = ({ data }) => {
      if (this.ended) return
      const event: Packet = JSON.parse(data)
      if (event.type === 'end') return this.close(event.text)
      if (event.type === 'ready') {
        window.clearTimeout(this.startup)
        if (event.microphone === 'duck') {
          this.update('Watching and listening through the duck')
          const silence = new Uint8Array((event.rate / event.fps) * 2)
          this.ticker = window.setInterval(() => this.send(silence, event), 1000 / event.fps)
          return
        }
        this.consume = this.collect(event)
        if (!this.stream) return void this.listenHere(options)
        this.update('Watching and listening')
      }
      if (event.type === 'thinking') this.update('Astra is thinking · ' + event.turn)
      if (event.type === 'retry') this.update('Retrying in ' + event.seconds + ' seconds')
      if (event.type === 'stale') this.update('Skipped a late reaction')
      if (
        event.type === 'confirm' &&
        !document.hidden &&
        (this.stream?.getTracks() ?? []).every(t => t.readyState === 'live' && !t.muted)
      )
        ws.send(event.id)
      if (event.type === 'reaction')
        this.update(event.analyzing ? 'Astra is thinking' : 'Watching and listening', event)
    }
  }

  private collect(settings: Ready) {
    const { rate, fps } = settings
    const convert = resampler(this.context.sampleRate, rate)
    const packet = new Int16Array(rate / fps)
    let index = 0
    return (data: Float32Array) => {
      if (this.ended) return
      const samples = toPcm(convert(data))
      for (const sample of samples) {
        packet[index++] = sample
        if (index === packet.length) {
          index = 0
          let power = 0
          for (const v of packet) power += v * v
          this.meter(Math.min(1, Math.sqrt(power / packet.length) / 4000))
          this.send(new Uint8Array(packet.buffer.slice(0)), settings)
        }
      }
    }
  }

  private send(audio: Uint8Array, { chunk_bytes, jpeg_bytes }: Ready) {
    if (this.ended) return
    try {
      let jpeg = new Uint8Array()
      const video = this.video
      if (video) {
        if (!video.videoWidth || !video.videoHeight || video.readyState < 2) return
        const ratio = Math.min(1, 640 / Math.max(video.videoWidth, video.videoHeight))
        this.canvas.width = Math.round(video.videoWidth * ratio)
        this.canvas.height = Math.round(video.videoHeight * ratio)
        // Read back at once, so it must not wait behind the 3D duck in the graphics queue.
        const picture = this.canvas.getContext('2d', { willReadFrequently: true })!
        picture.drawImage(video, 0, 0, this.canvas.width, this.canvas.height)
        const image = encodeFrame(this.canvas, jpeg_bytes)
        if (!image) return this.close('Could not compress the camera image. Try a different camera.')
        jpeg = image
      }
      const ws = this.socket
      if (!ws || ws.readyState !== WebSocket.OPEN || this.ended) return
      if (ws.bufferedAmount > 512 * 1024) return this.close('Connection too slow for live video.')
      const packet = new Uint8Array(4 + audio.length + jpeg.length)
      new DataView(packet.buffer).setUint32(0, packet.length - 4)
      packet.set(audio, 4)
      packet.set(jpeg, 4 + audio.length)
      for (let i = 0; i < packet.length; i += chunk_bytes) ws.send(packet.subarray(i, i + chunk_bytes))
    } catch {
      this.close('Could not send the live feed.')
    }
  }

  close(reason = '') {
    if (this.ended) return
    this.ended = true
    window.clearTimeout(this.startup)
    window.clearInterval(this.ticker)
    this.tap?.port.close()
    releaseMedia(this.stream)
    if (this.video) this.video.srcObject = null
    this.socket?.close()
    void this.context.close()
    this.stopped(reason)
  }
}
