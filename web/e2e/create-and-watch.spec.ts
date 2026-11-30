import { expect, figureNamed, readFigure, test } from './fixtures'

/** Types a setting of the form for a new simulation, in place of what is there. */
async function setting(page: import('@playwright/test').Page, label: string, value: string) {
  await page.getByLabel(label, { exact: true }).fill(value)
}

test('a simulation created with the form runs to its end on screen, as the server worked it out', async ({
  page,
  api,
  own,
}) => {
  await page.goto('/simulations/new')
  await setting(page, 'Beam size', '50')
  await setting(page, 'Seeds', '20')
  await setting(page, 'Partitions', '2')
  await setting(page, 'Runs', '3')
  await setting(page, 'Crossings per run', '5')

  await page.getByRole('button', { name: 'Create simulation' }).click()

  // The form opens the new simulation.
  await expect(page).toHaveURL(/\/simulations\/[0-9a-f-]{36}$/)
  const id = new URL(page.url()).pathname.split('/').at(-1)!
  own.keep(id)
  await expect(page.getByRole('heading', { name: `Simulation ${id.slice(0, 8)}` })).toBeVisible()
  await expect(page.getByText('Live', { exact: true })).toBeVisible()

  // It is followed to its end as it goes, without the page being loaded again.
  await expect(page.getByText('3 of 3 runs')).toBeVisible({ timeout: 60_000 })
  await expect(page.getByText('Finished', { exact: true }).first()).toBeVisible()

  // What is shown of the latest run is what the server reported for it.
  const latest = (await api.runs(id)).at(-1)!
  expect(latest.run).toBe(3)
  await expect(page.getByText('Showing the latest run, run 3.')).toBeVisible()
  const shown = async (name: string) => readFigure(await figureNamed(page, name).innerText())
  expect(await shown('Particles')).toBe(latest.particleCount)
  for (const [name, reported] of [
    ['Mean energy', latest.meanEnergy],
    ['Highest energy', latest.maxEnergy],
    ['Mean charge', latest.meanCharge],
  ] as const) {
    // Written with at most three decimals.
    expect(Math.abs((await shown(name)) - reported), name).toBeLessThanOrEqual(0.0005)
  }

  // The charts are drawn, in the browser's canvas.
  for (const chart of [/^Mean and highest energy/, /^Mean charge after each/, /^How the charges/]) {
    await expect(page.getByRole('img', { name: chart }).locator('canvas').first()).toBeVisible()
  }
})
