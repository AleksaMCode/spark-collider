import { readFile } from 'node:fs/promises'
import { expect, shortName, test } from './fixtures'

test('the runs are listed in a table, from which one is chosen', async ({ page, seeds }) => {
  await page.goto(`/simulations/${seeds.long}`)
  await expect(page.getByText('Showing the latest run, run 12.')).toBeVisible()
  // Closed until it is asked for.
  await expect(page.getByRole('columnheader', { name: 'Mean charge' })).toBeHidden()

  await page.getByRole('button', { name: 'Table of runs' }).click()

  // The newest run first, which is the one that is shown.
  const rows = page.getByRole('row')
  await expect(rows).toHaveCount(1 + 12)
  await expect(rows.nth(1).getByRole('cell').first()).toHaveText('12')
  await expect(rows.nth(1)).toHaveAttribute('aria-current', 'true')
  await expect(page.getByText('12 runs', { exact: true })).toBeVisible()

  await page.getByRole('button', { name: 'Show run 3', exact: true }).click()
  await expect(page.getByText('Showing run 3 of 12.')).toBeVisible()
  await expect(rows.nth(10)).toHaveAttribute('aria-current', 'true')
})

test('the runs are downloaded as a file the server makes', async ({ page, api, seeds }) => {
  await page.goto(`/simulations/${seeds.long}`)
  await expect(page.getByText('Showing the latest run, run 12.')).toBeVisible()

  const [download] = await Promise.all([
    page.waitForEvent('download'),
    page.getByRole('link', { name: 'Download as CSV' }).click(),
  ])

  // Called by the simulation, as the server says, and still on its page.
  expect(download.suggestedFilename()).toMatch(
    new RegExp(`^[a-z0-9-]+-${shortName(seeds.long)}-runs\\.csv$`),
  )
  await expect(page).toHaveURL(new RegExp(`/simulations/${seeds.long}$`))
  const lines = (await readFile(await download.path(), 'utf8')).trimEnd().split('\r\n')
  expect(lines).toHaveLength(1 + 12)
  expect(lines[0]).toMatch(
    /^run,mean_charge,mean_energy,max_energy,total_energy,particle_count,decay_mode,duration_ms,completed_at,charge_bin_1,/,
  )
  // Every line is a run as the API has it, with its numbers in full.
  const runs = await api.runs(seeds.long)
  const columns = lines[0].split(',').length
  runs.forEach((run, index) => {
    const values = lines[index + 1].split(',')
    expect(values).toHaveLength(columns)
    expect(Number(values[0])).toBe(run.run)
    expect(Number(values[1])).toBe(run.meanCharge)
    expect(Number(values[2])).toBe(run.meanEnergy)
    expect(values[6]).toBe(run.decayMode)
    expect(values.slice(9).map(Number)).toEqual(run.chargeHistogram)
  })
})
