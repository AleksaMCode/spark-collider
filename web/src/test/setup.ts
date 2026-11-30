import '@testing-library/jest-dom/vitest'
import { cleanup } from '@testing-library/react'
import { afterEach } from 'vitest'

afterEach(() => {
  cleanup()
  window.localStorage.clear()
})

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
