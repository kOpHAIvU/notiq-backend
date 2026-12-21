# Design: Document validation

Pipeline for [the spec](../../specs/document-validation.md). The editor that produces the documents is wireframed in
notiq-viewer's `docs/design/block-editor` and on the live canvas: [Notiq workspace & editor wireframe](https://claude.ai/artifact/6baLGa3ZsFDEZq8YZnvbw6) (artboard 1).

```mermaid
flowchart TD
  A["blocks JSON from savePageContent"] --> B{"array?"}
  B -->|no| E1["221 INVALID_DOCUMENT"]
  B -->|yes| C["walk blocks depth-first"]
  C --> D{"known type and required keys?"}
  D -->|no| E1
  D -->|yes| F["drop unknown keys, props, styles"]
  F --> G{"URL safe? notiq-asset:// or https://"}
  G -->|no| H["image url = empty / link → plain text, count removed values"]
  G -->|yes| I["keep"]
  H --> J{"depth ≤ 20, blocks ≤ 10 000, text ≤ 1 M chars"}
  I --> J
  J -->|depth| E2["222 DOCUMENT_TOO_DEEP"]
  J -->|size| E3["223 DOCUMENT_TOO_LARGE"]
  J -->|ok| K["sanitised blocks → gzip → page_contents"]
```
