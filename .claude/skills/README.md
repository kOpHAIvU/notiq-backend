# Claude Code skills for notiq-backend

Claude Code loads these automatically when working in this repo; each can also be invoked as `/<name>`.
**`conventions` is the project's own rulebook and wins over the generic Java skills** wherever they disagree
(they assume JPA, REST, Java 21 and no Lombok; this service is an auth-only GraphQL + DynamoDB API on Java 17 with Lombok).

| Skill | What it's for | Source |
|---|---|---|
| `conventions` | Architecture, packages, GraphQL errors, DynamoDB, Java 17 / Lombok, test rules | Written for this repo |
| `lint-and-format` | Spotless, Checkstyle, `./mvnw verify` | Written for this repo |
| `commit`, `commit-push` | `Type: Subject` commits, branch + push flow | Adapted from DI-PDF-Remaster |
| `spring-boot` | Spring Boot 4 reference (starters, Jackson 3, Security 7, Actuator, config) | [piomin/claude-ai-spring-boot](https://github.com/piomin/claude-ai-spring-boot) @ 259af58 (Apache-2.0) |
| `testing-patterns` | JUnit 5, Mockito, slice and integration tests in Spring Boot | piomin/claude-ai-spring-boot @ 259af58 (Apache-2.0) |
| `test-quality` | Writing good JUnit 5 + AssertJ unit tests | [decebals/claude-code-java](https://github.com/decebals/claude-code-java) @ 0490434 (MIT) |
| `java-code-review` | Review checklist: null safety, exceptions, concurrency, performance | decebals/claude-code-java @ 0490434 (MIT) |
| `security-audit` | OWASP-style security review for Java/Spring | decebals/claude-code-java @ 0490434 (MIT) |
| `concurrency-review` | Thread safety (rate limiter, shared state) | decebals/claude-code-java @ 0490434 (MIT) |
| `logging-patterns` | SLF4J, structured logs, MDC | decebals/claude-code-java @ 0490434 (MIT) |
| `maven-dependency-audit` | Outdated / vulnerable / conflicting Maven dependencies | decebals/claude-code-java @ 0490434 (MIT) |
| `write-spec` | Feature spec / PRD from an idea | DI-PDF-Remaster |
| `humanizer-vi` | Make Vietnamese text read naturally (emails, release notes, docs) | [longhang2004/vietnamese-humanizer](https://github.com/longhang2004/vietnamese-humanizer) @ 1e01e71 (MIT) |

Vendored skills keep their upstream text and LICENSE, with a "Notiq notes" section added at the end. To update one,
copy the new upstream folder over it, keep that section, and update the commit in this table.
