import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { ApiError } from '@/api/generated/types.gen'
import App from '@/App'
import { FakeEventSource } from '@/test/FakeEventSource'
import { DEFAULTS } from './settings'

// The test environment cannot draw. A chart is replaced by what it would show, as data.
vi.mock('@/components/Chart', () => ({
  Chart: ({ option, label }: { option: object; label: string }) => (
    <div role="img" aria-label={label} data-option={JSON.stringify(option)} />
  ),
}))

/** The requests to create a simulation that were sent, as their bodies. */
let created: unknown[]

/**
 * Answers a request to create a simulation with what the given function says, and a request for
 * the list with an empty page.
 */
function serve(answer: () => Response | Promise<Response>) {
  created = []
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const request = input instanceof Request ? input : new Request(input, init)
      if (request.method === 'POST') {
        created.push(await request.json())
        return answer()
      }
      const { pathname } = new URL(request.url)
      // The simulation that was created is opened after it is created.
      if (pathname === '/api/simulations/abc12345') {
        return accepted()
      }
      if (pathname === '/api/simulations/abc12345/runs') {
        return Response.json([])
      }
      return Response.json({ items: [], page: 1, size: 20, total: 0, pages: 0 })
    }),
  )
}

function accepted() {
  return Response.json(
    { id: 'abc12345', status: 'QUEUED', completedRuns: 0, targetRuns: 5, spec: DEFAULTS },
    { status: 201 },
  )
}

function refused(error: Partial<ApiError>) {
  return Response.json(
    { status: 400, message: 'The request is not valid', problems: [], ...error },
    { status: 400 },
  )
}

async function openForm() {
  window.history.pushState({}, '', '/simulations/new')
  render(<App />)
  await screen.findByRole('heading', { name: 'New simulation' })
  return userEvent.setup()
}

async function type(user: ReturnType<typeof userEvent.setup>, label: string, text: string) {
  const field = screen.getByLabelText(label)
  await user.clear(field)
  if (text) {
    await user.type(field, text)
  }
}

const NOT_CREATED = 'The simulation was not created'

/** The message above the form that says the simulation was not created, and why. */
async function summary() {
  const title = await screen.findByText(NOT_CREATED)
  return title.parentElement
}

function send(user: ReturnType<typeof userEvent.setup>) {
  return user.click(screen.getByRole('button', { name: 'Create simulation' }))
}

beforeEach(() => {
  FakeEventSource.reset()
  vi.stubGlobal('EventSource', FakeEventSource)
})

afterEach(() => {
  vi.unstubAllGlobals()
  window.history.pushState({}, '', '/')
})

