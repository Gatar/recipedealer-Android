# RecipeDealer app: releases and verification log

History moved out of `CLAUDE.md` (2026-11-30). New releases are added here (`release-apk` skill).

## Releases

- 2.11.0 (versionCode 29, 2026-12-26): several photos of one recipe with the camera (one share); the recipe detail's
  text size changes with a pinch; the app sends its language when founding a household, so the server gives English
  sample recipes and starter tag titles to every language but Polish (backend `9bd0719`, on production). Camera texts
  in all languages. JVM tests green (231); translations check OK. APK, AAB (upload key, 4 ABIs) and mapping (identical
  for both) in `../apk/`. Verified on stage, the R8 release (re-signed with the debug key) on Pixel_9 (API 37):
  upgrade over the 2.10.1 debug build keeps the login, main screens, pinch (kept after a restart), two camera photos
  with one removed = one share, text share to `done`, the camera screen in German; no crash. The debug build of the
  same code started on Android 12 against production (reviewer login, before the translations). Not verified: founding
  a household in English from the app against the new backend, the release on Android 11 / 12, the upgrade from the
  Play Store's 2.10.1. Not installed on the household's devices, not uploaded to Play Console yet.
- 2.10.1 (versionCode 28, 2026-12-18): same code as 2.10.0, new versionCode only, because Play Console keeps
  versionCode 27 used after the 2.10.0 bundle was uploaded and deleted. AAB `apk/RecipeDealer-2.10.1.aab` (upload
  key `CN=RecipeDealer Upload`, 4 ABIs) for the internal track; mapping identical for APK and AAB. JVM tests green
  (228); translations check OK; not smoke-tested on the emulator (code identical to the tested 2.10.0). Release
  APK not installed on the devices yet.
- 2.10.0 (versionCode 27, 2026-12-18, release candidate for the Play Store closed test): "Send feedback" in
  Settings → General and the phone's ⋮ menu (typed, or recorded → `POST /v1/transcriptions` → corrected text →
  `POST /v1/feedback`; shown only while the server's `client-config` `feedback` is true, so hidden on production
  until backend `b9700ff` is promoted and the switch is on); the dialog keeps its step across rotation. Preview
  mode's 4 bundled sample recipes in English (`assets/samples/starter-en.json`) for every app language but Polish.
  Texts in all languages. JVM tests green (228), lint clean. Verified on stage: debug build on Pixel_9 (text and
  voice feedback, switch off hides the entries, rotation), the R8 release (re-signed with the debug key) on Pixel_9
  (API 37) and Android_11_Phone (API 30): upgrade over 2.9.1 keeps the login, feedback rows arrive with 2.10.0 /
  release / 27, dictation and the silent-mic path, menu, pairing dialog, settings, detail; no crash. Not verified:
  the English samples in preview mode on the release, the hidden entries against production. APK / AAB / mapping in
  `../apk/`; not installed on the household's devices, not uploaded to Play Console yet.

- 1.0.0 (2026-10-27): verified on the emulator (fresh install): login screen with the default URL, sync + blob
  photos, settings names, connection test, detail + tags, history, server search with a typo, TEXT share → send →
  `done` without asking → listed right away. No app crash. 1.0.1 (versionCode 2) installed over it keeps login and
  data.
- 1.0.2 (2026-10-28): force LLM from captures and recipes, "Statystyki dla nerdów"; verified by the user on the
  phones and the tablet (2026-11-03).
- 1.0.3 (versionCode 4, 2026-11-03): server tagging wait-for-done, translation setting, stats labels. Debug build
  verified on the emulator against production (tagging, translation, re-read); never handed out (1.0.4 came first).
- 1.0.4 (versionCode 5, 2026-11-03): 1.0.3 + recipe photo from the gallery / camera in every editor, consent dialogs
  hidden before the web OCR, review "notes" dropped. Debug build verified on the emulator against production
  (gallery photo on a recipe, camera photo in manual entry, consent dialog, re-read on allrecipes); the release APK
  itself not installed yet.
- 1.0.5 (versionCode 6, 2026-11-24): 1.0.4 + kwestiasmaku site plugin, list sorted by date added, grid layout,
  "Do decyzji" tab hidden when empty, color themes. Debug build tested on the emulator and the tablet; the release APK
  itself not installed (the tablet keeps the debug build for testing).
