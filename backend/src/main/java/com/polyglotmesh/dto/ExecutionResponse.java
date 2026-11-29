package com.polyglotmesh.dto;

import com.polyglotmesh.model.ExecutionResult;
import com.polyglotmesh.model.ExecutionStatus;
import com.polyglotmesh.model.Language;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Response body of {@code POST /api/execute}.
 *
 * <p>Field order is the documented API order: success, language, output, error,
 * stderr, status, executionTimeMs. {@code output} is standard output only and
 * {@code stderr} is standard error only. {@code error} carries the diagnostic
 * (compiler output, exception message or timeout notice) and is {@code null}
 * on success. Null fields are serialised on purpose so clients can rely on a
 * stable shape.</p>
 */
@Schema(description = """
        Result of one execution. Program-level failures use HTTP 200 and are
        classified by status; request-level failures use an ApiError body.
        """)
public record ExecutionResponse(
        @Schema(
                description = "true only when the program completed without errors",
                example = "true",
                requiredMode = Schema.RequiredMode.REQUIRED)
        boolean success,

        @Schema(
                description = "Normalised language identifier",
                example = "javascript",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String language,

        @Schema(
                description = "Captured standard output",
                example = "Hello PolyglotMesh\n",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String output,

        @Schema(
                description = "Compiler diagnostic, exception message or timeout notice; null on success",
                example = "Execution timed out after 5000 ms.",
                nullable = true,
                requiredMode = Schema.RequiredMode.REQUIRED)
        String error,

        @Schema(
                description = "Captured standard error",
                example = "",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String stderr,

        @Schema(
                description = "Outcome classification",
                example = "SUCCESS",
                requiredMode = Schema.RequiredMode.REQUIRED)
        ExecutionStatus status,

        @Schema(
                description = "Execution time reported by the sandbox, in milliseconds",
                example = "12",
                requiredMode = Schema.RequiredMode.REQUIRED)
        long executionTimeMs) {

    public static ExecutionResponse from(Language language, ExecutionResult result) {
        return new ExecutionResponse(
                result.success(),
                language.id(),
                result.output(),
                result.error(),
                result.stderr(),
                result.status(),
                result.executionTimeMs());
    }
}
