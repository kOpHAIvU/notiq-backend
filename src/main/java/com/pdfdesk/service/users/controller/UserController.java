package com.pdfdesk.service.users.controller;

import com.pdfdesk.service.security.CurrentUserProvider;
import com.pdfdesk.service.users.model.User;
import com.pdfdesk.service.users.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

@Controller
@RequiredArgsConstructor
public class UserController {

  private final UserRepository userRepository;
  private final CurrentUserProvider currentUserProvider;

  @QueryMapping
  public User getCurrentUser() {
    String userId = currentUserProvider.getCurrentUserId();
    if (userId == null) {
      return null;
    }
    return userRepository.findById(userId);
  }
}
