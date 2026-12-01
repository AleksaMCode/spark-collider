import type { SimulationView } from '@/api/generated/types.gen'

/** The most characters a name may have, as the server has it. */
export const MAX_NAME_LENGTH = 100

/** The start of the id of a simulation, by which it is told apart where its whole id is too long. */
export function shortId(simulation: Pick<SimulationView, 'id'>): string {
  return simulation.id.slice(0, 8)
}

/** The name of a simulation, if it was given one. */
export function nameOf(simulation: Pick<SimulationView, 'name'>): string | undefined {
  return simulation.name?.trim() || undefined
}

/**
 * What a simulation is called in a sentence: by its name in quotation marks if it has one, by
 * the start of its id otherwise. "Simulation “k1 at 0.9”" or "Simulation a78b67cd".
 */
export function called(simulation: Pick<SimulationView, 'id' | 'name'>): string {
  const name = nameOf(simulation)
  return name ? `Simulation “${name}”` : `Simulation ${shortId(simulation)}`
}

/**
 * What a simulation is called where several are told apart, as in the legend of a chart: its
 * name with the start of its id, since two simulations may have the same name, or the start of
 * its id alone.
 */
export function labelOf(simulation: Pick<SimulationView, 'id' | 'name'>): string {
  const name = nameOf(simulation)
  return name ? `${name} · ${shortId(simulation)}` : shortId(simulation)
}

/** A name as it is sent: without the spaces around it, and nothing for a name of nothing. */
export function nameToSend(typed: string): string | null {
  return typed.trim() || null
}

/** What is wrong with a name that was typed; nothing if it can be sent. */
export function problemWithName(typed: string): string | undefined {
  const length = typed.trim().length
  return length > MAX_NAME_LENGTH
    ? `Use at most ${MAX_NAME_LENGTH} characters. This has ${length}.`
    : undefined
}
