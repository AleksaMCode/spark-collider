import { execFile } from 'node:child_process'
import { promisify } from 'node:util'
import { expect, shortName, test } from './fixtures'
import { PROJECT_VARIABLE } from './global-setup'

const run = promisify(execFile)

/** Runs a command of Docker, and gives what it wrote. */
async function docker(...command: string[]): Promise<string> {
  const { stdout } = await run('docker', command)
  return stdout.trim()
}

/** The address a container has in a network. */
function addressIn(container: string, network: string): Promise<string> {
  return docker(
    'inspect',
    '--format',
    `{{(index .NetworkSettings.Networks "${network}").IPAddress}}`,
    container,
  )
}

// This test stops the server, which every other test needs, so it runs on its own, after all
// of them; see the projects in playwright.config.ts. It only stops a stack the setup started.
test.skip(!process.env[PROJECT_VARIABLE], 'Only for a stack the tests started themselves')

test('the list is live again after the server was gone, and came back at another address', async ({
  page,
  api,
  own,
}) => {
  // The server takes a while to start again: the database, the storage, then Spark.
  test.setTimeout(300_000)
  const project = process.env[PROJECT_VARIABLE]!
  const server = `${project}-api-1`
  const network = `${project}_default`

  await page.goto('/')
  await expect(page.getByText('Live', { exact: true })).toBeVisible()
  const before = await addressIn(server, network)

  await docker('stop', '--time', '30', server)
  await expect(page.getByText('Not connected', { exact: true })).toBeVisible()

  // Another container takes the address the server had, so it comes back at another one, as it
  // does when Docker Compose makes it again. It does nothing else. Docker gives a container the
  // lowest address that is free, which is not the server's if a lower one was freed earlier, as
  // by this test when it is tried again: so containers are added until one has it.
  const holders: string[] = []
  try {
    for (let taken = false; !taken;) {
      expect(holders.length, 'containers started to take the address').toBeLessThan(10)
      const holder = await docker(
        'run',
        '--detach',
        '--rm',
        '--network',
        network,
        '--entrypoint',
        'sleep',
        'spark-collider-api:local',
        '600',
      )
      holders.push(holder)
      taken = (await addressIn(holder, network)) === before
    }
    await docker('start', server)
    expect(await addressIn(server, network), 'the server has another address').not.toBe(before)

    // nginx finds the server at its new address.
    await api.ready(180_000)

    // The page connects again by itself, and follows what happens from then on.
    await expect(page.getByText('Live', { exact: true })).toBeVisible({ timeout: 60_000 })
    const { id } = await own.create({ runs: 1000 })
    // nginx looks the address of the server up again every 10 seconds, each of its worker
    // processes by itself. When the server is back sooner than that, some requests still go to
    // the old address and fail, the one for the list among them. The page asks again as the
    // stream tells of the simulation, and has it once every worker has the new address.
    await expect(page.getByRole('link', { name: shortName(id), exact: true })).toBeVisible({
      timeout: 30_000,
    })
  } finally {
    await docker('rm', '--force', ...holders)
  }
})
