import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { ChevronLeft, ChevronRight } from 'lucide-react'
import { type ReactNode, useMemo, useState } from 'react'
import { describeFailure } from '@/api/errors'
import { getApiSimulationsByIdRunsByRunOptions } from '@/api/generated/@tanstack/react-query.gen'
import type { RunOverview, ScalingSpec } from '@/api/generated/types.gen'
import { Chart } from '@/components/Chart'
import { readChartTheme } from '@/components/chart-theme'
import { Button } from '@/components/ui/button'
import { BeamView } from './beam/BeamView'
import {
  chargeByRun,
  chargeDistribution,
  durationByRun,
  energyByRun,
  figure,
  particleSample,
} from './charts'
import { chargesOverRuns, columnsOf, usedSeveralDecays } from './heatmap'
import { computingPace, length } from './pace'
import { RunsTable } from './RunsTable'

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

function Figure({ name, value }: { name: string; value: string }) {
  return (
    <div className="rounded-xl border p-4">
      <dt className="text-xs text-muted-foreground">{name}</dt>
      <dd className="text-2xl font-semibold tabular-nums">{value}</dd>
    </div>
  )
}

type RunChartsProps = { id: string; runs: RunOverview[]; scaling: ScalingSpec }

/**
 * What the runs of a simulation reported. The two charts over the runs show all of them. The
 * rest is about one run: the latest, which is followed as runs complete, or one that was chosen.
 */
