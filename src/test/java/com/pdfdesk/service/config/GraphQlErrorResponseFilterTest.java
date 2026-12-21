package com.pdfdesk.service.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class GraphQlErrorResponseFilterTest {

  private static MockHttpServletResponse filter(String body) throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    new GraphQlErrorResponseFilter()
        .doFilter(
            new MockHttpServletRequest("POST", "/graphql"),
            response,
            (request, wrapped) ->
                wrapped.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8)));
    return response;
  }

  @Test
  void anErrorKeepsItsDetails() throws Exception {
    MockHttpServletResponse response =
        filter(
            "{\"errors\":[{\"message\":\"Too large\","
                + "\"extensions\":{\"code\":302,\"limitBytes\":10}}]}");

    assertThat(response.getStatus()).isEqualTo(400);
    assertThat(response.getContentAsString())
        .isEqualTo(
            "{\"code\":\"302\",\"message\":\"Too large\","
                + "\"extensions\":{\"code\":302,\"limitBytes\":10}}");
  }

  @Test
  void anErrorWithoutExtensionsHasNone() throws Exception {
    assertThat(filter("{\"errors\":[{\"message\":\"Bad\"}]}").getContentAsString())
        .isEqualTo("{\"code\":\"ERROR\",\"message\":\"Bad\"}");
  }

  @Test
  void aSuccessIsUntouched() throws Exception {
    MockHttpServletResponse response = filter("{\"data\":{}}");

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(response.getContentAsString()).isEqualTo("{\"data\":{}}");
  }
}
