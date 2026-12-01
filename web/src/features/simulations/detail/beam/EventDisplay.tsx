import { ChevronLeft, ChevronRight } from 'lucide-react'
import { useState } from 'react'
import type { CollisionEvent, CollisionOutcome, ScalingSpec } from '@/api/generated/types.gen'
import type { ChartTheme } from '@/components/chart-theme'
import { Button } from '@/components/ui/button'
import { chargeColor } from './chargeColor'

const SHORT = new Intl.NumberFormat(undefined, { maximumFractionDigits: 3 })

function short(value: number): string {
  return SHORT.format(value)
}

/** One of the two particles of a collision, with everything that happened to it. */
type Side = {
  name: string
  charge: number
  energyBefore: number
  split: number
  individualPenalty: number
  scale: number
  gain: number
}

function sidesOf(outcome: CollisionOutcome): [Side, Side] {
  return [
    {
      name: 'Particle 1',
      charge: outcome.first.charge,
      energyBefore: outcome.first.energy,
      split: outcome.firstSplit,
      individualPenalty: outcome.firstIndividualPenalty,
      scale: outcome.firstScale,
      gain: outcome.firstSplit * outcome.firstScale,
    },
    {
      name: 'Particle 2',
      charge: outcome.second.charge,
      energyBefore: outcome.second.energy,
      split: outcome.secondSplit,
      individualPenalty: outcome.secondIndividualPenalty,
      scale: outcome.secondScale,
      gain: outcome.secondSplit * outcome.secondScale,
    },
  ]
}

const WIDTH = 360
const HEIGHT = 220
const CENTER = { x: WIDTH / 2, y: HEIGHT / 2 }
/** The two particles leave the collision in these directions, in degrees. */
const LEAVING = [-55, 125]

type DrawingProps = { sides: [Side, Side]; collisionEnergy: number; theme: ChartTheme }

/**
 * The collision as a drawing: the two particles come in from the left and the right, coloured by
 * their charge, and leave on tracks that are as long as the energy they gained. The rings stand
 * for a detector; they are decoration.
 */
function Drawing({ sides, collisionEnergy, theme }: DrawingProps) {
  const arriving = [
    { x: 16, y: CENTER.y },
    { x: WIDTH - 16, y: CENTER.y },
  ]
  return (
    <svg
      viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
      role="img"
      aria-label={`A collision of a particle of charge ${short(sides[0].charge)} and a particle of charge ${short(sides[1].charge)}. The first gained ${short(sides[0].gain)} of energy and the second ${short(sides[1].gain)}.`}
      className="h-56 w-full"
    >
      {[36, 68, 100].map((radius) => (
        <circle
          key={radius}
          cx={CENTER.x}
          cy={CENTER.y}
          r={radius}
          fill="none"
          stroke={theme.grid}
          strokeWidth={1}
        />
      ))}
      {sides.map((side, index) => {
        const color = chargeColor(side.charge, theme.ramp)
        const direction = (LEAVING[index] * Math.PI) / 180
        // At least a stub, so that a particle that gained nothing is still seen to leave.
        const length = 12 + 88 * Math.min(1, collisionEnergy > 0 ? side.gain / collisionEnergy : 0)
        const leaving = {
          x: CENTER.x + Math.cos(direction) * length,
          y: CENTER.y + Math.sin(direction) * length,
        }
        return (
          <g key={side.name}>
            <line
              x1={arriving[index].x}
              y1={arriving[index].y}
              x2={CENTER.x}
              y2={CENTER.y}
              stroke={color}
              strokeWidth={2}
              strokeDasharray="5 4"
            />
            <line
              x1={CENTER.x}
              y1={CENTER.y}
              x2={leaving.x}
              y2={leaving.y}
              stroke={color}
              strokeWidth={4}
              strokeLinecap="round"
            />
            <circle
              cx={leaving.x}
              cy={leaving.y}
              r={5}
              fill={color}
              stroke={theme.surface}
              strokeWidth={2}
            />
            <text
              x={arriving[index].x + (index === 0 ? 2 : -2)}
              y={CENTER.y - 8}
              textAnchor={index === 0 ? 'start' : 'end'}
              fontSize={11}
              fill={theme.ink}
            >
              {index + 1}
            </text>
          </g>
        )
      })}
      <circle cx={CENTER.x} cy={CENTER.y} r={3} fill={theme.text} />
    </svg>
  )
}

