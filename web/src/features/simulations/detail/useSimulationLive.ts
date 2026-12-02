import { useQueryClient } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { followStream } from '@/api/eventStream'
import {
  getApiSimulationsByIdQueryKey,
  getApiSimulationsByIdRunsQueryKey,
  getApiSimulationsByIdSnapshotQueryKey,
} from '@/api/generated/@tanstack/react-query.gen'
import type { RunOverview } from '@/api/generated/types.gen'
import { readSimulation } from '../useSimulationEvents'
import { readSnapshot } from './saved'

/** What the stream sent, if it is the figures of a run; nothing if it is anything else. */
function readRun(data: string): RunOverview | undefined {
  let sent: unknown
  try {
    sent = JSON.parse(data)
  } catch {
    return undefined
  }
  if (typeof sent !== 'object' || sent === null) {
    return undefined
  }
  const { run, meanEnergy, meanCharge, chargeHistogram } = sent as Record<string, unknown>
  const isRun =
    typeof run === 'number' &&
    typeof meanEnergy === 'number' &&
    typeof meanCharge === 'number' &&
    Array.isArray(chargeHistogram)
  return isRun ? (sent as RunOverview) : undefined
}

/**
 * Keeps one simulation, the list of its runs and its latest snapshot up to date with its event
 * stream, and says whether the stream is connected and whether the simulation was removed.
 *
 * A run is put at the end of the runs that are known. A simulation that is continued does the
 * runs after its last snapshot again, so a run can arrive that is known already: it and what
 * came after it are replaced. If runs were missed, the list is fetched again.
 */
export function useSimulationLive(id: string): { connected: boolean; removed: boolean } {
  const queryClient = useQueryClient()
  const [connected, setConnected] = useState(false)
  const [removed, setRemoved] = useState(false)

  useEffect(() => {
    const options = { path: { id } }
    const runsKey = getApiSimulationsByIdRunsQueryKey(options)

    // What the stream tells of the simulation is newer than any answer still on its way, which
    // may have been read before the change. So a request on its way is cancelled first, and the
    // stream's is written only once that is done: a cancelled request puts back what was there
    // before it, which would otherwise come after the write. A stream that opens again starts by
    // telling of the simulation as it is, so nothing has to be fetched again then.
    const simulationKey = getApiSimulationsByIdQueryKey(options)
    const onSimulation = (event: MessageEvent<string>) => {
      const simulation = readSimulation(event.data)
      if (simulation?.id === id) {
        void queryClient
          .cancelQueries({ queryKey: simulationKey, exact: true })
          .then(() => queryClient.setQueryData(simulationKey, simulation))
      }
    }

    // Everything a run reported, for the runs from the given one on. A run that is done again
    // reports something else, so what was fetched for it before is fetched again: at once for a
    // run that is shown, and for any other when it is shown next.
    const fetchSummariesAgain = (from: number) =>
      void queryClient.invalidateQueries({
        predicate: ({ queryKey: [key] }) =>
          typeof key === 'object' &&
          key !== null &&
          '_id' in key &&
          key._id === 'getApiSimulationsByIdRunsByRun' &&
          'path' in key &&
          (key.path as { id: string; run: number }).id === id &&
          (key.path as { id: string; run: number }).run >= from,
      })

    const onRun = (event: MessageEvent<string>) => {
      const run = readRun(event.data)
      if (!run) {
        return
      }
      let missed = false
      let replaced = false
      queryClient.setQueryData<RunOverview[]>(runsKey, (known) => {
        if (!known) {
          return known
        }
        const before = known.filter((earlier) => earlier.run < run.run)
        missed = before.length !== run.run - 1
        replaced = known.some((later) => later.run >= run.run)
        return missed ? known : [...before, run]
      })
      if (missed) {
        void queryClient.invalidateQueries({ queryKey: runsKey })
      }
      if (replaced) {
        fetchSummariesAgain(run.run)
      }
    }

    // The stream tells of a snapshot when it is saved, which is newer than any answer still on
    // its way: as with the simulation, that request is cancelled before this is written.
    const snapshotKey = getApiSimulationsByIdSnapshotQueryKey(options)
    const onSnapshot = (event: MessageEvent<string>) => {
      const snapshot = readSnapshot(event.data)
      if (snapshot) {
        void queryClient
          .cancelQueries({ queryKey: snapshotKey, exact: true })
          .then(() => queryClient.setQueryData(snapshotKey, snapshot))
      }
    }

    // Whether the stream was connected before, so that this connection is a connection again.
    let connectedBefore = false
    const onOpen = () => {
      setConnected(true)
      // Runs completed while there was no connection were not told of.
      void queryClient.invalidateQueries({ queryKey: runsKey })
      // Nor were runs done again, by a simulation continued meanwhile: what they reported is
      // fetched again. Not the first time: the view fetches what it shows when it opens, also
      // when it was fetched on an earlier visit (see RunCharts).
      if (connectedBefore) {
        fetchSummariesAgain(1)
      }
      // Nor was a snapshot saved meanwhile, and the stream does not start with the latest. The
      // first time too: the page asks for the snapshot while the stream is still being
      // connected, and a snapshot saved between that answer and the connection is told of by
      // neither. From here on every one is told of. A request on its way is cancelled first:
      // one that has no answer yet is not asked again when it is only invalidated, and its
      // answer, read before the connection, would count as the new one.
      void queryClient
        .cancelQueries({ queryKey: snapshotKey, exact: true })
        .then(() => queryClient.invalidateQueries({ queryKey: snapshotKey }))
      connectedBefore = true
    }
    const onError = () => setConnected(false)

    // Opened again if the browser gives up on it, as while the server is gone.
    const stop = followStream(`/api/simulations/${id}/events`, (stream) => {
      stream.addEventListener('simulation', onSimulation)
      stream.addEventListener('run', onRun)
      stream.addEventListener('snapshot', onSnapshot)
      stream.addEventListener('removed', onRemoved)
      stream.addEventListener('open', onOpen)
      stream.addEventListener('error', onError)
    })

    function onRemoved() {
      setRemoved(true)
      // The server ends the stream after this; without closing it for good the browser, or the
      // stream itself, would open it again, for a simulation that is gone.
      stop()
    }

    return stop
  }, [id, queryClient])

  return { connected, removed }
}
