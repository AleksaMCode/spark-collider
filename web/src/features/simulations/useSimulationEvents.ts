import { type Query, type QueryKey, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { followStream } from '@/api/eventStream'
import type { SimulationPageView, SimulationView } from '@/api/generated/types.gen'
import { STATUS_LABELS } from './status'

/** Where the server streams what happens to every simulation. */
export const EVENTS_URL = '/api/events'

/** Whether a cached query is one of the pages of the list of simulations. */
export function isSimulationPage(query: Query): boolean {
  const key = query.queryKey[0]
  return typeof key === 'object' && key !== null && '_id' in key && key._id === 'getApiSimulations'
}

/**
 * What the stream sent, if it is a simulation; nothing if it is anything else. Only what the list
 * relies on is checked: the generated checks expect whole numbers of 64 bits as "bigint", which
 * is not what JSON gives.
 */
export function readSimulation(data: string): SimulationView | undefined {
  let sent: unknown
  try {
    sent = JSON.parse(data)
  } catch {
    return undefined
  }
  if (typeof sent !== 'object' || sent === null) {
    return undefined
  }
  const { id, status, completedRuns, targetRuns, spec } = sent as Record<string, unknown>
  const isSimulation =
    typeof id === 'string' &&
    typeof status === 'string' &&
    status in STATUS_LABELS &&
    typeof completedRuns === 'number' &&
    typeof targetRuns === 'number' &&
    typeof spec === 'object' &&
    spec !== null
  return isSimulation ? (sent as SimulationView) : undefined
}

/** The id of the simulation a removal tells of, if the stream sent one. */
function readRemovedId(data: string): string | undefined {
  try {
    const sent: unknown = JSON.parse(data)
    return typeof sent === 'object' && sent !== null && 'id' in sent && typeof sent.id === 'string'
      ? sent.id
      : undefined
  } catch {
    return undefined
  }
}

/**
 * Keeps the pages of the list up to date with the server's event stream, and says whether the
 * stream is connected.
 *
 * A simulation that only progressed is changed in place, in every page that shows it. That is
 * the common case, and needs no request. Anything that can move simulations between pages, or
 * in and out of a filter, makes the pages be fetched again: a new simulation, a change of status,
 * a removal, or a connection that was lost and came back. So does anything at all while a page
 * could not be fetched.
 *
 * @param onRemoved told the id of every simulation the server says was removed
 */
export function useSimulationEvents(onRemoved?: (id: string) => void): { connected: boolean } {
  const queryClient = useQueryClient()
  const [connected, setConnected] = useState(false)
  // The newest of what to do with a removal, without opening the stream again when it changes.
  const removedRef = useRef(onRemoved)
  useEffect(() => {
    removedRef.current = onRemoved
  })

  useEffect(() => {
    // A page that is still being fetched for the first time is not fetched again when it is only
    // invalidated: the request on its way is kept, and its answer, which may be from before the
    // change, counts as the new one. So requests on their way are cancelled first.
    const fetchAgain = () =>
      void queryClient
        .cancelQueries({ predicate: isSimulationPage })
        .then(() => queryClient.invalidateQueries({ predicate: isSimulationPage }))

    // Each simulation as the stream last told of it: its status tells news from progress, and
    // all of it is newer than a page that was read before it.
    const told = new Map<string, SimulationView>()

    // A page that arrives can have been read before progress the stream told of while it was on
    // its way, as a page shown for the first time, which no row could be changed in yet. Its
    // rows that are older than what was told, by when the server last changed them, are put
    // right. Only for the same status: another status has every page fetched again anyway. Not
    // for what is written here, which is what was told.
    const unsubscribe = queryClient.getQueryCache().subscribe((change) => {
      if (
        change.type !== 'updated' ||
        change.action.type !== 'success' ||
        change.action.manual ||
        !isSimulationPage(change.query)
      ) {
        return
      }
      const page = change.query.state.data as SimulationPageView | undefined
      let putRight = false
      const items = page?.items.map((item) => {
        const newer = told.get(item.id)
        if (
          newer &&
          newer.status === item.status &&
          Date.parse(newer.updatedAt) > Date.parse(item.updatedAt)
        ) {
          putRight = true
          return newer
        }
        return item
      })
      if (page && items && putRight) {
        queryClient.setQueryData<SimulationPageView>(change.query.queryKey, { ...page, items })
      }
    })

    const onSimulation = (event: MessageEvent<string>) => {
      const simulation = readSimulation(event.data)
      if (!simulation) {
        return
      }
      const before = told.get(simulation.id)?.status
      told.set(simulation.id, simulation)

      // A page that could not be fetched is still owed. The stream being connected does not mean
      // every request gets through, as when the server came back at another address and some
      // requests still go to the old one for a while. So anything the stream tells of is a
      // reason to ask again, unless a page is being asked for already. Only for a page that is
      // on screen: asking again fetches those, so one that failed and is no longer shown would
      // stay as it is, and have the page that is shown fetched for every event. It is fetched
      // when it is shown again.
      const pages = queryClient.getQueryCache().findAll({ predicate: isSimulationPage })
      const onScreen = pages.filter((query) => query.isActive())
      const owed =
        onScreen.some((query) => query.state.status === 'error') &&
        !onScreen.some((query) => query.state.fetchStatus === 'fetching')

      // No page that was fetched shows it, so there is no row to change. The pages are fetched
      // again only for news: a simulation not told of before, which may be new, or another
      // status, which may move it into a page. More progress of one that no page shows, as a
      // running one while the finished ones are shown, changes none of them.
      const showing = pages.some((query) =>
        (query.state.data as SimulationPageView | undefined)?.items.some(
          (item) => item.id === simulation.id,
        ),
      )
      if (!showing) {
        if (before !== simulation.status || owed) {
          fetchAgain()
        }
        return
      }

      // A page on its way may have been read before this, and its answer would take the place
      // of the row changed here. So pages on their way are cancelled first, and the row changed
      // once that is done: a cancelled page puts back what it had, which would otherwise undo the
      // change. They were on their way for a reason, so they are asked for again after it.
      const onTheirWay = queryClient
        .getQueryCache()
        .findAll({ predicate: isSimulationPage, fetchStatus: 'fetching' })
        .map(({ queryKey }) => queryKey)
      void queryClient
        .cancelQueries({ predicate: isSimulationPage })
        .then(() => showChange(simulation, onTheirWay, owed))
    }

    const showChange = (simulation: SimulationView, onTheirWay: QueryKey[], owed: boolean) => {
      // Only progress when every page that shows the simulation shows it with the same status:
      // a page that holds it with another status, or none that holds it, may now be wrong.
      let shownAnywhere = false
      let statusChanged = false
      for (const query of queryClient.getQueryCache().findAll({ predicate: isSimulationPage })) {
        // Changing a page counts as a new answer for it, which would make a page that is to be
        // fetched again look up to date. A page that does not show the simulation is left
        // alone, and one that was to be fetched again still is after its row is changed.
        const wasInvalidated = query.state.isInvalidated
        const page = query.state.data as SimulationPageView | undefined
        const shown = page?.items.find((item) => item.id === simulation.id)
        if (!page || !shown) {
          continue
        }
        shownAnywhere = true
        if (shown.status !== simulation.status) {
          statusChanged = true
        }
        queryClient.setQueryData<SimulationPageView>(query.queryKey, {
          ...page,
          items: page.items.map((item) => (item.id === simulation.id ? simulation : item)),
        })
        if (wasInvalidated) {
          void queryClient.invalidateQueries({
            queryKey: query.queryKey,
            exact: true,
            refetchType: 'none',
          })
        }
      }
      // Changing a row makes a page that could not be fetched look as if it had been: it is
      // shown again, with what it had before. It is still owed, and asked for.
      if (!shownAnywhere || statusChanged || owed) {
        fetchAgain()
        return
      }
      for (const queryKey of onTheirWay) {
        void queryClient.invalidateQueries({ queryKey, exact: true })
      }
    }

    const onOpen = () => {
      setConnected(true)
      // Whatever happened while there was no connection was not told.
      fetchAgain()
    }
    const onError = () => setConnected(false)

    const onRemovedEvent = (event: MessageEvent<string>) => {
      fetchAgain()
      const id = readRemovedId(event.data)
      if (id !== undefined) {
        told.delete(id)
        removedRef.current?.(id)
      }
    }

    // Opened again if the browser gives up on it, as while the server is gone.
    const stop = followStream(EVENTS_URL, (stream) => {
      stream.addEventListener('simulation', onSimulation)
      stream.addEventListener('removed', onRemovedEvent)
      stream.addEventListener('open', onOpen)
      stream.addEventListener('error', onError)
    })
    return () => {
      stop()
      unsubscribe()
    }
  }, [queryClient])

  return { connected }
}
