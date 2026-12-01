import { test as base, type Locator, type Page } from '@playwright/test'
import type { SimulationSpec, SimulationView } from '../src/api/generated/types.gen'
import { Api, smallSpec } from './api'
import { type Seeds, seeds } from './seeds'

/** Simulations a test makes for itself, which are removed again after it, whatever happened. */
export type Own = {
  /** Makes a small simulation, with the settings that are given changed. */
  create: (changes?: Partial<SimulationSpec>) => Promise<SimulationView>
  /** Removes a simulation made some other way after the test, as one made through the form. */
  keep: (id: string) => void
}

export const test = base.extend<{ api: Api; seeds: Seeds; own: Own }>({
  api: async ({ baseURL }, use) => {
    await use(new Api(baseURL!))
  },
  seeds: async ({}, use) => {
    await use(seeds())
  },
  own: async ({ api }, use) => {
    const made: string[] = []
    await use({
      create: async (changes) => {
        const simulation = await api.create(smallSpec(changes))
        made.push(simulation.id)
        return simulation
      },
      keep: (id) => {
        made.push(id)
      },
    })
    await Promise.all(made.map((id) => api.discard(id)))
  },
})

export { expect } from '@playwright/test'

/** The short name a simulation is shown by: the start of its id. */
export function shortName(id: string): string {
  return id.slice(0, 8)
}

/** The figure shown under a name, as "Mean energy", on the view of a simulation. */
export function figureNamed(page: Page, name: string): Locator {
  return page.locator('dt', { hasText: name }).locator('xpath=following-sibling::dd')
}

/** A figure as it is written on screen, as a number: "0.123", "12.35K" or "5.25M". */
export function readFigure(written: string): number {
  const match = /^(-?[\d,.]+)([KMB]?)$/.exec(written.trim())
  if (!match) {
    throw new Error(`"${written}" is not a figure`)
  }
  const scale = { '': 1, K: 1e3, M: 1e6, B: 1e9 }[match[2] as '' | 'K' | 'M' | 'B']
  return Number(match[1].replaceAll(',', '')) * scale
}
