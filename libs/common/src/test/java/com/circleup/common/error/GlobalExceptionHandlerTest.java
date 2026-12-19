package com.circleup.common.error;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.grpc.Status;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-12-19T10:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new TestController())
                .setControllerAdvice(new GlobalExceptionHandler(FIXED_CLOCK))
                .build();
    }

    @Test
    void handlesGrpcClientErrorWithDescription() throws Exception {
        mockMvc.perform(get("/test/grpc-not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.timestamp").value(FIXED_INSTANT.toString()))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Group does not exist"))
                .andExpect(jsonPath("$.path").value("/test/grpc-not-found"))
                .andExpect(jsonPath("$.fieldErrors").doesNotExist());
    }

    @Test
    void handlesGrpcUnavailableWithoutLeakingInternalDetails() throws Exception {
        mockMvc.perform(get("/test/grpc-unavailable"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.error").value("Service Unavailable"))
                .andExpect(jsonPath("$.message").value("Service Unavailable"))
                .andExpect(jsonPath("$.path").value("/test/grpc-unavailable"));
    }

    @Test
    void handlesGrpcInternalWithoutLeakingInternalDetails() throws Exception {
        mockMvc.perform(get("/test/grpc-internal"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.error").value("Internal Server Error"))
                .andExpect(jsonPath("$.message").value("Downstream service error"))
                .andExpect(jsonPath("$.path").value("/test/grpc-internal"));
    }

    @Test
    void handlesMethodArgumentNotValidExceptionWithFieldErrors() throws Exception {
        mockMvc.perform(post("/test/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"","maxMembers":0}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.timestamp").value(FIXED_INSTANT.toString()))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.path").value("/test/validate"))
                .andExpect(jsonPath("$.fieldErrors[*].field", containsInAnyOrder("name", "maxMembers")));
    }

    @Test
    void handlesIllegalArgumentException() throws Exception {
        mockMvc.perform(get("/test/illegal-arg"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Invalid region code"))
                .andExpect(jsonPath("$.path").value("/test/illegal-arg"))
                .andExpect(jsonPath("$.fieldErrors").doesNotExist());
    }

    @Test
    void handlesGenericExceptionWithoutLeakingMessageOrStackTrace() throws Exception {
        mockMvc.perform(get("/test/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.timestamp").value(FIXED_INSTANT.toString()))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.error").value("Internal Server Error"))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"))
                .andExpect(jsonPath("$.path").value("/test/unexpected"))
                .andExpect(jsonPath("$.fieldErrors").doesNotExist());
    }

    @RestController
    static class TestController {

        @GetMapping("/test/grpc-not-found")
        void grpcNotFound() {
            throw Status.NOT_FOUND.withDescription("Group does not exist").asRuntimeException();
        }

        @GetMapping("/test/grpc-unavailable")
        void grpcUnavailable() {
            throw Status.UNAVAILABLE.withDescription("internal socket timeout 10.0.0.5:9090").asRuntimeException();
        }

        @GetMapping("/test/grpc-internal")
        void grpcInternal() {
            throw Status.INTERNAL.withDescription("NullPointerException at Foo.java:42").asRuntimeException();
        }

        @PostMapping("/test/validate")
        void validate(@Valid @RequestBody CreateGroupRequest body) {
        }

        @GetMapping("/test/illegal-arg")
        void illegalArg() {
            throw new IllegalArgumentException("Invalid region code");
        }

        @GetMapping("/test/unexpected")
        void unexpected() {
            throw new IllegalStateException("jdbc:postgresql://secret-host/db password=leak");
        }
    }

    record CreateGroupRequest(
            @NotBlank(message = "name is required") String name,
            @Min(value = 2, message = "maxMembers must be at least 2") int maxMembers
    ) {
    }
}
