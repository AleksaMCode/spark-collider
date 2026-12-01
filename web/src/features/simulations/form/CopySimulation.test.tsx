import { focusManager } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { SimulationSpec, SimulationView } from '@/api/generated/types.gen'
import App from '@/App'
import { idOf, simulation, SPEC } from '@/test/data'
import { FakeEventSource } from '@/test/FakeEventSource'
import { fakeApi, type Sent } from '@/test/fakeApi'
import { copyOf } from './copy'
import { DEFAULTS, initialValues, toSpec } from './settings'

// The test environment cannot draw. A chart is replaced by what it would show, as data.
vi.mock('@/components/Chart', () => ({
  Chart: ({ option, label }: { option: object; label: string }) => (
    <div role="img" aria-label={label} data-option={JSON.stringify(option)} />
  ),
}))

/** Settings that are the defaults in nothing: other kinds of first beam and decay too. */
const OTHER: SimulationSpec = {
  beamSize: 4000,
  numberOfSeeds: 800,
  runs: 250,
  crossingsPerRun: 7,
  decay: { type: 'PAIR_PRODUCTION' },
  scaling: { k1: 0.9, k2: 0.3, k3: 1.2, c1: 4, c2: 6, collisionEnergy: 2.5 },
  source: { type: 'FIXED', energy: 3, charge: 0.25 },
  selection: 'ENERGY',
  seed: 7,
  partitions: 2,
}

let held: SimulationView | undefined
let sent: Sent[]

function serve() {
  sent = fakeApi((request) => {
    if (request.method === 'POST' && request.path === '/api/simulations') {
      return Response.json(simulation(2, { status: 'QUEUED', completedRuns: 0 }), { status: 201 })
    }
    if (request.path === '/api/simulations') {
      const items = held ? [held] : []
      return { items, page: 1, size: 20, total: items.length, pages: 1 }
    }
    if (request.path.endsWith('/runs')) {
      return []
    }
    return held && request.path === `/api/simulations/${held.id}` ? held : undefined
  })
}

function created() {
  return sent.filter((request) => request.method === 'POST').map((request) => request.body)
}

beforeEach(() => {
  FakeEventSource.reset()
  vi.stubGlobal('EventSource', FakeEventSource)
  held = simulation(1, {
    name: 'The one that is copied',
    status: 'FINISHED',
    completedRuns: 250,
    targetRuns: 250,
    spec: OTHER,
  })
})

afterEach(() => {
  vi.useRealTimers()
  focusManager.setFocused(undefined)
  vi.unstubAllGlobals()
  window.history.pushState({}, '', '/')
})

describe('the settings a form starts with', () => {
  it('are those it is given, and sent as they are when nothing is changed', () => {
    for (const settings of [OTHER, SPEC, DEFAULTS]) {
      expect(toSpec(initialValues(settings))).toEqual(settings)
    }
  })

  it('have the defaults for the kinds of first beam and decay the given settings do not use', () => {
    const values = { ...initialValues(OTHER), source: 'RANGED', decay: 'MIXED' } as const

    expect(toSpec(values).source).toEqual(DEFAULTS.source)
    expect(toSpec(values).decay).toEqual(DEFAULTS.decay)
    // What the given settings do say is kept.
    expect(toSpec(values).scaling).toEqual(OTHER.scaling)
  })
})

