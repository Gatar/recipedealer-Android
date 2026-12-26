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

Dated history and verification notes: `docs/decisions.md` ("Capture").

## Web capture (§6.3)
`web/WebCapture.kt` (`WebCaptureRunner`): off-screen WebView → 5 s DOM quiet or 15 s hard timeout → extractor →
Cloudflare wait (≤30 s, never OCR the challenge) → consent-wall check → late-content retries every 5 s until 30 s →
OCR fallback (whole-page snapshot, tiled ML Kit, OCR text through `loadText`, fills only missing parts, provenance
`ocr`). Before the OCR snapshot `PageController.hideConsentOverlays` hides cookie / consent dialogs laid over the page
(known CMP containers + fixed/sticky layers about cookies or consent, CSS rule against re-insertion, 700 ms repaint):
aniagotuje's Funding Choices dialog was read instead of the page. `ExtractorMerge` merges JSON-LD → microdata →
plugins → heuristic with the group rule; heuristic notes are dropped next to ingredients and steps from structured
data (allrecipes: they were readers' reviews). Site plugin `kwestiasmaku`: its microdata has only name,
author, image and rating, so ingredients and steps came from the heuristic and every recipe was `needsReview` on the
server; Drupal fields read with `sections` (groups = `div.wyroznione` labels between the lists). `recipe.language`
comes from the content (`LanguageGuess`), page `lang` only breaks ties. `completeness.bestStage` = strongest stage
that gave ingredients or steps. `BrowserActivity` is the visible WebView (failure notification, background mode off).

Web gotchas:
- Pages with Trusted Types (Gemini, YouTube) reject `innerHTML` and `DOMParser`: the extractor creates a `default`
  policy that passes strings through (`allowHtmlStrings`) before Readability (without it `readableText` is empty and the body
  scan glues Gemini's draft answers into one recipe). If the policy is
  refused (`trustedTypes:` in `diagnostics.errors`), it still falls back to the live body.
- Loading the same Gemini share link many times in a row gets throttled (answer stops rendering) – not a bug.
- `WebView.enableSlowWholeDocumentDraw()` is called in `RecipeDealerApp.onCreate` (must precede any WebView).
- Instagram / Facebook reel pages send a mobile WebView on to `instagram://…` / `fb://…`; followed, the capture was
  the "Webpage not available" error page. `PageController.isWebNavigation` keeps the WebView on http(s).
  The page holds the full caption only in `og:title` / `<title>` (FB cuts `og:description` at ~200 chars); the body is
  an "open in app" interstitial (IG) or a cookie dialog over a black player (FB). So for these hosts
  (`SocialCaption`, before the OCR fallback, which is then skipped) the longest cleaned caption goes to `raw.text`
  (the backend's LLM reads it as "Text shared to the app") and, without list markers, through `loadText` + `run()`;
  the title is the caption's first line, provenance `heuristic`. A WEB capture with `raw.text` counts as usable
  (`ResultNotifier`: "Zapisałem opis posta…" instead of the failure). Captions without headings (many Polish ones)
  give no ingredients / steps on the phone; the backend structures them. Do not tune the heuristic to captions.
- Social videos (`SocialMedia`, `SocialPage`, `SocialAudio`): Instagram, Facebook, TikTok, YouTube
  (Shorts, videos, youtu.be). No late-content retries for them. `SocialPage` runs a script in the loaded page and polls
  `window.__rdSocial`. What is said in the video joins the caption in `raw.text` under "Spoken in the video
  (automatic transcript):" (`SocialMedia.rawText`). Only a caption without a transcript goes through the
  heuristic: with a transcript ingredients and steps stay empty, so the server's heuristic step fails and Haiku reads
  caption and transcript together (the server's heuristic also needs ≥ 2 ingredients and steps).
  - Instagram is loaded with `?l=1` (`SocialMedia.loadUrl`): the plain reel page is an "open in the app" screen
    without player data (its player data also loads by script, a `fetch` of the HTML does not have it); `?l=1` has
    the full caption in `og:title` and a DASH manifest with an audio-only track. The capture keeps the address
    without `l=1` (`withoutLoadParam`).
  - Facebook: `<video src>` (progressive MP4, ~8 MB for 34 s). TikTok: ASR subtitles (WebVTT) from the page JSON,
    fetched in the page; the caption from `itemStruct.desc`. YouTube: no stream URLs (SABR); auto-captions need
    the player's token, so the script switches captions on, takes the `/api/timedtext` URL the player requested
    (`performance` entries) and fetches it as `fmt=json3`; title from `videoDetails.title` (descriptions often
    start with a link).
  - Without subtitles: `SocialAudio` downloads the audio / video with the WebView's cookies and UA (≤ 40 MB), keeps
    only the AAC track (`MediaExtractor` → `MediaMuxer`, no re-encoding) and `Transcriber` sends it to
    `POST /v1/transcriptions` (Mistral on the server). Failures (old server 404, 503, offline) only leave a note in
    `diagnostics.notes` (`transcription: …`); the caption alone still makes the capture.
  - Server switch (`settings/ClientSwitches`, `GET /v1/client-config` without a token, read in
    `WebSourceExtractor` before a social URL; 4 s, else the last value per environment, `true` when none):
    `socialVideoMedia` false → `WebCaptureRunner(socialVideoMedia = false)`: Instagram / Facebook skip
    `SocialPage` (caption from the metadata), TikTok / YouTube run it with `withMedia` false (caption and title only,
    no subtitle fetch), no `SocialAudio` / transcription; note `socialMedia: switched off by the server`. It exists
    for a Google Play objection: keep the mechanism (audio, subtitles) out of every store text and policy wording.
  - A social-video capture without ingredients and steps but with `raw.text` counts as usable and is sent like any
    other. Notification "Wysłane – przepis z opisu posta odczyta
    serwer.".
- Page `lang` is not the content language (AI-chat share pages say `en` for Polish answers).
- AI-chat shares (`AiChat`; hosts as the backend's `LlmInputBuilder.sourceKind`): the page script reads
  the turns with `innerText` (buttons such as suggested follow-ups hidden while reading) and the conversation, as
  `User:` / `Assistant:` blocks, replaces `raw.web.readableText` (Readability glued the answers together). ChatGPT
  share pages: `li[data-message-role]` (checked live); the Claude / Gemini selectors are unverified. After more than
  one question the answers may be drafts (user: people work a recipe out with the chat first): ingredients and steps
  stay empty, the capture is sent like any usable one, and the server's LLM
  prompt takes the last complete version plus later changes.
- AI-chat page images (logos, preview cards) are dropped (`WebResult`), so the server gives the recipe a dish sketch.
- Offline share (`capture/NetworkRetry.kt`): a WEB capture that read nothing while the phone has no validated
  internet stays a DRAFT with `waitingForNetwork` and its job (title dropped: it was the browser's "Webpage not
  available"); a notification ("Waiting for internet") and the row say it waits. `NetworkRetryWorker` (CONNECTED
  constraint, retries until the network is validated, also re-scheduled at app start) restarts it through
  `CaptureService.restart`, the same path as "Process again" (in the background the service is refused and the app
  scope reads it); then it is sent as usual.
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
  white, ≤ 10 pages, original attached as `document-N.pdf`. The server refuses a capture with more than 10 pages (PDF
  pages and photos together, 400 `too_many_pages`), so `CaptureLauncher` counts the pages of the
  shared PDFs before anything starts (`PdfRenderer.pageCount` on the content URI; unreadable = 1, as on the server)
  and over 10 returns `Outcome.Refused` → toast "PDF ma 34 strony, najwyżej 10. Udostępnij tylko strony z przepisem."
  (no capture is stored). Images need no check: the extractor keeps the first 10.
- Upload refusals (`Uploader.invalidText`): `too_many_pages` in Polish with the counts from `details`; 413 (also
  `capture_too_large`, JSON part > 1 MiB) "Za duże dla serwera"; 429 `too_many_captures` (household's captures in
  24 h) stays a retry with the WorkManager backoff, shown as "Ponowię: dom wysłał w ciągu doby …".
- `am start` has no array-of-URI extra: SEND_MULTIPLE is covered by `ShareFlowTest` (instrumented).

## In-app sources: "Nowy przepis"
- `ui/NewRecipePicker.kt` (`rememberNewRecipePicker`, held once in `MainActivity`): bottom bar item after "Przepisy"
  (phone and tablet), the "+" in the tablet top bar and the Udostępnienia tab, the phone's "⋮" menu. Items: Wpisz
  ręcznie (manual form), Wybierz zdjęcie (`PickMultipleVisualMedia`, ≤ 10), Wybierz plik PDF / DOCX (`OpenDocument`),
  Zrób zdjęcie (`TakePicture` into `cache/photos/`, deleted after the copy; pages below), Wpisz adres internetowy (prefilled from
  the clipboard only when the system classified the clip as a URL: reading it shows a toast; `normalizeUrl` adds
  `https://`), Podyktuj przepis (below). The gallery item says one recipe at a time (several photos = pages of one
  recipe); a share of several photos says it in its toast. The list scrolls (large fonts).
- Camera pages (`ui/CameraPages.kt`): the camera app returns one photo per launch, so after each one a dialog shows
  the photos so far: "Zrób kolejne zdjęcie" (≤ 10, `Limits.MAX_IMAGES`), remove one, "Gotowe" = one IMAGE capture with
  all of them in order. Only its buttons close it; the list is in `rememberSaveable`, since the system may kill the app
  while the camera is open. The recipe-photo camera (`RecipePhotoPicker`) still takes a single photo.
- Recipe limit: when the household's live recipes (no samples) reach `household.limits.recipes` from `/v1/me`
  (`RecipeDealerApp.checkRecipeLimit`: a full stored limit asks `GET /v1/me` first, 4 s), the picker shows a dialog and `CaptureLauncher` refuses every share with
  "delete a recipe"; the server's `RECIPE_LIMIT_REACHED` stays as the fallback.
- Everything but manual entry goes through `share/CaptureLauncher` (shared with `ShareActivity`): the same routing,
  copy into app storage and service / `BrowserActivity` as a share; `inApp` opens the capture screen even in
  background mode. `share.action` = `app:gallery` / `app:file` / `app:camera` / `app:url`.
- DOCX (`capture/DocxText`, also as a share): `word/document.xml` → text (paragraph = line), sent as a TEXT capture
  with the file name as title; images in it are lost. The old binary `.doc` is not read.

## Dictation: "Podyktuj przepis"
- `ui/DictationScreen.kt` (route `dictate`, `DictationViewModel`) + `capture/Dictation.kt`: RECORD_AUDIO asked on the
  first tap (granted → one more tap starts; already granted → the first tap starts); `DictationRecorder` = MediaRecorder AAC/MP4 mono 32 kHz 64 kbit/s,
  pause / resume, stops at 25 min (server limit 15 MB ≈ 31 min). "Gotowe" → `BackendClient.transcribe` (existing
  `POST /v1/transcriptions`, `language` = device language) → `Dictation.send`: a TEXT capture with an empty recipe and
  only `raw.text` (`Recipe dictated by the user (automatic transcript):` + text; no on-device heuristic), action
  `app:dictation`, `sendAsNew` → the screen polls the upload, then `GET /v1/captures/{id}` every 2 s (≤ 4 min;
  `needs_decision` → NEW for all) → `done`: sync, open the recipe and its editor over it (LLM results are
  `needsReview`, so the editor offers "Zatwierdzam bez zmian"); `needs_attention` → decision screen; slower →
  "dam znać powiadomieniem" (the StatusWorker notifies). Back while recording / transcribing asks first.
- Typical timing: transcription ~4 s, structuring + tags ~15 s, editor after ~20–25 s.
- Testing on the emulator (its microphone hears nothing): a debug build uses `files/dictation-test.m4a` or `.wav`
  instead of the recording when present (`run-as … cp`); macOS `say -v Zosia -o x.wav --file-format=WAVE
  --data-format=LEI16@16000 "…"` makes one (the sandbox has no AAC encoder). Delete it after the test.

## Preview, editing, manual entry (§6.7, D5)
- `capture/RecipeEdits.kt`: `RecipeDraft` (form strings ↔ Recipe, items one per line), `applyEdit` (changed fields →
  provenance `user`, raw untouched, completeness recomputed), `manualCapture` (`MANUAL`, provenance `manual`).
- A capture is not edited on the phone (sent at once, fixed in the recipe editor afterwards); a sent capture cannot change anyway (idempotent PUT answers 200 and keeps the old one).
