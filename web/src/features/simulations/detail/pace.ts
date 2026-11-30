import type { RunOverview, SimulationView } from '@/api/generated/types.gen'

/** The pace is that of the runs completed last, this many at most: the simulation as it goes now. */
const RECENT = 10

const SECONDS = new Intl.NumberFormat(undefined, { maximumFractionDigits: 2 })

/** How long the runs took that say how long they took, in milliseconds. */
function durations(runs: RunOverview[]): number[] {
  return runs.flatMap((run) => (typeof run.durationMillis === 'number' ? [run.durationMillis] : []))
}

/**
 * How long the server computes a run at the moment, in milliseconds: the mean of the runs
 * completed last. Nothing when none of them says how long it took, as runs stored by an older
 * server do not.
 */
export function computingPace(runs: RunOverview[]): number | undefined {
  const recent = durations(runs.slice(-RECENT))
  return recent.length > 0 ? recent.reduce((sum, took) => sum + took, 0) / recent.length : undefined
}

/** How long the server computed all runs together, in milliseconds. */
export function timeComputing(runs: RunOverview[]): number {
  return durations(runs).reduce((sum, took) => sum + took, 0)
}

/**
 * How long it is from one run to the next at the moment, in milliseconds. That is more than the
 * computing of a run: what a run reports is saved, and every so often the beam is.
 *
 * It is the middle one of the times between the runs completed last, not their mean. A
 * simulation that was stopped and continued has one long time between two runs, which says
 * nothing about how fast it goes. Nothing when fewer than two runs in a row say when they
 * completed.
 */
export function pace(runs: RunOverview[]): number | undefined {
  const recent = runs.slice(-(RECENT + 1))
  const between: number[] = []
  for (let index = 1; index < recent.length; index++) {
    const earlier = recent[index - 1]
    const later = recent[index]
    if (later.run === earlier.run + 1 && earlier.completedAt && later.completedAt) {
      const gap = Date.parse(later.completedAt) - Date.parse(earlier.completedAt)
      if (Number.isFinite(gap) && gap >= 0) {
        between.push(gap)
      }
    }
  }
  if (between.length === 0) {
    return undefined
  }
  between.sort((a, b) => a - b)
  const middle = Math.floor(between.length / 2)
  return between.length % 2 === 1 ? between[middle] : (between[middle - 1] + between[middle]) / 2
}

/**
 * How long a running simulation still needs, in milliseconds, if its remaining runs follow each
 * other as its latest ones did. Nothing for a simulation that is not running, or whose pace is
 * not known.
 */
export function timeLeft(simulation: SimulationView, runs: RunOverview[]): number | undefined {
  const perRun = pace(runs)
  if (simulation.status !== 'RUNNING' || perRun === undefined) {
    return undefined
  }
  return Math.max(0, simulation.targetRuns - simulation.completedRuns) * perRun
}

/** A length of time in words, as exact as its size calls for: "0.31 s", "45 s", "3 min 20 s". */
export function length(milliseconds: number): string {
  const seconds = milliseconds / 1000
  if (seconds < 10) {
    return `${SECONDS.format(seconds)} s`
  }
  const whole = Math.round(seconds)
  if (whole < 60) {
    return `${whole} s`
  }
  const minutes = Math.floor(whole / 60)
  if (minutes < 60) {
    const rest = whole % 60
    return rest === 0 ? `${minutes} min` : `${minutes} min ${rest} s`
  }
  const hours = Math.floor(minutes / 60)
  const rest = minutes % 60
  return rest === 0 ? `${hours} h` : `${hours} h ${rest} min`
}

/** A length of time that is only estimated, rounded so as not to promise more than is known. */
export function roughLength(milliseconds: number): string {
  const seconds = milliseconds / 1000
  if (seconds < 5) {
    return 'a few seconds'
  }
  if (seconds < 60) {
    return `about ${Math.round(seconds / 5) * 5} s`
  }
  if (seconds < 3600) {
    return `about ${Math.round(seconds / 60)} min`
  }
  return `about ${length(Math.round(seconds / 300) * 300_000)}`
}
