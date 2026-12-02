import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { toast } from 'sonner'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { SimulationView } from '@/api/generated/types.gen'
import App from '@/App'
import { idOf, run, simulation, summary } from '@/test/data'
import { FakeEventSource } from '@/test/FakeEventSource'
import { fakeApi, refusal, type Sent } from '@/test/fakeApi'
import { called, labelOf, nameOf, nameToSend, problemWithName, shortId } from './naming'

// The test environment cannot draw. A chart is replaced by what it would show, as data.
vi.mock('@/components/Chart', () => ({
  Chart: ({ option, label }: { option: object; label: string }) => (
    <div role="img" aria-label={label} data-option={JSON.stringify(option)} />
  ),
}))

/** The simulations the fake server holds. */
let held: SimulationView[]
let sent: Sent[]

/** Answers what the screens ask for from what is held; a request to rename as the test says. */
function serve(
  rename: (
    name: string | null,
  ) => SimulationView | Response | Promise<SimulationView | Response> = renameHeld,
) {
  sent = fakeApi((request) => {
    if (request.path === '/api/simulations') {
      return { items: held, page: 1, size: 20, total: held.length, pages: 1 }
    }
    if (request.method === 'PUT' && request.path.endsWith('/name')) {
      return rename((request.body as { name: string | null }).name)
    }
    const found = held.find((each) => request.path.includes(each.id))
    if (!found) {
      return undefined
    }
    if (request.path.endsWith('/runs')) {
      return [run(1)]
    }
    // Everything one run reported, which the page of a simulation fetches for the run it shows.
    return /\/runs\/\d+$/.test(request.path) ? summary(1) : found
  })
}

/** Renames the first simulation that is held, as the server would. */
function renameHeld(name: string | null): SimulationView {
  held = [{ ...held[0], name }, ...held.slice(1)]
  return held[0]
}

function renames() {
  return sent.filter((request) => request.method === 'PUT').map((request) => request.body)
}

beforeEach(() => {
  FakeEventSource.reset()
  vi.stubGlobal('EventSource', FakeEventSource)
  held = [
    simulation(1, { name: 'k1 at 0.9', status: 'FINISHED', completedRuns: 100 }),
    simulation(2, { status: 'FINISHED', completedRuns: 100 }),
  ]
})

afterEach(() => {
  toast.dismiss()
  vi.unstubAllGlobals()
  window.history.pushState({}, '', '/')
})

describe('what a simulation is called', () => {
  const named = simulation(1, { name: ' k1 at 0.9 ' })
  const unnamed = simulation(2)

  it('is its name if it has one, and the start of its id otherwise', () => {
    expect(shortId(named)).toBe('00000001')
    expect(nameOf(named)).toBe('k1 at 0.9')
    expect(nameOf(unnamed)).toBeUndefined()
    expect(nameOf(simulation(3, { name: null }))).toBeUndefined()
    expect(nameOf(simulation(3, { name: '   ' }))).toBeUndefined()
    expect(called(named)).toBe('Simulation “k1 at 0.9”')
    expect(called(unnamed)).toBe('Simulation 00000002')
  })

  it('has the start of its id with it where several simulations are told apart', () => {
    expect(labelOf(named)).toBe('k1 at 0.9 · 00000001')
    expect(labelOf(unnamed)).toBe('00000002')
    // Two simulations of one name are still told apart.
    expect(labelOf(simulation(3, { name: 'k1 at 0.9' }))).not.toBe(labelOf(named))
  })

  it('is sent without the spaces around it, and as nothing when nothing is left', () => {
    expect(nameToSend('  First try ')).toBe('First try')
    expect(nameToSend('   ')).toBeNull()
    expect(nameToSend('')).toBeNull()
  })

  it('may have a hundred characters, not counting the spaces around it', () => {
    expect(problemWithName('n'.repeat(100))).toBeUndefined()
    expect(problemWithName(` ${'n'.repeat(100)} `)).toBeUndefined()
    expect(problemWithName('')).toBeUndefined()
    expect(problemWithName('n'.repeat(101))).toBe('Use at most 100 characters. This has 101.')
  })
})

