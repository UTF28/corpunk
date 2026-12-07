#!/bin/sh
# L1.5 —— 离线单测：只编译 core/ + 观测记录 + limb_shape 读取链，然后用 junit console 直接跑。
# 分层定义见 docs/test/测试规范.md。这一层的价值全在"没有 Minecraft"：能编译就说明那批文件
# 真的不含 MC，跑绿就说明它们的行为不需要一个游戏。需要两个本机 jar，路径不进仓库：
#   CORPUNK_JUNIT_CONSOLE  junit-platform-console-standalone，版本必须与 gradle.properties 的
#                          junit-bom 对齐，否则会出现"L1.5 绿、L2 红"的假绿
#   GRADLE_USER_HOME       隔离的 gradle home，从它的缓存里取 gson
# 用法：sh scripts/l15-offline-tests.sh
set -e

root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cd "$root"

junit=${CORPUNK_JUNIT_CONSOLE:-${CORPUNK_TOOLS:-D:/Dev/corpunk-tools}/junit-platform-console-standalone-1.11.4.jar}
gson=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/com.google.code.gson/gson" \
    -name 'gson-*.jar' 2>/dev/null | head -n 1)
if [ ! -f "$junit" ]; then
    echo "missing junit console jar: $junit" >&2
    exit 1
fi
if [ -z "$gson" ]; then
    echo "no cached gson jar under ${GRADLE_USER_HOME:-$HOME/.gradle}; run a gradle build once" >&2
    exit 1
fi

main=src/main/java/dev/utf28/corpunk
tests=src/test/java/dev/utf28/corpunk
# Classpath entries have to be absolute Windows paths. With a relative first entry, MSYS silently
# hands javac something it cannot read and every test file then fails as "package org.junit does not
# exist" — which looks like a missing jar and is not one.
winroot=$(cd "$root" && pwd -W 2>/dev/null || pwd)
out="$winroot/build/l15/classes"
test_out="$winroot/build/l15/test-classes"
rm -rf build/l15
mkdir -p "$out" "$test_out"

# 生产侧：core/ 全部，加上下面这几个不含 MC 的文件。清单与 PurityGateTest 里那份是同一件事的
# 两种写法——那份负责"漏了会被点名"，这份负责"真的能编译"。
javac -nowarn -encoding UTF-8 -d "$out" -cp "$gson" \
    $(find "$main/core" -name '*.java') \
    "$main/shape/BoneBox.java" \
    "$main/shape/BoneSample.java" \
    "$main/shape/Observation.java" \
    "$main/shape/ShapeDoc.java" \
    "$main/data/ValidationIssue.java" \
    "$main/data/shape/LoadContext.java" \
    "$main/data/shape/ShapeFileReader.java" \
    "$main/data/shape/LimbShapeRegistry.java"

javac -nowarn -encoding UTF-8 -d "$test_out" -cp "$out;$gson;$junit" \
    $(find "$tests/core" -name '*.java') \
    "$tests/shape/BoneBoxTest.java" \
    "$tests/shape/BoneSampleTest.java" \
    "$tests/shape/ObservationTest.java" \
    "$tests/data/shape/ShapeFileReaderTest.java"

# ';' 是 JVM 在 Windows 上的 classpath 分隔符，这里不能写成 ':'。
java -jar "$junit" execute -cp "$out;$test_out;$gson" --scan-class-path --details=summary
