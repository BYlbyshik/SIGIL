# SIGIL

SIGIL turns a short message into a geometric ornament you can print, share, and read with an Android camera. The image carries the whole message. Anyone with SIGIL can read its public text, and a recipient with the password can open a private layer. Creation, scanning, and decryption all work offline.

**[Download the Android APK](https://github.com/BYlbyshik/SIGIL/releases/download/v1.0.0/SIGIL-1.0.0.apk)** · [Release notes](https://github.com/BYlbyshik/SIGIL/releases/tag/v1.0.0) · [Try a sample](#try-a-sample) · [Build from source](#build-from-source)

![Five renderings of a SIGIL message, from discrete marks to continuous line patterns.](docs/media/gallery.png)

## Try a sample

Install **SIGIL 1.0.0** on a 64-bit ARM phone running Android 8.0 or later. Each link below opens a full-resolution PNG carrying the same public and private demo text.

| [ASTER](examples/demo-aster-1.png) | [PRISM](examples/demo-prism-1.png) | [FLOW](examples/demo-flow-1.png) | [MAZE](examples/demo-maze-1.png) | [WEAVE](examples/demo-weave-1.png) |
| :---: | :---: | :---: | :---: | :---: |
| A field of dots | Diamond facets | Short strokes | Interlocking curves | Angular paths |

1. Open a sample on a second screen. In SIGIL, choose **Scan** and keep all four circular markers in view. If the image is already on your phone, choose **Open image or file**.
2. The scanner finds the markers and waits for a sharp, steady frame. Once it reads the symbol, the public message appears.
3. Enter `sigil-demo-2026` and tap **Decrypt** to reveal the sample’s private text and note.

## Make your own

In **Create**, choose a style and enter a public message. To add private text or a private note, set a password of at least eight characters. The author tag and all message fields share a **320-byte UTF-8 budget**. The live counter accounts for accented letters and emoji. SIGIL adjusts the symbol density so the result fits in one image.

Choose **Save sigil** to keep a copy in your on-device library. **Share** sends a PNG through the Android share sheet. You can also export **SVG** for scaling, save a **PDF**, or send the design to a printer through Android’s print dialog.

## Inside the image

The public message and author tag travel alongside the encrypted private layer. SIGIL derives a key from the password with Argon2id and encrypts the private content using AES-256-GCM. The public fields are authenticated alongside the ciphertext. Authors can optionally sign a message with Ed25519. To verify who signed it, compare the displayed key fingerprint with the author through a trusted channel. [Envelope and optical format](docs/FORMAT.md)

The four circular markers let the scanner locate the image and correct perspective. With MAZE and WEAVE, the **direction of each line** carries data. A second alignment pass compensates for curved displays when the first read fails. Reed–Solomon correction recovers damaged symbols, and the decoder checks the reconstructed data before displaying the message. [Scanner design](docs/SCANNER.md)

## Build from source

The project uses Kotlin, Jetpack Compose, CameraX, and OpenCV. With JDK 21, Android SDK 36, and Build Tools 36.0.0 installed, run the included Gradle wrapper from the repository root.

```bash
bash gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. On Windows, use `gradlew.bat` for the same tasks. A [setup script for Ubuntu](tools/setup-android.sh) and a [WSL release build script](build-release-wsl.sh) are also included.

## Release verification

Version 1.0.0 passed **11 unit tests** and **8 device tests** on a Pixel 11 running Android 17. The optical checks covered all five styles across **40 combinations of style, grid density, and resolution** with rotated images. Two photographs of a curved monitor exercised MAZE and WEAVE. The interface test created and saved a message, rejected an incorrect password, and recovered the original private text with the correct password.

SHA-256 of the signed v1.0.0 APK

```text
2ce16ab685582dbb2068393bdc636bf32b4d0b34abef74f3331766795b76989c
```

[Protocol tests](app/src/test/java/dev/sigil/android/core) · [Device tests](app/src/androidTest/java/dev/sigil/android) · [Third-party notices](docs/THIRD-PARTY-NOTICES.md)
