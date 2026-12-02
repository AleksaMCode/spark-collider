import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import type { RunOverview } from '@/api/generated/types.gen'
import { idOf, run } from '@/test/data'
import { RUNS_PER_PAGE, RunsTable } from './RunsTable'

/** Runs 1 to the given number, in run order. */
function runsTo(last: number): RunOverview[] {
  return Array.from({ length: last }, (_, index) => run(index + 1))
}

/** The numbers of the runs the table shows, from its first row down. */
function shownRuns(): number[] {
  return screen
    .getAllByRole('row')
    .slice(1)
    .map((row) => Number(within(row).getAllByRole('cell')[0].textContent))
}

function show(runs: RunOverview[], shown = runs.length) {
  const onPick = vi.fn()
  const view = render(<RunsTable id={idOf(1)} runs={runs} shown={shown} onPick={onPick} />)
  return { onPick, user: userEvent.setup(), ...view }
}

async function openTable(user: ReturnType<typeof userEvent.setup>) {
  await user.click(screen.getByRole('button', { name: 'Table of runs' }))
}

describe('the table of runs', () => {
  it('is closed until it is asked for, and closed again the same way', async () => {
    const { user } = show(runsTo(3))
    const toggle = screen.getByRole('button', { name: 'Table of runs' })

    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    expect(screen.queryByRole('table')).not.toBeInTheDocument()

    await user.click(toggle)
    expect(toggle).toHaveAttribute('aria-expanded', 'true')
    expect(screen.getByRole('table')).toBeInTheDocument()

    await user.click(toggle)
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
  })

  it('has a row for every run, the newest first, with its figures', async () => {
    const { user } = show([
      run(1),
      run(2, { meanCharge: 0.123456, decayMode: 'PAIR_PRODUCTION', durationMillis: 1500 }),
    ])
    await openTable(user)

    expect(screen.getAllByRole('columnheader').map((head) => head.textContent)).toEqual([
      'Run',
      'Mean charge',
      'Mean energy',
      'Highest energy',
      'Total energy',
      'Particles',
      'Decay',
      'Computing',
      'Completed',
    ])
    expect(shownRuns()).toEqual([2, 1])
    const cells = within(screen.getAllByRole('row')[1])
      .getAllByRole('cell')
      .map((cell) => cell.textContent)
    // Run 2 of the test data: its energies grow with its number.
    expect(cells.slice(0, 8)).toEqual([
      '2',
      '0.123',
      '20',
      '200',
      new Intl.NumberFormat(undefined, { notation: 'compact' }).format(40_000),
      new Intl.NumberFormat().format(2000),
      'Pair production',
      '1.5 s',
    ])
    expect(within(screen.getAllByRole('row')[1]).getByRole('time')).toHaveAttribute(
      'datetime',
      run(2).completedAt,
    )
  })

  it('leaves out what was not measured for a run', async () => {
    const { user } = show([run(1, { durationMillis: undefined, completedAt: undefined })])
    await openTable(user)

    const cells = within(screen.getAllByRole('row')[1]).getAllByRole('cell')
    expect(cells[7]).toHaveTextContent(/^–$/)
    expect(cells[8]).toHaveTextContent(/^–$/)
  })

  it('shows a page of runs at a time, and says how many there are', async () => {
    const { user } = show(runsTo(RUNS_PER_PAGE * 2 + 5))
    await openTable(user)

    expect(shownRuns()).toHaveLength(RUNS_PER_PAGE)
    expect(shownRuns()[0]).toBe(105)
    expect(screen.getByText('105 runs')).toBeInTheDocument()
    expect(screen.getByText('Page 1 of 3')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Previous page' })).toBeDisabled()

    await user.click(screen.getByRole('button', { name: 'Next page' }))
    expect(shownRuns()[0]).toBe(55)
    await user.click(screen.getByRole('button', { name: 'Next page' }))
    // The oldest runs are on the last page.
    expect(shownRuns()).toEqual([5, 4, 3, 2, 1])
    expect(screen.getByRole('button', { name: 'Next page' })).toBeDisabled()
  })

  it('has a run that completes at the top of its first page', async () => {
    const { user, rerender, onPick } = show(runsTo(3))
    await openTable(user)

    rerender(<RunsTable id={idOf(1)} runs={runsTo(4)} shown={4} onPick={onPick} />)

    expect(shownRuns()).toEqual([4, 3, 2, 1])
    expect(screen.getByText('4 runs')).toBeInTheDocument()
  })

  it('stays on a page there is when runs are done again from an older snapshot', async () => {
    const { user, rerender, onPick } = show(runsTo(RUNS_PER_PAGE + 1))
    await openTable(user)
    await user.click(screen.getByRole('button', { name: 'Next page' }))
    expect(shownRuns()).toEqual([1])

    rerender(<RunsTable id={idOf(1)} runs={runsTo(2)} shown={2} onPick={onPick} />)

    expect(screen.getByText('Page 1 of 1')).toBeInTheDocument()
    expect(shownRuns()).toEqual([2, 1])
  })

  it('does not go back to a later page by itself as the runs are done again', async () => {
    const { user, rerender, onPick } = show(runsTo(RUNS_PER_PAGE * 2 + 1))
    const withRuns = (last: number) =>
      rerender(<RunsTable id={idOf(1)} runs={runsTo(last)} shown={last} onPick={onPick} />)
    await openTable(user)
    await user.click(screen.getByRole('button', { name: 'Next page' }))
    await user.click(screen.getByRole('button', { name: 'Next page' }))
    expect(screen.getByText('Page 3 of 3')).toBeInTheDocument()

    // Continued from an older snapshot, the simulation has two runs, and does the rest again.
    withRuns(2)
    expect(screen.getByText('Page 1 of 1')).toBeInTheDocument()

    // The table stays where it was put, on the newest runs, as pages are added behind it.
    withRuns(RUNS_PER_PAGE + 1)
    expect(screen.getByText('Page 1 of 2')).toBeInTheDocument()
    expect(shownRuns()[0]).toBe(RUNS_PER_PAGE + 1)
    withRuns(RUNS_PER_PAGE * 2 + 1)
    expect(screen.getByText('Page 1 of 3')).toBeInTheDocument()

    // Going to another page still works as before.
    await user.click(screen.getByRole('button', { name: 'Next page' }))
    expect(screen.getByText('Page 2 of 3')).toBeInTheDocument()
  })

  it('marks the run the page shows, and asks for another to be shown', async () => {
    const { user, onPick } = show(runsTo(3), 2)
    await openTable(user)

    const marked = screen.getAllByRole('row').filter((row) => row.getAttribute('aria-current'))
    expect(marked).toHaveLength(1)
    expect(within(marked[0]).getAllByRole('cell')[0]).toHaveTextContent('2')

    await user.click(screen.getByRole('button', { name: 'Show run 1' }))
    expect(onPick).toHaveBeenCalledExactlyOnceWith(1)
  })
})

describe('the file of the runs', () => {
  it('is asked of the server, and saved, whether the table is open or not', async () => {
    const { user } = show(runsTo(3))

    const link = screen.getByRole('link', { name: 'Download as CSV' })
    expect(link).toHaveAttribute('href', `/api/simulations/${idOf(1)}/runs.csv`)
    expect(link).toHaveAttribute('download')

    await openTable(user)
    expect(screen.getByRole('link', { name: 'Download as CSV' })).toBe(link)
  })
})
