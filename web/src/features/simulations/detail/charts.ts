import type { Particle, RunOverview } from '@/api/generated/types.gen'
import { type ChartOption, type ChartTheme, frame } from '@/components/chart-theme'

const COMPACT = new Intl.NumberFormat(undefined, { notation: 'compact', maximumFractionDigits: 2 })
const PLAIN = new Intl.NumberFormat(undefined, { maximumFractionDigits: 3 })

/** A number as it is written on screen: short when it is large. */
export function figure(value: number): string {
  return Math.abs(value) >= 10_000 ? COMPACT.format(value) : PLAIN.format(value)
}

/** A line of one value per run. */
function line(
  name: string,
  color: string,
  runs: RunOverview[],
  value: (run: RunOverview) => number,
) {
  return {
    type: 'line' as const,
    name,
    data: runs.map((run) => [run.run, value(run)]),
    showSymbol: false,
    lineStyle: { width: 2, color },
    itemStyle: { color },
    emphasis: { disabled: true },
    // Nothing is drawn in the time it takes a run to be told of.
    animation: false,
  }
}

/**
 * A thin upright line at the run whose particles and collisions are shown. Following the latest
 * run there is none, said in so many words: a chart that merges a new option into the one before
 * keeps a line that is only left out.
 */
function marker(run: number | undefined, theme: ChartTheme) {
  return run === undefined
    ? { markLine: { data: [] } }
    : {
        markLine: {
          silent: true,
          symbol: 'none',
          animation: false,
          label: { show: false },
          lineStyle: { color: theme.ink, width: 1, type: 'dashed' as const },
          data: [{ xAxis: run }],
        },
      }
}

function runAxis(theme: ChartTheme) {
  return {
    ...frame(theme).axis,
    type: 'value' as const,
    name: 'Run',
    nameLocation: 'middle' as const,
    nameGap: 22,
    minInterval: 1,
    min: 1,
    max: (range: { max: number }) => Math.max(range.max, 2),
    splitLine: { show: false },
  }
}

/** The mean and the highest energy of the particles after each run. Both are energies. */
export function energyByRun(
  runs: RunOverview[],
  theme: ChartTheme,
  shownRun?: number,
): ChartOption {
  const shared = frame(theme)
  return {
    grid: shared.grid,
    legend: shared.legend,
    tooltip: {
      ...shared.tooltip,
      trigger: 'axis',
      valueFormatter: (value) => figure(Number(value)),
    },
    xAxis: runAxis(theme),
    yAxis: {
      ...shared.axis,
      type: 'value',
      axisLabel: { ...shared.axis.axisLabel, formatter: figure },
    },
    series: [
      {
        ...line('Mean energy', theme.series[0], runs, (run) => run.meanEnergy),
        ...marker(shownRun, theme),
      },
      line('Highest energy', theme.series[1], runs, (run) => run.maxEnergy),
    ],
  }
}

/** The mean charge of the particles after each run, which is always between 0 and 1. */
export function chargeByRun(
  runs: RunOverview[],
  theme: ChartTheme,
  shownRun?: number,
): ChartOption {
  const shared = frame(theme)
  return {
    grid: shared.grid,
    tooltip: {
      ...shared.tooltip,
      trigger: 'axis',
      valueFormatter: (value) => figure(Number(value)),
    },
    xAxis: runAxis(theme),
    yAxis: { ...shared.axis, type: 'value', min: 0, max: 1 },
    series: [
      {
        ...line('Mean charge', theme.series[0], runs, (run) => run.meanCharge),
        ...marker(shownRun, theme),
      },
    ],
  }
}

/**
 * How long each run took, in seconds. A run that does not say how long it took, as one stored by
 * an older server does not, leaves a gap in the line.
 */
export function durationByRun(
  runs: RunOverview[],
  theme: ChartTheme,
  shownRun?: number,
): ChartOption {
  const shared = frame(theme)
  const seconds = (run: RunOverview) =>
    typeof run.durationMillis === 'number' ? run.durationMillis / 1000 : Number.NaN
  return {
    grid: shared.grid,
    tooltip: {
      ...shared.tooltip,
      trigger: 'axis',
      valueFormatter: (value) =>
        Number.isFinite(Number(value)) ? `${figure(Number(value))} s` : 'not measured',
    },
    xAxis: runAxis(theme),
    yAxis: {
      ...shared.axis,
      type: 'value',
      min: 0,
      axisLabel: { ...shared.axis.axisLabel, formatter: (value: number) => `${figure(value)} s` },
    },
    series: [
      {
        ...line('Time per run', theme.series[0], runs, seconds),
        ...marker(shownRun, theme),
      },
    ],
  }
}

/** The range of charges each bar of the distribution stands for: "0.2 to 0.3" for example. */
export function chargeBins(count: number): string[] {
  const edge = (index: number) => PLAIN.format(Math.round((index / count) * 100) / 100)
  return Array.from({ length: count }, (_, index) => `${edge(index)} to ${edge(index + 1)}`)
}

/** How many particles have a charge in each of the equally wide ranges between 0 and 1. */
export function chargeDistribution(run: RunOverview, theme: ChartTheme): ChartOption {
  const shared = frame(theme)
  const bins = chargeBins(run.chargeHistogram.length)
  return {
    grid: shared.grid,
    tooltip: {
      ...shared.tooltip,
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      valueFormatter: (value) => `${figure(Number(value))} particles`,
    },
    xAxis: {
      ...shared.axis,
      type: 'category',
      name: 'Charge',
      nameLocation: 'middle',
      nameGap: 22,
      data: bins,
      // The lower edge of each range is enough under the bar; the tooltip gives the range.
      axisLabel: { ...shared.axis.axisLabel, formatter: (bin: string) => bin.split(' ')[0] },
      splitLine: { show: false },
    },
    yAxis: { ...shared.axis, type: 'value', minInterval: 1 },
    series: [
      {
        type: 'bar',
        name: 'Particles',
        data: run.chargeHistogram,
        barCategoryGap: '12%',
        itemStyle: { color: theme.series[0], borderRadius: [4, 4, 0, 0] },
        animation: false,
      },
    ],
  }
}

/** A sample of the particles of a run: each one by its charge and its energy. */
export function particleSample(sample: Particle[], theme: ChartTheme): ChartOption {
  const shared = frame(theme)
  return {
    grid: shared.grid,
    tooltip: {
      ...shared.tooltip,
      trigger: 'item',
      formatter: (point) => {
        const [charge, energy] = (point as unknown as { value: [number, number] }).value
        return `Charge ${figure(charge)}<br/>Energy ${figure(energy)}`
      },
    },
    xAxis: {
      ...shared.axis,
      type: 'value',
      name: 'Charge',
      nameLocation: 'middle',
      nameGap: 22,
      min: 0,
      max: 1,
      splitLine: { show: false },
    },
    yAxis: {
      ...shared.axis,
      type: 'value',
      name: 'Energy',
      scale: true,
      axisLabel: { ...shared.axis.axisLabel, formatter: figure },
    },
    series: [
      {
        type: 'scatter',
        name: 'Particles',
        data: sample.map((particle) => [particle.charge, particle.energy]),
        symbolSize: 8,
        // Particles that lie on top of each other show as a darker spot.
        itemStyle: { color: theme.series[0], opacity: 0.45 },
        animation: false,
      },
    ],
  }
}
