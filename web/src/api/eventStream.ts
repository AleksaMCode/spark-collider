/** How long it is before a stream the browser gave up on is opened again, the first time. */
export const FIRST_RETRY_MS = 1000

/** The longest it is before a stream the browser gave up on is opened again. */
export const LONGEST_RETRY_MS = 30_000

/**
 * Follows an event stream of the server for as long as it is not closed, and opens it again
 * whenever the browser gives up on it.
 *
 * A browser opens a stream again by itself when its connection is lost, but gives up on it for
 * good when it is answered with anything but a stream. That is what happens while the server is
 * gone and the proxy in front of it answers 502 Bad Gateway: without this the page would stay
 * disconnected until it is loaded again. A stream given up on is opened again after a second,
 * then after twice as long each time, up to half a minute, until one opens.
 *
 * @param url where the stream is
 * @param listen is given every stream that is opened, the first and every one after it, to add
 *     its listeners to. Its "open" listener is told of every connection, so it is the place to
 *     fetch again what may have been missed.
 * @returns closes the stream, and opens none again
 */
export function followStream(url: string, listen: (stream: EventSource) => void): () => void {
  let stream: EventSource
  let retry: ReturnType<typeof setTimeout> | undefined
  let wait = FIRST_RETRY_MS
  let closed = false

  const open = () => {
    stream = new EventSource(url)
    listen(stream)
    stream.addEventListener('open', () => {
      wait = FIRST_RETRY_MS
    })
    stream.addEventListener('error', () => {
      if (!closed && stream.readyState === EventSource.CLOSED) {
        retry = setTimeout(open, wait)
        wait = Math.min(wait * 2, LONGEST_RETRY_MS)
      }
    })
  }

  open()
  return () => {
    closed = true
    clearTimeout(retry)
    stream.close()
  }
}
