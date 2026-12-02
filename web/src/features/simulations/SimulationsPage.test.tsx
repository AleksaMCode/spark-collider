import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { SimulationPageView, SimulationView } from '@/api/generated/types.gen'
import App from '@/App'
import { FakeEventSource } from '@/test/FakeEventSource'

const SPEC: SimulationView['spec'] = {
  beamSize: 2000,
  numberOfSeeds: 40,
  runs: 100,
  crossingsPerRun: 20,
  decay: { type: 'MIXED', fluctuationRate: 0.1 },
  scaling: { k1: 0.5, k2: 0.5, k3: 1, c1: 15, c2: 15, collisionEnergy: 5.25 },
  source: { type: 'RANGED', minEnergy: 0, maxEnergy: 1, minCharge: 0, maxCharge: 1 },
  selection: 'ENERGY',
  seed: 42,
  partitions: 8,
}

function simulation(number: number, changes: Partial<SimulationView> = {}): SimulationView {
  return {
    id: `${String(number).padStart(8, '0')}-0000-4000-8000-000000000000`,
    status: 'RUNNING',
    completedRuns: 10,
    targetRuns: 100,
    spec: SPEC,
    createdAt: '2026-11-30T10:00:00Z',
    updatedAt: '2026-11-30T10:05:00Z',
    ...changes,
  }
}

function pageOf(items: SimulationView[], changes: Partial<SimulationPageView> = {}) {
  return { items, page: 1, size: 20, total: items.length, pages: 1, ...changes }
}

/** The requests for the list that were sent, as the page, size and statuses they asked for. */
let asked: { page: string | null; size: string | null; statuses: string[] }[]

/** Answers every request for the list with what the given function says for its address. */
function serveList(answer: (address: URL) => SimulationPageView | Response) {
  asked = []
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL) => {
      const address = new URL(input instanceof Request ? input.url : String(input))
      asked.push({
        page: address.searchParams.get('page'),
        size: address.searchParams.get('size'),
        statuses: address.searchParams.getAll('status'),
      })
      const answered = answer(address)
      return answered instanceof Response ? answered : Response.json(answered)
    }),
  )
}

