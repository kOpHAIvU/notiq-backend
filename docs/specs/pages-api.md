# Spec: Pages API (page tree, favorites, trash, search)

| | |
|---|---|
| Status | Draft for review |
| Repo | `notiq-backend` (this spec) · UI in notiq-viewer: [Sidebar spec](https://github.com/kOpHAIvU/notiq-viewer/blob/production/docs/specs/sidebar.md) |
| Design | [`docs/design/pages-api`](../design/pages-api/README.md) (data model and flows) |
| Related specs | [Page content save](./page-content-save.md) · [Document validation](./document-validation.md) · [Image upload to S3](./image-upload-s3.md) |
| Date | 2026-12-20 |

## 1. Problem

The viewer's sidebar ([spec](https://github.com/kOpHAIvU/notiq-viewer/blob/production/docs/specs/sidebar.md)) shows a tree of pages that users create, nest, reorder, favorite,
trash and search. Today the service only does authentication (`users` table, `auth/`). It needs a pages feature:
storage, GraphQL API, ownership checks and a purge job.

## 2. Goals

1. Store page metadata (not content) so the tree loads without reading documents.
2. Load the tree lazily, one parent at a time, in one query per parent.
3. Move a page with one write, whatever the number of siblings.
4. Every operation is scoped to the signed-in user; another user's page is indistinguishable from a missing one.
5. Trash is recoverable for 30 days, then purged with everything under it.

## 3. Non-goals

- Page content (body): [Page content save](./page-content-save.md).
- Sharing, teams, permissions (open question 2 keeps room for `workspaceId`).
- Content search (phase 2); v1 searches titles.

## 4. Scope change

The `conventions` skill says the service is "authentication only". The PR that implements this spec updates that
line and adds `pages/` to the feature list.

## 5. Data model

### 5.1 Table `pages`

| Attribute | Type | Notes |
|---|---|---|
| `id` (PK) | S | UUID. Sent by the client on create (validated as a UUID) so a retried create is idempotent; the server generates one when absent |
| `ownerId` | S | user id; part of every key condition or filter |
| `parentId` | S | parent id, or `ROOT` |
| `ownerParent` | S | `ownerId#parentId`, GSI key |
| `position` | S | fractional index among siblings (client computes, server validates format: `[0-9A-Za-z]{1,64}`) |
| `title` | S | ≤ 200 chars, `""` = Untitled |
| `titleSearch` | S | lower-case, diacritics stripped (`Normalizer` NFD + remove `\p{M}`, `đ`→`d`) |
| `icon` | M | `{ type: FA \| ASSET, value }` |
| `coverAssetId` | S | optional, see [Image upload](./image-upload-s3.md) |
| `isFavorite` / `favoritedAt` | BOOL / S | |
| `hasChildren` | BOOL | maintained on create, move, trash, restore, delete |
| `fullWidth` | BOOL | page option |
| `trashedAt` / `trashedRootId` | S | set on the trashed page and every descendant; `trashedRootId` = the page the user trashed |
| `lastOpenedAt` | S | set by `markPageOpened` |
| `createdAt` / `updatedAt` | S | ISO-8601 |

GSIs (all `ProjectionType: ALL`, created in `localstack/init-dynamodb.sh`):

| Index | PK | SK | Used by |
|---|---|---|---|
| `byParent` | `ownerParent` | `position` | `pages(parentId)`, sibling lookups, subtree walks |
| `byOwnerUpdated` | `ownerId` | `updatedAt` | `recentPages`, `searchPages` |
| `byOwnerTrashed` (sparse) | `ownerId` | `trashedAt` | `trashedPages`, purge job |
| `byOwnerFavorite` (sparse, `favoritedAt` only set when favorite) | `ownerId` | `favoritedAt` | `favorites` |

### 5.2 Package

`com.pdfdesk.service.pages`: `graphql/PageResolver`, `service/PageService`, `service/PageTreeService`
(move, trash, restore, subtree walks), `repository/PageRepository`, `model/Page`, `model/PageIcon`,
`dto/*` records, `exception/PageException` with `PageErrorCode`, `job/TrashPurgeJob`.

## 6. GraphQL

`src/main/resources/graphql/pages.graphqls`:

```graphql
enum PageIconType { FA ASSET }
type PageIcon { type: PageIconType!, value: String! }
type PageRef { id: ID!, title: String! }

type Page {
  id: ID!
  parentId: ID
  position: String!
  title: String!
  icon: PageIcon
  coverUrl: String          # resolved via assets, see image-upload-s3 spec
  isFavorite: Boolean!
  hasChildren: Boolean!
  fullWidth: Boolean!
  trashedAt: String
  ancestors: [PageRef!]!     # root first; @SchemaMapping, only loaded when asked
  updatedAt: String!
}

input CreatePageInput { id: ID, parentId: ID, position: String!, title: String }
input UpdatePageInput { title: String, icon: PageIconInput, coverAssetId: ID, isFavorite: Boolean, fullWidth: Boolean }
input PageIconInput { type: PageIconType!, value: String! }

extend type Query {
  pages(parentId: ID): [Page!]!                       # null = root, trashed excluded
  page(id: ID!): Page                                 # includes trashed (viewer shows the banner)
  favorites: [Page!]!
  recentPages(limit: Int = 8): [Page!]!
  searchPages(query: String!, limit: Int = 20): [Page!]!
  trashedPages: [Page!]!                              # trashed roots only
}

extend type Mutation {
  createPage(input: CreatePageInput!): Page!
  updatePage(id: ID!, input: UpdatePageInput!): Page!
  movePage(id: ID!, parentId: ID, position: String!): Page!
  duplicatePage(id: ID!): Page!
  markPageOpened(id: ID!): Boolean!
  trashPage(id: ID!): Page!
  restorePage(id: ID!): Page!
  deletePageForever(id: ID!): Boolean!
}
```

## 7. Behaviour

| Operation | Rules |
|---|---|
| `createPage` | Parent must exist, be the caller's and not be trashed. Same `id` already the caller's → return it (idempotent); someone else's → `PAGE_NOT_FOUND`. Sets parent's `hasChildren=true`. Creates the empty `page_contents` item ([Page content save](./page-content-save.md)) in the same `TransactWriteItems`. |
| `updatePage` | Partial update, last write wins. `title` trimmed, newlines removed, ≤ 200 → else `PAGE_TITLE_TOO_LONG`. `isFavorite` sets / removes `favoritedAt`. `coverAssetId` / icon asset must be the caller's ready asset. |
| `movePage` | Target parent can't be the page or a descendant (walk `ancestors` of the target, ≤ 50 levels) → `INVALID_MOVE`. One write to the page; update old parent's `hasChildren` (query `byParent` limit 1) and new parent's. If `position` is longer than 50 chars, rebalance that parent's children in one batch. |
| `duplicatePage` | New page "<title> (copy)", same parent, position right after the original, content copied, asset ids reused (assets are not copied). Children are not duplicated in v1. |
| `trashPage` | Sets `trashedAt` + `trashedRootId` on the page and all descendants (BFS via `byParent`, `BatchWriteItem` 25 at a time), updates parent's `hasChildren` to count only non-trashed children. |
| `restorePage` | Only on a trashed root. Clears both fields on every page with that `trashedRootId`. If the old parent is gone or trashed, the page moves to `ROOT` (response `parentId` tells the viewer). |
| `deletePageForever` | Only on a trashed root. Deletes descendants first, then the page: `pages`, `page_contents` and their assets (see [Image upload](./image-upload-s3.md) §8). |
| `searchPages` | Normalise the query like `titleSearch`; query `byOwnerUpdated` (newest first) with `contains(titleSearch, :q)` and `attribute_not_exists(trashedAt)`, stop at `limit` hits or 1000 items read. |
| `ancestors` | Follow `parentId` with `BatchGetItem` per level, max 50 levels. |

Errors: `PageException(PageErrorCode)`, mapped in `GlobalGraphQLExceptionHandler` like `AuthException`
(`extensions.code` = the number):

| Code | Name | When |
|---|---|---|
| 201 | `PAGE_NOT_FOUND` | missing, or not the caller's (never "forbidden") |
| 202 | `PAGE_IN_TRASH` | writing to a trashed page, creating under one |
| 203 | `INVALID_MOVE` | into itself or a descendant |
| 204 | `PAGE_TITLE_TOO_LONG` | > 200 chars |
| 205 | `PAGE_NOT_TRASHED` | restore / delete forever on a page that isn't a trashed root |
| 206 | `INVALID_POSITION` | bad position format |

The viewer maps each to a translated message in `src/constants/` (same as `authErrors.ts`).

## 8. Trash purge job

`TrashPurgeJob`, `@Scheduled(cron = "${pages.trash.purge-cron:0 30 3 * * *}")`: for each owner partition in
`byOwnerTrashed` with `trashedAt < now − pages.trash.retention` (default `30d`), run `deletePageForever` on the
trashed root. Needs `@EnableScheduling`. Logs counts, never titles. A run is idempotent, so two instances running
it at once only waste work (ShedLock if we ever scale out).

New config (documented in README and `.env.example`): `PAGES_TRASH_RETENTION` (`30d`), `PAGES_TRASH_PURGE_CRON`.

## 9. Testing

Unit (default, mocks for the repository): idempotent create, ownership (another user's id → 201 on every
operation), `INVALID_MOVE` on self / descendant, `hasChildren` maintenance on create / move / trash / restore,
restore to `ROOT` when the parent is gone, title normalisation incl. Vietnamese, position validation and
rebalancing, purge cut-off. Integration with LocalStack (only when asked, needs Docker): GSIs and the
`TransactWriteItems` on create.

## 10. Acceptance criteria

- [ ] `pages(parentId)` returns children in `position` order with one DynamoDB query.
- [ ] A move writes one page item (plus at most two parents' `hasChildren`).
- [ ] Every query and mutation returns 201 for another user's page.
- [ ] Trash → restore returns the whole subtree; delete forever leaves no `pages`, `page_contents` or asset rows.
- [ ] Search finds "Tiêu đề" for "tieu de".
- [ ] New tables and GSIs exist in `localstack/init-dynamodb.sh`; `./mvnw verify` passes.

## 11. Open questions

1. Max depth: unlimited (Notion) or a cap (e.g. 10) so `ancestors` and move checks stay cheap?
2. Add `workspaceId` to the keys now (always the personal workspace) to avoid a migration when teams arrive?
   Recommendation: yes, `ownerParent` becomes `workspaceId#parentId`.
