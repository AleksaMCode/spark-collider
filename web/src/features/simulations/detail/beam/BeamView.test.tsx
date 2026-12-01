import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { ChartTheme } from '@/components/chart-theme'
import { SPEC, summary } from '@/test/data'
import { BeamView } from './BeamView'
import { RingView } from './RingView'

const THEME: ChartTheme = {
  series: ['#111111', '#222222'],
  ink: '#333333',
  grid: '#444444',
  axis: '#555555',
  surface: '#666666',
  text: '#777777',
  ramp: ['#000000', '#ffffff'],
}

/** What was drawn on the canvas: every circle, with the colour it was filled or drawn in. */
let circles: { radius: number; color: string }[]
/** The frames that are waiting to be drawn. */
let frames: FrameRequestCallback[]
let lessMotion: boolean
/** Who is told when the system is asked for less motion, or for motion again. */
let motionListeners: Set<(change: { matches: boolean }) => void>

/** Asks the system for less motion, or for motion again, while the page is open. */
function askForLessMotion(asked: boolean) {
  lessMotion = asked
  for (const listener of motionListeners) {
    listener({ matches: asked })
  }
}

/** Lets the canvas be drawn on, and keeps what is drawn. */
function giveCanvasSomethingToDrawOn() {
  circles = []
  const context = {
    fillStyle: '',
    strokeStyle: '',
    lineWidth: 0,
    globalAlpha: 1,
    clearRect: () => {
      circles = []
    },
    setTransform: vi.fn(),
    beginPath: vi.fn(),
    stroke: vi.fn(),
    fill: vi.fn(),
    arc(_x: number, _y: number, radius: number) {
      circles.push({ radius, color: String(this.fillStyle) })
    },
  }
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(context as never)
}

/** Draws the next frame, as the browser would at the given moment. */
function drawFrame(milliseconds: number) {
  const waiting = frames
  frames = []
  for (const frame of waiting) {
    frame(milliseconds)
  }
}

