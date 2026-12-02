import { useQuery } from '@tanstack/react-query'
import { isApiError } from '@/api/errors'
import { getApiSimulationsByIdSnapshotOptions } from '@/api/generated/@tanstack/react-query.gen'
import type { SimulationView } from '@/api/generated/types.gen'
import { savedNote } from './saved'

/**
 * When the beam of a simulation was last saved, which is where the simulation continues from.
 *
 * Asked for when the page opens, and again whenever the event stream of the simulation is
 * connected. From then on the stream tells of every snapshot as it is saved (see
 * useSimulationLive).
 */
export function SavedLine({ simulation }: { simulation: SimulationView }) {
  const snapshot = useQuery({
    ...getApiSimulationsByIdSnapshotOptions({ path: { id: simulation.id } }),
    // A simulation that has no snapshot yet is answered with "not found", which asking again
    // does not change.
    retry: false,
  })

  // Shown only if it says when: a time that cannot be read is not worth taking the page down for.
  if (snapshot.data && !Number.isNaN(Date.parse(snapshot.data.savedAt))) {
    // "Today" is the day the snapshot was last heard of, which is today unless the page was
    // left open overnight with nothing happening.
    const { saved, since } = savedNote(simulation, snapshot.data, new Date(snapshot.dataUpdatedAt))
    return (
      <p className="text-sm text-muted-foreground" role="status">
        <span className="text-foreground">{saved}</span>
        {since && <> · {since}</>}
      </p>
    )
  }
  // Only when the server said so. If it could not be asked, nothing is claimed.
  const error: unknown = snapshot.error
  if (isApiError(error) && 'status' in error && error.status === 404) {
    return (
      <p className="text-sm text-muted-foreground" role="status">
        Beam not saved yet
      </p>
    )
  }
  return null
}
