package com.polyglotmesh.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Response body of {@code GET /api/health}.
 *
 * @param status      always "UP" while the application is serving requests
 * @param application application name, used by the frontend and deployment checks
 */
@Schema(description = "Application liveness response")
public record HealthResponse(
        @Schema(
                description = "Service status",
                example = "UP",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String status,

        @Schema(
                description = "Application name",
                example = "PolyglotMesh",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String application) {
}
