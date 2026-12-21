package com.pdfdesk.service.config;

import com.pdfdesk.service.assets.exception.UploadException;
import com.pdfdesk.service.auth.exception.AuthException;
import com.pdfdesk.service.content.exception.ContentException;
import com.pdfdesk.service.pages.exception.PageException;
import com.pdfdesk.service.security.UnauthenticatedException;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import java.util.HashMap;
import java.util.Map;
import org.jspecify.annotations.NonNull;
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter;
import org.springframework.stereotype.Component;

@Component
public class GlobalGraphQLExceptionHandler extends DataFetcherExceptionResolverAdapter {

  @Override
  protected GraphQLError resolveToSingleError(
      @NonNull Throwable ex, graphql.schema.@NonNull DataFetchingEnvironment env) {

    if (ex instanceof AuthException authEx) {
      return GraphqlErrorBuilder.newError()
          .message(authEx.getMessage())
          .path(env.getExecutionStepInfo().getPath())
          .extensions(Map.of("code", authEx.getCode()))
          .build();
    }

    if (ex instanceof PageException pageEx) {
      return GraphqlErrorBuilder.newError()
          .message(pageEx.getMessage())
          .path(env.getExecutionStepInfo().getPath())
          .extensions(Map.of("code", pageEx.getCode()))
          .build();
    }

    if (ex instanceof UploadException uploadEx) {
      Map<String, Object> extensions = new HashMap<>(uploadEx.getDetails());
      extensions.put("code", uploadEx.getCode());
      return GraphqlErrorBuilder.newError()
          .message(uploadEx.getMessage())
          .path(env.getExecutionStepInfo().getPath())
          .extensions(extensions)
          .build();
    }

    if (ex instanceof ContentException contentEx) {
      Map<String, Object> extensions = new HashMap<>(contentEx.getDetails());
      extensions.put("code", contentEx.getCode());
      return GraphqlErrorBuilder.newError()
          .message(contentEx.getMessage())
          .path(env.getExecutionStepInfo().getPath())
          .extensions(extensions)
          .build();
    }

    if (ex instanceof UnauthenticatedException) {
      return GraphqlErrorBuilder.newError()
          .message(ex.getMessage())
          .path(env.getExecutionStepInfo().getPath())
          .extensions(Map.of("code", "UNAUTHENTICATED"))
          .build();
    }

    if (ex instanceof IllegalArgumentException) {
      return GraphqlErrorBuilder.newError()
          .message(ex.getMessage())
          .path(env.getExecutionStepInfo().getPath())
          .extensions(Map.of("code", "BAD_REQUEST"))
          .build();
    }

    return GraphqlErrorBuilder.newError()
        .message("Internal server error")
        .extensions(Map.of("code", "INTERNAL_ERROR"))
        .build();
  }
}
