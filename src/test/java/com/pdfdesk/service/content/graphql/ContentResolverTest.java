package com.pdfdesk.service.content.graphql;

import static com.pdfdesk.service.pages.PageFixtures.ME;
import static com.pdfdesk.service.pages.PageFixtures.page;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pdfdesk.service.config.GlobalGraphQLExceptionHandler;
import com.pdfdesk.service.config.GraphQlErrorResponseFilter;
import com.pdfdesk.service.config.GraphQlScalarConfig;
import com.pdfdesk.service.content.model.Gzip;
import com.pdfdesk.service.content.model.PageContent;
import com.pdfdesk.service.content.repository.PageContentRepository;
import com.pdfdesk.service.content.service.PageContentService;
import com.pdfdesk.service.content.service.SaveRateLimiter;
import com.pdfdesk.service.content.validation.DocumentValidator;
import com.pdfdesk.service.pages.graphql.PageResolver;
import com.pdfdesk.service.pages.model.Page;
import com.pdfdesk.service.pages.repository.ContentSave;
import com.pdfdesk.service.pages.repository.PageRepository;
import com.pdfdesk.service.pages.service.PageGuard;
import com.pdfdesk.service.pages.service.PageService;
import com.pdfdesk.service.pages.service.PageTreeService;
import com.pdfdesk.service.security.CurrentUserProvider;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.graphql.data.method.annotation.support.AnnotatedControllerConfigurer;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.graphql.execution.DefaultBatchLoaderRegistry;
import org.springframework.graphql.execution.DefaultExecutionGraphQlService;
import org.springframework.graphql.execution.GraphQlSource;
import org.springframework.graphql.server.WebGraphQlHandler;
import org.springframework.graphql.server.webmvc.GraphQlHttpHandler;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.function.RouterFunctions;

/** Real schema, resolvers and response filter over HTTP; only storage is mocked. */
class ContentResolverTest {
  private static final String ID = "7d444840-9dc0-11d1-b245-5ffdce74fad2";
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String SAVE =
      """
      mutation($id: ID!, $blocks: JSON!) {
        savePageContent(id: $id, expectedVersion: 3, blocks: $blocks) { version updatedAt }
      }
      """;
  private static final String READ =
      "query($id: ID!) { page(id: $id) { content { version blocks updatedAt } } }";

  private final PageRepository pageRepository = mock(PageRepository.class);
  private final PageContentRepository contentRepository = mock(PageContentRepository.class);
  private final PageService pageService = mock(PageService.class);
  private final GenericApplicationContext context = new GenericApplicationContext();
  private MockMvc mvc;

  @BeforeEach
  void setUp() throws Exception {
    CurrentUserProvider user = mock(CurrentUserProvider.class);
    when(user.requireCurrentUserId()).thenReturn(ME);
    PageContentService contentService =
        new PageContentService(
            contentRepository,
            pageRepository,
            new PageGuard(pageRepository),
            new DocumentValidator(),
            new SaveRateLimiter(),
            358_400);
    DefaultBatchLoaderRegistry batchLoaders = new DefaultBatchLoaderRegistry();
    context.registerBean(BatchLoaderRegistry.class, () -> batchLoaders);
    context.registerBean(ContentResolver.class, () -> new ContentResolver(contentService, user));
    context.registerBean(
        PageResolver.class, () -> new PageResolver(pageService, mock(PageTreeService.class), user));
    context.refresh();
    AnnotatedControllerConfigurer controllers = new AnnotatedControllerConfigurer();
    controllers.setApplicationContext(context);
    controllers.afterPropertiesSet();

    GraphQlSource source =
        GraphQlSource.schemaResourceBuilder()
            .schemaResources(
                new PathMatchingResourcePatternResolver()
                    .getResources("classpath:graphql/*.graphqls"))
            .configureRuntimeWiring(new GraphQlScalarConfig().scalars())
            .configureRuntimeWiring(controllers)
            .exceptionResolvers(List.of(new GlobalGraphQLExceptionHandler()))
            .build();
    DefaultExecutionGraphQlService service = new DefaultExecutionGraphQlService(source);
    service.addDataLoaderRegistrar(batchLoaders);
    GraphQlHttpHandler handler = new GraphQlHttpHandler(WebGraphQlHandler.builder(service).build());
    mvc =
        MockMvcBuilders.routerFunctions(
                RouterFunctions.route().POST("/graphql", handler::handleRequest).build())
            .addFilters(new GraphQlErrorResponseFilter())
            .build();
  }

