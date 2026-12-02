import { useEffect, useRef } from 'react'
import { matchPath, useLocation, useNavigate } from 'react-router'
import { toast } from 'sonner'
import { followStream } from '@/api/eventStream'
import type { SimulationStatus } from '@/api/generated/types.gen'
import { EVENTS_URL, readSimulation } from '../useSimulationEvents'
import { endNoticeFor } from './endNotice'

/**
 * Says so when a simulation ends, whichever screen is shown: that it finished, that it failed
 * and why, or that it was interrupted. Not for the simulation whose own page is open, which
 * shows it as it happens.
 *
 * It follows the event stream of every simulation by itself, for as long as the web interface is
 * open. The list follows the same stream for its own purpose while it is shown. Two connections
 * are kept apart on purpose: what the list does with the stream depends on what it shows, and
 * is not started or stopped by this.
 *
 * Only what ends while the stream is connected is said. What ended while the web interface was
 * closed, or the connection lost, is not said later.
 */
export function EndNotices() {
  const navigate = useNavigate()
  const { pathname } = useLocation()
  // The newest of where the reader is and how to take them elsewhere, without opening the stream
  // again when they change.
  const now = useRef({ pathname, navigate })
  useEffect(() => {
    now.current = { pathname, navigate }
  })

  useEffect(() => {
    // The status the stream last told of for each simulation, which tells an end from more of the same.
    const told = new Map<string, SimulationStatus>()

    const onSimulation = (event: MessageEvent<string>) => {
      const simulation = readSimulation(event.data)
      if (!simulation) {
        return
      }
      const notice = endNoticeFor(simulation, told.get(simulation.id))
      told.set(simulation.id, simulation.status)
      const page = `/simulations/${simulation.id}`
      // Asked of the route, not of the spelling of the address: the page of a simulation is
      // also shown for an address in capitals, or with a slash at its end. That goes for the id
      // in it too, which the server reads in capitals as well, and gives in small letters.
      const openId = matchPath('/simulations/:id', now.current.pathname)?.params.id
      if (!notice || openId?.toLowerCase() === simulation.id.toLowerCase()) {
        return
      }
      const say =
        notice.kind === 'finished'
          ? toast.success
          : notice.kind === 'failed'
            ? toast.error
            : toast.warning
      say(notice.title, {
        // The same end told twice is one notice.
        id: `${simulation.id} ${simulation.status} ${simulation.updatedAt}`,
        description: notice.description,
        duration: notice.stays ? Number.POSITIVE_INFINITY : 8000,
        closeButton: true,
        action: { label: 'Open', onClick: () => now.current.navigate(page) },
      })
    }

    return followStream(EVENTS_URL, (stream) => {
      stream.addEventListener('simulation', onSimulation)
    })
  }, [])

  return null
}
