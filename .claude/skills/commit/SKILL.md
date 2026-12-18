---
name: commit
description: "Create a git commit in notiq-backend's `Type: Subject` style. Use when: (1) user asks to commit, (2) user runs /commit, (3) user wants a commit message written for staged or unstaged changes."
---

# Commit

Create git commit(s) for notiq-backend. The repo has no commitlint, so this skill is the source of truth for the
message format. (Adapted from the DI-PDF-Remaster `commit` skill; this repo is one app, so there is no `(Area)`.)

## Steps

1. Run `git diff --cached --stat` to check what is staged.
2. **If nothing is staged**, run `git status --short` and `git diff`:
   - Do not commit `.env*`, secrets, `target/` or IDE folders
   - Group changes by logical concern: a reformat, a dependency bump and a feature are separate commits
   - Stage with `git add <files>` then commit
3. **If files are already staged**, commit only those.
4. Read the staged diffs and write the message from the change, not from filenames.
5. Before committing Java changes, run `./mvnw spotless:apply` and `./mvnw verify` (CI runs `verify`).

## Format

```
Type: Subject

- Optional bullet 1
- Optional bullet 2
```

Examples:

```
Feat: Add a documents query paginated by owner
Fix: Return FORBIDDEN instead of INTERNAL_ERROR when a share link expired
Security: Read the JWT signing key from JWT_SECRET
Test: Cover PermissionService role caching
```

| Type | When |
|------|------|
| `Feat` | New capability |
| `Fix` | Bug fix |
| `Refactor` | No behavior change |
| `Style` | Formatting only |
| `Chore` | Maintenance, deps, config, cleanup |
| `Build` | Maven, plugins, Docker, CI tooling |
| `Docs` | Documentation only |
| `Test` | Tests only |
| `Perf` | Performance |
| `Security` | Security fix |

## Rules

- Type is capitalized; subject starts with a capital letter, imperative mood, no trailing period
- Header max ~72 characters
- Never `--no-verify` unless the user asks
- Never amend unless the user asks and the commit is unpushed and authored in this session
- Never auto-stage untracked files that look like secrets
- Do not use conventional-commit lowercase (`feat(auth):`) or emoji prefixes

## Command

```bash
git commit -m "$(cat <<'MSG'
Fix: Return 403 instead of 400 when a user has no access

- Optional bullet
MSG
)"
```

After committing, run `git status`.