/** The scaling equation with the values of one particle of the collision written into it. */
function Equation({
  side,
  number,
  outcome,
  scaling,
}: {
  side: Side
  number: number
  outcome: CollisionOutcome
  scaling: ScalingSpec
}) {
  return (
    <p className="font-mono text-xs leading-relaxed">
      scale<sub>{number}</sub> = 1 − [{short(scaling.k1)} × {short(side.individualPenalty)} +{' '}
      {short(1 - scaling.k1)} × {short(outcome.collisionPenalty)}] ={' '}
      <span className="font-semibold">{short(side.scale)}</span>
    </p>
  )
}

type EventDisplayProps = {
  /** The collisions that were recorded in the run. */
  events: CollisionEvent[]
  run: number
  scaling: ScalingSpec
  theme: ChartTheme
}

/**
 * One collision of a run at a time, as it really happened: a drawing of it, every value of the
 * scaling equation, and the equation with those values written in.
 */
export function EventDisplay({ events, run, scaling, theme }: EventDisplayProps) {
  const [chosen, setChosen] = useState(0)

  if (events.length === 0) {
    return (
      <p className="p-8 text-center text-sm text-muted-foreground">
        Run {run} recorded no collisions.
      </p>
    )
  }

  // Another run can have fewer collisions than the one that was being looked at.
  const index = Math.min(chosen, events.length - 1)
  const { crossing, outcome } = events[index]
  const sides = sidesOf(outcome)
  const rows: [string, (side: Side) => number][] = [
    ['Charge', (side) => side.charge],
    ['Energy before', (side) => side.energyBefore],
    ['Share of the collision energy', (side) => side.split],
    ['Individual penalty', (side) => side.individualPenalty],
    ['Scaling factor', (side) => side.scale],
    ['Energy gained', (side) => side.gain],
    ['Energy after', (side) => side.energyBefore + side.gain],
  ]

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-sm text-muted-foreground" aria-live="polite">
          Collision {index + 1} of {events.length}, in crossing {crossing} of run {run}
        </p>
        <div className="flex gap-2">
          <Button
            variant="outline"
            size="icon-sm"
            aria-label="Previous collision"
            disabled={index === 0}
            onClick={() => setChosen(index - 1)}
          >
            <ChevronLeft />
          </Button>
          <Button
            variant="outline"
            size="icon-sm"
            aria-label="Next collision"
            disabled={index === events.length - 1}
            onClick={() => setChosen(index + 1)}
          >
            <ChevronRight />
          </Button>
        </div>
      </div>

      <div className="grid items-start gap-6 lg:grid-cols-2">
        <Drawing sides={sides} collisionEnergy={scaling.collisionEnergy} theme={theme} />

        <div className="flex flex-col gap-4">
          <table className="w-full text-sm">
            <thead>
              <tr className="text-left text-muted-foreground">
                <td />
                {sides.map((side) => (
                  <th key={side.name} scope="col" className="pb-1 text-right font-normal">
                    <span
                      aria-hidden
                      className="mr-1.5 inline-block size-2 rounded-full"
                      style={{ backgroundColor: chargeColor(side.charge, theme.ramp) }}
                    />
                    {side.name}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {rows.map(([name, value]) => (
                <tr key={name} className="border-t">
                  <th scope="row" className="py-1 text-left font-normal text-muted-foreground">
                    {name}
                  </th>
                  {sides.map((side) => (
                    <td key={side.name} className="py-1 text-right tabular-nums">
                      {short(value(side))}
                    </td>
                  ))}
                </tr>
              ))}
              <tr className="border-t">
                <th scope="row" className="py-1 text-left font-normal text-muted-foreground">
                  Collision penalty
                </th>
                <td colSpan={2} className="py-1 text-right tabular-nums">
                  {short(outcome.collisionPenalty)} for both
                </td>
              </tr>
            </tbody>
          </table>

          <div className="flex flex-col gap-1">
            <p className="text-xs text-muted-foreground">
              scale = 1 − [k1 × individual penalty + (1 − k1) × collision penalty]
            </p>
            {sides.map((side, at) => (
              <Equation
                key={side.name}
                side={side}
                number={at + 1}
                outcome={outcome}
                scaling={scaling}
              />
            ))}
          </div>
        </div>
      </div>
    </div>
  )
}
