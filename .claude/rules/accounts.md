---
paths:
  - "app/src/main/java/com/gatar/recipedealer/settings/**"
  - "app/src/main/java/com/gatar/recipedealer/ui/AccountScreens.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/HouseholdScreen.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/Identity.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/Pairing.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/SettingsScreen.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/ApiTexts.kt"
  - "app/src/main/java/com/gatar/recipedealer/api/PairingCodes.kt"
  - "app/src/main/java/com/gatar/recipedealer/account/**"
  - "app/src/main/java/com/gatar/recipedealer/RecipeDealerApp.kt"
  - "app/build.gradle.kts"
---

# Accounts, households, server URL

Dated history, stage notes and rejected options: `docs/decisions.md` ("Accounts"). Reasons behind the model:
`../docs/accounts-simplification.md` (read one section, not the whole file).

## Accounts (backend `docs/api.md` "Logins and sessions", "Households")
- Model: a household has persons (names, no logins), their devices and one owner whose login is Google or an e-mail
  address (plus an optional backup address). Every login ends in a single-use **ticket**; a ticket, a pairing code
  or a restore ticket gives the device a **Session** (`token`, `me`). No passwords, roles,
  login codes or invitations. App 1.x cannot talk to the backend.
- `ui/AccountScreens.kt` `LoginScreen` (route `login`, opened while `needsLogin`): the welcome flow (plan §2) as a
  small state machine (`Step`): "Dołącz do domu" (Google code scanner or a typed code → `POST /v1/auth/pair/preview`
  → "Kim jesteś?" with the owner greyed out) · "Zaloguj się lub załóż dom" (Google or e-mail code → ticket; with a
  household → "Kim jesteś?" with the owner preselected; without one → "Czy ktoś z domowników już używa aplikacji?"
  → "Jak masz na imię?" → `POST /v1/auth/sessions` founds a household) · "Pomiń" (preview mode, below). "Kim jesteś?": a new name already in the household asks "To Ty?" first; a full household (preview /
  ticket `devices`, or 409 `device_limit_reached` with `replaceCandidate`) asks before replacing the least recently
  used device (`replaceDeviceId`). An expired ticket / used code goes back to the login / code step. Device name =
  the stored one or `Settings.Global.DEVICE_NAME` / the model, model = `Build.MODEL`; renamed later in "Moje konto".
- `ui/Identity.kt`: `googleTicket` (nonce from `POST /v1/auth/google/nonce` → Credential Manager
  `GetSignInWithGoogleOption` with `BuildConfig.GOOGLE_SERVER_CLIENT_ID`, the web client → `POST /v1/auth/google`;
  null = cancelled; googleid 1.1.1, newer ones need Kotlin 2.4 metadata), `EmailCodeLogin` (address → code; paste,
  sent at 6 digits, 60 s countdown to "Wyślij ponownie", spam hint; `purpose` only changes the mail),
  `IdentityDialog` (a login for one action on a working device: owner confirmation, new address, accepting a
  handover, claiming; on another person's device the code comes first and Google warns that it adds the account to
  the phone). The Google button on the welcome screen carries that warning as a hint.
