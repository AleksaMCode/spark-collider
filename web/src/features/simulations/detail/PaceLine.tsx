import type { RunOverview, SimulationView } from '@/api/generated/types.gen'
import {
  computingPace,
  computingWithin,
  length,
  pace,
  roughLength,
  timeComputing,
  timeLeft,
} from './pace'

/**
 * How fast a simulation goes. While it runs: how often a run completes, how much of that time is
 * computing, and about how long it still needs. Otherwise: how long the server computes a run,
 * and how long it computed in all.
 */
export function PaceLine({
  simulation,
  runs,
}: {
  simulation: SimulationView
  runs: RunOverview[]
}) {
  const computing = computingPace(runs)
  const perRun = pace(runs)
  // The computing in the time from one run to the next, from the same runs as that time.
  const within = computingWithin(runs)
  const left = timeLeft(simulation, runs)

  if (left !== undefined && perRun !== undefined) {
    return (
      <p className="text-sm text-muted-foreground" role="status">
        A run every <span className="text-foreground">{length(perRun)}</span>
        {within !== undefined && <>, {length(within)} of it computing</>}
        {' · '}
        <span className="text-foreground">{roughLength(left)}</span> left
      </p>
    )
  }
  if (computing === undefined) {
    return null
  }
  // Runs stored by an older server do not say how long they took, so a total without them is
  // only of the runs that do, and says so.
  const measured = runs.filter((run) => typeof run.durationMillis === 'number').length
  const of =
    measured === runs.length
      ? 'in all'
      : measured === 1
        ? 'in the 1 run that was measured'
        : `in the ${measured} runs that were measured`
  return (
    <p className="text-sm text-muted-foreground" role="status">
      <span className="text-foreground">{length(computing)}</span> of computing per run
      {' · '}
      {length(timeComputing(runs))} of computing {of}
    </p>
  )
}
