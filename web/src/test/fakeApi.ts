import { vi } from 'vitest'

/** A request the web interface sent. */
export type Sent = { method: string; path: string; query: URLSearchParams; body: unknown }

/** What the API answers: a body to send as JSON, a whole response, or nothing for "not found". */
type Answer = object | Response | undefined

/**
 * Stands in for the server in tests. Every request is answered by the given function, and kept
 * in the list that is returned, in the order they were sent.
 */
export function fakeApi(answer: (sent: Sent) => Answer | Promise<Answer>): Sent[] {
  const requests: Sent[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const request = input instanceof Request ? input : new Request(input, init)
      const address = new URL(request.url)
      const text = await request.text()
      const sent: Sent = {
        method: request.method,
        path: address.pathname,
        query: address.searchParams,
        body: text ? JSON.parse(text) : undefined,
      }
      requests.push(sent)
      const answered = await answer(sent)
      if (answered instanceof Response) {
        return answered
      }
      return answered === undefined
        ? refusal(404, 'There is no such thing')
        : Response.json(answered)
    }),
  )
  return requests
}

/** An answer of the API that says a request was not carried out, and why. */
export function refusal(status: number, message: string, problems: object[] = []): Response {
  return Response.json({ status, message, problems }, { status })
}
