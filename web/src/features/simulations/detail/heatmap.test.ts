import { describe, expect, it } from 'vitest'
import type { DecayMode } from '@/api/generated/types.gen'
import type { ChartTheme } from '@/components/chart-theme'
import { run } from '@/test/data'
import { chargesOverRuns, columnsOf, nameOf, usedSeveralDecays } from './heatmap'

const THEME: ChartTheme = {
  series: ['#111111', '#222222', '#333333', '#444444'],
  ink: '#aaaaaa',
  grid: '#bbbbbb',
  axis: '#cccccc',
  surface: '#000000',
  text: '#ffffff',
  ramp: ['#000080', '#8080ff'],
}

/** Runs 1 to the given number. Each has as many particles of the lowest charge as its number. */
function runs(count: number, decay: (number: number) => DecayMode = () => 'IDENTICAL') {
  return Array.from({ length: count }, (_, index) =>
    run(index + 1, { chargeHistogram: [index + 1, 10], decayMode: decay(index + 1) }),
  )
}

/** A part of what the chart would draw, as plain data. */
function partsOf(option: object) {
  return option as {
    series: { id: string; data: number[][]; markLine?: { data: { xAxis: string }[] } }[]
    xAxis: { data: string[]; name?: string }[]
    yAxis: { data: string[] }[]
    grid: object[]
    visualMap: {
      max?: number
      pieces?: { label: string; color: string }[]
      inRange?: { color: string[] }
    }[]
  }
}

describe('the columns of the heat map', () => {
  it('are one for each run while there are not too many', () => {
    const columns = columnsOf(runs(3))

    expect(columns.map(nameOf)).toEqual(['1', '2', '3'])
    expect(columns[1]).toMatchObject({ from: 2, to: 2, counts: [2, 10], decay: 'IDENTICAL' })
  })

  it('stand for several runs each when there are more runs than columns', () => {
    const columns = columnsOf(runs(7), 3)

    expect(columns.map(nameOf)).toEqual(['1 to 3', '4 to 6', '7'])
    // The mean number of particles over the runs of the column.
    expect(columns[0].counts).toEqual([2, 10])
    expect(columns[1].counts).toEqual([5, 10])
    expect(columns[2].counts).toEqual([7, 10])
  })

  it('say which decay most of their runs used, and the earliest when it is a tie', () => {
    const modes: DecayMode[] = [
      'FLUCTUATION',
      'IDENTICAL',
      'IDENTICAL',
      'PAIR_PRODUCTION',
      'FLUCTUATION',
    ]
    const columns = columnsOf(
      runs(5, (number) => modes[number - 1]),
      2,
    )

    // Runs 1 to 3 are one column: two of them decayed identically. Runs 4 and 5 are the other:
    // one each, and pair production came first.
    expect(columns.map(nameOf)).toEqual(['1 to 3', '4 to 5'])
    expect(columns.map((column) => column.decay)).toEqual(['IDENTICAL', 'PAIR_PRODUCTION'])
  })

  it('are none when there are no runs', () => {
    expect(columnsOf([])).toEqual([])
    expect(partsOf(chargesOverRuns([], THEME)).series[0].data).toEqual([])
  })
})

describe('the heat map of the charges over the runs', () => {
  it('has a cell for every run and range of charge, holding the number of particles', () => {
    const { series, xAxis, yAxis } = partsOf(chargesOverRuns(runs(2), THEME))

    expect(series[0].data).toEqual([
      [0, 0, 1],
      [0, 1, 10],
      [1, 0, 2],
      [1, 1, 10],
    ])
    expect(xAxis[0]).toMatchObject({ data: ['1', '2'], name: 'Run' })
    expect(yAxis[0].data).toEqual(['0 to 0.5', '0.5 to 1'])
  })

  it('goes from the background to the brightest for the most particles in any cell', () => {
    const { visualMap } = partsOf(chargesOverRuns(runs(25), THEME))

    expect(visualMap[0].max).toBe(25)
    expect(visualMap[0].inRange?.color).toEqual(['#000000', '#000080', '#8080ff'])
  })

  it('marks the run that is shown, in the column it is in', () => {
    const one = partsOf(chargesOverRuns(runs(3), THEME, 2))
    const several = partsOf(chargesOverRuns(runs(900), THEME, 5))

    expect(one.series[0].markLine?.data).toEqual([{ xAxis: '2' }])
    expect(several.series[0].markLine?.data).toEqual([{ xAxis: '4 to 6' }])
    // Following the latest run, no run is marked, and that is said: left out, the line marked
    // before would stay in the chart, which merges this series with the one before.
    expect(partsOf(chargesOverRuns(runs(3), THEME)).series[0].markLine?.data).toEqual([])
  })

  it('has no strip of decays when every run decayed the same way', () => {
    const { series, grid, visualMap } = partsOf(chargesOverRuns(runs(3), THEME))

    expect(usedSeveralDecays(runs(3))).toBe(false)
    expect(series).toHaveLength(1)
    expect(grid).toHaveLength(1)
    expect(visualMap).toHaveLength(1)
  })

  it('says under each run how it decayed when the runs did not all decay the same way', () => {
    const mixed = runs(
      3,
      (number) => (['IDENTICAL', 'PAIR_PRODUCTION', 'FLUCTUATION'] as const)[number - 1],
    )
    const { series, grid, visualMap, xAxis } = partsOf(chargesOverRuns(mixed, THEME))

    expect(usedSeveralDecays(mixed)).toBe(true)
    expect(grid).toHaveLength(2)
    expect(series[1]).toMatchObject({
      id: 'decay',
      data: [
        [0, 0, 0],
        [1, 0, 2],
        [2, 0, 1],
      ],
    })
    // The strip names its three colours, none of which is the blue of the heat map.
    expect(visualMap[1].pieces).toEqual([
      { value: 0, label: 'Identical', color: '#222222' },
      { value: 1, label: 'With fluctuation', color: '#333333' },
      { value: 2, label: 'Pair production', color: '#444444' },
    ])
    // The strip is in the place of the name of the axis, which is cleared and not left out: a
    // chart merging this into an option without the strip would keep "Run" otherwise.
    expect(xAxis[0].name).toBe('')
    expect(xAxis[1].data).toEqual(xAxis[0].data)
  })

  it('aligns the strip with the heat map', () => {
    const mixed = runs(2, (number) => (number === 1 ? 'IDENTICAL' : 'FLUCTUATION'))
    const [heat, strip] = partsOf(chargesOverRuns(mixed, THEME)).grid as {
      left: number
      right: number
    }[]

    expect(strip.left).toBe(heat.left)
    expect(strip.right).toBe(heat.right)
  })
})
