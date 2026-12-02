import { render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { SimulationView, SnapshotView } from '@/api/generated/types.gen'
import App from '@/App'
import { idOf, run, simulation } from '@/test/data'
import { FakeEventSource } from '@/test/FakeEventSource'
import { fakeApi, refusal, type Sent } from '@/test/fakeApi'
import { readSnapshot, savedNote, when } from './saved'

// The test environment cannot draw. A chart is replaced by what it would show.
vi.mock('@/components/Chart', () => ({
  Chart: ({ label }: { label: string }) => <div role="img" aria-label={label} />,
}))

/** A time of day and a day, written as the reader's own settings have them. */
const TIME = new Intl.DateTimeFormat(undefined, { timeStyle: 'short' })
const DAY_AND_TIME = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' })

/** Noon of a day, where the reader is, so that the day is the same in every time zone. */
const NOON = new Date(2026, 10, 30, 12, 0)
const EARLIER = new Date(2026, 10, 30, 9, 30)
const DAY_BEFORE = new Date(2026, 10, 29, 23, 30)

function snapshot(runNumber: number, at: Date = EARLIER): SnapshotView {
  return { run: runNumber, particleCount: 2000, savedAt: at.toISOString() }
}

describe('when something happened', () => {
  it('is the time alone for today, and the day with it for another day', () => {
    expect(when(EARLIER, NOON)).toBe(`at ${TIME.format(EARLIER)}`)
    expect(when(DAY_BEFORE, NOON)).toBe(`on ${DAY_AND_TIME.format(DAY_BEFORE)}`)
  })
})

describe('what is said about the latest snapshot', () => {
  const at = `at ${TIME.format(EARLIER)}`

  it('is after which run the beam was saved, and when', () => {
    expect(savedNote(simulation(1, { completedRuns: 40 }), snapshot(40), NOON)).toEqual({
      saved: `Beam saved after run 40, ${at}`,
    })
    expect(
      savedNote(simulation(1, { completedRuns: 0, status: 'STOPPED' }), snapshot(0), NOON),
    ).toEqual({ saved: `Beam saved before its first run, ${at}` })
  })

  it('says how far a simulation that goes on is ahead of it', () => {
    expect(savedNote(simulation(1, { completedRuns: 43 }), snapshot(40), NOON).since).toBe(
      '3 runs since',
    )
    expect(savedNote(simulation(1, { completedRuns: 41 }), snapshot(40), NOON).since).toBe(
      '1 run since',
    )
    expect(
      savedNote(simulation(1, { completedRuns: 41, status: 'QUEUED' }), snapshot(40), NOON).since,
    ).toBe('1 run since')
  })

  it('says which runs continuing would do again, for one that ended after it', () => {
    for (const status of ['FAILED', 'INTERRUPTED', 'STOPPED'] as const) {
      expect(
        savedNote(simulation(1, { completedRuns: 43, status }), snapshot(40), NOON).since,
      ).toBe('Continuing does runs 41 to 43 again')
    }
    expect(
      savedNote(simulation(1, { completedRuns: 41, status: 'FAILED' }), snapshot(40), NOON).since,
    ).toBe('Continuing does run 41 again')
  })

  it('says nothing more for one that finished, or that is where its snapshot is', () => {
    const finished = simulation(1, { completedRuns: 100, status: 'FINISHED' })
    expect(savedNote(finished, snapshot(100), NOON).since).toBeUndefined()
    // Finished is finished, whatever is known of its snapshot.
    expect(savedNote(finished, snapshot(98), NOON).since).toBeUndefined()
    const stopped = simulation(1, { completedRuns: 40, status: 'STOPPED' })
    expect(savedNote(stopped, snapshot(40), NOON).since).toBeUndefined()
    // A snapshot told of a moment before the progress of its run is not "minus one run since".
    expect(
      savedNote(simulation(1, { completedRuns: 39 }), snapshot(40), NOON).since,
    ).toBeUndefined()
  })
})

describe('what the stream sends as a snapshot', () => {
  it('is read if it is one, and nothing if it is anything else', () => {
    const sent = snapshot(40)
    expect(readSnapshot(JSON.stringify(sent))).toEqual(sent)
    expect(readSnapshot('not JSON')).toBeUndefined()
    expect(readSnapshot('null')).toBeUndefined()
    expect(readSnapshot(JSON.stringify(simulation(1)))).toBeUndefined()
    expect(readSnapshot(JSON.stringify({ ...sent, savedAt: 'no time' }))).toBeUndefined()
    expect(readSnapshot(JSON.stringify({ ...sent, run: '40' }))).toBeUndefined()
  })
})

describe('when the beam was last saved, on the page of a simulation', () => {
  const ID = idOf(1)
  const ONE = `/api/simulations/${ID}`
  let held: { simulation: SimulationView; snapshot: SnapshotView | Response | undefined }
  let sent: Sent[]
  /** An answer the next request for the snapshot is given, when the test decides it arrives. */
  let slow: Promise<SnapshotView> | undefined

  /** The line that says when the beam was saved, if there is one. */
  function line() {
    return screen.getAllByRole('status').find((each) => /^Beam /.test(each.textContent ?? ''))
      ?.textContent
  }

  function asked() {
    return sent.filter((request) => request.path === `${ONE}/snapshot`).length
  }

  /** Waits until the server is no longer being asked for the snapshot, and says how often it was. */
  async function quiet() {
    let before = -1
    while (before !== asked()) {
      before = asked()
      await new Promise((resolve) => setTimeout(resolve, 30))
    }
    return before
  }

  /** Opens the page. Its stream is connected at once, unless the test wants to say when. */
  async function open({ connected = true } = {}) {
    window.history.pushState({}, '', `/simulations/${ID}`)
    render(<App />)
    await screen.findByRole('heading', { name: /Simulation 00000001/ })
    const stream = FakeEventSource.opened.find((each) => each.url === `${ONE}/events`)!
    if (connected) {
      stream.open()
    }
    return stream
  }

  beforeEach(() => {
    FakeEventSource.reset()
    vi.stubGlobal('EventSource', FakeEventSource)
    slow = undefined
    held = { simulation: simulation(1, { completedRuns: 43 }), snapshot: snapshot(40, new Date()) }
    sent = fakeApi((request) => {
      if (request.path === ONE) {
        return held.simulation
      }
      if (request.path === `${ONE}/runs`) {
        return [run(1), run(2)]
      }
      if (request.path === `${ONE}/snapshot` && slow) {
        const answer = slow
        slow = undefined
        return answer
      }
      // A simulation without a snapshot is answered with "not found".
      return request.path === `${ONE}/snapshot` ? held.snapshot : undefined
    })
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    window.history.pushState({}, '', '/')
  })

  it('is said with how far the simulation is ahead of it', async () => {
    await open()

    const at = TIME.format(new Date(held.snapshot instanceof Response ? 0 : held.snapshot!.savedAt))
    await waitFor(() => expect(line()).toBe(`Beam saved after run 40, at ${at} · 3 runs since`))
  })

  it('is said not to have happened yet for a simulation without a snapshot', async () => {
    held.snapshot = undefined
    await open()

    await waitFor(() => expect(line()).toBe('Beam not saved yet'))
    // Not asked over and over: asking again does not change the answer.
    const times = await quiet()
    await new Promise((resolve) => setTimeout(resolve, 100))
    expect(asked()).toBe(times)
    expect(times).toBeLessThanOrEqual(2)
  })

  it('is asked for again once the stream is connected, for a snapshot saved until then', async () => {
    // The page asks for the snapshot while its stream is still being connected.
    const stream = await open({ connected: false })
    await waitFor(() => expect(line()).toMatch(/^Beam saved after run 40/))
    const times = await quiet()

    // The beam is saved again before the server has taken the stream in, so no event tells of
    // it: the stream only tells of what happens once it is connected.
    held.snapshot = snapshot(42, new Date())
    stream.open()

    await waitFor(() => expect(line()).toMatch(/^Beam saved after run 42, .* · 1 run since$/))
    expect(asked()).toBe(times + 1)
  })

  it('is asked for anew once the stream is connected, while the first answer is on its way', async () => {
    // The first request reads the snapshot of run 40, and its answer takes its time.
    let arrive: (snapshot: SnapshotView) => void = () => {}
    slow = new Promise((resolve) => {
      arrive = resolve
    })
    const stream = await open({ connected: false })
    await waitFor(() => expect(asked()).toBe(1))

    // The beam is saved again before the stream is connected, so no event tells of it.
    held.snapshot = snapshot(42, new Date())
    stream.open()

    // The answer on its way is from before that, so the snapshot is asked for anew.
    await waitFor(() => expect(line()).toMatch(/^Beam saved after run 42, .* · 1 run since$/))
    expect(asked()).toBe(2)
    // The first answer arrives after all, and is not what is shown.
    arrive(snapshot(40, new Date()))
    await new Promise((resolve) => setTimeout(resolve, 100))
    expect(line()).toMatch(/^Beam saved after run 42/)
  })

  it('is not said at all when the server cannot say', async () => {
    held.snapshot = refusal(500, 'The database cannot be reached')
    await open()

    await waitFor(() => expect(asked()).toBeGreaterThan(0))
    await quiet()
    expect(line()).toBeUndefined()
  })

  it('follows the stream, without the server being asked again', async () => {
    held.snapshot = undefined
    const stream = await open()
    await waitFor(() => expect(line()).toBe('Beam not saved yet'))
    const times = await quiet()
    const saved = snapshot(44, new Date())

    // The progress of the run comes first, then the snapshot that was saved after it.
    stream.send('simulation', { ...held.simulation, completedRuns: 44 })
    stream.send('snapshot', saved)

    const at = TIME.format(new Date(saved.savedAt))
    await waitFor(() => expect(line()).toBe(`Beam saved after run 44, at ${at}`))
    stream.send('simulation', { ...held.simulation, completedRuns: 45 })
    await waitFor(() => expect(line()).toBe(`Beam saved after run 44, at ${at} · 1 run since`))
    expect(asked()).toBe(times)
    // Something else under that name changes nothing.
    stream.send('snapshot', { run: 'no run' })
    stream.send('simulation', { ...held.simulation, completedRuns: 46 })
    await waitFor(() => expect(line()).toBe(`Beam saved after run 44, at ${at} · 2 runs since`))
  })

  it('says which runs would be done again once the simulation failed', async () => {
    const stream = await open()
    await waitFor(() => expect(line()).toMatch(/3 runs since$/))

    stream.send('simulation', { ...held.simulation, status: 'FAILED', error: 'It went wrong' })

    await waitFor(() => expect(line()).toMatch(/ · Continuing does runs 41 to 43 again$/))
  })

  it('is asked for again when the stream was gone and is back', async () => {
    const stream = await open()
    await waitFor(() => expect(line()).toMatch(/^Beam saved after run 40/))
    const times = await quiet()

    // A snapshot saved meanwhile was not told of.
    held.snapshot = snapshot(42, new Date())
    stream.fail()
    stream.open()

    await waitFor(() => expect(line()).toMatch(/^Beam saved after run 42, .* · 1 run since$/))
    expect(asked()).toBe(times + 1)
  })
})