beforeEach(() => {
  frames = []
  lessMotion = false
  vi.stubGlobal('requestAnimationFrame', (frame: FrameRequestCallback) => frames.push(frame))
  vi.stubGlobal('cancelAnimationFrame', () => {
    frames = []
  })
  motionListeners = new Set()
  vi.stubGlobal('matchMedia', () => ({
    get matches() {
      return lessMotion
    },
    addEventListener: (_: string, listener: (change: { matches: boolean }) => void) =>
      motionListeners.add(listener),
    removeEventListener: (_: string, listener: (change: { matches: boolean }) => void) =>
      motionListeners.delete(listener),
  }))
  giveCanvasSomethingToDrawOn()
  // No flashes, which come at random and are circles too.
  vi.spyOn(Math, 'random').mockReturnValue(1)
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

describe('the ring', () => {
  const { sample } = summary(4)

  it('says in words what it shows, and that it is an illustration', () => {
    render(<RingView sample={sample} run={4} theme={THEME} />)

    expect(screen.getByRole('img')).toHaveAccessibleName(/2 particles sampled after run 4/)
    expect(screen.getByText(/^An illustration of/)).toHaveTextContent(
      'Where they are, and where they flash, is not from the simulation.',
    )
  })

  it('draws a dot for every particle of the sample, in the colour of its charge', () => {
    render(<RingView sample={sample} run={4} theme={THEME} />)

    drawFrame(0)
    // Long enough for the sample to have taken its place.
    drawFrame(1000)

    const dots = circles.filter((circle) => circle.radius <= 5)
    expect(dots.map((dot) => dot.color)).toEqual(['rgb(64, 64, 64)', 'rgb(191, 191, 191)'])
    // It keeps moving: the next frame is waiting.
    expect(frames).toHaveLength(1)
  })

  it('shows the particles of the run before while those of a new run take their place', () => {
    const { rerender } = render(<RingView sample={sample} run={4} theme={THEME} />)
    drawFrame(0)
    drawFrame(1000)

    rerender(<RingView sample={[{ charge: 1, energy: 1 }]} run={5} theme={THEME} />)
    drawFrame(1100)

    const colors = circles.filter((circle) => circle.radius <= 5).map((dot) => dot.color)
    expect(colors).toEqual(['rgb(64, 64, 64)', 'rgb(191, 191, 191)', 'rgb(255, 255, 255)'])

    drawFrame(3000)
    expect(circles.filter((circle) => circle.radius <= 5).map((dot) => dot.color)).toEqual([
      'rgb(255, 255, 255)',
    ])
  })

  it('flashes where particles are, now and then', () => {
    vi.spyOn(Math, 'random').mockReturnValue(0)
    render(<RingView sample={sample} run={4} theme={THEME} />)
    drawFrame(0)

    drawFrame(100)
    drawFrame(200)

    // Besides the pipe and the two particles there is a circle that is neither.
    expect(circles.length).toBeGreaterThan(3)
  })

  it('stands still for whoever asked for less motion', () => {
    lessMotion = true
    render(<RingView sample={sample} run={4} theme={THEME} />)

    drawFrame(0)

    expect(circles.filter((circle) => circle.radius <= 5)).toHaveLength(2)
    expect(frames).toHaveLength(0)
  })

  it('stands still as soon as less motion is asked for while it is shown', () => {
    vi.spyOn(Math, 'random').mockReturnValue(0)
    render(<RingView sample={sample} run={4} theme={THEME} />)
    drawFrame(0)
    drawFrame(100)

    askForLessMotion(true)

    // Drawn again at once, with the particles and without the flashes, and no frame waits.
    expect(circles.filter((circle) => circle.radius <= 5)).toHaveLength(2)
    expect(circles.filter((circle) => circle.radius > 5).length).toBe(1)
    expect(frames).toHaveLength(0)
  })

  it('moves again when motion is asked for again', () => {
    lessMotion = true
    render(<RingView sample={sample} run={4} theme={THEME} />)
    expect(frames).toHaveLength(0)

    askForLessMotion(false)

    expect(frames).toHaveLength(1)
  })

  it('stops drawing when it is no longer shown', () => {
    const { unmount } = render(<RingView sample={sample} run={4} theme={THEME} />)
    drawFrame(0)

    unmount()

    expect(frames).toHaveLength(0)
    // Nor does it listen for a change of the wish for less motion any more.
    expect(motionListeners.size).toBe(0)
  })
})

describe('the view of the beam', () => {
  const shown = { summary: summary(4), scaling: SPEC.scaling, theme: THEME }

  it('shows the ring first, and what the colours mean', () => {
    render(<BeamView {...shown} />)

    expect(screen.getByText('After run 4.')).toBeInTheDocument()
    expect(screen.getByRole('radio', { name: 'Ring' })).toBeChecked()
    expect(screen.getByRole('img')).toHaveAccessibleName(/circling a ring/)
    expect(screen.getByText('Charge 0')).toBeInTheDocument()
  })

  it('shows the collisions when asked, and remembers that', async () => {
    const user = userEvent.setup()
    const { unmount } = render(<BeamView {...shown} />)

    await user.click(screen.getByRole('radio', { name: 'Collisions' }))

    expect(screen.getByText('Collision 1 of 2, in crossing 3 of run 4')).toBeInTheDocument()
    // Clicking the view that is chosen leaves it chosen.
    await user.click(screen.getByRole('radio', { name: 'Collisions' }))
    expect(screen.getByRole('radio', { name: 'Collisions' })).toBeChecked()

    unmount()
    render(<BeamView {...shown} />)
    expect(screen.getByRole('radio', { name: 'Collisions' })).toBeChecked()
  })

  it('shows the ring when the browser keeps nothing', () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new Error('Storage is not allowed')
    })
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('Storage is not allowed')
    })

    render(<BeamView {...shown} />)

    expect(screen.getByRole('radio', { name: 'Ring' })).toBeChecked()
  })

  it('says why the run could not be fetched, and asks for it again when told to', async () => {
    const retry = vi.fn()
    const user = userEvent.setup()
    render(
      <BeamView {...shown} summary={undefined} failure={{ message: 'It went wrong', retry }} />,
    )

    expect(screen.getByText('The run could not be loaded.')).toBeInTheDocument()
    expect(screen.getByText('It went wrong')).toBeInTheDocument()
    expect(screen.queryByText('Loading the run.')).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Try again' }))
    expect(retry).toHaveBeenCalledOnce()
  })

  it('waits for the run while it is being fetched', () => {
    render(<BeamView {...shown} summary={undefined} />)

    expect(screen.getByText('Loading the run.')).toBeInTheDocument()
    expect(screen.queryByRole('img')).not.toBeInTheDocument()
  })
})
