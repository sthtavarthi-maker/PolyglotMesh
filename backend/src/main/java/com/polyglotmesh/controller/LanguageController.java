package com.polyglotmesh.controller;

import com.polyglotmesh.dto.LanguagesResponse;
import com.polyglotmesh.service.ExecutionService;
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
 * Read-only capability endpoint.
 *
 * <p>Lists every product language with its current executability, so clients do
 * not have to discover support by sending code and receiving 501. Availability
 * is checked without creating a GraalVM engine or a child JVM.</p>
 */
@RestController
@RequestMapping(path = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Languages", description = "Discover which languages can execute")
public class LanguageController {

    private final ExecutionService executionService;

    public LanguageController(ExecutionService executionService) {
        this.executionService = executionService;
    }

    @Operation(
            summary = "List languages and runtime availability",
            description = """
                    Returns every product language in declaration order. `available=true` means an
                    executor and its runtime/toolchain are installed; `available=false` means the
                    identifier is recognised but POST /api/execute returns 501 for it.
                    """)
    @ApiResponse(
            responseCode = "200",
            description = "All product languages with availability",
            content = @Content(schema = @Schema(implementation = LanguagesResponse.class)))
    @GetMapping("/languages")
    public LanguagesResponse languages() {
        return new LanguagesResponse(executionService.languageStatuses());
    }
}
