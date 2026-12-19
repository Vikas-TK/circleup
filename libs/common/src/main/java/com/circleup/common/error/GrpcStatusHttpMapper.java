package com.circleup.common.error;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * Maps gRPC {@link Status.Code} values to corresponding Spring {@link HttpStatus} codes.
 */
public final class GrpcStatusHttpMapper {

    private static final Map<Status.Code, HttpStatus> CODE_TO_HTTP_STATUS = buildMapping();

    private GrpcStatusHttpMapper() {
    }

    /**
     * Maps a gRPC {@link Status.Code} to an {@link HttpStatus}, defaulting to
     * {@link HttpStatus#INTERNAL_SERVER_ERROR} for unmapped or {@code null} codes.
     *
     * @param code gRPC status code (nullable)
     * @return mapped {@link HttpStatus}
     */
    public static HttpStatus toHttpStatus(Status.Code code) {
        if (code == null) {
            return HttpStatus.INTERNAL_SERVER_ERROR;
        }
        return CODE_TO_HTTP_STATUS.getOrDefault(code, HttpStatus.INTERNAL_SERVER_ERROR);
    }

    /**
     * Maps a gRPC {@link Status} to an {@link HttpStatus}.
     *
     * @param status gRPC status (nullable)
     * @return mapped {@link HttpStatus}
     */
    public static HttpStatus toHttpStatus(Status status) {
        return status == null ? HttpStatus.INTERNAL_SERVER_ERROR : toHttpStatus(status.getCode());
    }

    /**
     * Maps a {@link StatusRuntimeException} to an {@link HttpStatus}.
     *
     * @param exception gRPC runtime exception (nullable)
     * @return mapped {@link HttpStatus}
     */
    public static HttpStatus toHttpStatus(StatusRuntimeException exception) {
        return exception == null ? HttpStatus.INTERNAL_SERVER_ERROR : toHttpStatus(exception.getStatus());
    }

    private static Map<Status.Code, HttpStatus> buildMapping() {
        EnumMap<Status.Code, HttpStatus> map = new EnumMap<>(Status.Code.class);
        map.put(Status.Code.INVALID_ARGUMENT, HttpStatus.BAD_REQUEST);
        map.put(Status.Code.FAILED_PRECONDITION, HttpStatus.BAD_REQUEST);
        map.put(Status.Code.OUT_OF_RANGE, HttpStatus.BAD_REQUEST);
        map.put(Status.Code.UNAUTHENTICATED, HttpStatus.UNAUTHORIZED);
        map.put(Status.Code.PERMISSION_DENIED, HttpStatus.FORBIDDEN);
        map.put(Status.Code.NOT_FOUND, HttpStatus.NOT_FOUND);
        map.put(Status.Code.ALREADY_EXISTS, HttpStatus.CONFLICT);
        map.put(Status.Code.ABORTED, HttpStatus.CONFLICT);
        map.put(Status.Code.RESOURCE_EXHAUSTED, HttpStatus.TOO_MANY_REQUESTS);
        map.put(Status.Code.UNIMPLEMENTED, HttpStatus.NOT_IMPLEMENTED);
        map.put(Status.Code.UNAVAILABLE, HttpStatus.SERVICE_UNAVAILABLE);
        map.put(Status.Code.DEADLINE_EXCEEDED, HttpStatus.GATEWAY_TIMEOUT);
        return Map.copyOf(map);
    }
}
