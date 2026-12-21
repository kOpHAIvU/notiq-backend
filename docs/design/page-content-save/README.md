# Design: Page content save

Flows for [the spec](../../specs/page-content-save.md). The save status and conflict dialog the user sees are in
notiq-viewer's `docs/design/autosave` and on the live canvas: [Notiq workspace & editor wireframe](https://claude.ai/artifact/6baLGa3ZsFDEZq8YZnvbw6) (artboard 2).

## Save

```mermaid
sequenceDiagram
  participant V as Viewer (usePageAutosave)
  participant R as ContentResolver
  participant S as PageContentService
  participant X as DocumentValidator
  participant D as DynamoDB
  V->>R: savePageContent(id, expectedVersion=7, blocks)
  R->>S: save(user, id, 7, blocks)
  S->>X: validate + sanitise
  X-->>S: clean blocks (or 221/222/223)
  S->>S: gzip, check ≤ 350 KB (else 212)
  S->>D: TransactWriteItems: page_contents version=7→8 if ownerId=me AND version=7, plus pages.updatedAt if not trashed
  alt success
    S-->>V: {version: 8, updatedAt}
  else pages condition failed (even if both did)
    S-->>V: 201 PAGE_NOT_FOUND or 202 PAGE_IN_TRASH
  else only page_contents condition failed
    S-->>V: 211 PAGE_VERSION_CONFLICT {currentVersion}
  else TransactionConflict
    S->>D: same transaction again, up to 5 attempts
  end
```

## Two tabs, one page

```mermaid
sequenceDiagram
  participant A as Tab A
  participant B as Tab B
  participant API as notiq-backend
  A->>API: save(expected 3)
  API-->>A: version 4
  B->>API: save(expected 3)
  API-->>B: 211 conflict, currentVersion 4
  B->>B: stop autosave, keep draft, show conflict dialog
```
