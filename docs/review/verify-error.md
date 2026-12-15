# Why the 6eff285 release build crashes at launch (VerifyError on class vw1)

Written 14 December 2026, from the release build of `main` at 6eff285 (mapping and APK dated 18:02 that day), the tablet's logcat, and the dex inside the APK. Nothing was built, installed or edited to find this.

**Short version.** R8 put one bad instruction into the minified wall screen. While checking whether the energy profile parameter has changed, it tests register v6 for null, but that register holds the upper half of the new `undoSerial: Long` parameter at that moment. Every version of Android's verifier rejects that, so the whole class holding the wall screen is refused and the app dies in `MainActivity.onCreate`. This is not specific to Android 6. Any device would refuse the same APK, and that includes phone mode, because the refused class also holds phone code. The Kotlin source is fine. This is an R8 register-allocation bug, and it was triggered when the screen got its first `Long` parameter.

## 1. What vw1 is

`vw1` is not one source class. R8 merged static methods from many classes into it, and the mapping names it `androidx.compose.ui.text.android.PaintExtensions_androidKt -> vw1`. The method the verifier refused is `vw1.f`, which maps to

`com.example.todowallapp.ui.screens.TaskWallScreenKt.TaskWallScreen(...)`

This is the whole wall task screen composable, with 101 parameters (102 registers counting the `long`). In the dex it uses 293 registers and 10,465 code units. `zw1` is `androidx.compose.ui.res.PainterResources_androidKt`, with other code merged in. `zw1.k` is just the first call from `MainActivity.onCreate` that touches `vw1`, so the class load fails there. Two more classes, `b5` and `ob2`, were also refused because they "sub-class erroneous class vw1". That is a side effect of R8's merging, not a second fault.

## 2. The verifier's complaint

These log lines come from the tablet at install time (dex2oat, pid 4661), then at launch (pid 4911). The long signatures are shortened here:

```
12-14 18:03:26.144  4661  4665 I dex2oat : Verification error in void vw1.f(java.util.List, zr0, fl1, ... j4, zr0, ft0, int)
12-14 18:03:26.145  4661  4665 I dex2oat : void vw1.f(...) failed to verify: void vw1.f(java.util.List, zr0, fl1, ... , java.u
12-14 18:03:26.159  4661  4665 W dex2oat : Verification failed on class vw1 in base.apk because: Verifier rejected class vw1 due to bad method void vw1.f(...)
12-14 18:03:26.159  4661  4664 W dex2oat : Rejecting class b5 that attempts to sub-class erroneous class vw1 in base.apk
12-14 18:03:28.130  4661  4664 W dex2oat : Rejecting class ob2 that attempts to sub-class erroneous class vw1 in base.apk
12-14 18:03:45.448  4911  4911 E AndroidRuntime: java.lang.VerifyError: Rejecting class vw1 because it failed compile-time verification (declaration of 'vw1' appears in /data/app/com.example.todowallapp-2/base.apk)
12-14 18:03:45.448  4911  4911 E AndroidRuntime: 	at zw1.k(r8-map-id-1243a0a6...:25)
12-14 18:03:45.448  4911  4911 E AndroidRuntime: 	at com.example.todowallapp.MainActivity.onCreate(r8-map-id-1243a0a6...:279)
```

**The reason itself is cut off in the log.** The "failed to verify" line is a single 1,066-character message. Android 6 logs it through a 1,024-byte buffer, and the method signature (printed twice) uses up the space before the reason. So I worked out the reason from the dex instead.

I disassembled `classes.dex` with `dexdump` from build-tools 36.1.0. Then I ran a small register-type checker over `vw1.f` that copies the Android 6 verifier's hard-failure rules (primitive against reference, the halves of `long` and `double` values, and so on). It found exactly one bad instruction:

```
|028c: move-wide/from16 v5, v233      <- undoSerial (long, held in v233:v234) copied into v5:v6
|028e: invoke-virtual {v15, v5, v6}, Lft0;.e:(J)Z   <- $composer.changed(undoSerial)
   ... v6 is not written again ...
|0438: if-nez v6, 043f                <- v6 is the long's HIGH half here, on every path
|043a: const/16 v16, #int -1
|043f: invoke-virtual/range {v262}, Ljava/lang/Enum;.ordinal:()I   <- v262 = energyProfile
```

ART's rule for `if-eqz`/`if-nez` is that the register must hold a reference or an int-like value. A long half fails with a hard error, written in ART as `"type Long (High Half) unexpected as arg to if-eqz/if-nez"`. So the reason missing from the log is almost certainly `[0x438] type Long (High Half) unexpected as arg to if-eqz/if-nez`. That text is reconstructed and was not read from the device. Hard errors at install time are exactly what leads to "failed compile-time verification" at launch.

**What the code meant.** Code addresses 0x002c to 0x0602 map to source line 1 of the minified method. That stretch is the Compose prologue that builds the "which parameters changed" bit masks. The instructions at 0x0438 to 0x0443 are the Compose compiler's `changed(if (energyProfile == null) -1 else energyProfile.ordinal)`. `energyProfile` is held in v262. `if-nez` can only name registers v0 to v255, so R8 has to copy v262 into a low register first. It chose v6 and never emitted that copy (`move-object/from16 v6, v262`). Meanwhile v6 had already been overwritten by the upper half of the `undoSerial` long at 0x028c. In plain terms, R8's register allocator either lost track of the fact that a `long` fills two registers, or dropped a copy it wrongly thought was redundant. Even on a verifier that let this through, the null check would test the wrong value.

## 3. The source lines and the commit

The Kotlin is correct. What changed the generated code is the screen's first `Long` parameter:

