#!/usr/bin/env bash
# WSL host replay using the project's Gradle cache and a desktop OpenCV JNI build.
# Usage: bash tools/scanner-replay/replay.sh path/to/image.png [more images ...]
# SIGIL_SOURCE_ROOT may point to a different checkout to run the same harness there.
set -euo pipefail
script_dir=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
project_dir=$(cd "$script_dir/../.." && pwd)
source_dir="${SIGIL_SOURCE_ROOT:-$project_dir}/app/src/main/java/dev/sigil/android"
gradle_cache="${GRADLE_USER_HOME:-$HOME/.cache/sigil-gradle}"
cache="$HOME/.cache/sigil-host-scanner"
mkdir -p "$cache"
desktop="$cache/opencv.jar"
sha256=17823d249cb8ba18bc3cdb878db84936694d1cfaeac0f95517e320c8a8c458d9
if [[ ! -f "$desktop" ]]; then
    base=https://repo.maven.apache.org/maven2/org/openpnp/opencv/4.9.0-0/opencv-4.9.0-0.jar
    download=$(mktemp "$cache/download.XXXXXX")
    trap 'rm -f -- "$download"' EXIT
    curl -fsSL --retry 2 -o "$download" "$base"
    echo "$sha256  $download" | sha256sum --check --status
    mv "$download" "$desktop"
fi
echo "$sha256  $desktop" | sha256sum --check --status
locate() { find "$gradle_cache" -type f -name "$1" -print -quit; }
compiler=$(locate 'kotlin-compiler-embeddable-2.0.21.jar')
lib=$(dirname "$compiler")
zxing=$(locate 'core-3.5.3.jar')
crypto=$(locate 'bcprov-jdk18on-1.86.jar')
android_opencv=$(locate 'opencv-4.13.0-runtime.jar')
android_jar="${ANDROID_HOME:-$HOME/Android/Sdk}/platforms/android-36/android.jar"
cp="$desktop:$android_opencv:$android_jar:$crypto:$zxing:$lib/kotlin-stdlib-2.0.21.jar"
work=$(mktemp -d "$cache/run.XXXXXX")
trap 'rm -rf -- "$work"' EXIT
sources=("$source_dir"/core/*.kt)
for file in "$source_dir"/visual/*.kt; do
    case "$(basename "$file")" in CameraController.kt|SymbolRenderer.kt) continue;; esac
    sources+=("$file")
done
java -cp "$lib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect \
    -jvm-target 17 -classpath "$cp" -d "$work/replay.jar" "${sources[@]}" "$script_dir/Replay.kt" >&2
java -Xmx1g -cp "$work/replay.jar:$cp" ReplayKt "$@"
