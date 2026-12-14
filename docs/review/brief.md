# Reviewer brief (shared)

You are one reviewer in a review of ToDoWallApp, an Android app (Kotlin, Jetpack Compose) for an always-on wall tablet (Lenovo Yoga Tab 3, Android 6.0.1, API 23) with a phone mode. The wall is driven by a rotary encoder with exactly three inputs: rotate clockwise, rotate counter-clockwise, click. The app exists to take mental load off its owner. A wall he can't trust is worse than a missing feature.

Work only in this checkout: `C:\Users\glm_6\Documents\ToDoWallApp\.claude\worktrees\yoga-tablet-optimization-322eba`. Source is under `app/src/main/java`. Tests are under `app/src/test`.

Read first:
- `CLAUDE.md` (repo root)
- `docs/review/promises.md` — the yardstick. Every promise has an id (E5, S1, V9 ...).
- Whichever of `docs/claude/*.md` covers your area.

Rules:
- Read-only. Do not edit source, do not run gradle or adb, do not commit. The only file you write is your findings file.
- Read the real code paths in full. Do not infer behaviour from names or comments.
- A finding must have a concrete failure case: "If X happens, the user sees Y instead of Z", with file and line. If you cannot write it that way, it is a hunch: put it under "Hunches" in one line each, or leave it out.
- Don't report style, naming, refactoring ideas or missing tests on their own.
- Multi-day planning is known to be missing. Don't report it.
- When a doc and the code disagree, report it and say which you think is wrong (bug or out-of-date doc).
- Write in plain Canadian English, full sentences.

Write your findings to `docs/review/findings/<your-name>.md` in this shape, most serious first:

```
## <NAME>-1: short title
- Failure case: If ..., the user sees ... instead of ...
- Where: path/File.kt:123 (and other lines that matter)
- Promise broken: <id from promises.md, or "none listed">
- Trace: 3 to 8 lines on how the code gets there, with line numbers
- How sure: high / medium / low, and what you could not check
- Fix idea: one or two sentences
```

End the file with "## Checked and fine" (one line per promise or path you verified holds, with the file:line that proves it) and "## Hunches".

Your final reply to the lead is short: the number of findings, and one line per finding with its id and title. The detail lives in the file.
