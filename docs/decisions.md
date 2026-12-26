# App decisions log

History behind `.claude/rules/*.md`: when and why decisions were taken, the backend version a feature first needed,
and what was tried and dropped. The rules hold the current state; read this only when the reason or the history of
a decision matters. Releases and what was verified when: `CHANGELOG.md`. Added here instead of the rules from
2026-12-12.

## Capture (`capture.md`)
- 2026-11-24: site plugin `kwestiasmaku`.
- 2026-11-30: `PageController.isWebNavigation` keeps the WebView on http(s) (IG / FB reels sent it to `instagram://`).
- 2026-12-01: Trusted Types policy (`allowHtmlStrings`). Before it Readability failed on Gemini / YouTube, so
  `readableText` was empty and the body scan glued Gemini's draft answers into one recipe.
- 2026-12-01: social videos (`SocialMedia`, `SocialPage`, `SocialAudio`); user: with a transcript ingredients and
  steps stay empty so Haiku reads caption and transcript together.
- 2026-12-01: AI-chat shares (`AiChat`); the server read them with prompt p6 then (p7 now).
- 2026-12-02 (user): "Nowy przepis" in-app sources; dictation ("Podyktuj przepis", RECORD_AUDIO asked on the first
  tap). Every usable capture is sent at once since this day (replaced the "review, then Wyślij" assumption and the
  "Wysyłaj automatycznie" setting); a capture is no longer edited on the phone (fixed in the
  recipe editor afterwards). Dictation verified on stage (emulator): transcription ~4 s, structuring + tags ~15 s,
  editor after ~20–25 s.
- 2026-12-08: the backend refuses captures over 10 pages, so the app counts PDF pages before starting.
- 2026-12-12 (user): minSdk 34 → 30 for the Play Store (decided 2026-12-11: over 88 % of devices). Lint at
  minSdk 30 found 10 `NewApi` errors (share trampoline, dictation, region decoder, theme, clipboard); fixed with
  version checks. Capture service below Android 14: untyped FGS with its own 3-minute limit (Claude) rather than
  `dataSync`, which needs a Play Console declaration with a video. Android 11 "Systemowy" theme = sage palette
  (no wallpaper colors). The rest of lint cleaned at the same time (`LocalResources`, plurals, window size from
  `LocalWindowInfo`); `googleid` stays 1.1.1 (1.2.x needs Kotlin 2.3+), platform ExifInterface kept (no network for
  the androidx library in the sandbox, not needed from Android 11). Tested on emulators with Android 11, 12, 17 and
  the tablet (Android 14).
- 2026-12-12 (user): server switch for social video media (`ClientSwitches`, `GET /v1/client-config`, backend
  first needed: the release after 2026-12-12; older backends answer 404 = on). Read fresh before every social video
  capture (4 s timeout, then the last value, `true` when none), also in preview mode: the one anonymous call before
  a login, because Google's reviewers test without an account. Off: Instagram / Facebook skip the page script,
  TikTok / YouTube keep caption and title from the page data, no subtitles, audio or transcription. Plan for an
  objection: switch off at once, then a release without that code. Moving the extraction to the server was rejected
  (backend `docs/decisions.md`, LLM).

## Inbox and LLM (`inbox-llm.md`)
- 2026-10-27 (backend): a candidate that matches no recipe becomes a new recipe without asking (auto-NEW).
- 2026-10-28 (backend): LLM extraction. User: `sourceSummary` stays lower case for now, no renaming. "Odrzuć" for a
  waiting capture (an invoice shared by mistake), needs backend b8a3535.
- 2026-11-03 (backend): translation of new recipes. Setting on by default since app 1.2.1 (user, 2026-12-01).
- 2026-12-02 (user): "Do decyzji" merged into the Udostępnienia tab; similar recipe in the row; "Spróbuj ponownie"
  only for failed AI readings. Comparison needs `GET /v1/captures/{id}/extracted/{index}` (backend d19db85).
- 2026-12-08 (backend): forced LLM only for `needs_attention` with a retryable reason, at most twice per capture.

## Recipes (`recipes.md`)
- 2026-10-25: tags agreed with the user. "Zatwierdzam bez zmian" needs backend 4857305 (2026-10-25); older backends
  answered 200 and kept the `needsReview` flag.
- 2026-11-03 (backend): automatic tagging of new recipes; recipe photo from the phone (`POST /v1/blobs`).
- 2026-11-24 (user): list order by date added, list layout setting, color themes.
- 2026-12-02 (user): recipe detail always on cards, layout only from the detail's icon; a third layout (ingredients
  beside the photo, 1:1) was tried and dropped the same day. Main screen by screen width; the phone's title came back
  the same evening (it fits).
- 2026-12-12 (user): "Dodaj domownika/urządzenie" in the phone's "⋮" menu.
- 2026-12-26 (user): the recipe detail's text was too small for older people: three sizes changed with a pinch, the
  size from before is the smallest and the default, the chosen one is remembered.

## Accounts (`accounts.md`)
- 2026-12-12: `androidx.biometric` excluded (pulled by androidx.credentials, used only by its credential-provider
  classes): drops `USE_BIOMETRIC` / `USE_FINGERPRINT` from the manifest before the Play Store.
- 2026-11-25 (user): the server is fixed per release. `https://api.recipedealer.com` since 1.1.1,
  `https://2.31.66.200` up to 1.1.0.
