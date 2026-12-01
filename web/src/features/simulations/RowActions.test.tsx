import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { SimulationStatus, SimulationView } from '@/api/generated/types.gen'
import App from '@/App'
import { idOf, simulation } from '@/test/data'
import { FakeEventSource } from '@/test/FakeEventSource'
import { fakeApi, refusal, type Sent } from '@/test/fakeApi'
import { actionsFor } from './status'

/** The simulations the fake server holds, which a test changes to say what it would answer. */
let held: SimulationView[]
let sent: Sent[]

/** Answers a request for the list from what is held; anything else as the test says. */
function serve(other: (request: Sent) => object | Response | undefined = () => undefined) {
  sent = fakeApi((request) => {
    if (request.method === 'GET' && request.path === '/api/simulations') {
      return { items: held, page: 1, size: 20, total: held.length, pages: 1 }
    }
    return other(request)
  })
}

function requests(method: string, path: string) {
  return sent.filter((request) => request.method === method && request.path === path)
}

async function openList() {
  render(<App />)
  await screen.findByRole('link', { name: '00000001' })
  return userEvent.setup()
}

function action(name: string) {
  return screen.queryByRole('button', { name: `${name} simulation 00000001` })
}

const ONE = `/api/simulations/${idOf(1)}`

beforeEach(() => {
  FakeEventSource.reset()
  vi.stubGlobal('EventSource', FakeEventSource)
})

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('what can be done to a simulation from the list', () => {
  it.each<[SimulationStatus, string[]]>([
    ['QUEUED', ['Stop']],
    ['RUNNING', ['Stop']],
    ['STOPPED', ['Continue', 'Remove']],
    ['INTERRUPTED', ['Continue', 'Remove']],
    ['FAILED', ['Continue', 'Remove']],
    // One that finished has nothing left to do, so there is nothing to continue.
    ['FINISHED', ['Remove']],
  ])('depends on its status: %s', async (status, offered) => {
    held = [simulation(1, { status })]
    serve()
    await openList()

    for (const name of ['Stop', 'Continue', 'Remove']) {
      expect(action(name) !== null, name).toBe(offered.includes(name))
    }
    const can = actionsFor(status)
    expect([can.stop, can.resume, can.remove].filter(Boolean)).toHaveLength(offered.length)
  })

  it('is said by a name and a tooltip, not by an icon alone', async () => {
    held = [simulation(1, { status: 'STOPPED', targetRuns: 250 })]
    serve()
    await openList()

    expect(action('Continue')).toHaveAttribute('title', 'Continue to run 250')
    expect(action('Remove')).toHaveAttribute('title', 'Remove')
  })
})

describe('stopping a simulation from the list', () => {
  it('stops one that waits at once', async () => {
    held = [simulation(1, { status: 'QUEUED', completedRuns: 0 })]
    serve((request) => {
      if (request.path === `${ONE}/stop`) {
        held = [simulation(1, { status: 'STOPPED', completedRuns: 0 })]
        return held[0]
      }
      return undefined
    })
    const user = await openList()

    await user.click(action('Stop')!)

    // The list is fetched again, and now offers what a stopped simulation can do.
    expect(
      await screen.findByRole('button', { name: 'Continue simulation 00000001' }),
    ).toBeEnabled()
    expect(action('Stop')).not.toBeInTheDocument()
    expect(requests('POST', `${ONE}/stop`)).toHaveLength(1)
  })

  it('says that one that runs is stopping, until its run is over', async () => {
    held = [simulation(1)]
    serve((request) => (request.path === `${ONE}/stop` ? held[0] : undefined))
    const user = await openList()

    await user.click(action('Stop')!)

    const stopping = await screen.findByRole('button', {
      name: 'Simulation 00000001 is stopping after the run that is under way',
    })
    expect(stopping).toBeDisabled()
    expect(action('Stop')).not.toBeInTheDocument()

    // The run is over: the server holds it as stopped, and says so.
    held = [simulation(1, { status: 'STOPPED' })]
    FakeEventSource.latest().send('simulation', simulation(1, { status: 'STOPPED' }))
    expect(
      await screen.findByRole('button', { name: 'Continue simulation 00000001' }),
    ).toBeInTheDocument()

    // Continued later, it runs again and is not being stopped any more.
    held = [simulation(1)]
    FakeEventSource.latest().send('simulation', simulation(1, { status: 'RUNNING' }))
    expect(await screen.findByRole('button', { name: 'Stop simulation 00000001' })).toBeEnabled()
  })
})

describe('continuing a simulation from the list', () => {
  it('goes on to the run it was going to, without asking how far', async () => {
    held = [simulation(1, { status: 'STOPPED' })]
    serve((request) => {
      if (request.path === `${ONE}/resume`) {
        held = [simulation(1, { status: 'QUEUED' })]
        return held[0]
      }
      return undefined
    })
    const user = await openList()

    await user.click(action('Continue')!)

    expect(
      await screen.findByRole('button', { name: 'Stop simulation 00000001' }),
    ).toBeInTheDocument()
    expect(requests('POST', `${ONE}/resume`)[0].body).toEqual({})
  })
})

