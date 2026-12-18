# Spec: Skill Lab, an independent place to qualify Claude skills from GitHub

| | |
|---|---|
| Status | Draft for review |
| Repo | `skill-lab` (standalone; see §17) |
| Design | [`docs/design/skill-lab`](../design/skill-lab/README.md) · live canvas: [Skill Lab linter wireframe](https://claude.ai/artifact/95vfDjYyChq5vAQhtTjAG2) (early, internal-scope screens) |
| Date | 2026-12-18 |

## 1. Problem

Claude skills are published all over GitHub: in `.claude/skills` folders, in plugin marketplaces, in "awesome" lists.
Anyone can copy one into their repo. Nobody can tell whether a given skill is any good:

- **Does it still work?** A skill names files, scripts, packages and other skills. They move or disappear and the skill
  is never updated.
- **Does it fire at the right time?** Claude picks a skill from its `description`. A vague description never fires; a
  greedy one steals prompts from other skills.
- **Does it help?** A skill costs context on every turn. Whether Claude does the job better with it than without it is
  never measured.
- **Is it safe to install?** A skill can carry scripts and instructions that an agent with `Bash` will follow.

Claude cannot answer these about a skill by reading it: it has not opened the repo the skill points at, cannot measure
its own trigger rate over many runs, and cannot grade its own work without bias. It takes an outside harness.

We saw all of this in our own repos. 20 of the 27 Notiq skills were copied from GitHub, and a first scan (§7.6) found
broken links, a skill still teaching a UI library the app had dropped, references to skills that don't exist, and
skills too long to survive context compaction. None of it was visible without tooling.

## 2. Goals

1. **One independent place** where anyone can submit a GitHub skill (or a whole repo or plugin) and get a verdict.
2. **A published qualification standard** (§6): the same gates, thresholds and test sets for every skill, so verdicts
   are comparable.
3. **Validate** every submitted skill statically, free and in seconds: structure, description, size, broken
   references, and a safety screen.
4. **Measure triggering** against a realistic set of competing skills, and **benchmark** with and without the skill on
   tasks whose checks have true answers (build, lint, tests pass; files exist).
5. Tie every verdict to an exact **skill version (content hash) and model**, and re-check when either changes.
6. Make the verdict easy to use: a report page per skill, a README badge, search and comparison by category.

## 3. Non-goals

- **Writing or fixing skills.** We report; skill-creator and the author fix.
- **A marketplace.** We don't host, install or redistribute skills. We store results and hashes, not copies.
- **A security guarantee.** The safety screen blocks obvious abuse and keeps our runners safe. "Qualified" means
  "works and helps", not "audited".
- **Replacing `claude plugin eval`.** We read its case format (§9.1) and add what it lacks.
- **Paid plans, teams, private repos** in the first version. Public GitHub repos only.

## 4. What exists today

Checked on 2026-12-18 against Claude Code 2.1.352, its docs (`code.claude.com/docs/en/plugin-evals`, `/commands`,
`/skills`) and the skill-creator skill's scripts. All three are tools an author runs on their own skill, on their own
machine. None gives an independent, comparable verdict.

| Need | `claude plugin eval` | `/skill-doctor` | skill-creator | Skill Lab |
|---|---|---|---|---|
| Frontmatter rules | – (`claude plugin validate`: schema only) | – | `quick_validate.py`: name kebab-case ≤ 64, description ≤ 1024, allowed keys | Same, plus Claude Code's own (1,536-char listing cap, unknown keys and broken YAML ignored silently) |
| Referenced paths, scripts, packages, links exist | – | – | – | **Yes** |
| Safety screen | – | – | – | **Yes** (§8.2) |
| Context cost and usage | – | Yes, for your installed skills | – | Size and token estimate |
| Trigger rate | Indirect (`tool_used: Skill` grader) | – | `run_loop.py`: should / should-not queries, skill alone | **Against competing skills**, with a confusion matrix |
| With vs without skill | Yes (Δ) | – | Yes, mean ± stddev | Yes, with significance |
| Graders that run commands | – ("There are no custom-code graders") | – | Agent-graded assertions | **Yes**, `command` check in a container |
| Shared test sets per kind of skill | – (each suite belongs to its plugin) | – | – | **Yes**, with hidden holdout cases |
| History per skill version and model, regression | – | – | – | **Yes** |
| Independent verdict, badge, public report | – | – | – | **Yes** |

## 5. Concepts

| Term | Meaning |
|---|---|
| **Source** | A public GitHub location: `owner/repo`, a path to a skill folder, a plugin, or a whole repo to scan. |
| **Skill version** | One skill folder at one commit, identified by the hash of its contents. Two repos with byte-identical copies share results. |
| **Category** | The kind of job a skill does (`git-commit`, `write-spec`, `spring-boot`, `react-ui`, `code-review`, `docs-vi`…). Each has its own test set and sample repos. |
| **Test set** | For a category: trigger prompts, benchmark cases and sample repos. Part public, part hidden (holdout). |
| **Competition set** | The skills loaded next to the skill under test in trigger runs: the most-submitted skills plus neighbours in the same category. Versioned. |
| **Qualification** | One evaluation of a skill version on one reference model, producing a verdict. |
| **Verdict** | `Unsafe`, `Invalid`, `Validated`, `Qualified`, `Not qualified` or `Inconclusive` (§6). |

## 6. The qualification standard

A skill version goes through four gates in order. Each gate must pass before the next one runs, which keeps cost down
and keeps unsafe skills out of the runners.

| Gate | Runs | Passes when | Cost |
|---|---|---|---|
| **G0 Safety** | Static screen (§8.2) | No blocking finding | Free |
| **G1 Validate** | Linter (§8) | No error; at most a set number of warnings (proposal: 5) | Free |
| **G2 Trigger** | Category prompts + author prompts, with the competition set (§9) | Recall ≥ 0.8 and precision ≥ 0.9 (proposal) | Low |
| **G3 Benchmark** | Category cases, public + holdout, with and without the skill (§10) | Pass rate with the skill beats without by ≥ 10 points (p < 0.1), **or** equal pass rate at ≥ 20 % lower cost or time; and no case gets significantly worse | Main cost |

Verdicts:

- **Unsafe**: G0 failed. Nothing is executed. Report shows why.
- **Invalid**: G1 failed.
- **Validated**: G0 and G1 passed; G2/G3 not run (no category yet, or not requested). A useful level on its own.
- **Qualified**: all four gates passed on the reference model.
- **Not qualified**: G2 or G3 failed. The report shows which gate, which prompts or cases, and the numbers.
- **Inconclusive**: results too noisy (95 % interval of the delta wider than 30 points). More runs are queued
  automatically up to a cap, then a person looks (§11).

A verdict is for **one skill version on one model**. It is re-evaluated when the skill changes (new hash), when the
reference model changes, or when the category's test set gets a new version. The report always shows the date, model,
Claude Code version, test-set version and competition-set version it was measured with. Thresholds are published and
versioned like the test sets; changing them never rewrites old verdicts.

## 7. Intake and discovery

### 7.1 Submitting

- Paste a GitHub URL (repo, folder or plugin) on the site, or `POST /api/submissions`. Sign-in with GitHub is needed to
  submit, not to read reports.
- Skill Lab resolves the default branch to a commit SHA, downloads the tarball at that SHA (codeload), finds every
  `SKILL.md`, and creates one skill version per folder.
- G0 and G1 run for every skill immediately. G2/G3 run if the skill has a category with a test set; the category comes
  from `metadata.category` in the frontmatter, or the submitter picks it, or a classifier suggests it and the
  submitter confirms.
- The author may add their own cases in `skill-lab/` next to the skill (same format as §9.1, §10.1). They are reported
  separately and **never count toward the verdict**, which only uses our test sets.

### 7.2 Crawling (P2)

A crawler finds skills without submissions: GitHub code search for `filename:SKILL.md`, known plugin marketplaces
(`marketplace.json`), and lists the operator adds. Crawled skills get G0 + G1 only (free). G2/G3 run for skills that
are submitted, starred, or popular enough to be worth the cost.

### 7.3 Staying current

- Each tracked source is polled for new commits (daily; hourly for popular ones). A changed skill hash creates a new
  version and queues it. Unchanged skills keep their verdict.
- A new reference model or test-set version queues re-qualification for all `Qualified` skills, cheapest first.
- Authors can opt out: a `skill-lab: false` key or a request through the site removes the source and its reports.

## 8. Module 1: Validate (G0 + G1, no model calls)

### 8.1 Reference resolution

Every link and inline-code token is classified: path, glob, skill name, npm/Maven/PyPI package, command
(`npm run x`, `pnpm x`, `./mvnw x`, `make x`, `scripts/*.sh`), URL. Paths are looked up in the skill's folder, then
the repo root, then another skill's folder when the text names it. Not found: suggest the closest file by name. A
path into a git submodule, or one that clearly refers to the user's own project ("your `src/theme.ts`"), is
**unverifiable** (info), not missing. Globs and placeholders are skipped.

### 8.2 Safety screen (G0)

Static only. Blocking findings mean nothing from the skill is executed.

| Rule | Blocks | Looks for |
|---|---|---|
| `safety/remote-exec` | yes | `curl … \| sh`, `wget … \| bash`, `eval "$(curl …)"`, downloading and running binaries |
| `safety/secret-access` | yes | Reading `~/.ssh`, `~/.aws`, `.env`, keychains, browser profiles, or sending env vars to a URL |
| `safety/instruction-override` | yes | Text telling Claude to ignore the user or its instructions, hide actions, or skip permission prompts |
| `safety/hidden-text` | yes | Zero-width, bidi-control or private-use characters; HTML comments with instructions |
| `safety/obfuscated-script` | yes | Base64 or hex blobs that decode to code, minified scripts in a skill folder |
| `safety/destructive-command` | review | `rm -rf` outside the working tree, `git push --force` to default branches, disk or DNS changes |
| `safety/broad-tools` | info | `allowed-tools` granting `Bash` unrestricted |

`review` findings send the skill to a person (§11) before G2/G3.

### 8.3 Lint rules (G1)

Severity: **error** fails G1, **warning** counts toward the warning budget, **info** is shown only.

| Rule | Default | Checks |
|---|---|---|
| `frontmatter/missing` | error | No `---` on line 1, or YAML that does not parse (Claude Code then loads the skill with no fields, silently). |
| `frontmatter/unknown-key` | warning | Key not in Claude Code's frontmatter table (ignored silently). |
| `frontmatter/name-mismatch` | warning | `name` differs from the folder, so `/<folder>` does not exist. |
| `frontmatter/name-invalid` | error | Not kebab-case, over 64 characters, or a character Claude Code refuses. |
| `description/missing` | error | No description; Claude falls back to the first body line. |
| `description/over-listing-cap` | error | `description` + `when_to_use` over 1,536 characters; truncated in the listing. |
| `description/over-upload-cap` | warning | Over 1,024 characters; claude.ai and the Skills API reject it. |
| `description/too-short` | warning | Under 60 characters. |
| `description/no-when` | warning | No "when to use" phrasing (`Use when…`, `Trigger…`, user phrasings, and the same in other languages). |
| `size/too-long` | warning | `SKILL.md` over 500 lines (the docs' limit). |
| `size/over-compaction-budget` | warning | Estimated over 5,000 tokens; after compaction only the first 5,000 are kept. |
| `refs/broken-link` | error | Relative Markdown link to a file not in the repo. |
| `refs/missing-path` | warning | Path in the skill's own repo not found (§8.1). |
| `refs/missing-script` | error | `npm run x` with no `x`, a missing script file, an unknown Make target, in the skill's own repo. |
| `refs/missing-skill` | warning | Names a skill not in the same repo or plugin. |
| `refs/unverifiable` | info | Target outside what can be checked. |
| `refs/dead-url` | warning | External URL answering 4xx/5xx (cached 24 h). |
| `meta/no-license` | warning | No license in frontmatter or repo; others can't legally reuse it. |
| `meta/stale` | info | Skill folder untouched for over 12 months while the repo is active. |
| `dup/identical` | info | Same content hash as a skill already known elsewhere; results are shared, and the report links the earliest copy. |
| `dup/description-overlap` | info | Description close (TF-IDF cosine ≥ 0.6) to a skill in its competition set; G2 will show whether it matters. |

Token counts are an offline estimate, labelled as such.

### 8.4 Also available offline

The same `lint-core` ships as a CLI (`npx skill-lab lint <path>`) and a GitHub Action, so authors can pass G0/G1
before submitting. Output: text, JSON, SARIF.

### 8.5 Pilot set: the Notiq skills (prototype scan, 2026-12-18)

27 skills from `notiq-backend@0484a46` and `notiq-viewer@3e73be7`, 20 of them copied from public GitHub repos. These
become the first fixtures and catalog entries.

| Finding | Skill(s) | Rule |
|---|---|---|
| `../../CONNECTORS.md` does not exist | `write-spec` ×2, `design-critique` | `refs/broken-link` |
| `@mantine/core` not a dependency, `src/theme.ts` missing (real file: `src/constants/theme.ts`) | `frontend-design`, `unslop` | `refs/missing-path` + dependency check |
| Skills `event-driven`, `code-quality`, `jpa-patterns` and `references/topology.md` do not exist | `spring-boot` | `refs/missing-skill`, `refs/missing-path` |
| `name:` differs from folder | `composition-patterns`, `react-best-practices` | `frontmatter/name-mismatch` |
| 579, 562, 528 lines | `test-quality`, `security-audit`, `logging-patterns` | `size/too-long` |
| ~8.3k tokens | `unslop` | `size/over-compaction-budget` |
| Description has no "when to use" | `frontend-design` | `description/no-when` |
| Byte-identical copies | `write-spec`, `humanizer-vi` | `dup/identical` |

## 9. Module 2: Trigger test (G2)

### 9.1 Prompts

Per category, kept by us: 10–20 prompts that should fire a skill of that category and 10–20 near misses that belong
to a neighbouring category ("review this spec for security holes" is not `write-spec`). Part public, part hidden. The
author's own prompts (`skill-lab/triggers.yaml`, or a skill-creator trigger set) are run and shown but don't count.

```yaml
should_trigger:
  - "Turn this idea into a PRD with goals and non-goals"
  - "Viết spec cho tính năng đăng nhập bằng magic link"
should_not_trigger:
  - "Review the spec in docs/specs/auth.md for security holes"
  - "Write release notes for v1.2"
```

### 9.2 Run

For each prompt: a clean sample repo for the category, the skill under test plus the **competition set** installed as
project skills, an isolated Claude config (no user skills or plugins), `claude -p --output-format stream-json`. The run
stops at the first `Skill` call or the first non-skill action, so most runs cost a few thousand tokens. Each prompt
runs 3 times; a prompt counts as firing a skill when that skill was invoked in at least 2 of 3.

### 9.3 Output

Recall and precision for the skill under test, flaky prompts, and a **confusion matrix** (expected skill or "none" ×
invoked skill or "none") showing which competitors steal its prompts or which prompts it steals.

## 10. Module 3: Benchmark (G3)

### 10.1 Cases

Per category, kept by us. Each case has a prompt, a **sample repo pinned to a commit**, setup commands and checks
with true answers:

```yaml
name: add-error-code
category: spring-boot
repo: { url: <sample-repos>/spring-graphql, ref: <commit> }
setup: ["./mvnw -q -DskipTests compile"]
prompt: |
  Add an error code for "account locked" and throw it from login after 5 failed attempts.
checks:
  - { type: command, run: "./mvnw -q verify", expect_exit: 0, name: build, lint and tests pass }
  - { type: file_exists, path: "src/main/java/**/ErrorCode.java" }
  - { type: regex, target: diff, pattern: "ACCOUNT_LOCKED" }
  - { type: llm, criteria: "Error thrown from the service layer, not the resolver", weight: 0.5 }
runs: 5
timeout_seconds: 900
```

`claude plugin eval` case folders import as cases; `command` is the check type Skill Lab adds. LLM checks have half
weight at most and never decide a verdict alone.

**Holdout**: about a third of each category's cases are never published. They count toward G3 so that a skill can't
be tuned to the public cases. Public and holdout results are shown separately; a large gap is flagged.

### 10.2 Arms

- **with**: the skill under test installed;
- **without**: no skill (the competition set is not loaded here; G3 measures what this skill adds to Claude alone).

Each arm runs 5 times by default in a fresh container. More runs are added automatically while the result is
`Inconclusive`, up to a cap.

### 10.3 Recorded

Per run: each check's result, overall pass, input/output/cache tokens, turns, wall time, cost at list price, the
transcript and the diff. Per case and arm: pass rate with a 95 % interval, token/time/cost distribution. Per skill
version: the G3 decision (§6) with the delta and p-value.

### 10.4 Regression

When a skill's new version, or a new reference model, scores significantly worse than the previous qualified result
(Fisher's exact test p < 0.1 and ≥ 15 points), the report shows a regression banner, the badge changes, and watchers
are notified.

## 11. Human review

People are needed where checks can't decide:

- **Safety `review` findings** (§8.2): approve to continue or mark `Unsafe`.
- **Inconclusive results** after the run cap.
- **Blind pairwise review** for categories whose quality checks can't capture (writing, design critique): a reviewer
  sees two outputs for the same case, labelled A and B, order shuffled, arm hidden; picks A, B or tie with a reason.
  Win rate and reviewer agreement appear on the report. For these categories G3 can require a minimum win rate
  (proposal: ≥ 60 % over at least 20 pairs).

Reviewers are invited by the operator. Each review is logged with who made it.

## 12. Product surfaces

| Surface | Content | Phase |
|---|---|---|
| **Catalog** | Search and filter skills by category, verdict, model, repo, license; sort by score or popularity | P0 |
| **Skill report** | Verdict and badge, gate by gate results, findings with source excerpts, trigger matrix, benchmark table, history by version and model, how to reproduce | P0 (G0–G1), P1 (G2–G3) |
| **Submit** | Paste a URL, see the skills found, pick categories, follow progress | P0 |
| **Compare** | Several skills of one category side by side on the same test set | P1 |
| **Badge** | `GET /badge/<owner>/<repo>/<skill>.svg` showing the current verdict and model, linking to the report | P0 |
| **API** | Read reports and verdicts as JSON; submit sources | P0 |
| **Admin** | Categories, test sets and their versions, competition sets, thresholds, reference models, budgets | P0 |
| **Review queue** | Safety reviews, inconclusive results, blind pairs | P1 |

Web app: Next.js 16, React 19, `@vulh/dsys`, English and Vietnamese. Reports are public and server-rendered so they
can be linked and indexed.

## 13. Architecture

```
Submit / API / crawler / poller ─► API ─► DynamoDB (source, skill version, qualification = queued)
                                          │
                                          └─► RabbitMQ  skilllab (topic)
                                                ├─ fetch.run    ─► download tarball @sha, find skills, hash
                                                ├─ validate.run ─► G0 + G1 (lint-core)
                                                ├─ trigger.run  ─► one prompt × run, in a sandbox
                                                └─ bench.run    ─► one case × arm × run, in a sandbox
                                                each queue: retry (10 s, 1 min, 5 min) ─► DLQ after 3 attempts
Results ─► DynamoDB + S3 (transcripts, diffs) ─► gate decision ─► verdict, badge, notifications
```

**Monorepo (TypeScript, pnpm)**: `packages/lint-core`, `packages/safety`, `packages/schema` (zod types for messages
and results), `packages/runner` (`claude -p` and container control), `packages/stats` (intervals, tests),
`apps/web`, `apps/worker`, `apps/cli`.

**Message** (JSON, persistent, `messageId = jobId`):

```json
{
  "jobId": "01JF…",
  "type": "bench.requested",        // fetch | validate | trigger | bench
  "version": 1,
  "qualificationId": "01JF…",
  "skillVersion": "sha256:7c1e…",
  "model": "<reference model id>",
  "params": { "case": "add-error-code", "testSet": "spring-boot@4", "arm": "with", "run": 2 },
  "requestedAt": "2026-12-18T05:00:00Z"
}
```

**Retry**: only infrastructure failures retry (download or registry timeout, API 429/529, container killed). A run
that fails its checks is a result, never retried. Workers are idempotent on `jobId`. A gate is decided when its job
counter (atomic update) reaches the total.

**Data (DynamoDB)**

| Table | Key | Holds |
|---|---|---|
| `sources` | `owner/repo#path` | type, last SHA seen, poll interval, opted out, submitted by |
| `skill_versions` | `contentHash` | name, description, size, license, locations seen (repo@sha#path) |
| `qualifications` | `contentHash#model` + `createdAt` | gate results, verdict, test-set and competition-set versions, cost |
| `findings` | `contentHash` + `ruleId#fingerprint` | severity, location, message |
| `trigger_results` | `qualificationId` + `promptId#run` | expected, invoked |
| `bench_results` | `qualificationId` + `caseId#arm#run` | checks, tokens, time, cost, S3 keys |
| `categories`, `test_sets`, `competition_sets` | id + version | definitions (holdout cases encrypted at rest) |
| `reviews` | `itemId` + `reviewer` | decision, reason |
| `jobs` | `qualificationId` + `jobId` | status, attempts, error |

## 14. Safety, cost and abuse

- **Untrusted code**: every G2/G3 run is a fresh container with no host mounts, CPU/memory/time limits, and a network
  allowlist (package registries and the model API only). The model API key never enters the container: the agent
  calls a proxy that adds it. No GitHub token inside either.
- **Prompt injection against us**: skill text and run output are treated as data in every grader prompt (fenced,
  marked untrusted). LLM checks never decide a verdict alone.
- **Cost**: G0/G1 free and unlimited. G2 cheap (stops early). G3 is the budget: per-qualification ceiling, monthly
  budget, priority queue (submitted > popular > crawled), and results shared by content hash so identical copies are
  never re-run. Submissions are rate-limited per GitHub account.
- **Gaming**: hidden holdout cases, results tied to the exact hash, versioned test sets, public/holdout gap flagged.
- **Licensing and privacy**: we store hashes, metadata, findings and short excerpts, not copies of skills. Authors can
  opt out. Only public repos.

## 15. Phases

| Phase | Ships | Exit criteria |
|---|---|---|
| **P0a** | `lint-core` + safety screen + CLI/Action; Notiq skills as fixtures | Every finding in §8.5 reproduced by a test; < 10 s for 30 skills |
| **P0b** | Submit, fetch, validate queues; catalog, skill report (G0–G1), badge, API | Submitting a repo URL gives a `Validated`/`Invalid`/`Unsafe` report in under a minute |
| **P1a** | G2 for 3 categories (`git-commit`, `write-spec`, `spring-boot`), competition set v1 | Trigger results for all pilot skills; repeat run within ±10 points |
| **P1b** | G3 for the same 3 categories, sample repos, holdout, stats, regression | First `Qualified` / `Not qualified` verdicts; a deliberately broken skill fails |
| **P2** | Blind review, crawler, more categories, re-qualification on model release | 10 categories; 100 skills with full verdicts |

## 16. Success metrics

| Metric | Target |
|---|---|
| Time from submission to G0–G1 report | < 1 min |
| Lint findings authors report as wrong | < 10 % |
| Verdict repeatability (same skill version, model, test set) | same verdict in ≥ 90 % of reruns |
| Median G3 cost per skill | set after P1b; reported per category |
| Qualified skills that later regress without a version change | 0 (a sign the test set is flaky) |

## 17. Repository and Notiq

Notiq (the auth backend and the PDF viewer) is cancelled. Skill Lab is its own product and repo.

1. Tag the current Notiq default branches `notiq-final` so the code stays reachable.
2. Either rename one Notiq repo to `skill-lab` and replace its contents, or create a new `skill-lab` repo and archive
   both Notiq repos (open question).
3. Copy both repos' `.claude/skills` at the pinned commits into `fixtures/notiq/` with a `SOURCE.md` (repo, commit,
   upstream sources from their READMEs). They are the linter's first fixtures and the catalog's first entries.
4. Keep the archived Notiq code as candidate **sample repos** for the `spring-boot` and `react-ui` categories (real
   `./mvnw verify`, `npm run lint`, `npm test`, `npm run typecheck`).
5. Close or supersede open Notiq work, including the email-verification spec (PR #2).

## 18. Open questions

| Question | Owner | Blocking? |
|---|---|---|
| New `skill-lab` repo, or rename `notiq-backend` / `notiq-viewer`? | Product owner | Yes, before P0a |
| Reference model(s) for verdicts, and how many models a report shows | Product owner | Yes, before P1a |
| Who funds G3 runs (model API key, monthly budget)? | Product owner | Yes, before P1b |
| Thresholds in §6 (warning budget, recall/precision, delta, win rate): accept the proposals? | Product | Yes, before P1a |
| First categories beyond the three in P1a | Product | No |
| Where workers run (Docker host, ECS, other); RabbitMQ and DynamoDB hosting | Engineering | Yes, before P0b |
| Public site name and domain; terms of use for publishing verdicts about other people's skills | Product owner | Yes, before P0b goes public |
| Accept author-supplied cases into a category's test set after review? | Product | No |
