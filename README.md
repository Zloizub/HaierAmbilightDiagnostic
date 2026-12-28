# Haier Ambilight Diagnostic v0.2

This diagnostic-only Android TV app previews the screen frames returned by MediaProjection and shows 138 perimeter color swatches. It does not send UDP and does not require ESP32 or LED hardware.

## Install/build
Open this folder in Android Studio, install Android SDK 35 if prompted, wait for Gradle sync, then Build > Build APK(s). Install the debug APK on the Haier TV via USB or local network.

## Test
1. Open Haier Ambilight Test.
2. Select "Начать тест захвата".
3. Approve Android's system screen-capture prompt.
4. Return to the app; the preview should update. Play a YouTube video and see whether the preview follows it.
5. The 138 color cells should change as the picture changes.
6. Stop the test with the button or Android's capture indicator.

## Interpretation
- Live preview + changing zones: MediaProjection and zone calculation work for that content.
- Preview is black while menus work: likely protected/blocked video surface.
- No preview at all: inspect Android/TV permission or service compatibility.

Not prebuilt or tested on the physical Haier H65S9UG PRO. This prototype intentionally does not send packets to ESP32; it isolates and tests screen capture first.