describe('a new simulation with the settings of another', () => {
  it('is started from the row of that simulation in the list', async () => {
    serve()
    const user = userEvent.setup()
    render(<App />)

    const copy = await screen.findByRole('link', {
      name: 'New simulation with the settings of 00000001',
    })
    expect(copy).toHaveAttribute('href', copyOf(idOf(1)))
    await user.click(copy)

    expect(await screen.findByRole('heading', { name: 'New simulation' })).toBeInTheDocument()
    expect(await screen.findByLabelText('Beam size')).toHaveValue('4000')
  })

  it('is started from the page of that simulation', async () => {
    serve()
    window.history.pushState({}, '', `/simulations/${idOf(1)}`)
    const user = userEvent.setup()
    render(<App />)

    await user.click(
      await screen.findByRole('link', { name: 'New simulation with these settings' }),
    )

    expect(await screen.findByLabelText('Beam size')).toHaveValue('4000')
    expect(window.location.search).toBe(`?from=${idOf(1)}`)
  })

  it('has every setting of that simulation filled in, and says whose they are', async () => {
    serve()
    window.history.pushState({}, '', copyOf(idOf(1)))
    render(<App />)

    expect(await screen.findByLabelText('Beam size')).toHaveValue('4000')
    expect(screen.getByLabelText('Seeds')).toHaveValue('800')
    expect(screen.getByLabelText('Runs')).toHaveValue('250')
    expect(screen.getByLabelText('Random seed')).toHaveValue('7')
    expect(screen.getByLabelText('k1')).toHaveValue('0.9')
    expect(screen.getByLabelText('Collision energy')).toHaveValue('2.5')
    // The kinds it uses are chosen, with their own fields and not those of the other kinds.
    expect(screen.getByLabelText('Energy and charge')).toHaveValue('FIXED')
    expect(screen.getByLabelText('Energy')).toHaveValue('3')
    expect(screen.getByLabelText('Charge')).toHaveValue('0.25')
    expect(screen.queryByLabelText('Lowest energy')).not.toBeInTheDocument()
    expect(screen.getByLabelText('Mode')).toHaveValue('PAIR_PRODUCTION')
    expect(screen.queryByLabelText('Fluctuation rate')).not.toBeInTheDocument()

    const whose = screen.getByText(/^It starts with the settings of simulation/)
    expect(whose).toHaveTextContent('00000001')
    expect(whose).toHaveTextContent('it would give the same results')
    expect(whose).toHaveTextContent('but not with its name')
    expect(screen.getByLabelText('Name')).toHaveValue('')
    expect(screen.getByRole('link', { name: '00000001' })).toHaveAttribute(
      'href',
      `/simulations/${idOf(1)}`,
    )
  })

  it('is created with those settings, and with what was changed in them', async () => {
    serve()
    window.history.pushState({}, '', copyOf(idOf(1)))
    const user = userEvent.setup()
    render(<App />)
    const k1 = await screen.findByLabelText('k1')

    await user.clear(k1)
    await user.type(k1, '0.1')
    await user.click(screen.getByRole('button', { name: 'Create simulation' }))

    await waitFor(() => expect(created()).toHaveLength(1))
    expect(created()[0]).toEqual({
      // The copy is another simulation: it does not take over the name.
      name: null,
      spec: { ...OTHER, scaling: { ...OTHER.scaling, k1: 0.1 } },
    })
  })

  it('keeps what was typed when the copied simulation cannot be fetched again later', async () => {
    serve()
    window.history.pushState({}, '', copyOf(idOf(1)))
    const user = userEvent.setup()
    render(<App />)
    const beamSize = await screen.findByLabelText('Beam size')
    await user.clear(beamSize)
    await user.type(beamSize, '123')

    // Later, the simulation that was copied is gone, and the window gets the focus again, at
    // which what was fetched a while ago is fetched again.
    const fetched = () => sent.filter((request) => request.path === `/api/simulations/${idOf(1)}`)
    const before = fetched().length
    held = undefined
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(Date.now() + 60_000)
    focusManager.setFocused(false)
    focusManager.setFocused(true)
    // It is asked for again, and once more after that failed.
    await waitFor(() => expect(fetched().length).toBeGreaterThanOrEqual(before + 2), {
      timeout: 5000,
    })
    await new Promise((resolve) => setTimeout(resolve, 100))

    expect(screen.getByLabelText('Beam size')).toHaveValue('123')
    expect(screen.queryByText(/could not be copied/)).not.toBeInTheDocument()
    expect(screen.getByText(/^It starts with the settings of simulation/)).toBeInTheDocument()
  })

  it('starts with the usual settings, and says why, when that simulation is gone', async () => {
    held = undefined
    serve()
    window.history.pushState({}, '', copyOf(idOf(9)))
    render(<App />)

    expect(
      await screen.findByText(
        'The settings of simulation 00000009 could not be copied',
        {},
        { timeout: 4000 },
      ),
    ).toBeInTheDocument()
    expect(screen.getByLabelText('Beam size')).toHaveValue(String(DEFAULTS.beamSize))
    expect(
      screen.getByText(/It starts with the settings the simulation uses by itself/),
    ).toBeInTheDocument()
  })

  it('starts with the usual settings when the address names nothing to copy', async () => {
    serve()
    window.history.pushState({}, '', '/simulations/new?from=')
    render(<App />)

    expect(await screen.findByLabelText('Beam size')).toHaveValue(String(DEFAULTS.beamSize))
    expect(sent.filter((request) => request.path.startsWith('/api/simulations/'))).toEqual([])
  })
})
