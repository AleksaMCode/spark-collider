import { useQueries, useQueryClient } from '@tanstack/react-query'
import { ChevronLeft } from 'lucide-react'
import { type ReactNode, useEffect, useMemo, useRef } from 'react'
import { Link, useSearchParams } from 'react-router'
import { describeFailure } from '@/api/errors'
import {
  getApiSimulationsByIdOptions,
  getApiSimulationsByIdRunsOptions,
  getApiSimulationsByIdRunsQueryKey,
} from '@/api/generated/@tanstack/react-query.gen'
import type { RunOverview, SimulationView } from '@/api/generated/types.gen'
import { Chart } from '@/components/Chart'
import { readChartTheme } from '@/components/chart-theme'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { figure } from '../detail/charts'
import { computingPace, length } from '../detail/pace'
import { labelOf, nameOf } from '../naming'
import { StatusBadge } from '../StatusBadge'
import { type Compared, differences, idsFrom, overlay } from './comparison'

/** While one of the simulations is waiting or running, what is shown is fetched again this often. */
const REFRESH = 2000

function BackToList() {
  return (
    <Link
      to="/"
      className="flex w-fit items-center gap-1 text-sm text-muted-foreground hover:text-foreground"
    >
      <ChevronLeft className="size-4" />
      Simulations
    </Link>
  )
}

/** The colour a simulation has in every chart, with its name. Never the colour alone. */
function Named({ color, id, name }: { color: string; id: string; name?: string }) {
  return (
    <span className="inline-flex items-center gap-2">
      <span aria-hidden className="size-2.5 rounded-full" style={{ backgroundColor: color }} />
      <Link
        to={`/simulations/${id}`}
        title={id}
        className="font-mono text-xs underline-offset-4 hover:underline"
      >
        {id.slice(0, 8)}
      </Link>
      {name && <span className="text-sm">{name}</span>}
    </span>
  )
}

function Panel({ title, note, children }: { title: string; note: string; children: ReactNode }) {
  return (
    <section className="flex flex-col gap-2 rounded-xl border p-4">
      <div>
        <h3 className="text-sm font-medium">{title}</h3>
        <p className="text-xs text-muted-foreground">{note}</p>
      </div>
      {children}
    </section>
  )
}

/** A simulation of the comparison that could be fetched, with its runs and its colour. */
type Loaded = { simulation: SimulationView; runs: RunOverview[]; color: string }

function isActive(simulation: SimulationView | undefined): boolean {
  return simulation?.status === 'QUEUED' || simulation?.status === 'RUNNING'
}

