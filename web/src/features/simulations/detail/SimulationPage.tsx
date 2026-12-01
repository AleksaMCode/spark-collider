import { useQuery } from '@tanstack/react-query'
import { ChevronLeft, Copy } from 'lucide-react'
import { Link, useParams } from 'react-router'
import { describeFailure } from '@/api/errors'
import {
  getApiSimulationsByIdOptions,
  getApiSimulationsByIdRunsOptions,
} from '@/api/generated/@tanstack/react-query.gen'
import type { SimulationView } from '@/api/generated/types.gen'
import { LiveSign } from '@/components/LiveSign'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { RunProgress } from '../RunProgress'
import { StatusBadge } from '../StatusBadge'
import { copyOf } from '../form/copy'
import { nameOf } from '../naming'
import { Controls } from './Controls'
import { NameEditor } from './NameEditor'
import { PaceLine } from './PaceLine'
import { SavedLine } from './SavedLine'
import { RunCharts } from './RunCharts'
import { useSimulationLive } from './useSimulationLive'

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

/** The settings a simulation was created with, the ones that say most about it. */
function Settings({ simulation }: { simulation: SimulationView }) {
  const { spec } = simulation
  const settings = [
    ['Beam size', spec.beamSize],
    ['Seeds', spec.numberOfSeeds],
    ['Crossings per run', spec.crossingsPerRun],
    ['Partitions', spec.partitions],
    ['Decay', spec.decay.type.toLowerCase().replace('_', ' ')],
    ['Random seed', spec.seed],
  ] as const
  return (
    <dl className="flex flex-wrap gap-x-8 gap-y-2 text-sm">
      {settings.map(([name, value]) => (
        <div key={name} className="flex gap-2">
          <dt className="text-muted-foreground">{name}</dt>
          <dd className="tabular-nums">{value}</dd>
        </div>
      ))}
    </dl>
  )
}

/**
 * The live view of the simulation the address names. Another simulation's address, as reached
 * with the browser's Back and Forward, gets a view of its own: nothing of the one before, as that
 * it was removed, the run chosen in it or the target typed for it, carries over.
 */
export function SimulationPage() {
  const { id = '' } = useParams()
  return <OneSimulation key={id} id={id} />
}

function OneSimulation({ id }: { id: string }) {
  const { connected, removed } = useSimulationLive(id)
  const simulation = useQuery(getApiSimulationsByIdOptions({ path: { id } }))
  const runs = useQuery(getApiSimulationsByIdRunsOptions({ path: { id } }))

  if (removed) {
    return (
      <section className="flex flex-col gap-4">
        <BackToList />
        <Alert>
          <AlertTitle>This simulation was removed</AlertTitle>
          <AlertDescription>It is no longer on the server.</AlertDescription>
        </Alert>
      </section>
    )
  }

  if (simulation.error) {
    return (
      <section className="flex flex-col gap-4">
        <BackToList />
        <Alert variant="destructive">
          <AlertTitle>The simulation could not be loaded</AlertTitle>
          <AlertDescription>{describeFailure(simulation.error)}</AlertDescription>
        </Alert>
      </section>
    )
  }

  if (!simulation.data) {
    return (
      <section className="flex flex-col gap-4" aria-busy="true" aria-label="Loading the simulation">
        <BackToList />
        <Skeleton className="h-9 w-64" />
        <Skeleton className="h-64 w-full" />
      </section>
    )
  }

  const shown = simulation.data
  return (
    <section className="flex flex-col gap-6">
      <BackToList />

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-3">
          <h1 className="text-xl font-semibold">
            {nameOf(shown) ?? 'Simulation'}{' '}
            <span className="font-mono text-base" title={shown.id}>
              {shown.id.slice(0, 8)}
            </span>
          </h1>
          <StatusBadge status={shown.status} />
          <NameEditor simulation={shown} />
        </div>
        <LiveSign connected={connected} />
      </div>

      <div className="flex flex-col gap-2">
        <RunProgress simulation={shown} wide />
        {runs.data && <PaceLine simulation={shown} runs={runs.data} />}
        <SavedLine simulation={shown} />
      </div>

      {shown.status === 'FAILED' && (
        <Alert variant="destructive">
          <AlertTitle>The simulation failed</AlertTitle>
          <AlertDescription>
            {shown.error ?? 'The server gave no reason.'} It can be continued from where its beam
            was last saved.
          </AlertDescription>
        </Alert>
      )}

      <Controls simulation={shown} />
      <Button variant="outline" size="sm" className="w-fit" asChild>
        <Link to={copyOf(shown.id)}>
          <Copy />
          New simulation with these settings
        </Link>
      </Button>
      <Settings simulation={shown} />

      <h2 className="sr-only">Runs</h2>
      {runs.error ? (
        <Alert variant="destructive">
          <AlertTitle>The runs could not be loaded</AlertTitle>
          <AlertDescription>{describeFailure(runs.error)}</AlertDescription>
        </Alert>
      ) : runs.data ? (
        <RunCharts id={id} runs={runs.data} scaling={shown.spec.scaling} />
      ) : (
        <Skeleton className="h-64 w-full" />
      )}
    </section>
  )
}
