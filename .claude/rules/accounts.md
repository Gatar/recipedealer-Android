---
paths:
  - "app/src/main/java/com/gatar/recipedealer/settings/**"
  - "app/src/main/java/com/gatar/recipedealer/ui/AccountScreens.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/HouseholdScreen.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/SettingsScreen.kt"
  - "app/src/main/java/com/gatar/recipedealer/ui/ApiTexts.kt"
  - "app/src/main/java/com/gatar/recipedealer/api/**"
  - "app/src/main/java/com/gatar/recipedealer/RecipeDealerApp.kt"
  - "app/build.gradle.kts"
---

# Accounts, households, server URL

## Accounts (backend 2026-10-27, `docs/api.md` Accounts)
- `ui/AccountScreens.kt`: `LoginScreen` (login / new household / join, see "Households"; user, password, device name =
  `Settings.Global.DEVICE_NAME` or the model, editable and stored so a re-login keeps the server's device) and
  `PasswordScreen` (`PUT /v1/me/password`; current password optional for a device the admin enrolled).
  `AppContainer.signIn` / `signOut` (forgets the token locally only).
- The token is not shown anywhere (kept in `settings`). Settings → "Konto": user and device name / enrolled by the
  admin (names unknown: no endpoint returns them for a token; they come with the first login, so the text suggests
  logout + login) / logged out. "Wyloguj" always (enrolled: the dialog warns a password is needed).
- The server is fixed per release (user, 2026-11-25): `BuildConfig.SERVER_URL` = `AppSettings.SERVER_URL`
  (`https://api.recipedealer.com` since 1.1.1, `https://2.31.66.200` up to 1.1.0; `app/build.gradle.kts`), shown
  read-only in Settings with the connection test; the stored `baseUrl` of older versions is ignored, so there is no
  local mode in the app any more. A debug build may name a development server:
  `./gradlew :app:assembleDebug -PserverUrl=http://10.0.2.2:8080`. In the Claude Code sandbox the emulator cannot
  reach a backend started from the sandbox (connect timeout): test against production instead.
- Environments (user, 2026-12-01; plan `../docs/stage-environment.md` in the meta-repo): production
  (`BuildConfig.SERVER_URL`) and stage (`SERVER_URL_STAGE` = `https://stage.recipedealer.com`; a debug build's
  `-PserverUrl=…` replaces stage). `settings/AppEnvironment.kt`: `EnvironmentStore` (prefs `environment`) holds the
  choice, read once per process; `switchTo` stores it, cancels the upload work and restarts the app
  (`makeRestartActivityTask` + exit), so every part starts in the new environment. Per environment: the login
  (prefs `settings` for production, `settings-stage`; device settings stay in `settings`), captures and the recipe /
  tag / image cache (`filesDir` for production, `filesDir/stage/` for stage). Pending uploads of the other environment
  are resumed when it is chosen again. The switch (Settings → Ogólne → "Serwer") shows only when production's
  `GET /v1/me` says `environmentSwitch` (default household; remembered in `switchAllowed`), and always on stage; the
  login screen on stage offers "Wróć na produkcję". Stage marks every screen with an orange "STAGE" strip
  (`MainActivity` top bar) and notifications with the sub-text "STAGE". Default: production (also debug builds).
- A dead token: every `ApiResult.Unauthorized` (BackendClient's `onUnauthorized`, upload, workers) →
  `UploadQueue.pauseForAuth` sets `authRejected` (+ one notification, tap → login). `AppSettings.needsLogin`
  (no token or rejected) opens the login screen; back = offline use of the cache.
- `BackendClient`: 401 / 403 / 429 with an endpoint-specific code (`invalid_credentials`, `registration_disabled`,
  `too_many_requests`, …) are `Failed`, not `Unauthorized` / `Retry`; Polish texts in `ApiTexts` without the
  server's English details.

## Households (backend 2026-11-25, `docs/api.md` Households; app 2026-11-26)
- Login screen modes: "Zaloguj się" (user, 2026-11-26: "Zaloguj się nazwą i hasłem", then ——LUB—— "Zaloguj się
  jednorazowym kodem" with only the code field and an info tooltip; see login codes below) · "Nowy dom"
  (`POST /v1/auth/households`, household name; the user becomes the owner) · "Dołącz" (`POST /v1/auth/join`,
  invitation code typed as received; the server ignores case, spaces and dashes, so the field does not rewrite the
  text). The old "Załóż konto" with the registration code is gone from the UI (`BackendClient.register` stays);
  default-household members are invited by an owner now.
- `AppSettings.householdId`: the household the local cache holds (blank = installs from before households = the
  default household `DEFAULT_HOUSEHOLD_ID`). `AppContainer.signIn` empties the recipe cache, tag catalog, image cache
  and inbox when the session's `householdId` differs; `signOut(forgetData = true)` after deleting the account or the
  household. The device's own captures stay.
- Settings has three tabs (user, 2026-11-26; `SettingsScreen`): "Ogólne" (only "Testuj połączenie" for the server,
  its address is not shown; color theme, switches, tag manager, "Zapisz"), "Moje konto" and "Mój dom"
  (`ui/HouseholdScreen.kt`: `AccountState` loads `GET /v1/me` + members + invitations once per login for both tabs,
  `AccountTab`, `HouseholdTab`, `AccountDialogs`). Logged out, both account tabs show only "Zaloguj się".
- "Moje konto": user and device name (from `me`, else the stored ones), e-mail (`PATCH /v1/me`; required for an owner,
  optional for a member, shape checked like the server: `Emails.valid`), "Zmień / Ustaw hasło", "Wyloguj",
  "Usuń moje konto".
- "Mój dom" (online, reloaded every time the tab opens so the counters are current): name (owner renames), the plan
  section (`Limits` in `HouseholdScreen.kt`, backend 2026-12-08 `plan`, `premiumUntil`, `limits`, `usage` of
  `HouseholdView`): Plan (Darmowy / Premium [do …]), Przepisy "12 z 25", Przepisy AI "4 z 10" (free: `aiTotal`, whole
  life) or "w tym miesiącu" (premium: `aiMonthly`), Dodatkowe przepisy AI (credits, only when > 0), Odczyty AI bez
  przepisu (24 h), a grey hint what an AI recipe is, Użytkownicy, the dollar fuse only in the default household (a hidden
  safety net for the others), Przepisy AI według osób ("Ania: 2 w tym miesiącu, 4 łącznie"; names in the nominative,
  no gendered forms). Older backends (no `limits`): recipes, users, Claude this month as before; null = "bez limitu". One card
  per user and working device (user, 2026-11-26; a user without devices gets one card), ⋮ menu: owner "Generuj kod
  logowania" (for that device), role, remove the user, "Odłącz urządzenie" (any); member: "Odłącz urządzenie" (own),
  invitations (owner: create → code shown once + system share sheet, list, revoke), "Usuń dom" (owner, not the
  default household). Revoking this device signs out locally.
- E-mail addresses (backend 22df8e9): every owner needs one; "Zrób właścicielem" is disabled for a user without one
  (`Member.hasEmail`). An owner from before addresses (`Me.ownerWithoutEmail`) gets a banner in both tabs and its owner
  actions (rename, invite, ⋮ menu) are disabled until it sets one; recipes keep working. "Nowy dom" requires an
  address, "Dołącz" takes an optional one (omitted when empty).
- Login codes: an owner's "Generuj kod logowania" (`POST /v1/household/members/{userId}/login-code`, also for itself)
  shows the code once with the share sheet; "Zaloguj się jednorazowym kodem" (`POST /v1/auth/login-code`) logs that
  device into the account. The user types only the code (user: simplest possible, the owner vouches). A code generated
  on a device card (`{"deviceId"}`) logs in as that device: same device id and name, its old token stops working, no
  duplicate. A code without a device uses the device name field's value (stored or default); a working device of that
  name gets the new token. The app stores the name from `GET /v1/me`. A new code replaces the user's earlier one.
  Revoking a device frees its name (server V23): a later login with it adds a new device.
- Errors: `owner_required`, `last_owner`, `default_household`, `household_limit_reached`, `invalid_invitation_code`,
  `recipe_limit_reached`, `llm_budget_exceeded`, `capture_id_taken`, `not_retryable`, `retry_limit_reached`,
  `recipe_too_large` have Polish texts (`ApiTexts`). Which AI limit (plan's AI recipes, readings without a recipe in
  24 h, monthly cost fuse) comes only as the server's English message (`CaptureView.message`, or `details` of a 409
  `llm_budget_exceeded`): `ApiTexts.aiLimitText` matches the start of `ProcessingService`'s constants (keep them in
  step) and `replacesMessage` then hides the English message; an unknown message keeps the generic text plus it. Reasons
  `RECIPE_LIMIT_REACHED` (the decision screen shows the candidates again: `Inbox.canDecide`; no "Spróbuj
  ponownie") and `LLM_BUDGET_EXCEEDED` ("Spróbuj ponownie" stays offered; the server answers 409 while the limit holds and reads the capture by itself once it allows).
