package com.polyglotmesh.controller;

import com.polyglotmesh.dto.ApiError;
import com.polyglotmesh.dto.ProgramRequest;
import com.polyglotmesh.dto.ProgramResponse;
import com.polyglotmesh.exception.AuthenticationRequiredException;
import com.polyglotmesh.exception.InvalidCredentialsException;
import com.polyglotmesh.model.UserAccount;
import com.polyglotmesh.service.ProgramService;
import com.polyglotmesh.service.UserStore;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Saved-program management for the authenticated account.
 *
 * <p>The owner is resolved from the JWT-authenticated principal on every
 * request. No request body or query parameter can choose an owner, and all
 * endpoints return 404 for programs owned by another account.</p>
 */
@RestController
@RequestMapping(path = "/api/programs", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Programs", description = "Save, load, update, delete and duplicate programs")
@SecurityRequirement(name = "bearerAuth")
public class ProgramController {

    private final ProgramService programService;
    private final UserStore users;

    public ProgramController(ProgramService programService, UserStore users) {
        this.programService = programService;
        this.users = users;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a saved program",
            description = "Stores a program owned by the authenticated account.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Program saved",
                content = @Content(schema = @Schema(implementation = ProgramResponse.class))),
        @ApiResponse(responseCode = "400", description = "Invalid title, description, language or source code",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "401", description = "Missing, invalid or expired token",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "413", description = "Request body exceeds the configured size limit",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "500", description = "Unexpected server error",
                content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    public ProgramResponse create(
            Authentication authentication,
            @Valid @RequestBody ProgramRequest request) {
        return ProgramResponse.from(programService.create(currentAccount(authentication), request));
    }

    @GetMapping
    @Operation(summary = "List saved programs",
            description = "Returns only the authenticated account's programs, newest first.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Programs owned by the current account, newest first",
                content = @Content(array = @ArraySchema(
                        schema = @Schema(implementation = ProgramResponse.class)))),
        @ApiResponse(responseCode = "401", description = "Missing, invalid or expired token",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "500", description = "Unexpected server error",
                content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    public List<ProgramResponse> list(Authentication authentication) {
        return programService.list(currentAccount(authentication)).stream()
                .map(ProgramResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a saved program",
            description = "Returns one program only when it belongs to the authenticated account.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Saved program",
                content = @Content(schema = @Schema(implementation = ProgramResponse.class))),
        @ApiResponse(responseCode = "401", description = "Missing, invalid or expired token",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "404", description = "Program not found for this account",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "500", description = "Unexpected server error",
                content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    public ProgramResponse get(
            Authentication authentication,
            @PathVariable String id) {
        return ProgramResponse.from(programService.get(currentAccount(authentication), id));
    }

    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Update a saved program",
            description = "Replaces title, description, language and source code, and refreshes updatedAt.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Program updated",
                content = @Content(schema = @Schema(implementation = ProgramResponse.class))),
        @ApiResponse(responseCode = "400", description = "Invalid title, description, language or source code",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "401", description = "Missing, invalid or expired token",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "404", description = "Program not found for this account",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "413", description = "Request body exceeds the configured size limit",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "500", description = "Unexpected server error",
                content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    public ProgramResponse update(
            Authentication authentication,
            @PathVariable String id,
            @Valid @RequestBody ProgramRequest request) {
        return ProgramResponse.from(
                programService.update(currentAccount(authentication), id, request));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a saved program",
            description = "Deletes one program owned by the authenticated account.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Program deleted"),
        @ApiResponse(responseCode = "401", description = "Missing, invalid or expired token",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "404", description = "Program not found for this account",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "500", description = "Unexpected server error",
                content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    public void delete(
            Authentication authentication,
            @PathVariable String id) {
        programService.delete(currentAccount(authentication), id);
    }

    @PostMapping("/{id}/duplicate")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Duplicate a saved program",
            description = "Creates an independent copy owned by the authenticated account.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Independent copy created",
                content = @Content(schema = @Schema(implementation = ProgramResponse.class))),
        @ApiResponse(responseCode = "401", description = "Missing, invalid or expired token",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "404", description = "Program not found for this account",
                content = @Content(schema = @Schema(implementation = ApiError.class))),
        @ApiResponse(responseCode = "500", description = "Unexpected server error",
                content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    public ProgramResponse duplicate(
            Authentication authentication,
            @PathVariable String id) {
        return ProgramResponse.from(
                programService.duplicate(currentAccount(authentication), id));
    }

    private UserAccount currentAccount(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new AuthenticationRequiredException();
        }
        return users.findByEmail(authentication.getName())
                .orElseThrow(InvalidCredentialsException::new);
    }
}
