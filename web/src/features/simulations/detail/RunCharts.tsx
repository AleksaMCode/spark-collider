import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { type ReactNode, useMemo } from 'react'
import { getApiSimulationsByIdRunsByRunOptions } from '@/api/generated/@tanstack/react-query.gen'
import type { RunOverview } from '@/api/generated/types.gen'
import { Chart } from '@/components/Chart'
import { readChartTheme } from '@/components/chart-theme'
import { chargeByRun, chargeDistribution, energyByRun, figure, particleSample } from './charts'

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

/** What the runs of a simulation reported: the latest figures, and how they came about. */
export function RunCharts({ id, runs }: { id: string; runs: RunOverview[] }) {
  const theme = useMemo(() => readChartTheme(), [])
  const latest = runs.at(-1)

  // The particles themselves are only in the full summary of a run, which is fetched for the
  // latest one. While the next one is on its way the previous one stays on screen.
  const { data: summary } = useQuery({
    ...getApiSimulationsByIdRunsByRunOptions({ path: { id, run: latest?.run ?? 0 } }),
    enabled: latest !== undefined,
    placeholderData: keepPreviousData,
  })

  const energy = useMemo(() => energyByRun(runs, theme), [runs, theme])
  const charge = useMemo(() => chargeByRun(runs, theme), [runs, theme])
  const distribution = useMemo(
    () => (latest ? chargeDistribution(latest, theme) : undefined),
    [latest, theme],
  )
  const sample = useMemo(
    () => (summary ? particleSample(summary.sample, theme) : undefined),
    [summary, theme],
  )

  if (!latest || !distribution) {
    return (
      <p className="rounded-lg border border-dashed p-8 text-center text-sm text-muted-foreground">
        No run has completed yet.
      </p>
    )
  }

  return (
    <div className="flex flex-col gap-4">
      <dl className="grid grid-cols-2 gap-4 lg:grid-cols-4">
        <Figure name="Particles" value={figure(latest.particleCount)} />
        <Figure name="Mean energy" value={figure(latest.meanEnergy)} />
        <Figure name="Highest energy" value={figure(latest.maxEnergy)} />
        <Figure name="Mean charge" value={figure(latest.meanCharge)} />
      </dl>

      <div className="grid gap-4 lg:grid-cols-2">
        <Panel title="Energy" note="Of the particles in the beam, after each run.">
          <Chart
            option={energy}
            label={`Mean and highest energy after each of ${runs.length} runs. After run ${latest.run} the mean is ${figure(latest.meanEnergy)} and the highest ${figure(latest.maxEnergy)}.`}
          />
        </Panel>
        <Panel title="Mean charge" note="Of the particles in the beam, after each run.">
          <Chart
            option={charge}
            label={`Mean charge after each of ${runs.length} runs. After run ${latest.run} it is ${figure(latest.meanCharge)}.`}
          />
        </Panel>
        <Panel
          title="Charges"
          note={`How many particles have each charge, after run ${latest.run}.`}
        >
          <Chart
            option={distribution}
            label={`Number of particles in each of ${latest.chargeHistogram.length} ranges of charge after run ${latest.run}.`}
          />
        </Panel>
        <Panel
          title="Particles"
          note={
            summary
              ? `A sample of ${summary.sample.length} particles after run ${summary.run}, by charge and energy.`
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
      </div>
    </div>
  )
}
