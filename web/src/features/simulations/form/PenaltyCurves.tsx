import { useMemo } from 'react'
import { Chart } from '@/components/Chart'
import { readChartTheme } from '@/components/chart-theme'
import { bestCharge, energyGained, PARTNERS, scalingOf, shareKept, writtenCharge } from './scaling'

/**
 * What the collision settings that are typed in at the moment do: how much of its share of the
 * collision energy a particle keeps, and how much energy it gains, for every charge it could
 * have. It is drawn again as the settings change, before anything is sent to the server.
 */
export function PenaltyCurves({ numbers }: { numbers: Record<string, string> }) {
  const theme = useMemo(() => readChartTheme(), [])
  const scaling = useMemo(() => scalingOf(numbers), [numbers])
  const kept = useMemo(() => scaling && shareKept(scaling, theme), [scaling, theme])
  const gained = useMemo(() => scaling && energyGained(scaling, theme), [scaling, theme])

  if (!scaling || !kept || !gained) {
    return (
      <p className="rounded-lg border border-dashed p-6 text-center text-sm text-muted-foreground">
        The effect of these settings is drawn here once all six are numbers.
      </p>
    )
  }

  const best = PARTNERS.map(
    (partner) => `${writtenCharge(bestCharge(partner, scaling))} against ${partner}`,
  )
  return (
    <div className="flex flex-col gap-3">
      <div className="grid gap-4 lg:grid-cols-2">
        <section className="flex flex-col gap-2 rounded-xl border p-4">
          <div>
            <h3 className="text-sm font-medium">Share kept</h3>
            <p className="text-xs text-muted-foreground">
              The part of its share of the collision energy a particle keeps, by its own charge. One
              line for each charge its partner may have.
            </p>
          </div>
          <Chart
            option={kept}
            className="h-56"
            label={`The part of its share a particle keeps, for every charge from 0 to 1, against partners of charge ${PARTNERS.join(', ')}.`}
          />
        </section>
        <section className="flex flex-col gap-2 rounded-xl border p-4">
          <div>
            <h3 className="text-sm font-medium">Energy gained</h3>
            <p className="text-xs text-muted-foreground">
              What a particle gains from one collision: its share, times the part it keeps.
            </p>
          </div>
          <Chart
            option={gained}
            className="h-56"
            label={`The energy a particle gains from one collision, for every charge from 0 to 1, against partners of charge ${PARTNERS.join(', ')}.`}
          />
        </section>
      </div>
      <p className="text-sm text-muted-foreground">
        A particle gains most with a charge of {best.slice(0, -1).join(', ')} and {best.at(-1)}. A
        higher charge claims a larger share but keeps less of it.
      </p>
    </div>
  )
}
