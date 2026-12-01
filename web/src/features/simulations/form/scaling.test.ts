import { describe, expect, it } from 'vitest'
import type { ChartTheme } from '@/components/chart-theme'
import { SPEC } from '@/test/data'
import { initialValues } from './settings'
import {
  bestCharge,
  effectOn,
  energyGained,
  PARTNERS,
  scalingOf,
  shareKept,
  writtenCharge,
} from './scaling'

const THEME: ChartTheme = {
  series: ['#111111', '#222222'],
  ink: '#333333',
  grid: '#444444',
  axis: '#555555',
  surface: '#666666',
  text: '#777777',
  ramp: ['#000000', '#ffffff'],
}

const { scaling } = SPEC

function seriesOf(option: object) {
  return (option as { series: { name: string; data: [number, number][] }[] }).series
}

describe('the effect of a collision on a particle', () => {
  it('is what the server worked out for a collision it recorded', () => {
    // A collision of a real run, with the settings used here. Its charges, 0.121 and 0.37, are
    // only known as they were shown, to three decimals, so the outcome is compared as loosely.
    const first = effectOn(0.121, 0.37, scaling)
    const second = effectOn(0.37, 0.121, scaling)

    expect(first.share).toBeCloseTo(1.297, 1)
    expect(first.kept).toBeCloseTo(0.998, 2)
    expect(first.gained).toBeCloseTo(1.295, 1)
    expect(second.share).toBeCloseTo(3.953, 1)
    expect(second.kept).toBeCloseTo(0.938, 2)
    expect(second.gained).toBeCloseTo(3.706, 1)
  })

  it('splits the whole collision energy between the two particles', () => {
    const first = effectOn(0.3, 0.9, scaling)
    const second = effectOn(0.9, 0.3, scaling)

    expect(first.share + second.share).toBeCloseTo(scaling.collisionEnergy)
    expect(second.share).toBeCloseTo(3 * first.share)
  })

  it('gives two uncharged particles half of the energy each', () => {
    expect(effectOn(0, 0, scaling).share).toBe(scaling.collisionEnergy / 2)
  })

  it('never takes energy away, and never gives more than the share', () => {
    for (const charge of [0, 0.25, 0.5, 0.75, 1]) {
      for (const partner of [0, 0.5, 1]) {
        const { kept, gained, share } = effectOn(charge, partner, scaling)
        expect(kept).toBeGreaterThanOrEqual(0)
        expect(kept).toBeLessThanOrEqual(1)
        expect(gained).toBeLessThanOrEqual(share)
      }
    }
  })

  it('lets a strongly charged particle keep less of its share', () => {
    expect(effectOn(0.9, 0.5, scaling).kept).toBeLessThan(effectOn(0.1, 0.5, scaling).kept)
  })
})

describe('the collision settings as they are typed', () => {
  it('are numbers when every one of them is', () => {
    expect(scalingOf(initialValues().numbers)).toEqual({
      k1: 0.5,
      k2: 0.5,
      k3: 1,
      c1: 15,
      c2: 15,
      collisionEnergy: 5.25,
    })
  })

  it.each(['', '  ', 'much', '1e999'])('are nothing while one of them is "%s"', (typed) => {
    const { numbers } = initialValues()
    numbers['scaling.k2'] = typed

    expect(scalingOf(numbers)).toBeUndefined()
  })
})

describe('the curves of the collision settings', () => {
  it('draw a line for each partner, from a charge of 0 to a charge of 1', () => {
    const series = seriesOf(shareKept(scaling, THEME))

    expect(series.map((line) => line.name)).toEqual(
      PARTNERS.map((partner) => `Partner: ${partner}`),
    )
    for (const line of series) {
      expect(line.data).toHaveLength(101)
      expect(line.data[0][0]).toBe(0)
      expect(line.data.at(-1)?.[0]).toBe(1)
    }
  })

  it('draw the part that is kept, which falls as the charge rises', () => {
    const option = shareKept(scaling, THEME)
    const [line] = seriesOf(option)

    expect(option.yAxis).toMatchObject({ min: 0, max: 1 })
    expect(line.data[10][1]).toBeCloseTo(effectOn(0.1, PARTNERS[0], scaling).kept)
    expect(line.data[90][1]).toBeLessThan(line.data[10][1])
  })

  it('draw the energy that is gained, which is highest at a charge in between', () => {
    const [line] = seriesOf(energyGained(scaling, THEME))
    const best = bestCharge(PARTNERS[0], scaling)

    expect(line.data[50][1]).toBeCloseTo(effectOn(0.5, PARTNERS[0], scaling).gained)
    expect(best).toBeGreaterThan(0)
    expect(best).toBeLessThan(1)
    expect(line.data[Math.round(best * 100)][1]).toBeGreaterThan(line.data[0][1])
    expect(line.data[Math.round(best * 100)][1]).toBeGreaterThan(line.data[100][1])
  })

  it('give each partner the colour of its charge', () => {
    const colors = seriesOf(shareKept(scaling, THEME)).map(
      (line) => (line as unknown as { lineStyle: { color: string } }).lineStyle.color,
    )

    expect(colors).toEqual(['rgb(26, 26, 26)', 'rgb(128, 128, 128)', 'rgb(230, 230, 230)'])
  })

  it('find that no charge is best when a collision releases nothing', () => {
    expect(bestCharge(0.5, { ...scaling, collisionEnergy: 0 })).toBe(0)
  })

  it('follow a penalty that rises within less than a hundredth of charge', () => {
    // The individual penalty rises from nothing to all of it around a charge of 0.009, so at
    // every hundredth a particle keeps nothing, and only between 0 and 0.01 does it gain.
    const steep = { ...scaling, k1: 1, k2: 0.009, c1: 1_000_000 }
    expect(effectOn(0.01, PARTNERS[0], steep).gained).toBe(0)

    const best = bestCharge(PARTNERS[0], steep)
    expect(best).toBeGreaterThan(0)
    expect(best).toBeLessThan(0.01)
    expect(effectOn(best, PARTNERS[0], steep).gained).toBeGreaterThan(0.3)
    const [line] = seriesOf(energyGained(steep, THEME))
    expect(Math.max(...line.data.map(([, gained]) => gained))).toBeGreaterThan(0.3)
    // The charges are still from 0 to 1, in order.
    expect(line.data[0][0]).toBe(0)
    expect(line.data.at(-1)?.[0]).toBe(1)
    const charges = line.data.map(([charge]) => charge)
    expect(charges).toEqual([...charges].sort((one, other) => one - other))
  })

  it('write the best charge so that a tiny one is not written as 0', () => {
    // The penalty rises around a charge of 0.000009, so the best charge is about that.
    const tiny = { ...scaling, k1: 1, k2: 0.000009, c1: 1_000_000_000 }
    const best = bestCharge(PARTNERS[0], tiny)
    expect(best).toBeGreaterThan(0)
    expect(effectOn(best, PARTNERS[0], tiny).gained).toBeGreaterThan(0)

    const written = writtenCharge(best)
    expect(written).not.toBe('0')
    expect(Number(written)).toBeCloseTo(best, 7)
  })

  it('write ordinary charges to three decimals, and nothing as 0', () => {
    expect(writtenCharge(0)).toBe('0')
    expect(writtenCharge(0.07)).toBe('0.07')
    expect(writtenCharge(0.123456)).toBe('0.123')
    expect(writtenCharge(1)).toBe('1')
    expect(writtenCharge(0.008995)).toBe('0.009')
    expect(writtenCharge(0.000008995)).toBe('0.000009')
  })
})
