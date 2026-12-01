/** The red, green and blue of a colour written as six hexadecimal digits. */
function parts(hex: string): [number, number, number] {
  const digits = hex.replace('#', '')
  return [0, 2, 4].map((at) => Number.parseInt(digits.slice(at, at + 2), 16)) as [
    number,
    number,
    number,
  ]
}

/**
 * The colour a charge is shown in: a point on the ramp, which leads from the colour of a charge
 * of 0 to that of a charge of 1. A charge outside that range is shown as the nearest end.
 */
export function chargeColor(charge: number, ramp: string[]): string {
  const within = Math.min(1, Math.max(0, Number.isFinite(charge) ? charge : 0))
  const position = within * (ramp.length - 1)
  const below = Math.min(Math.floor(position), ramp.length - 2)
  const share = position - below
  const from = parts(ramp[below])
  const to = parts(ramp[below + 1])
  const mixed = from.map((part, index) => Math.round(part + (to[index] - part) * share))
  return `rgb(${mixed.join(', ')})`
}