describe('removing a simulation from the list', () => {
  beforeEach(() => {
    held = [
      simulation(1, { status: 'FINISHED', completedRuns: 100 }),
      simulation(2, { status: 'FINISHED', completedRuns: 100 }),
    ]
  })

  it('asks whether that is meant, naming the simulation, and leaves it when it is not', async () => {
    serve()
    const user = await openList()

    await user.click(action('Remove')!)

    const question = await screen.findByRole('alertdialog')
    expect(question).toHaveTextContent('Remove simulation 00000001?')
    expect(question).toHaveTextContent('This cannot be undone.')
    await user.click(within(question).getByRole('button', { name: 'Keep it' }))

    expect(requests('DELETE', ONE)).toHaveLength(0)
    expect(screen.getByRole('link', { name: '00000001' })).toBeInTheDocument()
  })

  it('says that it is being removed while the server is at it', async () => {
    let finish = () => {}
    serve((request) => {
      if (request.method === 'DELETE' && request.path === ONE) {
        return new Promise<Response>((resolve) => {
          finish = () => {
            held = held.filter((each) => each.id !== idOf(1))
            resolve(new Response(null, { status: 204 }))
          }
        })
      }
      return undefined
    })
    const user = await openList()
    await user.click(action('Remove')!)
    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', {
        name: 'Remove simulation',
      }),
    )

    expect(
      await screen.findByRole('button', { name: 'Simulation 00000001 is being removed' }),
    ).toBeDisabled()
    expect(action('Remove')).not.toBeInTheDocument()

    finish()
    await waitFor(() =>
      expect(screen.queryByRole('link', { name: '00000001' })).not.toBeInTheDocument(),
    )
  })

  it('is no longer ticked for a comparison, also when the stream does not tell of it', async () => {
    serve((request) => {
      if (request.method === 'DELETE' && request.path === ONE) {
        held = held.filter((each) => each.id !== idOf(1))
        return new Response(null, { status: 204 })
      }
      return undefined
    })
    const user = await openList()
    await user.click(screen.getByRole('checkbox', { name: 'Compare simulation 00000001' }))
    await user.click(screen.getByRole('checkbox', { name: 'Compare simulation 00000002' }))
    expect(screen.getByRole('link', { name: 'Compare 2' })).toBeInTheDocument()

    // The stream is not connected: nothing but the answer says the simulation is gone.
    await user.click(action('Remove')!)
    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', {
        name: 'Remove simulation',
      }),
    )

    // Only the one that was removed is unticked.
    expect(await screen.findByRole('button', { name: 'Clear the 1 ticked' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: /^Compare \d/ })).not.toBeInTheDocument()
    expect(screen.getByRole('checkbox', { name: 'Compare simulation 00000002' })).toBeChecked()
  })

  it('removes it once that is confirmed, and shows the list without it', async () => {
    serve((request) => {
      if (request.method === 'DELETE' && request.path === ONE) {
        held = held.filter((each) => each.id !== idOf(1))
        return new Response(null, { status: 204 })
      }
      return undefined
    })
    const user = await openList()

    await user.click(action('Remove')!)
    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', {
        name: 'Remove simulation',
      }),
    )

    await waitFor(() =>
      expect(screen.queryByRole('link', { name: '00000001' })).not.toBeInTheDocument(),
    )
    expect(screen.getByRole('link', { name: '00000002' })).toBeInTheDocument()
    expect(requests('DELETE', ONE)).toHaveLength(1)
  })
})

describe('something asked from the list that cannot be done', () => {
  it('is said above the list with what the server said, until something else is asked', async () => {
    held = [simulation(1, { status: 'STOPPED' })]
    let refuse = true
    serve((request) => {
      if (request.path !== `${ONE}/resume`) {
        return undefined
      }
      if (refuse) {
        return refusal(409, 'Simulation is being removed')
      }
      held = [simulation(1, { status: 'QUEUED' })]
      return held[0]
    })
    const user = await openList()

    await user.click(action('Continue')!)

    expect(await screen.findByText('That could not be done')).toBeInTheDocument()
    expect(screen.getByText('Simulation 00000001: Simulation is being removed')).toBeInTheDocument()

    refuse = false
    await user.click(action('Continue')!)

    await waitFor(() =>
      expect(screen.queryByText('That could not be done')).not.toBeInTheDocument(),
    )
  })

  it('is said when the server cannot be reached', async () => {
    held = [simulation(1)]
    serve((request) => {
      if (request.path === `${ONE}/stop`) {
        throw new TypeError('Failed to fetch')
      }
      return undefined
    })
    const user = await openList()

    await user.click(action('Stop')!)

    expect(
      await screen.findByText(/^Simulation 00000001: The server did not answer/),
    ).toBeInTheDocument()
    // It can be asked again.
    expect(action('Stop')).toBeEnabled()
  })
})
