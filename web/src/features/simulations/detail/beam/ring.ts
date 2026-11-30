import type { Particle } from '@/api/generated/types.gen'
import { chargeColor } from './chargeColor'

/**
 * A particle as the ring shows it. Its colour and its size are the particle's own charge and
 * energy. Where it is on the ring is made up: a particle of the simulation has no position.
 */
export type RingParticle = {
  /** Where on the ring it starts, as an angle in radians. */
  angle: number
  /** How far from the middle of the band it circles in, from -1 on the inside to 1 on the outside. */
  lane: number
  /** The radius of its dot, in pixels. */
  size: number
  color: string
}

const GOLDEN_ANGLE = Math.PI * (3 - Math.sqrt(5))
const SMALLEST = 1.5
const LARGEST = 5

/** A number from 0 up to 1 that is always the same for the same particle, and looks random. */
function scatter(index: number): number {
  const wave = Math.sin(index * 12.9898) * 43758.5453
  return wave - Math.floor(wave)
}

/**
 * The particles of a sample, laid out for the ring. The same sample always gives the same
 * layout: particles are spread evenly around the ring, in an order that does not line them up.
 *
 * A dot's size says where its particle's energy lies between the lowest and the highest of the
 * sample. Late in a simulation all energies are large and close together, and sized by the
 * energy itself all dots would look alike. A dot's area, not its radius, grows with that share.
 */
export function ringParticles(sample: Particle[], ramp: string[]): RingParticle[] {
  const energies = sample.map((particle) => particle.energy)
  const lowest = Math.min(...energies)
  const spread = Math.max(...energies) - lowest
  return sample.map((particle, index) => ({
    angle: (index * GOLDEN_ANGLE) % (2 * Math.PI),
    lane: scatter(index) * 2 - 1,
    size:
      spread > 0
        ? SMALLEST + (LARGEST - SMALLEST) * Math.sqrt((particle.energy - lowest) / spread)
        : (SMALLEST + LARGEST) / 2,
    color: chargeColor(particle.charge, ramp),
  }))
}

/** How the ring fits in the space it is given. */
export type RingShape = { centerX: number; centerY: number; radius: number; band: number }

export function ringShape(width: number, height: number): RingShape {
  const radius = Math.max(10, Math.min(width, height) / 2 - 24)
  return { centerX: width / 2, centerY: height / 2, radius, band: Math.min(14, radius / 5) }
}

/** One turn of the ring takes about this long, in seconds. */
const TURN = 40

/**
 * Where a particle is at a moment, in seconds since the ring started turning. Particles on the
 * outside of the band are a little slower than those on the inside, so that the beam does not
 * turn as one stiff wheel.
 */
export function positionAt(particle: RingParticle, seconds: number, shape: RingShape) {
  const speed = ((2 * Math.PI) / TURN) * (1 - particle.lane * 0.15)
  const angle = particle.angle + seconds * speed
  const distance = shape.radius + particle.lane * shape.band
  return {
    x: shape.centerX + Math.cos(angle) * distance,
    y: shape.centerY + Math.sin(angle) * distance,
  }
}
