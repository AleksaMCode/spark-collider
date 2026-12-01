import '@testing-library/jest-dom/vitest'
import { cleanup } from '@testing-library/react'
import { afterEach } from 'vitest'

afterEach(() => {
  cleanup()
  window.localStorage.clear()
})

// Numbers and times are written the way the browser's language writes them, which the code asks
// for by naming no language. The tests expect them in American English, so that is the language
// for whoever names none, whatever the computer the tests run on is set to. Node takes its
// language from the system on Windows, not from LANG, so it is set here and not in the
// environment. This file runs before any module that is tested is loaded.
const TEST_LOCALE = 'en-US'

for (const name of [
  'NumberFormat',
  'DateTimeFormat',
  'PluralRules',
  'RelativeTimeFormat',
] as const) {
  const original = Intl[name] as unknown as new (
    locales?: string | string[],
    options?: object,
  ) => object
  const pinned = (locales: string | string[] | undefined) => locales ?? TEST_LOCALE
  Object.defineProperty(Intl, name, {
    configurable: true,
    writable: true,
    value: new Proxy(original, {
      construct: (target, [locales, options]) => new target(pinned(locales), options),
      // NumberFormat and DateTimeFormat may also be called without "new".
      apply: (target, self, [locales, options]) =>
        Reflect.apply(target as unknown as (...args: unknown[]) => unknown, self, [
          pinned(locales),
          options,
        ]),
    }),
  })
}

// The test environment cannot draw. A canvas has nothing to draw on, unless a test gives it
// something.
HTMLCanvasElement.prototype.getContext = () => null

// The test environment has no layout, so nothing ever changes size in it.
class NothingResizes {
  observe() {}
  unobserve() {}
  disconnect() {}
}
globalThis.ResizeObserver ??= NothingResizes

// Nor does it have a pointer to capture, which the notices ask for when one of them is pressed.
Element.prototype.setPointerCapture ??= () => {}
Element.prototype.releasePointerCapture ??= () => {}
Element.prototype.hasPointerCapture ??= () => false
