import { expect, shortName, test } from './fixtures'

test('a simulation opens straight from its address, and again when the page is loaded again', async ({
  page,
  seeds,
}) => {
  // nginx answers every address of a screen with the web interface, which finds the screen.
  await page.goto(`/simulations/${seeds.plain}`)
  const heading = page.getByRole('heading', { name: `Simulation ${shortName(seeds.plain)}` })
  await expect(heading).toBeVisible()
  await expect(page.getByText('5 of 5 runs')).toBeVisible()

  await page.reload()

  await expect(heading).toBeVisible()
  await expect(page.getByText('5 of 5 runs')).toBeVisible()
})

test('a comparison opens straight from its address', async ({ page, seeds }) => {
  await page.goto(`/compare?ids=${seeds.plain},${seeds.mixed}`)

  await expect(page.getByRole('heading', { name: 'Compare simulations' })).toBeVisible()
  for (const id of [seeds.plain, seeds.mixed]) {
    await expect(page.getByRole('link', { name: shortName(id) }).first()).toBeVisible()
  }
  // They differ in their beam size and their decay.
  await expect(page.getByRole('cell', { name: 'Beam size' })).toBeVisible()
})

test('a simulation that is not there says so', async ({ page }) => {
  await page.goto('/simulations/00000000-0000-4000-8000-000000000000')

  await expect(page.getByText('The simulation could not be loaded')).toBeVisible()
})

test('an address that is no screen says so, and leads to the simulations', async ({ page }) => {
  await page.goto('/no/such/screen')

  await expect(
    page.getByRole('heading', { name: 'There is nothing at this address' }),
  ).toBeVisible()
  await page.getByRole('link', { name: 'Go to the simulations' }).click()
  await expect(page.getByRole('heading', { name: 'Simulations' })).toBeVisible()
})
