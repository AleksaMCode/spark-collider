import { useEffect, useRef } from 'react'
import type { Particle } from '@/api/generated/types.gen'
import type { ChartTheme } from '@/components/chart-theme'
import { positionAt, type RingParticle, ringParticles, ringShape } from './ring'

/** A new sample takes this long to take the place of the one before it, in seconds. */
const CHANGE = 0.6
/** A flash is shown for this long, in seconds. */
const FLASH = 0.45
/** About this many flashes start each second. */
const FLASHES_A_SECOND = 6

type Flash = { particle: number; since: number }

/** What the ring is drawing, which the drawing loop reads and changes between frames. */
type Scene = {
  particles: RingParticle[]
  /** The sample that is being replaced, while it fades. */
  before: RingParticle[]
  changedAt: number
  flashes: Flash[]
}

/** Whether the system was asked for less motion, which can change while the ring is shown. */
function lessMotionQuery(): MediaQueryList | undefined {
  return window.matchMedia?.('(prefers-reduced-motion: reduce)')
}

function draw(
  context: CanvasRenderingContext2D,
  scene: Scene,
  seconds: number,
  width: number,
  height: number,
  theme: ChartTheme,
) {
  const shape = ringShape(width, height)
  context.clearRect(0, 0, width, height)

  // The pipe the beam runs in.
  context.lineWidth = shape.band * 2 + 10
  context.strokeStyle = theme.grid
  context.globalAlpha = 0.5
  context.beginPath()
  context.arc(shape.centerX, shape.centerY, shape.radius, 0, 2 * Math.PI)
  context.stroke()

  const changing = Math.min(1, (seconds - scene.changedAt) / CHANGE)
  const dots = (particles: RingParticle[], alpha: number) => {
    if (alpha <= 0) {
      return
    }
    context.globalAlpha = alpha
    for (const particle of particles) {
      const { x, y } = positionAt(particle, seconds, shape)
      context.fillStyle = particle.color
      context.beginPath()
      context.arc(x, y, particle.size, 0, 2 * Math.PI)
      context.fill()
    }
  }
  dots(scene.before, 0.85 * (1 - changing))
  dots(scene.particles, 0.85 * changing)

  // Collisions: a ring that widens and fades where a particle is.
  context.lineWidth = 1.5
  context.strokeStyle = theme.text
  for (const flash of scene.flashes) {
    const particle = scene.particles[flash.particle]
    const age = (seconds - flash.since) / FLASH
    if (!particle || age < 0 || age > 1) {
      continue
    }
    const { x, y } = positionAt(particle, seconds, shape)
    context.globalAlpha = 0.7 * (1 - age)
    context.beginPath()
    context.arc(x, y, particle.size + 2 + age * 10, 0, 2 * Math.PI)
    context.stroke()
  }
  context.globalAlpha = 1
}

type RingViewProps = { sample: Particle[]; run: number; theme: ChartTheme }

/**
 * The beam as a ring of circling particles. It is an illustration: the colour of a particle is
 * its charge and its size its energy, as sampled after the run, but where the particles are and
 * where they flash is made up. For whoever asked their system for less motion it stands still.
 */
export function RingView({ sample, run, theme }: RingViewProps) {
  const canvas = useRef<HTMLCanvasElement>(null)
  const scene = useRef<Scene>({ particles: [], before: [], changedAt: 0, flashes: [] })
  const clock = useRef<{ startedAt?: number; seconds: number }>({ seconds: 0 })
  // Draws the ring as it is at the moment the clock stands at, without waiting for a frame.
  const redraw = useRef(() => {})

  // The drawing loop. It is started once and reads the newest sample by itself, so a run that
  // completes neither restarts it nor wipes what is on screen.
  useEffect(() => {
    const element = canvas.current
    const context = element?.getContext('2d')
    if (!element || !context) {
      return
    }
    const lessMotion = lessMotionQuery()
    let still = lessMotion?.matches ?? false
    let size = { width: 0, height: 0 }
    let frame = 0

    const fit = () => {
      const { width, height } = element.getBoundingClientRect()
      const sharpness = window.devicePixelRatio || 1
      element.width = Math.round(width * sharpness)
      element.height = Math.round(height * sharpness)
      context.setTransform(sharpness, 0, 0, sharpness, 0, 0)
      size = { width, height }
    }

    const paint = () => {
      const shown = scene.current
      if (still) {
        // No fading and no flashes: the sample as it is, standing still.
        const settled = { ...shown, before: [], changedAt: -CHANGE, flashes: [] }
        draw(context, settled, 0, size.width, size.height, theme)
      } else {
        draw(context, shown, clock.current.seconds, size.width, size.height, theme)
      }
    }

    const nextFrame = (now: number) => {
      clock.current.startedAt ??= now
      const seconds = (now - clock.current.startedAt) / 1000
      const elapsed = seconds - clock.current.seconds
      clock.current.seconds = seconds
      const shown = scene.current
      shown.flashes = shown.flashes.filter((flash) => seconds - flash.since < FLASH)
      if (shown.particles.length > 1 && Math.random() < elapsed * FLASHES_A_SECOND) {
        shown.flashes.push({
          particle: Math.floor(Math.random() * shown.particles.length),
          since: seconds,
        })
      }
      paint()
      frame = requestAnimationFrame(nextFrame)
    }

    fit()
    redraw.current = paint
    const resized = new ResizeObserver(() => {
      // Giving a canvas another size wipes it.
      fit()
      paint()
    })
    resized.observe(element)
    if (!still) {
      frame = requestAnimationFrame(nextFrame)
    }

    // Asking for less motion while the ring is shown stops it at once. Asking for motion again
    // starts it where it stood: the clock goes on from the moment it was stopped at.
    const motionChanged = (change: MediaQueryListEvent) => {
      if (change.matches === still) {
        return
      }
      still = change.matches
      cancelAnimationFrame(frame)
      if (still) {
        paint()
      } else {
        clock.current.startedAt = performance.now() - clock.current.seconds * 1000
        frame = requestAnimationFrame(nextFrame)
      }
    }
    lessMotion?.addEventListener?.('change', motionChanged)

    return () => {
      cancelAnimationFrame(frame)
      lessMotion?.removeEventListener?.('change', motionChanged)
      resized.disconnect()
      redraw.current = () => {}
    }
  }, [theme])

  // A new sample takes the place of the one that is shown, which fades out. The first sample
  // has nothing to take the place of, and is there at once. Either way the ring is drawn right
  // away: a browser hardly gives a page that is in the background any frames.
  useEffect(() => {
    const before = scene.current.particles
    scene.current = {
      particles: ringParticles(sample, theme.ramp),
      before,
      changedAt: before.length > 0 ? clock.current.seconds : -CHANGE,
      flashes: [],
    }
    redraw.current()
  }, [sample, theme])

  return (
    <figure className="flex flex-col gap-2">
      <canvas
        ref={canvas}
        role="img"
        aria-label={`An illustration of ${sample.length} particles sampled after run ${run}, circling a ring. Their colour stands for their charge and their size for how much energy they have compared with each other.`}
        className="h-72 w-full"
      />
      <figcaption className="text-xs text-muted-foreground">
        An illustration of {sample.length} particles sampled after run {run}. Colour is a particle's
        charge, and size how much energy it has compared with the others. Where they are, and where
        they flash, is not from the simulation.
      </figcaption>
    </figure>
  )
}
