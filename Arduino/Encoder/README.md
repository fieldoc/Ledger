# Encoder firmware

ESP32 sketch that turns the EC11 encoder into a Bluetooth keyboard called "ToDo Encoder": clockwise sends Right arrow, counter-clockwise Left arrow, a press Enter.

**Wiring (classic ESP32 dev board).** Encoder common and one switch pin to GND, A to GPIO 18, B to GPIO 19, the other switch pin to GPIO 21. No resistors: the sketch uses the internal pull-ups. On an ESP32-C3, GPIO 18 and 19 are the USB lines, so use other pins there.

## Build with ESP32 core 2.0.17, not 3.x

ESP32-BLE-Keyboard 0.3.2 was written for core 2.x. On core 3.x it doesn't compile, and with a two-line patch it compiles and pairs, but the wall tablet (Android 6) never opens it as a keyboard: it bonds, adds no input device, and doesn't reconnect. Built on 2.0.17 with the unpatched library, it works (checked 18 Dec 2026: the tablet lists "ToDo Encoder" as an input device and turns arrive).

Core 2.0.17 is installed in its own folder, `C:\Users\glm_6\.arduino-esp32-2.0.17`, with its own `arduino-cli.yaml` and an unpatched copy of the library under `user\libraries`, so the 3.x core that other projects use is untouched. Build with the Arduino IDE's bundled `arduino-cli.exe`:

```
arduino-cli --config-file C:\Users\glm_6\.arduino-esp32-2.0.17\arduino-cli.yaml compile --fqbn esp32:esp32:esp32 --build-path C:\Users\glm_6\.arduino-esp32-2.0.17\build-encoder Arduino\Encoder
```

The copy in `Documents\Arduino\libraries\ESP32_BLE_Keyboard` still carries the core 3.x patch (original kept as `BleKeyboard.cpp.orig-before-core3-fix`); don't build the encoder from it.

## Flashing the bench board (CP2102 on COM12)

- It needs the older Silicon Labs CP210x driver 6.7.6. With the 11.x driver every write times out.
- The board's automatic reset can't put it into upload mode on its own. What works: start esptool with retries, then hold BOOT until it connects. Write all four parts after any change of core version:

```
esptool --chip esp32 --port COM12 --baud 115200 --connect-attempts 60 --before default-reset --after hard-reset write-flash -z 0x1000 Encoder.ino.bootloader.bin 0x8000 Encoder.ino.partitions.bin 0xe000 <core>\tools\partitions\boot_app0.bin 0x10000 Encoder.ino.bin
```

- Its USB chip sometimes hangs and needs unplugging, and some cables don't work with it at all.
- Each reflash can change the pairing keys: on the tablet, forget "ToDo Encoder" and pair it again.
