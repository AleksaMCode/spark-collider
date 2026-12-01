import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { toast } from 'sonner'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { SimulationStatus } from '@/api/generated/types.gen'
import App from '@/App'
import { idOf, simulation } from '@/test/data'
import { FakeEventSource } from '@/test/FakeEventSource'
import { fakeApi } from '@/test/fakeApi'
import { endNoticeFor } from './endNotice'

// The test environment cannot draw. A chart is replaced by what it would show, as data.
vi.mock('@/components/Chart', () => ({
  Chart: ({ label }: { label: string }) => <div role="img" aria-label={label} />,
}))

const FINISHED = simulation(1, { status: 'FINISHED', completedRuns: 100 })

/** Opens the web interface at an address, and gives the stream the notices follow. */
function openAt(address: string): FakeEventSource {
  window.history.pushState({}, '', address)
  render(<App />)
  // The notices open their stream before any screen opens one of its own.
  const [stream] = FakeEventSource.opened
  expect(stream.url).toBe('/api/events')
  return stream
}

beforeEach(() => {
  FakeEventSource.reset()
  vi.stubGlobal('EventSource', FakeEventSource)
  fakeApi((request) => {
    if (request.path === '/api/simulations') {
      return { items: [], page: 1, size: 20, total: 0, pages: 0 }
    }
    if (request.path.endsWith('/runs')) {
      return []
    }
    return request.path === `/api/simulations/${idOf(1)}` ? FINISHED : undefined
  })
})

afterEach(() => {
  // Notices outlive the screen they were shown on.
  toast.dismiss()
  vi.unstubAllGlobals()
  window.history.pushState({}, '', '/')
})

describe('what is said when a simulation ends', () => {
  it('is that it finished, and how far it got', () => {
    expect(endNoticeFor(FINISHED, 'RUNNING')).toEqual({
      kind: 'finished',
      title: 'Simulation 00000001 finished',
      description: 'It completed 100 of 100 runs.',
      stays: false,
    })
  })

  it('is that it failed and why, which stays until it is dismissed', () => {
    const failed = simulation(1, { status: 'FAILED', error: 'The storage could not be reached' })

    expect(endNoticeFor(failed, 'RUNNING')).toMatchObject({
      kind: 'failed',
      title: 'Simulation 00000001 failed',
      description:
        'The storage could not be reached It completed 10 of 100 runs, and can be continued.',
      stays: true,
    })
    expect(endNoticeFor(simulation(1, { status: 'FAILED' }), 'RUNNING')?.description).toContain(
      'The server gave no reason.',
    )
  })

  it('is that it was interrupted, and can be continued', () => {
    expect(endNoticeFor(simulation(1, { status: 'INTERRUPTED' }), 'RUNNING')).toMatchObject({
      kind: 'interrupted',
      title: 'Simulation 00000001 was interrupted',
      stays: false,
    })
  })

  it('is said of a simulation not told of before, which the stream only tells of as it changes', () => {
    expect(endNoticeFor(FINISHED, undefined)?.kind).toBe('finished')
  })

  it.each<SimulationStatus>(['QUEUED', 'RUNNING', 'STOPPED'])(
    'is nothing for a simulation that is %s',
    (status) => {
      expect(endNoticeFor(simulation(1, { status }), 'RUNNING')).toBeUndefined()
    },
  )

  it('is nothing for an end that was told of already', () => {
    expect(endNoticeFor(FINISHED, 'FINISHED')).toBeUndefined()
  })
})

