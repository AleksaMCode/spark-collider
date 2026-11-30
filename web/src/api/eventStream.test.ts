import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { FakeEventSource } from '@/test/FakeEventSource'
import { FIRST_RETRY_MS, followStream, LONGEST_RETRY_MS } from './eventStream'

beforeEach(() => {
  vi.useFakeTimers()
  FakeEventSource.reset()
  vi.stubGlobal('EventSource', FakeEventSource)
})

afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

describe('an event stream that is followed', () => {
  it('is opened, and every stream it opens is given to be listened to', () => {
    const listened: EventSource[] = []

    followStream('/api/events', (stream) => listened.push(stream))

    expect(FakeEventSource.opened).toHaveLength(1)
    expect(FakeEventSource.latest().url).toBe('/api/events')
    expect(listened).toEqual([FakeEventSource.latest()])
  })

  it('is left to the browser when its connection is lost, which tries again by itself', () => {
    followStream('/api/events', () => {})

    FakeEventSource.latest().fail()
    vi.advanceTimersByTime(LONGEST_RETRY_MS * 2)

    expect(FakeEventSource.opened).toHaveLength(1)
  })

  it('is opened again when the browser gives up on it, a while later', () => {
    const listened: EventSource[] = []
    followStream('/api/events', (stream) => listened.push(stream))

    FakeEventSource.latest().giveUp()
    vi.advanceTimersByTime(FIRST_RETRY_MS - 1)
    expect(FakeEventSource.opened).toHaveLength(1)
    vi.advanceTimersByTime(1)

    expect(FakeEventSource.opened).toHaveLength(2)
    // The new stream is listened to as the first was.
    expect(listened).toEqual(FakeEventSource.opened)
  })

  it('waits twice as long each time it is given up on, up to a limit, until it opens', () => {
    followStream('/api/events', () => {})
    const waited: number[] = []

    for (let attempt = 0; attempt < 7; attempt++) {
      const before = FakeEventSource.opened.length
      FakeEventSource.latest().giveUp()
      let wait = 0
      while (FakeEventSource.opened.length === before) {
        vi.advanceTimersByTime(FIRST_RETRY_MS)
        wait += FIRST_RETRY_MS
      }
      waited.push(wait)
    }
    expect(waited).toEqual([1000, 2000, 4000, 8000, 16_000, 30_000, 30_000])

    // Once it opens, the next time it is given up on is the first again.
    FakeEventSource.latest().open()
    FakeEventSource.latest().giveUp()
    const before = FakeEventSource.opened.length
    vi.advanceTimersByTime(FIRST_RETRY_MS)
    expect(FakeEventSource.opened).toHaveLength(before + 1)
  })

  it('is not opened again once it is closed', () => {
    const close = followStream('/api/events', () => {})
    const first = FakeEventSource.latest()

    // Given up on, and closed before it is opened again.
    first.giveUp()
    close()
    vi.advanceTimersByTime(LONGEST_RETRY_MS)

    expect(FakeEventSource.opened).toHaveLength(1)
    expect(first.closed).toBe(true)
  })
})
