package com.circleup.common.error;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;

/**
 * Standard REST API error payload returned across CircleUp services.
 *
 * @param timestamp   UTC instant when the error occurred
 * @param status      HTTP status code
 * @param error       HTTP reason phrase or error label
 * @param message     safe, user-facing error summary
 * @param path        request URI path that triggered the error
 * @param fieldErrors optional field-level validation errors (omitted when empty)
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String message,
        String path,
        List<FieldError> fieldErrors
) {

    public ApiError {
        timestamp = Objects.requireNonNull(timestamp, "timestamp must not be null");
        fieldErrors = fieldErrors == null ? List.of() : List.copyOf(fieldErrors);
    }

    /**
     * Creates an {@link ApiError} without field validation errors.
     *
     * @param status  HTTP status
     * @param message user-facing error message
     * @param path    request URI path
     * @return new {@link ApiError}
     */
    public static ApiError of(HttpStatus status, String message, String path) {
        return of(Instant.now(), status, message, path);
    }

    /**
     * Creates an {@link ApiError} with an explicit timestamp and without field validation errors.
     *
     * @param timestamp error timestamp
     * @param status    HTTP status
     * @param message   user-facing error message
     * @param path      request URI path
     * @return new {@link ApiError}
     */
    public static ApiError of(Instant timestamp, HttpStatus status, String message, String path) {
        Objects.requireNonNull(status, "status must not be null");
        return new ApiError(
                timestamp,
                status.value(),
                status.getReasonPhrase(),
                message,
                path,
                List.of()
        );
    }

    /**
     * Creates a validation {@link ApiError} carrying field-level errors.
     *
     * @param timestamp   error timestamp
     * @param status      HTTP status (typically {@link HttpStatus#BAD_REQUEST})
     * @param message     summary message
     * @param path        request URI path
     * @param fieldErrors list of field validation errors
     * @return new {@link ApiError}
     */
    public static ApiError validation(
            Instant timestamp,
            HttpStatus status,
            String message,
            String path,
            List<FieldError> fieldErrors
    ) {
        Objects.requireNonNull(status, "status must not be null");
        return new ApiError(
                timestamp,
                status.value(),
                status.getReasonPhrase(),
                message,
                path,
                fieldErrors
        );
    }

    /**
     * Individual field validation failure detail.
     *
     * @param field   name of the invalid request field
     * @param message validation error message for that field
     */
    public record FieldError(String field, String message) {
    }
}
