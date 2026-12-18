# Design: Email verification flow

Wireframes for the sign-up → verify email → signed-in flow, built to look like `@vulh/dsys` components and tokens.
The behaviour behind them is in [the spec](../../specs/email-verification.md).

- **Live canvas (clickable prototype, light/dark tweak):**
  [Notiq login flow with email verification](https://claude.ai/artifact/3HJxJ3amYNPmSaqjEGJpPX)
- **Snapshot of the canvas source:** [`canvas/`](canvas): `canvas.json` plus one `.dc.html` per artboard. They need
  the canvas runtime to render; open the live canvas to view them, and use this folder to diff changes.
- **Screenshots:** [`screenshots/`](screenshots), taken 2026-12-18.

## Breakpoints

Tailwind defaults, the same ones `notiq-viewer` already uses. Each has its own page on the canvas.

| Breakpoint | Width (designed at) | Layout |
|---|---|---|
| Mobile | `< 640` (375) | No card chrome, page bg = card bg, 20 px side padding, top-aligned. 44 px touch targets, 16 px input text. Two-link rows stack. |
| Tablet | `sm`/`md` 640–1023 (768) | Centered `Card`, `max-w-md`, as in today's `AuthLayout`. |
| Desktop | `lg` ≥ 1024 (1280) | Split: brand panel (44%, `bg-accent`) with 3-step progress + centered card. |

## Screens

| # | Screen | Route |
|---|---|---|
| 1 | Sign up | `/auth/signup` |
| 2 / 2b | Check your email (cooldown / resend available + toast) | `/auth/check-email?email=` |
| 3 | Verification email | sent by the email worker |
| 4 | Verifying… | `/auth/verify?token=` |
| 5a | Verified, signed in | `/auth/verify` |
| 5b | Link expired or used | `/auth/verify` |
| 6 | Sign in | `/auth/signin` |
| 6b | Sign in, email not verified (error 106) | `/auth/signin` |
| – | Backend pipeline (RabbitMQ) | – |

### Desktop

![Sign up and check email](screenshots/desktop-1-signup-check-email.png)
![Resend, email, verifying, verified](screenshots/desktop-2-resend-email-verifying-verified.png)
![Expired link, sign in, unverified](screenshots/desktop-3-expired-signin-unverified.png)

### Tablet

![Sign up and check email](screenshots/tablet-1-signup-check-email.png)
![Resend and email](screenshots/tablet-2-resend-email.png)
![Verifying and verified](screenshots/tablet-3-verifying-verified.png)
![Expired link and sign in](screenshots/tablet-4-expired-signin.png)

### Mobile

![Unverified sign-in (tablet), sign up and check email (mobile)](screenshots/tablet-5-unverified-and-mobile-1.png)
![Resend, email, verifying, verified](screenshots/mobile-2-resend-email-verifying-verified.png)
![Expired link, sign in, unverified](screenshots/mobile-3-expired-signin-unverified.png)

### Backend pipeline

![Verification email pipeline](screenshots/backend-pipeline.png)

## Keeping this in sync

The canvas is the working copy. After changing it, refresh `canvas/` and the screenshots in the same commit, and
update the spec if behaviour changed.
