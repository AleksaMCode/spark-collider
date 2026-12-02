import { expect, shortName, test } from './fixtures'

test('the list follows what another client does, and unticks a simulation it removes', async ({
  page,
  api,
  own,
}) => {
  await page.goto('/')
  await expect(page.getByText('Live', { exact: true })).toBeVisible()

  // Another client, here the API itself, creates a simulation: it is in the list at once.
  const { id } = await own.create({ runs: 1000 })
  const name = shortName(id)
  await expect(page.getByRole('link', { name, exact: true })).toBeVisible()

  await page.getByRole('checkbox', { name: `Compare simulation ${name}` }).check()
  await expect(page.getByRole('button', { name: 'Clear the 1 ticked' })).toBeVisible()

  // And removes it: it leaves the list, and is no longer ticked.
  await api.discard(id)

  await expect(page.getByRole('link', { name, exact: true })).toBeHidden()
  await expect(page.getByRole('button', { name: /^Clear/ })).toBeHidden()
})

test('simulations ticked in the list are compared', async ({ page, seeds }) => {
  await page.goto('/')
  await page.getByRole('radio', { name: 'Finished' }).click()

  for (const id of [seeds.plain, seeds.mixed]) {
    await page.getByRole('checkbox', { name: `Compare simulation ${shortName(id)}` }).check()
  }
  await page.getByRole('link', { name: 'Compare 2' }).click()

  await expect(page.getByRole('heading', { name: 'Compare simulations' })).toBeVisible()
  await expect(page).toHaveURL(new RegExp(`ids=${seeds.plain},${seeds.mixed}`))
  // They differ in their beam size, and each is a line of the charts.
  await expect(page.getByRole('cell', { name: 'Beam size' })).toBeVisible()
  await expect(
    page
      .getByRole('img', { name: /^Mean charge after each run/ })
      .locator('canvas')
      .first(),
  ).toBeVisible()
})

test('the list is shown a page at a time, and filtered by status', async ({ page }) => {
  await page.goto('/')

  await page.getByRole('radio', { name: 'Paused' }).click()

  // More paused simulations than a page holds, made before the tests.
  await expect(page.getByText(/^Page 1 of [2-9]$/)).toBeVisible()
  const rows = page.getByRole('row')
  // The header and a full page.
  await expect(rows).toHaveCount(21)
  const statuses = await rows
    .locator('td')
    .filter({ hasText: /^(Stopped|Interrupted)$/ })
    .count()
  expect(statuses).toBe(20)

  await page.getByRole('button', { name: 'Next page' }).click()

  await expect(page.getByText(/^Page 2 of [2-9]$/)).toBeVisible()
  expect(await rows.count()).toBeGreaterThan(1)

  await page.getByRole('button', { name: 'Previous page' }).click()
  await expect(page.getByText(/^Page 1 of [2-9]$/)).toBeVisible()
})

test('a simulation is stopped, continued and removed from its row of the list', async ({
  page,
  own,
}) => {
  // Far more runs than it completes while the test goes on.
  const { id } = await own.create({ runs: 100_000 })
  const name = shortName(id)
  await page.goto('/')
  const row = page.getByRole('row').filter({ has: page.getByRole('link', { name, exact: true }) })

  // It waits or runs, so it can only be stopped.
  await expect(row.getByRole('button', { name: `Remove simulation ${name}` })).toBeHidden()
  await row.getByRole('button', { name: `Stop simulation ${name}` }).click()
  await expect(row.getByText('Stopped', { exact: true })).toBeVisible()

  // Stopped, it can be continued, without saying how far.
  await row.getByRole('button', { name: `Continue simulation ${name}` }).click()
  await expect(row.getByText(/^(Queued|Running)$/)).toBeVisible()

  await row.getByRole('button', { name: `Stop simulation ${name}` }).click()
  await expect(row.getByText('Stopped', { exact: true })).toBeVisible()

  // And removed, after being asked whether that is meant.
  await row.getByRole('button', { name: `Remove simulation ${name}` }).click()
  const question = page.getByRole('alertdialog')
  await expect(question).toContainText(`Remove simulation ${name}?`)
  await question.getByRole('button', { name: 'Remove simulation' }).click()

  // While the question is open the rest of the page counts as hidden, so the question has to be
  // gone before the row can be said to be.
  await expect(question).toBeHidden()
  await expect(page.getByRole('link', { name, exact: true })).toBeHidden()
})

test('a simulation is made with the settings of another, from its row of the list', async ({
  page,
  api,
  seeds,
  own,
}) => {
  const copied = (await api.get(seeds.mixed)).spec
  const name = shortName(seeds.mixed)
  await page.goto('/')
  await page.getByRole('radio', { name: 'Finished' }).click()

  await page.getByRole('link', { name: `New simulation with the settings of ${name}` }).click()

  // The form starts with the settings of that simulation, and says so.
  await expect(page.getByRole('heading', { name: 'New simulation' })).toBeVisible()
  await expect(page.getByText(/^It starts with the settings of simulation/)).toContainText(name)
  await expect(page.getByLabel('Beam size')).toHaveValue(String(copied.beamSize))
  await expect(page.getByLabel('Mode')).toHaveValue(copied.decay.type)

  // One setting is changed, and the simulation created.
  await page.getByLabel('Random seed').fill(String(copied.seed + 1))
  await page.getByRole('button', { name: 'Create simulation' }).click()
  await expect(page).toHaveURL(/\/simulations\/[0-9a-f-]{36}$/)
  const id = new URL(page.url()).pathname.split('/').at(-1)!
  own.keep(id)

  // It has the settings of the other, but for what was changed.
  expect((await api.get(id)).spec).toEqual({ ...copied, seed: copied.seed + 1 })
})
