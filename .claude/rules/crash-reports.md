---
paths:
  - "app/src/main/java/com/gatar/recipedealer/crash/**"
  - "app/src/main/java/com/gatar/recipedealer/ui/CrashConsentDialog.kt"
  - "app/src/main/java/com/gatar/recipedealer/RecipeDealerApp.kt"
---

# Crash reports

Plan and decisions: `../docs/crash-reporting.md` (meta-repo); backend `POST /v1/diagnostics/crash-reports`
(`../RecipeDealerBE-PoC/docs/api.md`). Our own mechanism only, no crash SDK (user, 2026-12-15).

- `CrashReporter.install` is the first call of `RecipeDealerApp.onCreate`, before `AppContainer`: the
  `UncaughtExceptionHandler` must not touch `container`; it writes a file (`CrashStore`, `files/crash-reports/`, both
  environments, each file names its own) and always passes the crash on to the previous handler. Out of memory while
  building the report: written without messages and context.
- `CrashReporter.afterStart` (IO, after the container): `ApplicationExitInfo` since `exitInfoSince` (the first start
  only sets it, so old history is never reported), the app's own process only (WebView renderers are the package's
  too): ANR (text dump), native crash (Tombstone protobuf from API 31, read up to 16 MiB, gzipped, as base64 up to the server's 1 MiB;
  `retrace-crash.sh --tombstone` unpacks it; without one, `tombstoneNote` says why in `exitDescription`: none from
  Android, unreadable, or over the limit), `REASON_CRASH`
  only when the handler did not record that pid (`handledPids`) and no native crash of that pid is in the list
  (Samsung, Android 17, records a native crash twice), low memory only when visible (never asks). Other exit reasons (`EXIT_SELF` incl. the environment switch,
  `USER_REQUESTED`, updates) are ignored.
- Consent (`CrashConsent`, own prefs `crash-reports`, a device setting): `UNASKED` (files kept, the dialog may ask,
  at most once a day), `ALWAYS` (dialog "Wysyłaj zawsze" or the Settings switch), `NEVER` ("Nie wysyłaj" or the switch
  off: nothing recorded, files deleted). "Tylko tym razem" marks the waiting files `approved` and stays `UNASKED`. No
  pre-ticked box (Planet49): the highlighted button is the one-tap way to automatic sending.
- `CrashReportWorker` (unique `crash-reports`, network): only files of the current environment, with the token when
  signed in, else `anonymousBackend()`; at most 20 a day (`trySend`); 400 / 413 dropped, 429 kept, missing route or
  network retried; at most 10 files, 7 days. `GET /v1/client-config` `crashReports` false (admin switch): no dialog,
  no sending (`ClientSwitches.crashReports`, cached value at start).
- Debug builds record only on stage (`BuildConfig.DEBUG` + environment). Settings → Ogólne → "Serwer" (folded by default) shows, where the environment switch shows (default household, stage), in every build "Crash tests": main thread (cause + suppressed), background thread, ANR, native (SIGSEGV), out of memory; none touches the server.
  The ANR test needs taps during its 20 s freeze (emulators declare an ANR after 15 s). `adb shell am crash --user 0 com.gatar.recipedealer` also works (without `--user` it may hit the WebView sandbox process).
- Context (`CrashContext`): the screen as the route template (nav destination in `AppNavHost`, `ShareActivity`), the
  recipe id on `recipe/…` routes, captures in progress with source type, URL, file type / size and stage
  (`CaptureProcessor.run` wraps the extractor in `CrashContext.Element`; `WebCapture` sets `ocr` /
  `transcription`; `UploadWorker` sets `upload`). `setProcessStateSummary` (128 bytes, `screen|captureId|stage`)
  carries it to the next start for ANRs and native crashes.
- Release stack traces are obfuscated: keep each release's mapping (`release-apk`), retrace off the phone.
