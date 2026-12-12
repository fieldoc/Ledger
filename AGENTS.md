# AGENTS.md

`CLAUDE.md` in this folder is the full guide for coding agents working on this repo. Read it first. The rules that matter most:

- The wall is driven by a rotary encoder with exactly three inputs: rotate clockwise, rotate counter-clockwise, click. No letter keys, no Escape, no hold or long-press. Never design for any other input.
- Follow the settled design specs in `docs/claude/design-decisions.md`. The look is calm and quiet: no gamification, no alarming colours.
- Build with `gradlew assembleDebug`. Run `gradlew lint` and `gradlew test` before committing code, and report the results.
- Never commit credentials, keystores, `local.properties`, `*.hprof` heap dumps or build output.