describe('the name of a simulation on screen', () => {
  it('is in the list, in a column of its own next to the id', async () => {
    serve()
    render(<App />)

    const link = await screen.findByRole('link', { name: '00000001' })
    expect(screen.getAllByRole('columnheader').map((head) => head.textContent)).toEqual(
      expect.arrayContaining(['Simulation', 'Name']),
    )
    // The id is alone in its cell, and the name is in the next one, whole on hover.
    expect(link.closest('td')).toHaveTextContent(/^00000001$/)
    const cell = within(link.closest('tr')!).getByRole('cell', { name: 'k1 at 0.9' })
    expect(cell).toBe(link.closest('td')!.nextElementSibling)
    expect(cell).toHaveAttribute('title', 'k1 at 0.9')
    // A simulation without a name has nothing there.
    const other = screen.getByRole('link', { name: '00000002' }).closest('td')!
    expect(other).toHaveTextContent(/^00000002$/)
    expect(other.nextElementSibling).toBeEmptyDOMElement()
    expect(other.nextElementSibling).not.toHaveAttribute('title')
  })

  it('is the heading of its page, or "Simulation" for one without a name', async () => {
    serve()
    window.history.pushState({}, '', `/simulations/${idOf(1)}`)
    const { unmount } = render(<App />)

    expect(await screen.findByRole('heading', { name: 'k1 at 0.9 00000001' })).toBeInTheDocument()

    unmount()
    window.history.pushState({}, '', `/simulations/${idOf(2)}`)
    render(<App />)
    expect(await screen.findByRole('heading', { name: 'Simulation 00000002' })).toBeInTheDocument()
  })

  it('is in the notice that says the simulation ended', async () => {
    serve()
    window.history.pushState({}, '', '/nowhere')
    render(<App />)

    FakeEventSource.opened[0].send('simulation', held[0])

    expect(await screen.findByText('Simulation “k1 at 0.9” finished')).toBeInTheDocument()
  })

  it('is in the comparison, in the table and in the legend of every chart', async () => {
    serve()
    window.history.pushState({}, '', `/compare?ids=${idOf(1)},${idOf(2)}`)
    render(<App />)

    const [first] = await screen.findAllByRole('link', { name: '00000001' })
    // In the table it has a column of its own, which is empty for one without a name.
    expect(first.closest('td')).toHaveTextContent(/^00000001$/)
    expect(first.closest('td')!.nextElementSibling).toHaveTextContent(/^k1 at 0.9$/)
    const [second] = screen.getAllByRole('link', { name: '00000002' })
    expect(second.closest('td')!.nextElementSibling).toBeEmptyDOMElement()
    const chart = await screen.findByRole('img', { name: /^Mean charge after each run/ })
    await waitFor(() =>
      expect(
        JSON.parse(chart.getAttribute('data-option') ?? '{}').series.map(
          (line: { name: string }) => line.name,
        ),
      ).toEqual(['k1 at 0.9 · 00000001', '00000002']),
    )
  })
})

