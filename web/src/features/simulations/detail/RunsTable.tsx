import { ChevronDown, ChevronRight, Download } from 'lucide-react'
import { useId, useState } from 'react'
import type { RunOverview } from '@/api/generated/types.gen'
import { Button } from '@/components/ui/button'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { Pager } from '../Pager'
import { figure } from './charts'
import { length } from './pace'

/** How many runs the table shows at a time. A simulation can have many thousands. */
export const RUNS_PER_PAGE = 50

const NUMBER = new Intl.NumberFormat()
const WHEN = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'medium' })

/** How the decay of a run is written. */
const DECAYS: Record<string, string> = {
  IDENTICAL: 'Identical',
  FLUCTUATION: 'Fluctuation',
  PAIR_PRODUCTION: 'Pair production',
  MIXED: 'Mixed',
}

type RunsTableProps = {
  id: string
  /** Every run, in run order. */
  runs: RunOverview[]
  /** The number of the run the rest of the page shows. */
  shown: number
  /** Called with the number of a run that is to be shown. */
  onPick: (run: number) => void
}

/**
 * The figures of every run as numbers: a table that is closed until it is asked for, with the
 * newest run first and a page of runs at a time, and a file of all of them to download.
 *
 * The file is made by the server, and has every run whichever are shown here.
 */
export function RunsTable({ id, runs, shown, onPick }: RunsTableProps) {
  const [open, setOpen] = useState(false)
  // Counted from the newest run, so that the first page is where runs arrive.
  const [page, setPage] = useState(1)
  const table = useId()
  const pages = Math.max(1, Math.ceil(runs.length / RUNS_PER_PAGE))
  // A simulation that is continued from an older snapshot has fewer runs for a moment, and the
  // page that was shown may be gone. The last page there is becomes the page that is shown, and
  // stays it: kept only for this once, the table would go back to the later page by itself as
  // the runs are done again.
  const at = Math.min(page, pages)
  if (at !== page) {
    setPage(at)
  }
  const newestFirst = runs.toReversed().slice((at - 1) * RUNS_PER_PAGE, at * RUNS_PER_PAGE)

  return (
    <section className="flex flex-col gap-3">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <Button
          variant="ghost"
          size="sm"
          aria-expanded={open}
          aria-controls={open ? table : undefined}
          onClick={() => setOpen(!open)}
        >
          {open ? <ChevronDown /> : <ChevronRight />}
          Table of runs
        </Button>
        <Button variant="outline" size="sm" asChild>
          {/* Fetched by the browser itself, which saves it under the name the server gives. */}
          <a href={`/api/simulations/${id}/runs.csv`} download>
            <Download />
            Download as CSV
          </a>
        </Button>
      </div>
      {open && (
        <div id={table} className="flex flex-col gap-3">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Run</TableHead>
                <TableHead className="text-right">Mean charge</TableHead>
                <TableHead className="text-right">Mean energy</TableHead>
                <TableHead className="text-right">Highest energy</TableHead>
                <TableHead className="text-right">Total energy</TableHead>
                <TableHead className="text-right">Particles</TableHead>
                <TableHead>Decay</TableHead>
                <TableHead className="text-right">Computing</TableHead>
                <TableHead>Completed</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {newestFirst.map((run) => (
                <TableRow
                  key={run.run}
                  data-state={run.run === shown ? 'selected' : undefined}
                  aria-current={run.run === shown ? 'true' : undefined}
                >
                  <TableCell>
                    <Button
                      variant="link"
                      size="sm"
                      className="h-auto p-0 tabular-nums"
                      aria-label={`Show run ${run.run}`}
                      onClick={() => onPick(run.run)}
                    >
                      {NUMBER.format(run.run)}
                    </Button>
                  </TableCell>
                  <TableCell className="text-right tabular-nums">
                    {figure(run.meanCharge)}
                  </TableCell>
                  <TableCell className="text-right tabular-nums">
                    {figure(run.meanEnergy)}
                  </TableCell>
                  <TableCell className="text-right tabular-nums">{figure(run.maxEnergy)}</TableCell>
                  <TableCell className="text-right tabular-nums">
                    {figure(run.totalEnergy)}
                  </TableCell>
                  <TableCell className="text-right tabular-nums">
                    {NUMBER.format(run.particleCount)}
                  </TableCell>
                  <TableCell>{DECAYS[run.decayMode] ?? run.decayMode}</TableCell>
                  {/* A run stored before these were measured has neither. */}
                  <TableCell className="text-right tabular-nums">
                    {typeof run.durationMillis === 'number' ? length(run.durationMillis) : '–'}
                  </TableCell>
                  <TableCell className="text-muted-foreground">
                    {run.completedAt ? (
                      <time dateTime={run.completedAt}>
                        {WHEN.format(new Date(run.completedAt))}
                      </time>
                    ) : (
                      '–'
                    )}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
          <Pager
            page={at}
            pages={pages}
            total={runs.length}
            unit={['run', 'runs']}
            onPage={setPage}
          />
        </div>
      )}
    </section>
  )
}
