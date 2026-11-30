import { type Api, smallSpec } from './api'

/**
 * The simulations every test can look at, made before the first test. They are only looked at: a
 * test that stops, continues or removes a simulation makes its own.
 */
export type Seeds = {
  /** Five runs, every one decayed the same way: no strip of decays under the heat map. */
  plain: string
  /** Mixed decays and another beam size: a strip of decays, and settings that differ from plain. */
  mixed: string
  /** Twelve runs, each a column of its own in the heat map, for choosing runs. */
  long: string
  /** More stopped simulations than a page of the list holds, for the pages and the filters. */
  paused: string[]
}

/** Where the global setup leaves the seeds for the tests. */
export const SEEDS_VARIABLE = 'E2E_SEEDS'

/** How many simulations a page of the list holds, and so how many make a second page. */
const PAGE = 20

/**
 * Makes the seeds, and waits until the finished ones have finished and the paused ones stopped.
 *
 * The paused ones are made first, so that the finished ones are the newest and on the first page
 * of the list. They are long, and stopped at once, so they take the server's time from nothing:
 * one that is waiting stops at once, one that runs after the run it is in.
 */
export async function makeSeeds(api: Api): Promise<Seeds> {
  const paused: string[] = []
  for (let made = 0; made <= PAGE; made++) {
    const { id } = await api.create(smallSpec({ runs: 1000 }))
    await api.stop(id)
    paused.push(id)
  }

  const [plain, mixed, long] = await Promise.all([
    api.create(smallSpec({ runs: 5 })),
    api.create(
      smallSpec({ runs: 5, beamSize: 80, decay: { type: 'MIXED', fluctuationRate: 0.1 } }),
    ),
    api.create(smallSpec({ runs: 12 })),
  ])
  await Promise.all([
    ...[plain, mixed, long].map(({ id }) => api.until(id, ['FINISHED'])),
    ...paused.map((id) => api.until(id, ['STOPPED'])),
  ])
  return { plain: plain.id, mixed: mixed.id, long: long.id, paused }
}

/** Every simulation of the seeds. */
export function allOf(made: Seeds): string[] {
  return [made.plain, made.mixed, made.long, ...made.paused]
}

/** The seeds, as the global setup left them. */
export function seeds(): Seeds {
  const left = process.env[SEEDS_VARIABLE]
  if (!left) {
    throw new Error('There are no seeds: the tests are run without their global setup')
  }
  return JSON.parse(left) as Seeds
}
