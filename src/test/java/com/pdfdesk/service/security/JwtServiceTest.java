package com.pdfdesk.service.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pdfdesk.service.users.model.User;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class JwtServiceTest {
  private static final String SECRET = secretOf(JwtService.MIN_KEY_BYTES, (byte) 7);
  private static final String OTHER_SECRET = secretOf(JwtService.MIN_KEY_BYTES, (byte) 9);

  private final JwtService jwtService = new JwtService(SECRET, Duration.ofHours(24));

  private static String secretOf(int length, byte fill) {
    byte[] bytes = new byte[length];
    Arrays.fill(bytes, fill);
    return Base64.getEncoder().encodeToString(bytes);
  }

  private static User user(String id) {
    User user = new User();
    user.setId(id);
    user.setEmail(id + "@example.com");
    return user;
  }

  @Test
  void extractUserIdReturnsTheSubjectOfAGeneratedToken() {
    String token = jwtService.generateToken(user("user-123"));

    assertThat(jwtService.extractUserId(token)).isEqualTo("user-123");
  }

  @Test
  void extractUserIdReturnsNullForATamperedToken() {
    String token = jwtService.generateToken(user("user-123"));
    String tampered = token.substring(0, token.length() - 2) + "xx";

    assertThat(jwtService.extractUserId(tampered)).isNull();
  }

  @Test
  void extractUserIdReturnsNullForGarbage() {
    assertThat(jwtService.extractUserId("not-a-jwt")).isNull();
  }

  @Test
  void rejectsATokenSignedWithAnotherSecret() {
    String foreign =
        new JwtService(OTHER_SECRET, Duration.ofHours(24)).generateToken(user("user-123"));

    assertThat(jwtService.extractUserId(foreign)).isNull();
  }

  @Test
  void rejectsAnExpiredToken() {
    String expired = new JwtService(SECRET, Duration.ofSeconds(-1)).generateToken(user("user-123"));

    assertThat(jwtService.extractUserId(expired)).isNull();
  }

  @Test
  void refusesToStartWithoutASecret() {
    assertThatThrownBy(() -> new JwtService("", Duration.ofHours(24)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("JWT_SECRET is not set");
  }

  @Test
  void refusesASecretThatIsNotBase64() {
    assertThatThrownBy(() -> new JwtService("not base64 !!", Duration.ofHours(24)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("must be Base64");
  }

  @Test
  void refusesASecretShorterThan32Bytes() {
    assertThatThrownBy(() -> new JwtService(secretOf(16, (byte) 1), Duration.ofHours(24)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("at least 32 bytes");
  }
}
