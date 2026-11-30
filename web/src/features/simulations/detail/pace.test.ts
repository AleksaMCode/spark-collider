import { describe, expect, it } from 'vitest'
import { run, simulation } from '@/test/data'
import {
  computingPace,
  computingWithin,
  length,
  pace,
  roughLength,
  timeComputing,
  timeLeft,
} from './pace'

const START = Date.parse('2026-11-30T10:00:00Z')

/** The moment that is the given number of milliseconds after the start. */
function at(milliseconds: number): string {
  return new Date(START + milliseconds).toISOString()
}

/** Runs 1 to the given number, each computed for as long as the function says. */
function computed(count: number, took: (number: number) => number | null | undefined) {
  return Array.from({ length: count }, (_, index) =>
    run(index + 1, { durationMillis: took(index + 1) }),
  )
}

/** Runs 1 to as many as there are moments, each completed at its moment after the start. */
function completed(moments: (number | null)[]) {
  return moments.map((moment, index) =>
    run(index + 1, { completedAt: moment === null ? null : at(moment) }),
  )
}

describe('how long the server computes a run', () => {
  it('is the mean of the ten runs completed last', () => {
    // The first ten runs took a second each, the ten after them 200 ms.
    const slowThenFast = computed(20, (number) => (number <= 10 ? 1000 : 200))

    expect(computingPace(slowThenFast)).toBe(200)
    expect(computingPace(slowThenFast.slice(0, 15))).toBe(600)
    expect(computingPace(computed(3, (number) => number * 100))).toBe(200)
  })

  it('leaves out runs that do not say how long they took', () => {
    const partlyMeasured = computed(4, (number) => (number % 2 === 0 ? 300 : null))

    expect(computingPace(partlyMeasured)).toBe(300)
    expect(timeComputing(partlyMeasured)).toBe(600)
  })

  it('is not known when no run says how long it took, or there is none', () => {
    expect(computingPace(computed(3, () => undefined))).toBeUndefined()
    expect(computingPace([])).toBeUndefined()
    expect(timeComputing([])).toBe(0)
  })
})

describe('how long it is from one run to the next', () => {
  it('is the middle one of the times between the runs completed last', () => {
    expect(pace(completed([0, 400, 800, 1200]))).toBe(400)
    // Two times in the middle: halfway between them.
    expect(pace(completed([0, 200, 800]))).toBe(400)
  })

  it('is not thrown off by a simulation that was stopped and continued', () => {
    // An hour passed between run 3 and run 4.
    const paused = completed([0, 400, 800, 3_600_000, 3_600_400, 3_600_800])

    expect(pace(paused)).toBe(400)
  })

  it('looks at the eleven runs completed last, which have ten times between them', () => {
    const slowThenFast = completed([
      ...Array.from({ length: 12 }, (_, index) => index * 5000),
      ...Array.from({ length: 11 }, (_, index) => 60_000 + index * 100),
    ])

    expect(pace(slowThenFast)).toBe(100)
  })

  it('skips over runs that are missing, or do not say when they completed', () => {
    const withGap = [
      run(1, { completedAt: at(0) }),
      run(3, { completedAt: at(9000) }),
      run(4, { completedAt: at(9300) }),
    ]

    expect(pace(withGap)).toBe(300)
    expect(pace(completed([0, null, 500, 700]))).toBe(200)
  })

  it('is not known from fewer than two runs in a row', () => {
    expect(pace([])).toBeUndefined()
    expect(pace(completed([0]))).toBeUndefined()
    expect(pace(completed([null, null, null]))).toBeUndefined()
    expect(
      pace([run(1, { completedAt: 'no moment' }), run(2, { completedAt: at(5) })]),
    ).toBeUndefined()
  })
})

describe('how much of the time from one run to the next is computing', () => {
  it('is how long the run took that ends that time, not the run before it', () => {
    // Run 1 took long, but before the time between the two runs began.
    const runs = [
      run(1, { durationMillis: 10_000, completedAt: at(10_000) }),
      run(2, { durationMillis: 100, completedAt: at(10_200) }),
    ]

    expect(pace(runs)).toBe(200)
    expect(computingWithin(runs)).toBe(100)
    // The mean of all runs says something else, and is not a part of the pace.
    expect(computingPace(runs)).toBe(5050)
  })

  it('is the middle one, like the pace, of the runs the pace is worked out from', () => {
    const runs = completed([0, 1000, 2000, 3000]).map((each, index) => ({
      ...each,
      durationMillis: [9000, 100, 900, 200][index],
    }))

    expect(computingWithin(runs)).toBe(200)
  })

  it('is not known when a run the pace is worked out from does not say how long it took', () => {
    const runs = completed([0, 1000, 2000]).map((each, index) => ({
      ...each,
      durationMillis: index === 2 ? null : 500,
    }))

    expect(pace(runs)).toBe(1000)
    expect(computingWithin(runs)).toBeUndefined()
    expect(computingWithin([])).toBeUndefined()
  })
})

describe('the time a simulation still needs', () => {
  const everyHalfSecond = completed(Array.from({ length: 10 }, (_, index) => index * 500))

  it('is its remaining runs at the pace of its latest ones', () => {
    const tenDone = simulation(1, { completedRuns: 10, targetRuns: 100 })

    expect(timeLeft(tenDone, everyHalfSecond)).toBe(45_000)
    expect(timeLeft(simulation(1, { completedRuns: 100 }), everyHalfSecond)).toBe(0)
  })

  it('is not estimated for a simulation that is not running', () => {
    for (const status of ['QUEUED', 'FINISHED', 'STOPPED', 'FAILED', 'INTERRUPTED'] as const) {
      expect(timeLeft(simulation(1, { status }), everyHalfSecond)).toBeUndefined()
    }
  })

  it('is not estimated while the pace is not known', () => {
    expect(timeLeft(simulation(1), [])).toBeUndefined()
    expect(
      timeLeft(
        simulation(1),
        computed(5, () => 500).map((each) => ({ ...each, completedAt: null })),
      ),
    ).toBeUndefined()
  })
})

describe('a length of time in words', () => {
  it.each([
    [0, '0 s'],
    [310, '0.31 s'],
    [4200, '4.2 s'],
    [12_400, '12 s'],
    [59_400, '59 s'],
    [59_600, '1 min'],
    [200_000, '3 min 20 s'],
    [3_600_000, '1 h'],
    [3_900_000, '1 h 5 min'],
  ])('writes %d ms as "%s"', (milliseconds, words) => {
    expect(length(milliseconds)).toBe(words)
  })

  it.each([
    [2000, 'a few seconds'],
    [43_000, 'about 45 s'],
    [58_000, 'about 60 s'],
    [200_000, 'about 3 min'],
    [3_500_000, 'about 58 min'],
    [3_900_000, 'about 1 h 5 min'],
    [7_100_000, 'about 2 h'],
  ])('writes an estimate of %d ms as "%s"', (milliseconds, words) => {
    expect(roughLength(milliseconds)).toBe(words)
  })
})
