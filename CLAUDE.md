# RecipeDealer capture app

Android app (Kotlin + Jetpack Compose, minSdk 30 = Android 11, targetSdk 37) that receives shares (link, text, images, PDF), extracts the
recipe on the device and sends a **capture** (structured recipe + all raw material) to a backend over HTTPS / REST.
The full task description is `final-app.md` (sections referenced below as §N). Backend: `../RecipeDealerBE-PoC`
(separate repo). Shared rules (language, contract, deployment order, VPS, permission pitfalls): `../CLAUDE.md`.

## Rules
- Commit per milestone step; never commit secrets (backend token lives only in app settings).
- Keep the data model minimal; the contract `schema/capture-v1.json` follows the rules in `../CLAUDE.md`.
- Do not tune the heading heuristics to a single AI-chat answer; the backend handles the rest.
- When a decision or assumption in `final-app.md` turns out wrong: tell the user, update the docs.
- minSdk 30: an API above 30 goes behind `Build.VERSION.SDK_INT` or a compat class (`IntentCompat`, …).
  `./gradlew :app:lintDebug` (sandbox flags as for tests, works `--offline`) must report "No issues found";
  justified ignores live in `app/lint.xml`. Test API-sensitive changes on the Android 11 / 12 emulators too.
- `androidx.biometric` is excluded from every configuration (`app/build.gradle.kts`): only the credential-provider
  side of androidx.credentials uses it, and its permissions must stay out of the manifest (Play Store).
- Icons: only `material-icons-core` is a dependency (`material-icons-extended` added ~25 MB to the APK). An icon
  that core lacks is copied from the extended sources jar into `ui/icons/AppIcons.kt` (same name, so
  `Icons.Default.X` works; import `com.gatar.recipedealer.ui.icons.X`).
- Where knowledge goes: rules and pitfalls here; notes for one area in `.claude/rules/` (loaded when matching files
  are read or edited), written as the current state; dated history, reasons and dropped options in
  `docs/decisions.md`; releases and what was verified when in `CHANGELOG.md`. Keep this file short.

## Languages
- Texts live only in resources: `values/` = **British English** (default and fallback), `values-pl/` Polish,
  `values-en-rUS/` only the texts whose American spelling or word differs, `values-en-rGB/` the same keys again in
  British (else Android gives en-GB the en-US folder), `values-<lang>/` the other languages.
  No user-visible text in Kotlin; background texts stored with a capture go through `upload/Texts`.
- **Every new or changed text: `values/`, `values-pl/` and, when the spelling differs, `values-en-rUS/` (+ the
  British text in `values-en-rGB/`) in the same change.** The other languages are filled by the `translator` agent (`../.claude/agents/translator.md`),
  mandatory before every release (`release-apk` skill); debug builds may lag behind them.
- `scripts/check-translations.py [qualifier …]` checks keys, placeholders, plural quantities and escaping; lint's
  `MissingTranslation` fails the build for an incomplete language folder.
- Details (picker, Android 11–12, dates): `.claude/rules/i18n.md`.

## Area notes (`.claude/rules/`, read the file when working on the area)
- `capture.md`: web capture pipeline, text / image / PDF extraction, preview and manual entry, WebView gotchas.
- `inbox-llm.md`: decision flow (`needs_decision` / `needs_attention`), forced LLM re-read, stats, translation.
- `recipes.md`: recipe cache, sync, search, editing with locks, tags, photos from the phone, themes, tablet view.
- `i18n.md`: languages, the picker, per-app language on Android 11–12 vs 13+, dates and numbers.
- `crash-reports.md`: crash handler, `ApplicationExitInfo`, consent, the report worker, context for reports.
- `feedback.md`: "Wyślij opinię" dialog (typed or recorded and transcribed), its entry points and server switch.
- `accounts.md`: welcome screen, Google / e-mail code logins, pairing codes and QR, "Kim jesteś?", tokens and
  revoked states, "Mój dom" (persons, owner, confirmation, handover), server URL and environments, error texts.

## Decisions (§3, agreed with the user 2026-10-11)
D1 Kotlin + Compose · D2 Polish UI (since 2026-12-13 many languages, below) · D3 bearer token in settings (pluggable; since 2026-10-27 from login; since 2026-12 from a Session) · D4 one multipart PUT per capture ·
D5 manual entry form → `MANUAL` capture.

