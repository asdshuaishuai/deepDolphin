#!/usr/bin/env bash
# package-device.sh —— 构建本设备的安装包：客户端 deb + **捆绑 Cambium 引擎**（二进制 + 仓颉运行时 + OCR 委托 sidecar + 启动器）。
#
# 为什么要有它：装一个客户端就该拿到全部能力（2026-11-28 用户）。引擎从本机已装的 Cambium 取
# （~/.local/libexec/cambium/cambium.bin + ~/.local/runtime；ENGINE_BIN / ENGINE_RUNTIME / ENGINE_OCR 可覆盖），
# 注入 deb 的 /opt/canopy/engine/ 后原样重打（DEBIAN/ 控制元数据不动）。装机后：
#   · 设置 → AI Agent 集成 → 「安装 CLI」把捆绑引擎挂到 ~/.local/bin/cambium（PATH 上，agent 直接可用）；
#   · 同页可把 cambium mcp 注册进 Claude Code / Codex 的配置、把 SKILL.md 装进 agent 技能目录
#     （canopy/agent/AgentIntegration.kt，改用户配置前自动留 .bak-before-cambium 备份）。
# 用法：scripts/package-device.sh            # 打包 + 重打 deb（不安装）
#       scripts/package-device.sh --install  # 打包后交给 scripts/install-user.sh 装到本机
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"   # client/
export JAVA_HOME="$(ls -d "$HOME"/.local/jdk/jdk-21* 2>/dev/null | sort -V | tail -1)"
: "${JAVA_HOME:?未找到 JDK 21（~/.local/jdk/jdk-21*）}"
export PATH="$JAVA_HOME/bin:$PATH"
GRADLE="${GRADLE_BIN:-$HERE/gradlew}"

ENG_BIN="${ENGINE_BIN:-$HOME/.local/libexec/cambium/cambium.bin}"
RUNTIME="${ENGINE_RUNTIME:-$HOME/.local/runtime}"
[ -x "$ENG_BIN" ] || { echo "✗ 引擎二进制不可执行：$ENG_BIN（先装 Cambium 引擎，或用 ENGINE_BIN= 指定）"; exit 1; }
[ -d "$RUNTIME" ] || { echo "✗ 引擎运行时缺失：$RUNTIME（用 ENGINE_RUNTIME= 指定）"; exit 1; }

# 捆绑的 OCR 委托 sidecar：引擎构建钩子（build.cj post-build）的产物。
# 顺序：ENGINE_OCR 显式指定 → 引擎二进制同目录的可见名（工作树构建产物）→ 隐藏名
# （引擎 install.sh 装出来的形态）。没有它就打不了「能力完整」的包。
OCR="${ENGINE_OCR:-}"
if [ -z "$OCR" ]; then
  for CAND in "$(dirname "$ENG_BIN")/opencodereview" "$(dirname "$ENG_BIN")/.opencodereview"; do
    if [ -x "$CAND" ]; then OCR="$CAND"; break; fi
  done
fi
if [ -z "$OCR" ] || [ ! -x "$OCR" ]; then
  echo "✗ 找不到捆绑的 OpenCodeReview sidecar（先 cjpm build，或用 ENGINE_OCR= 指定）"
  exit 1
fi
OCR_DIR="$(dirname "$OCR")"
OCR_LICENSE="$OCR_DIR/opencodereview-LICENSE.txt"
[ -f "$OCR_LICENSE" ] || { echo "✗ 缺少 OpenCodeReview LICENSE：$OCR_LICENSE"; exit 1; }

echo "› gradle packageDeb"
( cd "$HERE" && "$GRADLE" packageDeb -q )
DEB=$(ls -t "$HERE"/build/compose/binaries/main/deb/canopy_*.deb | grep -v -- "-with-engine" | head -1)
[ -n "$DEB" ] || { echo "✗ packageDeb 没产出 deb"; exit 1; }
echo "  $DEB  $(du -h "$DEB" | cut -f1)"

STAGE=$(mktemp -d)

trap 'rm -rf "$STAGE"' EXIT
# --raw-extract 保留 DEBIAN/ 控制目录：重打出来的包元数据（包名/版本/依赖/脚本）与原包一致
dpkg-deb --raw-extract "$DEB" "$STAGE"
# 引擎 runtime 的库在用户家目录里是 750（属主可读），打进系统级 deb 后变成 root:root 750 ——
# 非 root 用户读不了，引擎报「cannot open shared object file」。deb 里的文件必须是全局可读/可执行。

E="$STAGE/opt/canopy/engine"
mkdir -p "$E/bin"
cp "$ENG_BIN" "$E/cambium.bin"
cp "$OCR" "$E/opencodereview"
# Apache-2.0：分发二进制必须随附许可证与 notice，不能只留在引擎源码树里。
cp "$OCR_LICENSE" "$E/opencodereview-LICENSE.txt"
for notice in opencodereview-viewer-icons-NOTICE.txt opencodereview-provider-icons-NOTICE.txt; do
  if [ -f "$OCR_DIR/$notice" ]; then cp "$OCR_DIR/$notice" "$E/$notice"; fi
done
cp -r "$RUNTIME" "$E/runtime"
# 引擎 runtime 的库在用户家目录里是 750（属主可读），打进系统级 deb 后变成 root:root 750 ——
# 非 root 用户读不了，引擎报「cannot open shared object file」。deb 里的文件必须是全局可读/可执行。
chmod -R a+rX "$E"
cat > "$E/bin/cambium-engine" <<'LAUNCH'
#!/usr/bin/env bash
# Canopy 应用镜像捆绑的 Cambium 引擎（客户端「设置 → AI Agent 集成」会把它挂到 ~/.local/bin/cambium）。
DIR="$(cd "$(dirname "$(readlink -f "$0")")/.." && pwd)"
# 捆绑的 OCR 委托 sidecar：显式给绝对路径，PATH 上另一份 opencodereview 不会顶替。
export CAMBIUM_OCR_BIN="${CAMBIUM_OCR_BIN:-$DIR/opencodereview}"
# 仓颉运行时的堆上限由 cjHeapSize 决定（必须带单位；不带会被静默忽略），默认值偏小：大仓库的图谱渲染
# 在默认堆下 OutOfMemoryError（gameflow 18MB payload 实测，新旧引擎都崩；报出来只有一句「内部错误」，
# 要 --verbose 才看得到 OutOfMemoryError）。它只在进程启动前生效，程序自己改不了——只能在启动器这一层设。
# 同引擎 scripts/cambium.sh：用户 / 调用方显式设置时不覆盖。判据：EngineLauncherScriptTest。
export cjHeapSize="${cjHeapSize:-1gb}"
exec env LD_LIBRARY_PATH="$DIR/runtime${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}" "$DIR/cambium.bin" "$@"
LAUNCH
chmod +x "$E/bin/cambium-engine"

OUT="${DEB%.deb}-with-engine.deb"
dpkg-deb --root-owner-group -b "$STAGE" "$OUT"
rm -f "$DEB"   # 只出一个包：带引擎的才是发行物（2026-11-28 用户定）
echo "✓ $OUT  $(du -h "$OUT" | cut -f1)"
echo "  校验："; dpkg-deb -c "$OUT" | grep -E "engine/(bin/cambium-engine|cambium.bin|opencodereview|opencodereview-LICENSE|runtime/$|runtime/lib)" | head -8

if [ "${1:-}" = "--install" ]; then
  echo "› scripts/install-user.sh（装最新 deb = 捆绑引擎版）"
  bash "$HERE/scripts/install-user.sh" "$OUT"
fi
