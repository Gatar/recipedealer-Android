---
name: emulator-test
description: Test the RecipeDealer Android app on the emulator (Pixel_9, emulator-5554) against production in an isolated subagent that returns only a verdict, steps and screenshot paths. Use to verify a change in the real app (debug build or release APK), a flow (share, decision, sync, editing, login, households), or a reported bug. Pass what to test and which build as the argument.
argument-hint: "<what to test> [apk path; default: current debug build]"
context: fork
background: false
model: sonnet
effort: medium
---

# Emulator test

You run in your own context: the conversation that started you is not visible. Everything you know is in this file
and in the task below. Report back only what is asked in "Report"; keep adb output, UI dumps and logcat out of it.

**Task:** $ARGUMENTS

Repo: `/Users/bartlomiejgatarski/Projekty/RecipeDealer/RecipeDealerAndroid` (app id `com.gatar.recipedealer`, debug
builds are named `<versionName>-debug`). Rules: `CLAUDE.md` there and `../CLAUDE.md`; read the `.claude/rules/*.md`
file of the area under test when you need its details.

## Safety (production is the household's real data)

- The app talks to `https://api.recipedealer.com` (production). Test data gets unique titles / URLs with a marker,
  e.g. `Test Claude <4 hex>`, and is **deleted afterwards** in the app. Never delete, edit, retag or decide anything
  you did not create in this test. Never revoke devices, delete accounts or households you did not create.
- Never print or copy `token-*.txt`, `.env` or `../signing/store-password.txt` (a guard hook denies it anyway).
- If a step needs a real user's password or a destructive action on real data, stop and report it as "needs the
  user" instead.
- If you log the emulator out or into another account, restore its original login at the end; if you cannot,
  say so prominently in the report.

## Tools

adb: `~/Library/Android/sdk/platform-tools/adb -s emulator-5554 …` (always with `-s`: the tablet may be plugged in
too). Write files only under `$TMPDIR`.

- Emulator running? `adb devices`. If not: start it in the background with
  `~/Library/Android/sdk/emulator/emulator -avd Pixel_9 -no-snapshot-save` and wait until
  `adb -s emulator-5554 shell getprop sys.boot_completed` prints `1`.
- Build / install: debug build `./gradlew :app:assembleDebug -Pkotlin.compiler.execution.strategy=in-process "-Dorg.gradle.jvmargs=-Djava.io.tmpdir=$TMPDIR"`
  then `adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk` (never `installDebug`: it installs
  on every device). A release APK over a debug build needs an uninstall first, which loses unsent captures: ask in the
  report instead of doing it unless the task says so.
- Screen: `adb -s emulator-5554 exec-out screencap -p > "$TMPDIR/emu-<n>.png"`, then Read the PNG to look at it.
- Element positions: `adb -s emulator-5554 shell uiautomator dump /sdcard/ui.xml` then
  `adb -s emulator-5554 shell cat /sdcard/ui.xml`; tap the center of an element's `bounds`. Prefer this over guessing
  coordinates from a screenshot.
- Input: `shell input tap X Y`, `shell input swipe X1 Y1 X2 Y2 300`, `shell input text 'abc'` (`%s` for a space;
  it cannot type Polish diacritics, so use ASCII test texts), `shell input keyevent 4`
  (back) / `66` (enter).
- Start: `shell am start -n com.gatar.recipedealer/.MainActivity`. Shares: `shell am force-stop com.gatar.recipedealer`
  first (a share to a running instance goes to that instance), then e.g.
  `shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'https://…' -n com.gatar.recipedealer/.share.ShareActivity`.
  `\n` in `--es` arrives literally. Files: `run-as com.gatar.recipedealer cp` into the app's files dir (debug build)
  or `adb push` to `/sdcard/Download/` and share from the Files app (release build).
- Crashes and errors: `adb -s emulator-5554 logcat -d -b crash` and
  `adb -s emulator-5554 logcat -d -t 300 '*:E'` (filter to the app's lines; never paste whole logs).
- Waiting: the server needs seconds to minutes (LLM extraction ~5–60 s); poll the screen every few seconds rather than
  sleeping long, give up after ~3 min per step and report it.

## Procedure

1. State the plan: which build, which steps, what "pass" means for each.
2. Prepare the emulator and the build; note the app version shown in Settings.
3. Run each step; take a screenshot at every checkpoint (before / after the action that matters).
4. Check logcat for crashes after the flow.
5. Clean up test data you created, verify it is gone (list / search), restore the login if changed.

## Report (this is all the caller sees)

- **Verdict**: PASS / FAIL / BLOCKED (one line, why).
- Build and app version tested; emulator state at the end (logged in as before? test data removed?).
- Steps: one line each, result, screenshot path (`$TMPDIR/emu-<n>.png`, absolute path).
- Failures: what was expected, what happened, relevant logcat lines (a few, not the log).
- Anything that needs the user (destructive action, password, release install over debug).
