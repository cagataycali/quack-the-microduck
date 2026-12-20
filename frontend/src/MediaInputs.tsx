import { useEffect, useState } from 'preact/hooks'
import {
  activeCamera,
  activeMic,
  chooseInput,
  inputs,
  rememberInput,
  savedInput,
  type InputKind,
} from './media'

export function MediaInputs({ camera = false }: { camera?: boolean }) {
  const [devices, setDevices] = useState<MediaDeviceInfo[]>([])
  const [selection, setSelection] = useState(() => ({
    audioinput: savedInput('audioinput'),
    videoinput: savedInput('videoinput'),
  }))
  useEffect(() => {
    let open = true
    const refresh = () =>
      void inputs().then(list => {
        if (open) setDevices(list)
      })
    refresh()
    navigator.mediaDevices?.addEventListener('devicechange', refresh)
    return () => {
      open = false
      navigator.mediaDevices?.removeEventListener('devicechange', refresh)
    }
  }, [])
  function picker(kind: InputKind) {
    const audio = kind === 'audioinput'
    const shared = audio ? activeMic() : activeCamera()
    const options = devices.filter(d => d.kind === kind)
    const auto = chooseInput(devices, kind, '')
    const value = options.some(d => d.deviceId === selection[kind]) ? selection[kind] : ''
    return (
      <label class="field">
        {audio ? 'Microphone' : 'Camera'}
        <select
          value={shared ? '' : value}
          disabled={!!shared || !options.length}
          onChange={e => {
            const id = e.currentTarget.value
            rememberInput(kind, id)
            setSelection({ ...selection, [kind]: id })
          }}
        >
          <option value="">
            {shared
              ? 'Shared · ' + (shared.label || (audio ? 'Active microphone' : 'Active camera'))
              : auto
                ? 'Auto · ' + auto.label
                : options.length
                  ? 'Choose a device'
                  : 'Browser default'}
          </option>
          {options.map(d => (
            <option key={d.deviceId} value={d.deviceId}>
              {d.label}
            </option>
          ))}
        </select>
      </label>
    )
  }
  return (
    <>
      <div class={camera ? 'interaction-choices inputs' : 'inputs'}>
        {camera && picker('videoinput')}
        {picker('audioinput')}
      </div>
      {(!devices.some(d => d.kind === 'audioinput') ||
        (camera && !devices.some(d => d.kind === 'videoinput'))) && (
        <p>Device names appear after you allow access. Your browser may use its defaults the first time.</p>
      )}
    </>
  )
}