  @AfterEach
  void close() {
    context.close();
  }

  private JsonNode post(String query, Map<String, Object> variables) throws Exception {
    byte[] body = JSON.writeValueAsBytes(Map.of("query", query, "variables", variables));
    MvcResult result =
        mvc.perform(
                MockMvcRequestBuilders.post("/graphql")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .content(body))
            .andReturn();
    if (result.getRequest().isAsyncStarted()) {
      result = mvc.perform(asyncDispatch(result)).andReturn();
    }
    return JSON.readTree(result.getResponse().getContentAsByteArray());
  }

  private JsonNode save(Object... blocks) throws Exception {
    return post(SAVE, Map.of("id", ID, "blocks", List.of(blocks)));
  }

  private static Map<String, Object> paragraphWithLink(String href) {
    List<Object> text = List.of(Map.of("type", "text", "text", "Đường", "styles", Map.of()));
    return Map.of(
        "id", "b1",
        "type", "paragraph",
        "props", Map.of(),
        "content", List.of(Map.of("type", "link", "href", href, "content", text)),
        "children", List.of());
  }

  private void repositoryAnswers(ContentSave.Status status, Integer currentVersion) {
    when(pageRepository.saveContent(any(), anyInt()))
        .thenReturn(new ContentSave(status, currentVersion));
  }

  @Test
  void theNumberOfRemovedValuesReachesTheResponse() throws Exception {
    repositoryAnswers(ContentSave.Status.SAVED, null);

    JsonNode body = save(paragraphWithLink("javascript:alert(1)"));

    assertThat(body.at("/data/savePageContent/version").asInt()).isEqualTo(4);
    assertThat(body.at("/extensions/sanitised").asInt()).isEqualTo(1);
  }

  @Test
  void aCleanSaveHasNoExtensions() throws Exception {
    repositoryAnswers(ContentSave.Status.SAVED, null);

    JsonNode body = save(paragraphWithLink("https://example.com"));

    assertThat(body.at("/data/savePageContent/updatedAt").asText()).isNotEmpty();
    assertThat(body.has("extensions")).isFalse();
  }

  @Test
  void aConflictCarriesTheCurrentVersion() throws Exception {
    repositoryAnswers(ContentSave.Status.STALE_VERSION, 9);
    when(pageRepository.findById(ID)).thenReturn(page(ID, Page.ROOT));

    JsonNode body = save();

    assertThat(body.at("/code").asText()).isEqualTo("211");
    assertThat(body.at("/extensions/currentVersion").asInt()).isEqualTo(9);
  }

  @Test
  void contentIsReturnedAsJson() throws Exception {
    byte[] blocks = JSON.writeValueAsBytes(List.of(paragraphWithLink("https://example.com")));
    when(pageService.get(ME, ID)).thenReturn(page(ID, Page.ROOT));
    when(contentRepository.findByPageId(ID))
        .thenReturn(PageContent.of(ID, ME, 2, Gzip.compress(blocks), blocks.length, "now"));

    JsonNode body = post(READ, Map.of("id", ID));

    assertThat(body.at("/data/page/content/blocks")).isEqualTo(JSON.readTree(blocks));
    assertThat(body.at("/data/page/content/version").asInt()).isEqualTo(2);
  }

  @Test
  void aBrokenStoredDocumentIsEmptyWithAWarning() throws Exception {
    when(pageService.get(ME, ID)).thenReturn(page(ID, Page.ROOT));
    when(contentRepository.findByPageId(ID))
        .thenReturn(PageContent.of(ID, ME, 2, new byte[] {1, 2}, 2, "now"));

    JsonNode body = post(READ, Map.of("id", ID));

    assertThat(body.at("/data/page/content/blocks").isArray()).isTrue();
    assertThat(body.at("/data/page/content/blocks")).isEmpty();
    assertThat(body.at("/extensions/warning").asText()).isEqualTo("CONTENT_UNREADABLE");
  }

  @Test
  void listingPagesReadsNoContent() throws Exception {
    when(pageService.children(ME, null)).thenReturn(List.of(page(ID, Page.ROOT)));

    JsonNode body = post("{ pages { id title } }", Map.of());

    assertThat(body.at("/data/pages/0/id").asText()).isEqualTo(ID);
    verifyNoInteractions(contentRepository);
  }
}
