# Wall tablet setup

The wall tablet is a Lenovo Yoga Tab 3 8 (YT3-850F), Android 6.0.1, 2 GB RAM. Its adb serial is `0123456789ABCDEF`. A phone is often attached too, so always pass `adb -s 0123456789ABCDEF`.

## Ledger runs as a release build

Since 2026-12-13 the tablet runs the minified release build, not a debug build. Debug builds are much slower on this hardware.

- The release keystore is `C:\Users\glm_6\LedgerKeys\ledger-release.jks`, outside the repo. Its passwords are in `local.properties`, which is untracked, and a copy is kept in the same folder. Back that folder up. If the key is lost, the next release can't install over this one: it means an uninstall, which wipes the sign-in, wall settings and Claude key.
- Release signing has its own Android OAuth client, "Ledger release", in the ToDoWall Cloud project (`todowall-480807`), with SHA-1 `A5:1E:E2:BF:72:4E:FB:F7:D6:53:F7:9A:72:04:BB:DE:ED:44:9C:C9`. "Android client 1" holds the debug key. Google allows only one SHA-1 per Android client, which is why there are two.
- Installing a debug build over the release build, or the other way round, needs an uninstall first, because the signatures differ.
- Run `tools/dexcheck` on every release APK before installing it (steps are in its README). Minified release builds have produced a class that Android refuses at launch (the 14 December 2026 crash, see `docs/review/verify-error.md`), and this offline check catches that kind of fault without a device.
- A clean dexcheck is not enough on its own. On 15 December 2026 a build of `main` passed it and still crashed at launch: R8 9.5.29 wrote three different values into one register in the wall's task screen, a shape the check does not look for. R8 is now pinned to 9.5.39 in the top-level `build.gradle.kts`. After installing, always search `adb logcat -d` for `Verification failed` or `Rejecting class` and launch the app once. If a build is refused, reinstall the last good APK straight away so the wall stays up.

## Time zone

The tablet's time zone is set by hand to `America/Phoenix`, with automatic time zone off. BC now stays at UTC-7 all year, but Android 6.0.1 can't update its time zone rules, so on `America/Vancouver` it showed the clock an hour off. If BC changes its clocks again, the tablet has to be switched by hand.

## Slimmed down on 2026-12-13

Its real limit is memory, not CPU: with stock apps it had about 90 MB free and was swapping hard. These changes were made over adb.

Settings:

- `window_animation_scale` and `transition_animation_scale` set to 0.5. `animator_duration_scale` is left at the default 1, because Compose animations follow it and Ledger's motion is designed at full length.
- Location off (`location_providers_allowed` emptied). Ledger has no location permission.
- `wifi_scan_always_enabled` and `ble_scan_always_enabled` set to 0. This does not stop the encoder connecting.
- Play Protect app checking off (`package_verifier_enable` 0, `verifier_verify_adb_installs` 0). With it on, it blocks reinstalling removed system apps.

Android 6 doesn't let the shell disable apps (`pm disable-user` and `pm hide` are refused). Apps were removed with `pm uninstall -k --user 0`, which keeps the app on the system partition and keeps its data. Netflix and Google Tasks were ordinary installs and were fully uninstalled.

