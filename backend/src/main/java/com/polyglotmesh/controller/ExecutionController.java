package com.polyglotmesh.controller;

import com.polyglotmesh.dto.ApiError;
import com.polyglotmesh.dto.ExecutionRequest;
import com.polyglotmesh.dto.ExecutionResponse;
import com.polyglotmesh.service.ExecutionGate;
import com.polyglotmesh.service.ExecutionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Unified execution endpoint. HTTP concerns live here; admission control,
 * language resolution and routing belong to {@link ExecutionGate} and
 * {@link ExecutionService}.
 */
@RestController
@RequestMapping(path = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Execution", description = "Run source code in a sandboxed language runtime")
public class ExecutionController {

    private final ExecutionService executionService;
    private final ExecutionGate executionGate;

    public ExecutionController(
            ExecutionService executionService, ExecutionGate executionGate) {
        this.executionService = executionService;
        this.executionGate = executionGate;
    }

    /**
     * Executes one program. The permit is closed after the response is built,
     * so a failed execution cannot leak a concurrency slot.
     */
    @Operation(
            summary = "Execute a program",
            description = """
                    Runs source code in the selected language's sandbox. Requires a valid JWT
                    (HttpOnly session cookie or `Authorization: Bearer <token>`). Program-level
                    failures (compilation errors, syntax errors, runtime exceptions and timeouts)
                    return HTTP 200 with `success=false` and a classified `status`. Request-level
                    failures return 400, 401, 405, 413, 415, 429, 500 or 501 with an ApiError body.
                    Guest execution is bounded by a wall-clock timeout (5 s by default); Java
                    compilation and child-JVM execution have separate 20 s and 10 s budgets.
                    """)
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Execution completed; inspect success and status",
                content = @Content(schema = @Schema(implementation = ExecutionResponse.class))),
        @ApiResponse(
                responseCode = "401",
                description = "Missing, invalid or expired authentication token",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(
                responseCode = "400",
                description = "Invalid request, missing field or unknown language",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(
                responseCode = "405",
                description = "HTTP method not supported for this endpoint",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(
                responseCode = "413",
                description = "Request body exceeds the configured size limit",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(
                responseCode = "415",
                description = "Request is not application/json",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(
                responseCode = "429",
                description = "Per-client rate limit or concurrency limit exceeded",
                headers = @Header(
                        name = "Retry-After",
                        description = "Seconds until the client may retry",
                        schema = @Schema(type = "integer", example = "60")),
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(
                responseCode = "500",
                description = "Unexpected server error; internal details are not disclosed",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(
                responseCode = "501",
                description = "Known language without an installed runtime",
                content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    @PostMapping(path = "/execute", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ExecutionResponse> execute(
            @Valid @RequestBody ExecutionRequest request, HttpServletRequest httpRequest) {
        try (ExecutionGate.Permit permit = executionGate.acquire(httpRequest.getRemoteAddr())) {
            return ResponseEntity.ok(executionService.execute(request));
        }
    }
}
