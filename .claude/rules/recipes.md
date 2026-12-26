---
paths:
  - "app/src/main/java/com/gatar/recipedealer/recipes/**"
  - "app/src/main/java/com/gatar/recipedealer/ui/RecipeScreens.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/RecipeEditScreens.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/RecipeEditor.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/RecipePhotoPicker.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/ManualEntryScreen.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/TabletRecipeView.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/AiChip.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/TagScreens.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/SettingsScreen.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/theme/**"
  - "app/src/main/java/com/gatar/recipedealer/MainActivity.kt"
---

# Recipes: sync, search, editing, tags, photos, look

Dated history and minimum backend versions: `docs/decisions.md` ("Recipes").

## Sync, search, editing (RecipeDealerBE)
- The recipe list reads only `RecipeCache` (works offline). Search: `GET /v1/recipes/search`, offline / while
  loading `LocalSearch` (words in title or ingredients, diacritics ignored, no typo tolerance).
- List order: "Najnowsze" = date added, the default; the feed has no `createdAt`, so it sorts by
  `recipeId` (server UUIDv7, made at creation; `updatedAt` moves on tags, thumbnails, translations). Toggle "A–Z".
- List layout: `listColumns` setting, icon left of the sort button cycles list → grid 1 → 2
  (→ 3 only on a wide screen, `WIDE_SCREEN_DP`) → list. Never chosen (pref absent, null) = the widest grid: 2 on a
  phone, 3 on a tablet (from 2.9.0; installs that saved settings before keep their stored value, mostly 0 = list).
  Grid cards: photo (3:2 in one column, square otherwise) and the title only.
- Editing is online only: `RecipeEditSession` (GET head → POST lock → heartbeat every 2 min → POST revision with
  `Lock-Id` + `If-Match`, or DELETE recipe, or release). `RecipeEditViewModel.onCleared` releases the lock on back /
  cancel; after a killed app the same phone takes its own lock over (new lease, backend from 2026-12-17); other
  phones wait for the 5 min lease. Opening the detail fetches the recipe without the ETag (the lock is not part of
  it, a 304 hid a new lock); it re-fetches a locked recipe every 20 s (`LOCK_RECHECK_MS`) and hides
  the "Edytuje…" banner once the lease has expired; the sync keeps a cached lock only for the same head.
  412 / lost lock keep the form text. Applying a revision / machine proposal = editor prefilled with it.
- "Zatwierdzam bez zmian" (editor, `RecipeDraft.sameContentAs`) sends the normal save. Content equal to a head that
  `needsReview` gives 201 with a new USER head without `needsReview`; equal content otherwise gives 200 (no revision).
- ETag is built from `headRevisionId` (`etagOf`), never taken from the header: Caddy's `encode gzip` rewrites it to
  `"<id>-gzip"` and the backend then answers 412 to `If-Match`.
- Web recipes have `thumbnailBlob` (server copy of `images[0]`): the app shows the blob first, the `images[0]` URL
  only as a fallback (`recipeImage`).
- `thumbnailKind` `generated` (backend: a default dish sketch, the recipe has no photo; absent = photo) →
  `CachedRecipe.thumbnailGenerated` → `AiChip` ("✦ AI", semi-transparent, bottom-right, tooltip and
  `contentDescription` "Ilustracja wygenerowana przez AI") on cards, rows and the detail photo. Such a recipe has
  "Zgłoś ilustrację" in the detail footer (Google Play: AI content reportable in the app): dialog with an optional
  comment (≤ 500) → `POST /v1/recipes/{id}/dish-image/report` (`reportDishImage`), note "Dziękujemy, sprawdzimy
  zgłoszenie."; 409 `no_dish_image`, 429 `too_many_reports`, missing route have their own notes. Preview mode / a
  bundled sample: the account gate. Preview mode: the 4
  bundled samples get the same sketches (`assets/samples/images/`, byte-identical to the backend catalog, stored in
  `ImageCache` under their SHA-256 by `seedSamples`, so the server's sample copy hits the cache after a login).

## Look
- Color theme: setting `colorTheme`, a select in Settings applied at once. SYSTEM = the original
  look (Material You from the wallpaper, system light / dark); LIGHT / DARK (sage green) and KITCHEN (terracotta on
  cream) are fixed palettes in `ui/theme/Color.kt` with every surface container role set. `RecipeDealerTheme` sets the
  bar icon colors itself; "is dark" checks use `isDarkScheme()`, never `isSystemInDarkTheme()`.
- Recipe detail (`ui/TabletRecipeView.kt`): always on cards (the old Material phone view is gone,
  its "Źródło" section moved to the footer). Two layouts, setting `detailLayout` (`DetailLayout`; only the layout icon
  on the detail toggles it, remembered; no choice in Settings): `TITLE_BESIDE_PHOTO` (title 1/3 + photo 2/3, then ingredients;
  default on a wide screen), `TITLE_ABOVE_PHOTO` (one column; default on a phone). Null = default by screen width; an
  older version's `tabletView = true` becomes `TITLE_BESIDE_PHOTO`. A third layout (ingredients beside the photo, 1:1)
  was tried and dropped: it looked bad.
- Text size of the detail: a pinch steps `detailTextSize` (`DetailTextSize`: NORMAL = the smallest, LARGE 1.25×,
  LARGEST 1.5×; headings grow half as much), remembered per device for all recipes; not on the comparison screen.
  `ui/DetailText.kt` scales the typography, not the density's `fontScale` (keeps Android 14's non-linear font
  scaling). The gesture reads the initial pass and consumes only two-finger events, so scroll and taps stay. The
  text under the fingers keeps its place (`TextAnchors`). Test: `DetailTextSizeTest` (instrumented; adb cannot
  pinch; `install -r` + `am instrument` keeps the app's data, `connectedDebugAndroidTest` does not).
- Card colors: setting `detailThemed` ("Szczegóły przepisu zgodne z motywem kolorów", default off). Off = the kitchen
  look (white page, ecru cards, fixed light colors also in the dark theme); on = `background` / `surfaceContainerHigh`
  / `onSurface` of the color theme. Settings → Ogólne has a "Wygląd" section between dividers: color theme, this
  switch (both applied at once, not with "Zapisz"). Samsung's eye comfort filter tints screenshots (white
  looks cream).

