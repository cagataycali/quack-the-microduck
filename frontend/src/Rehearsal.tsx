import { useEffect, useMemo, useRef, useState } from 'preact/hooks'
import { rehearsal, type Practice } from './moves'
import { ReplayBar } from './Replay'
import { DuckView } from './Viewer'

/** A simulated duck does the move in a picture of its own, where the big one is not free. */
export function Rehearsal({ run }: { run: Practice }) {
  const replay = useMemo(() => rehearsal(run), [run])
  const [at, show] = useState(replay.frames[0])
  const box = useRef<HTMLDivElement>(null)
  useEffect(() => box.current?.scrollIntoView({ block: 'nearest' }), [])
  return (
    <div class="rehearsal" ref={box}>
      <div class="practice-stage">
        <DuckView color="cream" name="Simulated duck" pose={at.pose} joints={at.joints} body={at.body} />
      </div>
      <ReplayBar replay={replay} show={show} />
    </div>
  )
}
