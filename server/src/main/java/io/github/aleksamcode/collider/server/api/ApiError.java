package io.github.aleksamcode.collider.server.api;

import java.util.List;

/**
 * What the API answers when a request cannot be carried out.
 *
 * @param status the HTTP status code of the answer
 * @param message what went wrong, in a sentence
 * @param problems the values of the request that are not allowed; empty when the request as a whole
 *     is the problem
 */
public record ApiError(int status, String message, List<Problem> problems) {

  /** Copies the problems, so the record cannot be changed through them. */
  public ApiError {
    problems = List.copyOf(problems);
  }

  /** An error that is not about particular values of the request. */
  public static ApiError of(int status, String message) {
    return new ApiError(status, message, List.of());
  }

  /**
   * One value of a request that is not allowed.
   *
   * @param field where the value is in the request, for example {@code decay.fluctuationRate}
   * @param message what is wrong with it
   */
  public record Problem(String field, String message) {}
}
