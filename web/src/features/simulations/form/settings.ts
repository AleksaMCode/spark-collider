import type { DecayMode, SimulationSpec, SourceSpec } from '@/api/generated/types.gen'

/**
 * One number of the settings of a simulation, as the form shows it. Its name is where it is in
 * the request, which is also how the server names it when it refuses its value.
 */
export type NumberField = {
  name: string
  label: string
  hint: string
  /** Whole numbers only. */
  whole?: boolean
}

export type Section = { title: string; description: string; fields: NumberField[] }

export const BEAM: Section = {
  title: 'Beam',
  description: 'How many particles there are, and how they are spread over Spark.',
  fields: [
    {
      name: 'beamSize',
      label: 'Beam size',
      hint: 'Particles in the beam. At least 2.',
      whole: true,
    },
    {
      name: 'numberOfSeeds',
      label: 'Seeds',
      hint: 'Particles selected after each run to make the next beam.',
      whole: true,
    },
    {
      name: 'partitions',
      label: 'Partitions',
      hint: 'Parts the beam is split into on Spark. Particles only collide within their part.',
      whole: true,
    },
  ],
}

export const RUNS: Section = {
  title: 'Runs',
  description: 'How long the simulation goes on, and what makes it repeatable.',
  fields: [
    { name: 'runs', label: 'Runs', hint: 'Runs to complete.', whole: true },
    {
      name: 'crossingsPerRun',
      label: 'Crossings per run',
      hint: 'Bunch crossings in each run. Every particle collides in each one.',
      whole: true,
    },
    {
      name: 'seed',
      label: 'Random seed',
      hint: 'The same seed and settings give the same results.',
      whole: true,
    },
  ],
}

export const SCALING: Section = {
  title: 'Collisions',
  description:
    'How much energy a collision releases, and how much of its share a charged particle loses.',
  fields: [
    {
      name: 'scaling.collisionEnergy',
      label: 'Collision energy',
      hint: 'Energy released by every collision. Above 0.',
    },
    {
      name: 'scaling.k1',
      label: 'k1',
      hint: 'Balance between the two penalties, from 0 to 1.',
    },
    {
      name: 'scaling.k2',
      label: 'k2',
      hint: 'Charge above which a particle loses part of its own share, from 0 to 1.',
    },
    {
      name: 'scaling.k3',
      label: 'k3',
      hint: 'Combined charge of a pair above which both lose part of their share, from 0 to 2.',
    },
    {
      name: 'scaling.c1',
      label: 'c1',
      hint: 'How sharply the first penalty sets in. At least 1.',
    },
    {
      name: 'scaling.c2',
      label: 'c2',
      hint: 'How sharply the second penalty sets in. At least 1.',
    },
  ],
}

type SourceKind = SourceSpec['type']

export const SOURCES: Record<SourceKind, { label: string; fields: NumberField[] }> = {
  RANGED: {
    label: 'Random, within ranges',
    fields: [
      { name: 'source.minEnergy', label: 'Lowest energy', hint: '0 or more.' },
      { name: 'source.maxEnergy', label: 'Highest energy', hint: 'Not below the lowest.' },
      { name: 'source.minCharge', label: 'Lowest charge', hint: 'From 0 to 1.' },
      { name: 'source.maxCharge', label: 'Highest charge', hint: 'From 0 to 1.' },
    ],
  },
  FIXED: {
    label: 'The same for every particle',
    fields: [
      { name: 'source.energy', label: 'Energy', hint: '0 or more.' },
      { name: 'source.charge', label: 'Charge', hint: 'From 0 to 1.' },
    ],
  },
}

const FLUCTUATION_RATE: NumberField = {
  name: 'decay.fluctuationRate',
  label: 'Fluctuation rate',
  hint: 'Chance that one value of a new particle changes, from 0 to 1.',
}

export const DECAYS: Record<DecayMode, { label: string; hint: string; fields: NumberField[] }> = {
  IDENTICAL: {
    label: 'Identical',
    hint: 'A seed decays into two particles like itself.',
    fields: [],
  },
  FLUCTUATION: {
    label: 'With fluctuation',
    hint: 'A seed decays into two particles, of which a value sometimes changes.',
    fields: [FLUCTUATION_RATE],
  },
  PAIR_PRODUCTION: {
    label: 'Pair production',
    hint: 'Two seeds are combined into particles with a mix of their values.',
    fields: [],
  },
  MIXED: {
    label: 'Mixed',
    hint: 'One of the other three is chosen at random for each run.',
    fields: [FLUCTUATION_RATE],
  },
}

