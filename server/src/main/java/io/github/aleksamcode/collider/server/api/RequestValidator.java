package io.github.aleksamcode.collider.server.api;

import io.avaje.http.api.ValidationException;
import io.avaje.http.api.Validator;
import io.avaje.validation.ConstraintViolationException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Checks the body of a request against the constraints written on its type, before the request
 * reaches a controller. The generated routes call it for every request body.
 *
 * <p>Messages are always in English, whatever language the request asks for, so that the API
 * answers the same way to everyone.
 */
public final class RequestValidator implements Validator {

  private static final int BAD_REQUEST = 400;

  private final io.avaje.validation.Validator validator;

  /** Creates a validator that uses the validation code generated for this server. */
  public RequestValidator() {
    this(io.avaje.validation.Validator.builder().build());
  }

  RequestValidator(io.avaje.validation.Validator validator) {
    this.validator = Objects.requireNonNull(validator, "validator");
  }

  /**
   * Checks a request body.
   *
   * @throws ValidationException if any value is not allowed; it lists every such value
   */
  @Override
  public void validate(Object bean, String acceptLanguage, Class<?>... groups) {
    try {
      validator.validate(bean, Locale.ENGLISH, groups);
    } catch (ConstraintViolationException e) {
      List<ValidationException.Violation> violations =
          e.violations().stream()
              .map(violation ->
                  new ValidationException.Violation(
                      violation.path(), violation.field(), violation.message()))
              .toList();
      throw new ValidationException(BAD_REQUEST, "The request is not valid", e, violations);
    }
  }
}
