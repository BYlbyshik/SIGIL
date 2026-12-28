![SIGIL — Messages in ornament.](docs/media/cover.png)

SIGIL turns a short message into a geometric ornament you can print, share, and read with an Android camera. The image carries the whole message. Anyone with SIGIL can read its public text, and a recipient with the password can open a private layer. Creation, scanning, and decryption all work offline.

**[Download the Android APK](https://github.com/BYlbyshik/SIGIL/releases/download/v1.0.1/SIGIL-1.0.1.apk)** · [Release notes](https://github.com/BYlbyshik/SIGIL/releases/latest) · [Try a sample](#try-a-sample) · [User and developer guide](docs/GUIDE.md) · [Build from source](#build-from-source)

## Try a sample

Install SIGIL on a 64-bit ARM phone running Android 8.0 or later. Each link below opens a full-resolution PNG carrying the same public and private demo text.

| [ASTER](examples/demo-aster-1.png) | [PRISM](examples/demo-prism-1.png) | [FLOW](examples/demo-flow-1.png) | [MAZE](examples/demo-maze-1.png) | [WEAVE](examples/demo-weave-1.png) |
| :---: | :---: | :---: | :---: | :---: |
| A field of dots | Diamond facets | Short strokes | Interlocking curves | Angular paths |

<details>
<summary>Explore all five patterns</summary>

![Enlarged details of ASTER, PRISM, FLOW, MAZE and WEAVE.](docs/media/gallery.png)

</details>

1. Open a sample on a second screen. In SIGIL, choose **Scan** and keep all four circular markers in view. If the image is already on your phone, choose **Open image or file**.
2. The scanner finds the markers and waits for a sharp, steady frame. Once it reads the symbol, the public message appears.
3. Enter `sigil-demo-2026` and tap **Decrypt** to reveal the sample’s private text and note.

## Make your own

In **Create**, choose a style and enter a public message. To add private text or a private note, set a password of at least eight characters. The author tag and all message fields share a **320-byte UTF-8 budget**. The live counter accounts for accented letters and emoji. SIGIL adjusts the symbol density so the result fits in one image.

Choose **Save sigil** to keep a copy in your on-device library. **Share** sends a PNG through the Android share sheet. You can also export **SVG** for scaling, save a **PDF**, or send the design to a printer through Android’s print dialog.

## Inside the image

The public message and author tag travel alongside the encrypted private layer. SIGIL derives a key from the password with Argon2id and encrypts the private content using AES-256-GCM. The public fields are authenticated alongside the ciphertext. Authors can optionally sign a message with Ed25519. To verify who signed it, compare the displayed key fingerprint with the author through a trusted channel. [Envelope and optical format](docs/FORMAT.md)

The four circular markers help the scanner locate the image and correct perspective. On a bent sheet of paper, the reader follows the local spacing of the dots or lines as it moves across the print. With MAZE and WEAVE, the **direction of each line** carries data. Reed–Solomon correction recovers damaged symbols, and the decoder checks the reconstructed data before displaying the message. [Scanner design](docs/SCANNER.md)

## Build from source

The project uses Kotlin, Jetpack Compose, CameraX, and OpenCV. With JDK 21, Android SDK 36, and Build Tools 36.0.0 installed, run the included Gradle wrapper from the repository root.

```bash
bash gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. On Windows, use `gradlew.bat` for the same tasks. A [setup script for Ubuntu](tools/setup-android.sh) and a [WSL release build script](build-release-wsl.sh) are also included.

## Release verification

Version 1.0.1 recovered the message from **10 of 10 photographs of bent prints** on a Pixel 11 running Android 17. The set contains six views of one ASTER print and four views of one MAZE print. Version 1.0.0 read none of the same photographs. Decoding a stored photograph took 122–195 ms on this device, excluding camera focus and capture.

The release passed **11 unit tests and 9 device tests**. The checks included all five styles across 40 combinations of style, grid density, and resolution, two photographs of a curved monitor, and creating, saving, and unlocking a private message.

SHA-256 of the signed v1.0.1 APK

```text
297661e40097b6a12aaa4f45ad1bb4d7e330a5ec35e4bbaee8b8edbc0f641288
```

[Protocol tests](app/src/test/java/dev/sigil/android/core) · [Device tests](app/src/androidTest/java/dev/sigil/android) · [Third-party notices](docs/THIRD-PARTY-NOTICES.md)

---

🍪 If you enjoyed SIGIL and would like to buy me some cookies, you can send a little bitcoin my way.

**BTC** `bc1qm43lfll2fm088jhnnaa37p48zxxc5dvuakzteu`


---

## 🥔 [Bulba Launcher](https://github.com/BYlbyshik/Bulba-Launcher)

**[Download for Windows](https://github.com/BYlbyshik/Bulba-Launcher/releases/latest/download/Bulba-Launcher.exe) · [Download for Android](https://github.com/BYlbyshik/Bulba-Launcher/releases/latest/download/Bulba-Launcher.apk)**

Browse, install and update BYlbyshik apps from one catalog. Each app also remains available on its own release page.