- 2026-12-01 (user): production / stage environments in the app.
- 2026-12 (stage 5 of `../docs/accounts-simplification.md`): accounts rebuild. App 1.x tokens kept working after the
  update to 2.0.0 (the app only fetches `GET /v1/me`); 1.x itself cannot talk to the new backend.
- 2026-12-11: stage 6 preview mode; stage 7 restore keys, chosen over Block Store because Play requires sign-in
  restoration from 2027-04; stage 8 deleted household ("Usuń dom" stopped signing out).

## Crash reports (`crash-reports.md`)
- 2026-12-15 (user, plan `../docs/crash-reporting.md`): own crash handler + `ApplicationExitInfo` (minSdk 30) to our
  backend, no SDK (Crashlytics, Sentry, ACRA, GlitchTip rejected: no new integration). Reports carry the source URL,
  capture / recipe ids and exception messages, never recipe text. The user wanted automatic sending pre-selected;
  a pre-ticked box is no valid consent (CJEU Planet49), so the dialog offers a highlighted "Wysyłaj zawsze" instead.
  Debug builds report only to stage.

## Feedback (`feedback.md`)
- 2026-12-18 (user, plan `../docs/feedback.md`): "Wyślij opinię" in Settings and the ⋮ menu, typed or recorded;
  the recording is transcribed and shown for correction, only text is sent (the user does not want to listen to
  audio). Behind a server switch that is off by default, for test phases; the tablet gets no extra icon. Needs a
  backend with `POST /v1/feedback` (else hidden: `client-config` has no `feedback`).

## Languages (`i18n.md`)
- 2026-12-13 (user): the UI in British English (default and fallback), American English, Polish and 44 more
  languages (the `translator` agent's list); the device language unless one is chosen in Settings → General.
  Polish and English change with every text; the other languages are filled by the `translator` agent before each
  release, not during debug work. Moldovan uses the Romanian texts (same written language); Portuguese uses
  Brazilian wording; Serbian Cyrillic. Per-app language through `LocaleManager` (13+) and our own context wrapping
  on 11–12 instead of AppCompat (the app has no AppCompat activities and would need its theme).
- 2026-12-13 (user): links to the privacy policy and the terms at the bottom of "Moje konto" (Google Play wants the
  policy inside the app); `terms.html` does not exist yet.

## Build and APK size (`CLAUDE.md` "Release APK")
- 2026-10-27: release without R8. AGP's `optimization { packageScope = androidx / kotlin / kotlinx }` (optimizing
  the libraries only) made `kotlin.text` classes inaccessible to the app's own code (IllegalAccessError at start).
- 2026-12-14 (user: "the app must be smaller"): APK 2.5.0 was 99.6 MB: ~56 MB of dex without R8, ~25 MB of it
  `material-icons-extended` (11,400 icon classes for 42 icons used), and the ML Kit OCR library for 4 ABIs (~41 MB).
  1. Icons: `material-icons-core` + the 29 missing icons copied from the extended sources jar into
     `ui/icons/AppIcons.kt` (same names). 2. The release APK carries only arm64-v8a (the household's phones and tablet
     SM-X200 and every emulator are arm64; Android 11+ phones are 64-bit apart from rare Android Go devices); a
     `bundle*` task keeps every ABI, since Play delivers per ABI. Together: 47.5 MB.
  3. R8 over the whole app (no `packageScope`), resource shrinking, obfuscation on with the mapping kept next to
     the APK; app keep rules in `app/src/main/keepRules/app.keep` (AGP 9's keep-rules source folder: files must end
     in `.keep`; `keepRules.files` is deprecated). The app's own code needs no rules (serializers are referenced
     explicitly, `X.serializer()`; the JS bridge is kept by AGP's default `@JavascriptInterface` rule), but R8 full
     mode (AGP 9's default) keeps no constructor for a library's class-only `-keep class X` rule: the first R8
     build crashed at start (`NoSuchMethodException: WorkDatabase_Impl.<init>`, room-runtime 2.6.1 through
     WorkManager). Rules with `<init>()` added for `RoomDatabase` subclasses and Firebase `ComponentRegistrar`s (ML
     Kit). Check `configuration.txt` for such rules after adding a library. 20.1 MB.
- 2026-12-14 (user): OCR stays bundled, not through Google Play services. The library + models are 12.3 MB in the
  APK but ~5.5 MB compressed (Play download ~9 MB → ~3.5 MB); unbundled would need the model downloaded before the
  first OCR (a sideloaded APK gets it on first use, so a first offline photo fails), leave phones without Play
  services with no OCR, and let Google change the model outside our releases. Revisit if store statistics show the
  size puts people off.

## Release tests 2026-12-16 (`../release-tests/runs/2026-12-16/raport.md`)
- 2026-12-17: recipe limit enforced in the app (user's choice over the server rejecting captures, which would also
  stop updates of existing recipes): every source refuses with "delete a recipe"; the server's queue stays as the
  fallback for a stale count.
- 2026-12-17: an offline web share waits and is read again automatically once online (user), instead of a failed
  draft. Several photos stay one recipe (user: tell it on screen, no multi-recipe split).
- 2026-12-17: the beside-photo title column never breaks inside a word unless the word alone is wider than the
  screen: the layout falls back to the title above the photo.
