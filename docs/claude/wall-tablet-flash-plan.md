# Wall tablet: plan for flashing a newer Android

Written 2026-12-14, revised the same day after checking the first version against the ROM's source code and owners' restore reports. Nothing on the tablet has been changed. Everything outside the repo is in `C:\Users\glm_6\Documents\WallTabletFlash\`.

## Where things stand

**The payoff is proven on the app side.** With minSdk raised from 23 to 24, the Compose BOM went to 2026.12.00 (Material 3 1.5.0) and DataStore to 1.3.0 with no source changes. The debug build, all 420 unit tests and lint passed. Put back to 23, the build fails on `material3-ripple-android:1.5.0`, which demands 24. That change is three lines in `app/build.gradle.kts` and `gradle/libs.versions.toml`, saved as `C:\Users\glm_6\Documents\WallTabletFlash\minsdk24-trial.patch` (made against commit 5d4da3b; if it no longer applies, make the same three edits by hand). It is not on `main` and must not land there until the tablet really runs Android 7 or later.

Paths like `backup\`, `assets\` and `research\` below are folders inside `C:\Users\glm_6\Documents\WallTabletFlash\`, which is outside the repo.

**Neither ROM is proven on this tablet.** Both come from one author, and no other YT3-850F owner has reported working Wi-Fi and Bluetooth on either.

- LineageOS 14.1 (Android 7.1.2) writes only the boot and system partitions, so it can be undone from the backup. The one YT3-850F owner who tried it had Wi-Fi and Bluetooth switch themselves off after five seconds. No fix has been committed since: the source it builds from was last changed on 12 Dec 2025, before his report. The cause was never found. The worker who read the source put it at about two in three that this build still has the fault.
- LineageOS 17.1 (Android 10) handles the radios differently. It ships its own Wi-Fi calibration file and has a commit that fixes a missing Bluetooth address on this exact model. That makes it the likelier one to work, at a little better than even odds, with no outside report. Its installer replaces the bootloader, its backup copy and the boot logo, and turns the cache partition into a vendor partition.

**The order stays: back up, try 14.1, and go to 17.1 if 14.1 fails its tests.** Expect 14.1 to fail more likely than not. It is still worth the hour, because it is the only one that can be fully undone, and Android 7.1 meets the goal if it works.

## What checking turned up

Each point below was a worry in the first version of this plan.

**Wi-Fi and Bluetooth switching off.** One suspected cause is ruled out for this tablet. LineageOS 14.1 reads the Wi-Fi calibration file from the tablet's own `persist` partition, exactly where stock Android reads it, and on this tablet that file is present (`/persist/WCNSS_qcom_wlan_nv.bin`, 31,723 bytes). A copy is now in `backup\persist\` with matching checksums. So a missing calibration file would not be the reason here. The real cause on the other owner's tablet is still unknown.

**Bluetooth LE for the encoder.** Both ROMs' source turns Bluetooth LE on and declares it to apps. Nothing suggests it is off. Nobody has tried a BLE keyboard on either.

**Getting back to stock.** My first version gave `fastboot flash system` as the way back. Nobody has ever reported that command working on a Yoga Tab 3, so it is replaced below. The routes owners actually used are restoring from the recovery and sideloading a full stock zip from the stock recovery. `restore-partitions.ps1` now does the first: it writes the backed-up partitions back from inside the recovery and reads them back to check.

**Rescue if the bootloader flash goes wrong.** The first version said no rescue was known. That was wrong. One YT3-850F owner revived a dead tablet by holding both volume buttons, with the tablet off, while plugging in USB, which put it in the Qualcomm emergency mode. An owner of the LTE model tried the same and got nothing, so it may not work on every unit. The bootloader project the 17.1 one comes from also offers both volume buttons at power-on and a `fastboot oem reboot-edl` command, but the author's own build of it has no public source, so that is unconfirmed. This is why step 0 below tests the button combination before anything is changed.

**The stock firmware download.** The file listed in the first version is probably not the kind the Qualcomm rescue tool (QFIL) flashes. Those packages carry `qpst` in the name and that one does not. A QFIL package for the YT3-850F has not been found. This matters only for step 6, and it is the largest gap left.

**File systems.** Both ROMs accept only F2FS for user data, and stock uses ext4. The first version said to try without reformatting. That would have failed, so step 4 now reformats, and the restore steps format back.

**The recovery image.** The file now hosted is `twrp-3.7.0_9-0-bamboo.img`. One YT3-850F owner confirmed in August 2026 that it shows its screen. Whether `fastboot boot` starts it without flashing, and whether adb works inside it, nobody has said. If either fails, step 3 changes and is worth a pause to think.

## What is already done

- `backup\` holds a read-only record of the tablet: build `YT3-850F_S000120_181026_ROW`, the three settings tables, package lists, the installed Ledger APK, the tablet's storage, the encoder's Bluetooth address and the saved Wi-Fi names, and now the two Wi-Fi calibration files.
- `assets\` holds `open_gapps-arm-7.1-pico-20220215.zip` (matches its published MD5) and `MindTheGapps-10.0.0-arm-20230922_081033.zip`. Windows Defender found nothing in either.
- `assets\` also holds all five recovery and ROM files, downloaded by Graham with `download-assets.ps1` on 14 Dec 2026: the TWRP image, both LineageOS zips, and the 17.1 recovery and bootloader. Each matches its published size and MD5, and Defender found nothing in any of them.
- Both installer scripts were read from the downloaded zips. The 14.1 installer writes `system` and `boot` only and mounts user data as F2FS. The 17.1 installer writes `system`, `boot`, `cache` (as vendor), `splash`, `aboot` and `abootbak`. The bootloader inside the 17.1 zip is byte for byte the standalone `emmc_appsboot-bamboo.mbn`. Because 17.1 overwrites the bootloader and its spare in one pass, no good copy is left on the tablet if that bootloader fails to start.
- `backup-partitions.ps1` and `restore-partitions.ps1` are written and pass a syntax check. Neither has been run, because both need the unlocked tablet in the recovery.
- `fastboot` 36.0.0 and the Lenovo USB drivers are on this PC. The tablet has 1.9 GB of RAM (measured).
- `research\` holds the sources: `rom-findings.md`, `minsdk-findings.md`, `source-audit.md`, `restore-audit.md`.

## Things only you can do first

1. The downloads are done (see above). If a file ever needs fetching again, `download-assets.ps1 -IncludeAndroid10` downloads, checks and scans all five.
2. In the tablet's Developer options, turn on **OEM unlocking**.
3. Have ready: the Wi-Fi password for `oxio357`, the Google account password and the Claude API key. Unlocking erases the tablet.
4. Check that `C:\Users\glm_6\LedgerKeys\` is backed up somewhere else.

## Step 0: test the emergency mode (changes nothing)

1. Open Device Manager on the PC.
2. Power the tablet fully off and unplug it.
3. Hold both volume buttons and plug in the USB cable. Do not press Power.
4. Look for "Qualcomm HS-USB QDLoader 9008" (or an unknown device called QHSUSB) under Ports. The tablet's screen stays black.
5. To leave, unplug and hold Power for about twenty seconds. How to leave has not been confirmed for this tablet. If it will not start, hold Power with Volume Up.

If the 9008 device appears, the tablet has a rescue door that works even with a dead bootloader. If it does not, step 6 is riskier and that should weigh on the decision.

## Step 1: unlock the bootloader (erases the tablet)

```
adb -s 0123456789ABCDEF reboot bootloader
fastboot devices
fastboot getvar all
fastboot oem device-info
fastboot oem unlock-go
```

The bootloader screen shows a penguin. The two middle commands only read, and their output has never been posted for this tablet, so keep it. If `unlock-go` is refused, use `fastboot oem unlock`. Both are confirmed on the YT3-850F. Afterwards run `fastboot reboot`, let stock Android start once, and turn USB debugging back on. Note whether the tablet now shows a warning or waits at power-on, since the wall has to restart by itself after a power cut. Nobody has reported either way.

## Step 2: copy the firmware off the tablet

```
adb -s 0123456789ABCDEF reboot bootloader
fastboot boot C:\Users\glm_6\Documents\WallTabletFlash\assets\twrp-3.7.0_9-0-bamboo.img
powershell -ExecutionPolicy Bypass -File C:\Users\glm_6\Documents\WallTabletFlash\backup-partitions.ps1
```

`fastboot boot` runs the recovery from memory and writes nothing. The script copies every partition except the wiped user data (about 3 GB) into `firmware-backup\` and checks each copy's size and SHA-256 against the tablet. **Do not go on unless it ends with "All partitions copied and matched".** This is its first real run. If it stops, paste the output to Claude.

Then, in the recovery itself, use Backup, tick everything it offers, and save to a microSD card if one is fitted. That is a second copy in the format the recovery restores by itself.

Copy `firmware-backup\` to a second drive. `persist`, `modemst1`, `modemst2`, `fsg` and `fsc` hold this tablet's own radio addresses and calibration, and no download contains them.

## Step 3: install LineageOS 14.1 (Android 7.1.2)

In the recovery from step 2, or boot it again the same way.

1. Wipe, Advanced Wipe: tick Dalvik, Cache, Data and System.
2. Wipe, Advanced Wipe, select Data, Repair or Change File System, Change File System, F2FS. Do the same for Cache.
3. Advanced, ADB Sideload, then on the PC: `adb sideload lineage-14.1-20251214-UNOFFICIAL-bamboo.zip`
4. Start sideload again and send `open_gapps-arm-7.1-pico-20220215.zip`. Do this before the first boot.
5. Reboot to system. The first boot can take ten minutes.

## Step 4: test before trusting it

Pass means all of these, in this order:

1. Wi-Fi joins `oxio357` and is still on after ten minutes with the screen left alone.
2. Bluetooth stays on, `ToDo Encoder` pairs, and rotate and click reach the tablet.
3. The Google app hears speech through the microphone.
4. The Play Store signs in.
5. A release build of Ledger installs, signs in to Google, syncs and takes a voice capture.
6. It is still running and connected the next morning.

**If it passes:** restore the tuned settings from `backup\` and `docs/claude/wall-tablet.md`, set the time zone to `America/Phoenix` again (Android 7.1 has the same stale time zone rules), land the minSdk 24 change on `main`, and update `wall-tablet.md` and the minSdk notes in `CLAUDE.md`.

**If Wi-Fi or Bluetooth will not stay on:** go back to stock.

1. Boot the recovery with `fastboot boot` as in step 2.
2. Run `powershell -ExecutionPolicy Bypass -File C:\Users\glm_6\Documents\WallTabletFlash\restore-partitions.ps1`. It writes boot and system back and checks them.
3. In the recovery, change Data and Cache back to EXT4 the same way they were changed to F2FS.
4. Reboot. Stock Android 6 should start as new.

If the script fails, the recovery's own Restore of the step 2 backup is the fallback.

## Step 5: decide about Android 10

Go on only if step 0 found the emergency mode, or you accept that a bad bootloader write may be final. Before starting, a QFIL firmware package for the YT3-850F should be found, because the emergency mode is only useful with one.

## Step 6: install LineageOS 17.1 (Android 10)

It needs stock Android 6 on the tablet first, so restore stock as above.

1. `adb reboot bootloader`
2. `fastboot flash aboot emmc_appsboot-bamboo.mbn` (replaces the bootloader)
3. Hold Power + Volume Down to come back to the bootloader.
4. `fastboot flash recovery bamboo-recovery.img`, then `fastboot boot bamboo-recovery.img`
5. In the recovery: Factory reset, Format data.
6. Apply update, Apply from ADB, then `adb sideload lineage-17.1-20261208-UNOFFICIAL-bamboo.zip`
7. Sideload `MindTheGapps-10.0.0-arm-20230922_081033.zip` before the first boot. The build ships with microG, an imitation of Play services, and whether the real Google apps install cleanly over it is not known.
8. Reboot and run the step 4 tests.

Going back from here means restoring `aboot`, `abootbak`, `splash`, `cache`, `recovery`, `boot` and `system` from `firmware-backup\`. The restore script will do the bootloader ones only with `-AllowBootChain`.

## Still unknown

- Whether either build keeps Wi-Fi, Bluetooth and the microphone working on this tablet. Only flashing will tell.
- Why the other owner's radios switched off.
- Whether the encoder's BLE keyboard works on either build.
- Whether this tablet answers the both-volume-buttons emergency mode (step 0 settles it).
- Where to get a QFIL firmware package for the YT3-850F, and whether Lenovo still hosts stock firmware.
- Whether `fastboot boot` and adb work with the current recovery image.
- Whether the tablet nags or stalls at power-on once unlocked.
- How fast either build is next to stock.
- `play-services-auth` stays pinned at 21.6.0 whatever happens. Lifting it means rewriting sign-in to Credential Manager.
