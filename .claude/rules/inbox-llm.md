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
(tap → decision screen). `recipe_gone` / `already_resolved` reload the capture. Server messages come in English.

## Udostępnienia tab (user, 2026-12-02: "Do decyzji" merged into it)
`ui/CaptureListScreen.kt` (`SharesScreen`), logic in `inbox/Shares.kt` (JVM-tested in `SharesTest`):
- "Czeka na Ciebie", hidden when empty, count as a badge on the tab: every `needs_decision` / `needs_attention`
  of the household (`GET /v1/captures`, other phones too) with the Polish reason (`backendReasonText`, `noRecipeText`,
  plus the server's `message`); this phone's DRAFT / FAILED captures (nothing read, never sent, upload failed:
  "Wyślij" when usable, "Otwórz stronę", "Przetwórz ponownie"); recipes that need review **and** lack title,
  ingredients or steps (`Shares.partial`; a complete LLM reading also needs review and does not count) with
  "Brak: …", "Zaakceptuj" (the unchanged head saved through `RecipeEditSession`, like "Zatwierdzam bez zmian") and
  "Popraw" (editor).
- "Moje udostępnienia": this phone's captures without those above. A tap opens what the capture became
  (`Routes.ofCapture`: decision while the server waits, recipe once applied, else the capture detail); the result
  notification's tap goes the same way.
- The capture detail keeps status, preview, "Wyślij" (a usable draft / failed upload), "Przetwórz ponownie",
  "Otwórz stronę" and delete. JSON / ZIP export, editing a capture, "Wyślij jako nowy", "Zdecyduj", "Odśwież
  status" and the raw JSON are gone. Manual entry sends at once and opens the tab.
- A similar recipe (user, 2026-12-02): a waiting capture with one undecided recipe (`Inbox.singleUndecided`) looks up
  `GET /v1/recipes/candidates` in its row (`bestMatch`: same URL first) and shows "Podobny do zapisanego: X" with
  "Porównaj" · "Zastąp" (UPDATE) · "Dodaj jako osobny" (NEW) · "Odrzuć"; more recipes or other targets: the decision
  screen (radio list, also "Porównaj" for the chosen target; no tag choice any more, the server tags new recipes).
  `ui/CompareScreen.kt` (route `compare/{id}/{index}/{recipe}`): `GET /v1/captures/{id}/extracted/{index}` (backend
  d19db85; missing route → "Serwer nie obsługuje jeszcze porównania") shown with `TabletRecipeView`, a segmented
  toggle "Nowa wersja" / "Obecna" in the top bar (never scrolls away; the current one refreshed from
  `GET /v1/recipes/{id}`). Both versions share one `ScrollState`, so a switch keeps the pixel offset (user: most
  differences are in the steps at the bottom). What differs is highlighted on the phone (`recipes/RecipeDiff.kt`,
  no backend): lines aligned by LCS, an unpaired line marked whole, changed lines between the same neighbours paired
  and only their differing words marked (case, spacing, edge punctuation ignored); the bar says how many lines
  differ. Then "Zastąp" (opens the
  recipe; the old version stays in Historia), "Dodaj jako osobny", "Odrzuć". All decisions go through
  `decideCandidate` (cancel notification, sync, StatusWorker while the server still tags).
- "Odrzuć" (an invoice shared by mistake, user 2026-10-28): a waiting capture without recipes (`Inbox.canDiscard`),
  confirm dialog → `DELETE /v1/captures/{id}` (backend b8a3535) deletes it on the server and the phone; 404
  `not_found` = already deleted; 409 `capture_applied`; missing route → "Serwer nie obsługuje jeszcze tej funkcji".
- "Spróbuj ponownie" (`Inbox.canRetry`, user 2026-12-02) only when the AI reading itself failed:
  `PROCESSING_FAILED`, `LLM_UNAVAILABLE`, `LLM_REQUEST_REJECTED`, `LLM_BUDGET_EXCEEDED`. Never for
  `AWAITING_EXTRACTION` (the AI read the source and found no recipe) and never for an existing recipe: a new reading
  costs money and changes nothing (the recipe view's "Ponownie odczytaj AI" is gone). In the row:
  `POST …/llm-extraction`, then the `StatusWorker`; on the decision screen it polls every 3 s (≤ 3 min) and says how
  it ended. 503 `llm_unavailable` is `Failed`, not `Retry`.

## LLM extraction (backend 2026-10-28)
Backend: `RecipeDealerBE-PoC/CLAUDE.md` and its `.claude/rules/llm.md`, shapes in `docs/api.md`. Cascade heuristic
(the phone's result) → Claude Haiku → Claude Sonnet, the next step only when the previous one fails validation (title,
≥1 ingredient, ≥1 step). Every LLM result has provenance stage `llm` and `needsReview: true`. Images and PDFs are read
on the server: an IMAGE / PDF capture normally ends `done` (auto-NEW) or `needs_decision`, not `AWAITING_EXTRACTION`.
Thumbnails need no app change (same `thumbnailBlob`): the server cuts the dish photo out of photos / screenshots
(turned upright; none when the photo shows only text) and takes the largest image of PDFs; a recipe whose thumbnail
arrives later comes again in the sync feed.

- Force LLM: `POST /v1/captures/{captureId}/llm-extraction`, no body, any device. Since backend 2026-12-08 only for
  `needs_attention` with a reason in `Inbox.RETRYABLE` and at most twice per capture (409 `not_retryable` /
  `retry_limit_reached`, Polish texts); re-reads of other captures are the admin's. Responses: 202
  CaptureView (`processing`, then poll like after an upload: `StatusWorker`); 409 `extraction_in_progress` ("trwa już
  odczyt"); 409 `no_llm_input` (nothing an LLM could read); 503 `llm_unavailable` (no API key on the server); 404
  without `not_found` → `isMissingRoute`. A forced run that finds no complete recipe never changes an already applied
  recipe (the capture returns to its state, message in English); a run on a recipe whose head the user wrote only adds
  a proposal (machine revision).
- From the app: "Spróbuj ponownie" only (Udostępnienia tab above).
- Waiting for a plan limit (`LLM_BUDGET_EXCEEDED`, `RECIPE_LIMIT_REACHED` before the AI step): the server reads the
  capture by itself once the limit allows; the app says which limit in Polish (`accounts.md`, Errors).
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
