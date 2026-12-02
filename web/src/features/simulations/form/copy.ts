/** What the address says the new simulation is a copy of, if anything. */
export const COPY_OF = 'from'

/** The address of the form, starting with the settings of the simulation with the given id. */
export function copyOf(id: string): string {
  return `/simulations/new?${COPY_OF}=${id}`
}
