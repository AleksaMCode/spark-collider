import type { DecayMode, RunOverview } from '@/api/generated/types.gen'
import { type ChartOption, type ChartTheme, frame } from '@/components/chart-theme'
import { DECAYS } from '../form/settings'
import { chargeBins, figure } from './charts'

/** The most columns the heat map has. A simulation of more runs has several runs to a column. */
export const MOST_COLUMNS = 300

/** A column of the heat map: one run, or several runs in a row taken together. */
export type Column = {
  /** The first and the last run the column stands for. */
  from: number
  to: number
  /** The mean number of particles in each range of charge, over the runs of the column. */
  counts: number[]
  /** The decay mode most of its runs used; the earliest such mode when it is a tie. */
  decay: DecayMode
}

/**
 * The runs as columns of the heat map. Up to {@link MOST_COLUMNS} runs get a column each. More
 * runs than that are put together, the same number in every column but the last, so that a long
 * simulation still fits and still shows its whole course.
 */
export function columnsOf(runs: RunOverview[], most = MOST_COLUMNS): Column[] {
  const each = Math.max(1, Math.ceil(runs.length / most))
  const columns: Column[] = []
  for (let start = 0; start < runs.length; start += each) {
    const together = runs.slice(start, start + each)
    const bins = together[0].chargeHistogram.length
    const counts = Array.from(
      { length: bins },
      (_, bin) =>
        together.reduce((sum, run) => sum + (run.chargeHistogram[bin] ?? 0), 0) / together.length,
    )
    const used = new Map<DecayMode, number>()
    for (const run of together) {
      used.set(run.decayMode, (used.get(run.decayMode) ?? 0) + 1)
    }
    const decay = [...used.entries()].reduce((most, entry) =>
      entry[1] > most[1] ? entry : most,
    )[0]
    columns.push({ from: together[0].run, to: together.at(-1)!.run, counts, decay })
  }
  return columns
}

/** What a column is called: "37", or "36 to 40" when it stands for several runs. */
export function nameOf(column: Column): string {
  return column.from === column.to ? String(column.from) : `${column.from} to ${column.to}`
}

/** The decay modes a run can have used, in the order they are listed. Mixed is not one: a run of
 * a simulation with mixed decay used one of the other three. */
const MODES: DecayMode[] = ['IDENTICAL', 'FLUCTUATION', 'PAIR_PRODUCTION']

/** Whether the runs did not all use the same decay mode, which is when the modes are worth showing. */
export function usedSeveralDecays(runs: RunOverview[]): boolean {
  return new Set(runs.map((run) => run.decayMode)).size > 1
}

/**
 * How the charges of the beam were spread after every run: runs from left to right, charge from
 * the bottom up, and the darker or lighter a cell the more particles had that charge after that
 * run. Under it, where the runs did not all decay the same way, a strip says which way each did.
 */
