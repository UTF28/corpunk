#!/bin/bash
# Make the JDK 8 that ForgeGradle 7 needs available, twice over.
#
# Two consumers, discovered one at a time on a machine where github.com is unreachable:
#   1. FG7's mcmaven "Disco" java provisioner downloads a Temurin 8 to run Mojang's installertools
#      for the 1.20.1 official mappings. Its foojay redirect lands on github.com, so the build dies
#      with `JavaProvisionerException: Failed to provision Disco download` - which reads like a
#      Gradle bug and is a reachability problem. api.foojay.io, aka.ms, piston-data.mojang.com and
#      maven.minecraftforge.net all work here; only github.com does not.
#   2. The `net.minecraftforge.renamer` plugin declares `languageVersion=8` as a *Gradle toolchain*
#      for the RenameJar task (`:_rename_dep_0`). Missing it surfaces as
#      "Configuration cache state could not be cached: field `__javaLauncher__` ... Cannot find a
#      Java installation ... matching {languageVersion=8}" - i.e. a serialization error, nothing
#      like a missing JDK. So step 2 is registering that same JDK 8 with Gradle.
#
# Disco caches an archive next to a sidecar carrying its checksum, so dropping a byte-identical zip
# into the cache dir is enough for (1). Nothing is installed system-wide and JAVA_HOME is untouched.
#
# Usage: bash scripts/provision-jdk8.sh
set -euo pipefail

CACHE="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/minecraftforge/forgegradle/mavenizer/caches"
if [ ! -d "$CACHE" ]; then
    echo "no mavenizer cache dir yet ($CACHE). Run './gradlew tasks' once so FG can write the sidecar." >&2
    exit 1
fi

# The sidecar is the only place the exact expected filename and checksum are recorded. If foojay
# picks a different build (newer 8u, or a non-Windows host) this script follows it automatically.
json=$(ls "$CACHE"/*.zip.json 2>/dev/null | grep -i 'jdk_x64.*_8u\|OpenJDK8' | head -1 || true)
[ -n "$json" ] || json=$(ls "$CACHE"/*8[uU]*.zip.json 2>/dev/null | head -1 || true)
if [ -z "$json" ]; then
    echo "no JDK 8 sidecar in $CACHE - FG has not asked for one yet; run './gradlew build' first." >&2
    exit 1
fi

file=$(grep -o '"filename": *"[^"]*"' "$json" | head -1 | sed 's/.*: *"//; s/"$//')
want=$(grep -o '"checksum": *"[^"]*"' "$json" | head -1 | sed 's/.*: *"//; s/"$//')
dir="${file%.zip}"
extracted="$CACHE/$dir"
echo "target: $file (sha256 $want)"

if [ ! -x "$extracted/bin/java.exe" ] && [ ! -x "$extracted/bin/java" ]; then
    if [ ! -f "$CACHE/$file" ]; then
        name=$(basename "$file" .zip)          # OpenJDK8U-jdk_x64_windows_hotspot_8u514b01
        major=$(printf '%s' "$name" | sed -n 's/.*jdk_x64_[a-z]*_\([0-9]*\)u.*/\1/p')
        url=""
        for candidate in \
            "https://mirrors.tuna.tsinghua.edu.cn/Adoptium/$major/jdk/x64/windows/$file" \
            "https://mirrors.ustc.edu.cn/adoptium/releases/$file" \
            "https://github.com/adoptium/temurin$major-binaries/releases/download/$file"; do
            size=$(curl -sIL --max-time 15 "$candidate" | tr -d '\r' | awk 'BEGIN{FS="[: "}tolower($1)=="content-length"{v=$2}END{print v+0}')
            if [ "${size:-0}" -gt 1000000 ]; then url="$candidate"; echo "mirror ok: $url"; break; fi
            echo "skip (size=${size:-none}): $candidate"
        done
        [ -n "$url" ] || { echo "no reachable mirror; download $file manually into $CACHE" >&2; exit 1; }
        echo "downloading (~102 MB)..."
        curl -fL --retry 3 -o "$CACHE/$file.part" "$url"
        got=$(sha256sum "$CACHE/$file.part" | cut -d' ' -f1)
        [ "$got" = "$want" ] || { rm -f "$CACHE/$file.part"; echo "checksum mismatch: got $got want $want" >&2; exit 1; }
        mv "$CACHE/$file.part" "$CACHE/$file"
        echo "seeded $CACHE/$file"
    fi
    echo "FG extracts the zip itself, during the mapping stage. Run 'sh gradlew build' once, then re-run this" >&2
    echo "script so the extracted JDK can be registered as a Gradle toolchain (RenameJar needs languageVersion=8)." >&2
    exit 0
fi

# Register a copy outside the Gradle cache: mavenizer dirs are prunable, and a toolchain path that
# vanishes between builds fails with the misleading serialization error above.
TOOLS="${CORPUNK_TOOLS:-$HOME/.corpunk-tools}/jdk8"
if [ ! -x "$TOOLS/bin/java.exe" ] && [ ! -x "$TOOLS/bin/java" ]; then
    mkdir -p "$TOOLS"
    cp -r "$extracted"/. "$TOOLS"/
    echo "mirrored $extracted -> $TOOLS"
fi
bash "$(dirname "$0")/register-toolchain.sh" "$TOOLS"
