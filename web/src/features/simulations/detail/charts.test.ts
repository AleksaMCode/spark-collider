import { describe, expect, it } from 'vitest'
import type { ChartTheme } from '@/components/chart-theme'
import { run } from '@/test/data'
import {
  chargeBins,
  chargeByRun,
  chargeDistribution,
  durationByRun,
  energyByRun,
  figure,
  particleSample,
} from './charts'

const THEME: ChartTheme = {
  series: ['#111111', '#222222'],
  ink: '#333333',
  grid: '#444444',
  axis: '#555555',
  surface: '#666666',
  text: '#777777',
  ramp: ['#000000', '#ffffff'],
}

/** The series of a chart, as plain data. */
function seriesOf(option: object) {
  return (option as { series: { name: string; data: unknown[]; type: string }[] }).series
}

describe('figures', () => {
  it.each([
    [0.123456, '0.123'],
    [42, '42'],
    [420.5, '420.5'],
    [12_345, '12.35K'],
    [5_250_000, '5.25M'],
  ])('writes %d as %s', (value, written) => {
    expect(figure(value)).toBe(written)
  })
})

describe('the charts of the runs', () => {
  const runs = [run(1), run(2), run(3)]

  it('draw the mean and the highest energy as two lines on one axis, a point for each run', () => {
    const option = energyByRun(runs, THEME)
    const [mean, highest] = seriesOf(option)

    expect(mean).toMatchObject({ name: 'Mean energy', type: 'line' })
    expect(mean.data).toEqual([
      [1, 10],
      [2, 20],
      [3, 30],
    ])
    expect(highest).toMatchObject({ name: 'Highest energy', type: 'line' })
    expect(highest.data).toEqual([
      [1, 100],
      [2, 200],
      [3, 300],
    ])
    // Two series are told apart by a legend, and each has a colour of its own.
    expect(option.legend).toBeDefined()
    expect(mean).toMatchObject({ lineStyle: { color: '#111111' } })
    expect(highest).toMatchObject({ lineStyle: { color: '#222222' } })
    expect(Array.isArray(option.yAxis)).toBe(false)
  })

  it('draw the mean charge as one line between 0 and 1, without a legend', () => {
    const option = chargeByRun(runs, THEME)

    expect(seriesOf(option)).toHaveLength(1)
    expect(seriesOf(option)[0].data).toEqual([
      [1, 0.5],
      [2, 0.5],
      [3, 0.5],
    ])
    expect(option.yAxis).toMatchObject({ min: 0, max: 1 })
    expect(option.legend).toBeUndefined()
  })

  it('draw how long each run took in seconds, with a gap where that is not known', () => {
    const option = durationByRun(
      [run(1, { durationMillis: 250 }), run(2, { durationMillis: null }), run(3)],
      THEME,
      3,
    )
    const [line] = seriesOf(option)

    expect(line.data).toEqual([
      [1, 0.25],
      [2, Number.NaN],
      [3, 0.5],
    ])
    expect(option.yAxis).toMatchObject({ min: 0 })
    expect(option.legend).toBeUndefined()
    // The run that is shown is marked.
    expect(line).toMatchObject({ markLine: { data: [{ xAxis: 3 }] } })
  })

  it('say that no run is marked while the latest run is followed', () => {
    // Left out, a line marked before would stay where it was in a chart that merges options.
    for (const option of [
      energyByRun(runs, THEME),
      chargeByRun(runs, THEME),
      durationByRun(runs, THEME),
    ]) {
      expect(seriesOf(option)[0]).toMatchObject({ markLine: { data: [] } })
    }
  })

  it('name the ranges of charge the bars of the distribution stand for', () => {
    expect(chargeBins(4)).toEqual(['0 to 0.25', '0.25 to 0.5', '0.5 to 0.75', '0.75 to 1'])
    expect(chargeBins(10)[2]).toBe('0.2 to 0.3')
  })

  it('draw the distribution of charges as one bar for each range', () => {
    const option = chargeDistribution(run(3), THEME)

    expect(seriesOf(option)[0]).toMatchObject({ type: 'bar', data: [100, 300, 800, 600, 200] })
    expect(option.xAxis).toMatchObject({ type: 'category', data: chargeBins(5) })
  })

  it('draw each particle of the sample by its charge and its energy', () => {
    const option = particleSample(
      [
        { charge: 0.25, energy: 3 },
        { charge: 0.75, energy: 6 },
      ],
      THEME,
    )

    expect(seriesOf(option)[0]).toMatchObject({
      type: 'scatter',
      data: [
        [0.25, 3],
        [0.75, 6],
      ],
    })
    expect(option.xAxis).toMatchObject({ min: 0, max: 1 })
  })
})
