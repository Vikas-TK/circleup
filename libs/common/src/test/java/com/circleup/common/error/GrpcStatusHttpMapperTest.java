package com.circleup.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;

class GrpcStatusHttpMapperTest {

    @ParameterizedTest
    @CsvSource({
            "INVALID_ARGUMENT, 400",
            "FAILED_PRECONDITION, 400",
            "OUT_OF_RANGE, 400",
            "UNAUTHENTICATED, 401",
            "PERMISSION_DENIED, 403",
            "NOT_FOUND, 404",
            "ALREADY_EXISTS, 409",
            "ABORTED, 409",
            "RESOURCE_EXHAUSTED, 429",
            "UNIMPLEMENTED, 501",
            "UNAVAILABLE, 503",
            "DEADLINE_EXCEEDED, 504",
            "INTERNAL, 500",
            "UNKNOWN, 500",
            "DATA_LOSS, 500",
            "CANCELLED, 500"
    })
    void mapsGrpcStatusCodesToExpectedHttpStatus(Status.Code code, int expectedStatusCode) {
        HttpStatus mapped = GrpcStatusHttpMapper.toHttpStatus(code);

        assertThat(mapped.value()).isEqualTo(expectedStatusCode);
    }

    @Test
    void defaultsToInternalServerErrorForNullInputs() {
        assertThat(GrpcStatusHttpMapper.toHttpStatus((Status.Code) null))
                .isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(GrpcStatusHttpMapper.toHttpStatus((Status) null))
                .isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(GrpcStatusHttpMapper.toHttpStatus((StatusRuntimeException) null))
                .isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Test
    void mapsStatusRuntimeException() {
        StatusRuntimeException ex = Status.NOT_FOUND.withDescription("Group not found").asRuntimeException();

        assertThat(GrpcStatusHttpMapper.toHttpStatus(ex)).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
