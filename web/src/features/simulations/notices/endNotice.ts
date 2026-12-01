import type { SimulationStatus, SimulationView } from '@/api/generated/types.gen'

/** What is said when a simulation ends, and how. */
export type EndNotice = {
  /** Good news, bad news, or neither. */
  kind: 'finished' | 'failed' | 'interrupted'
  title: string
  description: string
  /** Whether it stays until it is dismissed. Bad news does: it must not be missed. */
  stays: boolean
}

const NUMBER = new Intl.NumberFormat()

/** The statuses a simulation ends in without anyone having asked for it. */
const ENDS: SimulationStatus[] = ['FINISHED', 'FAILED', 'INTERRUPTED']

/**
 * What to say about a simulation the event stream told of, if it just ended.
 *
 * The stream tells of a simulation whenever it changes, so one that is told of in a status it
 * ends in has just got there, unless it was told of in that status before. A simulation that
 * was stopped is not news: someone asked for that.
 *
 * @param before the status the stream last told of for this simulation, if it told of it before
 */
export function endNoticeFor(
  simulation: SimulationView,
  before: SimulationStatus | undefined,
): EndNotice | undefined {
  if (!ENDS.includes(simulation.status) || before === simulation.status) {
    return undefined
  }
  const name = simulation.id.slice(0, 8)
  const runs = `${NUMBER.format(simulation.completedRuns)} of ${NUMBER.format(simulation.targetRuns)} runs`
  switch (simulation.status) {
    case 'FINISHED':
      return {
        kind: 'finished',
        title: `Simulation ${name} finished`,
        description: `It completed ${runs}.`,
        stays: false,
      }
    case 'FAILED':
      return {
        kind: 'failed',
        title: `Simulation ${name} failed`,
        description: `${simulation.error ?? 'The server gave no reason.'} It completed ${runs}, and can be continued.`,
        stays: true,
      }
    default:
      return {
        kind: 'interrupted',
        title: `Simulation ${name} was interrupted`,
        description: `The server stopped while it ran. It completed ${runs}, and can be continued.`,
        stays: false,
      }
  }
}
