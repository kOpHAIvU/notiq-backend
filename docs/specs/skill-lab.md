# Spec: Skill Lab, a test bench for Claude skills

| | |
|---|---|
| Status | Draft for review |
| Repo | `skill-lab` (this repository, converted from Notiq; see §12) |
| Design | [`docs/design/skill-lab`](../design/skill-lab/README.md) · live canvas: [Skill Lab linter wireframe](https://claude.ai/artifact/95vfDjYyChq5vAQhtTjAG2) |
| Date | 2026-12-18 |

## 1. Problem

We keep about 30 Claude skills in `.claude/skills` across our repositories. Nothing tells us whether they still work:

- **They rot.** Skills name files, scripts, packages and other skills. The code moves on and the skill does not.
  A first scan of the 27 Notiq skills (§5.6) found links to files that were never in the repo, a skill that still tells
  Claude to theme the app through Mantine (`@mantine/core`) although the viewer dropped it, and references to three
  skills that do not exist.
- **We can't see whether they fire.** Claude picks a skill from its `description`. Whether the right skill fires for a
  real prompt, and whether two skills steal each other's prompts, is invisible until someone notices bad output.
  `write-spec` exists in both repos and again in an installed plugin, with the same description.
- **We can't tell whether they help.** A skill costs context on every turn. Nobody knows if a given skill makes the
  result better than Claude with no skill, or whether last week's edit made it worse.
- **Claude can't check this for itself.** A model reading its own skill cannot tell if a path exists in a repo it has
  not opened, cannot measure its own trigger rate over 30 runs, and cannot grade its own work without bias. These
  checks need a harness outside the model.

## 2. Goals

1. A free, fast **linter** that catches broken references, oversized or vague skills and duplicates, locally and in CI,
   with no model calls.
2. A **trigger test** that measures, for each skill, how often it fires when it should and stays quiet when it should
   not, with every other skill present, and shows which skills get confused with which.
3. A **benchmark** that runs real tasks with and without a skill, grades them with checks that have a true answer
   (build, lint and tests pass, files exist), and keeps the history per skill version and model.
4. **Regression alerts** when a skill change or a model change makes results worse beyond noise.
5. A **blind review** screen so people can judge output quality without knowing which side had the skill.
6. One dashboard for all of it, built with `@vulh/dsys`.

## 3. Non-goals

- **Writing or rewriting skills.** skill-creator already does that (including description optimisation). Skill Lab
  measures; it may suggest a fix but never edits a skill.
- **Replacing `claude plugin eval`.** We read its case format and add what it lacks (§4); we don't fork its runner.
- **Security vetting of third-party skills.** Runs are sandboxed, but a passing suite says nothing about whether a
  skill is safe.
- **Multi-tenant SaaS.** One organisation, a handful of repositories, GitHub sign-in. No billing, no public sign-up.
- **Grading subjective quality with a model as the source of truth.** LLM graders are allowed as a secondary signal;
  pass/fail decisions in P0 come from deterministic checks or from people.

## 4. What exists today, and what Skill Lab adds

Checked on 2026-12-18 against Claude Code 2.1.352, its docs (`code.claude.com/docs/en/plugin-evals`,
`/commands`, `/skills`) and the skill-creator skill's scripts.

| Need | `claude plugin eval` | `/skill-doctor` | skill-creator | Skill Lab |
|---|---|---|---|---|
| Frontmatter validation | – (`claude plugin validate` checks schema only) | – | `quick_validate.py`: name kebab-case ≤ 64, description ≤ 1024, no `<` `>` , allowed keys for upload | Same rules plus Claude Code's own (1,536-char listing cap, unknown keys silently ignored, unparsable YAML silently dropped) |
| Paths, scripts, packages, links the skill mentions still exist | – | – | – | **Yes**, across every repo in a workspace |
| Duplicates and overlapping descriptions | – | – | – | **Yes** |
| Context cost and usage per skill | – | Yes | – | Size and token estimate; usage stays with `/skill-doctor` |
| Trigger rate for one skill | Indirect (`tool_used: Skill` grader) | – | `run_eval.py` / `run_loop.py`: should / should-not queries, 3 runs each | Yes |
| Trigger test with all real skills competing, confusion matrix | – | – | – (installs the one skill under test as a temporary command) | **Yes** |
| With vs without skill | Yes (two arms, Δ) | – | Yes (benchmark, mean ± stddev) | Yes |
| Graders that run a command (build / test exit code) | – ("There are no custom-code graders") | – | Assertions graded by an agent or ad-hoc scripts | **Yes**, `command` check in a container |
| Cost, time, tokens | Cost and duration; tokens not documented | – | Time and tokens | All three, per run |
| History across runs, per skill version and model | – (one results folder per run) | – | – (one workspace per iteration) | **Yes** |
| Regression alerts | Exit code against a fixed threshold | – | – | **Yes**, against a stored baseline, noise-aware |
| Blind review | – | – | Blind comparison by an agent | **Yes**, for people |

Interop: Skill Lab imports `claude plugin eval` case folders (`prompt.md` + `graders/*.md`) and skill-creator trigger
sets (`[{query, should_trigger}]`), so work done with those tools is not lost.

## 5. Module 1: Linter (P0, no model calls)

### 5.1 What it reads

A **workspace** is a set of repositories that are used together (Notiq was two). The linter discovers every
`.claude/skills/<dir>/SKILL.md` in each repo, plus plugin skills when a plugin directory is listed in the config. For
each skill it reads the frontmatter (keeping line numbers), the Markdown body as an AST (links, inline code, code
blocks) and the file tree of the skill folder.

### 5.2 Reference resolution

Every link and inline-code token is classified: path, glob, skill name, npm/Maven package, command (`npm run x`,
`pnpm x`, `./mvnw x`, `make x`, `scripts/*.sh`), URL. Paths are looked up in this order:

1. the skill's own folder;
2. the repo root;
3. another skill's folder when the text names it ("the `unslop` skill's `references/signs.md`",
   "`spring-boot` → `references/testing.md`");
