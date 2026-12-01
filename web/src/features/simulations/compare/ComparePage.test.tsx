import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { RunOverview, SimulationView } from '@/api/generated/types.gen'
import App from '@/App'
import { idOf, run, simulation, SPEC } from '@/test/data'
import { FakeEventSource } from '@/test/FakeEventSource'
import { fakeApi, refusal, type Sent } from '@/test/fakeApi'

// The test environment cannot draw. A chart is replaced by what it would show, as data.
vi.mock('@/components/Chart', () => ({
  Chart: ({ option, label }: { option: object; label: string }) => (
    <div role="img" aria-label={label} data-option={JSON.stringify(option)} />
  ),
}))

/** The simulations the fake server holds, with the runs of each, by the number of the simulation. */
let held: Map<number, { simulation: SimulationView; runs: RunOverview[] }>
let sent: Sent[]

function hold(number: number, changes: Partial<SimulationView> = {}, runs: RunOverview[] = []) {
  held.set(number, {
    simulation: simulation(number, { status: 'FINISHED', completedRuns: runs.length, ...changes }),
    runs,
  })
}

function serve() {
  sent = fakeApi((request) => {
    if (request.path === '/api/simulations') {
      const items = [...held.values()].map((each) => each.simulation)
      return { items, page: 1, size: 20, total: items.length, pages: 1 }
    }
    const found = [...held.values()].find((each) => request.path.includes(each.simulation.id))
    if (!found) {
      return undefined
    }
    return request.path.endsWith('/runs') ? found.runs : found.simulation
  })
}

function openComparison(...numbers: number[]) {
  window.history.pushState({}, '', `/compare?ids=${numbers.map(idOf).join(',')}`)
  render(<App />)
}

/** The row of a simulation in the table that says how far each one is. */
async function rowOf(name: string): Promise<HTMLElement> {
  // The simulation is named again above its column of the settings that differ.
  const [first] = await screen.findAllByRole('link', { name })
  return first.closest('tr')!
}

/** The names of the lines a chart would draw. */
function linesOf(label: RegExp): string[] {
  const option = screen.getByRole('img', { name: label }).getAttribute('data-option')
  return JSON.parse(option ?? '{}').series.map((line: { name: string }) => line.name)
}

beforeEach(() => {
  FakeEventSource.reset()
  vi.stubGlobal('EventSource', FakeEventSource)
  held = new Map()
  hold(1, {}, [run(1), run(2, { meanCharge: 0.4 })])
  hold(2, { spec: { ...SPEC, beamSize: 500 } }, [run(1), run(2), run(3, { meanCharge: 0.25 })])
  hold(3, { status: 'QUEUED' })
})

afterEach(() => {
  vi.unstubAllGlobals()
  window.history.pushState({}, '', '/')
})

describe('choosing simulations to compare', () => {
  it('is ticking two or more of them in the list', async () => {
    serve()
    const user = userEvent.setup()
    render(<App />)
    await screen.findByText('00000001')
    expect(screen.getByRole('button', { name: 'Compare' })).toBeDisabled()

    await user.click(screen.getByRole('checkbox', { name: 'Compare simulation 00000002' }))
    expect(screen.getByRole('button', { name: 'Compare' })).toBeDisabled()
    await user.click(screen.getByRole('checkbox', { name: 'Compare simulation 00000001' }))
    await user.click(screen.getByRole('link', { name: 'Compare 2' }))

    expect(await screen.findByRole('heading', { name: 'Compare simulations' })).toBeInTheDocument()
    // In the order they were ticked.
    expect(window.location.search).toBe(`?ids=${idOf(2)},${idOf(1)}`)
  })

  it('can be undone, and stops at four', async () => {
    hold(4)
    hold(5)
    serve()
    const user = userEvent.setup()
    render(<App />)
    await screen.findByText('00000001')
    const box = (number: number) =>
      screen.getByRole('checkbox', { name: `Compare simulation 0000000${number}` })

    for (const number of [1, 2, 3, 4]) {
      await user.click(box(number))
    }
    expect(screen.getByRole('link', { name: 'Compare 4' })).toBeInTheDocument()
    expect(box(5)).toBeDisabled()

    await user.click(box(2))
    expect(screen.getByRole('link', { name: 'Compare 3' })).toBeInTheDocument()
    expect(box(5)).toBeEnabled()
  })

  it('is undone for simulations that are removed, so others can be ticked', async () => {
    hold(4)
    hold(5)
    serve()
    const user = userEvent.setup()
    render(<App />)
    await screen.findByText('00000001')
    const box = (number: number) =>
      screen.getByRole('checkbox', { name: `Compare simulation 0000000${number}` })
    for (const number of [1, 2, 3, 4]) {
      await user.click(box(number))
    }
    expect(box(5)).toBeDisabled()

    // Someone else removes the four that are ticked.
    for (const number of [1, 2, 3, 4]) {
      held.delete(number)
      FakeEventSource.latest().send('removed', { id: idOf(number) })
    }

    await waitFor(() => expect(screen.queryByText('00000001')).not.toBeInTheDocument())
    expect(box(5)).toBeEnabled()
    expect(screen.queryByRole('button', { name: /^Clear/ })).not.toBeInTheDocument()
  })

  it('can be undone all at once', async () => {
    serve()
    const user = userEvent.setup()
    render(<App />)
    await screen.findByText('00000001')
    await user.click(screen.getByRole('checkbox', { name: 'Compare simulation 00000001' }))
    await user.click(screen.getByRole('checkbox', { name: 'Compare simulation 00000002' }))

    await user.click(screen.getByRole('button', { name: 'Clear all 2 ticked' }))

    expect(screen.getByRole('checkbox', { name: 'Compare simulation 00000001' })).not.toBeChecked()
    expect(screen.getByRole('button', { name: 'Compare' })).toBeDisabled()
  })
})