Kept on purpose: Ledger, Gmail, Chrome, Play Store, the Google app (Ledger's speech recognizer is `GoogleRecognitionService` inside it), Play services, the Google keyboard, Google TTS, WebView, the Trebuchet launcher, Settings, Bluetooth, Dolby audio, the Lenovo Yoga app and the core Qualcomm and telephony services.

### Removed

To bring one back, use the system path below:

```
adb -s 0123456789ABCDEF shell pm install -r --user 0 <path>
```

Google apps marked "Play Store" had been updated, so reinstall those from the Play Store instead.

| Package | System path |
|---|---|
| com.android.bluetoothmidiservice | /system/app/BluetoothMidiService/BluetoothMidiService.apk |
| com.android.bookmarkprovider | /system/app/BookmarkProvider/BookmarkProvider.apk |
| com.android.calculator2 | /system/app/Calculator/Calculator.apk |
| com.android.calllogbackup | /system/priv-app/CallLogBackup/CallLogBackup.apk |
| com.android.contacts | /system/priv-app/Contacts/Contacts.apk |
| com.android.deskclock | /system/app/DeskClock/DeskClock.apk |
| com.android.dreams.basic | /system/app/BasicDreams/BasicDreams.apk |
| com.android.dreams.phototable | /system/app/PhotoTable/PhotoTable.apk |
| com.android.email | /system/app/Email/Email.apk |
| com.android.exchange | /system/app/Exchange2/Exchange2.apk |
| com.android.facelock | /system/app/FaceLock/FaceLock.apk |
| com.android.galaxy4 | /system/app/Galaxy4/Galaxy4.apk |
| com.android.gallery3d | /system/priv-app/Gallery2/Gallery2.apk |
| com.android.music | /system/app/Music/Music.apk |
| com.android.musicfx | /system/priv-app/MusicFX/MusicFX.apk |
| com.android.noisefield | /system/app/NoiseField/NoiseField.apk |
| com.android.phasebeam | /system/app/PhaseBeam/PhaseBeam.apk |
| com.android.qrd.engineeringmode | /system/app/DeviceInfo/DeviceInfo.apk |
| com.android.soundrecorder | /system/priv-app/SoundRecorder/SoundRecorder.apk |
| com.android.swe.browser | /system/app/SWE_AndroidBrowser_P5001_B01.apk |
| com.android.wallpaper | /system/app/LiveWallpapers/LiveWallpapers.apk |
| com.android.wallpaper.holospiral | /system/app/HoloSpiralWallpaper/HoloSpiralWallpaper.apk |
| com.android.wallpaper.livepicker | /system/app/LiveWallpapersPicker/LiveWallpapersPicker.apk |
| com.dsi.ant.server | /system/app/AntHalService/AntHalService.apk |
| com.google.android.feedback | /system/priv-app/GoogleFeedback/GoogleFeedback.apk |
| com.google.android.tag | /system/priv-app/TagGoogle/TagGoogle.apk |
| com.google.android.youtube | /system/app/YouTube/YouTube.apk |
| com.lctautotest.camera | /system/app/CameraAutoTest/CameraAutoTest.apk |
| com.lenovo.lps.cloud.sync.row | /system/priv-app/SYNCit_icon_1.1.48.apk |
| com.lenovo.lsf | /system/priv-app/LSF_LenovoID/LSF-User-Pad-RoW.apk |
| com.lenovo.lsf.device | /system/priv-app/LSF_DeviceService/LSF-Device-Pad-RoW.apk |
| com.lenovo.newue.service | /system/priv-app/LSF_UserExperience/LSF-UEService-Pad-RoW(odm).apk |
| com.lenovo.ota | /system/priv-app/LenovoOTA_V20170413_sign.apk |
| com.longcheertel.audioft | /system/app/AudioFT/AudioFT.apk |
| com.longcheertel.midtest | /system/app/midtest/midtest.apk |
| com.qualcomm.agpstestmode | /system/app/AGPSTestMode/AGPSTestMode.apk |
| com.qualcomm.embms | /system/app/embms/embms.apk |
| com.qualcomm.qti.confdialer | /system/app/ConferenceDialer/ConferenceDialer.apk |
| com.qualcomm.qti.engineertool | /system/app/EngineerTool/EngineerTool.apk |
| com.qualcomm.qti.engineertool.operation | /system/app/EngineerToolOp/EngineerToolOp.apk |
| com.qualcomm.qti.lunarinfo | /system/app/LunarInfoProvider/LunarInfoProvider.apk |
| com.qualcomm.qti.telephony.vodafonepack | /system/priv-app/TelephonyExtVodafonePack/TelephonyExtVodafonePack.apk |
| com.thundersoft.ucam | /system/app/Camera-1.1.4.1702210_bamboo_sign.apk |
| Google Books, Cloud Print, Drive, News & Weather, Newsstand, Maps, Photos, Google+, Calendar, TalkBack, Play Music, Play Games, Hangouts, Play Movies | Play Store |
| Netflix, Google Tasks | Play Store (fully uninstalled) |
