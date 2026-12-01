import type {
  CollisionEvent,
  RunOverview,
  RunSummary,
  SimulationView,
} from '@/api/generated/types.gen'

/** The settings of the simulations the tests use. */
export const SPEC: SimulationView['spec'] = {
  beamSize: 2000,
  numberOfSeeds: 40,
  runs: 100,
  crossingsPerRun: 20,
  decay: { type: 'MIXED', fluctuationRate: 0.1 },
  scaling: { k1: 0.5, k2: 0.5, k3: 1, c1: 15, c2: 15, collisionEnergy: 5.25 },
  source: { type: 'RANGED', minEnergy: 0, maxEnergy: 1, minCharge: 0, maxCharge: 1 },
  selection: 'ENERGY',
  seed: 42,
  partitions: 8,
}

/** The id of the simulation with a number. */
export function idOf(number: number): string {
  return `${String(number).padStart(8, '0')}-0000-4000-8000-000000000000`
}

/** A running simulation that has completed 10 of its 100 runs, changed as asked. */
export function simulation(number: number, changes: Partial<SimulationView> = {}): SimulationView {
  return {
    id: idOf(number),
    status: 'RUNNING',
    completedRuns: 10,
    targetRuns: 100,
    spec: SPEC,
    createdAt: '2026-11-30T10:00:00Z',
    updatedAt: '2026-11-30T10:05:00Z',
    ...changes,
  }
}

/** The figures of a run. Its energies grow with its number, so that runs can be told apart. */
export function run(number: number, changes: Partial<RunOverview> = {}): RunOverview {
  return {
    run: number,
    particleCount: 2000,
    meanEnergy: number * 10,
    maxEnergy: number * 100,
    totalEnergy: number * 20_000,
    meanCharge: 0.5,
    chargeHistogram: [100, 300, 800, 600, 200],
    decayMode: 'IDENTICAL',
    durationMillis: 500,
    // A run completes every second.
    completedAt: new Date(Date.parse('2026-11-30T10:00:00Z') + number * 1000).toISOString(),
    ...changes,
  }
}

/** Everything a run reported, with a sample of two particles. */
export function summary(number: number): RunSummary {
  const { chargeHistogram, ...figures } = run(number)
  return {
    ...figures,
    chargeHistogram: { counts: chargeHistogram },
    sample: [
      { charge: 0.25, energy: number },
      { charge: 0.75, energy: number * 2 },
    ],
    exampleCollisions: [collision(3, number), collision(7, number + 1)],
  }
}

/**
 * A recorded collision of a particle of charge 0.8 with one of charge 0.2. The energy of the
 * first particle is the given one, so that collisions can be told apart.
 */
export function collision(crossing: number, energy: number): CollisionEvent {
  return {
    crossing,
    outcome: {
      first: { charge: 0.8, energy },
      second: { charge: 0.2, energy: 1 },
      firstSplit: 4.2,
      secondSplit: 1.05,
      firstIndividualPenalty: 0.989,
      secondIndividualPenalty: 0.011,
      collisionPenalty: 0.5,
      firstScale: 0.256,
      secondScale: 0.744,
    },
  }
}
