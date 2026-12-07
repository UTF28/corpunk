#!/bin/bash
# Register JDK directories with Gradle's toolchain resolver.
#
# Why a helper exists: on this machine two different build stages demand JDKs that Gradle cannot
# fetch by itself (the foojay redirect lands on github.com, which is unreachable here), and FG7's
# `renamer` plugin asks for them as *Gradle toolchains* rather than through its own provisioner:
#   - languageVersion=17 -> compileJava / runClient
#   - languageVersion=8  -> :_rename_dep_0 (RenameJar), and it fails as a configuration-cache
#     serialization error, which does not look like a missing JDK at all
# So both JDKs have to end up in org.gradle.java.installations.paths, not just in FG's cache.
#
# Two rules that cost real debugging time (docs/dev/环境搭建.md §6.2):
#   - the path must use FORWARD slashes; a .properties file eats backslashes as escapes
#   - multiple paths are COMMA separated
# Nothing here touches system JAVA_HOME, and the file lives in GRADLE_USER_HOME, so CI is unaffected.
#
# Usage: bash scripts/register-toolchain.sh <jdk-dir> [<jdk-dir> ...]
set -euo pipefail

GPROPS="${GRADLE_USER_HOME:-$HOME/.gradle}/gradle.properties"
[ $# -ge 1 ] || { echo "usage: $0 <jdk-dir> [<jdk-dir> ...]" >&2; exit 1; }

paths=""
for dir in "$@"; do
    exe="$dir/bin/java.exe"
    [ -x "$exe" ] || exe="$dir/bin/java"
    [ -x "$exe" ] || { echo "not a JDK home (no bin/java): $dir" >&2; exit 1; }
    echo "  $("$exe" -version 2>&1 | head -1)  <- $dir"
    p=$(cygpath -m "$dir" 2>/dev/null || printf '%s' "$dir" | sed 's#^/\([a-zA-Z]\)/#\1:/#')
    case ",$paths," in *",$p,"*) ;; *) paths="${paths:+$paths,}$p" ;; esac
done

# Merge with whatever is already registered, then write exactly one line (no duplicate keys).
existing=$(grep '^org\.gradle\.java\.installations\.paths=' "$GPROPS" 2>/dev/null | head -1 | cut -d= -f2- || true)
IFS=',' read -ra parts <<<"${existing:+$existing,}$paths"
merged=""
for p in "${parts[@]}"; do
    p=$(printf '%s' "$p" | sed 's/^[[:space:]]*//; s/[[:space:]]*$//')
    [ -n "$p" ] || continue
    case ",$merged," in *",$p,"*) ;; *) merged="${merged:+$merged,}$p" ;; esac
done

touch "$GPROPS"
grep -v '^org\.gradle\.java\.installations\.' "$GPROPS" >"$GPROPS.tmp"
{
    if [ -s "$GPROPS.tmp" ]; then cat "$GPROPS.tmp"; fi
    printf '\n# corpunk: JDKs registered by scripts/provision-jdk*.sh (JAVA_HOME untouched).\n'
    printf 'org.gradle.java.installations.paths=%s\n' "$merged"
    # Fail fast instead of hanging on a stalled download the next time a JDK is missing.
    printf 'org.gradle.java.installations.auto-download=false\n'
} >"$GPROPS.new" && mv "$GPROPS.new" "$GPROPS"
rm -f "$GPROPS.tmp"

echo "wrote $GPROPS:"
grep '^org\.gradle\.java\.installations\.' "$GPROPS"
echo "verify with: sh gradlew -q javaToolchains"