export function RunCharts({ id, runs, scaling }: RunChartsProps) {
  const theme = useMemo(() => readChartTheme(), [])
  // The number of the run that was chosen; none while the latest run is followed.
  const [chosen, setChosen] = useState<number>()
  const latest = runs.at(-1)
  // A run that was chosen can be gone: a simulation that is continued does runs again.
  const shown = runs.find((run) => run.run === chosen) ?? latest
  const following = shown === latest

  // Choosing the latest run is the same as following it, so that it does not stay behind when
  // the next one completes.
  const choose = (run: number) => {
    const first = runs[0]?.run ?? 1
    const within = Math.min(Math.max(Math.round(run), first), latest?.run ?? first)
    setChosen(within === latest?.run ? undefined : within)
  }

  // The particles and the collisions are only in the full summary of a run. While another one is
  // on its way the previous one stays on screen.
  // A run that could not be fetched says so, and can be asked for again.
  const {
    data: summary,
    error,
    refetch,
  } = useQuery({
    ...getApiSimulationsByIdRunsByRunOptions({ path: { id, run: shown?.run ?? 0 } }),
    enabled: shown !== undefined,
    placeholderData: keepPreviousData,
    // What was fetched on an earlier visit may be of a run that was done again since, while no
    // stream told of it: it is fetched again when the view opens, however recently it was
    // fetched. While the view is open, its stream keeps what was fetched up to date.
    refetchOnMount: 'always',
  })
  const failure = error
    ? { message: describeFailure(error), retry: () => void refetch() }
    : undefined

  const marked = following ? undefined : shown?.run
  const energy = useMemo(() => energyByRun(runs, theme, marked), [runs, theme, marked])
  const charge = useMemo(() => chargeByRun(runs, theme, marked), [runs, theme, marked])
  const duration = useMemo(() => durationByRun(runs, theme, marked), [runs, theme, marked])
  const computing = computingPace(runs)
  const spread = useMemo(() => chargesOverRuns(runs, theme, marked), [runs, theme, marked])
  // A click in the heat map is in one of its columns, which may stand for several runs.
  const chooseColumn = (column: number) => {
    const columns = columnsOf(runs)
    const picked = columns[Math.min(Math.max(Math.round(column), 0), columns.length - 1)]
    if (picked) {
      choose(picked.from)
    }
  }
  const distribution = useMemo(
    () => (shown ? chargeDistribution(shown, theme) : undefined),
    [shown, theme],
  )
  const sample = useMemo(
    () => (summary ? particleSample(summary.sample, theme) : undefined),
    [summary, theme],
  )

  if (!latest || !shown || !distribution) {
    return (
      <p className="rounded-lg border border-dashed p-8 text-center text-sm text-muted-foreground">
        No run has completed yet.
      </p>
    )
  }

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <p className="text-sm" aria-live="polite">
          {following ? (
            <>
              Showing the latest run, <span className="font-medium">run {shown.run}</span>.
            </>
          ) : (
            <>
              Showing <span className="font-medium">run {shown.run}</span> of {latest.run}.
            </>
          )}{' '}
          <span className="text-muted-foreground">Click a chart over the runs to choose one.</span>
        </p>
        <div className="flex items-center gap-2">
          {!following && (
            <Button variant="outline" size="sm" onClick={() => setChosen(undefined)}>
              Follow the latest run
            </Button>
          )}
          <Button
            variant="outline"
            size="icon-sm"
            aria-label="Previous run"
            disabled={shown.run <= runs[0].run}
            onClick={() => choose(shown.run - 1)}
          >
            <ChevronLeft />
          </Button>
          <Button
            variant="outline"
            size="icon-sm"
            aria-label="Next run"
            disabled={following}
            onClick={() => choose(shown.run + 1)}
          >
            <ChevronRight />
          </Button>
        </div>
      </div>

      <dl className="grid grid-cols-2 gap-4 lg:grid-cols-4">
        <Figure name="Particles" value={figure(shown.particleCount)} />
        <Figure name="Mean energy" value={figure(shown.meanEnergy)} />
        <Figure name="Highest energy" value={figure(shown.maxEnergy)} />
        <Figure name="Mean charge" value={figure(shown.meanCharge)} />
      </dl>

      <BeamView summary={summary} failure={failure} scaling={scaling} theme={theme} />

      <div className="grid gap-4 lg:grid-cols-2">
        <Panel title="Energy" note="Of the particles in the beam, after each run.">
          <Chart
            option={energy}
            onPick={choose}
            label={`Mean and highest energy after each of ${runs.length} runs. After run ${latest.run} the mean is ${figure(latest.meanEnergy)} and the highest ${figure(latest.maxEnergy)}.`}
          />
        </Panel>
        <Panel title="Mean charge" note="Of the particles in the beam, after each run.">
          <Chart
            option={charge}
            onPick={choose}
            label={`Mean charge after each of ${runs.length} runs. After run ${latest.run} it is ${figure(latest.meanCharge)}.`}
          />
        </Panel>
        <Panel
          title="Charges"
          note={`How many particles have each charge, after run ${shown.run}.`}
        >
          <Chart
            option={distribution}
            label={`Number of particles in each of ${shown.chargeHistogram.length} ranges of charge after run ${shown.run}.`}
          />
        </Panel>
        <Panel
          title="Particles"
          note={
            summary
              ? `A sample of ${summary.sample.length} particles after run ${summary.run}, by charge and energy.`
              : failure
                ? 'The sample of the particles could not be loaded.'
                : 'A sample of the particles, by charge and energy.'
          }
        >
          {sample && summary ? (
            <Chart
              option={sample}
              label={`Charge and energy of ${summary.sample.length} particles after run ${summary.run}.`}
            />
          ) : (
            <div className="h-64" />
          )}
        </Panel>
        <div className="lg:col-span-2">
          <Panel
            title="Charges over the runs"
            note={
              usedSeveralDecays(runs)
                ? 'How many particles had each charge after each run: runs from left to right, charge from the bottom up. Under it, how the seeds of each run decayed.'
                : 'How many particles had each charge after each run: runs from left to right, charge from the bottom up.'
            }
          >
            <Chart
              option={spread}
              onPick={chooseColumn}
              className={usedSeveralDecays(runs) ? 'h-80' : 'h-72'}
              label={`How the charges of the beam were spread after each of ${runs.length} runs: runs from left to right, charge from the bottom up, and more colour where more particles had that charge.`}
            />
          </Panel>
        </div>
        {computing !== undefined && (
          <div className="lg:col-span-2">
            <Panel
              title="Computing time"
              note="How long the server computed each run, without saving what it reported."
            >
              <Chart
                option={duration}
                onPick={choose}
                className="h-48"
                label={`How long the server computed each of ${runs.length} runs. The latest ones took ${length(computing)} each.`}
              />
            </Panel>
          </div>
        )}
      </div>
      <RunsTable id={id} runs={runs} shown={shown.run} onPick={choose} />
    </div>
  )
}
