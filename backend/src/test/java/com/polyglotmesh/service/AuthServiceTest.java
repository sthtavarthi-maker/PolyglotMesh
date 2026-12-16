package com.polyglotmesh.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polyglotmesh.config.JwtProperties;
import com.polyglotmesh.dto.LoginRequest;
import com.polyglotmesh.dto.RegisterRequest;
import com.polyglotmesh.exception.DuplicateAccountException;
import com.polyglotmesh.exception.InvalidAccountDetailsException;
import com.polyglotmesh.exception.InvalidCredentialsException;
import com.polyglotmesh.model.UserAccount;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Registration and login rules without a web layer: hashes are BCrypt, duplicate
 * addresses are caught atomically and case-insensitively, and failed logins all
 * look the same from the outside.
 */
class AuthServiceTest {

    private UserStore users;
    private PasswordEncoder encoder;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        users = new UserStore();
        // Low cost factor only to keep this unit test fast; the real app uses 10.
        encoder = new BCryptPasswordEncoder(4);
        JwtService jwtService = new JwtService(
                new JwtProperties("unit-test-only-signing-key-0123456789-abcdefghij",
                        Duration.ofHours(1), "polyglotmesh"));
        authService = new AuthService(users, encoder, jwtService);
    }

    @Test
    void registerHashesPasswordAndIssuesUsableToken() {
        AuthService.AuthSession session =
                authService.register(new RegisterRequest(" Ada@Example.com ", "correct-horse-9"));

        assertThat(session.user().email()).isEqualTo("ada@example.com");
        UserAccount stored = users.findByEmail("ADA@example.com").orElseThrow();
        assertThat(stored.passwordHash()).isNotEqualTo("correct-horse-9");
        assertThat(stored.passwordHash()).startsWith("$2");
        assertThat(encoder.matches("correct-horse-9", stored.passwordHash())).isTrue();
        assertThat(session.token()).isNotBlank();
        assertThat(users.count()).isEqualTo(1);
    }

    @Test
    void duplicateRegistrationIsRejectedRegardlessOfCaseOrSpaces() {
        authService.register(new RegisterRequest("ada@example.com", "correct-horse-9"));

        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("  ADA@Example.com  ", "another-password-1")))
                .isInstanceOf(DuplicateAccountException.class)
                .hasMessage("An account with this email already exists.");
        assertThat(users.count()).isEqualTo(1);
        // The original password is still the only one that works.
        assertThatThrownBy(() -> authService.login(
                new LoginRequest("ada@example.com", "another-password-1")))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void loginAcceptsCorrectPasswordForAnyEmailCasing() {
        authService.register(new RegisterRequest("ada@example.com", "correct-horse-9"));

        AuthService.AuthSession session =
                authService.login(new LoginRequest("  ADA@Example.com ", "correct-horse-9"));

        assertThat(session.user().email()).isEqualTo("ada@example.com");
        assertThat(session.token()).isNotBlank();
    }

    @Test
    void wrongPasswordAndUnknownEmailShareTheSameError() {
        authService.register(new RegisterRequest("ada@example.com", "correct-horse-9"));

        assertThatThrownBy(() -> authService.login(
                new LoginRequest("ada@example.com", "wrong-password-1")))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Invalid email or password.");
        assertThatThrownBy(() -> authService.login(
                new LoginRequest("nobody@example.com", "wrong-password-1")))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Invalid email or password.");
    }

    @Test
    void passwordLongerThan72BytesIsRejectedInsteadOfTruncated() {
        // 41 characters, but é is 2 bytes in UTF-8: 40 * 2 + 1 = 81 bytes.
        String longPassword = "é".repeat(40) + "1";

        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("ada@example.com", longPassword)))
                .isInstanceOf(InvalidAccountDetailsException.class)
                .hasMessageContaining("72 bytes");
        assertThat(users.count()).isZero();

        authService.register(new RegisterRequest("ada@example.com", "correct-horse-9"));
        String longVariant = "correct-horse-9" + "a".repeat(70);
        assertThatThrownBy(() -> authService.login(
                new LoginRequest("ada@example.com", longVariant)))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void tokenLifetimeMatchesConfiguration() {
        assertThat(authService.tokenLifetimeSeconds()).isEqualTo(3600);
    }
}
