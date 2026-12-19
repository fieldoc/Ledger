# Encoder firmware

ESP32 sketch that turns the EC11 encoder into a Bluetooth keyboard called "ToDo Encoder": clockwise sends Right arrow, counter-clockwise Left arrow, a press Enter.

**Wiring (classic ESP32 dev board).** Encoder common and one switch pin to GND, A to GPIO 18, B to GPIO 19, the other switch pin to GPIO 21. No resistors: the sketch uses the internal pull-ups. On an ESP32-C3, GPIO 18 and 19 are the USB lines, so use other pins there.

**Library fix needed on ESP32 core 3.x.** ESP32-BLE-Keyboard 0.3.2 doesn't compile on the esp32 core 3.x (`cannot convert std::string to String`). Two lines in `Documents\Arduino\libraries\ESP32_BLE_Keyboard\BleKeyboard.cpp` were changed on 18 Dec 2026 (original kept as `BleKeyboard.cpp.orig-before-core3-fix`):

- `BLEDevice::init(deviceName);` became `BLEDevice::init(String(deviceName.c_str()));`
- `hid->manufacturer()->setValue(deviceManufacturer);` became `hid->manufacturer()->setValue(String(deviceManufacturer.c_str()));`

Reinstalling or updating the library undoes this.

**Flashing the bench board (CP2102, COM12).** It needs the older Silicon Labs CP210x driver 6.7.6; the 11.x driver makes every write time out. The board's automatic reset into upload mode doesn't work, so hold BOOT, tap EN, let go of BOOT, then upload with the reset turned off at 115200 baud, from the build folder arduino-cli prints:

```
esptool --chip esp32 --port COM12 --baud 115200 --before no-reset --after hard-reset write-flash -z 0x10000 Encoder.ino.bin
```

That writes only the app; on a blank board also write the bootloader (0x1000), partitions (0x8000) and boot_app0 (0xe000). Its USB chip sometimes hangs and needs unplugging, and some cables don't work with it at all.