4. the other repos of the workspace (a backend skill may point at a viewer file).

Not found: report it and suggest the closest existing file by name (`src/theme.ts` → `src/constants/theme.ts`).
A path inside a git submodule that is not checked out is reported as **unverifiable** (info), never as missing.
Globs (`*.module.scss`) and placeholders (`<name>`, `{id}`) are skipped.

### 5.3 Rules

Severity: **error** fails CI, **warning** is shown, **info** is shown only in the dashboard and `--verbose`.
Every rule can be turned off or re-levelled per repo.

| Rule | Default | Checks |
|---|---|---|
| `frontmatter/missing` | error | No `---` on line 1, or YAML that does not parse. Claude Code then loads the skill with no fields and says nothing. |
| `frontmatter/unknown-key` | warning | Key not in Claude Code's frontmatter table (ignored silently). With `portable: true`, any key outside the six the Skills API accepts. |
| `frontmatter/name-mismatch` | warning | `name` differs from the folder, so `/<folder>` does not exist. |
| `frontmatter/name-invalid` | error | Not kebab-case, over 64 characters, or a character Claude Code refuses. |
| `description/missing` | error | No description; Claude falls back to the first body line. |
| `description/over-listing-cap` | error | `description` + `when_to_use` over 1,536 characters; the listing truncates it. |
| `description/over-upload-cap` | warning | Over 1,024 characters; claude.ai and the Skills API reject it. |
| `description/too-short` | info | Under 60 characters. |
| `description/no-when` | warning | No "when to use" phrasing (`Use when…`, `Trigger…`, `Dùng khi…`, a list of user phrasings). Heuristic, tunable. |
| `size/too-long` | warning | `SKILL.md` over 500 lines (the docs' limit). |
| `size/over-compaction-budget` | warning | Estimated over 5,000 tokens; after compaction only the first 5,000 are kept. |
| `size/listing-budget` | info | Total description length per repo and per workspace. |
| `refs/broken-link` | error | Relative Markdown link to a file that does not exist. |
| `refs/missing-path` | warning | Path in inline code not found (§5.2). |
| `refs/missing-script` | error | `npm run x` with no `x` in `package.json`, a missing script file, an unknown Make target. |
| `refs/unknown-dependency` | warning | Package named in the skill but absent from `package.json` / `pom.xml`. |
| `refs/missing-skill` | warning | Names a skill that is not in the workspace or a listed plugin. |
| `refs/unverifiable` | info | Target inside a submodule that is not checked out, or outside the workspace. |
| `refs/cross-repo` | info | Resolved only in another repo of the workspace; fine, but worth knowing. |
| `refs/dead-url` | warning | External URL answering 4xx/5xx. Off by default (needs network); on in nightly runs, cached for 24 h. |
| `dup/identical` | warning | Same content hash in more than one place. |
| `dup/near` | info | Body similarity ≥ 0.85 (MinHash), e.g. `commit` in two repos differing only in the repo name. |
| `dup/description-overlap` | warning | Descriptions with TF-IDF cosine ≥ 0.6 that load together; likely to compete. Feeds the trigger test (§6). |
| `dup/name-collision` | warning | Same `name` in two sources that load in the same session. |
| `sync/readme-index` | info | Skill folder missing from `.claude/skills/README.md`, or a README row with no folder. |
| `internal/rule-crashed` | warning | A rule threw; the run continues. |

Token counts are an offline estimate and labelled as such. `--count-tokens` calls Anthropic's token-counting
endpoint for exact numbers (needs an API key).

### 5.4 Configuration and suppressions

`.skill-lab.yml` at each repo root. Suppressions live in git so they are reviewed like any other change, and every one
needs a reason.

```yaml
workspace: notiq            # repos sharing a workspace name are linted together
siblings: [../notiq-viewer] # local checkouts for cross-repo resolution (CI clones them)
plugins: []                 # plugin dirs whose skills load alongside
rules:
  size/too-long: { max_lines: 600 }
  refs/dead-url: off
suppress:
  - rule: refs/broken-link
    skill: write-spec
    reason: intentional       # false-positive | intentional | later
    note: Upstream CONNECTORS.md, kept for parity with the source repo
    expires: 2027-03-01       # optional; the finding comes back after this date
```

### 5.5 Where it runs

- **CLI**: `npx skill-lab lint [paths…] [--format text|json|sarif] [--only-new --base main]`. Target: under 10 s for
  30 skills, no network unless `refs/dead-url` is on. Exit 1 on any unsuppressed error.
- **GitHub Action**: runs the CLI on pull requests, uploads SARIF so findings show as annotations on the diff, and
  reports only findings that are new against the base branch.
- **Worker** (§9): same `lint-core` package, triggered by push, schedule or the dashboard; results go to DynamoDB.

A finding's **fingerprint** is a hash of rule, repo, skill and target (not the line number), so editing another line
does not make an old finding look new.

### 5.6 First scan of the Notiq skills (prototype, 2026-12-18)

27 skills, `notiq-backend@0484a46` and `notiq-viewer@3e73be7`. These are real and become the first test fixtures.

| Finding | Skill(s) | Rule |
|---|---|---|
| `../../CONNECTORS.md` does not exist (the skill itself admits the link points at its source repo) | `write-spec` ×2, `design-critique` | `refs/broken-link` |
| Theming through Mantine: `@mantine/core` not a dependency, `src/theme.ts` missing (real file: `src/constants/theme.ts`) | `frontend-design`, `unslop` | `refs/unknown-dependency`, `refs/missing-path` |
| Skills `event-driven`, `code-quality`, `jpa-patterns` and `references/topology.md` do not exist | `spring-boot` | `refs/missing-skill`, `refs/missing-path` |
| `name:` differs from folder (`vercel-composition-patterns`, `vercel-react-best-practices`) | `composition-patterns`, `react-best-practices` | `frontmatter/name-mismatch` |
| 579, 562, 528 lines | `test-quality`, `security-audit`, `logging-patterns` | `size/too-long` |
| ~8.3k tokens | `unslop` | `size/over-compaction-budget` |
| Description has no "when to use" | `frontend-design` | `description/no-when` |
| Byte-identical in both repos | `write-spec`, `humanizer-vi` | `dup/identical` |
| Differ only in the repo name | `commit`, `commit-push` | `dup/near` |
| `dsys/AGENTS.md` is in an uninitialised submodule | `ui-ux-design` | `refs/unverifiable` |
| `src/constants/authErrors.ts` exists only in the viewer | `conventions` (backend) | `refs/cross-repo` |

No description was over 1,024 characters (longest: `unslop`, 672). All descriptions together: 6,948 characters.

## 6. Module 2: Trigger test (P1)

**Input**: a `triggers.yaml` next to each `SKILL.md` (or imported from a skill-creator trigger set):

```yaml
should_trigger:
  - "Viết spec cho tính năng đăng nhập bằng magic link"
  - "Turn this idea into a PRD with goals and non-goals"
should_not_trigger:
  - "Review the spec in docs/specs/email-verification.md for security holes"   # near miss: security-audit
  - "Write release notes for v1.2"
```

The most useful negatives are near misses: prompts that share words with the skill but belong to another one.
`dup/description-overlap` pairs from the linter are suggested as near-miss sources.

**Run**: for each prompt, `claude -p --output-format stream-json` in a clean checkout of the repo at a fixed commit,
with the repo's real skills and the listed plugins (user-level skills and plugins excluded through an isolated config
directory), `--max-turns` small. The run stops as soon as the first `Skill` tool call (or the first non-skill action)
appears in the stream, which keeps cost low. Each prompt runs N times (default 3); a prompt "triggers" skill S if S was
invoked in at least half of the runs.

