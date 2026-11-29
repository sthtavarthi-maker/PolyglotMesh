package com.polyglotmesh.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * Uniform error body returned by {@link com.polyglotmesh.exception.GlobalExceptionHandler}.
 *
 * <p>Contains no exception class names, stack traces or internal paths beyond
 * the request URI, so failed requests cannot leak implementation details.</p>
 */
@Schema(description = """
        Uniform error body for request-level failures. Program-level failures are
        returned as HTTP 200 ExecutionResponse values instead.
        """)
public record ApiError(
        @Schema(
                description = "Error timestamp (ISO-8601)",
                example = "2026-11-29T10:15:30Z",
                requiredMode = Schema.RequiredMode.REQUIRED)
        Instant timestamp,

        @Schema(
                description = "HTTP status code",
                example = "400",
                requiredMode = Schema.RequiredMode.REQUIRED)
        int status,

        @Schema(
                description = "HTTP reason phrase",
                example = "Bad Request",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String error,

        @Schema(
                description = "Human-readable message",
                example = "code must not be blank",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String message,

        @Schema(
                description = "Request path",
                example = "/api/execute",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String path) {
}