export function chargesOverRuns(
  runs: RunOverview[],
  theme: ChartTheme,
  shownRun?: number,
): ChartOption {
  const shared = frame(theme)
  const columns = columnsOf(runs)
  const names = columns.map(nameOf)
  const bins = chargeBins(columns[0]?.counts.length ?? 0)
  const withDecays = usedSeveralDecays(runs)
  const most = Math.max(1, ...columns.flatMap((column) => column.counts))
  const shown = columns.findIndex(
    (column) => shownRun !== undefined && column.from <= shownRun && shownRun <= column.to,
  )
  // The strip of decay modes takes its colours from the series colours after the first, which
  // is too close to the blue of the heat map above it.
  const modeColors = theme.series.slice(1, 1 + MODES.length)

  const columnAxis = {
    ...shared.axis,
    type: 'category' as const,
    data: names,
    splitLine: { show: false },
  }
  return {
    // Both grids begin and end at the same place, so that a column of the strip is under the
    // column of the heat map it belongs to. The room on the left is for the charges.
    grid: [
      { left: 36, right: 16, top: 44, bottom: withDecays ? 76 : 44 },
      ...(withDecays ? [{ left: 36, right: 16, height: 12, bottom: 40 }] : []),
    ],
    tooltip: {
      ...shared.tooltip,
      trigger: 'item',
      formatter: (cell) => {
        const { seriesId, value } = cell as unknown as { seriesId: string; value: number[] }
        const column = columns[value[0]]
        const which = column.from === column.to ? `Run ${column.from}` : `Runs ${nameOf(column)}`
        return seriesId === 'decay'
          ? `${which}<br/>Decay: ${DECAYS[column.decay].label.toLowerCase()}`
          : `${which}<br/>Charge ${bins[value[1]]}<br/>${figure(value[2])} particles`
      },
    },
    xAxis: [
      // With the strip under it there is no room for the name of the axis, which the strip's own
      // tooltip and the text above the chart make up for. The name is cleared, not left out: a
      // chart merges a new option into the one before, and would keep the name it had.
      withDecays
        ? { ...columnAxis, name: '' }
        : { ...columnAxis, name: 'Run', nameLocation: 'middle' as const, nameGap: 22 },
      ...(withDecays ? [{ ...columnAxis, gridIndex: 1, show: false }] : []),
    ],
    yAxis: [
      {
        ...shared.axis,
        type: 'category',
        data: bins,
        axisLabel: { ...shared.axis.axisLabel, formatter: (bin: string) => bin.split(' ')[0] },
        splitLine: { show: false },
      },
      ...(withDecays
        ? [{ type: 'category' as const, gridIndex: 1, data: ['Decay'], show: false }]
        : []),
    ],
    visualMap: [
      {
        // One hue, from the background to its lightest or darkest: more particles, more colour.
        type: 'continuous',
        seriesIndex: 0,
        min: 0,
        max: most,
        orient: 'horizontal',
        top: 0,
        // Room for the 0 that stands in front of the bar.
        left: 14,
        itemHeight: 110,
        itemWidth: 10,
        calculable: false,
        text: [`${figure(Math.round(most))} particles`, '0'],
        textStyle: { color: theme.ink, fontSize: 11 },
        inRange: { color: [theme.surface, ...theme.ramp] },
      },
      ...(withDecays
        ? [
            {
              type: 'piecewise' as const,
              seriesIndex: 1,
              orient: 'horizontal' as const,
              bottom: 0,
              left: 0,
              itemWidth: 12,
              itemHeight: 8,
              textStyle: { color: theme.ink, fontSize: 11 },
              pieces: MODES.map((mode, index) => ({
                value: index,
                label: DECAYS[mode].label,
                color: modeColors[index],
              })),
            },
          ]
        : []),
    ],
    series: [
      {
        type: 'heatmap',
        id: 'charges',
        name: 'Particles',
        data: columns.flatMap((column, at) => column.counts.map((count, bin) => [at, bin, count])),
        emphasis: { disabled: true },
        animation: false,
        // All of it at once. Drawn a part at a time, as the library does with many cells, a chart
        // that is drawn again with every run would never be seen whole.
        progressive: 0,
        // A thin upright line at the run whose particles and collisions are shown. Following the
        // latest run there is none, said in so many words: this series keeps its id from one
        // option to the next, so the chart merges it, and would keep a line that is left out.
        markLine:
          shown >= 0
            ? {
                silent: true,
                symbol: 'none',
                animation: false,
                label: { show: false },
                lineStyle: { color: theme.text, width: 1, type: 'dashed' as const },
                data: [{ xAxis: names[shown] }],
              }
            : { data: [] },
      },
      ...(withDecays
        ? [
            {
              type: 'heatmap' as const,
              id: 'decay',
              name: 'Decay',
              xAxisIndex: 1,
              yAxisIndex: 1,
              data: columns.map((column, at) => [at, 0, MODES.indexOf(column.decay)]),
              emphasis: { disabled: true },
              animation: false,
              progressive: 0,
            },
          ]
        : []),
    ],
  }
}
