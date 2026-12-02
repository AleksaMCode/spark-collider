import { describe, expect, it } from 'vitest'
import description from '../../../../openapi.json'
import { DEFAULTS, initialValues, problemsIn, shownFields, toSpec } from './settings'

describe('the settings of a new simulation', () => {
  it('start as the example request in the description of the API', () => {
    const example =
      description.paths['/api/simulations'].post.requestBody.content['application/json'].example

    // The example is a whole request: a name, and the settings.
    expect(DEFAULTS).toEqual(example.spec)
    expect(example.name).toBe('A first try')
  })

  it('are sent as they are when nothing is changed', () => {
    expect(problemsIn(initialValues())).toEqual({})
    expect(toSpec(initialValues())).toEqual(DEFAULTS)
  })

  it('carry only the values of the kinds that are chosen', () => {
    const values = { ...initialValues(), source: 'FIXED', decay: 'IDENTICAL' } as const

    const spec = toSpec(values)

    expect(spec.source).toEqual({ type: 'FIXED', energy: 1, charge: 0.5 })
    expect(spec.decay).toEqual({ type: 'IDENTICAL' })
    expect(shownFields(values).map((field) => field.name)).not.toContain('decay.fluctuationRate')
  })

  it.each([
    ['', 'Enter a number'],
    ['   ', 'Enter a number'],
    ['many', 'Enter a number'],
    ['1e999', 'Enter a number'],
    ['2.5', 'Enter a whole number'],
    ['12345678901234567890', 'Enter a number of at most 16 digits'],
  ])('refuse "%s" as a whole number', (typed, problem) => {
    const values = initialValues()
    values.numbers.seed = typed

    expect(problemsIn(values)).toEqual({ seed: problem })
  })

  it('take a fraction and a negative number where the server is to decide', () => {
    const values = initialValues()
    values.numbers['scaling.k1'] = '0.25'
    values.numbers.seed = '-7'

    expect(problemsIn(values)).toEqual({})
    expect(toSpec(values).scaling.k1).toBe(0.25)
    expect(toSpec(values).seed).toBe(-7)
  })

  it('do not check a field that is not shown', () => {
    const values = { ...initialValues(), decay: 'PAIR_PRODUCTION' } as const
    values.numbers['decay.fluctuationRate'] = 'nonsense'

    expect(problemsIn(values)).toEqual({})
  })
})
