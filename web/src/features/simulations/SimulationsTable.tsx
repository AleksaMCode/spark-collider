import type { SimulationView } from '@/api/generated/types.gen'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { StatusBadge } from './StatusBadge'

const WHEN = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' })
const NUMBER = new Intl.NumberFormat()

/** How far a simulation is, as a bar and in words. */
function Progress({ simulation }: { simulation: SimulationView }) {
  const { completedRuns, targetRuns } = simulation
  const percent = targetRuns > 0 ? Math.min(100, (completedRuns / targetRuns) * 100) : 0
  return (
    <div className="flex items-center gap-3">
      <div
        role="progressbar"
        aria-valuemin={0}
        aria-valuemax={targetRuns}
        aria-valuenow={completedRuns}
        aria-label="Runs completed"
        className="h-1.5 w-28 overflow-hidden rounded-full bg-muted"
      >
        <div
          className="h-full rounded-full bg-primary transition-[width] duration-300"
          style={{ width: `${percent}%` }}
        />
      </div>
      <span className="text-muted-foreground tabular-nums">
        {NUMBER.format(completedRuns)} of {NUMBER.format(targetRuns)} runs
      </span>
    </div>
  )
}

/** The simulations of one page, one row each. */
export function SimulationsTable({ simulations }: { simulations: SimulationView[] }) {
  return (
    <Table>
      <TableHeader>
        <TableRow>
          <TableHead>Simulation</TableHead>
          <TableHead>Status</TableHead>
          <TableHead>Progress</TableHead>
          <TableHead className="text-right">Beam size</TableHead>
          <TableHead>Created</TableHead>
        </TableRow>
      </TableHeader>
      <TableBody>
        {simulations.map((simulation) => (
          <TableRow key={simulation.id}>
            <TableCell className="font-mono text-xs" title={simulation.id}>
              {simulation.id.slice(0, 8)}
            </TableCell>
            <TableCell>
              <StatusBadge status={simulation.status} />
            </TableCell>
            <TableCell>
              <Progress simulation={simulation} />
            </TableCell>
            <TableCell className="text-right tabular-nums">
              {NUMBER.format(simulation.spec.beamSize)}
            </TableCell>
            <TableCell className="text-muted-foreground">
              <time dateTime={simulation.createdAt}>
                {WHEN.format(new Date(simulation.createdAt))}
              </time>
            </TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  )
}
