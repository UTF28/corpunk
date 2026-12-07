#!/bin/bash
# Give Gradle a local JDK 17 so the toolchain stops trying to download one.
#
# Why this exists: build.gradle asks for `java.toolchain.languageVersion = 17`. When Gradle cannot
# find an installed 17 it auto-provisions through the foojay resolver, whose redirect lands on
# github.com — unreachable from this machine. The symptom is a build that appears to hang right
# after the mavenizer stage: the daemon sits in SecureFileDownloader.copyIntoFile and
# ~/.gradle/jdks/OpenJDK17U-*.zip.part stops growing. jstack on the daemon is what proves it.
#
# This is a *different* JDK 8 problem (see provision-jdk8.sh): that one is FG's mcmaven provisioning
# a JDK to run Mojang installertools; this one is Gradle's own toolchain management.
#
# The JDK lands in ~/.corpunk-tools and is registered through GRADLE_USER_HOME/gradle.properties.
# System JAVA_HOME is never touched, so this stays safe on a shared machine.
#
# Usage: bash scripts/provision-jdk17.sh
set -euo pipefail

DEST="${CORPUNK_TOOLS:-$HOME/.corpunk-tools}/jdk17"
ZIP="${CORPUNK_TOOLS:-$HOME/.corpunk-tools}/msjdk17.zip"

candidates=(
    "https://aka.ms/download-jdk/microsoft-jdk-17-windows-x64.zip"
    "https://aka.ms/download-jdk/microsoft-jdk-17.0.21.1-windows-x64.zip"
    "https://download.visualstudio.microsoft.com/download/pr/3f577d5e-7346-4d32-bbf1-c745b117773b/f8fcd04719b27c325190e99ea4049633/microsoft-jdk-17.0.21.1-windows-x64.zip"
)

if [ -x "$DEST/bin/java.exe" ] || [ -x "$DEST/bin/java" ]; then
    echo "already present: $DEST"
else
    url=""
    for candidate in "${candidates[@]}"; do
        # A ranged GET, not a HEAD: aka.ms answers the redirects with Content-Length: 0, so a
        # HEAD-based size probe rejects the one source that actually works here.
        code=$(curl -sL --max-time 25 -r 0-0 -o /dev/null -w '%{http_code}' "$candidate")
        case "$code" in
            200 | 206) url="$candidate"; echo "source reachable (HTTP $code): $url"; break ;;
            *) echo "skip (HTTP ${code:-none}): $candidate" ;;
        esac
    done
    [ -n "$url" ] || { echo "no reachable source for a JDK 17 archive" >&2; exit 1; }

    echo "downloading (~180 MB)..."
    if [ -f "$ZIP" ] && [ "$(wc -c <"$ZIP" | tr -d ' ')" -gt 100000000 ]; then
        echo "reusing $ZIP"
    else
        curl -fSL --retry 3 -o "$ZIP" "$url"
    fi
    bytes=$(wc -c <"$ZIP" | tr -d ' ')
    [ "${bytes:-0}" -gt 100000000 ] || { echo "archive is only $bytes bytes, refusing to extract" >&2; exit 1; }
    mkdir -p "$DEST"
    # unzip is not guaranteed on Git Bash; python ships with the toolchain everyone already has.
    # Extract into a staging dir: flattening in place means the glob deletes what it just unpacked.
    stage="${DEST}.staging"
    rm -rf "$stage"; mkdir -p "$stage"
    python -c "import zipfile,sys;zipfile.ZipFile(sys.argv[1]).extractall(sys.argv[2])" "$ZIP" "$stage"
    inner=$(find "$stage" -mindepth 1 -maxdepth 1 -type d -name 'jdk*' | head -1)
    [ -n "$inner" ] || { echo "extraction produced no jdk* dir in $stage" >&2; rm -rf "$stage"; exit 1; }
    rm -rf "${DEST:?}"
    mv "$inner" "$DEST"
    rm -rf "$stage"
fi

exe="$DEST/bin/java.exe"; [ -x "$exe" ] || exe="$DEST/bin/java"
"$exe" -version 2>&1 | head -1
case "$("$exe" -version 2>&1)" in
    *'"17'*) ;;
    *) echo "downloaded JDK is not 17; refusing to register it" >&2; exit 1 ;;
esac

bash "$(dirname "$0")/register-toolchain.sh" "$DEST"

echo
echo "next: sh gradlew --stop && sh gradlew build test"
