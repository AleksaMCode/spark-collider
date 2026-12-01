import { describe, expect, it } from 'vitest'
import type { ChartTheme } from '@/components/chart-theme'
import { run, SPEC } from '@/test/data'
import { comparisonOf, differences, idsFrom, overlay } from './comparison'

const THEME: ChartTheme = {
  series: ['#111111', '#222222', '#333333', '#444444'],
  ink: '#333333',
  grid: '#444444',
  axis: '#555555',
  surface: '#666666',
  text: '#777777',
  ramp: ['#000000', '#ffffff'],
}

describe('the simulations a comparison is of', () => {
  it('are named in its address, each once', () => {
    expect(idsFrom('a,b,c')).toEqual(['a', 'b', 'c'])
    expect(idsFrom(' a , b ,,a ')).toEqual(['a', 'b'])
    expect(idsFrom('')).toEqual([])
    expect(idsFrom(null)).toEqual([])
  })

  it('are four at most', () => {
    expect(idsFrom('a,b,c,d,e,f')).toEqual(['a', 'b', 'c', 'd'])
    expect(comparisonOf(['a', 'b', 'c', 'd', 'e'])).toBe('/compare?ids=a,b,c,d')
  })

  it('are found again from the address that was made for them', () => {
    const address = new URL(comparisonOf(['one', 'two']), 'http://localhost')

    expect(idsFrom(address.searchParams.get('ids'))).toEqual(['one', 'two'])
  })
})

describe('the settings simulations differ in', () => {
  it('are none when the settings are the same', () => {
    expect(differences([SPEC, { ...SPEC }])).toEqual([])
    expect(differences([SPEC])).toEqual([])
    expect(differences([])).toEqual([])
  })

  it('are named as on the form, in its order, with the value of each simulation', () => {
    const other = {
      ...SPEC,
      seed: 7,
      beamSize: 500,
      scaling: { ...SPEC.scaling, k1: 0.9 },
    }

    expect(differences([SPEC, other])).toEqual([
      { name: 'Beam size', values: ['2000', '500'] },
      { name: 'Random seed', values: ['42', '7'] },
      { name: 'k1', values: ['0.5', '0.9'] },
    ])
  })

  it('include the kind of first beam and decay, and what only one kind has', () => {
    const other = {
      ...SPEC,
      source: { type: 'FIXED', energy: 1, charge: 0.5 },
      decay: { type: 'PAIR_PRODUCTION' },
    } as typeof SPEC

    const rows = differences([SPEC, other])

    expect(rows).toContainEqual({ name: 'First beam', values: ['ranged', 'fixed'] })
    expect(rows).toContainEqual({ name: 'Decay', values: ['mixed', 'pair production'] })
    // A value one of the simulations does not have is a dash for it.
    expect(rows).toContainEqual({ name: 'Fluctuation rate', values: ['0.1', '–'] })
    expect(rows).toContainEqual({ name: 'Energy', values: ['–', '1'] })
    expect(rows).toContainEqual({ name: 'Lowest energy', values: ['0', '–'] })
  })

  it('are those in which any two of several simulations differ', () => {
    const rows = differences([SPEC, { ...SPEC, runs: 50 }, { ...SPEC }])

    expect(rows).toEqual([{ name: 'Runs', values: ['100', '50', '100'] }])
  })
})

describe('a chart of the comparison', () => {
  const compared = [
    { id: 'first-id', name: 'first', color: '#111111', runs: [run(1), run(2)] },
    { id: 'second-id', name: 'second', color: '#222222', runs: [run(1), run(2), run(3)] },
  ]

  function seriesOf(option: object) {
    return (option as { series: { name: string; data: unknown[]; lineStyle: { color: string } }[] })
      .series
  }

  it('draws a line for each simulation, in its colour, as far as its runs go', () => {
    const option = overlay(compared, (each) => each.meanEnergy, THEME)
    const [first, second] = seriesOf(option)

    expect(first).toMatchObject({ name: 'first', lineStyle: { color: '#111111' } })
    expect(first.data).toEqual([
      [1, 10],
      [2, 20],
    ])
    expect(second).toMatchObject({ name: 'second', lineStyle: { color: '#222222' } })
    expect(second.data).toHaveLength(3)
    // Several lines are told apart by a legend, in the order the simulations were given.
    expect(option.legend).toMatchObject({ data: ['first', 'second'] })
  })

  it('tells apart two simulations with the same short name by their whole ids', () => {
    const alike = [
      { id: 'abcdef12-0000-4000-8000-000000000001', name: 'abcdef12', color: '#111111', runs: [] },
      { id: 'abcdef12-0000-4000-8000-000000000002', name: 'abcdef12', color: '#222222', runs: [] },
    ]

    const ids = (overlay(alike, (each) => each.meanEnergy, THEME).series as { id: string }[]).map(
      (line) => line.id,
    )

    expect(ids).toEqual(alike.map(({ id }) => id))
  })

  it('keeps to the range it is given, and otherwise to that of the values', () => {
    expect(
      overlay(compared, (each) => each.meanCharge, THEME, { lowest: 0, highest: 1 }).yAxis,
    ).toMatchObject({ min: 0, max: 1, scale: false })
    expect(overlay(compared, (each) => each.meanEnergy, THEME).yAxis).toMatchObject({ scale: true })
  })

  it('leaves a gap where a run does not have the value', () => {
    const partly = [
      {
        id: 'first-id',
        name: 'first',
        color: '#111111',
        runs: [run(1), run(2, { durationMillis: null })],
      },
    ]

    const [line] = seriesOf(overlay(partly, (each) => each.durationMillis, THEME))

    expect(line.data).toEqual([
      [1, 500],
      [2, Number.NaN],
    ])
  })
})
