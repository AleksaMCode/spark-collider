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
 *
 * If making them fails, the ones made so far are removed again before the failure is passed on,
 * as no teardown would know of them: on a stack that was given, they would be left behind.
 */
export async function makeSeeds(api: Api): Promise<Seeds> {
  const made: string[] = []
  const create = async (changes: Parameters<typeof smallSpec>[0]) => {
    const { id } = await api.create(smallSpec(changes))
    made.push(id)
    return id
  }

  try {
    const paused: string[] = []
    for (let count = 0; count <= PAGE; count++) {
      const id = await create({ runs: 1000 })
      await api.stop(id)
      paused.push(id)
    }

    // All three are asked for at once; if one fails, the others are still waited for, so that
    // every one that was made is known before anything is removed.
    const finished = await Promise.allSettled([
      create({ runs: 5 }),
      create({ runs: 5, beamSize: 80, decay: { type: 'MIXED', fluctuationRate: 0.1 } }),
      create({ runs: 12 }),
    ])
    const [plain, mixed, long] = finished.map((result) => {
      if (result.status === 'rejected') {
        throw result.reason
      }
      return result.value
    })
    await Promise.all([
      ...[plain, mixed, long].map((id) => api.until(id, ['FINISHED'])),
      ...paused.map((id) => api.until(id, ['STOPPED'])),
    ])
    return { plain, mixed, long, paused }
  } catch (failure) {
    // Every one is tried, whatever happens to the others. What cannot be removed is said too,
    // so that it is known what was left behind, but it does not hide why the seeds could not be
    // made: that stays the error, and is the cause of the one that says both.
    const removals = await Promise.allSettled(made.map((id) => api.discard(id)))
    const left = removals.flatMap((removal, index) =>
      removal.status === 'rejected' ? [{ id: made[index], why: removal.reason as unknown }] : [],
    )
    if (left.length === 0) {
      throw failure
    }
    throw new AggregateError(
      [failure, ...left.map(({ why }) => why)],
      `The seeds could not be made (${messageOf(failure)}), and ${left.length} of the ` +
        `simulations made for them could not be removed: ` +
        left.map(({ id, why }) => `${id} (${messageOf(why)})`).join(', '),
      { cause: failure },
    )
  }
}

/** What went wrong, in words. */
function messageOf(failure: unknown): string {
  return failure instanceof Error ? failure.message : String(failure)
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
