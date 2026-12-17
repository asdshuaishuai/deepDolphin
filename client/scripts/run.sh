#!/usr/bin/env bash
# run.sh —— 启动 CMP 客户端（gradle run，需要 DISPLAY）。
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export JAVA_HOME="$(ls -d "$HOME"/.local/jdk/jdk-21* 2>/dev/null | sort -V | tail -1)"
: "${JAVA_HOME:?未找到 JDK 21（~/.local/jdk/jdk-21*）}"
export PATH="$JAVA_HOME/bin:$PATH"
: "${DISPLAY:=:0}"; export DISPLAY
cd "$HERE"
exec "${GRADLE_BIN:-$HERE/gradlew}" run