- `ui/Pairing.kt`: `scanPairingCode` (ML Kit Google code scanner through Play services, no camera permission),
  `PairingCodes.fromScan` (`api/PairingCodes.kt`: the `/j#CODE` link or a bare code, alphabet without 0/O/1/I/L),
  `qrCode` (zxing) and `PairingCodeDialog` (QR of `url`, the code `ABCDE-FGHJK`, expiry, the warning "Kod daje
  dostęp do wszystkich przepisów domu", share sheet with the same warning).
- `AppContainer.signIn(session)` stores the token and the names (`remember(me)`: person, device, household name and
  id; also after every `GET /v1/me`); a session of another household empties the recipe / tag / image cache and the
  inbox. `signOut(forgetData)` after "Odłącz to urządzenie" (cache kept), "Usuń mnie z domu" and deleting the
  household (cache dropped). The person's name is stored under the old `userName` key.
- A dead token: every `ApiResult.Unauthorized` (BackendClient's `onUnauthorized(reason)`, upload, workers) →
  `UploadQueue.pauseForAuth(context, reason)` sets `authRejected` and `revokedReason` (+ one notification, tap →
  welcome screen). 401 `device_revoked` carries `reason` (`RevokeReasons`: `person_removed` → "Nie należysz już do
  domu „…”", `household_deleted`, else "To urządzenie zostało odłączone"), shown on the welcome screen with the
  stored household name.
- `BackendClient`: 401 / 403 / 429 with an endpoint-specific code are `Failed`, not `Unauthorized` / `Retry`; 503
  `google_disabled` / `email_login_disabled` / `llm_unavailable` are `Failed` too. `Failed.body` keeps the whole
  error object (not part of equality) for `replaceCandidate()`. Polish texts in `ApiTexts.accountErrorText`;
  `email_domain_invalid` names the domain (`accountErrorFor`).
- Settings tabs (`SettingsScreen`): "Ogólne", "Moje konto" (person name and device name with ✎, household, "Odłącz
  to urządzenie", "Usuń mnie z domu" except for the owner; "Eksport danych domu" for everyone, see below; at the bottom, also logged out, links to the privacy policy
  and the terms on recipedealer.com, which Google Play wants inside the app) and "Mój dom" (`ui/HouseholdScreen.kt`). Logged out both
  account tabs only offer the welcome screen.
- "Mój dom" (`AccountState` loads `GET /v1/me` + `GET /v1/household/persons`, every time the tab opens): banners for
  "Zostań właścicielem domu" (`canClaimOwner`, migrated household) and a handover (to me: "Przyjmij dom" with my own
  login; from me: "Anuluj przekazanie"); the name (anyone renames it); the owner with its logins (addresses visible
  to all) and, in owner mode, "Zmień główny sposób logowania", backup address add / change / promote / remove; the
  plan counters (`Limits`: recipes, AI recipes incl. `aiCarried`, credits, misses, devices, AI per person); one card
  per person with its devices (model, last use, a hint after 90 days unused) and ⋮ menus (rename oneself / own
  devices; owner mode also others, "Przekaż dom", "Usuń z domu"); "Dodaj urządzenie lub domownika" (anyone);
  "Usuń dom" (owner mode, not the default household).
- Owner confirmation: `AccountState.run` turns 403 `owner_confirmation_required` into an `IdentityDialog` (owner's
  addresses as a hint) → `POST /v1/household/owner-confirmation` → the same action again. Identity changes (logins,
  handover, deletion) always ask (the server uses the confirmation up); the new login's ticket is taken first and
  stays valid while the owner confirms. Owner mode = the owner, or another person who chose "Jestem właścicielem
  (…) i działam z tego urządzenia" (one action per confirmation there).

## Household data export (terms section 7, backend `POST /v1/household/export`)
- "Moje konto" → "Eksportuj dane domu" (`ExportSection` in `ui/HouseholdScreen.kt`), any person, no owner
  confirmation: the system save dialog (`CreateDocument("application/zip")`, no storage permission) →
  `BackendClient.exportHousehold(out)` streams the ZIP into the chosen file (`slowClient`). The same ZIP for everyone:
  the whole household. A failure deletes the half-written file (`DocumentsContract.deleteDocument`).
- Once per 30 days per household (all devices share it): 429 `export_limit_reached` → the date from `nextExportAt`
  (`longDate`) and privacy@recipedealer.com for an earlier one; 409 `export_running`; missing route → "Serwer nie
  obsługuje jeszcze eksportu". The server does not count a cut-off export, so retrying is safe.

## Preview mode (plan §3)
- No token: the welcome screen opens by itself until "Pomiń" (`welcomeSkipped`, per environment; a dead token always
  opens it). `AppSettings.signedIn` / `showWelcome`. `AppContainer.backend()` is null without a token, so nothing
  reaches the server before a login (sync, inbox, photos, dictation, workers; checked in the stage Caddy log). Two
  exceptions: a social video share reads `GET /v1/client-config` anonymously (the switch, `capture.md`), and crash
  reports the user agreed to go without a token (`crash-reports.md`).
- Bundled samples in the app's language (`SampleRecipes.assetFor(Locale.getDefault().language)`): Polish
  `assets/samples/starter.json`, every other language `starter-en.json` (same dishes, sketches and times in British
  English); both byte-identical to the backend's packs (`SampleRecipesTest` compares them), which a new household
  gets by the same rule (`language` in `POST /v1/auth/sessions`; an app before 2.11.0 sends none: Polish). Seeded into an empty cache as `sample-N` (`RecipeCache.seedBundledSamples`,
  `CachedRecipe.bundled`); a cache of only bundled samples in another `recipe.language` is swapped at the next
  seed (a language change recreates the activity, `AppNavHost` seeds again); a
  login drops them (`removeBundledSamples`), the new household's server copies come with the sync (`sample: true`).
  Both show "Przykład" in the list.
- Account gate = the welcome screen with `gate` (`Routes.login(gate)`, `MainActivity.GATE_*`): a card says why
  (capture / edit / dictation), "Pomiń" reads "Nie teraz". Edit and tag icons of a bundled recipe or without a token
  open it. A capture delivered without a token stays `QUEUED` with `needsAuth` (`UploadQueue.enqueue`), sets
  `AppContainer.accountGate` (the app opens the gate) and notifies "Twój przepis czeka"; it waits in "Czeka na
  Ciebie" as "Czeka na konto" with "Zaloguj się" and goes out by itself after the login (`signIn` → `resume`).
- Strip "Zaloguj się, żeby dodawać własne przepisy" on the recipe list and in Settings → Ogólne; no popups.

## Restore keys (plan §6; Block Store is not used, see decisions)
- `account/RestoreKeys.kt`: Credential Manager Restore Credentials (androidx.credentials 1.6.0, Play services ≥ 24.22,
  Android 9+, below minSdk 30). One key per app on a phone; the system moves it to a new
  phone (device-to-device, or the E2E-encrypted Google backup when the phone has a screen lock and backup on; else
  `E2eeUnavailableException` → created with `isCloudBackupEnabled = false`). Uninstall / `pm clear` delete it.
- Registration: `AppContainer.ensureRestoreKey(activity)` (MainActivity, whenever signed in): `GET /v1/me`
  `restoreKey` false (null = backend without restore keys: nothing), or `EnvironmentStore.restoreKeyFor` names the
  other environment → `POST /v1/me/restore-key/options` → `createCredential` → `PUT /v1/me/restore-key`.
- First start without a login (`restoreChecked` false, per environment; a login, "Pomiń" and every definite answer
  set it): `LoginScreen` step `Restoring` signs a local challenge first (no server call without a key); the key's
  `userHandle` names its environment (`stage.recipedealer.com` → stage: `switchTo`); then `POST /v1/auth/restore/
  options` → sign → `POST /v1/auth/restore` → "Kim jesteś?" (`Step.Who.restore`: the old person preselected, the
  owner selectable only when it was the owner's phone, no "Nowa osoba") → `POST /v1/devices/rotate` with the ticket.
  403 `invalid_restore_key` → the key is cleared, the welcome screen says so once.
- `signOut` (Odłącz, Usuń mnie z domu, household deleted) clears the key when it belongs to this environment.
- Emulator test: never uninstall / `pm clear`; a "new phone" = delete `shared_prefs/settings-stage.xml` and
  `files/stage` with `run-as` while on stage.

## Deleted household (plan §8)
- A household the owner deleted can be restored for 30 days; its devices are **paused**: 403 `household_deleted` with
  `restorableUntil` → `ApiResult.Unauthorized(403, RevokeReasons.PAUSED, until)` (not from the server: our own
  reason) → `pauseForAuth` stores `revokedReason` + `restorableUntil`; the token stays. The welcome screen says
  "Dom „…” został usunięty. Właściciel może go przywrócić do {data}" (`longDate`); on opening it checks
  `GET /v1/me` once and goes on when the household came back (`AppContainer.resumeAfterRestore`).
- Any new Session while paused (pairing code elsewhere, a new household) first sends `POST /v1/devices/disconnect`
  with the old token (`signIn`), so the device does not come back with the old household.
- The owner's login with `Ticket.deletedHousehold` → step `RestoreHousehold`: "Przywróć dom" / "Zacznij od nowa"
  (confirmation with the recipe count) → `POST /v1/auth/household/restore`, with the paused token when this device
  is paused (`token` null: goes on), else a new owner device (`signIn`). Permanent deletion at once: mail to
  privacy@recipedealer.com (text on the screen).
- "Usuń dom" does not sign out: `afterHouseholdDeleted` calls `GET /v1/me`, the 403 (or 401 `household_deleted`
  for an empty household, deleted for good at once) opens the welcome screen with the right text. The cache stays.

## Server and environments
- The server is fixed per release: `BuildConfig.SERVER_URL` = `AppSettings.SERVER_URL`
  (`https://api.recipedealer.com`; `app/build.gradle.kts`), shown read-only in Settings with the connection test;
  the stored `baseUrl` of older versions is ignored, so there is no local mode in the app. A debug build may name a development server:
  `./gradlew :app:assembleDebug -PserverUrl=http://10.0.2.2:8080`. In the Claude Code sandbox the emulator cannot
  reach a backend started from the sandbox (connect timeout): test against production instead.
- Environments (plan `../docs/stage-environment.md` in the meta-repo): production
  (`BuildConfig.SERVER_URL`) and stage (`SERVER_URL_STAGE` = `https://stage.recipedealer.com`; a debug build's
  `-PserverUrl=…` replaces stage). `settings/AppEnvironment.kt`: `EnvironmentStore` (prefs `environment`) holds the
  choice, read once per process; `switchTo` stores it, cancels the upload work and restarts the app
  (`makeRestartActivityTask` + exit), so every part starts in the new environment. Per environment: the login
  (prefs `settings` for production, `settings-stage`; device settings stay in `settings`), captures and the recipe /
  tag / image cache (`filesDir` for production, `filesDir/stage/` for stage). Pending uploads of the other environment
  are resumed when it is chosen again. The switch (Settings → Ogólne → "Serwer") shows only when production's
  `GET /v1/me` says `environmentSwitch` (default household; remembered in `switchAllowed`), and always on stage; the
  welcome screen on stage offers "Wróć na produkcję". Stage marks every screen with an orange "STAGE" strip
  (`MainActivity` top bar) and notifications with the sub-text "STAGE". Default: production (also debug builds).