describe('changing what a simulation is called', () => {
  async function openPageOf(number: number) {
    window.history.pushState({}, '', `/simulations/${idOf(number)}`)
    render(<App />)
    await screen.findByRole('heading', { name: new RegExp(`0000000${number}$`) })
    return userEvent.setup()
  }

  it('gives a simulation without a name one', async () => {
    serve((name) => {
      held = [held[0], { ...held[1], name }]
      return held[1]
    })
    const user = await openPageOf(2)

    await user.click(screen.getByRole('button', { name: 'Give it a name' }))
    const field = screen.getByRole('textbox', { name: 'Name of the simulation' })
    expect(field).toHaveValue('')
    expect(field).toHaveAccessibleDescription('Leave it empty for a simulation without a name.')
    await user.type(field, '  Second try ')
    await user.click(screen.getByRole('button', { name: 'Save' }))

    expect(await screen.findByRole('heading', { name: 'Second try 00000002' })).toBeInTheDocument()
    expect(renames()).toEqual([{ name: 'Second try' }])
    // The field is closed again.
    expect(
      screen.queryByRole('textbox', { name: 'Name of the simulation' }),
    ).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Rename' })).toBeInTheDocument()
  })

  it('starts from the name it has, and takes it away when the field is emptied', async () => {
    serve()
    const user = await openPageOf(1)

    await user.click(screen.getByRole('button', { name: 'Rename' }))
    const field = screen.getByRole('textbox', { name: 'Name of the simulation' })
    expect(field).toHaveValue('k1 at 0.9')
    await user.clear(field)
    await user.click(screen.getByRole('button', { name: 'Save' }))

    expect(await screen.findByRole('heading', { name: 'Simulation 00000001' })).toBeInTheDocument()
    expect(renames()).toEqual([{ name: null }])
    expect(screen.getByRole('button', { name: 'Give it a name' })).toBeInTheDocument()
  })

  it('is given up without anything being sent', async () => {
    serve()
    const user = await openPageOf(1)

    await user.click(screen.getByRole('button', { name: 'Rename' }))
    await user.type(screen.getByRole('textbox', { name: 'Name of the simulation' }), ' and more')
    await user.click(screen.getByRole('button', { name: 'Cancel' }))

    expect(screen.getByRole('heading', { name: 'k1 at 0.9 00000001' })).toBeInTheDocument()
    expect(renames()).toEqual([])
    // What was typed is not kept for the next time.
    await user.click(screen.getByRole('button', { name: 'Rename' }))
    expect(screen.getByRole('textbox', { name: 'Name of the simulation' })).toHaveValue('k1 at 0.9')
  })

  it('does not send a name that is too long, and says how long it may be', async () => {
    serve()
    const user = await openPageOf(1)
    await user.click(screen.getByRole('button', { name: 'Rename' }))
    const field = screen.getByRole('textbox', { name: 'Name of the simulation' })

    await user.clear(field)
    await user.click(field)
    await user.paste('n'.repeat(101))

    expect(field).toBeInvalid()
    expect(field).toHaveAccessibleDescription('Use at most 100 characters. This has 101.')
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled()
    expect(renames()).toEqual([])
  })

  it('sends a name of a hundred characters whole, however many spaces are around it', async () => {
    serve()
    const user = await openPageOf(1)
    await user.click(screen.getByRole('button', { name: 'Rename' }))
    const field = screen.getByRole('textbox', { name: 'Name of the simulation' })

    await user.clear(field)
    await user.click(field)
    await user.paste(`  ${'n'.repeat(100)}  `)

    // Nothing of what was typed is dropped: the spaces do not count, and are not sent.
    expect(field).toHaveValue(`  ${'n'.repeat(100)}  `)
    expect(field).toBeValid()
    await user.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(renames()).toEqual([{ name: 'n'.repeat(100) }]))
  })

  it('says how long a name that is far too long is, not that it is one too long', async () => {
    serve()
    const user = await openPageOf(1)
    await user.click(screen.getByRole('button', { name: 'Rename' }))
    const field = screen.getByRole('textbox', { name: 'Name of the simulation' })

    await user.clear(field)
    await user.click(field)
    await user.paste('n'.repeat(150))

    expect(field).toHaveAccessibleDescription('Use at most 100 characters. This has 150.')
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled()
  })

  it('says what the server said when it refuses, and keeps what was typed', async () => {
    serve(() => refusal(404, 'There is no simulation with that id'))
    const user = await openPageOf(1)
    await user.click(screen.getByRole('button', { name: 'Rename' }))
    const field = screen.getByRole('textbox', { name: 'Name of the simulation' })
    await user.clear(field)
    await user.type(field, 'Too late')

    await user.click(screen.getByRole('button', { name: 'Save' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'There is no simulation with that id',
    )
    expect(field).toHaveValue('Too late')
    expect(screen.getByRole('heading', { name: 'k1 at 0.9 00000001' })).toBeInTheDocument()
  })

  it('holds what was typed, and cannot be given up, while it is being saved', async () => {
    // The server takes its time, and answers when the test says so.
    let answer: (response: SimulationView | Response) => void = () => {}
    serve((name) => {
      return new Promise<SimulationView | Response>((resolve) => {
        answer = (response) => resolve(response instanceof Response ? response : renameHeld(name))
      })
    })
    const user = await openPageOf(1)
    await user.click(screen.getByRole('button', { name: 'Rename' }))
    const field = screen.getByRole('textbox', { name: 'Name of the simulation' })
    await user.clear(field)
    await user.type(field, 'Slowly saved')
    await user.click(screen.getByRole('button', { name: 'Save' }))

    // Nothing can be done that would start another edit, which the answer would then close.
    await waitFor(() => expect(screen.getByRole('button', { name: 'Cancel' })).toBeDisabled())
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled()
    expect(field).toHaveAttribute('readonly')
    await user.type(field, ' and more{Enter}')
    expect(field).toHaveValue('Slowly saved')
    expect(renames()).toEqual([{ name: 'Slowly saved' }])

    // Refused, what was typed is still there, and can be changed and sent again.
    answer(refusal(503, 'The database cannot be reached'))
    expect(await screen.findByRole('alert')).toHaveTextContent('The database cannot be reached')
    expect(field).toHaveValue('Slowly saved')
    expect(field).not.toHaveAttribute('readonly')
    expect(screen.getByRole('button', { name: 'Cancel' })).toBeEnabled()
    await user.type(field, ' again')
    await user.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(renames()).toHaveLength(2))
    answer(held[0])

    expect(
      await screen.findByRole('heading', { name: 'Slowly saved again 00000001' }),
    ).toBeInTheDocument()
    expect(field).not.toBeInTheDocument()
  })

  it('does not go back to how far the simulation was when the answer comes late', async () => {
    held = [simulation(1, { name: 'k1 at 0.9', completedRuns: 40 })]
    // The server answers with the simulation as it was when it was renamed. Before that answer
    // arrives, the stream tells that the simulation has finished since.
    serve((name) => {
      const answer = { ...held[0], name, updatedAt: '2026-11-30T10:06:00Z' }
      const stream = FakeEventSource.opened.find((each) => each.url.endsWith(`${idOf(1)}/events`))!
      held = [
        { ...answer, status: 'FINISHED', completedRuns: 100, updatedAt: '2026-11-30T10:06:01Z' },
      ]
      stream.send('simulation', held[0])
      return answer
    })
    const user = await openPageOf(1)
    expect(screen.getByText('Running')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Rename' }))
    const field = screen.getByRole('textbox', { name: 'Name of the simulation' })
    await user.clear(field)
    await user.type(field, 'Renamed late')
    await user.click(screen.getByRole('button', { name: 'Save' }))

    // The field closes once the answer is in.
    await waitFor(() => expect(field).not.toBeInTheDocument())
    expect(screen.getByRole('heading', { name: 'Renamed late 00000001' })).toBeInTheDocument()
    expect(screen.queryByText('Running')).not.toBeInTheDocument()
    expect(screen.getAllByText('Finished').length).toBeGreaterThan(0)
  })

  it('keeps a name someone else gave it meanwhile when the answer comes late', async () => {
    serve((name) => {
      const answer = { ...held[0], name, updatedAt: '2026-11-30T10:06:00Z' }
      const stream = FakeEventSource.opened.find((each) => each.url.endsWith(`${idOf(1)}/events`))!
      held = [{ ...answer, name: 'Renamed elsewhere', updatedAt: '2026-11-30T10:06:01Z' }]
      stream.send('simulation', held[0])
      return answer
    })
    const user = await openPageOf(1)

    await user.click(screen.getByRole('button', { name: 'Rename' }))
    const field = screen.getByRole('textbox', { name: 'Name of the simulation' })
    await user.type(field, ' again')
    await user.click(screen.getByRole('button', { name: 'Save' }))

    await waitFor(() => expect(field).not.toBeInTheDocument())
    expect(screen.getByRole('heading', { name: 'Renamed elsewhere 00000001' })).toBeInTheDocument()
  })

  it('shows a name that someone else gave it, as the stream tells of it', async () => {
    serve()
    await openPageOf(1)
    const stream = FakeEventSource.opened.find((each) => each.url.endsWith(`${idOf(1)}/events`))!

    stream.send('simulation', { ...held[0], name: 'Renamed elsewhere' })

    expect(
      await screen.findByRole('heading', { name: 'Renamed elsewhere 00000001' }),
    ).toBeInTheDocument()
  })
})
