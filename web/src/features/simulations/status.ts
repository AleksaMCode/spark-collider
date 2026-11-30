import type { SimulationStatus } from '@/api/generated/types.gen'

/** What a status is called on screen. */
export const STATUS_LABELS: Record<SimulationStatus, string> = {
  QUEUED: 'Queued',
  RUNNING: 'Running',
  FINISHED: 'Finished',
  STOPPED: 'Stopped',
  INTERRUPTED: 'Interrupted',
  FAILED: 'Failed',
}

/** The choices of the filter above the table, and the statuses each one stands for. */
export const STATUS_FILTERS = {
  all: { label: 'All', statuses: [] },
  active: { label: 'Active', statuses: ['QUEUED', 'RUNNING'] },
  finished: { label: 'Finished', statuses: ['FINISHED'] },
  paused: { label: 'Paused', statuses: ['STOPPED', 'INTERRUPTED'] },
  failed: { label: 'Failed', statuses: ['FAILED'] },
} as const satisfies Record<string, { label: string; statuses: readonly SimulationStatus[] }>

export type StatusFilter = keyof typeof STATUS_FILTERS

export function isStatusFilter(value: string): value is StatusFilter {
  return value in STATUS_FILTERS
}
