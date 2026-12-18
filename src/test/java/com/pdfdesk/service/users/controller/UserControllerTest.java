package com.pdfdesk.service.users.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pdfdesk.service.security.CurrentUserProvider;
import com.pdfdesk.service.users.model.User;
import com.pdfdesk.service.users.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class UserControllerTest {
  @Mock private UserRepository userRepository;
  @Mock private CurrentUserProvider currentUserProvider;

  @InjectMocks private UserController userController;

  @Test
  void getCurrentUserReturnsTheSignedInUser() {
    User user = new User();
    user.setId("u1");
    when(currentUserProvider.getCurrentUserId()).thenReturn("u1");
    when(userRepository.findById("u1")).thenReturn(user);

    assertThat(userController.getCurrentUser()).isSameAs(user);
  }

  @Test
  void getCurrentUserReturnsNullWithoutAValidToken() {
    when(currentUserProvider.getCurrentUserId()).thenReturn(null);

    assertThat(userController.getCurrentUser()).isNull();
    verifyNoInteractions(userRepository);
  }
}
