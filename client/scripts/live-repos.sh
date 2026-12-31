#!/usr/bin/env bash
# 重建真机判据用的活体仓库：/tmp/vtest（置信度探针，1 文件 4 符号）与 /tmp/vtest2（里程碑写回执往返）。
#
# 【为什么要有它】这两个仓库 2026-10-20 起就住在 /tmp，注册表（~/.deepgit/registry.json，引擎的数据）记的是 /tmp 路径；
# 本机重启会清空 /tmp，于是客户端综合预览上两行「读不出来：路径不存在或卷未挂载」（2026-12-31 重启后抓到），
# 真机档判据（EngineMirrorDriftTest live tier、SkinContrastAudit 默认项目 vtest）也跟着没东西可量。
# 仓库本身是可丢弃的夹具：内容按 fixtures/confidence/confidence.json 里记的符号形状复原（suspect.py 的
# todo / very_long_function / placeholder / swallow 四处），不追求逐字节一致。
# 只在路径不存在时创建（幂等）；不动注册表——注册表是引擎的，客户端不直接写。
#
# 用法：scripts/live-repos.sh            # 缺哪个建哪个
#       scripts/live-repos.sh --force    # 删掉重建（会丢掉 /tmp 里这两个仓库的一切）

set -euo pipefail
FORCE=0
[ "${1:-}" = "--force" ] && FORCE=1

GIT=(git -c user.name="${GIT_AUTHOR_NAME:-canopy-live}" -c user.email="${GIT_AUTHOR_EMAIL:-canopy-live@localhost}" -c init.defaultBranch=main -c commit.gpgsign=false)

make_repo() {
  local dir="$1"
  if [ -d "$dir/.git" ] && [ "$FORCE" = "0" ]; then echo "已在：$dir"; return; fi
  rm -rf "$dir"
  mkdir -p "$dir"
  "${GIT[@]}" init -q "$dir"
}

# ── /tmp/vtest：置信度探针 ──
make_repo /tmp/vtest
if [ ! -f /tmp/vtest/suspect.py ]; then
  cat > /tmp/vtest/suspect.py <<'PY'
"""置信度探针：故意留四处疑点，给 dendro / 体检当活体样本。不要修好它。"""

import os  # noqa: F401  (placeholder)


def load(path):
    # TODO: 没做的错误处理
    return open(path).read()


def very_long_function(a, b, c, d, e, f, g, h, i, j, k, l, m, n, o, p):
    total = 0
    for x in (a, b, c, d, e, f, g, h, i, j, k, l, m, n, o, p):
        total += x if x else 0
    for x in (a, b, c, d, e, f, g, h, i, j, k, l, m, n, o, p):
        total -= x if x else 0
    for x in (a, b, c, d, e, f, g, h, i, j, k, l, m, n, o, p):
        total += x if x else 0
    for x in (a, b, c, d, e, f, g, h, i, j, k, l, m, n, o, p):
        total -= x if x else 0
    return total


placeholder = None


def swallow(data):
    try:
        return risky(data)
    except Exception:
        pass


def risky(data):
    return eval(data)  # noqa: S307
PY
  cat > /tmp/vtest/README.md <<'MD'
# vtest

真机判据用的活体仓库（置信度探针）。重建脚本：客户端仓 `client/scripts/live-repos.sh`。
MD
  "${GIT[@]}" -C /tmp/vtest add -A
  "${GIT[@]}" -C /tmp/vtest commit -q -m "chore: 置信度探针初始版本"
  echo "已建：/tmp/vtest"
fi

# ── /tmp/vtest2：里程碑写回执往返 ──
make_repo /tmp/vtest2
if [ ! -f /tmp/vtest2/app.py ]; then
  cat > /tmp/vtest2/app.py <<'PY'
"""里程碑写回执往返用的最小工程。"""


def add(a, b):
    return a + b
PY
  cat > /tmp/vtest2/README.md <<'MD'
# vtest2

真机判据用的活体仓库（里程碑新建 → 删除往返）。重建脚本：客户端仓 `client/scripts/live-repos.sh`。
MD
  "${GIT[@]}" -C /tmp/vtest2 add -A
  "${GIT[@]}" -C /tmp/vtest2 commit -q -m "chore: 最小工程初始版本"
  echo "已建：/tmp/vtest2"
fi
