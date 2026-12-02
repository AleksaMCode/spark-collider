type Parts = [red: number, green: number, blue: number]

/**
 * The red, green and blue of a colour, if it is written in one of the ways the colours of the
 * charts are: as three or six hexadecimal digits, or as rgb(...) or rgba(...), which is what the
 * theme turns every colour into for the charts. Nothing for any other way of writing a colour.
 */
function parts(color: string): Parts | undefined {
  const written = color.trim()
  const hex = /^#([0-9a-f]{3}|[0-9a-f]{6})$/i.exec(written)?.[1]
  if (hex) {
    const digits = hex.length === 3 ? [...hex].map((digit) => digit + digit).join('') : hex
    return [0, 2, 4].map((at) => Number.parseInt(digits.slice(at, at + 2), 16)) as Parts
  }
  const listed = /^rgba?\(([^)]*)\)$/i.exec(written)?.[1]
  if (listed) {
    const numbers = listed
      .split(/[\s,/]+/)
      .filter((part) => part !== '')
      .slice(0, 3)
      .map(Number)
    if (numbers.length === 3 && numbers.every(Number.isFinite)) {
      return numbers as Parts
    }
  }
  return undefined
}

/**
 * The colour a charge is shown in: a point on the ramp, which leads from the colour of a charge
 * of 0 to that of a charge of 1. A charge outside that range is shown as the nearest end.
 *
 * Between two colours of the ramp the colour is mixed from them. If one of the two is written in
 * a way that cannot be mixed, the nearer of them is used as it is: a colour of the ramp is always
 * one the page can draw, and a mixture of something unreadable is not.
 */
export function chargeColor(charge: number, ramp: string[]): string {
  const within = Math.min(1, Math.max(0, Number.isFinite(charge) ? charge : 0))
  const position = within * (ramp.length - 1)
  const below = Math.max(0, Math.min(Math.floor(position), ramp.length - 2))
  const above = Math.min(below + 1, ramp.length - 1)
  const share = position - below
  const from = parts(ramp[below])
  const to = parts(ramp[above])
  if (!from || !to) {
    return share < 0.5 ? ramp[below] : ramp[above]
  }
  const mixed = from.map((part, index) => Math.round(part + (to[index] - part) * share))
  return `rgb(${mixed.join(', ')})`
}
