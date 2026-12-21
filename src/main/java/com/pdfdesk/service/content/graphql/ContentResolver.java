package com.pdfdesk.service.content.graphql;

import com.pdfdesk.service.content.dto.PageDocument;
import com.pdfdesk.service.content.dto.SaveResult;
import com.pdfdesk.service.content.service.PageContentService;
import com.pdfdesk.service.pages.model.Page;
import com.pdfdesk.service.security.CurrentUserProvider;
import graphql.GraphQLContext;
import graphql.extensions.ExtensionsBuilder;
import graphql.schema.DataFetchingEnvironment;
import lombok.RequiredArgsConstructor;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

@Controller
@RequiredArgsConstructor
public class ContentResolver {
  static final String UNREADABLE = "CONTENT_UNREADABLE";

  private final PageContentService contentService;
  private final CurrentUserProvider currentUserProvider;

  @SchemaMapping
  public PageDocument content(Page page, GraphQLContext context) {
    PageDocument document = contentService.read(page);
    if (document.unreadable()) {
      addExtension(context, "warning", UNREADABLE);
    }
    return document;
  }

  /** {@code blocks} comes from the environment: argument binding doesn't take free-form JSON. */
  @MutationMapping
  public SaveResult savePageContent(
      @Argument String id, @Argument int expectedVersion, DataFetchingEnvironment environment) {
    SaveResult result =
        contentService.save(
            currentUserProvider.requireCurrentUserId(),
            id,
            expectedVersion,
            environment.getArgument("blocks"));
    if (result.removedValues() > 0) {
      addExtension(environment.getGraphQlContext(), "sanitised", result.removedValues());
    }
    return result;
  }

  private static void addExtension(GraphQLContext context, String key, Object value) {
    context.<ExtensionsBuilder>get(ExtensionsBuilder.class).addValue(key, value);
  }
}
