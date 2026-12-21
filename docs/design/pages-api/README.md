# Design: Pages API

Data model and flows for [the spec](../../specs/pages-api.md). The UI that drives it (sidebar, page tree, trash,
search) is wireframed in notiq-viewer's `docs/design/sidebar` and on the live canvas: [Notiq workspace & editor wireframe](https://claude.ai/artifact/6baLGa3ZsFDEZq8YZnvbw6).

## Data model

```mermaid
erDiagram
  users ||--o{ pages : owns
  pages ||--o{ pages : "parent of"
  pages ||--|| page_contents : "body (page-content-save spec)"
  pages ||--o{ assets : "images (image-upload-s3 spec)"
  pages {
    S id PK
    S ownerId
    S parentId "ROOT or page id"
    S ownerParent "GSI byParent PK"
    S position "fractional index, GSI byParent SK"
    S title
    S titleSearch "normalised"
    BOOL hasChildren
    BOOL isFavorite
    S favoritedAt "GSI byOwnerFavorite"
    S trashedAt "GSI byOwnerTrashed"
    S trashedRootId
    S updatedAt "GSI byOwnerUpdated"
  }
```

## Move a page (drag and drop)

```mermaid
sequenceDiagram
  participant V as Viewer
  participant R as PageResolver
  participant S as PageTreeService
  participant D as DynamoDB
  V->>V: position = generateKeyBetween(prev, next)
  V->>R: movePage(id, parentId, position)
  R->>S: move(user, id, parentId, position)
  S->>D: BatchGetItem ancestors of target parent
  alt target is the page or a descendant
    S-->>V: error 203 INVALID_MOVE
  else ok
    S->>D: UpdateItem page (parentId, ownerParent, position)
    S->>D: Query byParent(old parent) limit 1 → update hasChildren
    S->>D: UpdateItem new parent hasChildren = true
    S-->>V: Page
  end
```

## Trash lifecycle

```mermaid
stateDiagram-v2
  [*] --> Active: createPage
  Active --> Trashed: trashPage (page + descendants, trashedRootId)
  Trashed --> Active: restorePage (parent gone → ROOT)
  Trashed --> Deleted: deletePageForever
  Trashed --> Deleted: TrashPurgeJob after 30 days
  Deleted --> [*]: pages, page_contents, assets and S3 objects removed
```
