import { capture, releaseMedia, resampler, toPcm, EchoGuard, listen, loudness, inputError } from './media'

/** Whose turn it is in a call. */
export type Phase = 'connecting' | 'listening' | 'thinking' | 'speaking'

export type VoiceEvent =
  | { type: 'ready'; input: number; output: number }
  | { type: 'reply' | 'flush' }
  | { type: 'transcript'; role: 'user' | 'reply'; id: string; text: string; final: boolean }
  | { type: 'tool'; name: string; ok: boolean; text: string }
  | { type: 'end'; text: string }
  | { type: 'phase'; phase: Phase }

/** An answer that is only a tool call ends without a word, and nobody says so. Then it listens again. */
const SILENT = 8000
/** Sound comes in pieces, and a short gap between two of them is not the end. */
const GAP = 350

export class Call {
  private context = new AudioContext()
  private out = this.context.createAnalyser()
  private phase: Phase = 'connecting'
  private next = 0
  private heard = 0
  private tap?: AudioWorkletNode
  private socket: WebSocket
  private stream?: MediaStream
  private playing = new Set<AudioBufferSourceNode>()
  private until = 0
  private rate = 24000
  private guard = new EchoGuard()
  private missed: Int16Array[] = []
  private dropUntil = 0
  private ended = false
  private onEvent: (event: VoiceEvent) => void
  private onEnd: (reason: string) => void

  constructor(peer: string, onEvent: (event: VoiceEvent) => void, onEnd: (reason: string) => void) {
    this.onEvent = onEvent
    this.onEnd = onEnd
    this.out.connect(this.context.destination)
    void this.context.resume()
    const scheme = location.protocol === 'https:' ? 'wss://' : 'ws://'
    this.socket = new WebSocket(scheme + location.host + '/ws/voice')
    this.socket.binaryType = 'arraybuffer'
    this.socket.onopen = () => this.socket.send(peer)
    this.socket.onclose = () => this.end('Voice disconnected')
    this.socket.onmessage = ({ data }) => {
      if (this.ended) return
      if (data instanceof ArrayBuffer) return this.play(data)
      const event: VoiceEvent = JSON.parse(data)
      if (event.type === 'end') return this.end(event.text)
      if (event.type === 'ready') {
        this.rate = event.output
        this.listen(event.input).then(
          () => {
            this.onEvent(event)
            this.turn('listening')
          },
          e => this.end(inputError(e)),
        )
        return
      }
      if (event.type === 'flush') this.hush()
      if (event.type === 'flush' || event.type === 'reply') this.dropUntil = 0
      const asked = event.type === 'transcript' && event.role === 'user' && event.final
      // What somebody said often arrives after its answer has begun.
      if ((asked || event.type === 'reply') && !this.playing.size) this.turn('thinking')
      this.onEvent(event)
    }
  }

  private turn(phase: Phase) {
    window.clearTimeout(this.next)
    if (phase === 'thinking') this.next = window.setTimeout(() => this.turn('listening'), SILENT)
    if (this.ended || phase === this.phase) return
    this.phase = phase
    this.onEvent({ type: 'phase', phase })
  }

  /** How loud it is now, from 0 to 1: the duck while it speaks, else the person. */
  level() {
    if (this.phase !== 'speaking') return this.heard
    const wave = new Float32Array(this.out.fftSize)
    this.out.getFloatTimeDomainData(wave)
    return loudness(wave)
  }

  private async listen(target: number) {
    this.stream = await capture()
    if (this.ended) return releaseMedia(this.stream)
    await this.context.audioWorklet.addModule(new URL('./mic.worklet.js', import.meta.url).href)
    if (this.ended) return
    const convert = resampler(this.context.sampleRate, target)
    await this.context.resume()
    if (this.ended) return
    this.tap = listen(
      this.context,
      this.stream,
      data => this.hear(data, convert(data), target),
      () => this.end('Microphone processing stopped.'),
    )
    this.stream.getAudioTracks()[0].onended = () => this.end('The microphone was disconnected')
  }

  private hear(raw: Float32Array, converted: Float32Array, rate: number) {
    if (!converted.length) return
    const verdict = this.guard.check(
      raw,
      this.context.sampleRate,
      this.until > this.context.currentTime - 0.35,
    )
    this.heard = verdict === 'echo' ? 0 : loudness(raw)
    const pcm = toPcm(converted)
    if (verdict === 'echo') {
      this.missed.push(pcm)
      while (this.missed.reduce((n, c) => n + c.length, 0) > rate * 0.4) this.missed.shift()
      return this.send(new Int16Array(pcm.length))
    }
    if (verdict === 'interrupt') {
      const unplayed = Math.max(0, this.until - this.context.currentTime)
      this.hush()
      this.dropUntil = Date.now() + 4000
      // The server stops the reply and keeps only what was heard of it in the conversation.
      if (this.socket.readyState === WebSocket.OPEN)
        this.socket.send(JSON.stringify({ type: 'barge', dropped_ms: Math.round(unplayed * 1000) }))
      this.missed.forEach(chunk => this.send(chunk))
    }
    this.missed = []
    this.send(pcm)
  }

  private send(pcm: Int16Array) {
    if (this.socket.readyState !== WebSocket.OPEN || this.socket.bufferedAmount > 200_000) return

    for (let i = 0; i < pcm.length; i += 2048) this.socket.send(pcm.slice(i, i + 2048))
  }

  private play(data: ArrayBuffer) {
    if (Date.now() < this.dropUntil || data.byteLength < 2) return
    const pcm = new Int16Array(data)
    const buffer = this.context.createBuffer(1, pcm.length, this.rate)
    const channel = buffer.getChannelData(0)
    pcm.forEach((v, i) => (channel[i] = v / 32768))
    const node = this.context.createBufferSource()
    node.buffer = buffer
    node.connect(this.out)
    this.until = Math.max(this.until, this.context.currentTime + 0.04)
    node.start(this.until)
    this.until += buffer.duration
    this.playing.add(node)
    this.turn('speaking')
    node.onended = () => {
      // Not there any more: it was hushed.
      if (!this.playing.delete(node) || this.playing.size) return
      window.clearTimeout(this.next)
      this.next = window.setTimeout(() => this.turn('listening'), GAP)
    }
  }

  private hush() {
    this.playing.forEach(node => node.stop())
    this.playing.clear()
    this.until = 0
    if (this.phase === 'speaking') this.turn('listening')
  }

  end(reason = '') {
    if (this.ended) return
    this.ended = true
    window.clearTimeout(this.next)
    this.hush()
    releaseMedia(this.stream)
    this.tap?.port.close()
    this.socket.close()
    void this.context.close()
    this.onEnd(reason)
  }
}
