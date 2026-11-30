import { BarChart, LineChart, ScatterChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import { type ECharts, init, use as register } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { useEffect, useRef } from 'react'
import type { ChartOption } from './chart-theme'

// Only the kinds of chart and the parts that are used are taken from the library.
register([
  LineChart,
  BarChart,
  ScatterChart,
  GridComponent,
  LegendComponent,
  TooltipComponent,
  CanvasRenderer,
])

type ChartProps = {
  /** What the chart shows, in the library's own terms. */
  option: ChartOption
  /** What the chart shows, in words, for whoever cannot see it. */
  label: string
  className?: string
}

/** Draws a chart, and draws it again when what it shows changes or it gets another size. */
export function Chart({ option, label, className = 'h-64' }: ChartProps) {
  const element = useRef<HTMLDivElement>(null)
  const chart = useRef<ECharts>(undefined)

  useEffect(() => {
    const drawn = init(element.current)
    chart.current = drawn
    const resized = new ResizeObserver(() => drawn.resize())
    resized.observe(element.current!)
    return () => {
      resized.disconnect()
      drawn.dispose()
    }
  }, [])

  useEffect(() => {
    // Only what changed is drawn again, so that a chart that grows by a run does not flicker.
    chart.current?.setOption(option, { lazyUpdate: true })
  }, [option])

  return <div ref={element} role="img" aria-label={label} className={`w-full ${className}`} />
}
