package io.github.aleksamcode.collider.server.simulation;

/**
 * A failure of a simulation with a description that is safe to show to anyone who can use the API.
 *
 * <p>The message of an ordinary exception is written for whoever reads the server log. It can name
 * files, addresses and classes, so it is never stored with a simulation. Where the cause of a
 * failure is known well enough to say something useful about it, it is wrapped in one of these.
 */
final class DescribedFailure extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final String description;

  /**
   * Creates the failure.
   *
   * @param description what went wrong, without anything about how the server is set up
   * @param cause the failure as it happened, for the log
   */
  DescribedFailure(String description, Throwable cause) {
    super(description, cause);
    this.description = description;
  }

  /** What went wrong, in words that may be shown to callers of the API. */
  String description() {
    return description;
  }
}
