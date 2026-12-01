import type {
  BarSeriesOption,
  HeatmapSeriesOption,
  LineSeriesOption,
  ScatterSeriesOption,
} from 'echarts/charts'
import type {
  GridComponentOption,
  LegendComponentOption,
  MarkLineComponentOption,
  TooltipComponentOption,
  VisualMapComponentOption,
} from 'echarts/components'
import type { ComposeOption } from 'echarts/core'

export type ChartOption = ComposeOption<
  | LineSeriesOption
  | BarSeriesOption
  | ScatterSeriesOption
  | HeatmapSeriesOption
  | GridComponentOption
  | LegendComponentOption
  | TooltipComponentOption
  | MarkLineComponentOption
  | VisualMapComponentOption
>

/** The colours the charts are drawn in, which differ between the light and the dark theme. */
export type ChartTheme = {
  /** The colours of the series, in the order they are given out. There are four. */
  series: string[]
  /** Text on the axes and in the legend. */
  ink: string
  /** The lines of the grid, which stay in the background. */
  grid: string
  /** The line of an axis. */
  axis: string
  /** What the chart is drawn on. */
  surface: string
  /** Text that has to stand out, as in a tooltip. */
  text: string
  /** The colours a charge is shown in, from a charge of 0 to a charge of 1. */
  ramp: string[]
}

/** Used where the page has no styles to read, as in tests. */
const FALLBACK: ChartTheme = {
  series: ['#3987e5', '#d95926', '#199e70', '#c98500'],
  ink: '#a3a199',
  grid: '#2c2c2a',
  axis: '#383835',
  surface: '#0a0a0a',
  text: '#f0efec',
  ramp: ['#184f95', '#256abf', '#3987e5', '#6da7ec', '#9ec5f4', '#cde2fb'],
}

/**
 * A colour as rgb(...), which the charts understand, however the page writes it. The page writes
 * some in ways the charts do not read, as oklch(...), and a chart takes a colour it cannot read
 * for black: in the heat map, which runs from the surface to the charge colours, the cells with
 * no particles were black. A canvas understands every colour the page does, so the colour is
 * painted on one and read back. Where nothing can be painted, as in tests, it stays as it is.
 */
function toRgb(color: string, paint: CanvasRenderingContext2D | null): string {
  if (!paint) {
    return color
  }
  paint.clearRect(0, 0, 1, 1)
  paint.fillStyle = color
  paint.fillRect(0, 0, 1, 1)
  const [red, green, blue, alpha] = paint.getImageData(0, 0, 1, 1).data
  return alpha === 255
    ? `rgb(${red}, ${green}, ${blue})`
    : `rgba(${red}, ${green}, ${blue}, ${Math.round((alpha / 255) * 100) / 100})`
}

/** Reads the colours of the charts from the theme the page is shown in. */
export function readChartTheme(): ChartTheme {
  const styles = getComputedStyle(document.documentElement)
  const canvas = document.createElement('canvas')
  canvas.width = 1
  canvas.height = 1
  const paint = canvas.getContext('2d', { willReadFrequently: true })
  const read = (name: string, fallback: string) =>
    toRgb(styles.getPropertyValue(name).trim() || fallback, paint)
  return {
    series: FALLBACK.series.map((fallback, slot) => read(`--chart-${slot + 1}`, fallback)),
    ink: read('--chart-ink', FALLBACK.ink),
    grid: read('--chart-grid', FALLBACK.grid),
    axis: read('--chart-axis', FALLBACK.axis),
    surface: read('--popover', FALLBACK.surface),
    text: read('--popover-foreground', FALLBACK.text),
    ramp: FALLBACK.ramp.map((fallback, step) => read(`--charge-${step}`, fallback)),
  }
}

/** What every chart shares: where the plot is, and how axes, legend and tooltip look. */
export function frame(theme: ChartTheme) {
  const axis = {
    axisLine: { lineStyle: { color: theme.axis } },
    axisTick: { show: false },
    axisLabel: { color: theme.ink, fontSize: 11 },
    nameTextStyle: { color: theme.ink, fontSize: 11 },
    splitLine: { lineStyle: { color: theme.grid } },
  }
  return {
    axis,
    grid: { left: 8, right: 16, top: 32, bottom: 28, containLabel: true },
    legend: {
      top: 0,
      left: 0,
      icon: 'roundRect',
      itemWidth: 12,
      itemHeight: 3,
      textStyle: { color: theme.ink, fontSize: 12 },
    },
    tooltip: {
      backgroundColor: theme.surface,
      borderColor: theme.axis,
      textStyle: { color: theme.text, fontSize: 12 },
    },
  } satisfies {
    axis: object
    grid: GridComponentOption
    legend: LegendComponentOption
    tooltip: TooltipComponentOption
  }
}
