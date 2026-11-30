import { useState } from 'react'
import { Link } from 'react-router'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { ToggleGroup, ToggleGroupItem } from '@/components/ui/toggle-group'
import { Pager } from './Pager'
import { SimulationsTable } from './SimulationsTable'
import { isStatusFilter, STATUS_FILTERS, type StatusFilter } from './status'
import { useSimulationEvents } from './useSimulationEvents'
import { useSimulationPage } from './useSimulationPage'

/** Says whether the table is being kept up to date as things happen. */
function LiveSign({ connected }: { connected: boolean }) {
  return (
    <span className="flex items-center gap-2 text-xs text-muted-foreground" role="status">
      <span
        aria-hidden
        className={`size-2 rounded-full ${connected ? 'bg-emerald-500' : 'bg-muted-foreground/40'}`}
      />
      {connected ? 'Live' : 'Not connected'}
    </span>
  )
}

/** The list of simulations: a filter, the table of one page, and the way to the other pages. */
export function SimulationsPage() {
  const [page, setPage] = useState(1)
  const [filter, setFilter] = useState<StatusFilter>('all')
  const { connected } = useSimulationEvents()
  const { data, error, isPending } = useSimulationPage(page, filter)

  // The page that is shown can stop existing: its simulations were removed, or left the filter.
  // Then the last page there is takes its place, decided while rendering and not afterwards.
  const lastPage = data ? Math.max(data.pages, 1) : undefined
  if (lastPage !== undefined && page > lastPage) {
    setPage(lastPage)
  }

  const changeFilter = (value: string) => {
    // An empty value means the chosen filter was clicked again: it stays chosen.
    if (isStatusFilter(value)) {
      setFilter(value)
      setPage(1)
    }
  }

  return (
    <section className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-xl font-semibold">Simulations</h1>
        <div className="flex items-center gap-4">
          <LiveSign connected={connected} />
          <Button asChild>
            <Link to="/simulations/new">New simulation</Link>
          </Button>
        </div>
      </div>

      <ToggleGroup
        type="single"
        variant="outline"
        size="sm"
        value={filter}
        onValueChange={changeFilter}
        aria-label="Show simulations by status"
      >
        {Object.entries(STATUS_FILTERS).map(([value, { label }]) => (
          <ToggleGroupItem key={value} value={value}>
            {label}
          </ToggleGroupItem>
        ))}
      </ToggleGroup>

      {error ? (
        <Alert variant="destructive">
          <AlertTitle>The simulations could not be loaded</AlertTitle>
          <AlertDescription>
            {'message' in error && typeof error.message === 'string'
              ? error.message
              : 'The server did not answer. Check that it is running.'}
          </AlertDescription>
        </Alert>
      ) : isPending ? (
        <div className="flex flex-col gap-2" aria-busy="true" aria-label="Loading simulations">
          {Array.from({ length: 5 }, (_, row) => (
            <Skeleton key={row} className="h-9 w-full" />
          ))}
        </div>
      ) : data.items.length === 0 ? (
        <p className="rounded-lg border border-dashed p-8 text-center text-sm text-muted-foreground">
          {filter === 'all'
            ? 'There are no simulations yet.'
            : `No simulations are ${STATUS_FILTERS[filter].label.toLowerCase()}.`}
        </p>
      ) : (
        <SimulationsTable simulations={data.items} />
      )}

      {data && <Pager page={data.page} pages={data.pages} total={data.total} onPage={setPage} />}
    </section>
  )
}
