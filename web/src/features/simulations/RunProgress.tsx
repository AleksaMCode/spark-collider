import type { SimulationView } from '@/api/generated/types.gen'

const NUMBER = new Intl.NumberFormat()

/** How far a simulation is, as a bar and in words. */
export function RunProgress({ simulation, wide }: { simulation: SimulationView; wide?: boolean }) {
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
        className={`h-1.5 overflow-hidden rounded-full bg-muted ${wide ? 'w-full max-w-md' : 'w-28'}`}
      >
        <div
          className="h-full rounded-full bg-primary transition-[width] duration-300"
          style={{ width: `${percent}%` }}
        />
      </div>
      <span className="text-sm whitespace-nowrap text-muted-foreground tabular-nums">
        {NUMBER.format(completedRuns)} of {NUMBER.format(targetRuns)} runs
      </span>
    </div>
  )
}
