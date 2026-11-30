/**
 * Stands in for the browser's EventSource in tests, which the test environment does not have.
 * A test sends events through it as the server would.
 */
export class FakeEventSource extends EventTarget {
  /** Every stream opened since the last reset, the newest last. */
  static opened: FakeEventSource[] = []

  closed = false
  readonly url: string

  constructor(url: string) {
    super()
    this.url = url
    FakeEventSource.opened.push(this)
  }

  static reset() {
    FakeEventSource.opened = []
  }

  static latest(): FakeEventSource {
    const stream = FakeEventSource.opened.at(-1)
    if (!stream) {
      throw new Error('No event stream was opened')
    }
    return stream
  }

  /** The connection was made. */
  open() {
    this.dispatchEvent(new Event('open'))
  }

  /** The connection was lost. */
  fail() {
    this.dispatchEvent(new Event('error'))
  }

  /** The server sent an event. */
  send(name: string, data: unknown) {
    this.dispatchEvent(new MessageEvent(name, { data: JSON.stringify(data) }))
  }

  close() {
    this.closed = true
  }
}
