import type { SimulationView, SnapshotView } from '@/api/generated/types.gen'

/** What the stream sent, if it is a snapshot; nothing if it is anything else. */
export function readSnapshot(data: string): SnapshotView | undefined {
  let sent: unknown
  try {
    sent = JSON.parse(data)
  } catch {
    return undefined
  }
  if (typeof sent !== 'object' || sent === null) {
    return undefined
  }
  const { run, particleCount, savedAt } = sent as Record<string, unknown>
  const isSnapshot =
    typeof run === 'number' &&
    typeof particleCount === 'number' &&
    typeof savedAt === 'string' &&
    !Number.isNaN(Date.parse(savedAt))
  return isSnapshot ? (sent as SnapshotView) : undefined
}

const TIME = new Intl.DateTimeFormat(undefined, { timeStyle: 'short' })
const DAY_AND_TIME = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' })
const NUMBER = new Intl.NumberFormat()

/** When something happened: the time alone for today, and the day with it for any other day. */
export function when(at: Date, now: Date): string {
  return at.toDateString() === now.toDateString()
    ? `at ${TIME.format(at)}`
    : `on ${DAY_AND_TIME.format(at)}`
}

/** What is said about when the beam of a simulation was last saved. */
export type SavedNote = {
  /** After which run the beam was saved, and when. */
  saved: string
  /** What that means for the runs completed since, if there are any. */
  since?: string
}

/**
 * What to say about the latest snapshot of a simulation.
 *
 * A simulation continues from its snapshot, and does the runs it completed after it again. So
 * for one that goes on, it is said how many runs it is ahead of its snapshot, and for one that
 * ended with runs after its snapshot, which runs continuing it would do again.
 */
export function savedNote(
  simulation: SimulationView,
  snapshot: SnapshotView,
  now: Date,
): SavedNote {
  const at = when(new Date(snapshot.savedAt), now)
  const saved =
    snapshot.run === 0
      ? `Beam saved before its first run, ${at}`
      : `Beam saved after run ${NUMBER.format(snapshot.run)}, ${at}`
  // What is known of the simulation can be a moment older than what is known of its snapshot.
  const ahead = Math.max(0, simulation.completedRuns - snapshot.run)
  if (ahead === 0 || simulation.status === 'FINISHED') {
    return { saved }
  }
  if (simulation.status === 'QUEUED' || simulation.status === 'RUNNING') {
    return { saved, since: ahead === 1 ? '1 run since' : `${NUMBER.format(ahead)} runs since` }
  }
  const first = NUMBER.format(snapshot.run + 1)
  const last = NUMBER.format(simulation.completedRuns)
  return {
    saved,
    since:
      ahead === 1
        ? `Continuing does run ${first} again`
        : `Continuing does runs ${first} to ${last} again`,
  }
}
