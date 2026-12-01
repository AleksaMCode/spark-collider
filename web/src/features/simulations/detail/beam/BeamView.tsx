import { useState } from 'react'
import type { RunSummary, ScalingSpec } from '@/api/generated/types.gen'
import type { ChartTheme } from '@/components/chart-theme'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { ToggleGroup, ToggleGroupItem } from '@/components/ui/toggle-group'
import { EventDisplay } from './EventDisplay'
import { RingView } from './RingView'

const VIEWS = { ring: 'Ring', collisions: 'Collisions' } as const
type View = keyof typeof VIEWS

const REMEMBERED = 'spark-collider.beam-view'

function isView(value: string | null): value is View {
  return value !== null && value in VIEWS
}

/** The view that was chosen last time, which is kept in the browser. */
function rememberedView(): View {
  try {
    const remembered = window.localStorage.getItem(REMEMBERED)
    return isView(remembered) ? remembered : 'ring'
  } catch {
    // A browser may refuse to keep anything.
    return 'ring'
  }
}

function remember(view: View) {
  try {
    window.localStorage.setItem(REMEMBERED, view)
  } catch {
    // Then it is not remembered.
  }
}

/** What the colours of the particles mean. */
function ChargeScale({ ramp }: { ramp: string[] }) {
  return (
    <div className="flex items-center gap-2 text-xs text-muted-foreground">
      <span>Charge 0</span>
      <span
        aria-hidden
        className="h-2 w-24 rounded-full"
        style={{ backgroundImage: `linear-gradient(to right, ${ramp.join(', ')})` }}
      />
      <span>1</span>
    </div>
  )
}

type BeamViewProps = {
  /** Everything the run that is shown reported; absent while it is being fetched. */
  summary: RunSummary | undefined
  /** Why the run could not be fetched, and how to ask for it again; absent unless it failed. */
  failure?: { message: string; retry: () => void }
  scaling: ScalingSpec
  theme: ChartTheme
}

/**
 * The beam after a run, looked at in one of two ways: as a whole, in a ring, or one recorded
 * collision at a time.
 */
export function BeamView({ summary, failure, scaling, theme }: BeamViewProps) {
  const [view, setView] = useState<View>(rememberedView)

  const choose = (value: string) => {
    // An empty value means the chosen view was clicked again: it stays chosen.
    if (isView(value)) {
      setView(value)
      remember(value)
    }
  }

  return (
    <section className="flex flex-col gap-4 rounded-xl border p-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h3 className="text-sm font-medium">Beam</h3>
          <p className="text-xs text-muted-foreground">
            {summary
              ? `After run ${summary.run}.`
              : failure
                ? 'The run could not be loaded.'
                : 'Loading the run.'}
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-4">
          <ChargeScale ramp={theme.ramp} />
          <ToggleGroup
            type="single"
            variant="outline"
            size="sm"
            value={view}
            onValueChange={choose}
            aria-label="How to look at the beam"
          >
            {Object.entries(VIEWS).map(([value, label]) => (
              <ToggleGroupItem key={value} value={value}>
                {label}
              </ToggleGroupItem>
            ))}
          </ToggleGroup>
        </div>
      </div>

      {!summary && failure ? (
        <Alert variant="destructive" className="h-72 content-center">
          <AlertTitle>The beam of this run could not be loaded</AlertTitle>
          <AlertDescription className="flex flex-col items-start gap-3">
            {failure.message}
            <Button variant="outline" size="sm" onClick={failure.retry}>
              Try again
            </Button>
          </AlertDescription>
        </Alert>
      ) : !summary ? (
        <div className="h-72" />
      ) : view === 'ring' ? (
        <RingView sample={summary.sample} run={summary.run} theme={theme} />
      ) : (
        // Another run starts at its first collision.
        <EventDisplay
          key={summary.run}
          events={summary.exampleCollisions}
          run={summary.run}
          scaling={scaling}
          theme={theme}
        />
      )}
    </section>
  )
}
