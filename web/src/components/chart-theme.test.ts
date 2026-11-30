import { color } from 'echarts/core'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { readChartTheme } from './chart-theme'

/** The colours the page is written in, as a browser would compute them. */
const PAGE: Record<string, string> = {
  '--popover': 'oklch(1 0 0)',
  '--popover-foreground': 'oklch(0.145 0 0)',
  '--chart-1': '#2a78d6',
}

/** What a browser paints for a colour, as red, green, blue and opacity. */
const PAINTED: Record<string, number[]> = {
  'oklch(1 0 0)': [255, 255, 255, 255],
  'oklch(0.145 0 0)': [10, 10, 10, 255],
  '#2a78d6': [42, 120, 214, 255],
}

/** Lets a canvas paint, as a browser does: one colour at a time, read back as its pixel. */
function paintLikeABrowser() {
  let painted = [0, 0, 0, 0]
  const context = {
    fillStyle: '',
    clearRect: () => {
      painted = [0, 0, 0, 0]
    },
    fillRect() {
      painted = PAINTED[this.fillStyle] ?? [0, 0, 0, 255]
    },
    getImageData: () => ({ data: Uint8ClampedArray.from(painted) }),
  }
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(context as never)
}

function writePage() {
  for (const [name, value] of Object.entries(PAGE)) {
    document.documentElement.style.setProperty(name, value)
  }
}

afterEach(() => {
  vi.restoreAllMocks()
  for (const name of Object.keys(PAGE)) {
    document.documentElement.style.removeProperty(name)
  }
})

describe('the colours of the charts', () => {
  it('are written in a way the charts can read, however the page writes them', () => {
    writePage()
    paintLikeABrowser()

    const theme = readChartTheme()

    expect(theme.surface).toBe('rgb(255, 255, 255)')
    expect(theme.text).toBe('rgb(10, 10, 10)')
    expect(theme.series[0]).toBe('rgb(42, 120, 214)')
    // ECharts cannot read the colour as the page writes it, and can once it is converted.
    expect(color.parse(PAGE['--popover'])).toBeUndefined()
    expect(color.parse(theme.surface)).toEqual([255, 255, 255, 1])
  })

  it('stay as they are where nothing can be painted', () => {
    writePage()

    expect(readChartTheme().surface).toBe('oklch(1 0 0)')
  })
})