**Output**:

- per skill: precision, recall, trigger rate per prompt, flaky prompts (mixed outcomes);
- a **confusion matrix**: rows = expected skill (or "none"), columns = skill actually invoked (or "none");
- per run: model, Claude Code version, skill content hashes, cost, duration.

Each prompt × run is one queue message, so a 27-skill × 10-prompt × 3-run sweep fans out to 810 jobs and can be
retried piece by piece.

## 7. Module 3: Benchmark (P1 build, P2 blind review)

### 7.1 Test case

```yaml
# bench/cases/add-graphql-error-code/case.yaml
name: add-graphql-error-code
skill: conventions                 # the skill under test
repo: { url: github.com/kOpHAIvU/notiq-backend, ref: 0484a46 }   # sample repo pinned to a commit
setup: ["./mvnw -q -DskipTests compile"]
prompt: |
  Add an AuthErrorCode for "account locked" (code 108) and throw it from login after 5 failed attempts.
checks:
  - { type: command, run: "./mvnw -q verify", expect_exit: 0, name: build, lint and tests pass }
  - { type: file_exists, path: "src/main/java/**/AuthErrorCode.java" }
  - { type: regex, target: diff, pattern: "ACCOUNT_LOCKED\\(108" }
  - { type: llm, criteria: "Follows conventions: error thrown from the service, not the resolver", weight: 0.5 }
runs: 5
timeout_seconds: 900
```

