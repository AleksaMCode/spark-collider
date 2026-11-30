import { type Api, smallSpec } from './api'

/**
 * The simulations every test can look at, made before the first test and finished by then. They
 * are only looked at: a test that stops, continues or removes a simulation makes its own.
 */
export type Seeds = {
  /** Every run decayed the same way: no strip of decays under the heat map. */
  plain: string
  /** Mixed decays and another beam size: a strip of decays, and settings that differ from plain. */
  mixed: string
  /** Twelve runs, enough for runs to be chosen and for heat map columns to stand for several. */
  long: string
}

/** Where the global setup leaves the seeds for the tests. */
export const SEEDS_VARIABLE = 'E2E_SEEDS'

/** Makes the seeds, all at once, and waits until every one has finished. */
export async function makeSeeds(api: Api): Promise<Seeds> {
  const [plain, mixed, long] = await Promise.all([
    api.create(smallSpec({ runs: 5 })),
    api.create(
      smallSpec({ runs: 5, beamSize: 80, decay: { type: 'MIXED', fluctuationRate: 0.1 } }),
    ),
    api.create(smallSpec({ runs: 12 })),
  ])
  await Promise.all([plain, mixed, long].map(({ id }) => api.until(id, ['FINISHED'])))
  return { plain: plain.id, mixed: mixed.id, long: long.id }
}

/** The seeds, as the global setup left them. */
export function seeds(): Seeds {
  const left = process.env[SEEDS_VARIABLE]
  if (!left) {
    throw new Error('There are no seeds: the tests are run without their global setup')
  }
  return JSON.parse(left) as Seeds
}
