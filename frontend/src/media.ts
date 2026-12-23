export function resampler(from: number, to: number) {
  if (from === to) return (input: Float32Array) => input
  const ratio = from / to
  let rest = new Float32Array(0)
  let at = 0
  return (input: Float32Array) => {
    const all = new Float32Array(rest.length + input.length)
    all.set(rest)
    all.set(input, rest.length)
    const out: number[] = []
    if (ratio > 1) {
      while (at + ratio <= all.length) {
        const start = Math.floor(at)
        const end = Math.max(start + 1, Math.floor(at + ratio))
        let sum = 0
        for (let i = start; i < end; i++) sum += all[i]
        out.push(sum / (end - start))
        at += ratio
      }
    } else {
      while (at + 1 < all.length) {
        const i = Math.floor(at)
        out.push(all[i] + (all[i + 1] - all[i]) * (at - i))
        at += ratio
      }
    }
    const used = Math.min(Math.floor(at), all.length)
    rest = all.slice(used)
    at -= used
    return Float32Array.from(out)
  }
}

export function toPcm(samples: Float32Array) {
  const pcm = new Int16Array(samples.length)
  samples.forEach((v, i) => (pcm[i] = Math.max(-1, Math.min(1, v)) * 32767))
  return pcm
}

const rms = (samples: Float32Array) =>
  Math.sqrt(samples.reduce((sum, v) => sum + v * v, 0) / Math.max(1, samples.length))
/** From 0 to 1, for a picture of the sound. Somebody who speaks normally comes near the top. */
export const loudness = (samples: Float32Array) => Math.min(1, rms(samples) * 6)

export class EchoGuard {
  private level = 0
  private loud = 0
  private spoke = 0
  private speaking = false
  private open = false

  check(samples: Float32Array, rate: number, speaking: boolean): 'open' | 'echo' | 'interrupt' {
    if (!speaking) {
      this.speaking = this.open = false
      return 'open'
    }
    const seconds = samples.length / rate
    if (!this.speaking) {
      this.speaking = true
      this.loud = this.spoke = 0
    }
    if (this.open) return 'open'
    this.spoke += seconds
    const level = rms(samples)
    if (this.spoke < 0.5) {
      this.level = Math.max(this.level * 0.97, level)
      return 'echo'
    }
    if (level > Math.max(0.02, this.level * 2)) {
      this.loud += seconds
      this.open = this.loud >= 0.2
      return this.open ? 'interrupt' : 'echo'
    }
    this.loud = Math.max(0, this.loud - seconds)
    this.level = Math.max(level, this.level * 0.5 ** (seconds / 1.5))
    return 'echo'
  }
}

const microphones = new Set<MediaStreamTrack>()
const cameras = new Set<MediaStreamTrack>()
export const activeCamera = () => [...cameras].find(t => t.readyState === 'live')
export type InputKind = 'audioinput' | 'videoinput'
export const activeMic = () => [...microphones].find(t => t.readyState === 'live')
const key = (kind: InputKind) => 'duck-input-' + kind
export const rememberInput = (kind: InputKind, id: string) => {
  if (id) localStorage.setItem(key(kind), id)
  else localStorage.removeItem(key(kind))
}
export const savedInput = (kind: InputKind) => localStorage.getItem(key(kind)) || ''

export async function inputs() {
  try {
    return (await navigator.mediaDevices.enumerateDevices()).filter(
      d =>
        d.kind !== 'audiooutput' &&
        d.deviceId &&
        d.label &&
        !['default', 'communications'].includes(d.deviceId),
    )
  } catch {
    return []
  }
}

const phone = /iphone|continuity|desk view/i
const onboard = /macbook|imac|facetime|built[ -]?in|internal|studio display|mac mini|mac studio/i

export function chooseInput(devices: MediaDeviceInfo[], kind: InputKind, selected: string) {
  const options = devices.filter(d => d.kind === kind)
  const local = options.filter(d => !phone.test(d.label))
  return options.find(d => d.deviceId === selected) ?? local.find(d => onboard.test(d.label)) ?? local[0]
}

export class InputError extends Error {}