Deviation from §6.5 / §7.2 (told the user): a `screenshot` attachment (long screenshot: page URL shared along, or
height > 2.5 × width) keeps its width (≤ 1600 px) and full height (≤ 20 000 px) instead of a 1600 px long edge –
a 1080×11513 page scaled to 1600 px would be ~150 px wide and unreadable for vision.

Sending (replaced the "review, then Wyślij" assumption of `final-app.md`): every usable capture
(`ResultNotifier.isUsable`) is sent right after extraction; the server decides (auto-NEW, or it waits for the user
in "Czeka na Ciebie"). An unusable one stays on the phone as failed. Instrumented tests run without a login (the install wipes it), so their captures never reach a server.

## Layout
- `model/Capture.kt` – contract data classes (kotlinx.serialization; property order = JSON key order).
- `share/` – `ShareActivity` (translucent trampoline), `CaptureLauncher` (copies files into app storage, starts the
  capture; also the in-app "Nowy przepis" sources), `ShareRouter`.
- `capture/` – `CaptureService` (shortService FGS; below Android 14 untyped with its own 3-minute limit), `CaptureProcessor`, `CaptureBuilder`, extractors per source.
- `store/CaptureStore.kt` – file-based store: `files/captures/<id>/{capture.json,state.json,job.json,files/}`.
- `upload/` – `CaptureSender` (local / HTTP), upload runner.
- `api/` – `BackendClient` (everything after the upload: inbox, decisions, sync feed, recipes, revisions, search,
  blobs, edit lock) → `ApiResult`; `ApiModels.kt` response DTOs. Backend `recipe` objects stay `JsonObject`;
  `RecipeJson.merge` writes form edits over them so keys the app does not model survive a save.
- `inbox/Inbox.kt` – captures waiting for the user (`GET /v1/captures`, all phones of the household) and the
  NEW / UPDATE decisions; every CaptureView seen updates the local `state.json` (`backendStatus`, `candidates`, …).
- `recipes/` – `RecipeCache` (offline list, one JSON file `files/recipes/recipes.json` with the sync cursor and
  merge redirects), `RecipeSync` (`GET /v1/recipes` paging; no / malformed cursor → full sync that drops recipes
  the feed no longer lists), `SyncWorker` (hourly + "now"; also refreshes the inbox), `ImageCache` (blobs with the
  token, forever; `recipe.images[0]` URLs without the token).
- `ui/` – Compose screens; bottom tabs in `MainActivity` (Przepisy · Nowy przepis · Udostępnienia), decision screen
  per capture, recipe list / detail from the cache. Udostępnienia = "Czeka na Ciebie" + "Moje udostępnienia"
  (`inbox/Shares.kt`, `inbox-llm.md`).
- Seed assets (§10, do not rewrite): `app/src/main/assets/{extractor.js,Readability.js,stability-observer.js}`,
  fixtures in `app/src/androidTest/assets/fixtures/`, `tools/generate-extractor-fixtures.js`,
  `app/src/test/resources/expected-recipe/` (PoC merge output – starting point only), `recipe-photos/`, `poc-runs/`.

