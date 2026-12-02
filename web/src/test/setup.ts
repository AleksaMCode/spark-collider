import '@testing-library/jest-dom/vitest'
import { cleanup } from '@testing-library/react'
import { toast } from 'sonner'
import { afterAll, afterEach } from 'vitest'

afterEach(() => {
  cleanup()
  window.localStorage.clear()
})

/** A little longer than the notices take to remove one that was closed. */
const NOTICE_REMOVAL_MS = 250

// A notice that is closed is taken off the screen a moment later, by a timer of the library that
// shows it. A file whose last tests end sooner than that would leave the timer behind: it then
// goes off when the test environment is already gone, and fails the whole run with "window is
// not defined", though every test passed. So a file that showed notices waits for them here.
afterAll(async () => {
  if (toast.getHistory().length > 0) {
    await new Promise((resolve) => setTimeout(resolve, NOTICE_REMOVAL_MS))
  }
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