`claude plugin eval` case folders import as cases with their graders mapped one to one; `command` is the check type
Skill Lab adds.

### 7.2 Arms and runs

- **with**: the repo's skills as they are;
- **without**: the same checkout with the skill under test removed (all other skills stay, so we measure this skill's
  contribution, not the whole set's);
- optional **version A vs B**: two content hashes of the same skill.

Each arm runs `runs` times in a fresh container (repo at the pinned commit, network limited to package registries and
the Anthropic API, CPU/memory/time limits). One message per case × arm × run.

### 7.3 What is recorded

Per run: every check's result, pass (= all weighted checks pass), input/output/cache tokens, turns, wall time, cost
(list price), the transcript and the final diff. Keyed by **skill content hash × model × Claude Code version × case
version**, so history survives renames and shows exactly what changed.

Per case and arm: pass rate with a 95 % interval, mean and spread of tokens, time and cost, and the with − without
delta.

### 7.4 Regression alerts

A **baseline** is the last accepted result on the default branch for the same case and model. A new result is a
regression when the pass-rate drop is significant (Fisher's exact test, p < 0.1, and at least 15 points), or cost or
time rises more than 30 % at equal pass rate. Alerts go to the run page, a GitHub commit status on the commit that
changed the skill, and an optional Slack webhook. A model upgrade gets its own baseline so it is never mistaken for a
skill regression.

### 7.5 Blind review (P2)

A reviewer gets pairs of outputs (diff + final message) for the same case, labelled A and B. Which arm or version is
which is hidden and the order is shuffled per pair. They pick A, B or tie and may add a reason. After submitting they
can reveal the labels. The dashboard shows win rate per skill and agreement between reviewers. Reviews never change
pass/fail; they answer "is it better", which checks can't.

## 8. Dashboard

Next.js 16, React 19, `@vulh/dsys` components and tokens, English and Vietnamese, GitHub sign-in limited to the org.

| Screen | Content | Phase |
|---|---|---|
| Lint overview | Run summary, counts by severity, new vs fixed since the last run, filterable findings table, recent runs | P0 (drawn) |
| Skill detail | Findings with source excerpt, description length vs caps, size, history by content hash, "Suppress…" that produces the YAML to commit | P0 (drawn) |
| Duplicates | Identical / near / overlapping groups, side-by-side diff, suggested action (shared plugin or mark intentional) | P0 |
| Rules | Rule catalogue, effective severity per repo, current `.skill-lab.yml` | P0 |
| Triggers | Confusion matrix, per-skill precision / recall, flaky prompts, prompt editor that exports `triggers.yaml` | P1 |
| Benchmarks | Cases, with/without results, trend per case across skill versions and models, regression banner | P1 |
| Run detail | Per-run transcript, diff, check output, cost | P1 |
| Blind review | Queue of pairs, A/B/tie, reveal | P2 |

## 9. Architecture

```
GitHub webhook ─┐
Schedule ───────┼─► API (Next.js route) ─► DynamoDB: run = queued
"Run" button ───┘          │
                           └─► RabbitMQ  skilllab (topic)
                                 ├─ lint.run     ─► worker: clone @sha ─► lint-core          ─┐
                                 ├─ trigger.run  ─► worker: claude -p, stop at first Skill   ─┼─► DynamoDB ─► dashboard
                                 └─ bench.run    ─► worker: container, agent, checks         ─┘
                                 each queue: retry (10 s, 1 min, 5 min) ─► DLQ after 3 attempts
CLI / GitHub Action ─► lint-core directly (no queue, no database)
```

**Monorepo (TypeScript, pnpm)**: `packages/lint-core` (pure, no I/O beyond reading files), `packages/schema`
(zod types for findings, messages, results), `packages/runner` (`claude -p` and container control), `apps/cli`,
`apps/worker` (Node 22), `apps/dashboard`.

**Message** (JSON, persistent, `messageId = jobId`):

```json
{
  "jobId": "01JF…",
  "type": "lint.requested",          // | trigger.requested | bench.requested
  "version": 1,
  "runId": "01JF…",
  "workspace": "notiq",
  "repos": [{ "owner": "kOpHAIvU", "name": "notiq-backend", "sha": "0484a46" }],
  "params": {},                      // prompt id + run index, or case + arm + run index
  "requestedAt": "2026-12-18T05:00:00Z"
}
```

**Retry policy**: only infrastructure failures retry (clone or registry timeout, API 429/529, container killed).
An agent that fails its checks is a result, not an error, and is never retried. Workers are idempotent on `jobId`.
A run finishes when its job counter (atomic update in DynamoDB) reaches the total.

**DynamoDB tables**

| Table | Key | Holds |
|---|---|---|
| `runs` | `runId`; GSI `workspace` + `createdAt` | type, trigger, repos@sha, status, totals, cost |
| `jobs` | `runId` + `jobId` | status, attempts, error |
| `findings` | `runId` + `fingerprint` | rule, severity, skill, location, message, suppressed |
| `skill_snapshots` | `repo#skillPath` + `contentHash` | lines, tokens, description length, first and last seen |
| `trigger_results` | `runId` + `promptId#runIndex` | expected, invoked, model, cost |
| `bench_results` | `caseId#arm` + `runId#runIndex` | checks, tokens, time, cost, transcript and diff pointers (S3) |
| `baselines` | `caseId#model` | accepted run, pass rate, cost |
| `reviews` | `pairId` + `reviewer` | choice, reason |

Transcripts and diffs are large and go to S3; DynamoDB stores the key.

**Secrets and safety**: the Anthropic API key exists only in workers. Repos are cloned with a GitHub App token
scoped to the listed repositories. Benchmark agents run with `Bash` inside a container with no host mounts and a
network allowlist. Every run has a cost ceiling (`max_cost_usd`) and the workspace a monthly budget; a run that would
exceed it stops and reports partial results.

## 10. Phases

| Phase | Ships | Exit criteria |
|---|---|---|
| **P0a** | `lint-core` + CLI, all rules except `refs/dead-url`, fixtures from §5.6 | Every finding in §5.6 reproduced by a test; < 10 s on the fixtures |
| **P0b** | GitHub Action with SARIF and `--only-new` | Annotations on a test PR |
| **P0c** | RabbitMQ + worker + DynamoDB for lint, dashboard: overview, skill detail, duplicates, rules | A push produces a run visible in the dashboard; a failed clone retries and lands in the DLQ after 3 tries |
| **P1a** | Trigger test, `triggers.yaml`, confusion matrix screen | Matrix for all workspace skills; repeat run within ±10 points per skill |
| **P1b** | Benchmark runner, `command` checks, history, regression alerts | 3 real cases with with/without results; a deliberately broken skill raises an alert |
| **P2** | Blind review, Slack alerts, `refs/dead-url`, import of plugin-eval suites | Two reviewers complete 20 pairs |

## 11. Success metrics

| Metric | Target |
|---|---|
| Lint time for 30 skills (CLI) | < 10 s |
| Findings later suppressed as `false-positive` | < 10 % |
| Errors open in our repos 2 weeks after P0b | 0 (fixed or suppressed with reason) |
| Trigger-test repeatability (same commit, same model) | per-skill recall within ±10 points |
| Benchmark: skills with a measured with/without delta | every skill that has at least one case |
| Regressions caught before merge (P1b on) | all that a later run confirms |

## 12. Converting Notiq into Skill Lab

Notiq (the auth backend and the PDF viewer) is cancelled. One Notiq repo is renamed `skill-lab` on GitHub (old URLs
keep redirecting) and becomes this monorepo; the other is archived.

1. Tag the current default branch `notiq-final` before deleting anything, so the Notiq code stays reachable.
2. Copy both repos' `.claude/skills` at the pinned commits into `fixtures/notiq/{backend,viewer}/` with a
   `SOURCE.md` naming repo and commit. They are the linter's first fixtures (§5.6).
3. Keep the archived repo, and the `notiq-final` tag, as **benchmark sample repos**: they have a real build, lint and
   test (`./mvnw verify`, `npm run lint`, `npm test`, `npm run typecheck`).
4. Remove the Notiq application code from the default branch; add the monorepo skeleton (§9).
5. Keep the skills that still fit a TypeScript / Next.js repo (`commit`, `commit-push`, `write-spec`, `humanizer-vi`,
   the React and UI skills); drop the Java ones from `.claude/skills` (they live on in the fixtures).
6. Close or supersede open Notiq work, including the email-verification spec (PR #2).

## 13. Open questions

| Question | Owner | Blocking? |
|---|---|---|
| Which repo is renamed to `skill-lab` (`notiq-backend` or `notiq-viewer`), and which is archived? | Product owner | Yes, before §12 |
| Where do workers run (one VM with Docker, ECS, other)? Benchmarks need Docker. | Engineering | Yes, before P0c |
| RabbitMQ self-hosted or managed? DynamoDB in which AWS account and region? | Engineering | Yes, before P0c |
| Headless runs use an Anthropic API key (not a personal subscription). Who owns the key and the monthly budget? | Product owner | Yes, before P1a |
| GitHub App or fine-grained token for cloning and commit statuses? | Engineering | No |
| Default runs per prompt (3) and per benchmark arm (5): enough, given cost? | Product | No |
| Should `description/no-when` also accept Vietnamese phrasings beyond "Dùng khi"? | Product | No |
