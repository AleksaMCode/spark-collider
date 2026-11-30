package io.github.aleksamcode.collider.server.api;

/** Thrown when a request names something that does not exist; answered with status 404. */
public final class NotFoundException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /** Creates the exception with a message for the caller of the API. */
  public NotFoundException(String message) {
    super(message);
  }
}
