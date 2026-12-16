package com.polyglotmesh.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * Public account view. Never contains the password hash.
 *
 * @param id    account identifier
 * @param email normalised email address
 */
@Schema(description = "Authenticated account")
public record UserResponse(UUID id, String email) {
}
