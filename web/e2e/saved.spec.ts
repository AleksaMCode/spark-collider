import { expect, test } from './fixtures'

test('the page says when the beam was last saved, as it is saved', async ({ page, api, own }) => {
  // Long enough to still be running when its beam has been saved a few times.
  const { id } = await own.create({ runs: 100_000 })
  await page.goto(`/simulations/${id}`)
  await expect(page.getByText('Live', { exact: true })).toBeVisible()
  const line = page.getByRole('status').filter({ hasText: /^Beam / })

  // The beam is saved every few runs. The page is told so by the stream, and says after which.
  await expect(line).toContainText(/^Beam saved after run [\d,.]+, at /, { timeout: 60_000 })
  const first = await line.textContent()
  await expect(line).not.toHaveText(first!, { timeout: 60_000 })

  // The API says the same, and nothing of where the beam is kept.
  const answer = await api.send<Record<string, unknown>>('GET', `/api/simulations/${id}/snapshot`)
  expect(answer.status).toBe(200)
  expect(Object.keys(answer.body).sort()).toEqual(['particleCount', 'run', 'savedAt'])

  // Stopped, a simulation saves its beam after its last run: nothing would be done again.
  await api.stop(id)
  const stopped = await api.until(id, ['STOPPED'])
  await expect(line).toContainText(`Beam saved after run ${stopped.completedRuns.toLocaleString()}`)
  await expect(line).not.toContainText(/since|again/)
})
