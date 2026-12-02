import type { ApiError } from '../src/api/generated/types.gen'
import { smallSpec } from './api'
import { expect, test } from './fixtures'

test('a value only the server refuses is marked at its field, with what the server said', async ({
  page,
  api,
}) => {
  // The form only checks that a beam size is a whole number; the server wants at least 2.
  const refused = await api.tryToCreate(smallSpec({ beamSize: 1 }))
  expect(refused.status).toBe(400)
  const problem = (refused.body as ApiError).problems.find(({ field }) => field === 'spec.beamSize')
  expect(problem, 'the server names the beam size').toBeDefined()

  await page.goto('/simulations/new')
  await page.getByLabel('Beam size', { exact: true }).fill('1')
  await page.getByRole('button', { name: 'Create simulation' }).click()

  const beamSize = page.getByLabel('Beam size', { exact: true })
  await expect(beamSize).toHaveAttribute('aria-invalid', 'true')
  await expect(beamSize).toHaveAccessibleDescription(problem!.message)
  await expect(page.getByText('The simulation was not created')).toBeVisible()
  // Nothing was created, and the form is still there.
  await expect(page).toHaveURL(/\/simulations\/new$/)
})

test('a request with a value the API does not know is refused, as its description says', async ({
  api,
}) => {
  const spec = smallSpec()
  const answer = await api.tryToCreate({ ...spec, source: { ...spec.source, colour: 'blue' } })

  expect(answer.status).toBe(400)
  expect((answer.body as ApiError).problems.map(({ field }) => field)).toEqual([
    'spec.source.colour',
  ])
})
