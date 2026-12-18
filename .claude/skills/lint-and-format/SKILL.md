---
name: lint-and-format
description: Spotless (google-java-format) + Checkstyle + Maven verify workflow for notiq-backend. Use when formatting Java, fixing Checkstyle or Spotless failures, or when the user asks about code style or why CI failed.
---

# Lint and format

| Task | Command |
|---|---|
| Everything CI checks | `./mvnw verify` (tests, `spotless:check`, `checkstyle:check`, JaCoCo, package) |
| Format code | `./mvnw spotless:apply` |
| Check format only | `./mvnw spotless:check` |
| Lint only | `./mvnw checkstyle:check` |
| Tests only | `./mvnw test` (one class: `./mvnw test -Dtest=AuthServiceTest`) |

CI (`.github/workflows/ci.yml`) runs `./mvnw -B verify` on JDK 21.

## Formatting (Spotless)

google-java-format, Google style: 2-space indent, 4-space continuation, 100-column lines, imports in one ASCII-sorted
block with static imports first, no unused imports, file ends with a newline. Don't hand-format: run
`./mvnw spotless:apply` and commit the result.

`google-java-format` is pinned to 1.35.0 in `pom.xml` because 1.36+ needs a newer JDK than 21 to run. Bump it only
together with the CI JDK.

## Lint (Checkstyle)

Rules in `config/checkstyle/checkstyle.xml`; any violation fails the build. The ones you will hit:

- **NeedBraces**: every `if`/`for`/`while` body in braces, even one line.
- **AvoidStarImport / UnusedImports**: explicit imports only.
- **ConstantName / MemberName**: `static final` constants are `UPPER_SNAKE`; instance fields are `camelCase`
  (a non-static `final String SECRET` fails).
- **EmptyCatchBlock**: log or handle; name the variable `ignored` only when ignoring is really correct.
- **IllegalCatch**: never catch `Throwable` or `Error`.
- **MissingSwitchDefault, FallThrough, EqualsHashCode, StringLiteralEquality**.

Suppress one line only with a reason: `// CHECKSTYLE.SUPPRESS: RuleName - why`. Don't weaken the config to pass.

## Before finishing code changes

1. `./mvnw spotless:apply`
2. `./mvnw verify`, and fix what it reports. Don't skip tests (`-DskipTests`) to get a green build.