/** Several simulations next to each other: what they differ in, and how each of them went. */
export function ComparePage() {
  const [parameters] = useSearchParams()
  const ids = useMemo(() => idsFrom(parameters.get('ids')), [parameters])
  const theme = useMemo(() => readChartTheme(), [])

  const simulations = useQueries({
    queries: ids.map((id) => ({
      ...getApiSimulationsByIdOptions({ path: { id } }),
      refetchInterval: (query: { state: { data?: SimulationView } }) =>
        isActive(query.state.data) ? REFRESH : false,
    })),
  })
  const anyActive = simulations.some((query) => isActive(query.data))
  const runs = useQueries({
    queries: ids.map((id) => ({
      ...getApiSimulationsByIdRunsOptions({ path: { id } }),
      refetchInterval: anyActive ? REFRESH : (false as const),
    })),
  })

  // The runs are no longer fetched again once nothing is active, and the last time they were
  // may have been before the last run was saved. So when a simulation is seen to stop being
  // active, its runs are fetched once more, by a request that starts after that was seen. A
  // request still on its way is cancelled first: runs that were never fetched yet are not fetched
  // again when they are only invalidated, and the answer of that request would count.
  const queryClient = useQueryClient()
  const statuses = ids.map((_, index) => simulations[index].data?.status ?? '').join('|')
  const seen = useRef(new Map<string, boolean>())
  useEffect(() => {
    statuses.split('|').forEach((status, index) => {
      const id = ids[index]
      if (!id || status === '') {
        return
      }
      const active = status === 'QUEUED' || status === 'RUNNING'
      if (seen.current.get(id) === true && !active) {
        const queryKey = getApiSimulationsByIdRunsQueryKey({ path: { id } })
        void queryClient
          .cancelQueries({ queryKey, exact: true })
          .then(() => queryClient.invalidateQueries({ queryKey, exact: true }))
      }
      seen.current.set(id, active)
    })
  }, [statuses, ids, queryClient])

  // A simulation keeps its colour, whatever happens to the others: the colour goes with its
  // place in the address, not with its place among those that could be fetched.
  const loaded: Loaded[] = ids.flatMap((_, index) => {
    const simulation = simulations[index].data
    return simulation
      ? [{ simulation, runs: runs[index].data ?? [], color: theme.series[index] }]
      : []
  })
  const failed = ids.flatMap((id, index) =>
    simulations[index].error ? [{ id, why: describeFailure(simulations[index].error) }] : [],
  )
  // A simulation that was loaded but whose runs were not. Without this it would look as if it
  // had no runs, which a simulation that has none says by answering with none.
  const runsFailed = ids.flatMap((id, index) => {
    const ofIt = runs[index]
    return simulations[index].data && ofIt.error
      ? [{ id, why: describeFailure(ofIt.error), retry: () => void ofIt.refetch() }]
      : []
  })
  const waiting = simulations.some((query) => query.isPending)

  // What the charts draw changes only when what they draw changed: the same runs, fetched again,
  // are not drawn again. The signature holds every value they draw, of every run, so a run that
  // is done again by a simulation continued from an older snapshot is drawn again too, though
  // there are no more runs than before.
  const signature = loaded
    .map(
      ({ simulation, runs: ofIt }) =>
        // The name too: it is in the legend of every chart, and can be changed meanwhile.
        `${simulation.id}:${labelOf(simulation)}:` +
        ofIt
          .map(
            (run) =>
              `${run.run},${run.meanCharge},${run.meanEnergy},${run.maxEnergy},${run.durationMillis ?? ''}`,
          )
          .join(';'),
    )
    .join('|')
  const compared: Compared[] = useMemo(
    () =>
      loaded.map(({ simulation, runs: ofIt, color }) => ({
        id: simulation.id,
        // By its name where it has one, with the start of its id: names need not differ.
        name: labelOf(simulation),
        color,
        runs: ofIt,
      })),
    // oxlint-disable-next-line react-hooks/exhaustive-deps -- see the signature above
    [signature, theme],
  )
  const charge = useMemo(
    () => overlay(compared, (run) => run.meanCharge, theme, { lowest: 0, highest: 1 }),
    [compared, theme],
  )
  const energy = useMemo(() => overlay(compared, (run) => run.meanEnergy, theme), [compared, theme])
  const highest = useMemo(() => overlay(compared, (run) => run.maxEnergy, theme), [compared, theme])
  const computing = useMemo(
    () =>
      overlay(
        compared,
        (run) => (typeof run.durationMillis === 'number' ? run.durationMillis / 1000 : null),
        theme,
        { lowest: 0, unit: 's' },
      ),
    [compared, theme],
  )

  if (ids.length < 2) {
    return (
      <section className="flex flex-col gap-4">
        <BackToList />
        <h1 className="text-xl font-semibold">Compare simulations</h1>
        <p className="rounded-lg border border-dashed p-8 text-center text-sm text-muted-foreground">
          Tick two to four simulations in the list, and choose Compare.
        </p>
      </section>
    )
  }

  const differing = differences(loaded.map(({ simulation }) => simulation.spec))
  const names = loaded.map(({ simulation }) => labelOf(simulation)).join(', ')

  return (
    <section className="flex flex-col gap-6">
      <BackToList />
      <h1 className="text-xl font-semibold">Compare simulations</h1>

      {failed.map(({ id, why }) => (
        <Alert key={id} variant="destructive">
          <AlertTitle>Simulation {id.slice(0, 8)} could not be loaded</AlertTitle>
          <AlertDescription>{why}</AlertDescription>
        </Alert>
      ))}
      {runsFailed.map(({ id, why, retry }) => (
        <Alert key={`${id}-runs`} variant="destructive">
          <AlertTitle>The runs of simulation {id.slice(0, 8)} could not be loaded</AlertTitle>
          <AlertDescription className="flex flex-col items-start gap-3">
            {why}
            <Button variant="outline" size="sm" onClick={retry}>
              Try again
            </Button>
          </AlertDescription>
        </Alert>
      ))}

      {waiting && loaded.length === 0 ? (
        <Skeleton className="h-40 w-full" aria-label="Loading the simulations" />
      ) : (
        <>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Simulation</TableHead>
                <TableHead>Name</TableHead>
                <TableHead>Status</TableHead>
                <TableHead className="text-right">Runs</TableHead>
                <TableHead className="text-right">Mean charge</TableHead>
                <TableHead className="text-right">Mean energy</TableHead>
                <TableHead className="text-right">Computing per run</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {loaded.map(({ simulation, runs: ofIt, color }) => {
                const last = ofIt.at(-1)
                const pace = computingPace(ofIt)
                return (
                  <TableRow key={simulation.id}>
                    <TableCell>
                      <Named color={color} id={simulation.id} />
                    </TableCell>
                    {/* Empty for a simulation without a name; a long one is whole on hover. */}
                    <TableCell className="max-w-64 truncate" title={nameOf(simulation)}>
                      {nameOf(simulation)}
                    </TableCell>
                    <TableCell>
                      <StatusBadge status={simulation.status} />
                    </TableCell>
                    <TableCell className="text-right tabular-nums">
                      {simulation.completedRuns} of {simulation.targetRuns}
                    </TableCell>
                    <TableCell className="text-right tabular-nums">
                      {last ? figure(last.meanCharge) : '–'}
                    </TableCell>
                    <TableCell className="text-right tabular-nums">
                      {last ? figure(last.meanEnergy) : '–'}
                    </TableCell>
                    <TableCell className="text-right tabular-nums">
                      {pace === undefined ? '–' : length(pace)}
                    </TableCell>
                  </TableRow>
                )
              })}
            </TableBody>
          </Table>

          <section className="flex flex-col gap-2">
            <h2 className="text-sm font-medium">Settings that differ</h2>
            {differing.length === 0 ? (
              <p className="text-sm text-muted-foreground">
                These simulations were created with the same settings.
              </p>
            ) : (
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>Setting</TableHead>
                    {loaded.map(({ simulation, color }) => (
                      <TableHead key={simulation.id} className="text-right">
                        <Named color={color} id={simulation.id} name={nameOf(simulation)} />
                      </TableHead>
                    ))}
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {differing.map((row) => (
                    <TableRow key={row.name}>
                      <TableCell className="text-muted-foreground">{row.name}</TableCell>
                      {row.values.map((value, index) => (
                        <TableCell
                          key={loaded[index].simulation.id}
                          className="text-right tabular-nums"
                        >
                          {value}
                        </TableCell>
                      ))}
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            )}
          </section>

          <div className="grid gap-4 lg:grid-cols-2">
            <Panel title="Mean charge" note="Of the particles in the beam, after each run.">
              <Chart
                option={charge}
                label={`Mean charge after each run of simulations ${names}, a line for each.`}
              />
            </Panel>
            <Panel title="Mean energy" note="Of the particles in the beam, after each run.">
              <Chart
                option={energy}
                label={`Mean energy after each run of simulations ${names}, a line for each.`}
              />
            </Panel>
            <Panel title="Highest energy" note="Of the particles in the beam, after each run.">
              <Chart
                option={highest}
                label={`Highest energy after each run of simulations ${names}, a line for each.`}
              />
            </Panel>
            <Panel
              title="Computing time"
              note="How long the server computed each run, without saving what it reported."
            >
              <Chart
                option={computing}
                label={`How long the server computed each run of simulations ${names}, a line for each.`}
              />
            </Panel>
          </div>
        </>
      )}
    </section>
  )
}
