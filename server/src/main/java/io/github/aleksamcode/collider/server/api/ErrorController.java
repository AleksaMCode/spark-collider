package io.github.aleksamcode.collider.server.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.exc.InvalidTypeIdException;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import io.avaje.http.api.Controller;
import io.avaje.http.api.ExceptionHandler;
import io.avaje.http.api.InvalidTypeArgumentException;
import io.avaje.http.api.Produces;
import io.avaje.http.api.ValidationException;
import io.javalin.http.Context;
import io.javalin.http.HttpResponseException;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Turns every failure of a request into the same kind of answer: an {@link ApiError} with a fitting
 * status code. Nothing about how the server works inside is given away in an answer.
 */
@Controller
public final class ErrorController {

  private static final Logger LOG = LoggerFactory.getLogger(ErrorController.class);

  private static final int BAD_REQUEST = 400;
  private static final int NOT_FOUND = 404;
  private static final int CONFLICT = 409;
  private static final int SERVER_ERROR = 500;

  /** Something the request names does not exist. */
  @ExceptionHandler
  @Produces(statusCode = NOT_FOUND)
  public ApiError notFound(NotFoundException failure) {
    return ApiError.of(NOT_FOUND, describe(failure));
  }

  /** Values of the request body are outside what is allowed; every one of them is listed. */
  @ExceptionHandler
  @Produces(statusCode = BAD_REQUEST)
  public ApiError invalidValues(ValidationException failure) {
    List<ApiError.Problem> problems =
        failure.getErrors().stream()
            .map(violation -> new ApiError.Problem(violation.getPath(), violation.getMessage()))
            .sorted(Comparator.comparing(ApiError.Problem::field))
            .toList();
    return new ApiError(BAD_REQUEST, "The request is not valid", problems);
  }

  /** A value in the path or the query has the wrong form, such as an id that is not a UUID. */
  @ExceptionHandler
  @Produces(statusCode = BAD_REQUEST)
  public ApiError invalidParameter(InvalidTypeArgumentException failure) {
    LOG.debug("A request parameter could not be read", failure);
    return ApiError.of(BAD_REQUEST, "A value in the address of the request has the wrong form");
  }

  /** The request asks for something its values rule out, such as more seeds than particles. */
  @ExceptionHandler
  @Produces(statusCode = BAD_REQUEST)
  public ApiError invalidRequest(IllegalArgumentException failure) {
    return ApiError.of(BAD_REQUEST, describe(failure));
  }

  /** The request cannot be carried out in the state things are in. */
  @ExceptionHandler
  @Produces(statusCode = CONFLICT)
  public ApiError conflict(IllegalStateException failure) {
    return ApiError.of(CONFLICT, describe(failure));
  }

  /**
   * The request body is not JSON, or not JSON of the expected shape. Where the problem is in the
   * body is reported; the parser's own message is not, because it names classes of the server.
   */
  @ExceptionHandler
  @Produces(statusCode = BAD_REQUEST)
  public ApiError unreadableBody(JsonProcessingException failure) {
    LOG.debug("A request body could not be read", failure);
    if (failure instanceof JsonMappingException mapping) {
      String path = path(mapping);
      // A part that is left out is reported by the type's own check, as the name of the part.
      if (mapping.getCause() instanceof NullPointerException missing
          && missing.getMessage() != null) {
        String field = path.isEmpty() ? missing.getMessage() : path + "." + missing.getMessage();
        return invalid(field, "must not be null");
      }
      if (!path.isEmpty()) {
        return invalid(path, reason(mapping));
      }
    }
    return ApiError.of(BAD_REQUEST, "The request body is not valid JSON for this request");
  }

  private static String reason(JsonMappingException failure) {
    return switch (failure) {
      case UnrecognizedPropertyException _ -> "is not a value this request has";
      case InvalidTypeIdException _ -> "is not one of the known types";
      default -> "has the wrong form";
    };
  }

  private static ApiError invalid(String field, String reason) {
    return new ApiError(
        BAD_REQUEST, "The request is not valid", List.of(new ApiError.Problem(field, reason)));
  }

  /** Failures the web server itself reports, such as an address nothing answers to. */
  @ExceptionHandler
  public void webServerFailure(HttpResponseException failure, Context context) {
    context.status(failure.getStatus());
    context.json(ApiError.of(failure.getStatus(), describe(failure)));
  }

  /** Anything else is a fault of the server. It is logged, and the caller is told only that. */
  @ExceptionHandler
  @Produces(statusCode = SERVER_ERROR)
  public ApiError unexpected(Exception failure) {
    LOG.error("A request failed unexpectedly", failure);
    return ApiError.of(SERVER_ERROR, "The server could not carry out the request");
  }

  /** The message of a failure, or failing that its kind. */
  private static String describe(Exception failure) {
    String message = failure.getMessage();
    return message == null ? failure.getClass().getSimpleName() : message;
  }

  /** Where in the body a problem is, for example {@code source.charge}. */
  private static String path(JsonMappingException failure) {
    return failure.getPath().stream()
        .map(JsonMappingException.Reference::getFieldName)
        .filter(Objects::nonNull)
        .collect(Collectors.joining("."));
  }
}