describe('the form for a new simulation', () => {
  it('is reached from the list, and left again without creating anything', async () => {
    serve(accepted)
    const user = userEvent.setup()
    render(<App />)

    await user.click(await screen.findByRole('link', { name: 'New simulation' }))
    expect(await screen.findByRole('heading', { name: 'New simulation' })).toBeInTheDocument()

    await user.click(screen.getByRole('link', { name: 'Cancel' }))

    expect(await screen.findByRole('heading', { name: 'Simulations' })).toBeInTheDocument()
    expect(created).toEqual([])
  })

  it('starts with the settings the simulation uses by itself, and says what each means', async () => {
    serve(accepted)
    await openForm()

    expect(screen.getByLabelText('Beam size')).toHaveValue('50')
    expect(screen.getByLabelText('k1')).toHaveValue('0.5')
    expect(screen.getByLabelText('Mode')).toHaveValue('MIXED')
    expect(screen.getByLabelText('Beam size')).toHaveAccessibleDescription(
      'Particles in the beam. At least 2.',
    )
  })

  it('creates the simulation that was described, and opens it', async () => {
    serve(accepted)
    const user = await openForm()
    await type(user, 'Beam size', '4000')
    await type(user, 'Runs', '250')
    await type(user, 'k1', '0.25')

    await send(user)

    expect(await screen.findByRole('heading', { name: /Simulation abc12345/ })).toBeInTheDocument()
    expect(created).toEqual([
      {
        // No name was typed.
        name: null,
        spec: {
          ...DEFAULTS,
          beamSize: 4000,
          runs: 250,
          scaling: { ...DEFAULTS.scaling, k1: 0.25 },
        },
      },
    ])
  })

  it('shows and sends only the values of the chosen kinds of first beam and decay', async () => {
    serve(accepted)
    const user = await openForm()

    await user.selectOptions(screen.getByLabelText('Energy and charge'), 'FIXED')
    await user.selectOptions(screen.getByLabelText('Mode'), 'PAIR_PRODUCTION')

    expect(screen.queryByLabelText('Lowest energy')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Fluctuation rate')).not.toBeInTheDocument()
    expect(screen.getByLabelText('Mode')).toHaveAccessibleDescription(
      'Two seeds are combined into particles with a mix of their values.',
    )
    await type(user, 'Energy', '2.5')
    await type(user, 'Charge', '0.75')
    await send(user)

    await waitFor(() => expect(created).toHaveLength(1))
    expect(created[0]).toEqual({
      name: null,
      spec: {
        ...DEFAULTS,
        source: { type: 'FIXED', energy: 2.5, charge: 0.75 },
        decay: { type: 'PAIR_PRODUCTION' },
      },
    })
  })
})

describe('the effect of the collision settings', () => {
  /** The part a particle of charge 0.9 keeps against the first partner, as the chart draws it. */
  function keptAtHighCharge(): number {
    const chart = screen.getByRole('img', { name: /^The part of its share a particle keeps/ })
    return JSON.parse(chart.getAttribute('data-option') ?? '{}').series[0].data[90][1]
  }

  it('is drawn for the settings the form starts with', async () => {
    serve(accepted)
    await openForm()

    expect(screen.getByRole('heading', { name: 'Share kept' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Energy gained' })).toBeInTheDocument()
    expect(
      screen.getByRole('img', { name: /^The energy a particle gains from one collision/ }),
    ).toBeInTheDocument()
    expect(screen.getByText(/^A particle gains most with a charge of/)).toHaveTextContent(
      'against 0.1, ',
    )
  })

  it('is drawn again as a setting is typed, without anything being sent', async () => {
    serve(accepted)
    const user = await openForm()
    const before = keptAtHighCharge()

    // Only the collision penalty counts now, so a high charge of its own costs a particle less.
    await type(user, 'k1', '0')

    expect(keptAtHighCharge()).toBeGreaterThan(before)
    expect(created).toEqual([])
  })

  it('waits until every collision setting is a number', async () => {
    serve(accepted)
    const user = await openForm()

    await type(user, 'c1', '')

    expect(
      screen.getByText('The effect of these settings is drawn here once all six are numbers.'),
    ).toBeInTheDocument()
    expect(screen.queryByRole('img')).not.toBeInTheDocument()

    await type(user, 'c1', '4')
    expect(screen.getAllByRole('img')).toHaveLength(2)
  })
})

describe('the name of a new simulation', () => {
  it('is sent with the settings, without the spaces around it', async () => {
    serve(accepted)
    const user = await openForm()
    expect(screen.getByLabelText('Name')).toHaveValue('')
    expect(screen.getByLabelText('Name')).toHaveAccessibleDescription(
      'What to call the simulation. It can be left empty, and changed later.',
    )

    await type(user, 'Name', '  k1 at 0.9 ')
    await send(user)

    await waitFor(() => expect(created).toHaveLength(1))
    expect(created[0]).toEqual({ name: 'k1 at 0.9', spec: DEFAULTS })
  })

  it('is no name when nothing but spaces was typed', async () => {
    serve(accepted)
    const user = await openForm()

    await type(user, 'Name', '   ')
    await send(user)

    await waitFor(() => expect(created).toHaveLength(1))
    expect(created[0]).toEqual({ name: null, spec: DEFAULTS })
  })

  it('is sent whole when it has a hundred characters and spaces around it', async () => {
    serve(accepted)
    const user = await openForm()

    await user.click(screen.getByLabelText('Name'))
    await user.paste(`  ${'n'.repeat(100)}  `)
    await send(user)

    await waitFor(() => expect(created).toHaveLength(1))
    expect(created[0]).toEqual({ name: 'n'.repeat(100), spec: DEFAULTS })
  })

  it('may not be longer than a name may be, which is said before anything is sent', async () => {
    serve(accepted)
    const user = await openForm()

    await user.click(screen.getByLabelText('Name'))
    await user.paste('n'.repeat(101))
    await send(user)

    expect(screen.getByLabelText('Name')).toBeInvalid()
    expect(screen.getByLabelText('Name')).toHaveAccessibleDescription(
      'Use at most 100 characters. This has 101.',
    )
    expect(created).toEqual([])
  })

  it('is marked with what the server said when the server refuses it', async () => {
    serve(() =>
      refused({ problems: [{ field: 'name', message: 'size must be between 0 and 100' }] }),
    )
    const user = await openForm()
    await type(user, 'Name', 'Refused')

    await send(user)

    await waitFor(() => expect(screen.getByLabelText('Name')).toBeInvalid())
    expect(screen.getByLabelText('Name')).toHaveAccessibleDescription(
      'size must be between 0 and 100',
    )
    // Changed, it is no longer marked.
    await type(user, 'Name', 'Another')
    expect(screen.getByLabelText('Name')).toBeValid()
  })
})

describe('values that cannot be sent', () => {
  it('are marked at their fields, and nothing is sent', async () => {
    serve(accepted)
    const user = await openForm()
    await type(user, 'Beam size', '')
    await type(user, 'Seeds', '2.5')

    await send(user)

    const beamSize = screen.getByLabelText('Beam size')
    expect(beamSize).toBeInvalid()
    expect(beamSize).toHaveAccessibleDescription('Enter a number')
    expect(screen.getByLabelText('Seeds')).toHaveAccessibleDescription('Enter a whole number')
    expect(await summary()).toHaveTextContent('2 values have to be changed')
    expect(created).toEqual([])
  })

  it('are no longer marked once they are changed', async () => {
    serve(accepted)
    const user = await openForm()
    await type(user, 'Beam size', '')
    await send(user)
    expect(await summary()).toHaveTextContent('One value has to be changed')

    await type(user, 'Beam size', '60')

    expect(screen.getByLabelText('Beam size')).toBeValid()
    expect(screen.queryByText(NOT_CREATED)).not.toBeInTheDocument()
  })

  it('are no longer counted once another kind hides them', async () => {
    serve(accepted)
    const user = await openForm()
    await type(user, 'Fluctuation rate', '')
    await type(user, 'Beam size', '')
    await send(user)
    expect(await summary()).toHaveTextContent('2 values have to be changed')

    await user.selectOptions(screen.getByLabelText('Mode'), 'IDENTICAL')

    // The beam size is still shown, so what is wrong with it still is.
    expect(await summary()).toHaveTextContent('One value has to be changed')
    expect(screen.getByLabelText('Beam size')).toBeInvalid()
  })
})

describe('a simulation the server refuses', () => {
  it('has every refused value marked at its field, with what the server said', async () => {
    serve(() =>
      refused({
        problems: [
          { field: 'spec.beamSize', message: 'must be greater than or equal to 2' },
          { field: 'spec.scaling.k1', message: 'must be less than or equal to 1' },
        ],
      }),
    )
    const user = await openForm()
    await type(user, 'Beam size', '1')
    await type(user, 'k1', '3')

    await send(user)

    await waitFor(() => expect(screen.getByLabelText('Beam size')).toBeInvalid())
    expect(screen.getByLabelText('Beam size')).toHaveAccessibleDescription(
      'must be greater than or equal to 2',
    )
    expect(screen.getByLabelText('k1')).toHaveAccessibleDescription(
      'must be less than or equal to 1',
    )
    expect(screen.getByLabelText('Runs')).toBeValid()
    expect(await summary()).toHaveTextContent('2 values have to be changed')
    // The form is still there, with what was typed.
    expect(screen.getByLabelText('k1')).toHaveValue('3')
  })

  it('says what the server said when it is about the settings as a whole', async () => {
    serve(() => refused({ message: 'numberOfSeeds must not exceed beamSize' }))
    const user = await openForm()

    await send(user)

    expect(await summary()).toHaveTextContent('numberOfSeeds must not exceed beamSize')
  })

  it('says so above the form when the server names a value the form does not show', async () => {
    serve(() => refused({ problems: [{ field: 'spec.selection', message: 'must not be null' }] }))
    const user = await openForm()

    await send(user)

    expect(await summary()).toHaveTextContent('selection must not be null')
  })

  it('can be sent again after it was put right', async () => {
    let answers = 0
    serve(() =>
      answers++ === 0
        ? refused({ problems: [{ field: 'spec.runs', message: 'must be greater than 0' }] })
        : accepted(),
    )
    const user = await openForm()
    await type(user, 'Runs', '0')
    await send(user)
    await waitFor(() => expect(screen.getByLabelText('Runs')).toBeInvalid())

    await type(user, 'Runs', '10')
    await send(user)

    expect(await screen.findByRole('heading', { name: /Simulation abc12345/ })).toBeInTheDocument()
    expect(created).toHaveLength(2)
  })

  it('does not open the new simulation when the form was left while it was sent', async () => {
    let answer: () => void = () => {}
    serve(() => new Promise<Response>((resolve) => (answer = () => resolve(accepted()))))
    const user = await openForm()
    await send(user)
    await waitFor(() => expect(created).toHaveLength(1))

    await user.click(screen.getByRole('link', { name: 'Cancel' }))
    expect(await screen.findByRole('heading', { name: 'Simulations' })).toBeInTheDocument()
    answer()

    // Created all the same, but the list stays.
    await new Promise((resolve) => setTimeout(resolve, 50))
    expect(screen.getByRole('heading', { name: 'Simulations' })).toBeInTheDocument()
    expect(window.location.pathname).toBe('/')
  })

  it('says nothing of a value another kind hid while the server was answering', async () => {
    let answer: (response: Response) => void = () => {}
    serve(() => new Promise<Response>((resolve) => (answer = resolve)))
    const user = await openForm()
    await type(user, 'Fluctuation rate', '-1')
    await send(user)
    await waitFor(() => expect(created).toHaveLength(1))

    // The decay that has a fluctuation rate is no longer chosen when the server answers.
    await user.selectOptions(screen.getByLabelText('Mode'), 'IDENTICAL')
    answer(
      refused({
        problems: [
          { field: 'spec.decay.fluctuationRate', message: 'must be greater than or equal to 0' },
          { field: 'spec.selection', message: 'must not be null' },
        ],
      }),
    )

    // A value the form never shows is still said, and the hidden one is not.
    const said = await summary()
    expect(said).toHaveTextContent('selection must not be null')
    expect(said).not.toHaveTextContent('fluctuationRate')
  })

  it('does not mark a value that was changed while the server was answering', async () => {
    let answer: (response: Response) => void = () => {}
    serve(() => new Promise<Response>((resolve) => (answer = resolve)))
    const user = await openForm()
    await type(user, 'Runs', '0')
    await send(user)
    await waitFor(() => expect(created).toHaveLength(1))

    await type(user, 'Runs', '10')
    answer(refused({ problems: [{ field: 'spec.runs', message: 'must be greater than 0' }] }))

    expect(await summary()).toBeInTheDocument()
    expect(screen.getByLabelText('Runs')).toBeValid()
    expect(screen.getByLabelText('Runs')).toHaveValue('10')
  })

  it('says that the server did not answer when it cannot be reached', async () => {
    serve(() => Promise.reject(new TypeError('Failed to fetch')))
    const user = await openForm()

    await send(user)

    expect(await summary()).toHaveTextContent('The server did not answer')
  })
})

describe('an address none of the screens has', () => {
  it('says so, and leads back to the simulations', async () => {
    serve(accepted)
    window.history.pushState({}, '', '/nowhere')
    const user = userEvent.setup()
    render(<App />)

    expect(screen.getByText('There is nothing at this address')).toBeInTheDocument()
    await user.click(screen.getByRole('link', { name: 'Go to the simulations' }))

    expect(await screen.findByRole('heading', { name: 'Simulations' })).toBeInTheDocument()
  })
})
