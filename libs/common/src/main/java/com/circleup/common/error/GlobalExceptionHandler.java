package com.circleup.common.error;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Shared REST exception handler translating gRPC, validation, argument, and unexpected errors into
 * uniform {@link ApiError} responses without exposing stack traces.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final String GENERIC_ERROR_MESSAGE = "An unexpected error occurred";
    private static final String DOWNSTREAM_ERROR_MESSAGE = "Downstream service error";

    private final Clock clock;

    /**
     * Creates a {@link GlobalExceptionHandler} using the system UTC clock.
     */
    public GlobalExceptionHandler() {
        this(Clock.systemUTC());
    }

    /**
     * Creates a {@link GlobalExceptionHandler} with an injectable clock for testing.
     *
     * @param clock clock used for error timestamps (must not be {@code null})
     */
    public GlobalExceptionHandler(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @ExceptionHandler(StatusRuntimeException.class)
    public ResponseEntity<ApiError> handleGrpcStatus(
            StatusRuntimeException ex,
            HttpServletRequest request
    ) {
        Status status = ex.getStatus();
        HttpStatus httpStatus = GrpcStatusHttpMapper.toHttpStatus(status);
        String path = extractPath(request);

        String message;
        if (httpStatus.is5xxServerError()) {
            log.error("gRPC call failed with status={} on path={}", status.getCode(), path, ex);
            message = (httpStatus == HttpStatus.SERVICE_UNAVAILABLE || httpStatus == HttpStatus.GATEWAY_TIMEOUT)
                    ? httpStatus.getReasonPhrase()
                    : DOWNSTREAM_ERROR_MESSAGE;
        } else {
            log.debug("gRPC call returned client error status={} on path={}", status.getCode(), path);
            String description = status.getDescription();
            message = (description != null && !description.isBlank())
                    ? description
                    : httpStatus.getReasonPhrase();
        }

        return ResponseEntity.status(httpStatus)
                .body(ApiError.of(Instant.now(clock), httpStatus, message, path));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(
            MethodArgumentNotValidException ex,
            HttpServletRequest request
    ) {
        List<ApiError.FieldError> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> new ApiError.FieldError(
                        err.getField(),
                        err.getDefaultMessage() != null ? err.getDefaultMessage() : "Invalid value"
                ))
                .toList();

        ApiError body = ApiError.validation(
                Instant.now(clock),
                HttpStatus.BAD_REQUEST,
                "Validation failed",
                extractPath(request),
                fieldErrors
        );
        return ResponseEntity.badRequest().body(body);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiError> handleIllegalArgument(
            IllegalArgumentException ex,
            HttpServletRequest request
    ) {
        String message = (ex.getMessage() != null && !ex.getMessage().isBlank())
                ? ex.getMessage()
                : "Invalid argument";
        ApiError body = ApiError.of(
                Instant.now(clock),
                HttpStatus.BAD_REQUEST,
                message,
                extractPath(request)
        );
        return ResponseEntity.badRequest().body(body);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleGenericException(
            Exception ex,
            HttpServletRequest request
    ) {
        String path = extractPath(request);
        log.error("Unhandled exception on path={}", path, ex);
        ApiError body = ApiError.of(
                Instant.now(clock),
                HttpStatus.INTERNAL_SERVER_ERROR,
                GENERIC_ERROR_MESSAGE,
                path
        );
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }

    private static String extractPath(HttpServletRequest request) {
        return request != null ? request.getRequestURI() : "";
    }
}
