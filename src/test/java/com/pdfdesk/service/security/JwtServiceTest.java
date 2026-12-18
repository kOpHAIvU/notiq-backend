package com.pdfdesk.service.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.pdfdesk.service.users.model.User;
import org.junit.jupiter.api.Test;

class JwtServiceTest {
  private final JwtService jwtService = new JwtService();

  @Test
  void extractUserIdReturnsTheSubjectOfAGeneratedToken() {
    User user = new User();
    user.setId("user-123");
    user.setEmail("user@example.com");

    String token = jwtService.generateToken(user);

    assertThat(jwtService.extractUserId(token)).isEqualTo("user-123");
  }

  @Test
  void extractUserIdReturnsNullForATamperedToken() {
    User user = new User();
    user.setId("user-123");
    String token = jwtService.generateToken(user);
    String tampered = token.substring(0, token.length() - 2) + "xx";

    assertThat(jwtService.extractUserId(tampered)).isNull();
  }

  @Test
  void extractUserIdReturnsNullForGarbage() {
    assertThat(jwtService.extractUserId("not-a-jwt")).isNull();
  }
}
