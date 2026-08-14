# XMeter

XMeter is a dual-purpose Android USB-host light meter and guided projector ANSI-lumen meter for the original X-Rite **i1Display Pro** (`0765:5020`, also called the i1D3). It reads the instrument's own spectral calibration and reports:

- screen luminance in **cd/m² (nits)** with the diffuser retracted;
- incident illuminance in **lux** with the diffuser extended;
- CIE 1931 x/y chromaticity and approximate correlated color temperature.

## Build

Requirements: JDK 17 or newer and Android SDK 37.

```sh
./gradlew assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk`, connect the meter through a USB OTG adapter, grant access, and tap **Measure**. USB operations run off the UI thread.

GitHub Actions runs unit tests, Android lint, and a debug build for pull requests and pushes to `main`, then uploads the debug APK. Tags in strict `vMAJOR.MINOR.PATCH` form run the release workflow, derive Android `versionName` and `versionCode` from the tag, build and verify a signed APK, and publish the APK, source archives, and `SHA256SUMS`.

Signed releases require these GitHub repository secrets:

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

The first value is the release keystore encoded as base64; never commit the keystore or any of these values.

The Android UI uses Kotlin, Jetpack Compose, Material 3, and a lifecycle-aware ViewModel. The byte-level i1D3 protocol driver remains in Java behind the ViewModel so its physically validated USB behavior is isolated from UI state and lifecycle changes.

Tap **Start continuous** for repeated serialized readings. The app waits for each USB measurement to complete before scheduling the next one, and stops automatically when the screen closes or the meter disconnects. Measurements use adaptive period timing for improved low-light precision, and the meter LED flashes after each capture.

## Measuring a projector

For reflected screen brightness, retract the diffuser, place the meter near the normal viewing position, and aim it at the center of a full-white projected field. The result is luminance in cd/m². For incident illuminance, extend the diffuser and place it at the screen facing the projector; the result is lux.

A single reading is not ANSI lumens. Calculating projector lumens requires a defined multi-point screen-plane procedure and the illuminated area.

Use **ANSI lumen test** for a guided estimate: enter the illuminated image width and height in metres, extend the diffuser, face it toward the projector at the screen plane, and capture the centers of the nine equal grid regions. XMeter reports average lux multiplied by image area, the lux range, and min/max uniformity. Control ambient light and follow the applicable formal procedure when results require standards traceability.

## Compatibility and validation

This version targets the legacy/original i1Display Pro and compatible `0765:5020` variants. It does not target i1Display 1/2 (`0971:2003`) or newer HL meters.

The source has build and protocol-unit coverage, but real-meter accuracy must still be checked against the intended physical unit and a trusted reference meter before relying on it for critical measurements.

## Credits

The i1Display Pro USB protocol implementation, device constants, calibration-data handling, and unlock transform are derived from the [`i1d3` instrument driver in ArgyllCMS](https://www.argyllcms.com/), written by **Graeme W. Gill**. The upstream driver is copyright 2006-2014 Graeme W. Gill and is licensed under GNU GPL version 2 or, at your option, any later version.

The analytic CIE 1931 XYZ color-matching-function approximation used when decoding ambient spectral calibration follows **Chris Wyman, Peter-Pike Sloan, and Peter Shirley**, [“Simple Analytic Approximations to the CIE XYZ Color Matching Functions”](https://jcgt.org/published/0002/02/01/), JCGT 2(2), 2013.

XMeter uses AndroidX, Jetpack Compose, Material 3, and Kotlin coroutines. Those dependencies remain under their respective licenses (principally Apache License 2.0) and are not relicensed by this project.

## License

XMeter is free software distributed under the **GNU General Public License version 3 or, at your option, any later version** (`GPL-3.0-or-later`). This is compatible with the upstream ArgyllCMS instrument driver's `GPL-2.0-or-later` terms: the “or later” grant allows the derived work to be conveyed under GPLv3-or-later. Apache-2.0 dependencies are also compatible with GPLv3.

When distributing the app or modified versions, retain the copyright and attribution notices, provide the corresponding source as required by the GPL, and include the full [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE) files. XMeter is an independent, materially different program and is not ArgyllCMS. It is not affiliated with or endorsed by X-Rite, Calibrite, or the ArgyllCMS project.