## Build & test
- `scripts/test.sh [TestClass …] [-PupdateGolden]` – JVM tests (contract, routing, merge, goldens, uploader) with
  the sandbox flags, printing only a summary (failed tests + first lines; full log in `app/build/test-run.log`).
  `-PupdateGolden` rewrites golden files; review the git diff. The raw command is `./gradlew :app:testDebugUnitTest`;
  in the Claude Code sandbox it needs
  `-Pkotlin.compiler.execution.strategy=in-process "-Dorg.gradle.jvmargs=-Djava.io.tmpdir=$TMPDIR" "-PtestTmpDir=$TMPDIR"`
  (the system temp dir is not writable; `testTmpDir` sets the test JVM's).
- `cd tools && npm install && node generate-extractor-fixtures.js` – real extractor in jsdom over the fixtures →
  `app/src/test/resources/extractor-output/` (rerun after every extractor.js change).
- `./gradlew :app:connectedDebugAndroidTest` – instrumented tests (real WebView). **Uninstalls the app** –
  reinstall (`installDebug`) before manual tests.
- Compose UI tests need espresso ≥ 3.7 / test runner ≥ 1.7 on Android 37 (older espresso calls the removed
  `InputManager.getInstance`).
- adb lives in `~/Library/Android/sdk/platform-tools/adb`; emulator AVD `Pixel_9` (Android 37).
- `blockstore-probe/`: a separate tiny debug app (`com.gatar.recipedealer.blockstoreprobe`) for the Block Store trial
  (accounts plan §6 in the meta-repo); installs next to RecipeDealer. Build `./gradlew :blockstore-probe:assembleDebug`.
- `gradlew installDebug` installs on every connected device (the tablet too when it is plugged in): install with
  `adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk`.
- The emulator cannot reach a backend started from the sandbox: test against production (unique test titles,
  cleaned up afterwards). Manual tests on the emulator: `emulator-tester` agent (`../.claude/agents/`; returns a
  verdict and screenshot paths, never changes code).

## Release APK (household phones get it as a file, no adb; `release-apk` skill in `../.claude/skills/`; Play Store releases: `../docs/play-store-app.md`)
- Signing key outside both repos: `../signing/recipedealer-release.jks` (PKCS12, alias `recipedealer`) + its password
  in `../signing/store-password.txt`; `app/build.gradle.kts` picks them up, without them the release is unsigned.
  Losing the key = no updates (uninstall + new login). The user keeps a backup. Never commit or print the password.
  Play Store AABs are signed with a separate upload key, `../signing/recipedealer-upload.jks` (alias `upload`,
  password in `upload-password.txt`); Google re-signs them with the release key (Play App Signing,
  `../docs/play-store-app.md` §3). `app/build.gradle.kts` picks the upload key when the Gradle run names a
  `bundle*` task: build the AAB and the APK in separate runs, or the APK gets the upload key too. In the sandbox
  `bundleRelease` fails in `packageReleaseBundle` ("ZipBuilder-….zip.tmp: Operation not permitted", bundletool uses
  the system temp dir): add `"-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8 -Djava.io.tmpdir=$TMPDIR"`.
- Build: `./gradlew :app:assembleRelease` (in the sandbox add `-x lintVitalAnalyzeRelease -x lintVitalReportRelease
  -x lintVitalRelease`: lint downloads its deps). Copy to `../apk/RecipeDealer-<versionName>.apk`.
- The release runs R8 (code + resources, obfuscated; rules in `app/src/main/keepRules/*.keep`) and carries only
  arm64-v8a (`bundle*` tasks keep every ABI): debug and release run different code, so test the release APK itself
  for anything reached by reflection or by name. R8 runs in full mode: a library's `-keep class X` without members
  keeps no constructor (WorkManager's Room database crashed the first R8 build at start); after adding a library,
  look for such rules in `app/build/outputs/mapping/release/configuration.txt`. To keep a debug install's login, re-sign the release APK with the
  debug key (`apksigner sign --ks ~/.android/debug.keystore --ks-pass pass:android`) and `install -r` it. Crash
  traces are obfuscated: the mapping file sits next to the APK (`../apk/RecipeDealer-<v>-mapping.txt`).
- Raise `versionCode` / `versionName` for every APK handed out; record the release in `CHANGELOG.md`. Debug builds
  are named `<versionName>-debug` (`versionNameSuffix`): test builds keep the last release's number.
- A device with the debug build (debug key) has to uninstall once before the release installs (unsent captures are
  lost; recipes come back with the login).
- Feeding files into a release build (no `run-as`): `adb push` to `/sdcard/Download/…`, open the Files app
  (`am start -a android.intent.action.VIEW -t vnd.android.document/directory -d content://com.android.externalstorage.documents/document/primary%3ADownload%2F<dir>`),
  long-press one file → Share → RecipeDealer; "Cancel" the selection before the next file (it can stay selected).

## Gotchas
- `am start` with a share while the app is on screen is delivered to the running instance – force-stop first.
- adb shell cannot grant MediaStore read access: feed test files via `run-as … cp` into the app's files dir and
  share through the app's FileProvider. Long texts: push a file and use `--es android.intent.extra.TEXT "$(cat …)"`.
  `\n` inside an adb `--es` string arrives literally, not as a newline.
- The PoC used the same package name: its leftover `shared_prefs/settings.xml` (e.g. `backgroundMode=false`) is
  read by this app. `adb shell pm clear com.gatar.recipedealer` (+ re-grant POST_NOTIFICATIONS) for a clean state.
- Older backend: a 404 without the backend's `not_found` code is a missing route (`isMissingRoute`, "Serwer nie
  obsługuje jeszcze …"); new optional request fields are omitted when empty.
