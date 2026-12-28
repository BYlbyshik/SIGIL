# SIGIL for Android

SIGIL turns text into a visual pattern that you can scan with a camera or import from an image. You can create, scan, and decrypt messages offline and keep them in a library on the device. The app does not request the Android `INTERNET` permission.

[Project overview](../README.md) · [Create a message](#create-a-message) · [Scan a symbol](#scan-a-symbol) · [Build in Ubuntu on WSL](#build-in-ubuntu-on-wsl)

## Install

Download the signed APK from the [1.0.2 release](https://github.com/BYlbyshik/SIGIL/releases/tag/v1.0.2). It supports Android 8.0 and later on 64-bit ARM devices (`arm64-v8a`). Updates preserve the library on the phone.

A local release build produces `artifacts/SIGIL-1.0.2.apk`. Debugging is disabled in this APK. Version 1.0.2 leaves R8 off for compatibility with Android 17 instrumentation tests. The test code ships in a separate test APK.

### Install on a Pixel 11 from Windows

The project uses ADB and a Pixel 11 for installation and debugging. With the phone connected, run the following command in PowerShell from the repository root.

```powershell
.\install-pixel.ps1
```

If several phones are connected, add `-Serial <Pixel 11 serial>`. The script checks the model and always passes an explicit device serial to ADB.

## Create a message

1. Open **Create**. Select a pattern and enter the public fields. To include private text or a private note, set a password of at least eight characters.
2. Wait for the preview to refresh after each edit. It encodes the current message. Incomplete or invalid settings prevent saving and sharing.
3. Choose **Save sigil** to add the encoded message to your local library. **Share** opens the Android share sheet with the current PNG. Use **Export and print** to save a PNG, SVG, or PDF or choose a printer.

### How much text fits?

Each new symbol carries **text only** and fits in **one image**. The author tag, public text, private text, and private note share a **320-byte UTF-8 limit**. The author tag can use up to 48 of those bytes. The password stays outside the symbol and does not count toward the limit.

A Cyrillic letter typically uses two bytes. An emoji can use four. The counter reports the actual byte count, and the editor keeps Unicode characters intact when limiting input. SIGIL increases the density as needed and checks the final size after encryption.

The reader still supports early multi-page containers. The editor creates only single-image symbols.

### Choose a pattern

The five styles are ASTER, PRISM, FLOW, MAZE, and WEAVE. MAZE and WEAVE carry information in the direction of continuous lines, giving them the appearance of a maze or woven fabric. The pattern changes the appearance. Encryption protects the private layer.

## Scan a symbol

1. Open **Scan** and fit the entire symbol, including all four circular markers, in the frame. For an image already on the device, use **Open image or file**.
2. Watch the progress panel. Auto capture checks sharpness, lighting, and stability across several frames, focuses, and takes a higher-quality picture. If needed, SIGIL uses the sharpest available sequence. You can also tap to focus, switch cameras, enable the flashlight, or trigger capture manually.
3. In **Open**, read the public fields without a password. Enter the password to decrypt private text. Moving to a different section closes the decrypted view.

Standard QR scanners cannot read SIGIL. Dense patterns need good focus and enough space in the frame. An entirely cropped marker, strong glare, or loss of fine detail can prevent recovery.

Try the images in [examples](../examples/). The password `sigil-demo-2026` applies **only to these samples**.

## Settings and shortcuts

| Area | Options |
| --- | --- |
| Interface | Light or dark theme, Russian or English, vibration, saved profiles |
| Design | Five patterns, density, four high-contrast palettes, line thickness within the supported range, decorative elements |
| Encoding and export | Error correction of 24, 48, or 72 bytes per block, compression, export size from 1,024 to 3,072 pixels |
| Privacy | Argon2id memory of 32, 64, or 128 MB, optional Ed25519 signatures, screenshot protection |
| Camera | Camera selection, exposure, analysis interval |

Diagnostics are available only in debug builds.

| Shortcut | Action |
| --- | --- |
| **Ctrl+1** through **Ctrl+5** | Switch sections |
| **Ctrl+O** | Import |
| **Ctrl+Enter** | Save the symbol |

## Privacy and local storage

- SIGIL uses AES-256-GCM with a random 16-byte salt, a 12-byte nonce, and a 32-byte key derived using Argon2id. Public fields and container parameters are authenticated as additional data. Editing the public text causes GCM verification to fail.
- SIGIL verifies an optional Ed25519 signature before decrypting. Compare the key fingerprint with the author through a trusted channel. A signature alone does not establish a person's identity.
- Android Keystore holds the AES key that protects the author's private signing key. You do not need that signing key to decrypt a message you receive.
- Private screens restrict screenshots and overlays. Sending the app to the background locks decrypted text. A decryption that finishes after the lock does not reopen the message.
- The library stores containers in the app's private directory, up to 200 entries and 128 MB. It excludes passwords and decrypted text. Exported images carry the private layer in encrypted form.
- The reader checks versions, lengths, CRC32, the container hash, decompression bounds, and signatures. Legacy formats have their own limits.
- Uninstalling SIGIL removes the local library and signing key. Images exported to a location you chose remain there.

## Build in Ubuntu on WSL

The build scripts use a WSL distribution named `Ubuntu`. Install Java 21, Android SDK 36, Build Tools 36.0.0, NDK 28.2.13676358, and Gradle Wrapper 8.13. The project pins Android Gradle Plugin 8.13.2 and Kotlin 2.2.21.

On a new Ubuntu machine, install the system packages and prepare the Android SDK from the repository root.

```bash
sudo apt-get update
sudo apt-get install -y openjdk-21-jdk-headless ca-certificates curl unzip zip git build-essential cmake ninja-build python3-venv
bash tools/setup-android.sh
```

Then run the build from Windows PowerShell.

```powershell
.\build.ps1
```

The script copies sources to `~/dev/sigil-android` and builds on the Linux filesystem. It sets `GRADLE_USER_HOME=~/.cache/sigil-gradle` for this project and leaves other projects' settings alone. Outputs return to `artifacts/`. The default is a release build. Add `-Development` for a separate debug build.

Installation requires current Windows Platform Tools. The script looks in `tools/platform-tools`, then in the neighboring `sigil-environment/toolchains/platform-tools` directory.

### Preserve the signing identity

Ubuntu stores the release key and password under `~/.local/share/sigil-signing/` with owner-only permissions. They are excluded from the APK and source archive. The test Pixel 11 migrated from the debug certificate to this release key while retaining its data. The distributed APK uses the release key for every signing scheme.

Back up the signing directory separately from the source code. A new key generated on another machine cannot update installations signed with the original identity.

## Verify the build

```powershell
.\install-pixel.ps1 -RunTests
```

The build runs JVM tests and Android Lint and checks the APK signature and ZIP alignment for 16 KB pages. Device tests exercise all five patterns, rotation, perspective, noise, uneven lighting, partial obstruction, multiple sizes and densities, damaged input, encryption, and the application interface. They also cover reading the early multi-page format.

Results are recorded in `artifacts/release-device-tests.log`, `artifacts/TEST-*.xml`, `artifacts/verification/optical-matrix.csv`, and interface screenshots. Synthetic distortions cannot reproduce every combination of printed material and camera.

## Source layout

The Android sources are in [app/src/main/java/dev/sigil/android](../app/src/main/java/dev/sigil/android).

| Path | Responsibility |
| --- | --- |
| `core/` | Binary container, cryptography, error correction, bit placement, text limits |
| `visual/` | Raster and SVG rendering, marker detection, perspective correction, reading dots and line directions |
| `data/` | Local library, Keystore, settings, import, export, printing |
| `ui/` | Interface, styles, camera, controls |
| `SigilViewModel.kt` | Background operations, cancellation, editor state, single-image limit |
| [FORMAT.md](FORMAT.md) | Version 1 protocol specification |
| [SCANNER.md](SCANNER.md) | Decoder design and readability checks |

The project uses AndroidX, Jetpack Compose, CameraX, Kotlin Coroutines, OpenCV 4.13.0, Bouncy Castle 1.86, and the Reed–Solomon implementation from ZXing Core 3.5.3. SIGIL does not use a QR encoder.
