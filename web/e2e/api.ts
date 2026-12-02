import type {
  ApiError,
  RunOverview,
  SimulationSpec,
  SimulationStatus,
  SimulationView,
} from '../src/api/generated/types.gen'

/**
 * The settings of a simulation that is over in seconds: a small beam, a few runs. A test changes
 * what it is about and leaves the rest.
 */
export function smallSpec(changes: Partial<SimulationSpec> = {}): SimulationSpec {
  return {
    beamSize: 50,
    numberOfSeeds: 20,
    partitions: 2,
    runs: 3,
    crossingsPerRun: 5,
    seed: 42,
    selection: 'ENERGY',
    decay: { type: 'IDENTICAL' },
    scaling: { k1: 0.5, k2: 0.5, k3: 1, c1: 15, c2: 15, collisionEnergy: 5.25 },
    source: { type: 'RANGED', minEnergy: 0, maxEnergy: 1, minCharge: 0, maxCharge: 1 },
    ...changes,
  }
}

/** Whether a simulation is waiting or running, and so cannot be removed. */
export function isActive(status: SimulationStatus): boolean {
  return status === 'QUEUED' || status === 'RUNNING'
}

/** An answer of the API, whatever its status. */
export type Answer<T> = { status: number; body: T }

/**
 * The API of the server, as the tests use it to prepare what they look at and to check what the
 * screen shows against it. It is asked through the same address as the web interface, as the
 * browser asks it.
 */
export class Api {
  private readonly base: string

  constructor(base: string) {
    this.base = base
  }

  /** Sends a request and gives the answer, whether or not it was a success. */
  async send<T>(method: string, path: string, body?: unknown): Promise<Answer<T>> {
    const response = await fetch(new URL(path, this.base), {
      method,
      headers: body === undefined ? {} : { 'Content-Type': 'application/json' },
      body: body === undefined ? undefined : JSON.stringify(body),
    })
    const text = await response.text()
    return { status: response.status, body: (text ? JSON.parse(text) : undefined) as T }
  }

  private async expect<T>(method: string, path: string, body?: unknown): Promise<T> {
    const answer = await this.send<T>(method, path, body)
    if (answer.status >= 300) {
      throw new Error(`${method} ${path} answered ${answer.status}: ${JSON.stringify(answer.body)}`)
    }
    return answer.body
  }

  /** Creates a simulation with the given settings, called as given if it is given a name. */
  create(spec: SimulationSpec, name?: string): Promise<SimulationView> {
    return this.expect('POST', '/api/simulations', { name, spec })
  }

  /**
   * Tries to create a simulation with the given settings, and gives what the server said, a
   * refusal included. The server names what it refuses by where it is in the request, so a
   * setting is named with "spec." in front of it.
   */
  tryToCreate(spec: unknown): Promise<Answer<SimulationView | ApiError>> {
    return this.send('POST', '/api/simulations', { spec })
  }

  /** Calls a simulation something else; nothing, for null. */
  rename(id: string, name: string | null): Promise<SimulationView> {
    return this.expect('PUT', `/api/simulations/${id}/name`, { name })
  }

  get(id: string): Promise<SimulationView> {
    return this.expect('GET', `/api/simulations/${id}`)
  }

  runs(id: string): Promise<RunOverview[]> {
    return this.expect('GET', `/api/simulations/${id}/runs`)
  }

  stop(id: string): Promise<SimulationView> {
    return this.expect('POST', `/api/simulations/${id}/stop`)
  }

  remove(id: string): Promise<void> {
    return this.expect('DELETE', `/api/simulations/${id}`)
  }

  /** Waits until the server answers at all, which it does once it is ready. */
  async ready(timeoutMs: number): Promise<void> {
    const until = Date.now() + timeoutMs
    for (;;) {
      try {
        if ((await this.send('GET', '/api/simulations?size=1')).status === 200) {
          return
        }
      } catch {
        // Not listening yet.
      }
      if (Date.now() > until) {
        throw new Error(`The API at ${this.base} did not answer within ${timeoutMs} ms`)
      }
      await new Promise((resolve) => setTimeout(resolve, 500))
    }
  }

  /** Waits until a simulation is in one of the given states, and gives it as it is then. */
  async until(id: string, statuses: SimulationStatus[], timeoutMs = 120_000) {
    const until = Date.now() + timeoutMs
    for (;;) {
      const simulation = await this.get(id)
      if (statuses.includes(simulation.status)) {
        return simulation
      }
      if (simulation.status === 'FAILED' && !statuses.includes('FAILED')) {
        throw new Error(`Simulation ${id} failed: ${simulation.error}`)
      }
      if (Date.now() > until) {
        throw new Error(`Simulation ${id} is ${simulation.status}, not ${statuses.join(' or ')}`)
      }
      await new Promise((resolve) => setTimeout(resolve, 250))
    }
  }

  /**
   * Removes a simulation, stopping it first if it is waiting or running. Gone already is fine,
   * and so is one that stopped by itself before it was told to. Anything else the server answers
   * fails, so that a simulation left behind does not go unnoticed.
   */
  async discard(id: string): Promise<void> {
    const path = `/api/simulations/${id}`
    const found = await this.send<SimulationView>('GET', path)
    if (found.status === 404) {
      return
    }
    expectAnswer(found, [200], `GET ${path}`)
    if (isActive(found.body.status)) {
      // 409: it is no longer waiting or running, as it finished in the meantime.
      expectAnswer(await this.send('POST', `${path}/stop`), [200, 409], `POST ${path}/stop`)
      await this.until(id, ['STOPPED', 'FINISHED', 'FAILED', 'INTERRUPTED'])
    }
    // 404: it was removed in the meantime.
    expectAnswer(await this.send('DELETE', path), [204, 404], `DELETE ${path}`)
  }
}

/** Fails unless the server answered with one of the statuses that are expected. */
function expectAnswer(answer: Answer<unknown>, expected: number[], request: string): void {
  if (!expected.includes(answer.status)) {
    throw new Error(
      `${request} answered ${answer.status}, not ${expected.join(' or ')}: ${JSON.stringify(answer.body)}`,
    )
  }
}
