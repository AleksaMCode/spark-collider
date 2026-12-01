import type { SimulationStatus } from '@/api/generated/types.gen'
import { Badge } from '@/components/ui/badge'
import { STATUS_LABELS } from './status'

const STYLES: Record<SimulationStatus, string> = {
  QUEUED: 'bg-muted text-muted-foreground',
  RUNNING: 'bg-sky-500/15 text-sky-700 dark:text-sky-300',
  FINISHED: 'bg-emerald-500/15 text-emerald-700 dark:text-emerald-300',
  STOPPED: 'bg-amber-500/15 text-amber-700 dark:text-amber-300',
  INTERRUPTED: 'bg-amber-500/15 text-amber-700 dark:text-amber-300',
  FAILED: 'bg-destructive/15 text-destructive',
}

/** The status of a simulation, as a coloured label. The colour is never the only sign. */
export function StatusBadge({ status }: { status: SimulationStatus }) {
  return (
    <Badge variant="outline" className={`border-transparent ${STYLES[status]}`}>
      {status === 'RUNNING' && (
        <span aria-hidden className="size-1.5 animate-pulse rounded-full bg-current" />
      )}
      {STATUS_LABELS[status]}
    </Badge>
  )
}