## Tags
- Two levels `category:tag`; each level has a `name` (stable readable id, `[a-z0-9-]`, e.g. `meal:breakfast`) and
  a `title` (shown, "Posiłek" / "Śniadanie"). Order everywhere = the tag manager's order. No ingredient tags.
- Assigned manually: recipe detail (label icon → `TagPickerDialog` → `PUT /v1/recipes/{id}/tags`, no edit lock,
  no revision) and with "Nowy przepis" on the decision screen (`Resolution.tags`). Not with UPDATE.
- A new recipe without tags chosen by the user is tagged by Claude Haiku from the catalog
  before the capture goes `done` (`processing` a few seconds longer). The app needs nothing for the tags (they come
  with the sync); after "Nowy przepis" on the decision screen a pending answer schedules the `StatusWorker` (5 s),
  and "Wyślij jako nowy" in the `StatusWorker` retries until `done`, so the sync after `done` has the tags.
  "Statystyki dla nerdów" show the tagging as step `tagging` ("Tagowanie (Claude Haiku)", status `skipped` =
  "pominięte").
- `recipes/Tags.kt`: `TagCatalogStore` (`files/recipes/tags.json`, refreshed at the start of every `RecipeSync`; a 404
  = backend without tags = empty catalog), `TagFilter` (column content, AND across categories / OR inside one, slug).
  Tag changes against such a backend: a 404 without the backend's `not_found` code = missing route (`isMissingRoute`)
  → "Serwer nie obsługuje jeszcze tagów". `Resolution.tags` is omitted when empty (old body for old backends).
- Main screen by screen width (`WIDE_SCREEN_DP` = 600 in `RecipeScreens.kt`, not the "tablet
  view" setting): wide = title, layout icon, sort button, tag-column toggle, "+" (new recipe), settings; phone = title, layout icon, tag icon (badge = number of active tags) and a "⋮" menu (Nowy przepis, Sortowanie radio,
  Ustawienia, and signed in "Dodaj domownika/urządzenie": a new pairing code at once, the same
  `PairingCodeDialog` as "Mój dom"; an error shows in the list's error line)). On the phone the tags open `TagFilterPopup` (centered, 2/3 wide, nearly opaque panel, the list behind
  not dimmed so it visibly changes); the user asked for 50 % opacity, chose this after the readability argument. The
  selection filters until cleared (no column there to hide).
- Recipe list: tag column on the right (tablet only) (1/4 width) with only the tags some cached recipe carries, as centered pills
  (fixed muted sage colors, light / dark: tag lighter than its category, selected tag stronger); category pills fold,
  only the first two start unfolded; no counts shown; the label icon in the top bar hides it (`tagColumn` setting; a
  hidden column does not filter). `ui/TagScreens.kt`: column, chips, picker, `TagManagerScreen` (online; up/down
  arrows instead of drag; every change answers with the whole catalog, then a sync picks up renamed / moved / deleted
  tag ids).
- Entry to the tag manager: sliders icon (`Tune`) in the tag column header, and Settings.

## Recipe photo from the phone (`docs/api.md` `POST /v1/blobs`)
- Every editor (recipe editor, manual entry, "Popraw" of a capture; `RecipeEditor(photos)` with
  `rememberPhotoPicker`, null in local mode): "Z galerii" (system photo picker, `PickVisualMedia`) or "Zrób zdjęcie"
  (camera app, `TakePicture` into `cache/photos/`, FileProvider; no CAMERA permission declared, so none is needed) →
  `RecipePhoto.prepare` (ImageDecoder: upright, ≤ 1600 px, JPEG 85) → `BackendClient.uploadPhoto` at once → the
  draft's `imageUrl` = `blob:<sha256>`. The recipe editor saves it as a USER revision; a capture keeps it in
  `recipe.images[0]` and the server gives the new recipe that photo. The field then shows the preview with
  "Usuń zdjęcie"; a URL can still be typed after removing. The server deletes photos nothing names after 7 days.
- The server makes it the `thumbnailBlob`; `recipeImage` also resolves a `blob:` `images[0]` itself. Missing route
  → "Serwer nie obsługuje jeszcze zdjęć z telefonu". Rejected earlier (b): a `data:` URI (bloats every sync).
