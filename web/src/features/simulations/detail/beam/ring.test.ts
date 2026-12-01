import { describe, expect, it } from 'vitest'
import { chargeColor } from './chargeColor'
import { positionAt, ringParticles, ringShape } from './ring'

const RAMP = ['#000000', '#808080', '#ffffff']

describe('the colour of a charge', () => {
  it.each([
    [0, 'rgb(0, 0, 0)'],
    [0.25, 'rgb(64, 64, 64)'],
    [0.5, 'rgb(128, 128, 128)'],
    [1, 'rgb(255, 255, 255)'],
  ])('is a point on the ramp: %d is %s', (charge, color) => {
    expect(chargeColor(charge, RAMP)).toBe(color)
  })

  it('is the nearest end of the ramp for a charge that is no charge', () => {
    expect(chargeColor(-1, RAMP)).toBe('rgb(0, 0, 0)')
    expect(chargeColor(7, RAMP)).toBe('rgb(255, 255, 255)')
    expect(chargeColor(Number.NaN, RAMP)).toBe('rgb(0, 0, 0)')
  })
})

describe('the particles of the ring', () => {
  const sample = [
    { charge: 0, energy: 0 },
    { charge: 0.5, energy: 25 },
    { charge: 1, energy: 100 },
  ]

  it('are coloured by their charge', () => {
    expect(ringParticles(sample, RAMP).map((particle) => particle.color)).toEqual([
      'rgb(0, 0, 0)',
      'rgb(128, 128, 128)',
      'rgb(255, 255, 255)',
    ])
  })

  it('are sized by where their energy lies between the lowest and the highest', () => {
    const [lowest, quarter, highest] = ringParticles(sample, RAMP).map((particle) => particle.size)

    expect(lowest).toBe(1.5)
    expect(highest).toBe(5)
    // A quarter of the way up is half of the radius gained: the area grows with the share.
    expect(quarter - lowest).toBeCloseTo((highest - lowest) / 2)
  })

  it('still differ in size when all energies are large and close together', () => {
    const late = [
      { charge: 0.5, energy: 9000 },
      { charge: 0.5, energy: 9025 },
      { charge: 0.5, energy: 9100 },
    ]

    expect(ringParticles(late, RAMP).map((particle) => particle.size)).toEqual([1.5, 3.25, 5])
  })

  it('are all of a middling size when they all have the same energy', () => {
    const particles = ringParticles(
      [
        { charge: 0.5, energy: 7 },
        { charge: 0.1, energy: 7 },
      ],
      RAMP,
    )

    expect(particles.map((particle) => particle.size)).toEqual([3.25, 3.25])
  })

  it('are laid out the same way every time, all around the ring and within its band', () => {
    const many = Array.from({ length: 200 }, (_, index) => ({ charge: 0.5, energy: index }))
    const particles = ringParticles(many, RAMP)

    expect(ringParticles(many, RAMP)).toEqual(particles)
    for (const particle of particles) {
      expect(particle.lane).toBeGreaterThanOrEqual(-1)
      expect(particle.lane).toBeLessThanOrEqual(1)
    }
    // Every quarter of the ring holds about a quarter of the particles.
    const quarters = [0, 0, 0, 0]
    for (const particle of particles) {
      quarters[Math.floor(particle.angle / (Math.PI / 2))]++
    }
    for (const count of quarters) {
      expect(count).toBeGreaterThan(40)
      expect(count).toBeLessThan(60)
    }
  })
})

describe('the ring', () => {
  it('fits in the space it is given, with room around it', () => {
    const shape = ringShape(400, 300)

    expect(shape).toMatchObject({ centerX: 200, centerY: 150, radius: 126 })
    expect(shape.radius + shape.band).toBeLessThan(150)
    expect(ringShape(10, 10).radius).toBeGreaterThan(0)
  })

  it('carries a particle around, within its band', () => {
    const shape = ringShape(400, 300)
    const [particle] = ringParticles([{ charge: 0.5, energy: 1 }], RAMP)
    const distance = (seconds: number) => {
      const { x, y } = positionAt(particle, seconds, shape)
      return Math.hypot(x - shape.centerX, y - shape.centerY)
    }

    expect(positionAt(particle, 5, shape)).not.toEqual(positionAt(particle, 0, shape))
    expect(distance(0)).toBeCloseTo(distance(5))
    expect(Math.abs(distance(0) - shape.radius)).toBeLessThanOrEqual(shape.band)
  })
})
