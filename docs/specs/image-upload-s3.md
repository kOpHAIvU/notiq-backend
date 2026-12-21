# Spec: Image upload to S3 (presigning, verification, assets)

| | |
|---|---|
| Status | Draft for review |
| Repo | `notiq-backend` (this spec) · upload UI in notiq-viewer: [Image upload spec](https://github.com/kOpHAIvU/notiq-viewer/blob/production/docs/specs/image-upload.md) |
| Design | [`docs/design/image-upload-s3`](../design/image-upload-s3/README.md) (upload pipeline) |
| Related specs | [Pages API](./pages-api.md) (covers, icons, delete forever) · [Document validation](./document-validation.md) (`notiq-asset://` URLs) |
| Date | 2026-12-20 |

## 1. Problem

Pages need images. Sending bytes through GraphQL would tie up the app and break progress bars; public S3 URLs in
documents would leak private images. The backend has to let the browser upload straight to S3 while S3 itself
enforces the limits, verify what arrived, and hand out short-lived URLs only to the owner.

## 2. Goals

1. The API never receives image bytes.
2. Size and type are enforced by S3 (upload policy), then verified by the server.
3. The bucket is private; display URLs expire.
4. Abandoned uploads and deleted pages leave no objects behind.
5. Works the same on LocalStack and AWS.

## 3. Non-goals

- Non-image files, thumbnails / resizing (phase 2), copying "embed link" images into S3, per-user quotas (open
  question).

## 4. Flow

```
Browser                          notiq-backend                          S3 (private)
  │── createImageUpload ────────▶│ owner & page checks, type, size, rate │
  │                              │ Asset{pending}; sign POST policy      │
  │◀── {uploadId, url, fields} ──│                                       │
  │── multipart POST ─────────────────────────────────────────────────────▶│ policy enforced
  │◀──────────────────────────────────────────────────────── 204 ──────────│
  │── completeImageUpload ──────▶│ HeadObject, magic bytes, w × h,       │
  │◀── Asset{id,width,height} ───│ tag status=ready, Asset{ready}        │
  │── assetUrls([ids]) ─────────▶│ owner check, presigned GET (1 h)      │
```

**Presigned POST, not PUT**: a POST policy makes S3 check `content-length-range` and the exact `Content-Type`; a
presigned PUT can't cap size. AWS SDK for Java v2 has no POST-policy presigner, so we add
`S3PostPolicySigner` (~100 lines: policy JSON → base64 → SigV4 signing key → HMAC-SHA256), unit-tested against the
example in AWS's "Signature calculations for POST" docs.

## 5. Package and dependencies

`com.pdfdesk.service.assets`: `graphql/AssetResolver`, `service/UploadService`, `service/AssetUrlService`,
`service/AssetCleanupService`, `storage/S3PostPolicySigner`, `storage/ImageSniffer` (magic bytes + dimensions,
walking JPEG markers; reads 64 KB, then 1 MB for a JPEG with more metadata than that), `repository/AssetRepository`,
`model/Asset`, `exception/UploadException` + `UploadErrorCode`. `config/S3Config` builds `S3Client` and
`S3Presigner` (endpoint override + path-style from config).

New dependency: `software.amazon.awssdk:s3` (same BOM as DynamoDB).

## 6. Data model: table `assets`

| Attribute | Type | Notes |
|---|---|---|
| `id` (PK) | S | UUID, also the `uploadId` |
| `ownerId`, `pageId` | S | |
| `purpose` | S | `BLOCK` \| `COVER` \| `ICON` |
| `key` | S | `u/{ownerId}/p/{pageId}/{id}.{ext}` |
| `fileName` | S | original name (≤ 255, for Download), never used in the key |
| `contentType` | S | declared, then confirmed by sniffing |
| `size`, `width`, `height` | N | |
| `status` | S | `PENDING` \| `READY` |
| `createdAt` | S | |

GSI `byPage` (PK `pageId`) for deletes; GSI `byStatusCreated` (sparse on `pendingSince`) for cleaning up
pending rows. Added to `localstack/init-dynamodb.sh`.

## 7. GraphQL

`src/main/resources/graphql/assets.graphqls`:

```graphql
enum AssetPurpose { BLOCK COVER ICON }

input CreateImageUploadInput { pageId: ID!, purpose: AssetPurpose!, fileName: String!, contentType: String!, size: Int! }

type ImageUpload { uploadId: ID!, url: String!, fields: JSON!, expiresAt: String! }
type Asset { id: ID!, width: Int!, height: Int!, contentType: String! }
type AssetUrl { id: ID!, url: String!, expiresAt: String! }

extend type Query    { assetUrls(ids: [ID!]!): [AssetUrl!]! }   # ≤ 100 ids; unknown / not owned omitted
extend type Mutation {
  createImageUpload(input: CreateImageUploadInput!): ImageUpload!
  completeImageUpload(uploadId: ID!): Asset!
}
```

| Step | Rules |
|---|---|
| `createImageUpload` | Page is the caller's and not trashed (`PageErrorCode` 201/202). Type in `image/png`, `image/jpeg`, `image/gif`, `image/webp` (SVG and HEIC refused). `1 ≤ size ≤ upload.max-image-bytes`. Per-user limit 60/hour. Policy: exact `key`, `Content-Type` eq, `content-length-range` `[1, size]`, `tagging` (the form field; S3 ignores `x-amz-tagging` in a POST) = `<Tagging><TagSet><Tag><Key>status</Key><Value>pending</Value></Tag></TagSet></Tagging>`, `x-amz-server-side-encryption` = `AES256`, expiry `upload.url-ttl`. `url` uses `S3_PUBLIC_ENDPOINT` when set. |
| `completeImageUpload` | Asset is the caller's and `PENDING`. `HeadObject`: exists, `ContentLength` ≤ declared, `ContentType` matches. `GetObject` range: sniffed type matches; read dimensions (reject > 12 000 px a side). Mismatch → delete the object, `UPLOAD_VERIFY_FAILED`. Success → `PutObjectTagging status=ready`, asset `READY`. Calling it twice returns the same asset. |
| `assetUrls` | `BatchGetItem`, keep caller's `READY` assets, presign GET with `responseContentType` = stored type and `responseContentDisposition` = `inline`, TTL `upload.asset-url-ttl`. |

Errors (`UploadErrorCode`, mapped in `GlobalGraphQLExceptionHandler`):

| Code | Name | When |
|---|---|---|
| 301 | `UPLOAD_TYPE_NOT_ALLOWED` | type not in the allow-list (`extensions.allowed`) |
| 302 | `UPLOAD_TOO_LARGE` | over the limit (`extensions.limitBytes`) |
| 303 | `UPLOAD_NOT_FOUND` | unknown, someone else's, or already cleaned up |
| 304 | `UPLOAD_VERIFY_FAILED` | object missing or not what was declared |
| 305 | `UPLOAD_RATE_LIMITED` | over 60/hour (`extensions.retryAfterSeconds`) |

## 8. Cleanup

- **Abandoned uploads**: bucket lifecycle rule expires objects tagged `status=pending` after 1 day; the daily job
  (same scheduler as the trash purge in [Pages API](./pages-api.md) §8) deletes `PENDING` rows older than 1 day.
- **Delete forever / trash purge**: `AssetCleanupService.deleteForPage(pageId)` queries `byPage`, calls
  `DeleteObjects` (≤ 1000 keys per call) then deletes the rows. Called by `deletePageForever`.
- **Duplicated pages** share their images with the original. `duplicatePage` stamps the original's
  `assetsSharedAt`, and `deleteForPage` keeps images uploaded before that, so the copy never loses them. They stay
  until the phase 2 sweep.
- Removing an image block does **not** delete its object (undo, other tabs, history). Phase 2: weekly sweep of
  `READY` assets unreferenced for 30 days.

## 9. Configuration

`application.yml`:

```yaml
storage:
  s3:
    bucket: ${S3_BUCKET:notiq-assets-local}
    endpoint: ${AWS_ENDPOINT_URL_S3:}          # empty = AWS default
    public-endpoint: ${S3_PUBLIC_ENDPOINT:}    # host the browser can reach; empty in AWS
    force-path-style: ${S3_FORCE_PATH_STYLE:false}
upload:
  max-image-bytes: ${UPLOAD_MAX_IMAGE_BYTES:10485760}
  url-ttl: ${UPLOAD_URL_TTL:5m}
  asset-url-ttl: ${ASSET_URL_TTL:1h}
```

These are the variables already listed (commented out) in `.env.example`; the implementing PR uncomments them and
documents them in the README.

## 10. Local development (LocalStack)

- `docker-compose.yml`: LocalStack `SERVICES: dynamodb,s3`; app gets `AWS_ENDPOINT_URL_S3=http://localstack:4566`,
  `S3_PUBLIC_ENDPOINT=http://localhost:4566`, `S3_FORCE_PATH_STYLE=true`.
- New `localstack/init-s3.sh`, mounted like `init-dynamodb.sh`: create the bucket, Block Public Access, CORS
  (`POST`, `GET` from `http://localhost:3000`, expose `ETag`) and the pending-tag lifecycle rule.
- AWS: the same bucket settings in infrastructure code; the app's role needs `s3:PutObject` (for presigning),
  `s3:GetObject`, `s3:DeleteObject`, `s3:PutObjectTagging` on `arn:aws:s3:::<bucket>/u/*` and nothing else.

## 11. Security

- The server chooses the key; the client never names a path.
- Declared type and size are re-checked against the stored object; magic bytes stop a renamed HTML/SVG.
- Display URLs force `Content-Type` and `inline`; SVG is never accepted, so no script runs from the bucket.
- No AWS credentials reach the browser: only a 5-minute policy for one key and 1-hour GET URLs.
- Logs carry asset ids and sizes, never file names or URLs (they contain signatures).

## 12. Testing

Unit: `S3PostPolicySigner` against AWS's example; policy fields (key, type, range, tagging, SSE, expiry);
`ImageSniffer` with real PNG / JPEG / GIF / WebP fixtures and renamed HTML / SVG / HEIC; `complete` for each
failure case and idempotency; `assetUrls` drops other users' ids; rate limit. Integration with LocalStack (when
asked): full create → POST → complete; S3 refuses a POST larger than the policy; delete-forever removes objects.

## 13. Acceptance criteria

- [ ] No GraphQL request carries image bytes.
- [ ] S3 refuses a POST bigger than the declared size or with another `Content-Type`.
- [ ] A PNG renamed from HTML fails with 304 and its object is deleted.
- [ ] The bucket has no public access; GET URLs expire after the configured TTL.
- [ ] Pending objects disappear within a day; deleting a page forever deletes all its objects and rows.
- [ ] `docker compose up` gives a working upload flow against LocalStack with no manual steps.

## 14. Open questions

1. Generate a 1600 px WebP display variant now or in phase 2?
2. Per-user storage quota (e.g. 1 GB)? Needs a usage counter on the user item.
