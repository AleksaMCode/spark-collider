import type { Locator, Page } from '@playwright/test'
import { expect, test } from './fixtures'

/** Where the plot of the heat map is in its chart, as heatmap.ts sets it without the strip. */
const GRID = { left: 36, right: 16, top: 44, bottom: 44 }

type Rgb = [number, number, number]

/** A colour of the page's theme as the browser paints it, as red, green and blue. */
function themeColor(page: Page, property: string): Promise<Rgb> {
  return page.evaluate((name) => {
    const written = getComputedStyle(document.documentElement).getPropertyValue(name).trim()
    const canvas = document.createElement('canvas')
    canvas.width = 1
    canvas.height = 1
    const paint = canvas.getContext('2d')!
    paint.fillStyle = written
    paint.fillRect(0, 0, 1, 1)
    const [red, green, blue] = paint.getImageData(0, 0, 1, 1).data
    return [red, green, blue] as Rgb
  }, property)
}

/**
 * The colour a chart shows at a point of it, given from its top left corner. A chart is drawn on
 * several canvases on top of each other; the colour is that of the topmost one painted there.
 */
function colorAt(chart: Locator, x: number, y: number): Promise<Rgb | undefined> {
  return chart.evaluate(
    (element, [atX, atY]) => {
      const canvases = Array.from(element.querySelectorAll('canvas')).reverse()
      for (const canvas of canvases) {
        const scale = canvas.width / canvas.clientWidth
        const pixel = canvas
          .getContext('2d')!
          .getImageData(Math.round(atX * scale), Math.round(atY * scale), 1, 1).data
        if (pixel[3] > 0) {
          return [pixel[0], pixel[1], pixel[2]] as Rgb
        }
      }
      return undefined
    },
    [x, y],
  )
}

test('the cells of the heat map without particles are in the colour of the background', async ({
  page,
  api,
  seeds,
}) => {
  // A run, and a range of charge, that no particle of the seed with twelve runs ended up in.
  const runs = await api.runs(seeds.long)
  const bins = runs[0].chargeHistogram.length
  const empty = runs
    .flatMap((run, column) => run.chargeHistogram.map((count, bin) => ({ column, bin, count })))
    .find(({ count }) => count === 0)
  expect(empty, 'a cell without particles').toBeDefined()

  await page.goto(`/simulations/${seeds.long}`)
  const chart = page.getByRole('img', { name: /^How the charges/ })
  await expect(chart.locator('canvas').first()).toBeVisible()
  const box = (await chart.boundingBox())!

  // The middle of that cell: runs from left to right, charge from the bottom up.
  const width = (box.width - GRID.left - GRID.right) / runs.length
  const height = (box.height - GRID.top - GRID.bottom) / bins
  const x = GRID.left + (empty!.column + 0.5) * width
  const y = box.height - GRID.bottom - (empty!.bin + 0.5) * height

  const background = await themeColor(page, '--popover')
  // A colour the chart cannot read is drawn black; the background is not.
  expect(background).not.toEqual([0, 0, 0])
  await expect
    .poll(async () => {
      const shown = await colorAt(chart, x, y)
      return shown?.every((channel, index) => Math.abs(channel - background[index]) <= 2)
    }, 'the empty cell has the colour of the background')
    .toBe(true)
})

/** What the ring shows at the moment, as an image. */
function ringNow(page: Page): Promise<string> {
  return page
    .getByRole('img', { name: /circling a ring/ })
    .evaluate((canvas) => (canvas as HTMLCanvasElement).toDataURL())
}

/** Whether the ring shows something else after a while than it does now. */
async function ringMoves(page: Page): Promise<boolean> {
  const before = await ringNow(page)
  await page.waitForTimeout(600)
  return (await ringNow(page)) !== before
}

test('the particles of the ring are drawn in the colours of their charge', async ({
  page,
  seeds,
}) => {
  // Standing still, so that what is looked at is the particles and nothing passing.
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await page.goto(`/simulations/${seeds.plain}`)
  const ring = page.getByRole('img', { name: /circling a ring/ })
  await expect(ring).toBeVisible()

  // The charge colours are blues: more blue in them than red. A colour the canvas cannot read
  // is painted black, which has neither, and the pipe the beam runs in is grey.
  const blue = () =>
    ring.evaluate((canvas) => {
      const drawn = canvas as HTMLCanvasElement
      const { data } = drawn.getContext('2d')!.getImageData(0, 0, drawn.width, drawn.height)
      let count = 0
      for (let at = 0; at < data.length; at += 4) {
        if (data[at + 3] > 0 && data[at + 2] - data[at] > 40) {
          count++
        }
      }
      return count
    })
  await expect.poll(blue, { message: 'pixels in a charge colour' }).toBeGreaterThan(200)
})

test('the ring stands still for whoever asks for less motion, also when asked while shown', async ({
  page,
  seeds,
}) => {
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await page.goto(`/simulations/${seeds.plain}`)
  await expect(page.getByRole('img', { name: /circling a ring/ })).toBeVisible()
  expect(await ringMoves(page), 'standing still').toBe(false)

  // Motion asked for again, while the ring is shown: it moves.
  await page.emulateMedia({ reducedMotion: 'no-preference' })
  await expect.poll(() => ringMoves(page), { message: 'moving' }).toBe(true)

  // And less motion again: it stands still at once.
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await expect.poll(() => ringMoves(page), { message: 'standing still again' }).toBe(false)
})
