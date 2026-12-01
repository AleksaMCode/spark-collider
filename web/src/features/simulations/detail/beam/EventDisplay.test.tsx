import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { ChartTheme } from '@/components/chart-theme'
import { collision, SPEC } from '@/test/data'
import { EventDisplay } from './EventDisplay'

const THEME: ChartTheme = {
  series: ['#111111', '#222222'],
  ink: '#333333',
  grid: '#444444',
  axis: '#555555',
  surface: '#666666',
  text: '#777777',
  ramp: ['#000000', '#ffffff'],
}

const EVENTS = [collision(3, 10), collision(7, 20), collision(12, 30)]

function show(events = EVENTS) {
  render(<EventDisplay events={events} run={4} scaling={SPEC.scaling} theme={THEME} />)
  return userEvent.setup()
}

/** The values of a row of the table, for the two particles. */
function row(name: string): string[] {
  const cells = within(screen.getByRole('row', { name: new RegExp(`^${name}`) })).getAllByRole(
    'cell',
  )
  return cells.map((cell) => cell.textContent ?? '')
}

describe('the display of a collision', () => {
  it('gives every value of the collision, for both particles', () => {
    show()

    expect(row('Charge')).toEqual(['0.8', '0.2'])
    expect(row('Energy before')).toEqual(['10', '1'])
    expect(row('Share of the collision energy')).toEqual(['4.2', '1.05'])
    expect(row('Individual penalty')).toEqual(['0.989', '0.011'])
    expect(row('Scaling factor')).toEqual(['0.256', '0.744'])
    // What a particle gains is its share times its scaling factor.
    expect(row('Energy gained')).toEqual(['1.075', '0.781'])
    expect(row('Energy after')).toEqual(['11.075', '1.781'])
    expect(row('Collision penalty')).toEqual(['0.5 for both'])
  })

  it('writes the scaling equation with the values of each particle in it', () => {
    show()

    expect(
      screen.getByText('scale = 1 − [k1 × individual penalty + (1 − k1) × collision penalty]'),
    ).toBeInTheDocument()
    expect(screen.getByText(/0\.989/, { selector: 'p' })).toHaveTextContent(
      'scale1 = 1 − [0.5 × 0.989 + 0.5 × 0.5] = 0.256',
    )
    expect(screen.getByText(/0\.011/, { selector: 'p' })).toHaveTextContent(
      'scale2 = 1 − [0.5 × 0.011 + 0.5 × 0.5] = 0.744',
    )
  })

  it('draws the collision, and says in words what the drawing shows', () => {
    show()

    expect(screen.getByRole('img')).toHaveAccessibleName(
      'A collision of a particle of charge 0.8 and a particle of charge 0.2. The first gained 1.075 of energy and the second 0.781.',
    )
  })

  it('goes through the collisions of the run one at a time', async () => {
    const user = show()
    const previous = screen.getByRole('button', { name: 'Previous collision' })
    const next = screen.getByRole('button', { name: 'Next collision' })

    expect(screen.getByText('Collision 1 of 3, in crossing 3 of run 4')).toBeInTheDocument()
    expect(previous).toBeDisabled()

    await user.click(next)
    expect(screen.getByText('Collision 2 of 3, in crossing 7 of run 4')).toBeInTheDocument()
    expect(row('Energy before')).toEqual(['20', '1'])

    await user.click(next)
    expect(screen.getByText('Collision 3 of 3, in crossing 12 of run 4')).toBeInTheDocument()
    expect(next).toBeDisabled()

    await user.click(previous)
    expect(screen.getByText('Collision 2 of 3, in crossing 7 of run 4')).toBeInTheDocument()
  })

  it('says so when the run recorded no collisions', () => {
    show([])

    expect(screen.getByText('Run 4 recorded no collisions.')).toBeInTheDocument()
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
  })

  it('draws a particle that gained nothing as leaving all the same', () => {
    const nothingGained = collision(1, 5)
    nothingGained.outcome.firstScale = 0
    show([nothingGained])

    expect(row('Energy gained')).toEqual(['0', '0.781'])
    expect(screen.getByRole('img')).toBeInTheDocument()
  })
})
