import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { RunOverview, SimulationView } from '@/api/generated/types.gen'
import App from '@/App'
import { idOf, run, simulation, summary } from '@/test/data'
import { FakeEventSource } from '@/test/FakeEventSource'
import { fakeApi, refusal, type Sent } from '@/test/fakeApi'

// The test environment cannot draw. A chart is replaced by what it would show, as data. One that
// can be clicked gets a button that stands for a click a little to the right of run 1.
vi.mock('@/components/Chart', () => ({
  Chart: ({
    option,
    label,
    onPick,
  }: {
    option: object
    label: string
    onPick?: (x: number) => void
  }) => (
    <>
      <div role="img" aria-label={label} data-option={JSON.stringify(option)} />
      {onPick && <button onClick={() => onPick(1.2)}>Click in: {label.slice(0, 11)}</button>}
    </>
  ),
}))

const ID = idOf(1)
const ONE = `/api/simulations/${ID}`

/** What the fake server holds, which a test changes to say what the server would answer. */
let held: {
  simulation: SimulationView | undefined
  runs: RunOverview[]
  /** Whether the server fails to give what a run reported. */
  summariesFail?: boolean
}
let sent: Sent[]

/** Answers what the screen asks for from what is held; anything else as the test says. */
function serve(other: (request: Sent) => object | Response | undefined = () => undefined) {
  sent = fakeApi((request) => {
    if (request.method === 'GET' && request.path === ONE) {
      return held.simulation
    }
    if (request.method === 'GET' && request.path === `${ONE}/runs`) {
      return held.runs
    }
    if (request.method === 'GET' && request.path.startsWith(`${ONE}/runs/`)) {
      return held.summariesFail
        ? refusal(500, 'The run could not be read')
        : summary(Number(request.path.split('/').at(-1)))
    }
    if (request.method === 'GET' && request.path === '/api/simulations') {
      const items = held.simulation ? [held.simulation] : []
      return { items, page: 1, size: 20, total: items.length, pages: 1 }
    }
    return other(request)
  })
}

function requests(method: string, path: string) {
  return sent.filter((request) => request.method === method && request.path === path)
}

async function open() {
  window.history.pushState({}, '', `/simulations/${ID}`)
  render(<App />)
  await screen.findByRole('heading', { name: /Simulation 00000001/ })
  return userEvent.setup()
}

/** What the chart with a name that starts as given would draw: its series, as data. */
function drawn(label: RegExp): { name: string; data: unknown[] }[] {
  const option = screen.getByRole('img', { name: label }).getAttribute('data-option')
  return JSON.parse(option ?? '{}').series
}

beforeEach(() => {
  FakeEventSource.reset()
  vi.stubGlobal('EventSource', FakeEventSource)
  held = { simulation: simulation(1), runs: [run(1), run(2)] }
})

afterEach(() => {
  vi.unstubAllGlobals()
  window.history.pushState({}, '', '/')
})

