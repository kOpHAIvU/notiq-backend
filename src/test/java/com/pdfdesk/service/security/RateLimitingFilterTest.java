package com.pdfdesk.service.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RateLimitingFilterTest {
  private static final int TOO_MANY_REQUESTS = 429;

  private MockHttpServletResponse send(RateLimitingFilter filter, String remoteAddr)
      throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/graphql");
    request.setRemoteAddr(remoteAddr);
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, new MockFilterChain());
    return response;
  }

  @Test
  void rejectsRequestsOverCapacityWith429() throws Exception {
    RateLimitingFilter filter = new RateLimitingFilter(2, 0);

    assertThat(send(filter, "10.0.0.1").getStatus()).isEqualTo(200);
    assertThat(send(filter, "10.0.0.1").getStatus()).isEqualTo(200);

    MockHttpServletResponse limited = send(filter, "10.0.0.1");
    assertThat(limited.getStatus()).isEqualTo(TOO_MANY_REQUESTS);
    assertThat(limited.getContentAsString()).isEqualTo("Rate limit exceeded");
  }

  @Test
  void keepsASeparateBucketPerClientAddress() throws Exception {
    RateLimitingFilter filter = new RateLimitingFilter(1, 0);

    assertThat(send(filter, "10.0.0.1").getStatus()).isEqualTo(200);
    assertThat(send(filter, "10.0.0.1").getStatus()).isEqualTo(TOO_MANY_REQUESTS);
    assertThat(send(filter, "10.0.0.2").getStatus()).isEqualTo(200);
  }
}
