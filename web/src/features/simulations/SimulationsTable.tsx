import { Link } from 'react-router'
import type { SimulationView } from '@/api/generated/types.gen'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { RunProgress } from './RunProgress'
import { StatusBadge } from './StatusBadge'

const WHEN = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' })
const NUMBER = new Intl.NumberFormat()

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
            <TableCell className="font-mono text-xs">
              <Link
                to={`/simulations/${simulation.id}`}
                title={simulation.id}
                className="underline-offset-4 hover:underline"
              >
                {simulation.id.slice(0, 8)}
              </Link>
            </TableCell>
            <TableCell>
              <StatusBadge status={simulation.status} />
            </TableCell>
            <TableCell>
              <RunProgress simulation={simulation} />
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
