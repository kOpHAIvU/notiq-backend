# Spec: Page content save (versioned document storage)

| | |
|---|---|
| Status | Draft for review |
| Repo | `notiq-backend` (this spec) · client autosave in notiq-viewer: [Autosave spec](https://github.com/kOpHAIvU/notiq-viewer/blob/production/docs/specs/autosave.md) |
| Design | [`docs/design/page-content-save`](../design/page-content-save/README.md) (save and conflict flows) |
| Related specs | [Pages API](./pages-api.md) · [Document validation](./document-validation.md) · [Image upload to S3](./image-upload-s3.md) |
| Date | 2026-12-20 |

## 1. Problem

The viewer saves the whole page document about once a second while someone types ([Autosave](https://github.com/kOpHAIvU/notiq-viewer/blob/production/docs/specs/autosave.md)).
The backend must store it durably, cheaply and safely: never let a stale tab overwrite newer text, never accept a
document it can't hold, and keep the tree queries in [Pages API](./pages-api.md) free of document reads.

## 2. Goals

1. One item per page holding the current document, separate from page metadata.
2. Optimistic concurrency: a save based on an old version is refused, never applied.
3. Saves are idempotent and cheap (one conditional write).
4. Clear, specific errors the viewer can act on (conflict, too large, trashed).

## 3. Non-goals

- Merging concurrent edits (phase 3, Yjs). Page history (phase 2, §8).
- Validating block structure: [Document validation](./document-validation.md); this spec calls it.
- Title, icon, cover: `updatePage` in [Pages API](./pages-api.md).

## 4. Data model: table `page_contents`

| Attribute | Type | Notes |
|---|---|---|
| `pageId` (PK) | S | same id as `pages.id` |
| `ownerId` | S | checked in every condition |
| `version` | N | 0 on create, +1 per accepted save |
| `blocks` | B | BlockNote `Block[]` JSON, gzip (`GZIPOutputStream`) |
| `schemaVersion` | N | document format version (see [Document validation](./document-validation.md)) |
| `sizeBytes` | N | uncompressed size, for metrics |
| `updatedAt` | S | ISO-8601, also written to `pages.updatedAt` |

Created empty (`version 0`, `blocks []`) with the page, in the same transaction ([Pages API](./pages-api.md) §7).
Added to `localstack/init-dynamodb.sh`. Package: `com.pdfdesk.service.content` (`graphql/`, `service/PageContentService`,
`repository/PageContentRepository`, `model/PageContent`).

**Size**: DynamoDB items are capped at 400 KB. Text pages compress to roughly 20–60 KB, so v1 rejects anything over
**350 KB (358 400 bytes) compressed** (`content.max-compressed-bytes`, env `CONTENT_MAX_COMPRESSED_BYTES`). It also
rejects more than 10 MB uncompressed, and reading stops there, so a small gzip can't fill the memory. Images are never
inline: blocks reference asset ids. If real pages reach the cap, phase 2 moves `blocks` to S3 (§8).

## 5. GraphQL

`src/main/resources/graphql/content.graphqls`:

```graphql
type PageContent { version: Int!, blocks: JSON!, updatedAt: String! }
type SaveResult { version: Int!, updatedAt: String! }

extend type Page { content: PageContent! }   # @SchemaMapping: read only when the field is requested

extend type Mutation {
  savePageContent(id: ID!, expectedVersion: Int!, blocks: JSON!): SaveResult!
}
```

`scalar JSON` is already declared in `assets.graphqls` and registered in `GraphQlScalarConfig`.

## 6. `savePageContent`

1. Rate-limit per user: at most 4 saves per second per page (token bucket keyed `userId#pageId`, in memory),
   else `SAVE_RATE_LIMITED`. Normal clients send ≤ 1/s. An `id` that can't be a UUID is `PAGE_NOT_FOUND`.
2. Validate and sanitise `blocks` ([Document validation](./document-validation.md)); failure → its error, no write.
3. Serialise and gzip; over the cap → `PAGE_TOO_LARGE`, no write.
4. `TransactWriteItems`:
   - `page_contents`: `Update` set `blocks`, `version = :expected + 1`, `schemaVersion`, `sizeBytes`, `updatedAt`, with
     `ConditionExpression: ownerId = :me AND version = :expected`;
   - `pages`: `Update` set `updatedAt` with `ConditionExpression: ownerId = :me AND attribute_not_exists(trashedAt)`.
5. On `TransactionCanceledException`, read the cancellation reasons:
   - a condition failed → `GetItem` on the page first: missing / other owner → `PAGE_NOT_FOUND`, trashed →
     `PAGE_IN_TRASH`. So when both conditions fail, the page error wins;
   - only the `page_contents` condition failed → `PAGE_VERSION_CONFLICT` with `extensions.currentVersion`, read from the
     cancellation reason (`ReturnValuesOnConditionCheckFailure: ALL_OLD`);
   - no condition failed, only `TransactionConflict` (another write holds an item) → retry with a short random wait, 5
     attempts in total, then an internal error. It is never reported as a version conflict.
6. Return `{ version: expected + 1, updatedAt }`. When the validator removed values, the response also has their number in
   the top-level `extensions.sanitised`; the key is absent when nothing was removed.

The same snapshot sent twice with the same `expectedVersion` is applied once; the second gets
`PAGE_VERSION_CONFLICT`. The viewer treats a conflict whose `currentVersion` equals its own last-sent version + 1
as "already saved" (covers a lost response).

`Page.content` reads and gunzips the item; owner checked. Malformed stored data → logged with `pageId`, returns an
empty document plus the top-level `extensions.warning: "CONTENT_UNREADABLE"`, never a 500. The viewer must not autosave over
such a page. No content item, which only happens when the page was just deleted → `PAGE_NOT_FOUND`.

## 7. Errors

`ContentException(ContentErrorCode)`, mapped in `GlobalGraphQLExceptionHandler`. Page-level errors reuse
`PageErrorCode` from [Pages API](./pages-api.md) (201 `PAGE_NOT_FOUND`, 202 `PAGE_IN_TRASH`).

| Code | Name | When |
|---|---|---|
| 211 | `PAGE_VERSION_CONFLICT` | `expectedVersion` ≠ stored version (`extensions.currentVersion`) |
| 212 | `PAGE_TOO_LARGE` | > 350 KB compressed or > 10 MB uncompressed (`extensions.limitBytes` is the limit that was passed) |
| 213 | `SAVE_RATE_LIMITED` | > 4 saves/s on one page |

## 8. Phase 2: history and large pages

Write each accepted version to S3 as `docs/{pageId}/{version}.json.gz` (lifecycle: keep 30 days or last 100) and
store only `blocksKey` in DynamoDB when the document exceeds the inline cap. Gives page history and removes the
size limit; the API above doesn't change.

## 9. Testing

Unit: version arithmetic, conflict mapping from cancellation reasons (each of the three cases), size cap with a
fixture just under / over, gzip round trip incl. Vietnamese text, rate limiter, lost-response case. Integration
with LocalStack (when asked): the real conditional transaction under two concurrent saves: exactly one wins.

## 10. Acceptance criteria

- [ ] Two saves with the same `expectedVersion`: one succeeds, the other gets 211 and nothing is overwritten.
- [ ] A rejected save never changes `version`, `blocks` or `updatedAt`.
- [ ] A 351 KB-compressed document gets 212 with the limit in `extensions`.
- [ ] Saving to a trashed or someone else's page gets 202 / 201.
- [ ] Listing the page tree performs no `page_contents` reads.
