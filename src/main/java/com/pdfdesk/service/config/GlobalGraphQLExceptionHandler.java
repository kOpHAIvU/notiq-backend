package com.pdfdesk.service.config;

import com.pdfdesk.service.auth.exception.AuthException;
import com.pdfdesk.service.common.ForbiddenException;
import com.pdfdesk.service.common.NotFoundException;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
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

    if (ex instanceof ForbiddenException) {
      return GraphqlErrorBuilder.newError()
          .message(ex.getMessage())
          .path(env.getExecutionStepInfo().getPath())
          .extensions(Map.of("code", "FORBIDDEN"))
          .build();
    }

    if (ex instanceof NotFoundException) {
      return GraphqlErrorBuilder.newError()
          .message(ex.getMessage())
          .path(env.getExecutionStepInfo().getPath())
          .extensions(Map.of("code", "NOT_FOUND"))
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
