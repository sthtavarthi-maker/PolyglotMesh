package com.polyglotmesh.service;

import com.polyglotmesh.config.JwtProperties;
import com.polyglotmesh.model.UserAccount;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Service;

/**
 * Issues and verifies HMAC-SHA256 JSON Web Tokens.
 *
 * <p>The signing key comes from {@code POLYGLOTMESH_JWT_SECRET} through
 * {@link JwtProperties}. There is no fallback key: a missing or short secret
 * fails application startup rather than silently shipping a predictable one.
 * Verification checks the signature, the issuer and the expiry; a malformed or
 * tampered token throws {@link JwtException} and is treated as unauthenticated.</p>
 */
@Service
public class JwtService {

    /** HS256 requires a key of at least 256 bits. */
    static final int MIN_SECRET_BYTES = 32;

    public static final String USER_ID_CLAIM = "uid";

    private final SecretKey key;
    private final Duration expiration;
    private final String issuer;

    public JwtService(JwtProperties properties) {
        byte[] secret = properties.secretBytes();
        if (secret.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("""
                    polyglotmesh.jwt.secret is missing or too short. Set the \
                    POLYGLOTMESH_JWT_SECRET environment variable to at least 32 bytes \
                    (for example: openssl rand -base64 48).""");
        }
        this.key = Keys.hmacShaKeyFor(secret);
        this.expiration = properties.expiration();
        this.issuer = properties.issuer();
    }

    public String issue(UserAccount account) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(account.email())
                .claim(USER_ID_CLAIM, account.id().toString())
                .issuer(issuer)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(expiration)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * Verifies signature, issuer and expiry.
     *
     * @throws JwtException when the token is malformed, tampered, expired or from another issuer
     */
    public Jws<Claims> parse(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .requireIssuer(issuer)
                .build()
                .parseSignedClaims(token);
    }

    public Duration expiration() {
        return expiration;
    }
}