function preferred(devices: MediaDeviceInfo[], kind: InputKind) {
  const id = savedInput(kind)
  const selected = chooseInput(devices, kind, id)
  if (
    !selected &&
    devices.some(d => d.kind === kind) &&
    navigator.platform.startsWith('Mac') &&
    navigator.maxTouchPoints < 2
  )
    throw new InputError(
      'Choose a ' +
        (kind === 'audioinput' ? 'microphone' : 'camera') +
        ' to use. Only phone inputs are available.',
    )
  return selected?.deviceId
}

export function releaseMedia(stream?: MediaStream) {
  stream?.getTracks().forEach(t => {
    microphones.delete(t)
    cameras.delete(t)
    t.onended = null
    t.stop()
  })
}

export async function capture(panelCamera = false) {
  const devices = await inputs()
  const active = activeMic()
  const camera = panelCamera ? activeCamera() : undefined
  const requestVideo = panelCamera && !camera
  const audio = active ? undefined : preferred(devices, 'audioinput')
  const video = requestVideo ? preferred(devices, 'videoinput') : undefined
  const open = (mic?: string, cam?: string) =>
    active && !requestVideo
      ? Promise.resolve(new MediaStream())
      : navigator.mediaDevices.getUserMedia({
          audio: active
            ? false
            : {
                channelCount: 1,
                echoCancellation: true,
                noiseSuppression: true,
                autoGainControl: true,
                ...(mic && { deviceId: { exact: mic } }),
              },
          video: requestVideo
            ? {
                width: { ideal: 640 },
                height: { ideal: 480 },
                ...(cam ? { deviceId: { exact: cam } } : { facingMode: 'user' }),
              }
            : false,
        })
  let stream = await open(audio, video)
  try {
    if ((!active && !audio) || (requestVideo && !video)) {
      const visible = await inputs()
      const mic = active ? undefined : audio || preferred(visible, 'audioinput')
      const cam = requestVideo ? video || preferred(visible, 'videoinput') : undefined
      if (
        (!audio && mic && stream.getAudioTracks()[0]?.getSettings().deviceId !== mic) ||
        (!video && cam && stream.getVideoTracks()[0]?.getSettings().deviceId !== cam)
      ) {
        releaseMedia(stream)
        stream = await open(mic, cam)
      }
    }
    if (active) {
      if (active.readyState !== 'live') throw new InputError('The shared microphone disconnected.')
      stream.addTrack(active.clone())
    }
    if (camera) {
      if (camera.readyState !== 'live') throw new InputError('The shared camera disconnected.')
      stream.addTrack(camera.clone())
    }
    if (!stream.getAudioTracks()[0] || (panelCamera && !stream.getVideoTracks()[0]))
      throw new InputError('An input is missing. Choose another device and start again.')
    microphones.add(stream.getAudioTracks()[0])
    if (panelCamera) cameras.add(stream.getVideoTracks()[0])
    return stream
  } catch (e) {
    releaseMedia(stream)
    throw e
  }
}

export function listen(
  context: AudioContext,
  stream: MediaStream,
  receive: (data: Float32Array) => void,
  failed: () => void,
) {
  const tap = new AudioWorkletNode(context, 'mic')
  const mute = context.createGain()
  mute.gain.value = 0
  tap.onprocessorerror = failed
  tap.port.onmessage = ({ data }) => receive(data)
  context
    .createMediaStreamSource(new MediaStream(stream.getAudioTracks()))
    .connect(tap)
    .connect(mute)
    .connect(context.destination)
  return tap
}

export function inputError(e: unknown) {
  if (e instanceof InputError) return e.message
  if (e instanceof DOMException) {
    if (e.name === 'NotAllowedError')
      return 'This browser may not use the microphone or camera. Allow it for this page, then try again.'
    if (e.name === 'OverconstrainedError' || e.name === 'NotFoundError')
      return 'That microphone or camera is not there any more. Choose another one and try again.'
    if (e.name === 'NotReadableError' || e.name === 'AbortError')
      return 'Could not open the microphone or camera. Close other apps that use it. Choose another one if that does not help.'
  }
  return 'Could not start the microphone or camera. Choose another one and try again.'
}
