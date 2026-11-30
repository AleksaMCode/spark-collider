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
  await expect(page.getByRole('link', { name })).toBeVisible()

  await page.getByRole('checkbox', { name: `Compare simulation ${name}` }).check()
  await expect(page.getByRole('button', { name: 'Clear the 1 ticked' })).toBeVisible()

  // And removes it: it leaves the list, and is no longer ticked.
  await api.discard(id)

  await expect(page.getByRole('link', { name })).toBeHidden()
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
