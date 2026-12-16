package com.polyglotmesh.controller;

import com.polyglotmesh.dto.AuthResponse;
import com.polyglotmesh.dto.LoginRequest;
import com.polyglotmesh.dto.RegisterRequest;
import com.polyglotmesh.dto.UserResponse;
import com.polyglotmesh.exception.AuthenticationRequiredException;
import com.polyglotmesh.exception.InvalidCredentialsException;
import com.polyglotmesh.model.UserAccount;
import com.polyglotmesh.security.AuthCookies;
import com.polyglotmesh.service.AuthService;
import com.polyglotmesh.service.UserStore;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Registration, login, logout and session lookup.
 *
 * <p>Register and login both set the HttpOnly session cookie. The signed token
 * is also returned in the body for non-browser clients, which can send it as a
 * Bearer header. Logout only clears the cookie: the API is stateless and tokens
 * are short-lived, so there is no server-side session list to revoke.</p>
 */
@RestController
@RequestMapping("/api/auth")
@Tag(name = "Authentication", description = "Account registration and JWT sessions")
public class AuthController {

    private final AuthService authService;
    private final UserStore users;

    public AuthController(AuthService authService, UserStore users) {
        this.authService = authService;
        this.users = users;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Register an account",
            description = "Creates an account with a BCrypt-hashed password and signs the caller in.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Account created and signed in"),
        @ApiResponse(responseCode = "400", description = "Invalid email or weak password"),
        @ApiResponse(responseCode = "409", description = "Email already registered")
    })
    public AuthResponse register(
            @Valid @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        AuthService.AuthSession session = authService.register(request);
        long lifetime = authService.tokenLifetimeSeconds();
        AuthCookies.write(httpRequest, httpResponse, session.token(), lifetime);
        return session.toResponse(lifetime);
    }

    @PostMapping("/login")
    @Operation(summary = "Log in",
            description = "Verifies the password and issues a signed JWT as an HttpOnly cookie.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Credentials accepted"),
        @ApiResponse(responseCode = "400", description = "Missing or malformed credentials"),
        @ApiResponse(responseCode = "401", description = "Invalid email or password")
    })
    public AuthResponse login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        AuthService.AuthSession session = authService.login(request);
        long lifetime = authService.tokenLifetimeSeconds();
        AuthCookies.write(httpRequest, httpResponse, session.token(), lifetime);
        return session.toResponse(lifetime);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Log out", description = "Clears the session cookie.")
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        AuthCookies.clear(request, response);
    }

    @GetMapping("/me")
    @Operation(summary = "Current account",
            description = "Returns the account behind the presented JWT; requires authentication.")
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Authenticated account"),
        @ApiResponse(responseCode = "401", description = "No valid token")
    })
    public UserResponse me(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new AuthenticationRequiredException();
        }
        UserAccount account = users.findByEmail(authentication.getName())
                .orElseThrow(InvalidCredentialsException::new);
        return new UserResponse(account.id(), account.email());
    }
}
