# Notiq Backend

Backend service for **Notiq**, a Notion-inspired workspace app for creating, organizing, and sharing knowledge.

## 🔗 Related Repository 
👉 Frontend App: https://github.com/kOpHAIvU/notiq-viewer

## What this service does

Sign-in, sign-up, the page tree, page content and image uploads for Notiq, over a **GraphQL API** (`/graphql`).

Accounts:

- `register(fullName, email, password)`: create an email/password account
- `login(email, password)`: email/password sign-in
- `loginWithGoogle(idToken)`: **Google** sign-in; creates the account on first use
- `getCurrentUser`: the user behind the `Authorization: Bearer <token>` header

All three mutations return a JWT and the user.

Pages (all need the bearer token; another user's page looks like a missing one):

- Read: `pages(parentId)`, `page(id)`, `favorites`, `recentPages`, `searchPages`, `trashedPages`
- Write: `createPage`, `updatePage`, `movePage`, `duplicatePage`, `markPageOpened`, `trashPage`, `restorePage`,
  `deletePageForever`
- A daily job deletes pages that have been in Trash for 30 days

The rules and error codes are in [`docs/specs/pages-api.md`](docs/specs/pages-api.md).

Page content (bearer token too):

- `page(id) { content { version blocks updatedAt } }` reads the document; it is loaded only when asked
- `savePageContent(id, expectedVersion, blocks)` stores a new version, and is refused when someone saved a newer one

The rules and error codes are in [`docs/specs/page-content-save.md`](docs/specs/page-content-save.md).

Images (bearer token too):

- `createImageUpload` returns a signed form, and the browser posts the file straight to S3
- `completeImageUpload` checks what arrived; only then can the image be shown
- `assetUrls(ids)` returns links that expire

The rules, error codes, and the bucket settings and role permissions that AWS needs are in
[`docs/specs/image-upload-s3.md`](docs/specs/image-upload-s3.md).

Data is stored in **DynamoDB** (`users`, `pages`, `page_contents` and `assets` tables) and images in a private **S3**
bucket. Requests are rate limited per client IP.

## Tech stack

- **Java**: 17 (built with JDK 21)
- **Framework**: Spring Boot 4 (Maven)
- **API**: GraphQL (`/graphql`)
- **Data**: DynamoDB and S3 (LocalStack locally)

## Run with Docker (recommended)

Start the app and LocalStack:

```bash
docker compose up --build
```

Service endpoints:

- GraphQL: `http://localhost:8080/graphql`
- Health check: `http://localhost:8080/actuator/health`

## Local development

Start dependencies only:

```bash
docker compose up localstack
```

Run Spring Boot locally:

```bash
./mvnw spring-boot:run
```

## Configuration

Main config file: `src/main/resources/application.yml`

Required environment variable:

- `JWT_SECRET`: the key that signs login tokens. Base64 of at least 32 random bytes; generate one with
  `openssl rand -base64 32`. The app refuses to start without it. Use a different value per environment, keep it out
  of git, and know that changing it signs everyone out (old tokens stop verifying).

Optional environment variables:

- `JWT_EXPIRATION`: token lifetime, default `24h` (any Spring duration, e.g. `30m`, `7d`)
- `GOOGLE_CLIENT_ID`: Google OAuth client ID
- `CORS_ALLOWED_ORIGINS`: default `http://localhost:3000`
- `RATE_LIMIT_CAPACITY`: default `120`
- `RATE_LIMIT_REFILL_PER_MINUTE`: default `120`
- `PAGES_TRASH_RETENTION`: how long pages stay in Trash, default `30d`
- `PAGES_TRASH_PURGE_CRON`: when the purge runs, Spring cron in the server's time zone, default `0 30 3 * * *`.
  Uploads that were never completed are cleaned up at the same time
- `CONTENT_MAX_COMPRESSED_BYTES`: the biggest page document after gzip, default `358400` (350 KB). Keep it under
  DynamoDB's 400 KB item limit
- `S3_BUCKET`: the image bucket, default `notiq-assets-local`
- `UPLOAD_MAX_IMAGE_BYTES`: default `10485760` (10 MB)
- `UPLOAD_URL_TTL`: how long an upload form works, default `5m`
- `ASSET_URL_TTL`: how long an image link works, default `1h`
- `AWS_ENDPOINT_URL_DYNAMODB`, `AWS_ENDPOINT_URL_S3`, `S3_PUBLIC_ENDPOINT` (the S3 host the browser uses) and
  `S3_FORCE_PATH_STYLE`: for LocalStack; leave unset in AWS

Start from the example file, which lists every variable with its default and what it does, then fill in
`JWT_SECRET` (and `GOOGLE_CLIENT_ID` for Google sign-in). `docker compose` reads `./.env` (gitignored):

```bash
cp .env.example .env
```

The minimum:

```bash
JWT_SECRET=paste-the-output-of-openssl-rand-base64-32
GOOGLE_CLIENT_ID=your-google-client-id
CORS_ALLOWED_ORIGINS=http://localhost:3000
```

## Useful commands

```bash
./mvnw test                 # unit tests
./mvnw verify               # tests + format check + lint + package (what CI runs)
./mvnw spotless:apply       # format code (google-java-format)
./mvnw checkstyle:check     # lint only
./mvnw -DskipTests package
```

## Code quality

- **Formatting**: [Spotless](https://github.com/diffplug/spotless) with google-java-format (2-space indent).
  Run `./mvnw spotless:apply` before committing; CI fails on unformatted code.
- **Lint**: Checkstyle, rules in `config/checkstyle/checkstyle.xml` (unused/star imports, braces, naming,
  likely bugs). Formatting rules are left to Spotless.
- **Tests**: JUnit 5 + Mockito + AssertJ under `src/test/java`, mirroring the main package layout. Unit tests
  mock repositories, so they need no DynamoDB.
- **Coverage**: JaCoCo report at `target/site/jacoco/index.html` after `./mvnw verify`.
- **Build JDK**: 21 (the code targets Java 17 via `maven.compiler.release`).

## CI

`.github/workflows/ci.yml` runs `./mvnw verify` on every pull request.

## Notes

- LocalStack emulates DynamoDB and S3 for local testing.
- Tables are created by `localstack/init-dynamodb.sh` and the bucket by `localstack/init-s3.sh`. They run when
  LocalStack starts, so run `docker compose up` again after pulling a change to them.
- Default backend port is `8080`.