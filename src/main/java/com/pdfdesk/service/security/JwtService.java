package com.pdfdesk.service.security;

import com.pdfdesk.service.users.model.User;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.time.Duration;
import java.util.Base64;
import java.util.Date;
import javax.crypto.SecretKey;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Signs and verifies the HS256 access tokens returned by login, register and Google sign-in.
 *
 * <p>The signing key comes from {@code security.jwt.secret} (env {@code JWT_SECRET}): a Base64
 * string of at least 32 random bytes, e.g. {@code openssl rand -base64 32}. The app refuses to
 * start without one, so a missing secret can never fall back to a key everyone knows.
 */
@Slf4j
@Service
public class JwtService {
  static final int MIN_KEY_BYTES = 32;

  private final SecretKey key;
  private final Duration expiration;

  public JwtService(
      @Value("${security.jwt.secret:}") String secret,
      @Value("${security.jwt.expiration:24h}") Duration expiration) {
    this.key = toKey(secret);
    this.expiration = expiration;
  }

  private static SecretKey toKey(String secret) {
    if (secret == null || secret.isBlank()) {
      throw new IllegalStateException(
          "JWT_SECRET is not set. Generate one with `openssl rand -base64 32` and set it in the"
              + " environment (or .env for docker compose).");
    }
    byte[] bytes;
    try {
      bytes = Base64.getDecoder().decode(secret.trim());
    } catch (IllegalArgumentException ex) {
      throw new IllegalStateException(
          "JWT_SECRET must be Base64, e.g. the output of `openssl rand -base64 32`.", ex);
    }
    if (bytes.length < MIN_KEY_BYTES) {
      throw new IllegalStateException(
          "JWT_SECRET must decode to at least "
              + MIN_KEY_BYTES
              + " bytes; generate one with `openssl rand -base64 32`.");
    }
    return Keys.hmacShaKeyFor(bytes);
  }

  public String generateToken(User user) {
    Date now = new Date();
    return Jwts.builder()
        .subject(user.getId())
        .claim("email", user.getEmail())
        .issuedAt(now)
        .expiration(new Date(now.getTime() + expiration.toMillis()))
        .signWith(key)
        .compact();
  }

  public String extractUserId(String token) {
    try {
      return Jwts.parser()
          .verifyWith(key)
          .build()
          .parseSignedClaims(token)
          .getPayload()
          .getSubject();
    } catch (JwtException | IllegalArgumentException ex) {
      log.warn("Failed to parse JWT: {}", ex.getMessage());
      return null;
    }
  }
}
