# Design: Skill Lab

Wireframes for the Skill Lab dashboard, built to look like `@vulh/dsys` components and tokens. The behaviour behind
them is in [the spec](../../specs/skill-lab.md).

- **Live canvas (clickable prototype):** [Skill Lab linter wireframe](https://claude.ai/artifact/95vfDjYyChq5vAQhtTjAG2)
- **Snapshot of the canvas source:** [`canvas/`](canvas): `canvas.json` plus one `.dc.html` per artboard. They need
  the canvas runtime to render; open the live canvas to view them, and use this folder to diff changes.
- **Screenshots:** [`screenshots/`](screenshots), taken 2026-12-18.

The sample data on the screens is the real first scan of the Notiq skills (spec §5.6). Run numbers, history rows and
the suppressed finding are made up to show the layout.

## Layout

A dashboard for desktop first (designed at 1280). Content sits in a `max-w` container; the findings table scrolls
sideways below 960 px and the skill detail's side column drops under the main column on narrow screens.

## Screens

| # | Screen | Status |
|---|---|---|
| 1 | Lint overview: run summary, severity counts, new / fixed, findings table, recent runs | Drawn |
| 2 | Skill detail: findings with source excerpt, description length vs caps, size, history, "Suppress…" dialog | Drawn |
| 3 | Duplicates: identical / near / overlapping groups with a side-by-side diff | To do |
| 4 | Rules: catalogue, severity per repo, current `.skill-lab.yml` | To do |
| – | CLI and CI output | To do |
| – | Pipeline (RabbitMQ, workers) | On hold; described in spec §9 |
| – | Triggers, Benchmarks, Blind review | Phase 1 and 2 |

![Lint overview](screenshots/1-lint-overview.png)
![Skill detail](screenshots/2-skill-detail.png)

## Keeping this in sync

The canvas is the working copy. After changing it, refresh `canvas/` and the screenshots in the same commit, and
update the spec if behaviour changed.
