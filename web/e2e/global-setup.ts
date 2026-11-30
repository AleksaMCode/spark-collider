import { Api } from './api'
import { makeSeeds, SEEDS_VARIABLE } from './seeds'
import { startStack } from './stack'

/** Where the tests find the web interface. Set it to run them against a stack already running. */
export const BASE_URL_VARIABLE = 'E2E_BASE_URL'

/**
 * Before the first test: a stack to test, and the simulations every test can look at.
 *
 * Without E2E_BASE_URL a stack of its own is started in Docker, and removed after the last test,
 * with everything in it. With E2E_BASE_URL the tests use that stack, as "make up-all" starts it,
 * which is quicker while working on them; the seeds are then removed again afterwards.
 *
 * What is set here in the environment reaches the tests and the configuration they read.
 */
export default async function globalSetup(): Promise<() => Promise<void>> {
  const given = process.env[BASE_URL_VARIABLE]
  const stack = given ? undefined : await startStack()
  const url = given ?? stack!.url
  process.env[BASE_URL_VARIABLE] = url

  try {
    const api = new Api(url)
    await api.ready(120_000)
    const made = await makeSeeds(api)
    process.env[SEEDS_VARIABLE] = JSON.stringify(made)

    return async () => {
      if (stack) {
        await stack.stop()
      } else {
        await Promise.all(Object.values(made).map((id) => api.discard(id)))
      }
    }
  } catch (failure) {
    await stack?.stop()
    throw failure
  }
}
