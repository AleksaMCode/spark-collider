import type { RunOverview, SimulationSpec } from '@/api/generated/types.gen'
import { type ChartOption, type ChartTheme, frame } from '@/components/chart-theme'
import { figure } from '../detail/charts'
import { BEAM, DECAYS, RUNS, SCALING, SOURCES } from '../form/settings'

/** The most simulations that are compared at a time: one for each colour a line can have. */
export const MOST = 4

/** The ids named in the address of the comparison: each once, and no more than can be shown. */
export function idsFrom(parameter: string | null): string[] {
  const ids = (parameter ?? '')
    .split(',')
    .map((id) => id.trim())
    .filter((id) => id !== '')
  return [...new Set(ids)].slice(0, MOST)
}

/** The address of the comparison of the simulations with the given ids. */
export function comparisonOf(ids: string[]): string {
  return `/compare?ids=${ids.slice(0, MOST).join(',')}`
}

/** What each setting is called, by where it is in the settings. */
const NAMES: Record<string, string> = {
  ...Object.fromEntries(
    [
      ...BEAM.fields,
      ...RUNS.fields,
      ...SCALING.fields,
      ...Object.values(SOURCES).flatMap((source) => source.fields),
      ...Object.values(DECAYS).flatMap((decay) => decay.fields),
    ].map((field) => [field.name, field.label]),
  ),
  'decay.type': 'Decay',
  'source.type': 'First beam',
  selection: 'Selection',
}

/** Every setting of a simulation, under where it is in the settings: `scaling.k1` for example. */
function flatten(settings: object, prefix = ''): Record<string, string> {
  const flat: Record<string, string> = {}
  for (const [key, value] of Object.entries(settings)) {
    if (typeof value === 'object' && value !== null) {
      Object.assign(flat, flatten(value, `${prefix}${key}.`))
    } else {
      flat[prefix + key] =
        typeof value === 'string' ? value.toLowerCase().replace('_', ' ') : String(value)
    }
  }
  return flat
}

/** A setting, with its value in each of the simulations; a dash where a simulation has no such. */
export type SettingRow = { name: string; values: string[] }

/**
 * The settings in which simulations differ, in the order of the form. That is what a comparison
 * is for: seeing what a setting does needs knowing which settings were not the same.
 */
export function differences(specs: SimulationSpec[]): SettingRow[] {
  const flat = specs.map((spec) => flatten(spec))
  const order = Object.keys(NAMES)
  const keys = [...new Set(flat.flatMap((settings) => Object.keys(settings)))].sort(
    (a, b) => order.indexOf(a) - order.indexOf(b),
  )
  return keys
    .map((key) => ({
      name: NAMES[key] ?? key,
      values: flat.map((settings) => settings[key] ?? '–'),
    }))
    .filter((row) => new Set(row.values).size > 1)
}

/**
 * A simulation as a chart of the comparison draws it: its whole id, the name it is shown by,
 * its colour and its runs. The name is short, and two simulations can have the same one.
 */
export type Compared = { id: string; name: string; color: string; runs: RunOverview[] }

/**
 * One value of every run of each simulation, as a line for each, over the number of the run.
 * A value that a run does not have leaves a gap in its line.
 */
export function overlay(
  compared: Compared[],
  value: (run: RunOverview) => number | null | undefined,
  theme: ChartTheme,
  axis: { lowest?: number; highest?: number; unit?: string } = {},
): ChartOption {
  const shared = frame(theme)
  const written = (amount: number) =>
    axis.unit ? `${figure(amount)} ${axis.unit}` : figure(amount)
  return {
    grid: { ...shared.grid, top: 56 },
    // In the order of the table above the charts, whichever simulation was fetched first.
    legend: { ...shared.legend, data: compared.map(({ name }) => name) },
    tooltip: {
      ...shared.tooltip,
      trigger: 'axis',
      valueFormatter: (amount) =>
        Number.isFinite(Number(amount)) ? written(Number(amount)) : 'not known',
    },
    xAxis: {
      ...shared.axis,
      type: 'value',
      name: 'Run',
      nameLocation: 'middle',
      nameGap: 22,
      minInterval: 1,
      min: 1,
      max: (range: { max: number }) => Math.max(range.max, 2),
      splitLine: { show: false },
    },
    yAxis: {
      ...shared.axis,
      type: 'value',
      min: axis.lowest,
      max: axis.highest,
      scale: axis.lowest === undefined,
      axisLabel: { ...shared.axis.axisLabel, formatter: written },
    },
    series: compared.map(({ id, name, color, runs }) => ({
      type: 'line',
      // Its own line whatever the others are: simulations are fetched one after the other, and
      // a line must not take over what was drawn for another. The whole id, as two simulations
      // can have the same short name, and a chart refuses two lines with the same id.
      id,
      name,
      data: runs.map((run) => [run.run, value(run) ?? Number.NaN]),
      showSymbol: false,
      lineStyle: { width: 2, color },
      itemStyle: { color },
      emphasis: { disabled: true },
      animation: false,
    })),
  }
}
