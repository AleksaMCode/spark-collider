import { expect, test } from './fixtures'

/** Where the plot of the heat map is in its canvas, as heatmap.ts sets it. */
const HEAT_MAP_LEFT = 36
const HEAT_MAP_RIGHT = 16

test('a run is chosen with the buttons and on the heat map, and the latest followed again', async ({
  page,
  seeds,
}) => {
  await page.goto(`/simulations/${seeds.long}`)
  await expect(page.getByText('Showing the latest run, run 12.')).toBeVisible()

  await page.getByRole('button', { name: 'Previous run' }).click()
  await expect(page.getByText('Showing run 11 of 12.')).toBeVisible()

  // A click in the first column of the heat map, which is run 1. On the chart itself, not on a
  // canvas in it: ECharts draws on several canvases on top of each other, and the one on top,
  // for what is hovered, takes the clicks.
  const heatMap = page.getByRole('img', { name: /^How the charges/ })
  const box = (await heatMap.boundingBox())!
  const column = (box.width - HEAT_MAP_LEFT - HEAT_MAP_RIGHT) / 12
  await heatMap.click({ position: { x: HEAT_MAP_LEFT + column / 2, y: box.height / 2 } })
  await expect(page.getByText('Showing run 1 of 12.')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Previous run' })).toBeDisabled()

  await page.getByRole('button', { name: 'Next run' }).click()
  await expect(page.getByText('Showing run 2 of 12.')).toBeVisible()

  await page.getByRole('button', { name: 'Follow the latest run' }).click()
  await expect(page.getByText('Showing the latest run, run 12.')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Next run' })).toBeDisabled()
})

test('the way the beam is looked at is kept when the page is loaded again', async ({
  page,
  seeds,
}) => {
  await page.goto(`/simulations/${seeds.plain}`)
  await expect(page.getByRole('radio', { name: 'Ring' })).toBeChecked()

  await page.getByRole('radio', { name: 'Collisions' }).click()
  await expect(page.getByRole('img', { name: /circling a ring/ })).toBeHidden()

  await page.reload()

  await expect(page.getByRole('radio', { name: 'Collisions' })).toBeChecked()
  await expect(page.getByRole('img', { name: /circling a ring/ })).toBeHidden()
})
