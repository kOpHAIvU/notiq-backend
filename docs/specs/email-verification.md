# Spec: Email verification for email/password accounts (via RabbitMQ)

| | |
|---|---|
| Status | Draft for review |
| Repos | `notiq-backend` (API, RabbitMQ, email worker), `notiq-viewer` (screens) |
| Design | [`docs/design/email-verification`](../design/email-verification/README.md) · live canvas: [Notiq login flow with email verification](https://claude.ai/artifact/3HJxJ3amYNPmSaqjEGJpPX) |
| Date | 2026-12-18 |

## 1. Problem

Today `register(fullName, email, password)` creates the account and returns a JWT straight away
(`AuthService.register`). Nobody checks that the person owns the email address, so:

- anyone can sign up with someone else's address, and the real owner then gets `USED_EMAIL (105)` when they try;
- typos (`gmial.com`) create accounts that can never receive mail (password reset, sharing invites later);
- bots can create unlimited accounts with made-up addresses.

Google sign-in does not have this problem: Google has already verified the address.

## 2. Goals

1. Every email/password account proves ownership of its address before it can sign in.
2. Sending the email never slows down or breaks `register`: the API hands the job to RabbitMQ and returns.
3. A failed send (SMTP down, provider throttling) is retried automatically and never lost silently.
4. A user who lost or never got the email can get a new one without contacting support.
5. Existing users and Google users are not affected.

## 3. Non-goals

- **Password reset / forgot password.** Same pipeline later (a new routing key), separate spec.
- **Changing the email of an existing account.** No profile editing exists yet.
- **OTP codes instead of links.** Links are enough for a web-only app; dsys has `InputOTP` if we want it later.
- **Transactional outbox / exactly-once delivery.** See §8, phase 2. v1 accepts a rare lost publish because the user can resend.
- **A separate email microservice.** The consumer runs in the same Spring Boot app in v1 and can be split out later without changing the message.

## 4. User stories

- As a **new user**, I want to confirm my email with one click so that my account is activated.
- As a new user, I want to know where the email went and how long the link lasts, so that I don't wait for nothing.
- As a new user **who didn't get the email**, I want to resend it (after a short wait) so that I'm not stuck.
- As a user **with a typo in my email**, I want to start over with the right address.
- As a user **opening an old or used link**, I want to be told why it failed and get a new one in the same place.
- As an **unverified user signing in**, I want to be told to verify first, with a way to resend, instead of a generic error.
- As a **Google user**, I want nothing to change.
- As an **existing email/password user** (signed up before this ships), I want to keep signing in as today.
- As the **operator**, I want failed emails retried and the ones that still fail kept somewhere I can inspect and replay.

## 5. User flow (see wireframe)

```
Sign up ──► Check your email ──(email)──► /auth/verify?token=… ──► Verifying…
  │            │  Resend (60s cooldown)                              ├─ valid ─► Verified, signed in ─► Home
  │            └─ Use a different email ─► Sign up                   └─ expired/used/invalid ─► Link no longer works
  │                                                                                         └─ Send a new link ─► Check your email
Sign in ──(unverified, error 106)──► Sign in + warning "Verify your email" + Resend ─► Check your email
```

| # | Screen | Route | dsys components |
|---|---|---|---|
| 1 | Sign up (unchanged form, new hint under Email) | `/auth/signup` | `Card`, `FormField`/`Input`, `PasswordInput`, `Button` |
| 2 | Check your email (cooldown / resend available) | `/auth/check-email?email=` | `Card`, `Button variant="outline"` with countdown, link `Button`s, `Toaster` |
| 3 | Verification email | – (sent by worker) | HTML email, same tokens |
| 4 | Verifying… | `/auth/verify?token=` | `Card`, `Spinner`, `role="status"` |
| 5a | Verified, signed in | `/auth/verify` | `Card`, `Button` |
| 5b | Link no longer works | `/auth/verify` | `Card`, `Input`, `Button` |
| 6b | Sign in, not verified | `/auth/signin` | existing `AuthCard` `notice` → `Alert variant="warning"` with a resend link |

## 6. Requirements

### P0: must ship

**R1. Accounts carry a verified flag.**
`User` gains `emailVerified: Boolean` and `verificationSentAt: String` (ISO-8601, like `createdAt`).
- Google accounts are created with `emailVerified = true` (only if Google's `email_verified` claim is true; reject otherwise).
- Users with no `emailVerified` attribute (created before this ships) are treated as verified. No migration needed.

**R2. `register` no longer signs the user in.**
- Creates the user with `emailVerified = false`, publishes a `user.verification.requested` event, returns
  `RegisterPayload { email, verificationRequired: true }`.
- Registering again with an email that exists **and is unverified** does not fail with 105: it updates name and
  password, and re-sends (subject to the R6 cooldown). This fixes "I closed the tab and lost the email".
  A verified email still returns `USED_EMAIL (105)`.
- Acceptance: given a new email, when I register, then no token is returned, a message is on
  `notiq.auth` with routing key `user.verification.requested`, and the response arrives in < 300 ms even if SMTP is down.

**R3. `login` blocks unverified accounts.**
New `AuthErrorCode.EMAIL_NOT_VERIFIED(106, "Please verify your email before signing in.")`, thrown **after** the
password check (so it does not reveal anything to someone without the password).
- Acceptance: correct password + unverified → 106, no token. Wrong password + unverified → 104 as today.

**R4. Verification token.**
- 32 random bytes (`SecureRandom`), base64url, sent only in the email link.
- Stored as **SHA-256 hash** in a new DynamoDB table `verification_tokens`
  (`tokenHash` PK, `userId`, `email`, `expiresAt` epoch seconds with DynamoDB TTL enabled, `createdAt`).
- Valid for 24 h, single-use. Several tokens may be live for one user (after resends); any of them works,
  and verifying deletes all of that user's tokens (GSI `userId-index`).
- Created by the **email worker**, not the API, so the raw token never sits in RabbitMQ or in logs.

**R5. `verifyEmail(token)` mutation.**
- Hashes the token, looks it up; missing or `expiresAt` past → `VERIFICATION_LINK_INVALID (107)` (one code for
  expired, used and unknown; the UI shows the same screen).
- Otherwise sets `emailVerified = true`, deletes the user's tokens, returns `AuthPayload` (JWT + user): the user
  lands signed in.
- Idempotent for the happy path: a second click after success gets 107, and the page offers sign-in.
- Exposed as a GraphQL mutation called from the `/auth/verify` page with JS, **not** a GET endpoint, so link
  scanners in mail clients (which fetch links) cannot consume the token.

**R6. `resendVerificationEmail(email)` mutation.**
- Always returns `true`, whether the email exists, is verified or is unknown (no account enumeration on this endpoint).
- Publishes only if the user exists, is email/password and unverified, and `verificationSentAt` is older than 60 s.
- At most 5 sends per user per rolling hour (`verificationSendCount` + window start on the user item) and the
  existing per-IP `RateLimitingFilter` still applies.
- The UI shows a 60 s countdown on the button after every send ("Resend email in 42s").

**R7. RabbitMQ topology** (declared by the app with Spring AMQP `Declarables`, so a fresh broker works):

| Name | Type | Notes |
|---|---|---|
| `notiq.auth` | topic exchange, durable | all auth events |
| `email.verification` | quorum queue, durable | bound with `user.verification.requested`; `x-dead-letter-exchange = notiq.auth.retry` |
| `notiq.auth.retry` | direct exchange | |
| `email.verification.retry` | queue with per-message TTL | dead-letters back to `notiq.auth`; delays 10 s, 30 s, 2 min, 10 min, 30 min |
| `email.verification.dlq` | queue | after 5 failed attempts; kept for inspection and manual replay |

Message (JSON, `contentType: application/json`, persistent, `messageId = eventId`):

```json
{
  "eventId": "6f1c…",            // UUID, used for idempotency
  "type": "user.verification.requested",
  "version": 1,
  "userId": "8b2e…",
  "email": "an.nguyen@example.com",
  "fullName": "An Nguyen",
  "locale": "en",                // from Accept-Language on register / resend: en | vi
  "requestedAt": "2026-12-18T04:10:00Z"
}
```

**R8. Publisher.** `VerificationEventPublisher` uses `RabbitTemplate` with **publisher confirms** and
`mandatory = true`. If the broker does not confirm within 5 s, `register` still succeeds (the user exists),
the failure is logged with `userId` and counted (`verification.publish.failed`), and the user can resend.

**R9. Consumer (email worker).** `@RabbitListener(queues = "email.verification")`, manual ack, prefetch 10:
1. Load the user; if missing or already verified → ack and stop (nothing to send).
2. Idempotency: if `eventId` was already processed (record in `verification_tokens` with `eventId`, or a small
   `processed_events` item with TTL) → ack and stop.
3. Create the token (R4), render the email in `locale` (en / vi), send through `JavaMailSender`.
4. Ack. On a transient error (SMTP timeout, 4xx) → reject without requeue so it goes to the retry queue.
   On a permanent error (invalid address, 5xx bounce) → send straight to the DLQ and log.

**R10. Email content.** Subject "Confirm your email for Notiq" / "Xác nhận email cho Notiq". One primary button
"Verify email" → `${APP_BASE_URL}/auth/verify?token=…`, the same link as plain text, expiry ("24 hours"), and
"Didn't sign up? Ignore this email." Plain-text part included. From `no-reply@…` (configurable).

**R11. Frontend (`notiq-viewer`).**
- `ROUTERS.CHECK_EMAIL = '/auth/check-email'`, `ROUTERS.VERIFY_EMAIL = '/auth/verify'`.
- `useSignUp`: on success go to `/auth/check-email?email=…` instead of storing a token.
- `useSignIn`: map error 106 to a new `AUTH_VIEW_ERROR_KEY.emailNotVerified` → warning `Alert` with a
  "Resend the email" action (calls R6, then goes to check-email).
- `/auth/verify`: reads `token`, calls `verifyEmail` once on mount (guard against React strict-mode double
  call), then success (store token, go home after 3 s or on click) or the "link no longer works" screen.
- Mount the dsys `Toaster` in `AppProviders` for the resend confirmation.
- All copy through `t()` in `translation-en.json` and `translation-vi.json` (`verifyEmail.*` namespace).
- `AuthLayout` already sends signed-in users home; `/auth/verify` must be exempt while it is verifying.

**R11a. Responsive layout.** Breakpoints are Tailwind's defaults, which the viewer already uses. Each one has its
own page in the wireframe.

| Breakpoint | Width (designed at) | Auth layout |
|---|---|---|
| Mobile | `< 640` (375) | No card chrome: page background = card background, no border/shadow/radius, `px-5`, content starts at the top. Touch targets 44 px (`Button size="lg"`, `Input` `h-11`), input text 16 px so iOS Safari doesn't zoom. Two-link rows (`Use a different email` / `Back to sign in`) stack. Long emails wrap (`break-words`). Toaster bottom-center. |
| Tablet | `sm`/`md` 640–1023 (768) | Today's `AuthLayout`: centered `Card`, `max-w-md`, `bg-muted/40` page, dsys default control sizes. |
| Desktop | `lg` ≥ 1024 (1280) | Split: brand panel `hidden lg:flex lg:basis-[44%]` (`bg-accent`, `border-r`) with the Notiq mark, a headline and a 3-step progress (Create account → Verify email → Start writing; `aria-current="step"` on the current one). Sign-in shows "Welcome back." with no steps. Form column centers the same `max-w-md` card. Toaster bottom-right. |

The verification email is one column, `max-width: 600px`, fluid below that, with the button and the fallback URL
legible at 320 px.

**R12. Local development.** `docker-compose.yml` adds `rabbitmq:4-management` (5672, UI on 15672) and
`axllent/mailpit` (SMTP 1025, UI on 8025) so every email can be seen locally. `localstack/init-dynamodb.sh`
creates `verification_tokens` with TTL on `expiresAt`.

New configuration (`application.yml`, env-overridable):

| Variable | Default |
|---|---|
| `SPRING_RABBITMQ_HOST` / `PORT` / `USERNAME` / `PASSWORD` | `localhost` / `5672` / `guest` / `guest` |
| `SPRING_MAIL_HOST` / `PORT` | `localhost` / `1025` |
| `MAIL_FROM` | `Notiq <no-reply@notiq.local>` |
| `APP_BASE_URL` | `http://localhost:3000` |
| `VERIFICATION_TOKEN_TTL` | `24h` |
| `VERIFICATION_RESEND_COOLDOWN` | `60s` |

New dependencies: `spring-boot-starter-amqp`, `spring-boot-starter-mail`; tests: `org.testcontainers:rabbitmq`
(or `spring-rabbit-test`).

### P1: fast follow

- **Health and metrics:** RabbitMQ in `/actuator/health`; counters `verification.sent`, `.failed`, `.dlq`;
  alert when the DLQ is not empty.
- **DLQ replay** tool (admin endpoint or a documented `rabbitmqadmin` command).
- **"Open Gmail / Outlook" shortcut** on the check-email screen based on the domain.
- **Clean up never-verified accounts** after 7 days so the address is free again.

### P2: design for, don't build

- Password reset as `user.password-reset.requested` on the same exchange and worker.
- Transactional outbox (DynamoDB Streams → publisher) if lost publishes show up in metrics.
- Splitting the worker into its own deployable; the message is already versioned for that.

## 7. API changes (GraphQL)

```graphql
type RegisterPayload {
  email: String!
  verificationRequired: Boolean!
}

type User {
  # …existing fields
  emailVerified: Boolean!
}

type Mutation {
  login(email: String!, password: String!): AuthPayload          # may now fail with 106
  register(fullName: String!, email: String!, password: String!): RegisterPayload   # was AuthPayload
  loginWithGoogle(idToken: String!): AuthPayload
  verifyEmail(token: String!): AuthPayload                       # may fail with 107
  resendVerificationEmail(email: String!): Boolean!              # always true
}
```

`register` changing its return type is a **breaking change**: ship backend and viewer together (§9).

| Code | Name | Message |
|---|---|---|
| 106 | `EMAIL_NOT_VERIFIED` | Please verify your email before signing in. |
| 107 | `VERIFICATION_LINK_INVALID` | This verification link has expired or was already used. |

## 8. Security and failure notes

- Raw tokens exist only in the email and the user's browser; the DB keeps a SHA-256 hash; RabbitMQ never sees one.
  Never log the token or the full verify URL.
- `resendVerificationEmail` reveals nothing. Note that `login` (101 vs 104) and `register` (105) already reveal
  whether an email is registered; fixing that is out of scope but worth a ticket.
- Dual write: the user is saved in DynamoDB, then the event is published. If the publish fails, the account exists
  without an email; the user recovers with "Resend" or by registering again (R2). Phase 2 replaces this with an outbox.
- Redelivery after a send that succeeded but was not acked sends a second email with a second valid token;
  both work, so this is harmless. `eventId` dedup keeps it rare.
- Broker down: `register` and `resend` still answer; events are lost until it is back (logged, counted).

## 9. Rollout

1. **Backend PR 1:** RabbitMQ + Mailpit in compose, topology, publisher, worker, `verification_tokens`, new
   mutations, `emailVerified` on `User` with "missing = verified". `register` keeps returning `AuthPayload` behind
   `VERIFICATION_ENFORCED=false`, so nothing breaks yet; emails start flowing.
2. **Viewer PR:** check-email, verify and unverified sign-in screens, i18n, Toaster.
3. **Backend PR 2:** flip `VERIFICATION_ENFORCED=true`: `register` returns `RegisterPayload`, `login` enforces 106.
   Deploy together with the viewer PR.

Tests: unit tests for `AuthService` (register / login / verify / resend branches), the worker (missing user,
already verified, duplicate `eventId`, transient vs permanent SMTP errors), and one Testcontainers test that
registers, consumes from a real RabbitMQ and reads the email from a fake SMTP. Viewer: tests for the three new
views and the 106 mapping in `useSignIn`.

## 10. Success metrics

| Metric | Target (30 days after enforcement) |
|---|---|
| Sign-ups that verify within 24 h | ≥ 80% |
| Median time from register to verify | < 5 min |
| Messages ending in the DLQ | < 0.5% of sends |
| p95 `register` latency | unchanged (± 20 ms) |
| Support requests "didn't get the email" | < 1% of sign-ups |

## 11. Open questions

| Question | Owner | Blocking? |
|---|---|---|
| Which email provider in production (SES, Postmark, SendGrid…) and which sending domain (SPF / DKIM / DMARC)? | Engineering | Yes, before step 3 |
| Is RabbitMQ self-hosted or managed (Amazon MQ, CloudAMQP)? Affects quorum queues and TLS config. | Engineering | Yes, before step 1 in prod |
| After verifying, sign the user in automatically (as specced) or send them to sign in? | Product / design | No |
| 24 h link lifetime and 60 s / 5-per-hour resend limits OK? | Product | No |
| Should unverified accounts be deleted after 7 days (P1)? | Product | No |
