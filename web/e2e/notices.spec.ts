import { expect, shortName, test } from './fixtures'

test('a notice says that a simulation finished, on another screen, and opens it', async ({
  page,
  own,
}) => {
  // A screen that shows no simulation, and follows none itself.
  await page.goto('/simulations/new')
  await expect(page.getByRole('heading', { name: 'New simulation' })).toBeVisible()

  // Another client, here the API itself, creates a small simulation, which runs to its end.
  const { id } = await own.create()
  const name = shortName(id)

  // Other tests end simulations too, each with a notice of its own: this is the one of ours.
  const notice = page.getByRole('listitem').filter({ hasText: `Simulation ${name} finished` })
  await expect(notice).toBeVisible({ timeout: 60_000 })
  await expect(notice).toContainText('It completed 3 of 3 runs.')

  await notice.getByRole('button', { name: 'Open' }).click()

  await expect(page).toHaveURL(new RegExp(`/simulations/${id}$`))
  await expect(page.getByRole('heading', { name: `Simulation ${name}` })).toBeVisible()
})