/** What the form holds: every number as it was typed, and the two kinds that were chosen. */
export type FormValues = {
  numbers: Record<string, string>
  source: SourceKind
  decay: DecayMode
}

/**
 * The settings the form starts with: the defaults of the simulation itself, which are also the
 * example of a request in the description of the API. A test holds the two together.
 */
export const DEFAULTS: SimulationSpec = {
  beamSize: 50,
  numberOfSeeds: 20,
  runs: 5,
  crossingsPerRun: 20,
  decay: { type: 'MIXED', fluctuationRate: 0.1 },
  scaling: { k1: 0.5, k2: 0.5, k3: 1, c1: 15, c2: 15, collisionEnergy: 5.25 },
  source: { type: 'RANGED', minEnergy: 0, maxEnergy: 1, minCharge: 0, maxCharge: 1 },
  selection: 'ENERGY',
  seed: 42,
  partitions: 8,
}

/** The values of the other kinds of source and decay, for when one of them is chosen. */
const OTHER_NUMBERS: Record<string, string> = {
  'source.energy': '1',
  'source.charge': '0.5',
}

/** Every number in some settings, under its name: {@code scaling.k1} for example. */
function numbersOf(settings: object, prefix = ''): Record<string, string> {
  const numbers: Record<string, string> = {}
  for (const [key, value] of Object.entries(settings)) {
    if (typeof value === 'number') {
      numbers[prefix + key] = String(value)
    } else if (typeof value === 'object' && value !== null) {
      Object.assign(numbers, numbersOf(value, `${prefix}${key}.`))
    }
  }
  return numbers
}

/**
 * What the form starts with: the settings it is given, which are those of a simulation that is
 * copied, or the defaults. The fields of the kinds of first beam and decay that those settings
 * do not use start with the defaults, for when one of them is chosen.
 */
export function initialValues(settings: SimulationSpec = DEFAULTS): FormValues {
  return {
    numbers: { ...OTHER_NUMBERS, ...numbersOf(DEFAULTS), ...numbersOf(settings) },
    source: settings.source.type,
    decay: settings.decay.type,
  }
}

/** The fields the form shows for what is chosen at the moment. */
export function shownFields(values: FormValues): NumberField[] {
  return [
    ...BEAM.fields,
    ...RUNS.fields,
    ...SOURCES[values.source].fields,
    ...DECAYS[values.decay].fields,
    ...SCALING.fields,
  ]
}

/** What is wrong with what was typed into a field; nothing if it can be sent. */
function problemWith(field: NumberField, typed: string): string | undefined {
  if (typed.trim() === '') {
    return 'Enter a number'
  }
  const value = Number(typed)
  if (!Number.isFinite(value)) {
    return 'Enter a number'
  }
  if (field.whole && !Number.isInteger(value)) {
    return 'Enter a whole number'
  }
  // Beyond this a whole number is no longer exact in a browser, and the server would be sent
  // another one than was typed.
  if (field.whole && !Number.isSafeInteger(value)) {
    return 'Enter a number of at most 16 digits'
  }
  return undefined
}

/** What cannot be sent as it is, by the name of the field. Empty when everything can. */
export function problemsIn(values: FormValues): Record<string, string> {
  const problems: Record<string, string> = {}
  for (const field of shownFields(values)) {
    const problem = problemWith(field, values.numbers[field.name] ?? '')
    if (problem) {
      problems[field.name] = problem
    }
  }
  return problems
}

/** The request for the simulation the form describes. Only for values without problems. */
export function toSpec(values: FormValues): SimulationSpec {
  const number = (name: string) => Number(values.numbers[name])
  const part = (fields: NumberField[], prefix: string) =>
    Object.fromEntries(fields.map(({ name }) => [name.slice(prefix.length), number(name)]))
  return {
    beamSize: number('beamSize'),
    numberOfSeeds: number('numberOfSeeds'),
    partitions: number('partitions'),
    runs: number('runs'),
    crossingsPerRun: number('crossingsPerRun'),
    seed: number('seed'),
    selection: DEFAULTS.selection,
    scaling: part(SCALING.fields, 'scaling.') as SimulationSpec['scaling'],
    source: {
      type: values.source,
      ...part(SOURCES[values.source].fields, 'source.'),
    } as SimulationSpec['source'],
    decay: {
      type: values.decay,
      ...part(DECAYS[values.decay].fields, 'decay.'),
    } as SimulationSpec['decay'],
  }
}
