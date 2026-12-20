# CLAUDE.md

Guidance for Claude Code in **notiq-backend**, the auth API for Notiq (a Notion-like workspace). The front end is
[notiq-viewer](https://github.com/kOpHAIvU/notiq-viewer); changes to the GraphQL contract or auth error codes
usually need a matching change there.

## What it is

- Spring Boot 4, **Java 17** (built on JDK 21 with `--release 17`), Maven wrapper, Lombok
- **GraphQL** at `/graphql` (not REST); schema in `src/main/resources/graphql/*.graphqls`
- **DynamoDB** through the AWS SDK v2 enhanced client (not JPA); LocalStack locally
- Scope is **authentication only**: `register`, `login`, `loginWithGoogle`, `getCurrentUser`, JWT + per-IP rate
  limit. Don't add documents, sharing, Kafka, Redis, etc. unless asked.

## Commands

```bash
./mvnw verify             # what CI runs: tests + Spotless check + Checkstyle + package
./mvnw test               # unit tests only
./mvnw spotless:apply     # format (google-java-format)
./mvnw checkstyle:check   # lint only
docker compose up --build # app + LocalStack (needs .env from .env.example, JWT_SECRET set)
```

Run `./mvnw spotless:apply` and then `./mvnw verify` before finishing any Java change.

## Layout

```
src/main/java/com/pdfdesk/
  constants/AuthErrorCode.java   numeric auth error codes (mirrored in notiq-viewer)
  service/
    auth/      graphql/ (resolver) · service/ · dto/ (records) · exception/
    users/     model/ (@DynamoDbBean) · repository/ · controller/ (getCurrentUser, older style)
    google/    Google ID token check
    security/  JwtService, CurrentUserProvider, RateLimitingFilter
    config/    Spring config, GraphQL exception handler, filters
src/main/resources/   application.yml, graphql/*.graphqls
localstack/init-dynamodb.sh     creates tables + GSIs locally
docs/specs, docs/design         feature specs and designs
```

Packages are `com.pdfdesk.*` (the project's old name); keep them as they are.

## Rules that matter most

The full rulebook is the **`conventions` skill** (`.claude/skills/conventions`); it overrides the generic Java
skills (`spring-boot`, `testing-patterns`, …), which assume JPA, REST, Java 21 and no Lombok.

- Flow is resolver → service → repository. No business logic in resolvers, no DynamoDB calls outside repositories.
- Java 17 only: no `switch` pattern matching, record patterns or virtual threads (the build fails).
- Constructor injection via `@RequiredArgsConstructor`; records for DTOs; `@Data @DynamoDbBean` for models.
- Errors: throw `AuthException(AuthErrorCode)` or `IllegalArgumentException`; `GlobalGraphQLExceptionHandler`
  maps them to `extensions.code`. A new error code goes in `AuthErrorCode` **and** notiq-viewer's
  `src/constants/authErrors.ts`.
- Schema and resolver change in the same commit.
- New table or GSI → add it to `localstack/init-dynamodb.sh` in the same change.
- New env var → `application.yml` as `${VAR:default}`, plus `README.md` and `.env.example`. Secrets get no
  default and are never committed.
- Tests: JUnit 5 + Mockito + AssertJ unit tests mirroring the main package; no DynamoDB or network needed.
  Integration tests only when asked.

## Workflow

- Commits use `Type: Subject` (e.g. `Feat: Let users change their display name`); see the `commit` skill. No
  conventional-commit lowercase, no emoji.
- Lint/format questions: `lint-and-format` skill. Feature specs go in `docs/specs/` (`write-spec` skill).
- Skills index: `.claude/skills/README.md`.