- 1.1.0 (versionCode 7, 2026-11-26): 1.0.5 + households (new household, join, invitations, roles, limits), settings
  tabs (Ogólne / Moje konto / Mój dom), e-mail addresses, login codes (also for one device), one card per user and
  device. Debug build tested on the emulator and the tablet against production (backend 0b88e95); the release APK
  itself not installed.
- 1.1.1 (versionCode 8, 2026-11-27): 1.1.0 + server `https://api.recipedealer.com` instead of the IP, deletion
  confirmations say deletion is permanent (backend f3557ed). Debug build installed on the tablet.
- 1.2.0 (versionCode 9, 2026-12-01): recipes from social videos (Instagram / Facebook reels, TikTok, YouTube
  Shorts): the caption, plus what is said in the video (TikTok / YouTube auto-captions; IG / FB audio transcribed by
  the backend's `POST /v1/transcriptions`, Mistral) go to `raw.text`; such captures are sent at once regardless of
  "Wysyłaj automatycznie". Needs backend 7c9571d (older backend: caption only). Verified with the debug build on the
  emulator against production: all four platforms sent by themselves, Haiku made recipes (IG 22 / 7, FB Polish
  transcript 6 / 6, TikTok 6 / 3, YT 6 / 4), test data deleted. The release APK itself is not installed anywhere yet; the 1.2.0 debug build is on the tablet
  (2026-12-01, installed over 1.1.1-debug).
- 1.2.1 (versionCode 10, 2026-12-01): 1.2.0 + translation of new recipes on by default (new installs; saved
  settings keep their value), Instagram captions with an en dash in `og:title`, the reason why a capture holds no
  recipe (backend prompt p6, `noRecipeReason` / `noRecipeLink`: Polish text in the detail screens, the inbox row,
  the notification and the re-read text; "Odczytaj przepis z linku" / "Otwórz link" buttons), AI-chat shares read as
  a conversation with roles (`User:` / `Assistant:`; more than one question → sent at once, the server picks the
  final version). Needs backend 538fc19 (older backend: no reason text). Verified with the debug build on the
  emulator against production: ChatGPT rosół chat (4 + 4 turns; Haiku kept the dried mushrooms asked for later),
  Instagram advert reel (`incomplete` reason in the detail screen and the inbox row, no link buttons); test captures
  deleted. The release APK itself is not installed anywhere yet; the 1.2.1 debug build is on the tablet
  (2026-12-01, installed over 1.2.0-debug).
- 1.3.0 (versionCode 11, 2026-12-01): 1.2.1 + production / stage switch (Settings → Ogólne → "Serwer", only for
  the default household: `environmentSwitch` of `GET /v1/me`; separate login, captures and cache per environment,
  orange "STAGE" strip), Gemini shares (`share.gemini.google` links read as an AI chat, turns from `user-query` /
  `message-content` without the screen-reader labels; a default Trusted Types policy before Readability, which
  failed on Gemini and YouTube). Needs backend 6a7f300 for the switch (older backend: switch hidden); backend
  11199a6 (prompt p7) gives the chat's later changes ("no coconut milk"). Verified with the debug build on the
  emulator: switch to stage and back, Gemini curry share on stage (3 + 3 turns, no errors, server candidate with
  chickpeas). JVM tests 173 green. The release APK itself is not installed anywhere yet; the 1.3.0 debug build is on
  the tablet (2026-12-01, installed over 1.2.1-debug, production).
- 1.4.0 (versionCode 12, 2026-12-02): 1.3.0 + simpler main screen (phone: "⋮" menu with new recipe / sort /
  settings, tags in a centered popup with a count badge; tablet: "+" instead of the pencil), "Nowy przepis" in the
  bottom bar with every source (manual, gallery photos, PDF / DOCX file, camera, typed address, dictation), DOCX read
  on the phone (also shared), "Podyktuj przepis" (recording → `POST /v1/transcriptions` → TEXT capture sent as new →
  processing animation → the new recipe's editor). Needs no new backend (transcription on production since
  2026-12-01; backend 5cf29ff only docs and the privacy policy). Verified with the debug build on the emulator: main
  screen at phone and tablet width, dialogs and pickers opening, dictation end to end on stage (synthesized voice,
  editor after ~25 s), microphone permission (one more tap after the grant). Not verified: a real microphone, a
  capture from the gallery / camera / file / address through the new dialog, `ShareFlowTest`. JVM tests 179 green.
  The release APK itself is not installed anywhere yet.
- 1.5.0 (versionCode 13, 2026-12-02): 1.4.0 + every usable capture sent at once ("Wysyłaj automatycznie" removed,
  no "Wyślij" action in the notification), "Do decyzji" merged into the Udostępnienia tab ("Czeka na Ciebie",
  hidden when empty, count badge on the tab; "Moje udostępnienia"), incomplete recipes waiting there with "Brak: …",
  "Zaakceptuj" / "Popraw", "Spróbuj ponownie" only after an AI reading error (recipe-view re-read, JSON / ZIP export
  and "Zdecyduj" removed), a similar recipe with "Porównaj" / "Zastąp" / "Dodaj jako osobny" / "Odrzuć", and the
  comparison screen (toggle fixed in the top bar, both versions on one scroll offset, differing text highlighted on
  the phone). Needs backend d19db85 (`GET /v1/captures/{id}/extracted/{index}`, on production 2026-12-02; older
  backend: "Serwer nie obsługuje jeszcze porównania"). Verified with the debug build on the emulator against stage
  (merged tab, partial recipe, similar recipe, comparison toggle / scroll / highlights); production checked after the
  promotion (health, logs). JVM tests green. Not verified: `ShareFlowTest` upload (the install wipes the login). The
  release APK itself is not installed anywhere yet; the 1.5.0 debug build is on the tablet (2026-12-02, installed over
  the previous debug build).
- 2.0.0 (versionCode 14, 2026-12-11): 1.5.0 + new accounts (stage 5 of the accounts rebuild, meta-repo
  `docs/accounts-simplification.md`): welcome screen (join with a pairing code, scanned or typed; log in with Google or
  an e-mail code; the question before founding a household), "Kim jesteś?" (owner locked after a pairing code,
  duplicate-name question, replacing the least recently used device in a full household), "Mój dom" (persons and
  devices, owner and its logins, backup address, AI use per person, pairing code with QR and share warning, handover in
  two steps, "Zostań właścicielem domu" after the migration, owner confirmation that reruns the action, acting as the
  owner from a member's device), the reason a token died on the welcome screen; passwords, roles, login codes and
  invitations removed. Also the plan and limits in "Mój dom" and the PDF page check (a9a2e01). **Needs backend
  3a917e3 (accounts rebuild) and does not work with an older one** ("Mój dom" fails to read `GET /v1/me`); 1.x does
  not work with 3a917e3: install on every device right after the production promotion (switch plan §11). Tokens of
  1.x keep working, no new login. Verified with the debug build (commit 787d4a5) on the emulator against stage: update
  from 1.5.0-debug keeps the login and recipes, new household by e-mail code and by Google (debug key, account
  `gatartest@gmail.com`), join with a code, existing person chosen, owner not selectable, removed member sees "Nie
  należysz już do domu", handover, revoked device, backup address, owner confirmation by code and by Google, owner
  acting from a member's device. JVM tests green (194). Production switched 2026-12-11 (backend 2750242): the
  2.0.0-debug build on the tablet and the emulator kept their logins and recipes; production test on the emulator
  (Google test household founded and deleted, rejoined "Gatar" with a pairing code). The release APK is installed by
  the user on the phones (owner claimed on the user's phone).
- 2.1.0 (versionCode 15, 2026-12-11): 2.0.0 + preview mode without an account (stage 6: bundled sample recipes,
  account gate for saving, captures wait as "Czeka na konto" and go out after the login; nothing reaches the server
  before a login) and restore keys (stage 7: Credential Manager Restore Credentials; a new phone continues as the
  same person without logging in, the old one keeps working); the e-mail code field is a one-time code (Password
  Manager no longer offers to save it). Needs backend a7d0ec6 for samples and restore keys; with an older backend it
  works like 2.0.0 (no `restoreKey` in `GET /v1/me` → no key; restore options missing → plain welcome screen).
  Verified with the debug build (commits 89db090, ecc2bbf) on the emulator against stage: preview mode (10 steps,
  stage Caddy log empty before the login), key registered after a login, a simulated new phone restored into the same
  person as a new device, the old device still live, a refused key reported once, production untouched. Not verified:
  a transfer to a real second phone. JVM tests green (200). The release APK itself not installed yet.
- 2.9.1 (versionCode 26, 2026-12-17): fixes from the release tests of 2026-12-16 (`../release-tests/runs/2026-12-16/raport.md`):
  English labels on the recipe detail (BUG-1), no ANR after a language change on Android 12 (D5-7), Arabic RTL on
  Android 11–12 and recipe text direction / alignment by content, recipe limit blocks every source with a message,
  offline web shares wait and are read and sent once online, the "New recipe" picker scrolls and says photos are one
  recipe, no mid-word breaks beside the photo, edit-lock banner current on open and after a save, own lock taken over
  after a kill, handover banner on resume, AI-chat logos not used as photos, "Home" as the default household name,
  privacy / terms in English outside Polish, switch labels for accessibility, keyboard-covered buttons, the 429
  code-limit text, crash tests only for the default household; new texts in all 47 languages. Verified on stage
  (backend edcaf59) with the RC (R8, re-signed with the debug key) on D1–D5 incl. the tablet: all re-tested cases
  pass (`../release-tests/runs/2026-12-17/`). Not verified on a device: the code field after a 429 on code mails
  (the limit was not hit). The release APK itself is not installed on household devices yet; backend edcaf59 is
  not promoted to production yet.

## Milestones

- 2.2.0 (versionCode 16, 2026-12-11): 2.1.0 + deleted household (stage 8): a deleted household's devices are paused
  and show until when the owner can restore it (they work again after the restore); the owner's login of a deleted
  household offers "Przywróć dom" or "Zacznij od nowa"; a new session while paused disconnects the old device;
  "Usuń dom" no longer signs out but shows the paused or deleted-for-good text. The unused restore secret fields
  are gone; the toast after founding a household says where to add members. Needs backend b35a62a for the paused
  state and the restore; with an older backend nothing of it is reachable (no household can be restored there).
  Verified with the debug build (commit cdf1e04) on the emulator against stage: delete, restore with recipes,
  joining elsewhere while paused, fresh start, back to production without a login; no crash. The release APK
  itself is not installed yet.
- 2.3.0 (versionCode 17, 2026-12-12): 2.2.0 + minimum Android 11 (was 14; capture service untyped below Android
  14), lint cleanup, `androidx.biometric` and its permissions out of the manifest, "Dodaj domownika/urządzenie" in
  the phone's overflow menu, and the server's social video switch (`GET /v1/client-config`, read before each social
  video share, also without a login; off = caption and title only). Needs backend ab340dc for the switch (in
  production 2026-12-12; an older backend = switch on). Verified: minSdk 30 on emulators with Android 11, 12, 17
  and the tablet (Android 14); the switch's debug build (2aba096) on the emulator against stage before the backend
  had it (IG transcript, TikTok and YouTube subtitles as before); JVM tests and lint. Not verified: the switch
  turned off in a real app, Google login and restore keys without `androidx.biometric`. The release APK itself is
  not installed yet.
- 2.4.0 (versionCode 18, 2026-12-12): 2.3.0 + default dish sketches: `thumbnailKind` (`generated` = the server's AI
  sketch of a recipe without a photo) marked by a small semi-transparent "✦ AI" chip in the thumbnail's bottom-right
  corner (cards, rows, detail photo; long press: "Ilustracja wygenerowana przez AI"); the 4 bundled sample recipes
  show the same sketches in preview mode. Needs backend 2114fb0 for the sketches (an older backend = no sketches, no
  chip). Verified: the debug build (cb30335) on the emulator against stage (chip position in list, grid and detail,
  tooltip, no chip on photos); JVM tests. Not verified: preview mode on a device, the tablet layout. The release APK
  itself is not installed yet.
- 2.5.0 (versionCode 19, 2026-12-14): 2.4.0 + UI in British English by default (also the fallback) plus Polish,
  American English and 44 more languages (all 47 pass `scripts/check-translations.py`), "App language" picker in
  Settings → General, privacy policy and terms links at the bottom of Settings → My account. No API change. Verified:
  JVM tests (209); the signed release APK on an emulator (fresh install, preview mode with the 4 sample recipes and
  sketches, recipe detail, language switched to German, Polish and back to the device language, legal links present,
  no crash). One transient ANR ("no focused window") right after a language change, recovered with "Wait", not
  reproduced. APK 99.6 MB (size reduction comes in the next release). The release APK itself is not installed on the
  household's devices yet.
- 2.6.0 (versionCode 20, 2026-12-14): 2.5.0 with a smaller APK, 99.6 MB → 20.1 MB; no functional change. Icons
  from `material-icons-core` + 29 own copies instead of `material-icons-extended`; native libs for arm64-v8a only
  (APK file; an App Bundle keeps every ABI); R8 code and resource shrinking with obfuscation (mapping file:
  `../apk/RecipeDealer-2.6.0-mapping.txt`). Verified: JVM tests (209), lint; the R8 build (same code, re-signed
  with the debug key) on emulators: Android 37 (production read-only; on stage web share through the WebView JS
  bridge, text share, image share with OCR, manual entry, edit, history, tags, pairing QR, languages, upload worker)
  and Android 11 (list, details, search, settings, languages, stage text and PDF shares), no crash; the signed 2.6.0
  APK installed as an update over a 2.5.0-signed build on an emulator, starts, list renders. Not verified under R8:
  Google login, camera, dictation. The release APK itself is not installed on the household's devices yet.
- 2.7.0 (versionCode 21, 2026-12-14): household data export: Settings → "Moje konto" → "Eksportuj dane domu" (any
  person) saves a ZIP of the whole household into a file chosen in the system save dialog (`POST
  /v1/household/export`, backend 7f7b0ab in production since 2026-12-14); once per 30 days per household, the limit
  error (next date, privacy@recipedealer.com) under the button; texts in all languages. Mapping:
  `../apk/RecipeDealer-2.7.0-mapping.txt`. Verified: JVM tests (211), lint; debug build on the emulator against stage
  (export saved, export.json checked, second export refused with the date); the R8 build (re-signed with the debug
  key) on the emulator: list, detail, all settings tabs, export section on production (not tapped), on stage a web
  share and the export limit error under the button, no crash. The release APK itself is not installed on the
  household's devices yet.
- 2.8.0 (versionCode 22, 2026-12-15): opt-in crash reports to our own backend (`POST /v1/diagnostics/crash-reports`,
  backend be54d30 in production): Settings → Ogólne "Send crash reports" switch (off by default) and the dialog after
  a crash ("Send always" / "Only this time" / "Don't send"); Java / Kotlin crashes with cause and suppressed, ANR,
  native crashes and low memory at the next start; admin switch in `GET /v1/client-config`. Settings → Ogólne
  "Serwer" folded; for the default household it holds the environment switch and "Crash tests" (five buttons, every
  build). Texts in all languages. Mapping: `../apk/RecipeDealer-2.8.0-mapping.txt`. Verified: JVM tests (221);
  debug build on Android 11 / 12 / 37 emulators against stage; the same code as a release build (R8) on the emulator
  (API 37) against production: 4 reports arrived (main thread, background thread, native, out of memory; obfuscated,
  readable with `scripts/retrace-crash.sh`), the ANR test recovered without being killed there (no report, by design)
  and the native report carried no tombstone (the emulator linked none); then 2.8.0 installed over it: list,
  detail, all settings tabs, a share (local only, deleted), no crash. The release APK itself is installed on the user's
  phone (Samsung S25, Android 17) on 2026-12-15: all five crash tests arrived.
- 2.8.1 (versionCode 23, 2026-12-15): crash reports fixes from the S25 test: a native crash is no longer also
  reported as an empty "crash" (Samsung records both for one pid), only the app's own process is read (not WebView
  renderers), and a native report without a tombstone says why in `exitDescription` (none from Android, unreadable,
  or its size over the limit). Mapping: `../apk/RecipeDealer-2.8.1-mapping.txt`. Verified: JVM tests (222), lint;
  release on the emulator (API 37) against production, installed over 2.8.0: list, detail, native crash test →
  report "tombstone of 460256 bytes left out (limit 196592)", no other crash. The release APK itself is not installed
  on the household's devices yet.
- 2.8.2 (versionCode 24, 2026-12-15): native crash tombstones are gzipped before base64 and fit the server's new
  1 MiB limit (backend 734005b, in production since 2026-12-15; an older backend refuses such a report); read up to
  16 MiB; `scripts/retrace-crash.sh --tombstone` unpacks gzip. Mapping: `../apk/RecipeDealer-2.8.2-mapping.txt`.
  Verified: JVM tests (223), lint; release on the emulator (API 37) against production, installed over 2.8.1: list,
  detail, native crash test → report with a 103,948-character tombstone (460,679 bytes unpacked, SIGSEGV, app
  frames), no other crash. The release APK itself is not installed on the household's devices yet.
- 2.9.0 (versionCode 25, 2026-12-15): "Zgłoś ilustrację" in the recipe detail footer for recipes with an AI sketch
  (dialog with an optional comment, `POST /v1/recipes/{id}/dish-image/report`; backend 18207c9, on stage, production
  waits for the user's promotion; an older backend gives "server does not support reports yet"); a recipe list layout
  never chosen = 2-column grid on a phone, 3 on a tablet. Texts in all languages. Mapping:
  `../apk/RecipeDealer-2.9.0-mapping.txt`. Verified: JVM tests (223), lint; debug build on the emulator (API 37)
  against stage (fresh install: grid default, preview gate, report "apple pie" twice → 202, layout toggle); release
  re-signed with the debug key against stage: list, detail, report "potato pancakes", settings, layout toggle, URL
  share → capture accepted, no R8 errors in logcat. Not on production yet; the release APK itself is not installed
  on the household's devices yet.
- M1 skeleton: done (share target + routing, capture model + schema + contract tests, local sender, capture list).
- M2 web capture: done. Verified on the emulator: kwestiasmaku (timeout trigger, heuristic groups), recipetineats
  (WPRM groups + JSON-LD), allrecipes, aniagotuje (microdata), ChatGPT / Gemini / Claude share links, 6 shares at
  once; visible WebView auto-extract. Claude "tort" share gives only assembly steps (known §9 case → backend).
  `ExtractorWebViewTest` (instrumented) matches all 15 goldens.
- Backend API (2026-10-22): client, decisions, recipe list / sync / detail, search, editing – done. Verified on the
  emulator against https://2.31.66.200: share → needs_decision notification → "Nowy przepis" → done → listed after
  sync; search with a typo; edit with lock + save + history; lock released on back. Recipe delete verified by the
  user 2026-10-27 (deleted on the tablet, gone on the emulator after sync). Since backend 2026-10-27 web recipes get
  `thumbnailBlob` too; the app shows the blob first, the `images[0]` URL only as a fallback (`recipeImage`); verified
  on the emulator.
- M3 text / images / PDF: done. Verified: Gemini cake text selection (0.46 s, same as golden), rotated typewritten
  photo (EXIF 90°), synthetic 1080×11513 screenshot (186/186 lines, no duplicates, in order, 1.2 s OCR), the three
  household PDFs (text layer + OCR, 0.4–0.6 s each).

## Feature verification

- kwestiasmaku site plugin (2026-11-24): checked on 6 live recipes in the emulator's WebView: same content as the
  heuristic, provenance `pluginHits`.
- LLM extraction: the 9 recipes from `../przepisy/` sent 2026-10-27 and 4 cookbook photos sent from the emulator
  2026-10-28 are recipes on production. Force LLM from a recipe verified on the emulator against production
  2026-10-28 (test recipe, Haiku read it again, $0.0005; deleted afterwards).
- Accounts (2026-10-27, by the user on the tablet): set password (enrolled device), logout + login, reinstall + login
  (recipes and photos synced again). On the emulator: wrong password → Polish error against the real server.
- Households (2026-11-26, emulator against production): update over a logged-in 1.0.5 debug build (household
  screen of the default household), new household "Test Claude 7f3a" (limits 40 / $1), invitation + share sheet,
  join with the code in lower case without dash (member view, cache emptied), delete the member account, log in as
  owner, delete the household (both users and the household deleted on the server); the emulator's own login was
  restored afterwards. Settings tabs, e-mail and login codes verified the same day on the emulator against production:
  member view of the default household, logged-out tabs, "Nowy dom" with a wrong then a valid address, login code for
  the owner → logout → the code in lower case without dash (second device of the account), owner whose
  address was cleared on the server (banners, owner actions disabled), address set from "Moje konto", "Usuń dom".
