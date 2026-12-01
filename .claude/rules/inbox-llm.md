---
paths:
  - "app/src/main/java/com/gatar/recipedealer/inbox/**"
  - "app/src/main/java/com/gatar/recipedealer/upload/**"
  - "app/src/main/java/com/gatar/recipedealer/api/**"
  - "app/src/main/java/com/gatar/recipedealer/ui/InboxScreens.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/CaptureDetailScreen.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/CaptureListScreen.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/StatsScreen.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/RecipeScreens.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/TabletRecipeView.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/ApiTexts.kt"
  - "app/src/main/java/com/gatar/recipedealer/settings/**"
---

# Decisions, LLM extraction, translation (app side)

## Backend decisions (RecipeDealerBE)
A processed capture ends in `needs_decision` when there is a real choice: the user picks, per extracted candidate,
"Nowy przepis" or "Aktualizuj: <match>" (`GET /v1/recipes/candidates`, URL matches preselected). Since backend
2026-10-27 a candidate that matches no recipe becomes a new recipe without asking (capture goes straight to `done`);
`StatusWorker` syncs on every `done`, so such a recipe shows up right away.
`StatusWorker` polls while `accepted` / `processing`, then notifies on `needs_decision` / `needs_attention`
(tap → decision screen). Every `needs_attention` is in "Do decyzji" (user, 2026-10-28), also `AWAITING_EXTRACTION`
(the server reads photos / PDFs itself now and does not come back to them), `LLM_UNAVAILABLE` /
`LLM_REQUEST_REJECTED`, with a Polish reason + the server's `message`. `recipe_gone` / `already_resolved` reload the
capture. Server messages come in English.
"Odrzuć (to nie przepis)" (user, 2026-10-28; e.g. an invoice shared by mistake): decision screen, a waiting capture
without recipes (`Inbox.canDiscard`), confirm dialog → `DELETE /v1/captures/{id}` (backend b8a3535) deletes it on the
server and the phone; 404 `not_found` = already deleted; 409 `capture_applied`; missing route → "nie obsługuje".
Every `needs_attention` but `TARGET_GONE` (`Inbox.canReread`) offers "Ponownie odczytaj AI" on the
decision screen (the capture detail links there): `POST …/llm-extraction`, then the screen polls every 3 s (≤ 3 min)
and says how it ended (failed again / no complete recipe, recipe unchanged / done); `StatusWorker` notifies if the
user left. 503 `llm_unavailable` is `Failed`, not `Retry`.

## LLM extraction (backend 2026-10-28)
Backend: `RecipeDealerBE-PoC/CLAUDE.md` and its `.claude/rules/llm.md`, shapes in `docs/api.md`. Cascade heuristic
(the phone's result) → Claude Haiku → Claude Sonnet, the next step only when the previous one fails validation (title,
≥1 ingredient, ≥1 step). Every LLM result has provenance stage `llm` and `needsReview: true`. Images and PDFs are read
on the server: an IMAGE / PDF capture normally ends `done` (auto-NEW) or `needs_decision`, not `AWAITING_EXTRACTION`.
Thumbnails need no app change (same `thumbnailBlob`): the server cuts the dish photo out of photos / screenshots
(turned upright; none when the photo shows only text) and takes the largest image of PDFs; a recipe whose thumbnail
arrives later comes again in the sync feed.

- Force LLM: `POST /v1/captures/{captureId}/llm-extraction`, no body, any device, no limits. Responses: 202
  CaptureView (`processing`, then poll like after an upload: `StatusWorker`); 409 `extraction_in_progress` ("trwa już
  odczyt"); 409 `no_llm_input` (nothing an LLM could read); 503 `llm_unavailable` (no API key on the server); 404
  without `not_found` → `isMissingRoute`. A forced run that finds no complete recipe never changes an already applied
  recipe (the capture returns to its state, message in English); a run on a recipe whose head the user wrote only adds
  a proposal (machine revision).
- From a capture: decision screen (see above).
- From a recipe: "Ponownie odczytaj AI" at the end of the recipe view, phone and tablet view (next to the stats),
  confirm dialog → `Inbox.captureOfRecipe` (newest revision with a `captureId` from
  `GET /v1/recipes/{recipeId}/revisions`; the field is omitted on user edits; offered only when some revision has one) →
  `Inbox.rereadAndWait` (shared with the decision screen) → sync on `done`.
- "Statystyki dla nerdów" (`ui/StatsScreen.kt`, route `recipe/{id}/stats`): text button at the end of the recipe view
  (phone and tablet view; `TabletRecipeView` footer) → `GET /v1/recipes/{recipeId}/extraction-stats`: totals, per
  model, runs oldest first with Polish step / status labels, raw validation errors, tokens, latency, cost in USD
  (4 decimals). Typical cost: Haiku $0.001–0.003 per recipe, Sonnet ~$0.02.
- `sourceSummary` stays the lower-case source type (`image`, `pdf`) for now (user, 2026-10-28: no renaming).

## Translation of new recipes (backend 2026-11-03, `docs/api.md` "Translation of new recipes")
- Setting `translateNew` (Settings: "Tłumacz nowe przepisy na język urządzenia (<język>)", the language name from
  `Locale.getDefault()` in itself; default on since 1.2.1, user 2026-12-01: a device that already saved its settings
  keeps its stored value). On: every upload carries header `Translate-To: <Locale language>`
  (`AppSettings.translateTo` → `HttpCaptureSender`), read at upload time. Older backends ignore the header.
- The server translates a new recipe whose `language` differs into a new machine revision (original in "Historia"),
  then tags it; the capture stays `processing` meanwhile, so the existing wait-for-`done` sync covers it. Only fixed
  units are converted (°F, oz, lb, …, original in parentheses), cups and spoons stay.
- Stats: step `translation` = "Tłumaczenie (Claude Haiku)", applied = "przetłumaczono".
