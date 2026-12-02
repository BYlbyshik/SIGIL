#!/usr/bin/env bash
set -euo pipefail
source "$HOME/.config/sigil/android-env.sh"
export GRADLE_USER_HOME="$HOME/.cache/sigil-gradle"
SOURCE_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
BUILD_DIR="$HOME/dev/sigil-android"
mkdir -p "$BUILD_DIR" "$SOURCE_DIR/artifacts"
cp -R "$SOURCE_DIR/app" "$SOURCE_DIR/gradle" "$SOURCE_DIR/gradlew" "$SOURCE_DIR/gradlew.bat" "$SOURCE_DIR/settings.gradle.kts" "$SOURCE_DIR/build.gradle.kts" "$SOURCE_DIR/gradle.properties" "$BUILD_DIR/"
cd "$BUILD_DIR"
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties
chmod +x gradlew
./gradlew --no-daemon --console=plain :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest
"$ANDROID_HOME/build-tools/36.0.0/apksigner" verify app/build/outputs/apk/debug/app-debug.apk
"$ANDROID_HOME/build-tools/36.0.0/zipalign" -c -P 16 4 app/build/outputs/apk/debug/app-debug.apk
cp app/build/outputs/apk/debug/app-debug.apk "$SOURCE_DIR/artifacts/SIGIL-debug.apk"
cp app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk "$SOURCE_DIR/artifacts/SIGIL-tests.apk"
cp app/build/test-results/testDebugUnitTest/TEST-*.xml "$SOURCE_DIR/artifacts/"
cp app/build/reports/lint-results-debug.* "$SOURCE_DIR/artifacts/"
sha256sum "$SOURCE_DIR/artifacts/SIGIL-debug.apk" > "$SOURCE_DIR/artifacts/debug-apk.sha256"
