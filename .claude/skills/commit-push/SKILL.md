---
name: commit-push
description: "Commit, pull rebase, and push in notiq-backend. Use when: (1) user asks to commit and push, (2) user runs /commit-push."
---

# Commit Push

1. **Branch check**: if the current branch is `main`, create a branch first (`feat/…`, `fix/…`, `refactor/…`, `chore/…`, `docs/…`). Never push straight to `main`.
2. **Commit**: follow the `commit` skill (logical grouping, `Type: Subject` messages).
3. **Pull rebase**: `git pull --rebase` when the branch has an upstream. On conflicts: stop, show them, and do not abort or push.
4. **Push**: `git push`. If there is no upstream: `git push -u origin <branch>`. Never force-push unless the user explicitly asks.
5. **PR** (only if asked): open it against `main`. Title uses the same `Type: Subject` style; the body says what changed, why, and how it was tested. CI (`.github/workflows/ci.yml`, `./mvnw verify`) must pass.

If any step fails, stop and report.
