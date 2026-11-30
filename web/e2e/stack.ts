import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { DockerComposeEnvironment, Wait } from 'testcontainers'

/** The folder of the project, where compose.yaml and the version files are. */
const ROOT = fileURLToPath(new URL('../..', import.meta.url))

/** The contents of a file of the project that holds a version, as "make up-all" passes them on. */
function version(file: string): string {
  return readFileSync(`${ROOT}/${file}`, 'utf8').trim()
}

/**
 * A whole stack the tests run against: where its web interface is, the name of its Compose
 * project, by which its containers and network are named, and how to stop it.
 */
export type Stack = { url: string; project: string; stop: () => Promise<void> }

/**
 * Starts everything "make up-all" starts, from the same compose.yaml: the database, the storage,
 * the server and the web interface behind nginx. It is a stack of its own, beside any other:
 *
 * - Its own project name, so its own containers, network and volumes, and an empty database.
 * - Ports this machine picks, so nothing clashes with a stack that is already running.
 * - Its own credentials, which nothing outside it uses.
 *
 * The images are built first, from the code as it is: the tests are of that code, not of an
 * image built some time before. Docker's cache makes that quick when nothing changed.
 */
export async function startStack(): Promise<Stack> {
  const project = `spark-collider-e2e-${process.pid}`
  const started = await new DockerComposeEnvironment(ROOT, 'compose.yaml')
    .withProjectName(project)
    .withProfiles('app')
    .withBuild()
    .withEnvironment({
      JAVA_VERSION: version('.java-version'),
      NODE_VERSION: version('web/.node-version'),
      NGINX_VERSION: version('.nginx-version'),
      POSTGRES_VERSION: version('.postgres-version'),
      SILO_VERSION: version('.silo-version'),
      DB_USER: 'collider',
      DB_PASSWORD: 'end-to-end-tests',
      S3_ACCESS_KEY: 'collider',
      S3_SECRET_KEY: 'end-to-end-tests',
      // Port 0: this machine picks a free one.
      DB_PORT: '0',
      S3_PORT: '0',
      S3_CONSOLE_PORT: '0',
      SERVER_PORT: '0',
      WEB_PORT: '0',
      // Simulations the tests start do not wait for each other's turn.
      SIMULATION_MAX_CONCURRENT: '3',
    })
    .withWaitStrategy('silo-init-1', Wait.forOneShotStartup())
    .withWaitStrategy('api-1', Wait.forHealthCheck())
    .withWaitStrategy('web-1', Wait.forHealthCheck())
    // Building the images the first time takes several minutes.
    .withStartupTimeout(15 * 60_000)
    .up()
  const web = started.getContainer('web-1')
  return {
    url: `http://${web.getHost()}:${web.getMappedPort(8080)}`,
    project,
    stop: async () => {
      await started.down({ removeVolumes: true })
    },
  }
}