beforeEach(() => {
  FakeEventSource.reset()
  vi.stubGlobal('EventSource', FakeEventSource)
})

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('the list of simulations', () => {
  it('shows the first page, with the status and the progress of each simulation', async () => {
    serveList(() =>
      pageOf([simulation(1), simulation(2, { status: 'FINISHED', completedRuns: 100 })]),
    )

    render(<App />)

    const rows = await screen.findAllByRole('row')
    // The header and one row for each simulation.
    expect(rows).toHaveLength(3)
    expect(within(rows[1]).getByText('00000001')).toBeInTheDocument()
    expect(within(rows[1]).getByText('Running')).toBeInTheDocument()
    expect(within(rows[1]).getByText('10 of 100 runs')).toBeInTheDocument()
    expect(within(rows[1]).getByRole('progressbar')).toHaveAttribute('aria-valuenow', '10')
    expect(within(rows[2]).getByText('Finished')).toBeInTheDocument()
    expect(screen.getByText('2 simulations')).toBeInTheDocument()
    expect(asked[0]).toEqual({ page: '1', size: '20', statuses: [] })
  })

  it('says so when there are no simulations', async () => {
    serveList(() => pageOf([], { pages: 0 }))

    render(<App />)

    expect(await screen.findByText('There are no simulations yet.')).toBeInTheDocument()
    expect(screen.getByText('Page 1 of 1')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Next page' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Previous page' })).toBeDisabled()
  })

  it('goes to the next page and back', async () => {
    serveList((address) => {
      const page = Number(address.searchParams.get('page'))
      return pageOf([simulation(page)], { page, total: 21, pages: 2 })
    })
    const user = userEvent.setup()
    render(<App />)
    await screen.findByText('00000001')

    await user.click(screen.getByRole('button', { name: 'Next page' }))

    expect(await screen.findByText('00000002')).toBeInTheDocument()
    expect(screen.getByText('Page 2 of 2')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Next page' })).toBeDisabled()
    expect(asked.at(-1)?.page).toBe('2')

    await user.click(screen.getByRole('button', { name: 'Previous page' }))

    expect(await screen.findByText('00000001')).toBeInTheDocument()
  })

  it('asks only for the statuses of the chosen filter, from the first page', async () => {
    serveList((address) => {
      const page = Number(address.searchParams.get('page'))
      return pageOf([simulation(page)], { page, total: 21, pages: 2 })
    })
    const user = userEvent.setup()
    render(<App />)
    await screen.findByText('00000001')
    await user.click(screen.getByRole('button', { name: 'Next page' }))
    await screen.findByText('00000002')

    await user.click(screen.getByRole('radio', { name: 'Active' }))

    await waitFor(() =>
      expect(asked.at(-1)).toEqual({ page: '1', size: '20', statuses: ['QUEUED', 'RUNNING'] }),
    )
  })

  it('says which filter found nothing', async () => {
    serveList((address) =>
      address.searchParams.has('status') ? pageOf([], { pages: 0 }) : pageOf([simulation(1)]),
    )
    const user = userEvent.setup()
    render(<App />)
    await screen.findByText('00000001')

    await user.click(screen.getByRole('radio', { name: 'Failed' }))

    expect(await screen.findByText('No simulations are failed.')).toBeInTheDocument()
  })

  it('says so when the server cannot be reached', async () => {
    serveList(() =>
      Response.json({ status: 500, message: 'The server failed', problems: [] }, { status: 500 }),
    )

    render(<App />)

    expect(
      await screen.findByText('The simulations could not be loaded', {}, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(screen.getByText('The server failed')).toBeInTheDocument()
  })

  it('says so when something in between answers with text instead of the server', async () => {
    serveList(() => new Response('Bad gateway', { status: 502 }))

    render(<App />)

    expect(
      await screen.findByText('The simulations could not be loaded', {}, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(
      screen.getByText('The server did not answer. Check that it is running.'),
    ).toBeInTheDocument()
  })
})

describe('live updates of the list', () => {
  it('follows the event stream of every simulation, and says when it is connected', async () => {
    serveList(() => pageOf([simulation(1)]))
    const { unmount } = render(<App />)
    await screen.findByText('00000001')
    const stream = FakeEventSource.latest()

    expect(stream.url).toBe('/api/events')
    expect(screen.getByRole('status')).toHaveTextContent('Not connected')

    stream.open()
    expect(await screen.findByText('Live')).toBeInTheDocument()

    stream.fail()
    expect(await screen.findByText('Not connected')).toBeInTheDocument()

    unmount()
    expect(stream.closed).toBe(true)
  })

  it('shows progress as it is reported, without asking the server again', async () => {
    serveList(() => pageOf([simulation(1)]))
    render(<App />)
    await screen.findByText('10 of 100 runs')
    const requests = asked.length

    FakeEventSource.latest().send('simulation', simulation(1, { completedRuns: 37 }))

    expect(await screen.findByText('37 of 100 runs')).toBeInTheDocument()
    expect(asked).toHaveLength(requests)
  })

  it.each([
    ['a simulation changes status', 'simulation', simulation(1, { status: 'FINISHED' })],
    ['a simulation is created', 'simulation', simulation(9, { status: 'QUEUED' })],
    ['a simulation is removed', 'removed', { id: simulation(1).id }],
  ])('fetches the page again when %s', async (_, event, data) => {
    serveList(() => pageOf([simulation(1)]))
    render(<App />)
    await screen.findByText('00000001')
    const requests = asked.length

    FakeEventSource.latest().send(event, data)

    await waitFor(() => expect(asked.length).toBeGreaterThan(requests))
  })

  it('does not keep a status from before a change told while the page was on its way', async () => {
    const answers: ((page: SimulationPageView) => void)[] = []
    vi.stubGlobal(
      'fetch',
      vi.fn(
        () =>
          new Promise<Response>((resolve) => answers.push((page) => resolve(Response.json(page)))),
      ),
    )
    render(<App />)
    await waitFor(() => expect(answers).toHaveLength(1))

    FakeEventSource.latest().send('simulation', simulation(1, { status: 'FINISHED' }))
    // The page that was asked for before the change answers with the status from before it.
    answers[0](pageOf([simulation(1)]))
    await waitFor(() => expect(answers).toHaveLength(2))
    answers[1](pageOf([simulation(1, { status: 'FINISHED' })]))

    await waitFor(() =>
      expect(within(screen.getAllByRole('row')[1]).getByText('Finished')).toBeInTheDocument(),
    )
    expect(within(screen.getAllByRole('row')[1]).queryByText('Running')).not.toBeInTheDocument()
    expect(answers).toHaveLength(2)
  })

  it.each([
    ['a simulation it does not show', simulation(3, { completedRuns: 40 })],
    ['a simulation it shows', simulation(1, { completedRuns: 40 })],
  ])(
    'fetches a hidden page again after a removal, although %s progressed since',
    async (_, progressed) => {
      serveList((address) =>
        address.searchParams.has('status')
          ? pageOf([simulation(1), simulation(3)])
          : pageOf([simulation(1), simulation(2, { status: 'FINISHED' })]),
      )
      const user = userEvent.setup()
      render(<App />)
      await screen.findByText('00000002')
      await user.click(screen.getByRole('radio', { name: 'Active' }))
      await screen.findByText('00000003')

      const beforeRemoval = asked.length
      FakeEventSource.latest().send('removed', { id: simulation(2).id })
      // The page that is shown is fetched again, and the hidden one is to be when it is shown.
      await waitFor(() => expect(asked.length).toBeGreaterThan(beforeRemoval))
      FakeEventSource.latest().send('simulation', progressed)
      const requests = asked.length

      await user.click(screen.getByRole('radio', { name: 'All' }))

      await waitFor(() => expect(asked.length).toBeGreaterThan(requests))
      expect(asked.at(-1)?.statuses).toEqual([])
    },
  )

  it('fetches the pages again when one page holds the simulation with another status', async () => {
    serveList((address) =>
      address.searchParams.getAll('status').includes('FINISHED')
        ? pageOf([simulation(1, { status: 'FINISHED' })])
        : pageOf([simulation(1)]),
    )
    const user = userEvent.setup()
    render(<App />)
    await screen.findByText('10 of 100 runs')
    await user.click(screen.getByRole('radio', { name: 'Finished' }))
    await waitFor(() => expect(asked.at(-1)?.statuses).toEqual(['FINISHED']))
    const requests = asked.length

    // The page that is shown already has it as finished; the page of all still has it running.
    FakeEventSource.latest().send('simulation', simulation(1, { status: 'FINISHED' }))

    await waitFor(() => expect(asked.length).toBeGreaterThan(requests))
  })

  it('does not fetch the pages again for the progress of a simulation no page shows', async () => {
    serveList(() => pageOf([simulation(1, { status: 'FINISHED' })]))
    render(<App />)
    await screen.findByText('00000001')
    const stream = FakeEventSource.latest()

    // A simulation not told of before may be new, and the pages are fetched again for it.
    let requests = asked.length
    stream.send('simulation', simulation(9, { completedRuns: 1 }))
    await waitFor(() => expect(asked.length).toBeGreaterThan(requests))
    await new Promise((resolve) => setTimeout(resolve, 50))

    // Its progress is not news to any page.
    requests = asked.length
    stream.send('simulation', simulation(9, { completedRuns: 2 }))
    stream.send('simulation', simulation(9, { completedRuns: 3 }))
    await new Promise((resolve) => setTimeout(resolve, 100))
    expect(asked).toHaveLength(requests)

    // Another status may move it into a page.
    stream.send('simulation', simulation(9, { status: 'FINISHED', completedRuns: 100 }))
    await waitFor(() => expect(asked.length).toBeGreaterThan(requests))
  })

  it('keeps progress told while a page is shown for the first time', async () => {
    // The active simulations are asked for once, and answered only when the test says so, with
    // simulation 9 as it was read then; the page of all of them shows only simulation 1.
    let answerActive: () => void = () => {}
    serveList(() => pageOf([simulation(1, { status: 'FINISHED' })]))
    const fetchList = globalThis.fetch
    vi.stubGlobal(
      'fetch',
      vi.fn((input: RequestInfo | URL, init?: RequestInit) => {
        const address = new URL(input instanceof Request ? input.url : String(input))
        if (address.searchParams.has('status')) {
          return new Promise<Response>(
            (resolve) =>
              (answerActive = () =>
                resolve(Response.json(pageOf([simulation(9, { completedRuns: 10 })])))),
          )
        }
        return fetchList(input, init)
      }),
    )
    const user = userEvent.setup()
    render(<App />)
    await screen.findByText('00000001')
    const stream = FakeEventSource.latest()
    // Simulation 9 runs, and is told of before the active ones are asked for.
    stream.send('simulation', simulation(9, { completedRuns: 9 }))

    await user.click(screen.getByRole('radio', { name: 'Active' }))
    // While the page is on its way, simulation 9 gets further.
    stream.send(
      'simulation',
      simulation(9, { completedRuns: 37, updatedAt: '2026-11-30T10:06:00Z' }),
    )
    // The page, read before that, arrives only now.
    answerActive()

    expect(await screen.findByText('37 of 100 runs')).toBeInTheDocument()
    expect(screen.queryByText('10 of 100 runs')).not.toBeInTheDocument()
  })

  it('keeps progress that is told while the page is being fetched again', async () => {
    // The first answer is from before; the second is read before the progress, and held back
    // until the test lets it go; every later one has the progress.
    let answers = 0
    let answerHeld: () => void = () => {}
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => {
        answers++
        if (answers === 1) {
          return Response.json(pageOf([simulation(1)]))
        }
        if (answers === 2) {
          return new Promise<Response>(
            (resolve) => (answerHeld = () => resolve(Response.json(pageOf([simulation(1)])))),
          )
        }
        return Response.json(pageOf([simulation(1, { completedRuns: 37 })]))
      }),
    )
    render(<App />)
    await screen.findByText('10 of 100 runs')

    // Connecting fetches the page again; while that is on its way, progress is told.
    const stream = FakeEventSource.latest()
    stream.open()
    await waitFor(() => expect(answers).toBe(2))
    stream.send('simulation', simulation(1, { completedRuns: 37 }))
    expect(await screen.findByText('37 of 100 runs')).toBeInTheDocument()

    // The answer read before the progress arrives last.
    answerHeld()

    // The progress stays, and the page was asked for again after it.
    await waitFor(() => expect(answers).toBe(3))
    await new Promise((resolve) => setTimeout(resolve, 50))
    expect(screen.getByText('37 of 100 runs')).toBeInTheDocument()
  })

  it('fetches the page again when the connection comes back', async () => {
    serveList(() => pageOf([simulation(1)]))
    render(<App />)
    await screen.findByText('00000001')
    const requests = asked.length

    FakeEventSource.latest().open()

    await waitFor(() => expect(asked.length).toBeGreaterThan(requests))
  })

  it('asks for the list again after it could not be fetched, when the stream tells of anything', async () => {
    // The server is back at another address, and what is between it and the browser still
    // sends some requests to the old one for a while: the stream is connected, the list fails.
    let reachable = true
    let held = [simulation(1)]
    serveList(() =>
      reachable
        ? pageOf(held)
        : new Response('Bad Gateway', { status: 502, statusText: 'Bad Gateway' }),
    )
    render(<App />)
    await screen.findByText('00000001')
    const stream = FakeEventSource.latest()

    reachable = false
    stream.open()
    // A simulation is created meanwhile, and starts. The list is asked for, to no avail.
    held = [simulation(2), simulation(1)]
    stream.send('simulation', simulation(2, { status: 'QUEUED', completedRuns: 0 }))
    stream.send('simulation', simulation(2, { completedRuns: 0 }))
    expect(
      await screen.findByText('The simulations could not be loaded', {}, { timeout: 5000 }),
    ).toBeInTheDocument()

    // The list can be fetched again. Nothing but the progress of that simulation is told from
    // here on, which is no news to any page: the list is still owed, and is asked for.
    reachable = true
    stream.send('simulation', simulation(2, { completedRuns: 1 }))

    expect(await screen.findByText('00000002')).toBeInTheDocument()
    expect(screen.queryByText('The simulations could not be loaded')).not.toBeInTheDocument()
    // Once it is there, progress is shown in place again, without asking.
    await new Promise((resolve) => setTimeout(resolve, 50))
    const requests = asked.length
    stream.send('simulation', simulation(2, { completedRuns: 2 }))
    await new Promise((resolve) => setTimeout(resolve, 100))
    expect(asked).toHaveLength(requests)
  }, 15_000)

  it('asks for the list again after it could not be fetched, also for a simulation it shows', async () => {
    let reachable = true
    let held = [simulation(1)]
    serveList(() =>
      reachable
        ? pageOf(held)
        : new Response('Bad Gateway', { status: 502, statusText: 'Bad Gateway' }),
    )
    render(<App />)
    await screen.findByText('00000001')
    const stream = FakeEventSource.latest()

    reachable = false
    stream.open()
    expect(
      await screen.findByText('The simulations could not be loaded', {}, { timeout: 5000 }),
    ).toBeInTheDocument()

    // Another simulation was created while the list could not be fetched, which nothing tells
    // of now. The one the list had makes progress: the list is asked for again, and has both.
    held = [simulation(2), simulation(1, { completedRuns: 11 })]
    reachable = true
    stream.send('simulation', simulation(1, { completedRuns: 11 }))

    expect(await screen.findByText('00000002')).toBeInTheDocument()
    expect(screen.getByText('00000001')).toBeInTheDocument()
  }, 15_000)

  it('does not keep asking for the list that is shown because another one could not be fetched', async () => {
    // The finished simulations cannot be fetched; every other list can.
    serveList((address) =>
      address.searchParams.getAll('status').includes('FINISHED')
        ? new Response('Bad Gateway', { status: 502, statusText: 'Bad Gateway' })
        : pageOf([simulation(1)]),
    )
    const user = userEvent.setup()
    render(<App />)
    await screen.findByText('10 of 100 runs')
    await user.click(screen.getByRole('radio', { name: 'Finished' }))
    expect(
      await screen.findByText('The simulations could not be loaded', {}, { timeout: 5000 }),
    ).toBeInTheDocument()

    // Back on the list of all of them, which was fetched and is shown.
    await user.click(screen.getByRole('radio', { name: 'All' }))
    await screen.findByText('10 of 100 runs')
    await new Promise((resolve) => setTimeout(resolve, 100))
    const requests = asked.length

    // Progress is shown in place. The list that failed is not the one that is shown, and is
    // fetched when it is shown again: it is no reason to ask for this one.
    const stream = FakeEventSource.latest()
    stream.send('simulation', simulation(1, { completedRuns: 37 }))
    expect(await screen.findByText('37 of 100 runs')).toBeInTheDocument()
    stream.send('simulation', simulation(1, { completedRuns: 38 }))
    expect(await screen.findByText('38 of 100 runs')).toBeInTheDocument()
    await new Promise((resolve) => setTimeout(resolve, 100))
    expect(asked).toHaveLength(requests)
  }, 15_000)

  it('leaves the list alone when the stream sends something that is not a simulation', async () => {
    serveList(() => pageOf([simulation(1)]))
    render(<App />)
    await screen.findByText('10 of 100 runs')
    const requests = asked.length
    const stream = FakeEventSource.latest()

    stream.send('simulation', { not: 'a simulation' })
    stream.dispatchEvent(new MessageEvent('simulation', { data: 'not JSON' }))
    stream.send('simulation', simulation(1, { completedRuns: 11 }))

    expect(await screen.findByText('11 of 100 runs')).toBeInTheDocument()
    expect(asked).toHaveLength(requests)
  })

  it('goes back to the last page when the page that is shown no longer exists', async () => {
    let pages = 2
    serveList((address) => {
      const page = Number(address.searchParams.get('page'))
      return page > pages
        ? pageOf([], { page, total: 1, pages })
        : pageOf([simulation(page)], { page, total: pages === 2 ? 21 : 1, pages })
    })
    const user = userEvent.setup()
    render(<App />)
    await screen.findByText('00000001')
    await user.click(screen.getByRole('button', { name: 'Next page' }))
    await screen.findByText('00000002')

    pages = 1
    FakeEventSource.latest().send('removed', { id: simulation(2).id })

    expect(await screen.findByText('Page 1 of 1')).toBeInTheDocument()
    expect(await screen.findByText('00000001')).toBeInTheDocument()
  })

  it('does not go back because of a page count that was kept from earlier', async () => {
    let pages = 2
    serveList((address) => {
      const page = Number(address.searchParams.get('page'))
      return page > pages
        ? pageOf([], { page, total: 20, pages })
        : pageOf([simulation(page)], { page, total: pages === 2 ? 21 : 20, pages })
    })
    const user = userEvent.setup()
    render(<App />)
    await screen.findByText('00000001')
    await user.click(screen.getByRole('button', { name: 'Next page' }))
    await screen.findByText('00000002')
    // A removal leaves page 2 kept with one page in all, and the list goes back to page 1.
    pages = 1
    FakeEventSource.latest().send('removed', { id: simulation(2).id })
    expect(await screen.findByText('Page 1 of 1')).toBeInTheDocument()
    // A creation makes a second page again. Page 2 is not shown, so it is not fetched again yet.
    pages = 2
    FakeEventSource.latest().send('simulation', simulation(21, { status: 'QUEUED' }))
    expect(await screen.findByText('Page 1 of 2')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Next page' }))

    expect(await screen.findByText('Page 2 of 2')).toBeInTheDocument()
    expect(screen.getByText('00000002')).toBeInTheDocument()
  })
})