describe('the view of a simulation', () => {
  it('is reached from the list', async () => {
    serve()
    const user = userEvent.setup()
    render(<App />)

    await user.click(await screen.findByRole('link', { name: '00000001' }))

    expect(await screen.findByRole('heading', { name: /Simulation 00000001/ })).toBeInTheDocument()
    await user.click(screen.getByRole('link', { name: 'Simulations' }))
    expect(await screen.findByRole('heading', { name: 'Simulations' })).toBeInTheDocument()
  })

  it('shows its status, its progress and its settings', async () => {
    serve()
    await open()

    expect(screen.getByText('Running')).toBeInTheDocument()
    expect(screen.getByText('10 of 100 runs')).toBeInTheDocument()
    expect(screen.getByRole('progressbar')).toHaveAttribute('aria-valuenow', '10')
    expect(screen.getByText('Beam size').nextSibling).toHaveTextContent('2000')
    expect(screen.getByText('Decay').nextSibling).toHaveTextContent('mixed')
  })

  it('shows the figures of the latest run, and charts of all runs', async () => {
    serve()
    await open()

    const energy = await screen.findByText('Mean energy', { selector: 'dt' })
    expect(energy.nextSibling).toHaveTextContent('20')
    expect(screen.getByText('Highest energy', { selector: 'dt' }).nextSibling).toHaveTextContent(
      '200',
    )
    expect(drawn(/^Mean and highest energy/)).toMatchObject([
      {
        name: 'Mean energy',
        data: [
          [1, 10],
          [2, 20],
        ],
      },
      {
        name: 'Highest energy',
        data: [
          [1, 100],
          [2, 200],
        ],
      },
    ])
    expect(drawn(/^Mean charge after each of 2 runs/)[0].data).toHaveLength(2)
    expect(drawn(/^Number of particles in each of 5 ranges/)[0].data).toEqual([
      100, 300, 800, 600, 200,
    ])
    // The particles are those of the latest run.
    await waitFor(() =>
      expect(drawn(/^Charge and energy of 2 particles after run 2/)[0].data).toEqual([
        [0.25, 2],
        [0.75, 4],
      ]),
    )
  })

  it('says that no run has completed when there is none', async () => {
    held.runs = []
    held.simulation = simulation(1, { status: 'QUEUED', completedRuns: 0 })
    serve()
    await open()

    expect(await screen.findByText('No run has completed yet.')).toBeInTheDocument()
    expect(screen.queryByRole('img')).not.toBeInTheDocument()
  })

  it('says why a simulation failed, and that it can be continued', async () => {
    held.simulation = simulation(1, { status: 'FAILED', error: 'The storage could not be reached' })
    serve()
    await open()

    expect(screen.getByText('The simulation failed').parentElement).toHaveTextContent(
      'The storage could not be reached It can be continued',
    )
  })

  it('says so when there is no such simulation', async () => {
    held.simulation = undefined
    serve()
    window.history.pushState({}, '', `/simulations/${ID}`)
    render(<App />)

    expect(
      await screen.findByText('The simulation could not be loaded', {}, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(screen.getByText('There is no such thing')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Simulations' })).toBeInTheDocument()
  })
})

describe('live updates of a simulation', () => {
  it('follows the event stream of that simulation', async () => {
    serve()
    await open()
    const stream = FakeEventSource.latest()

    expect(stream.url).toBe(`${ONE}/events`)
    stream.open()
    expect(await screen.findByText('Live')).toBeInTheDocument()
  })

  it('shows a change of the simulation as it is reported', async () => {
    serve()
    await open()

    FakeEventSource.latest().send(
      'simulation',
      simulation(1, { status: 'FINISHED', completedRuns: 100 }),
    )

    expect(await screen.findByText('Finished')).toBeInTheDocument()
    expect(screen.getByText('100 of 100 runs')).toBeInTheDocument()
  })

  it('keeps what the stream told over an answer that was read before it', async () => {
    // The first answer for the simulation is held back until the test lets it go.
    let answerFirst: () => void = () => {}
    let asked = 0
    sent = fakeApi((request) => {
      if (request.method === 'GET' && request.path === ONE && asked++ === 0) {
        return new Promise((resolve) => (answerFirst = () => resolve(simulation(1))))
      }
      if (request.method === 'GET' && request.path === ONE) {
        return simulation(1)
      }
      if (request.path === `${ONE}/runs`) {
        return held.runs
      }
      return request.path.startsWith(`${ONE}/runs/`) ? summary(2) : undefined
    })
    window.history.pushState({}, '', `/simulations/${ID}`)
    render(<App />)
    await waitFor(() => expect(asked).toBe(1))

    // The stream tells that it finished, and then the answer that was read before arrives.
    FakeEventSource.latest().send(
      'simulation',
      simulation(1, { status: 'FINISHED', completedRuns: 100 }),
    )
    expect(await screen.findByText('Finished')).toBeInTheDocument()
    answerFirst()

    // It stays finished.
    await new Promise((resolve) => setTimeout(resolve, 50))
    expect(screen.getByText('Finished')).toBeInTheDocument()
    expect(screen.queryByText('Running')).not.toBeInTheDocument()
  })

  it('adds a run to the charts as it is reported, without asking the server for the runs', async () => {
    serve()
    await open()
    await screen.findByRole('img', { name: /^Mean and highest energy/ })
    const asked = requests('GET', `${ONE}/runs`).length

    FakeEventSource.latest().send('run', run(3))

    await waitFor(() => expect(drawn(/^Mean and highest energy/)[0].data).toHaveLength(3))
    expect(screen.getByText('Mean energy', { selector: 'dt' }).nextSibling).toHaveTextContent('30')
    expect(requests('GET', `${ONE}/runs`)).toHaveLength(asked)
    // The particles of the new run are fetched.
    await waitFor(() => expect(requests('GET', `${ONE}/runs/3`)).toHaveLength(1))
  })

  it('replaces the runs a continued simulation does again', async () => {
    held.runs = [run(1), run(2), run(3)]
    serve()
    await open()
    await screen.findByRole('img', { name: /^Mean and highest energy/ })

    FakeEventSource.latest().send('run', run(2, { meanEnergy: 21 }))

    await waitFor(() =>
      expect(drawn(/^Mean and highest energy/)[0].data).toEqual([
        [1, 10],
        [2, 21],
      ]),
    )
  })

  it('fetches what a run reported again when the run is done again', async () => {
    serve()
    await open()
    await screen.findByText('After run 2.')
    expect(requests('GET', `${ONE}/runs/2`)).toHaveLength(1)

    // Continued from the snapshot after run 1, the simulation does run 2 again.
    FakeEventSource.latest().send('run', run(2, { meanEnergy: 21 }))

    await waitFor(() => expect(requests('GET', `${ONE}/runs/2`)).toHaveLength(2))
    expect(requests('GET', `${ONE}/runs/1`)).toHaveLength(0)
  })

  it('fetches what a run reported again when the view opens again, however recently', async () => {
    serve()
    const user = await open()
    await screen.findByText('After run 2.')
    expect(requests('GET', `${ONE}/runs/2`)).toHaveLength(1)

    // Away and back within moments; run 2 may have been done again meanwhile.
    await user.click(screen.getByRole('link', { name: 'Simulations' }))
    await user.click(await screen.findByRole('link', { name: '00000001' }))

    await screen.findByText('After run 2.')
    await waitFor(() => expect(requests('GET', `${ONE}/runs/2`)).toHaveLength(2))
  })

  it('fetches what a run reported again when the stream connects again, not the first time', async () => {
    serve()
    await open()
    await screen.findByText('After run 2.')
    const stream = FakeEventSource.latest()
    const asked = () => requests('GET', `${ONE}/runs/2`).length

    // The first connection: what run 2 reported has only just been fetched.
    stream.open()
    await new Promise((resolve) => setTimeout(resolve, 50))
    expect(asked()).toBe(1)

    // Connected again: run 2 may have been done again meanwhile.
    stream.fail()
    stream.open()

    await waitFor(() => expect(asked()).toBe(2))
  })

  it('fetches the runs again when one was missed', async () => {
    serve()
    await open()
    await screen.findByRole('img', { name: /^Mean and highest energy/ })
    const asked = requests('GET', `${ONE}/runs`).length
    held.runs = [run(1), run(2), run(3), run(4)]

    FakeEventSource.latest().send('run', run(4))

    await waitFor(() => expect(drawn(/^Mean and highest energy/)[0].data).toHaveLength(4))
    expect(requests('GET', `${ONE}/runs`).length).toBeGreaterThan(asked)
  })

  it('leaves everything alone when the stream sends something else', async () => {
    serve()
    await open()
    await screen.findByRole('img', { name: /^Mean and highest energy/ })
    const stream = FakeEventSource.latest()

    stream.send('run', { not: 'a run' })
    stream.dispatchEvent(new MessageEvent('run', { data: 'not JSON' }))
    stream.send('run', null)
    stream.send('simulation', simulation(2, { status: 'FAILED' }))

    expect(drawn(/^Mean and highest energy/)[0].data).toHaveLength(2)
    expect(screen.getByText('Running')).toBeInTheDocument()
  })

  it('does not carry a removal over to the next simulation shown', async () => {
    const two = `/api/simulations/${idOf(2)}`
    serve((request) => {
      if (request.path === two) {
        return simulation(2)
      }
      if (request.path === `${two}/runs`) {
        return [run(1)]
      }
      return request.path.startsWith(`${two}/runs/`) ? summary(1) : undefined
    })
    await open()
    FakeEventSource.latest().send('removed', { id: ID })
    expect(await screen.findByText('This simulation was removed')).toBeInTheDocument()

    // Another simulation, without leaving the page, as with the browser's Back or Forward.
    window.history.pushState({}, '', `/simulations/${idOf(2)}`)
    window.dispatchEvent(new PopStateEvent('popstate'))

    expect(await screen.findByRole('heading', { name: /Simulation 00000002/ })).toBeInTheDocument()
    expect(screen.queryByText('This simulation was removed')).not.toBeInTheDocument()
    expect(FakeEventSource.latest().url).toBe(`${two}/events`)
  })

  it('says that the simulation was removed, and stops following it', async () => {
    serve()
    await open()
    const stream = FakeEventSource.latest()

    stream.send('removed', { id: ID })

    expect(await screen.findByText('This simulation was removed')).toBeInTheDocument()
    expect(stream.closed).toBe(true)
  })
})

describe('how fast a simulation goes', () => {
  /** The line that says how fast the simulation goes, if there is one. */
  function pace() {
    return screen
      .getAllByRole('status')
      .find((line) => /A run every|per run/.test(line.textContent ?? ''))?.textContent
  }

  it('is said as how often a run completes, and how long a running simulation still needs', async () => {
    serve()
    await open()

    // 90 runs are left, and a run completes every second.
    await waitFor(() =>
      expect(pace()).toBe('A run every 1 s, 0.5 s of it computing · about 2 min left'),
    )
  })

  it('follows the runs as they complete', async () => {
    serve()
    await open()
    await waitFor(() => expect(pace()).toBeDefined())

    FakeEventSource.latest().send('run', run(3, { durationMillis: 900 }))
    FakeEventSource.latest().send('simulation', simulation(1, { completedRuns: 11 }))

    // Runs 2 and 3, which end the two times between the runs, were computed for 0.5 and 0.9
    // seconds, and 89 runs are left.
    await waitFor(() =>
      expect(pace()).toBe('A run every 1 s, 0.7 s of it computing · about 1 min left'),
    )
  })

  it('is said as the computing time once the simulation no longer runs', async () => {
    held.simulation = simulation(1, { status: 'FINISHED', completedRuns: 100 })
    serve()
    await open()

    await waitFor(() => expect(pace()).toBe('0.5 s of computing per run · 1 s of computing in all'))
  })

  it('says of a total that leaves runs out which runs it is of', async () => {
    held.simulation = simulation(1, { status: 'STOPPED', completedRuns: 3 })
    held.runs = [run(1, { durationMillis: null }), run(2), run(3, { durationMillis: undefined })]
    serve()
    await open()

    await waitFor(() =>
      expect(pace()).toBe(
        '0.5 s of computing per run · 0.5 s of computing in the 1 run that was measured',
      ),
    )
  })

  it('is drawn for every run, and a click in that chart chooses a run too', async () => {
    serve()
    const user = await open()

    const chart = await screen.findByRole('img', {
      name: /^How long the server computed each of 2 runs/,
    })
    expect(chart).toHaveAccessibleName(
      'How long the server computed each of 2 runs. The latest ones took 0.5 s each.',
    )
    expect(JSON.parse(chart.getAttribute('data-option') ?? '{}').series[0].data).toEqual([
      [1, 0.5],
      [2, 0.5],
    ])

    await user.click(screen.getByRole('button', { name: 'Click in: How long th' }))
    expect(screen.getByText(/^Showing/).textContent).toContain('Showing run 1 of 2')
  })

  it('is left out for runs that do not say how long they took', async () => {
    held.runs = [
      run(1, { durationMillis: null, completedAt: null }),
      run(2, { durationMillis: undefined, completedAt: undefined }),
    ]
    serve()
    await open()
    await screen.findByRole('img', { name: /^Mean and highest energy/ })

    expect(pace()).toBeUndefined()
    expect(
      screen.queryByRole('img', { name: /^How long the server computed/ }),
    ).not.toBeInTheDocument()
  })
})

describe('the run that is shown', () => {
  beforeEach(() => {
    held.runs = [run(1), run(2), run(3)]
  })

  function shownRun() {
    return screen.getByText(/^Showing/).textContent
  }

  it('is the latest one, which is followed as runs complete', async () => {
    serve()
    await open()
    await waitFor(() => expect(shownRun()).toContain('the latest run, run 3'))
    expect(screen.getByRole('button', { name: 'Next run' })).toBeDisabled()

    FakeEventSource.latest().send('run', run(4))

    await waitFor(() => expect(shownRun()).toContain('run 4'))
    expect(await screen.findByText('After run 4.')).toBeInTheDocument()
  })

  it('can be an earlier one, which then stays while later runs complete', async () => {
    serve()
    const user = await open()
    await screen.findByText('After run 3.')

    await user.click(screen.getByRole('button', { name: 'Previous run' }))

    expect(shownRun()).toContain('Showing run 2 of 3')
    expect(await screen.findByText('After run 2.')).toBeInTheDocument()
    expect(screen.getByText('Mean energy', { selector: 'dt' }).nextSibling).toHaveTextContent('20')
    expect(
      screen.getByRole('img', {
        name: /^Number of particles in each of 5 ranges of charge after run 2/,
      }),
    ).toBeInTheDocument()
    // The run is marked on the charts over the runs.
    expect(
      screen.getByRole('img', { name: /^Mean and highest energy/ }).getAttribute('data-option'),
    ).toContain('"xAxis":2')

    FakeEventSource.latest().send('run', run(4))

    await waitFor(() => expect(shownRun()).toContain('Showing run 2 of 4'))
    expect(screen.getByText('After run 2.')).toBeInTheDocument()
  })

  it('is the latest one again when that is asked for, or reached', async () => {
    serve()
    const user = await open()
    await screen.findByText('After run 3.')
    await user.click(screen.getByRole('button', { name: 'Previous run' }))
    await user.click(screen.getByRole('button', { name: 'Previous run' }))
    expect(shownRun()).toContain('Showing run 1 of 3')
    expect(screen.getByRole('button', { name: 'Previous run' })).toBeDisabled()

    await user.click(screen.getByRole('button', { name: 'Follow the latest run' }))
    expect(shownRun()).toContain('the latest run, run 3')
    expect(screen.queryByRole('button', { name: 'Follow the latest run' })).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Previous run' }))
    await user.click(screen.getByRole('button', { name: 'Next run' }))
    expect(shownRun()).toContain('the latest run, run 3')
  })

  it('is chosen by clicking the heat map, as the run of the column that was clicked', async () => {
    serve()
    const user = await open()
    await screen.findByText('After run 3.')
    const heatMap = screen.getByRole('img', { name: /^How the charges of the beam were spread/ })
    expect(JSON.parse(heatMap.getAttribute('data-option') ?? '{}').series[0].data).toHaveLength(
      3 * 5,
    )

    // The stand-in for a click reports a place a little past the second column, counted from 0.
    await user.click(screen.getByRole('button', { name: 'Click in: How the cha' }))

    expect(shownRun()).toContain('Showing run 2 of 3')
  })

  it('is chosen by clicking a chart over the runs, as the run nearest to the click', async () => {
    serve()
    const user = await open()
    await screen.findByText('After run 3.')

    await user.click(screen.getByRole('button', { name: 'Click in: Mean charge' }))

    expect(shownRun()).toContain('Showing run 1 of 3')
    expect(await screen.findByText('After run 1.')).toBeInTheDocument()
    await waitFor(() => expect(requests('GET', `${ONE}/runs/1`)).toHaveLength(1))
  })

  it('is the latest one when the chosen one is done again by a continued simulation', async () => {
    serve()
    const user = await open()
    await screen.findByText('After run 3.')
    await user.click(screen.getByRole('button', { name: 'Previous run' }))
    expect(shownRun()).toContain('Showing run 2 of 3')

    // Continued from the snapshot after run 1: runs 2 and 3 are gone until they are done again.
    FakeEventSource.latest().send('run', run(1))

    await waitFor(() => expect(shownRun()).toContain('the latest run, run 1'))
  })

  it('says so when what it reported cannot be fetched, and can be asked for again', async () => {
    held.summariesFail = true
    serve()
    const user = await open()

    // Not loading for good: once the request is given up, the failure is said.
    expect(
      await screen.findByText('The run could not be loaded.', {}, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(screen.getByText('The run could not be read')).toBeInTheDocument()
    expect(screen.queryByText('Loading the run.')).not.toBeInTheDocument()

    held.summariesFail = false
    await user.click(screen.getByRole('button', { name: 'Try again' }))

    expect(await screen.findByText('After run 3.')).toBeInTheDocument()
  })

  it('has its collisions shown one at a time when asked', async () => {
    serve()
    const user = await open()
    await screen.findByText('After run 3.')

    await user.click(screen.getByRole('radio', { name: 'Collisions' }))
    await user.click(screen.getByRole('button', { name: 'Next collision' }))
    expect(screen.getByText('Collision 2 of 2, in crossing 7 of run 3')).toBeInTheDocument()

    // Another run starts at its first collision.
    await user.click(screen.getByRole('button', { name: 'Previous run' }))
    expect(await screen.findByText('Collision 1 of 2, in crossing 3 of run 2')).toBeInTheDocument()
  })
})

describe('what can be done to a simulation', () => {
  it('is stopping it while it runs, which takes until its run is over', async () => {
    serve((request) => (request.path === `${ONE}/stop` ? simulation(1) : undefined))
    const user = await open()
    expect(screen.queryByRole('button', { name: 'Continue' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Remove' })).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Stop' }))

    expect(await screen.findByText('Stopping after the run that is under way.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Stop' })).toBeDisabled()
    expect(requests('POST', `${ONE}/stop`)).toHaveLength(1)

    FakeEventSource.latest().send('simulation', simulation(1, { status: 'STOPPED' }))

    expect(await screen.findByRole('button', { name: 'Continue' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Stop' })).not.toBeInTheDocument()

    // Continued later, it runs again and is not being stopped any more.
    FakeEventSource.latest().send('simulation', simulation(1, { status: 'RUNNING' }))

    expect(await screen.findByRole('button', { name: 'Stop' })).toBeEnabled()
    expect(screen.queryByText('Stopping after the run that is under way.')).not.toBeInTheDocument()
  })

  it('is continuing a stopped one to the run it was going to', async () => {
    held.simulation = simulation(1, { status: 'STOPPED' })
    serve((request) =>
      request.path === `${ONE}/resume` ? simulation(1, { status: 'QUEUED' }) : undefined,
    )
    const user = await open()
    expect(screen.getByLabelText('Run until run')).toHaveValue('100')

    await user.click(screen.getByRole('button', { name: 'Continue' }))

    expect(await screen.findByText('Queued')).toBeInTheDocument()
    expect(requests('POST', `${ONE}/resume`)[0].body).toEqual({ targetRuns: 100 })
  })

  it('is continuing a finished one for as many runs again, or as many as are asked for', async () => {
    held.simulation = simulation(1, { status: 'FINISHED', completedRuns: 100 })
    serve((request) =>
      request.path === `${ONE}/resume` ? simulation(1, { status: 'QUEUED' }) : undefined,
    )
    const user = await open()
    const target = screen.getByLabelText('Run until run')
    expect(target).toHaveValue('200')

    await user.clear(target)
    expect(screen.getByRole('button', { name: 'Continue' })).toBeDisabled()
    await user.type(target, '2.5')
    expect(screen.getByRole('button', { name: 'Continue' })).toBeDisabled()
    await user.clear(target)
    await user.type(target, '350')
    await user.click(screen.getByRole('button', { name: 'Continue' }))

    await waitFor(() =>
      expect(requests('POST', `${ONE}/resume`)[0]?.body).toEqual({ targetRuns: 350 }),
    )
  })

  it('offers the run it would go on to again once it was continued from somewhere else', async () => {
    held.simulation = simulation(1, { status: 'FINISHED', completedRuns: 100 })
    serve()
    const user = await open()
    const target = screen.getByLabelText('Run until run')
    await user.clear(target)
    await user.type(target, '150')

    // Someone else continues it to run 300, and it gets there.
    const stream = FakeEventSource.latest()
    stream.send(
      'simulation',
      simulation(1, { status: 'RUNNING', completedRuns: 101, targetRuns: 300 }),
    )
    await screen.findByRole('button', { name: 'Stop' })
    stream.send(
      'simulation',
      simulation(1, { status: 'FINISHED', completedRuns: 300, targetRuns: 300 }),
    )

    expect(await screen.findByLabelText('Run until run')).toHaveValue('400')
  })

  it('is removing it, after being asked whether that is meant', async () => {
    held.simulation = simulation(1, { status: 'FINISHED', completedRuns: 100 })
    serve((request) =>
      request.method === 'DELETE' ? new Response(null, { status: 204 }) : undefined,
    )
    const user = await open()

    await user.click(screen.getByRole('button', { name: 'Remove' }))
    const question = await screen.findByRole('alertdialog')
    expect(question).toHaveTextContent('This cannot be undone.')
    await user.click(within(question).getByRole('button', { name: 'Keep it' }))
    expect(requests('DELETE', ONE)).toHaveLength(0)

    await user.click(screen.getByRole('button', { name: 'Remove' }))
    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', {
        name: 'Remove simulation',
      }),
    )

    expect(await screen.findByRole('heading', { name: 'Simulations' })).toBeInTheDocument()
    expect(requests('DELETE', ONE)).toHaveLength(1)
  })

  it('says what the server said when it refuses', async () => {
    held.simulation = simulation(1, { status: 'FINISHED', completedRuns: 100 })
    serve((request) =>
      request.path === `${ONE}/resume`
        ? refusal(400, 'targetRuns must be above the 100 runs already completed')
        : undefined,
    )
    const user = await open()

    await user.click(screen.getByRole('button', { name: 'Continue' }))

    expect(await screen.findByText('That could not be done')).toBeInTheDocument()
    expect(
      screen.getByText('targetRuns must be above the 100 runs already completed'),
    ).toBeInTheDocument()
  })

  it('says that the server did not answer when it cannot be reached', async () => {
    serve((request) => {
      if (request.path === `${ONE}/stop`) {
        throw new TypeError('Failed to fetch')
      }
      return undefined
    })
    const user = await open()

    await user.click(screen.getByRole('button', { name: 'Stop' }))

    expect(await screen.findByText(/The server did not answer/)).toBeInTheDocument()
  })
})
