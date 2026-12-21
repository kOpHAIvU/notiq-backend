# Spec: Document validation and sanitising

| | |
|---|---|
| Status | Draft for review |
| Repo | `notiq-backend` (this spec) · editor in notiq-viewer: [Block editor spec](https://github.com/kOpHAIvU/notiq-viewer/blob/production/docs/specs/block-editor.md) |
| Design | [`docs/design/document-validation`](../design/document-validation/README.md) (validation pipeline) |
| Related specs | [Page content save](./page-content-save.md) (calls this) · [Image upload to S3](./image-upload-s3.md) (asset URLs) |
| Date | 2026-12-20 |

## 1. Problem

The viewer's BlockNote editor ([spec](https://github.com/kOpHAIvU/notiq-viewer/blob/production/docs/specs/block-editor.md)) sends the page as JSON. The server can't trust it: a
modified client could store `javascript:` links, enormous or deeply nested documents, or block types the editor
can't render, and every other user who later sees the page (once sharing exists) would load it.

## 2. Goals

1. Only well-formed documents of known block types are stored.
2. Unsafe URLs are removed, not just rejected, so one bad link doesn't block a whole save.
3. Limits on size, depth and count protect storage and the editor.
4. A format version is stored so documents can be migrated when BlockNote changes.

## 3. Non-goals

- Rendering, HTML conversion or search indexing of content.
- Checking that referenced assets exist on every save (done lazily when URLs are resolved; see
  [Image upload](./image-upload-s3.md) §7).

## 4. Document format

BlockNote `Block[]`; each block:

```json
{ "id": "string", "type": "paragraph", "props": { ... }, "content": [ inline... ] | { table } | [], "children": [ Block... ] }
```

Inline content: `{ "type": "text", "text": "...", "styles": { "bold": true, ... } }` or
`{ "type": "link", "href": "...", "content": [ text... ] }`.

The shapes are those of BlockNote 0.58, the version the viewer's spec pins. `divider` and `image` have no `content`
key (`JSON.stringify` drops `undefined`). A table's content is
`{ "type": "tableContent", "columnWidths": [ number | null ], "headerRows"?, "headerCols"?, "rows": [ { "cells": [ ... ] } ] }`,
where a cell is an inline array or `{ "type": "tableCell", "content": [ inline... ], "props": { ... } }`.

## 5. Rules

`DocumentValidator` in `com.pdfdesk.service.content.validation`, Jackson tree walk, no BlockNote dependency.

| Rule | Value | On failure |
|---|---|---|
| Top level | JSON array | `INVALID_DOCUMENT` |
| Block keys | `id` (string ≤ 64), `type`, `props` (object), `content`, `children` (array), all required except `content` on `divider` and `image` (absent or `[]`); unknown keys dropped, also inside inline content and tables | `INVALID_DOCUMENT` |
| Block types | `paragraph`, `heading`, `bulletListItem`, `numberedListItem`, `checkListItem`, `toggleListItem`, `quote`, `codeBlock`, `divider`, `callout`, `table`, `image` | `INVALID_DOCUMENT` with `extensions.blockType` |
| Props | allow-list per type (see below); unknown props dropped; strings ≤ 2 000 chars | value dropped |
| Inline styles | `bold`, `italic`, `underline`, `strike`, `code`, `textColor`, `backgroundColor` (colour names from BlockNote's palette only); none in a `codeBlock`, which is plain text, so its links become text too | style dropped |
| URLs (`image.props.url`, `link.href`) | `notiq-asset://<uuid>` or `https://…` (≤ 2 048 chars, parsed by `java.net.URI`); `mailto:` also for links | image url set to `""`; link turned into plain text. An image url that is already `""` (no image yet) is valid and not counted |
| Depth | ≤ 20 levels of `children` below the top-level blocks (top level = 0); checked before going into a level | `DOCUMENT_TOO_DEEP` |
| Count | ≤ 10 000 blocks, nested ones included | `DOCUMENT_TOO_LARGE` |
| Text | ≤ 1 000 000 characters of inline text in total, in UTF-16 units like JavaScript's `length`; props and URLs have their own limits | `DOCUMENT_TOO_LARGE` |
| Asset ids | `notiq-asset://` ids must be UUIDs; ownership is not checked here | url set to `""` |

Props kept per type. *Text props* are `backgroundColor`, `textColor` (palette names: `default`, `gray`, `brown`, `red`,
`orange`, `yellow`, `green`, `blue`, `purple`, `pink`) and `textAlignment` (`left`, `center`, `right`, `justify`).

| Type | Props |
|---|---|
| `paragraph`, `bulletListItem`, `toggleListItem`, `callout` | text props |
| `heading` | text props, `level` 1–3, `isToggleable` boolean |
| `numberedListItem` | text props, `start` integer |
| `checkListItem` | text props, `checked` boolean |
| `quote` | `backgroundColor`, `textColor` |
| `codeBlock` | `language` ≤ 32 |
| `divider` | none |
| `table` | `textColor`; `headerRows` / `headerCols` 0–1 000; `columnWidths` > 0 and ≤ 100 000, an invalid one becomes `null` |
| table cell | text props, `colspan` and `rowspan` 1–1 000 (a huge span could freeze the editor) |
| `image` | `url`, `caption`, `name`, `previewWidth` > 0 and ≤ 100 000, `textAlignment`, `backgroundColor` |

`callout` is the viewer's own block and its props aren't specified yet. A prop it adds later must be added here first,
or it is dropped on save.

The validator returns the **sanitised** tree, which is what gets stored, and the number of removed values. `savePageContent`
([Page content save](./page-content-save.md)) tells the viewer that number (`extensions.sanitised`) so it can reload the document if needed.

`schemaVersion` (stored in `page_contents`) starts at `1`. When an upgrade changes the format, a
`DocumentMigrator` upgrades older versions on read and the next save stores the new version.

## 6. Errors

Added to `ContentErrorCode` ([Page content save](./page-content-save.md) §7):

| Code | Name | When |
|---|---|---|
| 221 | `INVALID_DOCUMENT` | malformed structure or unknown block type (`extensions.blockType`, cut to 64 characters) |
| 222 | `DOCUMENT_TOO_DEEP` | > 20 levels |
| 223 | `DOCUMENT_TOO_LARGE` | > 10 000 blocks or > 1 M characters |

## 7. Testing

Unit, table-driven: every block type with valid and invalid props; `javascript:`, `data:`, `blob:`,
`JaVaScRiPt:` with whitespace, protocol-relative `//evil`, over-long URLs; unknown keys / props / styles dropped;
depth and count limits at the boundary; Vietnamese text and emoji survive untouched; a real document exported from
the viewer passes unchanged (fixture kept in `src/test/resources/documents/`). The viewer has no editor yet, so
`realistic-document.json` is hand-written in BlockNote 0.58's export shape; replace it with a real export once there
is one.

## 8. Acceptance criteria

- [ ] A document with a `javascript:` link is stored with the link turned into text.
- [ ] Unknown block types are refused with 221 and the type named.
- [ ] A real BlockNote document from the viewer round-trips byte-for-byte (after normalised key order).
- [ ] Validation of a 2 000-block document takes < 20 ms (unit benchmark).
