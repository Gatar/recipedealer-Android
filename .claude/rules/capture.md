---
paths:
  - "app/src/main/java/com/gatar/recipedealer/web/**"
  - "app/src/main/java/com/gatar/recipedealer/capture/**"
  - "app/src/main/java/com/gatar/recipedealer/ocr/**"
  - "app/src/main/java/com/gatar/recipedealer/share/**"
  - "app/src/main/java/com/gatar/recipedealer/ui/ManualEntryScreen.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/CaptureDetailScreen.kt"
  - "app/src/main/assets/**"
  - "app/src/androidTest/**"
  - "app/src/test/resources/**"
  - "tools/**"
---

# Capture on the phone (web, text, images, PDF, preview)

## Web capture (§6.3)
`web/WebCapture.kt` (`WebCaptureRunner`): off-screen WebView → 5 s DOM quiet or 15 s hard timeout → extractor →
Cloudflare wait (≤30 s, never OCR the challenge) → consent-wall check → late-content retries every 5 s until 30 s →
OCR fallback (whole-page snapshot, tiled ML Kit, OCR text through `loadText`, fills only missing parts, provenance
`ocr`). Before the OCR snapshot `PageController.hideConsentOverlays` hides cookie / consent dialogs laid over the page
(known CMP containers + fixed/sticky layers about cookies or consent, CSS rule against re-insertion, 700 ms repaint):
aniagotuje's Funding Choices dialog was read instead of the page. `ExtractorMerge` merges JSON-LD → microdata →
plugins → heuristic with the group rule; heuristic notes are dropped next to ingredients and steps from structured
data (allrecipes: they were readers' reviews). Site plugin `kwestiasmaku` (2026-11-24): its microdata has only name,
author, image and rating, so ingredients and steps came from the heuristic and every recipe was `needsReview` on the
server; Drupal fields read with `sections` (groups = `div.wyroznione` labels between the lists). `recipe.language`
comes from the content (`LanguageGuess`), page `lang` only breaks ties. `completeness.bestStage` = strongest stage
that gave ingredients or steps. `BrowserActivity` is the visible WebView (failure notification, background mode off).

Web gotchas:
- Pages with Trusted Types (Gemini) reject `innerHTML` and `DOMParser` – the extractor reports a readability error
  and scans the live body; that error in `diagnostics.errors` is expected.
- Loading the same Gemini share link many times in a row gets throttled (answer stops rendering) – not a bug.
- `WebView.enableSlowWholeDocumentDraw()` is called in `RecipeDealerApp.onCreate` (must precede any WebView).
- Page `lang` is not the content language (AI-chat share pages say `en` for Polish answers).
- Chrome's link share (`text/plain`, URL in EXTRA_TEXT) carries a ~126×126 page-preview PNG in **ClipData** (no
  EXTRA_STREAM). It must not count as a shared file (it turned link shares into 0 % IMAGE captures):
  `ShareRouter.clipDataIsContent`. Shares via `adb am start` never have ClipData – test real-app shapes in
  `ShareFlowTest`.

## Text, images, PDF (§6.4–6.6)
- TEXT: `web/TextSourceExtractor` – `loadText` + `run()` in an off-screen WebView with an empty page (~0.5 s).
- IMAGE: `capture/FileExtractors.kt` – EXIF rotation, ML Kit lines (not blocks), tiles 4096/512 for tall images
  (`ocr/Tiling.kt`, a line belongs to the tile holding its vertical center), wide images subsampled to ≤ 3000 px for
  OCR, JPEG attachments. No on-device structuring (recipe stays empty; backend does it). OCR text of several
  images / pages is joined with `\f`; `lines[].page` is the image / page index.
- PDF: text layer (`PdfRenderer.Page.getTextContents()`, API 35+ or ext S ≥ 13) + OCR of each page at 1600 px on
  white, ≤ 10 pages, original attached as `document-N.pdf`.
- `am start` has no array-of-URI extra: SEND_MULTIPLE is covered by `ShareFlowTest` (instrumented).

## Preview, editing, manual entry (§6.7, D5)
- `capture/RecipeEdits.kt`: `RecipeDraft` (form strings ↔ Recipe, items one per line), `applyEdit` (changed fields →
  provenance `user`, raw untouched, completeness recomputed), `manualCapture` (`MANUAL`, provenance `manual`).
- Editing only while DRAFT / FAILED: a sent capture cannot change (idempotent PUT answers 200 and keeps the old one).
