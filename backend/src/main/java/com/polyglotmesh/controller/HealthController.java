package com.polyglotmesh.controller;

import com.polyglotmesh.dto.HealthResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lightweight liveness endpoint used by the frontend and by manual smoke tests.
 *
 * <p>Actuator's own {@code /actuator/health} stays available for infrastructure
 * probes; this endpoint is the stable, application-specific contract.</p>
 */
@RestController
@RequestMapping(path = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Health", description = "Application liveness")
public class HealthController {

    @Operation(summary = "Report application liveness")
    @ApiResponse(
            responseCode = "200",
            description = "Application is serving requests",
            content = @Content(schema = @Schema(implementation = HealthResponse.class)))
    @GetMapping("/health")
    public HealthResponse health() {
        return new HealthResponse("UP", "PolyglotMesh");
    }
}
