import type { ScalingSpec } from '@/api/generated/types.gen'
import { type ChartOption, type ChartTheme, frame } from '@/components/chart-theme'
import { chargeColor } from '../detail/beam/chargeColor'

/**
 * What a collision does to one of its two particles, worked out the way the simulation does it.
 * This is the engine's scaling equation again, in the browser, so that its effect can be drawn
 * while the settings are being chosen. It decides nothing: the server does the real collisions.
 */
export type Effect = {
  /** The part of the collision energy that falls to the particle, before any of it is lost. */
  share: number
  /** The part of its share the particle keeps, from 0 to 1. */
  kept: number
  /** The energy the particle gains: its share times the part it keeps. */
  gained: number
}

function sigmoid(x: number): number {
  return 1 / (1 + Math.exp(-x))
}

/** What a particle of a charge gets out of colliding with a partner of another charge. */
export function effectOn(charge: number, partner: number, scaling: ScalingSpec): Effect {
  const combined = charge + partner
  // Two uncharged particles split the energy evenly, which also avoids dividing by zero.
  const share = scaling.collisionEnergy * (combined === 0 ? 0.5 : charge / combined)
  const individualPenalty = sigmoid(scaling.c1 * (charge - scaling.k2))
  const collisionPenalty = sigmoid(scaling.c2 * (combined - scaling.k3))
  const kept = 1 - (scaling.k1 * individualPenalty + (1 - scaling.k1) * collisionPenalty)
  return { share, kept, gained: share * kept }
}

/** The collision settings as numbers, if every one of them was typed as a number. */
export function scalingOf(numbers: Record<string, string>): ScalingSpec | undefined {
  const names = ['k1', 'k2', 'k3', 'c1', 'c2', 'collisionEnergy'] as const
  const values = names.map((name) => {
    const typed = numbers[`scaling.${name}`] ?? ''
    return typed.trim() === '' ? Number.NaN : Number(typed)
  })
  if (!values.every(Number.isFinite)) {
    return undefined
  }
  return Object.fromEntries(names.map((name, index) => [name, values[index]])) as ScalingSpec
}

/** The charges of the partners a curve is drawn for: weakly, moderately and strongly charged. */
export const PARTNERS = [0.1, 0.5, 0.9]

const STEPS = 100
/** A penalty narrower than this is not followed by the steps, and gets charges of its own. */
const NARROWEST = 10 / STEPS
/** How many charges a penalty that is too narrow for the steps gets. */
const ACROSS = 21
const SHORT = new Intl.NumberFormat(undefined, { maximumFractionDigits: 3 })

/**
 * The own charges a curve is drawn for, from 0 to 1: one every hundredth, and more where a
 * penalty rises too steeply for that. A penalty rises from almost nothing to almost all of it
 * over 10 / c of charge around where it is half, which is k2 for the individual penalty and
 * k3 less the partner's charge for the collision penalty. With a steep c that is narrower than
 * a step, so all of it could fall between two of them: every charge a step stands for could then
 * keep nothing, though a charge in between keeps much.
 */
function chargesFor(partner: number, scaling: ScalingSpec): number[] {
  const charges = Array.from({ length: STEPS + 1 }, (_, step) => step / STEPS)
  const penalties = [
    { half: scaling.k2, steepness: scaling.c1 },
    { half: scaling.k3 - partner, steepness: scaling.c2 },
  ]
  for (const { half, steepness } of penalties) {
    const width = 10 / Math.abs(steepness)
    if (!(width < NARROWEST)) {
      continue
    }
    for (let point = 0; point < ACROSS; point++) {
      const charge = half - width / 2 + (width * point) / (ACROSS - 1)
      if (charge > 0 && charge < 1) {
        charges.push(charge)
      }
    }
  }
  return [...new Set(charges)].sort((one, other) => one - other)
}

/**
 * A chart of one outcome of a collision against a particle's own charge, with a line for each of
 * the partners. The lines are in the colours the charge of the partner has everywhere else.
 */
function curves(
  scaling: ScalingSpec,
  theme: ChartTheme,
  outcome: (effect: Effect) => number,
  highest: number | undefined,
): ChartOption {
  const shared = frame(theme)
  return {
    // Room above the plot for a legend of three, which takes two lines where the chart is narrow.
    grid: { ...shared.grid, top: 56 },
    legend: shared.legend,
    tooltip: {
      ...shared.tooltip,
      trigger: 'axis',
      valueFormatter: (value) => SHORT.format(Number(value)),
    },
    xAxis: {
      ...shared.axis,
      type: 'value',
      name: 'Own charge',
      nameLocation: 'middle',
      nameGap: 22,
      min: 0,
      max: 1,
      splitLine: { show: false },
    },
    yAxis: { ...shared.axis, type: 'value', min: 0, max: highest },
    series: PARTNERS.map((partner) => {
      const color = chargeColor(partner, theme.ramp)
      return {
        type: 'line',
        name: `Partner: ${partner}`,
        data: chargesFor(partner, scaling).map((charge) => [
          charge,
          outcome(effectOn(charge, partner, scaling)),
        ]),
        showSymbol: false,
        lineStyle: { width: 2, color },
        itemStyle: { color },
        emphasis: { disabled: true },
        animation: false,
      }
    }),
  }
}

/** How much of its share a particle keeps, by its own charge. Always between 0 and 1. */
export function shareKept(scaling: ScalingSpec, theme: ChartTheme): ChartOption {
  return curves(scaling, theme, (effect) => effect.kept, 1)
}

/** How much energy a particle gains from one collision, by its own charge. */
export function energyGained(scaling: ScalingSpec, theme: ChartTheme): ChartOption {
  return curves(scaling, theme, (effect) => effect.gained, undefined)
}

/**
 * The charge at which a particle gains most against a partner, among the charges the curves are
 * drawn for: a hundredth apart, or closer where a penalty is steep.
 */
export function bestCharge(partner: number, scaling: ScalingSpec): number {
  let best = 0
  let most = Number.NEGATIVE_INFINITY
  for (const charge of chargesFor(partner, scaling)) {
    const { gained } = effectOn(charge, partner, scaling)
    if (gained > most) {
      most = gained
      best = charge
    }
  }
  return best
}

/** A charge below a hundredth that is not 0, written to as many places as it takes. */
const SMALL = new Intl.NumberFormat(undefined, { maximumSignificantDigits: 3 })

/**
 * A charge as it is written next to the curves: to three decimals, as 0.07, or to three
 * significant digits when it is below a hundredth. A steep penalty can make the best charge
 * as small as 0.000009, which three decimals would write as 0, a charge that gains nothing.
 */
export function writtenCharge(charge: number): string {
  return charge !== 0 && Math.abs(charge) < 0.01 ? SMALL.format(charge) : SHORT.format(charge)
}
