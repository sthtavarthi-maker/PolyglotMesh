package com.polyglotmesh.config;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * JWT settings for API authentication.
 *
 * <p>The signing key is intentionally not part of the repository. It is read
 * from {@code POLYGLOTMESH_JWT_SECRET}; {@link com.polyglotmesh.service.JwtService}
 * refuses to start when it is missing or shorter than 32 bytes, because HMAC-SHA256
 * needs a 256-bit key.</p>
 *
 * @param secret     HMAC signing key, supplied by the environment
 * @param expiration how long an issued token stays valid
 * @param issuer     value written to and required from the {@code iss} claim
 */
@ConfigurationProperties(prefix = "polyglotmesh.jwt")
public record JwtProperties(String secret, Duration expiration, String issuer) {

    private static final Duration DEFAULT_EXPIRATION = Duration.ofHours(1);
    private static final String DEFAULT_ISSUER = "polyglotmesh";

    public JwtProperties {
        secret = secret == null ? "" : secret;
        expiration = expiration == null || expiration.isNegative() || expiration.isZero()
                ? DEFAULT_EXPIRATION
                : expiration;
        issuer = issuer == null || issuer.isBlank() ? DEFAULT_ISSUER : issuer;
    }

    public byte[] secretBytes() {
        return secret.getBytes(StandardCharsets.UTF_8);
    }
}
