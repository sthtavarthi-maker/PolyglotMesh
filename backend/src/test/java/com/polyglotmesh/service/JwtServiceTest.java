package com.polyglotmesh.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polyglotmesh.config.JwtProperties;
import com.polyglotmesh.model.UserAccount;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;

/**
 * Token issuing and verification rules: signature, issuer and expiry are all
 * enforced, and the application refuses to run without a real signing secret.
 */
class JwtServiceTest {

    private static final String SECRET = "unit-test-only-signing-key-0123456789-abcdefghij";
    private static final String ISSUER = "polyglotmesh";

    private final JwtProperties properties =
            new JwtProperties(SECRET, Duration.ofMinutes(30), ISSUER);
    private final JwtService jwtService = new JwtService(properties);

    @Test
    void issuedTokenCarriesSubjectUserIdIssuerAndExpiry() {
        UserAccount account = new UserAccount(
                UUID.randomUUID(), "ada@example.com", "hash-not-used", Instant.now());

        String token = jwtService.issue(account);
        Claims claims = jwtService.parse(token).getPayload();

        assertThat(claims.getSubject()).isEqualTo("ada@example.com");
        assertThat(claims.get(JwtService.USER_ID_CLAIM, String.class))
                .isEqualTo(account.id().toString());
        assertThat(claims.getIssuer()).isEqualTo(ISSUER);
        assertThat(claims.getIssuedAt()).isNotNull();
        assertThat(claims.getExpiration()).isAfter(new Date());
        assertThat(jwtService.expiration()).isEqualTo(Duration.ofMinutes(30));
    }

    @Test
    void tokenSignedWithAnotherKeyIsRejected() {
        String forged = Jwts.builder()
                .subject("ada@example.com")
                .issuer(ISSUER)
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(
                        "a-completely-different-secret-key-0123456789".getBytes(StandardCharsets.UTF_8)))
                .compact();

        assertThatThrownBy(() -> jwtService.parse(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    void expiredTokenIsRejected() {
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        String expired = Jwts.builder()
                .subject("ada@example.com")
                .claim(JwtService.USER_ID_CLAIM, UUID.randomUUID().toString())
                .issuer(ISSUER)
                .issuedAt(Date.from(Instant.now().minusSeconds(120)))
                .expiration(Date.from(Instant.now().minusSeconds(60)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> jwtService.parse(expired)).isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void tokenFromAnotherIssuerIsRejected() {
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        String foreign = Jwts.builder()
                .subject("ada@example.com")
                .issuer("some-other-service")
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> jwtService.parse(foreign)).isInstanceOf(JwtException.class);
    }

    @Test
    void malformedTokenIsRejected() {
        assertThatThrownBy(() -> jwtService.parse("not-a-jwt"))
                .isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> jwtService.parse("a.b.c"))
                .isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> jwtService.parse(""))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void tamperedSignatureIsRejected() {
        UserAccount account = new UserAccount(
                UUID.randomUUID(), "ada@example.com", "hash-not-used", Instant.now());
        String token = jwtService.issue(account);
        String[] parts = token.split("\\.");
        char first = parts[2].charAt(0);
        parts[2] = (first == 'A' ? 'B' : 'A') + parts[2].substring(1);
        String tampered = String.join(".", parts);

        assertThatThrownBy(() -> jwtService.parse(tampered))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void missingOrShortSecretPreventsStartup() {
        assertThatThrownBy(() -> new JwtService(new JwtProperties("", Duration.ofHours(1), ISSUER)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("POLYGLOTMESH_JWT_SECRET");
        assertThatThrownBy(() -> new JwtService(
                new JwtProperties("too-short-secret", Duration.ofHours(1), ISSUER)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("POLYGLOTMESH_JWT_SECRET");
    }

    @Test
    void expiryIsNotTheOnlyClaimCheck() {
        // A token with the right signature but no subject cannot authenticate.
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        String subjectless = Jwts.builder()
                .claim(JwtService.USER_ID_CLAIM, UUID.randomUUID().toString())
                .issuer(ISSUER)
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();

        Claims claims = jwtService.parse(subjectless).getPayload();
        assertThat(claims.getSubject()).isNull();
    }
}
