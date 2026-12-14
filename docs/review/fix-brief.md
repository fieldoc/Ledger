# Fixer brief (shared)

You fix one batch of review findings in ToDoWallApp (Android, Kotlin, Compose; a wall tablet on Android 6 / API 23 driven by a rotary encoder with exactly three inputs: rotate clockwise, rotate counter-clockwise, click; plus a touch phone mode).

Checkout: `C:\Users\glm_6\Documents\ToDoWallApp\.claude\worktrees\yoga-tablet-optimization-322eba`, branch `claude/code-review-process-65c10d`. Work only here. Do not switch branch, push, merge, stash, or touch `main`. Do not start subagents.

Read first: `CLAUDE.md`, `docs/review/SORTED.md`, and for each item in your batch the finding blocks and the verdict blocks it names (ids are in `docs/review/findings/*.md` and `docs/review/verdicts/*.md`; grep for the id). The verdict's "corrected failure case" wins over the finding where they differ. Read the matching `docs/claude/*.md` before working in that area.

Rules:
- Other fixers ran before you on this branch. Run `git log --oneline -30` and re-read any file before editing it. Build on what is there; do not undo it.
- One finding group, one commit. Conventional Commits with a scope, e.g. `fix(sync): ...`. Plain subject saying what the user now sees. End every commit message with the line `Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>`. Stage only the files you changed, by path. Never stage `docs/review/`, `local.properties`, `*.hprof`, `nul` or `bash.exe.stackdump`.
- Add a unit test with each fix where one is possible (pure logic, view-model logic with fakes that already exist in `app/src/test`). Don't invent a test harness for Compose UI.
- Smallest change that fixes the failure case. No refactors, no renames, no new dependencies, no dependency upgrades. minSdk stays 23: no API above 23 without a `Build.VERSION.SDK_INT` guard.
- Wall rules: every overlay and action must work with rotate and click only; route task clicks through `EncoderClickDetector`; colours from `WallColors`; coral only for focus and the one main action; urgency amber only. Phone rules: colours from `MaterialTheme.colorScheme`, type from `MaterialTheme.typography`, sizes from `Spacing`. Never add `temperature`, `top_p` or `top_k` to a Claude call.
- User-facing text: plain sentence case, short, calm. No raw exception class names shown to the user.
- If a fix needs a design decision the brief did not make, or turns out much bigger than a small change, skip it and say so in your report. Do not guess.
- Before each commit run, from the checkout root in Git Bash: `export JAVA_HOME="C:/Program Files/Android/Android Studio/jbr"; ./gradlew testDebugUnitTest`. It must pass. Before your final report also run `./gradlew lintDebug` and report the error count. If a test that existed before you now fails, fix your change, not the test, unless the test pinned the bug (then say so).
- No adb, no device.

Final report to the lead, short: one line per item (fixed + commit hash, or skipped + why), the last test and lint result, and anything the next fixer should know.
