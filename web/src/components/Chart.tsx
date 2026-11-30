import { BarChart, HeatmapChart, LineChart, ScatterChart } from 'echarts/charts'
import {
  GridComponent,
  LegendComponent,
  MarkLineComponent,
  TooltipComponent,
  VisualMapComponent,
} from 'echarts/components'
import { type ECharts, init, use as register } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { useEffect, useRef } from 'react'
import type { ChartOption } from './chart-theme'

// Only the kinds of chart and the parts that are used are taken from the library.
register([
  LineChart,
  BarChart,
  ScatterChart,
  HeatmapChart,
  GridComponent,
  LegendComponent,
  MarkLineComponent,
  TooltipComponent,
  VisualMapComponent,
  CanvasRenderer,
])

type ChartProps = {
  /** What the chart shows, in the library's own terms. */
  option: ChartOption
  /** What the chart shows, in words, for whoever cannot see it. */
  label: string
  /**
   * Called when the plot is clicked, with where on the horizontal axis that was. A chart that is
   * given this shows that it can be clicked.
   */
  onPick?: (x: number) => void
  className?: string
}

/** Draws a chart, and draws it again when what it shows changes or it gets another size. */
export function Chart({ option, label, onPick, className = 'h-64' }: ChartProps) {
  const element = useRef<HTMLDivElement>(null)
  const chart = useRef<ECharts>(undefined)
  // The newest function to call, so that the chart is not made again when it changes.
  const picked = useRef(onPick)
  useEffect(() => {
    picked.current = onPick
  }, [onPick])

  useEffect(() => {
    const drawn = init(element.current)
    chart.current = drawn
    // A click anywhere in the plot counts, not only one that hits a line.
    drawn.getZr().on('click', (event) => {
      const at = [event.offsetX, event.offsetY]
      if (picked.current && drawn.containPixel({ gridIndex: 0 }, at)) {
        const [x] = drawn.convertFromPixel({ gridIndex: 0 }, at)
        picked.current(x)
      }
    })
    const resized = new ResizeObserver(() => drawn.resize())
    resized.observe(element.current!)
    return () => {
      resized.disconnect()
      drawn.dispose()
    }
  }, [])

  useEffect(() => {
    // Only what changed is drawn again, so that a chart that grows by a run does not flicker.
    // The series are the ones given, in the order given: one that is no longer among them goes.
    chart.current?.setOption(option, { lazyUpdate: true, replaceMerge: ['series'] })
  }, [option])

  return (
    <div
      ref={element}
      role="img"
      aria-label={label}
      className={`w-full ${onPick ? 'cursor-pointer' : ''} ${className}`}
    />
  )
}
