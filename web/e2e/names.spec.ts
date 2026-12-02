import { expect, shortName, test } from './fixtures'

test('a simulation is given a name when it is created, and another on its page', async ({
  page,
  api,
  own,
}) => {
  await page.goto('/simulations/new')
  await page.getByLabel('Name', { exact: true }).fill('  First try ')
  await page.getByLabel('Runs', { exact: true }).fill('3')
  await page.getByLabel('Crossings per run').fill('5')
  await page.getByRole('button', { name: 'Create simulation' }).click()

  // The form opens the new simulation, under its name, without the spaces around it.
  await expect(page).toHaveURL(/\/simulations\/[0-9a-f-]{36}$/)
  const id = new URL(page.url()).pathname.split('/').at(-1)!
  own.keep(id)
  const short = shortName(id)
  await expect(page.getByRole('heading', { name: `First try ${short}` })).toBeVisible()
  expect((await api.get(id)).name).toBe('First try')

  // It is called something else on its page.
  await page.getByRole('button', { name: 'Rename' }).click()
  const field = page.getByRole('textbox', { name: 'Name of the simulation' })
  await expect(field).toHaveValue('First try')
  await field.fill('Second try')
  await page.getByRole('button', { name: 'Save' }).click()

  await expect(page.getByRole('heading', { name: `Second try ${short}` })).toBeVisible()
  expect((await api.get(id)).name).toBe('Second try')

  // The list shows it under that name.
  await page.getByRole('link', { name: 'Simulations', exact: true }).click()
  const row = page
    .getByRole('row')
    .filter({ has: page.getByRole('link', { name: short, exact: true }) })
  await expect(row.getByRole('cell', { name: 'Second try', exact: true })).toBeVisible()
})

test('a name given somewhere else shows at once, and is taken away again', async ({
  page,
  api,
  own,
}) => {
  // Long enough to still be running while it is renamed.
  const { id } = await own.create({ runs: 100_000 })
  const short = shortName(id)
  await page.goto(`/simulations/${id}`)
  await expect(page.getByRole('heading', { name: `Simulation ${short}` })).toBeVisible()
  await expect(page.getByText('Live', { exact: true })).toBeVisible()

  // Another client, here the API itself, names it while it runs: the page follows.
  await api.rename(id, 'Named while running')
  await expect(page.getByRole('heading', { name: `Named while running ${short}` })).toBeVisible()

  // It keeps that name as it goes on: progress does not put back the name it started with.
  const before = (await api.get(id)).completedRuns
  await expect.poll(async () => (await api.get(id)).completedRuns).toBeGreaterThan(before)
  expect((await api.get(id)).name).toBe('Named while running')
  await expect(page.getByRole('heading', { name: `Named while running ${short}` })).toBeVisible()

  // Emptied on the page, it has no name again.
  await page.getByRole('button', { name: 'Rename' }).click()
  await page.getByRole('textbox', { name: 'Name of the simulation' }).fill('')
  await page.getByRole('button', { name: 'Save' }).click()

  await expect(page.getByRole('heading', { name: `Simulation ${short}` })).toBeVisible()
  expect((await api.get(id)).name ?? null).toBeNull()
})
