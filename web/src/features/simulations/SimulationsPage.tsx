import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router'
import { describeFailure } from '@/api/errors'
import { LiveSign } from '@/components/LiveSign'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { ToggleGroup, ToggleGroupItem } from '@/components/ui/toggle-group'
import { comparisonOf, MOST } from './compare/comparison'
import { Pager } from './Pager'
import { SimulationsTable } from './SimulationsTable'
import { isStatusFilter, STATUS_FILTERS, type StatusFilter } from './status'
import { isSimulationPage, useSimulationEvents } from './useSimulationEvents'
import { useSimulationPage } from './useSimulationPage'

/** The list of simulations: a filter, the table of one page, and the way to the other pages. */
export function SimulationsPage() {
  const [page, setPage] = useState(1)
  const [filter, setFilter] = useState<StatusFilter>('all')
  // The simulations ticked for a comparison. They stay ticked from page to page of the list, and
  // are no longer ticked once the server says they were removed. Since a removal can also happen
  // while the stream is not connected, they can all be unticked at once too.
  const [chosen, setChosen] = useState<string[]>([])
  const untick = (removed: string) => setChosen((current) => current.filter((id) => id !== removed))
  const { connected } = useSimulationEvents(untick)
  const choose = (id: string, ticked: boolean) =>
    setChosen((current) =>
      ticked
        ? [...current.filter((other) => other !== id), id]
        : current.filter((other) => other !== id),
    )
  const { data, error, isPending, isFetching, isPlaceholderData } = useSimulationPage(page, filter)

  // What was asked of a simulation from its row and could not be done.
  const [failure, setFailure] = useState<string>()
  const queryClient = useQueryClient()
  // The stream tells of what was done, and the list follows it. It is fetched again all the same:
  // the stream may not be connected just then.
  const fetchAgain = () => void queryClient.invalidateQueries({ predicate: isSimulationPage })

  // The page that is shown can stop existing: its simulations were removed, or left the filter.
  // Then the last page there is takes its place, decided while rendering and not afterwards.
  // Only the server's latest answer for this very page counts: a page kept from earlier, or one
  // still being fetched again, can tell of fewer pages than there are by now.
  const confirmed = data !== undefined && !isPlaceholderData && !isFetching && !error
  const lastPage = confirmed ? Math.max(data.pages, 1) : undefined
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
          {chosen.length > 0 && (
            <Button variant="ghost" onClick={() => setChosen([])}>
              Clear {chosen.length === 1 ? 'the 1 ticked' : `all ${chosen.length} ticked`}
            </Button>
          )}
          {chosen.length >= 2 ? (
            <Button variant="outline" asChild>
              <Link to={comparisonOf(chosen)}>Compare {chosen.length}</Link>
            </Button>
          ) : (
            <Button variant="outline" disabled title="Tick two to four simulations to compare them">
              Compare
            </Button>
          )}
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

      {failure && (
        <Alert variant="destructive">
          <AlertTitle>That could not be done</AlertTitle>
          <AlertDescription>{failure}</AlertDescription>
        </Alert>
      )}

      {error ? (
        <Alert variant="destructive">
          <AlertTitle>The simulations could not be loaded</AlertTitle>
          <AlertDescription>{describeFailure(error)}</AlertDescription>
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
        <SimulationsTable
          simulations={data.items}
          chosen={chosen}
          mayChooseMore={chosen.length < MOST}
          onChoose={choose}
          onFailure={setFailure}
          onDone={fetchAgain}
          onRemoved={untick}
        />
      )}

      {data && <Pager page={data.page} pages={data.pages} total={data.total} onPage={setPage} />}
    </section>
  )
}
