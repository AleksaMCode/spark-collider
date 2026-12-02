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
import { Checkbox } from '@/components/ui/checkbox'
import { nameOf } from './naming'
import { RowActions } from './RowActions'
import { RunProgress } from './RunProgress'
import { StatusBadge } from './StatusBadge'

const WHEN = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' })
const NUMBER = new Intl.NumberFormat()

type SimulationsTableProps = {
  simulations: SimulationView[]
  /** The ids of the simulations that are ticked, to be compared. */
  chosen: string[]
  /** Whether one more may be ticked. */
  mayChooseMore: boolean
  onChoose: (id: string, chosen: boolean) => void
  /** Called when something is asked of a simulation, with nothing, and when it failed, with why. */
  onFailure: (why: string | undefined) => void
  /** Called once something was done to a simulation. */
  onDone: () => void
  /** Called once a simulation was removed, with its id. */
  onRemoved: (id: string) => void
}

/**
 * The simulations of one page, one row each, each with a box to tick it for a comparison and,
 * at its end, what can be done to it.
 */
export function SimulationsTable({
  simulations,
  chosen,
  mayChooseMore,
  onChoose,
  onFailure,
  onDone,
  onRemoved,
}: SimulationsTableProps) {
  return (
    <Table>
      <TableHeader>
        <TableRow>
          <TableHead className="w-8">
            <span className="sr-only">Compare</span>
          </TableHead>
          <TableHead>Simulation</TableHead>
          <TableHead>Name</TableHead>
          <TableHead>Status</TableHead>
          <TableHead>Progress</TableHead>
          <TableHead className="text-right">Beam size</TableHead>
          <TableHead>Created</TableHead>
          {/* As wide as three icons, so that rows with one, two or three are alike. */}
          <TableHead className="w-28">
            <span className="sr-only">Actions</span>
          </TableHead>
        </TableRow>
      </TableHeader>
      <TableBody>
        {simulations.map((simulation) => (
          <TableRow key={simulation.id}>
            <TableCell>
              <Checkbox
                aria-label={`Compare simulation ${simulation.id.slice(0, 8)}`}
                checked={chosen.includes(simulation.id)}
                disabled={!mayChooseMore && !chosen.includes(simulation.id)}
                onCheckedChange={(ticked) => onChoose(simulation.id, ticked === true)}
              />
            </TableCell>
            <TableCell className="font-mono text-xs">
              <Link
                to={`/simulations/${simulation.id}`}
                title={simulation.id}
                className="underline-offset-4 hover:underline"
              >
                {simulation.id.slice(0, 8)}
              </Link>
            </TableCell>
            {/* Empty for a simulation without a name. A long name is cut off, and whole on hover. */}
            <TableCell className="max-w-64 truncate" title={nameOf(simulation)}>
              {nameOf(simulation)}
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
            <TableCell>
              <RowActions
                simulation={simulation}
                onFailure={onFailure}
                onDone={onDone}
                onRemoved={onRemoved}
              />
            </TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  )
}