- `app/src/main/java/com/example/todowallapp/ui/screens/TaskWallScreen.kt:193`, `undoSerial: Long = 0L,`
- used at lines 281, 1075 and 1858 through `taskUndoStopId(undoSerial)`
- passed from `MainActivity.kt:607`, `undoSerial = undoState?.serial ?: 0L,`

It came in with **e715d3a** `fix(wall): undo takes a click only until the next turn of the encoder` (`git log -S "undoSerial: Long" 5d4da3b..6eff285`). Before that commit, `TaskWallScreen` had no `long` or `double` parameters. Other commits in the range added more parameters and code to the same method (16 commits touched the file), which raised register pressure. Exactly where the allocator goes wrong depends on the whole method. So I can say that the clobbered register is `undoSerial`'s upper half, but I have not proven that e715d3a on its own would crash. That would need its own release build.

## 4. Fix

**Smallest source fix, my pick.** Take the `long` out of the composable's parameter list. Instead, pass the ready-made toast id as a String:

```kotlin
// TaskWallScreen.kt: replace `undoSerial: Long = 0L,` with
taskUndoToastId: String? = null,
// line 281:   if (undoVisible) taskUndoToastId else null
// line 1075:  if (toast == taskUndoToastId) onUndo() else onUndoPlanAcceptance()
// line 1858:  focused = undoVisible && focusedUndoToast != null && focusedUndoToast == taskUndoToastId,

// MainActivity.kt:607: replace `undoSerial = ...` with
taskUndoToastId = undoState?.let { taskUndoStopId(it.serial) },
```

(`taskUndoStopId` is `internal` in the same module, so MainActivity can call it.) This removes the long that sits live across the prologue, and with it the clobbered pair. Unit tests that call `taskUndoStopId` do not change.

**How sure I am:**
- That this instruction is the cause: high. The checker finds this one bad instruction in exactly the method ART named, and no other problem of this kind in any of the 33,849 methods in the APK. The instruction breaks a hard verifier rule.
- That the source fix removes it: medium. `vw1.f` still handles other long values: Compose `Color`s, `planUndoState.serial` through `planUndoStopId`, `mutableLongStateOf`, `System.currentTimeMillis`. The R8 bug could land on one of them after any later edit. **Check every release build with the dex check below before installing it.** If the check fails again, rename the String parameter or move it to another position before trying anything bigger.

**Keep rules will not reliably fix this.** Register allocation runs on every method whatever `-keep` or `-dontoptimize` says, and D8 uses the same allocator.

**Longer-term options, not needed now:**
- **Pin a newer R8.** This build used R8 9.5.29 (AGP 9.5.3). A similar R8 bug ("Fix registor allocator clobbering live wide register pair", Google issue 573664753) was fixed in 9.3.35 and 9.4.34 in October 2026. I could not confirm whether any 9.5.x has that fix, or whether it covers this case. Since 9.5.29 still produced this, it may be a different bug worth reporting with this APK and mapping.
- **Shrink TaskWallScreen.** It has 101 parameters and needs 293 registers. Past 255 registers, R8 has to shuffle values into low registers for instructions like `if-nez`, and that shuffling is where this went wrong. Grouping the callbacks into a few holder classes would bring the method under 256 registers and remove the conditions for this whole kind of bug.

## 5. Will anything else fail once this is fixed?

As far as this build shows, no:

- The tablet's own dex2oat pass at install verified every class in the APK. It refused only `vw1` (and `b5` and `ob2`, which were refused only because they inherit from it). No other "Verification failed" or "Rejecting class" lines appear for the app.
- My checker found no other misused `long` or `double` half in any method of either dex file.
- None of the newly added helpers sit in a refused class: `KeyedMutex`, `InFlightChanges`, `LatestRequestGate`, `OneShotClickGuard`, `NextCopyLedger`, `SyncRerun`, the `UndoFocus` logic and the `consecutiveSyncFailures` atomic. Every JDK and Android call in `vw1.f` exists on API 23.

The limits of that: dex2oat checks what is in this APK, and the source fix will produce a new APK with new register choices. So the fixed build has to be checked again. The checker approximates. It follows normal control flow, skips `catch` handlers, only partly follows `switch` cases, and reports only hard type errors.

## 6. Testing without the tablet

These steps are in order:

1. **Offline dex check, about 15 seconds, no device.** Unzip `classes*.dex` from the release APK. Run `dexdump -d -l plain` (Android SDK build-tools) on each. Then run `scanall.py` over the outputs. On the 6eff285 APK it prints exactly one hit, `vw1.f ... ('0438 if-nez v6, 043f', 'if-nez on JH')`. A good build prints no hits. The scripts are `C:\Users\glm_6\AppData\Local\Temp\claude\s\729637667525\scratchpad\scanall.py` and `C:\Users\glm_6\AppData\Local\Temp\claude\s\729637667525\scratchpad\mv.py`. That folder can be cleared, so copy them into the repo if they should be kept.
2. **API 23 emulator.** Use an x86 or x86_64 Android 6.0 system image. Install the release APK with `adb install -r`, which runs dex2oat. Then search `adb logcat -d` for `Verification failed on class` and `Rejecting class`. Then launch the app with `adb shell am start -W -n com.example.todowallapp/.MainActivity` and check for `VerifyError`. The verifier is target-independent, so it gives the same verdict as the tablet's ARM build.
3. **To read the full reason text,** use a newer emulator (API 28 or later), which logs longer lines. After installing, run `adb shell cmd package compile -m verify -f com.example.todowallapp` and read logcat. This failure is not Android-6-only, so a newer image will refuse the 6eff285 APK too. One caveat: the October report above saw that command come back clean on API 36 while the app still crashed, so step 2 is the deciding test.
