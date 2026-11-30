/**
 * Stands in for the browser's EventSource in tests, which the test environment does not have.
 * A test sends events through it as the server would.
 */
export class FakeEventSource extends EventTarget {
  static readonly CONNECTING = 0
  static readonly OPEN = 1
  static readonly CLOSED = 2

  /** Every stream opened since the last reset, the newest last. */
  static opened: FakeEventSource[] = []

  closed = false
  readyState: number = FakeEventSource.CONNECTING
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
    this.readyState = FakeEventSource.OPEN
    this.dispatchEvent(new Event('open'))
  }

  /** The connection was lost, and the browser tries again by itself. */
  fail() {
    this.readyState = FakeEventSource.CONNECTING
    this.dispatchEvent(new Event('error'))
  }

  /**
   * The browser gave up on the stream, as it does when it is answered with anything but an event
   * stream, such as 502 from a proxy whose server is gone. It does not try again by itself.
   */
  giveUp() {
    this.readyState = FakeEventSource.CLOSED
    this.dispatchEvent(new Event('error'))
  }

  /** The server sent an event. */
  send(name: string, data: unknown) {
    this.dispatchEvent(new MessageEvent(name, { data: JSON.stringify(data) }))
  }

  close() {
    this.closed = true
    this.readyState = FakeEventSource.CLOSED
  }
}