describe('a notice that a simulation ended', () => {
  it('is shown on whichever screen is open', async () => {
    const stream = openAt('/nowhere')

    stream.send('simulation', FINISHED)

    expect(await screen.findByText('Simulation 00000001 finished')).toBeInTheDocument()
    expect(screen.getByText('It completed 100 of 100 runs.')).toBeInTheDocument()
  })

  it('opens the simulation when asked', async () => {
    const stream = openAt('/nowhere')
    const user = userEvent.setup()
    stream.send('simulation', FINISHED)

    await user.click(await screen.findByRole('button', { name: 'Open' }))

    expect(await screen.findByRole('heading', { name: /Simulation 00000001/ })).toBeInTheDocument()
    expect(window.location.pathname).toBe(`/simulations/${idOf(1)}`)
  })

  it('says why a simulation failed', async () => {
    const stream = openAt('/nowhere')

    stream.send('simulation', simulation(1, { status: 'FAILED', error: 'The storage is full' }))

    expect(await screen.findByText('Simulation 00000001 failed')).toBeInTheDocument()
    expect(screen.getByText(/^The storage is full/)).toBeInTheDocument()
  })

  it('is shown once for an end that is told twice', async () => {
    const stream = openAt('/nowhere')

    stream.send('simulation', FINISHED)
    stream.send('simulation', FINISHED)

    expect(await screen.findByText('Simulation 00000001 finished')).toBeInTheDocument()
    expect(screen.getAllByText('Simulation 00000001 finished')).toHaveLength(1)
  })

  it('is shown again when a simulation that was continued ends again', async () => {
    const stream = openAt('/nowhere')
    stream.send('simulation', FINISHED)
    await screen.findByText('It completed 100 of 100 runs.')

    stream.send('simulation', simulation(1, { status: 'RUNNING', targetRuns: 200 }))
    stream.send(
      'simulation',
      simulation(1, {
        status: 'FINISHED',
        completedRuns: 200,
        targetRuns: 200,
        updatedAt: '2026-12-01T12:00:00Z',
      }),
    )

    expect(await screen.findByText('It completed 200 of 200 runs.')).toBeInTheDocument()
  })

  it('is not shown for progress, for a simulation that was stopped, or for anything else', async () => {
    const stream = openAt('/nowhere')

    stream.send('simulation', simulation(1))
    stream.send('simulation', simulation(1, { completedRuns: 50 }))
    stream.send('simulation', simulation(1, { status: 'STOPPED' }))
    stream.send('simulation', { not: 'a simulation' })
    stream.send('removed', { id: idOf(1) })
    // Something that is said, so that there is something to wait for.
    stream.send('simulation', simulation(2, { status: 'INTERRUPTED' }))

    expect(await screen.findByText('Simulation 00000002 was interrupted')).toBeInTheDocument()
    expect(screen.queryByText(/Simulation 00000001/)).not.toBeInTheDocument()
  })

  it('is not shown for the simulation whose own page is open', async () => {
    const stream = openAt(`/simulations/${idOf(1)}`)
    await screen.findByRole('heading', { name: /Simulation 00000001/ })

    stream.send('simulation', FINISHED)
    stream.send('simulation', simulation(2, { status: 'FINISHED', completedRuns: 100 }))

    expect(await screen.findByText('Simulation 00000002 finished')).toBeInTheDocument()
    expect(screen.queryByText('Simulation 00000001 finished')).not.toBeInTheDocument()
  })

  // The page of a simulation is shown for these addresses too, spelled as they are.
  it.each([`/simulations/${idOf(1)}/`, `/SIMULATIONS/${idOf(1)}`])(
    'is not shown for the simulation whose own page is open at %s',
    async (address) => {
      const stream = openAt(address)
      await screen.findByRole('heading', { name: /Simulation 00000001/ })

      stream.send('simulation', FINISHED)
      stream.send('simulation', simulation(2, { status: 'FINISHED', completedRuns: 100 }))

      expect(await screen.findByText('Simulation 00000002 finished')).toBeInTheDocument()
      expect(screen.queryByText('Simulation 00000001 finished')).not.toBeInTheDocument()
    },
  )

  it('is not shown for the simulation whose own page is open at its id in capitals', async () => {
    // An id with letters in it, which the server gives in small letters whatever it was asked.
    const id = 'abcdef01-0000-4000-8000-00000000000a'
    const lettered = { ...FINISHED, id }
    fakeApi((request) => {
      if (request.path.endsWith('/runs')) {
        return []
      }
      return request.path.toLowerCase() === `/api/simulations/${id}` ? lettered : undefined
    })
    const stream = openAt(`/simulations/${id.toUpperCase()}`)
    await screen.findByRole('heading', { name: /Simulation abcdef01/ })

    stream.send('simulation', lettered)
    stream.send('simulation', simulation(2, { status: 'FINISHED', completedRuns: 100 }))

    expect(await screen.findByText('Simulation 00000002 finished')).toBeInTheDocument()
    expect(screen.queryByText('Simulation abcdef01 finished')).not.toBeInTheDocument()
  })

  it('stops following the stream when the web interface is closed', async () => {
    window.history.pushState({}, '', '/nowhere')
    const { unmount } = render(<App />)
    const [stream] = FakeEventSource.opened

    unmount()

    await waitFor(() => expect(stream.closed).toBe(true))
  })
})
