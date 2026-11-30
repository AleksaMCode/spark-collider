import type { ApiError } from './generated/types.gen'

/** Whether a failed request was answered by the server with what is wrong. */
export function isApiError(failure: unknown): failure is ApiError {
  return (
    typeof failure === 'object' &&
    failure !== null &&
    'message' in failure &&
    typeof failure.message === 'string' &&
    'problems' in failure &&
    Array.isArray(failure.problems)
  )
}

/** What to tell whoever made a request that failed. */
export function describeFailure(failure: unknown): string {
  // The types promise the server's own description of what is wrong. A request that never
  // reached the server fails with something else.
  return isApiError(failure)
    ? failure.message
    : 'The server did not answer. Check that it is running.'
}
