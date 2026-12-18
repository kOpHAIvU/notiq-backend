package com.pdfdesk.service.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pdfdesk.constants.AuthErrorCode;
import com.pdfdesk.service.auth.dto.AuthPayload;
import com.pdfdesk.service.auth.exception.AuthException;
import com.pdfdesk.service.google.service.GoogleService;
import com.pdfdesk.service.google.service.GoogleService.GoogleTokenInfo;
import com.pdfdesk.service.security.JwtService;
import com.pdfdesk.service.users.model.User;
import com.pdfdesk.service.users.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {
  private static final String EMAIL = "alice@example.com";
  private static final String PASSWORD = "Str0ng!pw";
  private static final String TOKEN = "jwt-token";

  @Mock private UserRepository userRepository;
  @Mock private JwtService jwtService;
  @Mock private GoogleService googleService;

  private AuthService authService;

  @BeforeEach
  void setUp() {
    authService = new AuthService(userRepository, jwtService, googleService);
  }

  private static User emailUser() {
    User user = new User();
    user.setId("u1");
    user.setEmail(EMAIL);
    user.setProvider(AuthService.SIGN_IN_TYPE_EMAIL_PASSWORD);
    user.setPasswordHash(new BCryptPasswordEncoder().encode(PASSWORD));
    return user;
  }

  private static int codeOf(Throwable ex) {
    return ((AuthException) ex).getCode();
  }

  @Test
  void loginNormalizesTheEmailAndReturnsAToken() {
    User user = emailUser();
    when(userRepository.findByEmail(EMAIL)).thenReturn(user);
    when(jwtService.generateToken(user)).thenReturn(TOKEN);

    AuthPayload payload = authService.login("  Alice@Example.COM ", PASSWORD);

    assertThat(payload.token()).isEqualTo(TOKEN);
    assertThat(payload.user()).isSameAs(user);
  }

  @Test
  void loginFailsForAnUnknownEmail() {
    assertThatThrownBy(() -> authService.login(EMAIL, PASSWORD))
        .isInstanceOf(AuthException.class)
        .satisfies(ex -> assertThat(codeOf(ex)).isEqualTo(AuthErrorCode.USER_NOT_FOUND.getCode()));
  }

  @Test
  void loginFailsForAWrongPassword() {
    when(userRepository.findByEmail(EMAIL)).thenReturn(emailUser());

    assertThatThrownBy(() -> authService.login(EMAIL, "wrong"))
        .isInstanceOf(AuthException.class)
        .satisfies(
            ex -> assertThat(codeOf(ex)).isEqualTo(AuthErrorCode.INVALID_PASSWORD.getCode()));
  }

  @Test
  void loginFailsForAGoogleAccount() {
    User user = emailUser();
    user.setProvider(AuthService.SIGN_IN_TYPE_GOOGLE_OAUTH);
    when(userRepository.findByEmail(EMAIL)).thenReturn(user);

    assertThatThrownBy(() -> authService.login(EMAIL, PASSWORD))
        .isInstanceOf(AuthException.class)
        .satisfies(
            ex -> assertThat(codeOf(ex)).isEqualTo(AuthErrorCode.IS_GOOGLE_PROVIDER.getCode()));
  }

  @Test
  void registerRejectsAnEmailThatIsAlreadyUsed() {
    when(userRepository.findByEmail(EMAIL)).thenReturn(emailUser());

    assertThatThrownBy(() -> authService.register("Alice", EMAIL, PASSWORD))
        .isInstanceOf(AuthException.class)
        .satisfies(ex -> assertThat(codeOf(ex)).isEqualTo(AuthErrorCode.USED_EMAIL.getCode()));
    verify(userRepository, never()).save(any());
  }

  @Test
  void googleLoginCreatesAUserNamedAfterTheEmailWhenGoogleSendsNoName() {
    when(googleService.verifyAndGetSubAndEmail("id-token"))
        .thenReturn(new GoogleTokenInfo("Alice@Example.com", null));
    when(jwtService.generateToken(any(User.class))).thenReturn(TOKEN);

    AuthPayload payload = authService.loginWithGoogle("id-token");

    ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
    verify(userRepository).save(saved.capture());
    assertThat(saved.getValue().getEmail()).isEqualTo(EMAIL);
    assertThat(saved.getValue().getFullName()).isEqualTo("alice");
    assertThat(saved.getValue().getProvider()).isEqualTo(AuthService.SIGN_IN_TYPE_GOOGLE_OAUTH);
    assertThat(payload.token()).isEqualTo(TOKEN);
  }

  @Test
  void googleLoginRejectsAnEmailPasswordAccount() {
    when(googleService.verifyAndGetSubAndEmail("id-token"))
        .thenReturn(new GoogleTokenInfo(EMAIL, "Alice"));
    when(userRepository.findByEmail(EMAIL)).thenReturn(emailUser());

    assertThatThrownBy(() -> authService.loginWithGoogle("id-token"))
        .isInstanceOf(AuthException.class)
        .satisfies(
            ex -> assertThat(codeOf(ex)).isEqualTo(AuthErrorCode.IS_GMAIL_PASS_PROVIDER.getCode()));
  }
}
