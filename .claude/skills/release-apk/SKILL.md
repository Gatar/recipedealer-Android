---
name: release-apk
description: Build a signed release APK of the RecipeDealer Android app for the household's phones and tablet (version bump, signed assembleRelease, copy to ../apk, notes in CLAUDE.md, commit). Use when the user asks for a release, a new APK, a version for the phones, or "wydanie".
---

# Release APK

Phones get the APK as a file (no Play Store, no adb). Rules: `../../CLAUDE.md` ("Release APK") and
`../../../CLAUDE.md` ("Deployment order"). Never print or copy `../signing/store-password.txt` (the guard hook
denies it); Gradle reads it itself.

## 1. Before building

Check and report; stop and ask if one fails.

- **Backend first**: every endpoint / field the new version uses is deployed on production. Compare the app's new
  calls (`git diff <last release commit> -- app/src/main/java/**/api/`) with `../RecipeDealerBE-PoC/docs/api.md` and
  the backend's `git log origin/main`; if backend work is undeployed, deploy it first (`deploy-backend` skill).
- The app still tolerates an older backend (missing route → `isMissingRoute`, new optional request fields omitted
  when empty).
- Working tree clean (`git status`), JVM tests green:
  `./gradlew :app:testDebugUnitTest -Pkotlin.compiler.execution.strategy=in-process "-Dorg.gradle.jvmargs=-Djava.io.tmpdir=$TMPDIR" "-PtestTmpDir=$TMPDIR"`
- The signing key exists: `ls ../signing/recipedealer-release.jks` (only `ls`; without the key the release is
  unsigned and cannot update the installed app).

## 2. Version

In `app/build.gradle.kts` raise `versionCode` by 1 and set `versionName`. Ask the user for the name if it is not
obvious (patch for fixes, minor for features; recent: 1.1.0 = households, 1.1.1 = domain). Every APK handed out
gets a new `versionCode`.

## 3. Build

```bash
./gradlew :app:assembleRelease -x lintVitalAnalyzeRelease -x lintVitalReportRelease -x lintVitalRelease -Pkotlin.compiler.execution.strategy=in-process "-Dorg.gradle.jvmargs=-Djava.io.tmpdir=$TMPDIR"
```
(lint is skipped because it downloads its dependencies, which the sandbox blocks.)

Check the result before copying:
- `~/Library/Android/sdk/build-tools/37.0.0/apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk`
  → verified, signer is the `recipedealer` key (not the debug key).
- `~/Library/Android/sdk/build-tools/37.0.0/aapt2 dump badging app/build/outputs/apk/release/app-release.apk`
  → `versionCode` / `versionName` are the new ones.

Copy to `../apk/RecipeDealer-<versionName>.apk` (never overwrite an existing file there: a name that exists
means the version was not raised).

## 4. Optional: smoke test on the emulator

Only when the user wants it or the release changes login / sync: install the release over the previous one on the
emulator (`~/Library/Android/sdk/platform-tools/adb -s emulator-5554 install -r ../apk/RecipeDealer-<versionName>.apk`;
a device with the debug build must uninstall first, which loses unsent captures), open the app, check login, sync
and photos against production. Test data on production gets unique titles and is deleted afterwards.

## 5. Record and commit

- Add the release to the version list in `CLAUDE.md` ("LLM extraction" → release lines): version, versionCode,
  date, what changed since the previous release, what was verified and where, and that the release APK itself is
  not installed yet (until the user says so).
- Commit `app/build.gradle.kts` + `CLAUDE.md`: `Release <versionName> (versionCode <n>)` with the attribution
  trailer. Do not push unless the user asks (then `git push` as a standalone command from inside the repo).

## 6. Report

Path of the APK, version / versionCode, signer check, tests, what was and was not verified, and what the user does
next (send the file to the phones; a device on a debug build uninstalls first; ≤ 1.1.0 cannot reach the server).
