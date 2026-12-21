package com.pdfdesk.service.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pdfdesk.service.content.exception.ContentErrorCode;
import com.pdfdesk.service.content.exception.ContentException;
import graphql.GraphQLError;
import graphql.execution.ResultPath;
import graphql.schema.DataFetchingEnvironment;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GlobalGraphQLExceptionHandlerTest {

  @Test
  void aContentErrorKeepsItsCodeMessageAndDetails() {
    DataFetchingEnvironment env = mock(DataFetchingEnvironment.class, RETURNS_DEEP_STUBS);
    when(env.getExecutionStepInfo().getPath()).thenReturn(ResultPath.parse("/savePageContent"));
    ContentException refused =
        new ContentException(ContentErrorCode.INVALID_DOCUMENT, Map.of("blockType", "video"));

    GraphQLError error = new GlobalGraphQLExceptionHandler().resolveToSingleError(refused, env);

    assertThat(error.getMessage()).isEqualTo("This document isn't valid.");
    assertThat(error.getExtensions()).isEqualTo(Map.of("code", 221, "blockType", "video"));
  }
}
