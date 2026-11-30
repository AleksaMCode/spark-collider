import { expect, test } from './fixtures'

/** How the web interface writes a number of runs, as "1,000". */
const RUNS = new Intl.NumberFormat('en-US')

test('a running simulation is stopped, and continued to the run asked for', async ({
  page,
  api,
  own,
}) => {
  const { id } = await own.create({ runs: 1000 })
  await api.until(id, ['RUNNING'])
  await page.goto(`/simulations/${id}`)

  await page.getByRole('button', { name: 'Stop' }).click()

  // It finishes the run that is under way and saves the beam first, which is soon with a
  // small beam.
  await expect(page.getByText('Stopped', { exact: true })).toBeVisible({ timeout: 30_000 })
  const stopped = await api.get(id)
  expect(stopped.status).toBe('STOPPED')

  // Two runs more than it has done.
  const target = stopped.completedRuns + 2
  await page.getByLabel('Run until run').fill(String(target))
  await page.getByRole('button', { name: 'Continue' }).click()

  const written = RUNS.format(target)
  await expect(page.getByText(`${written} of ${written} runs`)).toBeVisible({ timeout: 60_000 })
  await expect(page.getByText('Finished', { exact: true })).toBeVisible()
  expect(await api.get(id)).toMatchObject({ status: 'FINISHED', completedRuns: target })
})

test('a simulation is removed only once that is confirmed', async ({ page, api, own }) => {
  const { id } = await own.create()
  await api.until(id, ['FINISHED'])
  await page.goto(`/simulations/${id}`)

  // Asked, and kept.
  await page.getByRole('button', { name: 'Remove' }).click()
  const dialog = page.getByRole('alertdialog')
  await expect(dialog).toContainText('This cannot be undone.')
  await dialog.getByRole('button', { name: 'Keep it' }).click()
  await expect(dialog).toBeHidden()
  expect((await api.get(id)).id).toBe(id)

  // Asked, and removed.
  await page.getByRole('button', { name: 'Remove' }).click()
  await page.getByRole('alertdialog').getByRole('button', { name: 'Remove simulation' }).click()

  await expect(page.getByRole('heading', { name: 'Simulations' })).toBeVisible()
  expect((await api.send('GET', `/api/simulations/${id}`)).status).toBe(404)
})
