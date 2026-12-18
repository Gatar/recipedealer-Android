---
paths:
  - "app/src/main/java/com/gatar/recipedealer/ui/FeedbackDialog.kt"
  - "app/src/main/java/com/gatar/recipedealer/settings/ClientSwitches.kt"
---

# Feedback ("Wyślij opinię")

Plan: `../docs/feedback.md` (meta-repo); backend `POST /v1/feedback` (`../RecipeDealerBE-PoC/docs/api.md`).

- Entry points: Settings → Ogólne (`GeneralTab`) and the phone's ⋮ menu below "Dodaj domownika/urządzenie"
  (`PhoneMenu`, `onFeedback`); the tablet has no menu, only Settings. Shown only when signed in (not preview mode)
  and `ClientSwitches.feedback` is true. That switch is **off until the server says on** (missing in older backends,
  never fetched → hidden), unlike `socialVideoMedia` / `crashReports`.
- `FeedbackDialog` + `FeedbackViewModel` (`viewModel(key = "feedback")`, reset on open and close; a rotation keeps the step and text through a saveable `started` flag; the content scrolls in landscape): Choose → Edit
  (typed) or Recording → Transcribing → Edit (voice, the text read from the recording, open to corrections) →
  Sending → Sent. Taps outside do not close it.
- Voice reuses `DictationRecorder` with a 3-minute `maxDurationMs` and `POST /v1/transcriptions`; the file sits in
  `cacheDir/feedback/` until a successful transcription, "Napisz zamiast tego", cancel or `onCleared`; after a
  retryable error it stays for "Spróbuj ponownie". Only text goes to `/v1/feedback`, never audio. Debug builds use
  the dictation's test recording (`files/dictation-test.m4a|wav`) on the emulator.
- Microphone permission as in the dictation: after the grant the user taps "Nagraj" again.
- Sent along: `source` `text|voice`, `audioSeconds`, version name / code, build type, `Locale.getDefault()` tag,
  `origin` `settings|menu`. Errors: 403 `feedback_disabled`, 429 `feedback_limit_reached`, missing route.