describe('a comparison of simulations', () => {
  it('says for each how far it is and where it ended up', async () => {
    serve()
    openComparison(1, 2)

    const first = await rowOf('00000001')
    expect(within(first).getByText('Finished')).toBeInTheDocument()
    expect(within(first).getByText('2 of 100')).toBeInTheDocument()
    // The mean charge and energy after its last run, and how long a run is computed.
    await waitFor(() => expect(within(first).getByText('0.4')).toBeInTheDocument())
    expect(within(first).getByText('20')).toBeInTheDocument()
    expect(within(first).getByText('0.5 s')).toBeInTheDocument()
  })

  it('names the settings they differ in, and only those', async () => {
    serve()
    openComparison(1, 2)

    const row = (await screen.findByText('Beam size')).closest('tr')!
    expect(
      within(row)
        .getAllByRole('cell')
        .map((cell) => cell.textContent),
    ).toEqual(['Beam size', '2000', '500'])
    expect(screen.queryByText('Seeds')).not.toBeInTheDocument()
  })

  it('says so when the settings are the same', async () => {
    hold(2, {}, [run(1)])
    serve()
    openComparison(1, 2)

    expect(
      await screen.findByText('These simulations were created with the same settings.'),
    ).toBeInTheDocument()
  })

  it('draws every simulation as a line in each chart', async () => {
    serve()
    openComparison(1, 2)

    await waitFor(() =>
      expect(linesOf(/^Mean charge after each run/)).toEqual(['00000001', '00000002']),
    )
    expect(linesOf(/^Mean energy after each run/)).toHaveLength(2)
    expect(linesOf(/^Highest energy after each run/)).toHaveLength(2)
    expect(linesOf(/^How long the server computed each run/)).toHaveLength(2)
    const charge = screen.getByRole('img', { name: /^Mean charge after each run/ })
    await waitFor(() =>
      expect(JSON.parse(charge.getAttribute('data-option') ?? '{}').series[1].data).toEqual([
        [1, 0.5],
        [2, 0.5],
        [3, 0.25],
      ]),
    )
  })

  it('shows a simulation without runs with dashes, and without a line of its own values', async () => {
    serve()
    openComparison(1, 3)

    const waitingOne = await rowOf('00000003')
    expect(within(waitingOne).getByText('Queued')).toBeInTheDocument()
    expect(within(waitingOne).getAllByText('–')).toHaveLength(3)
  })

  it('keeps fetching while one of them is waiting or running', async () => {
    serve()
    openComparison(1, 3)
    await rowOf('00000003')
    const asked = () => sent.filter((request) => request.path.endsWith(`${idOf(3)}/runs`)).length
    const before = asked()

    hold(3, { status: 'RUNNING', completedRuns: 1 }, [run(1)])

    await waitFor(() => expect(asked()).toBeGreaterThan(before), { timeout: 5000 })
    const row = await rowOf('00000003')
    await waitFor(() => expect(within(row).getByText('Running')).toBeInTheDocument(), {
      timeout: 5000,
    })
  }, 12_000)

  it('fetches the runs once more after a simulation is seen to finish', async () => {
    hold(3, { status: 'RUNNING', completedRuns: 1 }, [run(1)])
    // The simulation is answered slowly, so the runs asked for with it are answered first.
    // From the moment it is answered as finished, its last run is there too.
    let finishing = false
    let finishedAnswered = false
    let askedAfterFinished = 0
    sent = fakeApi(async (request) => {
      const found = [...held.values()].find((each) => request.path.includes(each.simulation.id))
      if (!found) {
        return undefined
      }
      if (request.path.endsWith('/runs')) {
        if (finishedAnswered && found.simulation.id === idOf(3)) {
          askedAfterFinished++
          return [run(1), run(2)]
        }
        return found.runs
      }
      if (finishing && found.simulation.id === idOf(3)) {
        await new Promise((resolve) => setTimeout(resolve, 300))
        finishedAnswered = true
        return simulation(3, { status: 'FINISHED', completedRuns: 2 })
      }
      return found.simulation
    })
    openComparison(1, 3)
    const row = await rowOf('00000003')
    await waitFor(() => expect(within(row).getByText('Running')).toBeInTheDocument())

    finishing = true

    await waitFor(() => expect(within(row).getByText('Finished')).toBeInTheDocument(), {
      timeout: 5000,
    })
    await waitFor(() => expect(askedAfterFinished).toBe(1), { timeout: 2000 })
  }, 12_000)

  it('asks for the runs anew after a simulation finished, while the first request is on its way', async () => {
    hold(3, { status: 'RUNNING', completedRuns: 1 }, [run(1)])
    // The first request for the runs of simulation 3 is answered only when the test says so,
    // with the runs from before it finished. Every later one is answered with its last run too.
    let answerFirst: () => void = () => {}
    let runsAsked = 0
    let finishing = false
    let finishedAnswered = false
    let askedAfterFinished = 0
    sent = fakeApi(async (request) => {
      const found = [...held.values()].find((each) => request.path.includes(each.simulation.id))
      if (!found) {
        return undefined
      }
      const isThree = found.simulation.id === idOf(3)
      if (request.path.endsWith('/runs')) {
        if (isThree && runsAsked++ === 0) {
          return new Promise((resolve) => (answerFirst = () => resolve([run(1)])))
        }
        if (isThree && finishedAnswered) {
          askedAfterFinished++
          return [run(1), run(2)]
        }
        return found.runs
      }
      if (finishing && isThree) {
        finishedAnswered = true
        return simulation(3, { status: 'FINISHED', completedRuns: 2 })
      }
      return found.simulation
    })
    openComparison(1, 3)
    const row = await rowOf('00000003')
    await waitFor(() => expect(within(row).getByText('Running')).toBeInTheDocument())

    finishing = true
    await waitFor(() => expect(within(row).getByText('Finished')).toBeInTheDocument(), {
      timeout: 5000,
    })
    // The request from before it finished arrives only now.
    answerFirst()

    await waitFor(() => expect(askedAfterFinished).toBe(1), { timeout: 2000 })
  }, 12_000)

  it('tells runs that could not be loaded from none, and loads them again when asked', async () => {
    hold(2, {}, [])
    let runsFail = true
    sent = fakeApi((request) => {
      const found = [...held.values()].find((each) => request.path.includes(each.simulation.id))
      if (!found) {
        return undefined
      }
      if (request.path.endsWith('/runs')) {
        if (runsFail && found.simulation.id === idOf(1)) {
          return refusal(500, 'The runs could not be read')
        }
        return found.runs
      }
      return found.simulation
    })
    const user = userEvent.setup()
    openComparison(1, 2)

    expect(
      await screen.findByText(
        'The runs of simulation 00000001 could not be loaded',
        {},
        { timeout: 4000 },
      ),
    ).toBeInTheDocument()
    expect(screen.getByText('The runs could not be read')).toBeInTheDocument()
    // Simulation 2 has no runs, which is not a failure.
    expect(screen.queryByText(/runs of simulation 00000002/)).not.toBeInTheDocument()

    runsFail = false
    await user.click(screen.getByRole('button', { name: 'Try again' }))

    await waitFor(() => expect(screen.queryByText(/could not be loaded/)).not.toBeInTheDocument())
    // Its runs are there now: the mean charge after its last run.
    expect(within(await rowOf('00000001')).getByText('0.4')).toBeInTheDocument()
  })

  it('draws a run again that was done again, though there are no more runs', async () => {
    hold(3, { status: 'RUNNING', completedRuns: 2 }, [run(1), run(2)])
    serve()
    openComparison(1, 3)
    await rowOf('00000003')
    /** How long simulation 3's runs took, as the chart of the computing time draws them. */
    const computing = () => {
      const option = screen
        .getByRole('img', { name: /^How long the server computed/ })
        .getAttribute('data-option')
      const series: { name: string; data: [number, number][] }[] = JSON.parse(option ?? '{}').series
      return series.find(({ name }) => name === '00000003')?.data.map(([, took]) => took)
    }
    await waitFor(() => expect(computing()).toEqual([0.5, 0.5]))

    // Continued from the snapshot after run 1, it does run 2 again, which takes longer.
    hold(3, { status: 'RUNNING', completedRuns: 2 }, [run(1), run(2, { durationMillis: 1500 })])

    await waitFor(() => expect(computing()).toEqual([0.5, 1.5]), { timeout: 5000 })
  }, 12_000)

  it('says which simulation could not be loaded, and compares the others', async () => {
    serve()
    openComparison(1, 2, 9)

    expect(
      await screen.findByText('Simulation 00000009 could not be loaded', {}, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(await rowOf('00000001')).toBeInTheDocument()
    expect(linesOf(/^Mean charge after each run/)).toEqual(['00000001', '00000002'])
  })

  it('asks for at least two simulations', async () => {
    serve()
    openComparison(1)

    expect(
      await screen.findByText('Tick two to four simulations in the list, and choose Compare.'),
    ).toBeInTheDocument()
    expect(screen.queryByRole('img')).not.toBeInTheDocument()
  })

  it('leads to each simulation, and back to the list', async () => {
    serve()
    const user = userEvent.setup()
    openComparison(1, 2)

    await user.click(await screen.findByRole('link', { name: 'Simulations' }))

    expect(await screen.findByRole('heading', { name: 'Simulations' })).toBeInTheDocument()
  })
})
