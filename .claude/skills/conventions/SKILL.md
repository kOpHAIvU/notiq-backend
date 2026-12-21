---
name: conventions
description: notiq-backend project conventions (Spring Boot 4 + Java 17 + GraphQL + DynamoDB + Lombok). Use whenever writing, changing or reviewing Java code, the GraphQL schema, config or tests in this repo. These rules override any generic advice in the spring-boot, testing-patterns, test-quality or other Java skills.
---

# notiq-backend conventions

This replaces the upstream `conventions` skill from piomin/claude-ai-spring-boot, which the vendored `spring-boot`
and `testing-patterns` skills refer to. Its generic rules (no Lombok, JPA + Flyway, REST + Problem Details,
Java 21) do **not** fit this codebase. When a generic skill disagrees with this file, this file wins.

## Architecture

```
style: layered
api: graphql
storage: dynamodb
```

Recorded decision: **layered**, one Spring Boot service, no CQRS or Event Sourcing. Don't ask the architecture
dialog from the generic `conventions` skill; it is already decided.

The service is scoped to **authentication** (email/password sign-up and sign-in, Google sign-in,
`getCurrentUser`), **pages** (tree, favorites, trash, title search; `docs/specs/pages-api.md`), **page
content** (`docs/specs/page-content-save.md`) and **image
uploads** (`docs/specs/image-upload-s3.md`). Sharing, permissions, billing, Kafka and Redis were removed on purpose; don't reintroduce them unless the user asks.

Package layout under `com.pdfdesk.service`, one folder per feature:

```
<feature>/
  graphql/     @Controller with @QueryMapping / @MutationMapping / @SchemaMapping  (the "resolver")
  controller/  same thing for older code (users/UserController) - new code goes in graphql/
  service/     business rules, @Service
  repository/  DynamoDB access, @Repository
  model/       DynamoDB beans (@DynamoDbBean) and enums
  dto/         GraphQL payloads that are not stored (records)
  exception/   feature exceptions
```

Features today: `auth/` (login, register, Google), `users/` (model, repository, `getCurrentUser`), `google/`
(ID token check), `pages/` (page tree, trash purge job), `content/` (the page document: `Page.content`, `savePageContent`, `DocumentValidator`), `assets/` (image uploads to S3;
only `storage/ImageStorage` talks to S3). Shared code: `config/` (Spring config, exception handler, filters), `security/` (JWT, current
user, rate limit). Error codes for auth live in `com.pdfdesk.constants.AuthErrorCode`; newer features keep theirs
in `exception/` (`PageErrorCode`, `UploadErrorCode`, `ContentErrorCode`).

Flow: resolver → service → repository. Resolvers get the user with `CurrentUserProvider` and call one service.
No business rules in resolvers, no DynamoDB calls outside repositories.

## Java and Lombok

- Target **Java 17** (`java.version` in `pom.xml`, Dockerfile is Temurin 17). Records, text blocks, `var`,
  `instanceof` patterns and sealed types are fine. **Not** available: pattern matching in `switch`, record
  patterns, virtual threads, `SequencedCollection`. The build runs on JDK 21 but compiles with `--release 17`,
  so using them fails the build.
- **Lombok is used** and allowed: `@RequiredArgsConstructor` for constructor injection, `@Data` on DynamoDB beans,
  `@Getter` on exceptions, `@Slf4j` for logging. Constructor injection only, no field `@Autowired`.
- DTOs and GraphQL payloads that are not stored: Java `record`s.

## API: GraphQL, not REST

- Schema: `src/main/resources/graphql/*.graphqls`. Change the schema and the resolver in the same commit; method
  names match field names.
- Errors: throw `AuthException(AuthErrorCode)`, `PageException(PageErrorCode)` or `IllegalArgumentException`. `GlobalGraphQLExceptionHandler`
  turns them into GraphQL errors with `extensions.code` (the numeric auth code, or `BAD_REQUEST`). If you add a new
  exception type, map it there too. Anything else becomes `INTERNAL_ERROR` with no
  message, so never rely on a raw exception message reaching the client. Not Problem Details (that's REST).
- New auth error → add it to `AuthErrorCode` with the next number, and map it in notiq-viewer
  (`src/constants/authErrors.ts`) to a translated message.

## Storage: DynamoDB, not JPA

- AWS SDK v2 **enhanced client** (`DynamoDbEnhancedClient`, `TableSchema.fromBean`). No JPA, Hibernate, Flyway or
  `ddl-auto`; ignore the generic skills' entity/Flyway advice and the `jpa-patterns` references.
- A model is a mutable `@Data @DynamoDbBean` class with the key annotations on the getters.
- Tables and GSIs are created by `localstack/init-dynamodb.sh` locally (`users`, `pages`, `page_contents`). A new table or index → add it there in the
  same change, and query GSIs through `table.index("<name>")` in the repository.
- IDs are `UUID.randomUUID().toString()`; timestamps are ISO-8601 strings (`Instant.now().toString()`).

## Other infrastructure

- **Auth**: JWT bearer tokens (`JwtService`), Google ID token check (`GoogleService`), BCrypt passwords.
- **Rate limit**: `RateLimitingFilter`, per client IP, configured by `security.rate-limit.*`.
- Config in `application.yml` with `${ENV_VAR:default}` placeholders; document every new variable in the README.
  Never commit a real secret in `application.yml` or code, and give secrets no default: `JWT_SECRET` has none on
  purpose, and `JwtService` refuses to start without a Base64 key of at least 32 bytes.

## Tests

- JUnit 5 + Mockito + AssertJ (all on the classpath through `spring-boot-starter-security-test`).
- Unit tests by default: construct the class, mock its repositories/clients with `@Mock`. They must not need
  DynamoDB or the network to run, because CI has neither.
- Test class mirrors the main package: `service/auth/service/AuthServiceTest.java`. Method names describe behavior
  (`loginFailsForAWrongPassword`).
- Integration tests (`@SpringBootTest`, Testcontainers/LocalStack) only when asked; they need Docker.

## Before finishing

Run `./mvnw verify` (tests, Spotless, Checkstyle, package). See the `lint-and-format` skill.
