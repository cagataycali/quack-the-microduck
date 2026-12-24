import { useEffect, useState } from 'preact/hooks'
import { api, settle, titleCase, type Answer } from '../api'
import { Details, Line, Reading, useJob, type Care } from './kit'
type Values = Record<string, unknown>
function value(item: unknown): string {
  if (item == null) return '—'
  if (Array.isArray(item)) return item.map(value).join(' · ')
  if (typeof item === 'object')
    return Object.entries(item)
      .map(([k, v]) => titleCase(k) + ' ' + value(v))
      .join(' / ')
  if (typeof item === 'boolean') return item ? 'Yes' : 'No'
  return typeof item === 'number' ? Number(item.toFixed(4)).toString() : String(item)
}
function ValuesList({ data }: { data?: Values | null }) {
  return (
    <>
      {Object.entries(data ?? {}).map(([key, item]) => (
        <Line key={key} label={titleCase(key)}>
          {value(item)}
        </Line>
      ))}
    </>
  )
}
function Measurements({ data }: { data: Values }) {
  const model = data.model as Values
  const links = (model?.skeleton ?? []) as { name: string; parent?: number }[]
  const names = (model?.joint_names ?? []) as string[]
  const hearing = data.hearing as Values
  return (
    <>
      {data.sample_time_ms != null && (
        <Line label="Robot clock">{new Date(Number(data.sample_time_ms)).toISOString()}</Line>
      )}
      <Line label="Monotonic time (ns)">{value(data.t_ns)}</Line>
      <Line label="Local frame age (ms)">{value(data.frame_age_ms)}</Line>
      {hearing && (
        <>
          <Line label="Sharp sounds">{value(hearing.noises)}</Line>
          <Line label="Voices">{value(hearing.voices)}</Line>
          <p>Voice counts can include the duck’s own sounds.</p>
        </>
      )}
      {Object.entries({
        imu: 'Balance sensor',
        odom: 'Steps since it started',
        frames: 'Where its sensors sit',
        camera: 'Camera',
        detectors: 'Recognition timing',
        soccer: 'Ball tracking',
        laser: 'Laser tracking',
        follow: 'Following',
        theremin: 'Theremin',
        chorale: 'Choir',
      }).map(([key, label]) => {
        const group = data[key] as Values
        return (
          group &&
          Object.keys(group).length > 0 && (
            <Details key={key} title={label}>
              <ValuesList data={group} />
            </Details>
          )
        )
      })}
      {Array.isArray(data.impact_guard) && (
        <Details title="Joints that brake a fall">
          {data.impact_guard.map((state, i) => (
            <Line key={i} label={titleCase(names[i] ?? 'Joint ' + (i + 1))}>
              {state == null ? '—' : ['Armed', 'Braking', 'Holding softly'][state]}
            </Line>
          ))}
        </Details>
      )}
      {model && (
        <Details title="Shape of its body">
          <Line label="Trunk height (m)">{value(model.trunk_height_m)}</Line>
          <Line label="Depth field of view (°)">{value(model.tof_fov_deg)}</Line>
          {((data.skeleton as Values[]) ?? []).map((pose, i) => {
            const link = links[i],
              parent = link?.parent
            return (
              <div key={i}>
                <h4>
                  {link?.name ?? i + 1}
                  {parent != null ? ' · from ' + links[parent]?.name : ''}
                </h4>
                <ValuesList data={pose} />
              </div>
            )
          })}
        </Details>
      )}
    </>
  )
}
function Frames({ care }: { care: Care }) {
  const { run, note, busy } = useJob()
  const [encoding, choose] = useState('h264')
  return (
    <Details title="Send video to a receiver">
      <p>The duck goes on sending after you close this page. Stop here to end it.</p>
      <Reading<Values> care={care} call="media.stream" interval={5000}>
        {({ data, again }) => (
          <>
            <ValuesList data={data} />
            {data.streaming ? (
              <button
                class="secondary"
                disabled={busy}
                onClick={() =>
                  void run('Stopping', async () => {
                    await care.ask('media.stream', { action: 'stop' })
                    await again()
                  })
                }
              >
                Stop sending
              </button>
            ) : care.receiver ? (
              <form
                onSubmit={e => {
                  e.preventDefault()
                  const params = Object.fromEntries(new FormData(e.currentTarget))
                  void run(
                    'Starting',
                    async () => {
                      await care.ask('media.stream', {
                        action: 'start',
                        encoding,
                        fps: Number(params.fps),
                        quality: Number(params.quality),
                        longest: Number(params.longest),
                      })
                      await again()
                    },
                    [
                      `Send live video to ${care.receiver}? The robot may also send its Hugging Face access token. Only continue if you trust this receiver.`,
                      'Send video',
                    ],
                  )
                }}
              >
                <p>{care.receiver}</p>
                <label class="field">
                  Encoding
                  <select value={encoding} onChange={e => choose(e.currentTarget.value)}>
                    <option value="h264">H.264</option>
                    <option value="jpeg">JPEG</option>
                  </select>
                </label>
                <label class="field">
                  Frames per second
                  <input required name="fps" type="number" min={1} max={30} defaultValue="5" />
                </label>
                <label class="field">
                  Longest side (px)
                  <input required name="longest" type="number" min={64} max={1920} defaultValue="640" />
                </label>
                <label class="field">
                  Quality
                  <input required name="quality" type="number" min={1} max={100} defaultValue="70" />
                </label>
                <button class="secondary" disabled={busy}>
                  Send frames
                </button>
              </form>
            ) : (
              <p>No trusted receiver configured.</p>
            )}
          </>
        )}
      </Reading>
      {note}
    </Details>
  )
}
export function Diagnostics({ care }: { care: Care }) {
  const {
    duck,
    robot: { watch },
  } = care
  const [imu, read] = useState(false)
  useEffect(() => {
    watch('diagnostics', 'diagnostics')
    return () => watch('diagnostics', '')
  }, [watch])
  useEffect(() => {
    watch('head', imu ? 'imu' : '')
    return () => watch('head', '')
  }, [watch, imu])
  return (
    <div class="measurements">
      <Reading<Values> care={care} call="hello">
        {({ data }) => <ValuesList data={data} />}
      </Reading>
      {duck.diagnostics && <Measurements data={duck.diagnostics} />}
      {duck.online && (
        <>
          <label class="check">
            <input type="checkbox" checked={imu} onChange={e => read(e.currentTarget.checked)} />
            Read the head’s motion sensor too
          </label>
          {imu && (
            <>
              {duck.imu?.info?.sensor && (
                <>
                  <p>
                    {duck.imu.info.sensor === 'BMI088'
                      ? 'Values use the sensor’s tilted axes.'
                      : 'x points forward, y to the left and z up, as seen from the head.'}
                  </p>
                  <ValuesList data={duck.imu.info} />
                </>
              )}
              {duck.imu?.seen ? (
                <ValuesList data={duck.imu.seen} />
              ) : (
                <p>{duck.imu?.trouble || 'Waiting for head samples…'}</p>
              )}
            </>
          )}
          <Frames care={care} />
        </>
      )}
    </div>
  )
}

export function ReportTopic({ care }: { care: Care }) {
  const { duck } = care
  const { busy, run, note } = useJob()
  return (
    <>
      <p>
        One file with the duck’s status and the logs of its programs, for the people who help you. It is
        saved on this device. Look through it for personal data before you share it.
      </p>
      <button
        class="secondary"
        disabled={busy}
        onClick={() =>
          void run('Collecting', async () => {
            const report = await settle(
              duck.id,
              await api<Answer<Values>>('firmware/' + duck.id + '/report', {}),
            )
            const link = document.createElement('a')
            link.href = URL.createObjectURL(
              new Blob([JSON.stringify(report)], { type: 'application/json' }),
            )
            link.download = 'microduck-report.json'
            link.click()
            setTimeout(() => URL.revokeObjectURL(link.href), 30000)
            return 'Saved as microduck-report.json'
          })
        }
      >
        Download report
      </button>
      {note}
    </>
  )
}
