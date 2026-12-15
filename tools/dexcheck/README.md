# dexcheck

An offline check for release APKs. It looks for the one kind of bad instruction that made the 6eff285 release build crash at launch on the wall tablet (a `VerifyError` on the minified wall screen). R8 reused a register that still held the upper half of a `long` parameter, then tested that register for null. Android's verifier refuses the whole class when it sees that, so the app dies in `MainActivity.onCreate`. See `docs/review/verify-error.md`.

`scanall.py` walks every method in the disassembled dex and runs `mv.py`, a small approximation of the Android 6 method verifier's register-type rules. It reports only mistakes involving the halves of `long` and `double` values. It follows normal control flow only (not `catch` handlers, and `switch` cases only in part), so it can miss things. A clean result means this known failure is absent, not that the APK is proven to install.

## Run it on a release APK

You need Python 3 and `dexdump` from the Android SDK build-tools (for example `build-tools/36.1.0/dexdump.exe`). Work in a scratch folder outside the repo.

1. Unzip the APK and take the `classes*.dex` files (there may be more than one).
2. Disassemble each: `dexdump -d -l plain classes.dex > classes.txt`, and the same for `classes2.dex` and so on.
3. Run `python -I tools/dexcheck/scanall.py classes.txt classes2.txt`.

A clean build prints no method lines, only the closing summary with `with wide problems: 0`. A bad build prints the method and the instruction, for example `if-nez v6, 043f` with `if-nez on JH`. The "other problems (noise)" count is expected to be non-zero and can be ignored.

Run this on every release APK before installing it on the tablet.
