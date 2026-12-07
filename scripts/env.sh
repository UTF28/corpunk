#!/usr/bin/env bash
# Point this shell at a JDK without touching the system-wide JAVA_HOME.
#   source scripts/env.sh          -> use $CORPUNK_JDK, or JDK 17 if present
#   CORPUNK_JDK=... source scripts/env.sh
set -u

pick_jdk() {
  if [ -n "${CORPUNK_JDK:-}" ]; then echo "$CORPUNK_JDK"; return; fi
  # Prefer a 17 for the Gradle daemon if one is installed (FG7 also runs on newer JDKs).
  for cand in \
    "/c/Program Files/Microsoft/jdk-17.0.13+11" \
    "/c/Program Files/Eclipse Adoptium/jdk-17" \
    "/c/Program Files/Java/jdk-17"; do
    [ -x "$cand/bin/java" ] && { echo "$cand"; return; }
  done
  # Fall back to whatever the machine already has.
  if [ -n "${JAVA_HOME:-}" ]; then echo "$JAVA_HOME"; return; fi
  echo ""
}

JDK="$(pick_jdk)"
JDK="${JDK//\\//}"

if [ -z "$JDK" ] || [ ! -x "$JDK/bin/java" ]; then
  echo "corpunk: no usable JDK found. Set CORPUNK_JDK to a JDK 17+ home." >&2
  return 1 2>/dev/null || exit 1
fi

export JAVA_HOME="$JDK"
export PATH="$JAVA_HOME/bin:$PATH"
echo "corpunk: JAVA_HOME=$JAVA_HOME"
java -version 2>&1 | head -1
echo "Now run: ./gradlew build test   (from the repository root)"
