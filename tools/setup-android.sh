#!/usr/bin/env bash
set -euo pipefail
umask 022

# Run as the regular Ubuntu user, after installing the OS packages.
if [[ $(id -u) -eq 0 ]]; then
    printf 'Run this script as your regular Ubuntu user.\n' >&2
    exit 1
fi

SDK="$HOME/Android/Sdk"
TOOLS="$HOME/.local/share/sigil-toolchains"
CACHE="$HOME/.cache/sigil-downloads"
CONFIG="$HOME/.config/sigil"
mkdir -p "$SDK/cmdline-tools" "$TOOLS" "$CACHE" "$CONFIG"

fetch() {
    curl --fail --location --retry 3 --connect-timeout 20 --output "$2.part" "$1"
    mv -- "$2.part" "$2"
}

if [[ ! -x "$SDK/cmdline-tools/22.0/bin/sdkmanager" ]]; then
    fetch https://dl.google.com/android/repository/commandlinetools-linux-15859902_latest.zip "$CACHE/android-commandlinetools-15859902.zip"
    printf '%s  %s\n' 4e4c464f145a7512b57d088ac6c278c03c9eea610886b35a5e0804e74eedf583 "$CACHE/android-commandlinetools-15859902.zip" | sha256sum --check -
    staging=$(mktemp -d "$CACHE/cmdline.XXXXXX")
    unzip -q "$CACHE/android-commandlinetools-15859902.zip" -d "$staging"
    mv -- "$staging/cmdline-tools" "$SDK/cmdline-tools/22.0"
    rmdir "$staging"
fi

if [[ ! -x "$TOOLS/gradle-8.13/bin/gradle" ]]; then
    fetch https://services.gradle.org/distributions/gradle-8.13-bin.zip "$CACHE/gradle-8.13-bin.zip"
    fetch https://services.gradle.org/distributions/gradle-8.13-bin.zip.sha256 "$CACHE/gradle-8.13-bin.zip.sha256"
    gradle_sha=$(tr -d '\r\n' < "$CACHE/gradle-8.13-bin.zip.sha256")
    [[ "$gradle_sha" =~ ^[0-9a-f]{64}$ ]]
    printf '%s  %s\n' "$gradle_sha" "$CACHE/gradle-8.13-bin.zip" | sha256sum --check -
    unzip -q "$CACHE/gradle-8.13-bin.zip" -d "$TOOLS"
fi

cat > "$CONFIG/android-env.sh" <<'ENV'
# SIGIL Android build environment. Safe to source more than once.
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
for sigil_bin in "$JAVA_HOME/bin" "$ANDROID_HOME/cmdline-tools/22.0/bin" "$ANDROID_HOME/platform-tools" "$HOME/.local/share/sigil-toolchains/gradle-8.13/bin"; do
    case ":$PATH:" in
        *":$sigil_bin:"*) ;;
        *) export PATH="$sigil_bin:$PATH" ;;
    esac
done
unset sigil_bin
ENV

for startup in "$HOME/.profile" "$HOME/.bashrc"; do
    if ! grep -Fq '.config/sigil/android-env.sh' "$startup" 2>/dev/null; then
        printf '\n# SIGIL Android development\n[ ! -f "$HOME/.config/sigil/android-env.sh" ] || . "$HOME/.config/sigil/android-env.sh"\n' >> "$startup"
    fi
done

source "$CONFIG/android-env.sh"
[[ -x "$JAVA_HOME/bin/java" ]]
# Accept the licenses for the Android SDK components needed by this setup.
# The producer can receive SIGPIPE once sdkmanager has consumed the answers.
set +o pipefail
yes | sdkmanager --sdk_root="$SDK" --licenses > "$CACHE/licenses.log" 2>&1
license_status=${PIPESTATUS[1]}
set -o pipefail
if [[ "$license_status" -ne 0 ]]; then
    cat "$CACHE/licenses.log" >&2
    exit "$license_status"
fi
sdkmanager --sdk_root="$SDK" 'platform-tools' 'platforms;android-36' 'build-tools;36.0.0' 'ndk;28.2.13676358' 'cmake;3.22.1'
java -version
gradle --version
adb version
sdkmanager --sdk_root="$SDK" --list_installed
