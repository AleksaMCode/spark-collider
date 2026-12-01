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

    /** Gives the stream up, and checks it is opened again after exactly that long, not sooner. */
    const reopenedAfter = (wait: number) => {
      const before = FakeEventSource.opened.length
      FakeEventSource.latest().giveUp()
      vi.advanceTimersByTime(wait - 1)
      expect(FakeEventSource.opened, `not before ${wait} ms`).toHaveLength(before)
      vi.advanceTimersByTime(1)
      expect(FakeEventSource.opened, `after ${wait} ms`).toHaveLength(before + 1)
    }

    for (const wait of [1000, 2000, 4000, 8000, 16_000, LONGEST_RETRY_MS, LONGEST_RETRY_MS]) {
      reopenedAfter(wait)
    }

    // Once it opens, the next time it is given up on is the first again.
    FakeEventSource.latest().open()
    reopenedAfter(FIRST_RETRY_MS)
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
