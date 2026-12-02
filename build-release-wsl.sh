#!/usr/bin/env bash
set -euo pipefail
umask 077
source "$HOME/.config/sigil/android-env.sh"
export GRADLE_USER_HOME="$HOME/.cache/sigil-gradle"
SOURCE_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
BUILD_DIR="$HOME/dev/sigil-android"
SIGNING_DIR="$HOME/.local/share/sigil-signing"
mkdir -p "$BUILD_DIR" "$SOURCE_DIR/artifacts" "$SIGNING_DIR"
chmod 700 "$SIGNING_DIR"
cp -R "$SOURCE_DIR/app" "$SOURCE_DIR/gradle" "$SOURCE_DIR/gradlew" "$SOURCE_DIR/gradlew.bat" "$SOURCE_DIR/settings.gradle.kts" "$SOURCE_DIR/build.gradle.kts" "$SOURCE_DIR/gradle.properties" "$BUILD_DIR/"
cd "$BUILD_DIR"
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties
chmod +x gradlew
./gradlew --no-daemon --console=plain -PsigilTestBuildType=release :app:assembleRelease :app:testReleaseUnitTest :app:lintRelease :app:assembleReleaseAndroidTest

if [[ ! -f "$SIGNING_DIR/password.txt" ]]; then
    python3 -c 'import os,secrets,pathlib; p=pathlib.Path.home()/".local/share/sigil-signing/password.txt"; fd=os.open(p,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600); os.write(fd,(secrets.token_urlsafe(40)+"\n").encode()); os.close(fd)'
fi
if [[ ! -f "$SIGNING_DIR/release.p12" ]]; then
    keytool -genkeypair -keystore "$SIGNING_DIR/release.p12" -storetype PKCS12 -alias sigil-release \
        -keyalg RSA -keysize 3072 -validity 10950 -dname 'CN=SIGIL Release' \
        -storepass:file "$SIGNING_DIR/password.txt" -keypass:file "$SIGNING_DIR/password.txt" -noprompt
fi
SIGNER="$ANDROID_HOME/build-tools/36.0.0/apksigner"
ALIGN="$ANDROID_HOME/build-tools/36.0.0/zipalign"
VERSION=$(python3 -c 'import json; print(json.load(open("app/build/outputs/apk/release/output-metadata.json"))["elements"][0]["versionName"])')
FINAL_APK="$SOURCE_DIR/artifacts/SIGIL-$VERSION.apk"
"$ALIGN" -f -P 16 4 app/build/outputs/apk/release/app-release-unsigned.apk "$BUILD_DIR/release-aligned.apk"
# The Pixel was migrated to this private certificate before distributing the
# final APK. Do not ship a v2 signature made with the public Android debug key.
"$SIGNER" sign --out "$FINAL_APK" \
    --debuggable-apk-permitted false --v1-signing-enabled false \
    --ks "$SIGNING_DIR/release.p12" --ks-key-alias sigil-release --ks-pass "file:$SIGNING_DIR/password.txt" \
    "$BUILD_DIR/release-aligned.apk"
TEST_APK=$(find app/build/outputs/apk/androidTest/release -maxdepth 1 -name '*.apk' -print -quit)
"$SIGNER" sign --out "$SOURCE_DIR/artifacts/SIGIL-release-tests.apk" \
    --ks "$SIGNING_DIR/release.p12" --ks-key-alias sigil-release --ks-pass "file:$SIGNING_DIR/password.txt" "$TEST_APK"
"$SIGNER" verify --verbose --print-certs "$FINAL_APK" > "$SOURCE_DIR/artifacts/release-signature.txt"
"$ALIGN" -c -P 16 4 "$FINAL_APK"
"$ANDROID_HOME/build-tools/36.0.0/aapt2" dump badging "$FINAL_APK" > "$SOURCE_DIR/artifacts/release-package.txt"
"$ANDROID_HOME/build-tools/36.0.0/aapt2" dump xmltree "$FINAL_APK" --file AndroidManifest.xml > "$SOURCE_DIR/artifacts/release-manifest.txt"
if grep -q 'application-debuggable\|android.permission.INTERNET' "$SOURCE_DIR/artifacts/release-package.txt"; then
    printf 'Release verification failed.\n' >&2; exit 1
fi
cp app/build/test-results/testReleaseUnitTest/TEST-*.xml "$SOURCE_DIR/artifacts/"
cp app/build/reports/lint-results-release.* "$SOURCE_DIR/artifacts/"
(cd "$SOURCE_DIR/artifacts" && sha256sum "SIGIL-$VERSION.apk" > apk.sha256)
printf 'SIGNED RELEASE READY\n'
