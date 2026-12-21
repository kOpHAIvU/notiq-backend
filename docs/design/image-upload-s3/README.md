# Design: Image upload to S3

Pipeline and data model for [the spec](../../specs/image-upload-s3.md). The image block states the user sees are
in notiq-viewer's `docs/design/image-upload` and on the live canvas: [Notiq workspace & editor wireframe](https://claude.ai/artifact/6baLGa3ZsFDEZq8YZnvbw6) (artboard 2).

## Upload

```mermaid
sequenceDiagram
  participant V as Viewer
  participant A as notiq-backend
  participant D as DynamoDB
  participant S as S3 (private)
  V->>V: check type and size
  V->>A: createImageUpload(pageId, purpose, fileName, contentType, size)
  A->>D: page owned, not trashed, rate limit
  A->>D: PutItem Asset{PENDING, key}
  A-->>V: {uploadId, url, fields} (POST policy, 5 min)
  V->>S: multipart POST (XHR with progress)
  S-->>V: 204 (or 403 if size/type break the policy)
  V->>A: completeImageUpload(uploadId)
  A->>S: HeadObject + GetObject bytes 0-31
  alt matches declared type and size
    A->>S: PutObjectTagging status=ready
    A->>D: Asset READY, width, height
    A-->>V: Asset{id}
    V->>V: block url = notiq-asset://id
  else mismatch
    A->>S: DeleteObject
    A-->>V: 304 UPLOAD_VERIFY_FAILED
  end
```

## Display

```mermaid
sequenceDiagram
  participant V as Viewer (resolveFileUrl)
  participant A as notiq-backend
  participant S as S3
  V->>A: assetUrls([id1, id2, …]) one batch per page load
  A-->>V: presigned GET URLs (1 h), others' ids omitted
  V->>S: GET image
```

## Cleanup

```mermaid
flowchart LR
  P["POST never completed"] -->|tag status=pending| L["S3 lifecycle: expire after 1 day"]
  P -->|Asset PENDING row| J["daily job deletes rows > 1 day"]
  DF["deletePageForever / trash purge"] --> C["byPage query → DeleteObjects + delete rows"]
```
