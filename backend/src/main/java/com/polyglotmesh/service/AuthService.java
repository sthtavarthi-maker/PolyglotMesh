package com.polyglotmesh.service;

import com.polyglotmesh.dto.AuthResponse;
import com.polyglotmesh.dto.LoginRequest;
import com.polyglotmesh.dto.RegisterRequest;
import com.polyglotmesh.dto.UserResponse;
import com.polyglotmesh.exception.DuplicateAccountException;
import com.polyglotmesh.exception.InvalidAccountDetailsException;
import com.polyglotmesh.exception.InvalidCredentialsException;
import com.polyglotmesh.model.UserAccount;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Registration and login.
 *
 * <p>Passwords are hashed with BCrypt before they touch the store; the plaintext
 * is never retained. Login runs a BCrypt comparison even when the address is
 * unknown, using a dummy hash, so response timing does not reveal which addresses
 * are registered. The error message is identical for both cases.</p>
 */
@Service
public class AuthService {

    /** BCrypt reads at most 72 bytes; longer input is rejected rather than truncated. */
    static final int MAX_PASSWORD_BYTES = 72;

    private final UserStore users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final String dummyHash;

    public AuthService(
            UserStore users, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        // A real hash so an unknown address costs the same comparison as a known one.
        this.dummyHash = passwordEncoder.encode("polyglotmesh-dummy-password");
    }

    /** One successful authentication: the signed token and the account it belongs to. */
    public record AuthSession(String token, UserAccount user) {

        public AuthResponse toResponse(long expiresInSeconds) {
            return AuthResponse.bearer(
                    token,
                    expiresInSeconds,
                    new UserResponse(user.id(), user.email()));
        }
    }

    public AuthSession register(RegisterRequest request) {
        requireBcryptCompatiblePassword(request.password());
        String email = UserStore.normaliseEmail(request.email());
        UserAccount account = new UserAccount(
                UUID.randomUUID(),
                email,
                passwordEncoder.encode(request.password()),
                Instant.now());
        if (!users.add(account)) {
            throw new DuplicateAccountException();
        }
        return new AuthSession(jwtService.issue(account), account);
    }

    public AuthSession login(LoginRequest request) {
        UserAccount account = users.findByEmail(request.email()).orElse(null);
        String hash = account == null ? dummyHash : account.passwordHash();
        boolean matches = passwordMatches(request.password(), hash);
        if (account == null || !matches) {
            throw new InvalidCredentialsException();
        }
        return new AuthSession(jwtService.issue(account), account);
    }

    public long tokenLifetimeSeconds() {
        return jwtService.expiration().toSeconds();
    }

    private void requireBcryptCompatiblePassword(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new InvalidAccountDetailsException(
                    "password must be at most " + MAX_PASSWORD_BYTES + " bytes");
        }
    }

    private boolean passwordMatches(String rawPassword, String hash) {
        // BCrypt would silently ignore bytes past 72. Reject them instead of
        // letting a long password authenticate against a shorter prefix.
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            return false;
        }
        return passwordEncoder.matches(rawPassword, hash);
    }
}
