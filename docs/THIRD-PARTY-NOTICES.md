# Third-party notices

SIGIL uses the following components. Dependency versions are pinned in the [Android build configuration](../app/build.gradle.kts).

| Component | Role | Project and license |
| --- | --- | --- |
| AndroidX, Jetpack Compose and CameraX | UI, lifecycle and camera capture | [AndroidX source](https://android.googlesource.com/platform/frameworks/support/) · [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| Kotlin and Kotlin Coroutines | Language runtime and asynchronous work | [Kotlin](https://github.com/JetBrains/kotlin) · [Coroutines](https://github.com/Kotlin/kotlinx.coroutines) · [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| OpenCV 4.13.0 | Marker detection, image transforms and sampling | [OpenCV license](https://github.com/opencv/opencv/blob/4.13.0/LICENSE) · [Bundled third-party components](https://github.com/opencv/opencv/tree/4.13.0/3rdparty) |
| Bouncy Castle Java 1.86 | Argon2id and Ed25519 | [Bouncy Castle Licence](https://www.bouncycastle.org/licence.html) |
| ZXing Core 3.5.3 | Reed–Solomon arithmetic | [ZXing license](https://github.com/zxing/zxing/blob/zxing-3.5.3/LICENSE) |

AndroidX Test, Espresso and the Python development tools are used for verification and local tooling. Their code is outside the runtime APK.
