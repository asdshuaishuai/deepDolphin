# Canopy — Sylva 的跨平台客户端

> 本分支 `feat/canopy-desktop-v0.4` 只保留跨平台客户端：`client/`（Kotlin + Compose Multiplatform，
> macOS / Linux / Windows 都跑它）。此前各平台的原生定制目录（macOS / Linux / deepin / Windows / 鸿蒙）
> 与项目主页 `website/` 已按用户要求移除；需要历史实现请查 `next/cmp` / `main` 分支。
>
> 名字与身份不变：**Sylva** 是项目，**Cambium** 是引擎（独立仓库 `asdshuaishuai/moongit`），
> **Dendro** 是引擎内的置信度模块，**Canopy** 是客户端。仓库目录名 `deepDolphin` / `moongit`、
> `DEEPGIT_BIN` / `DEEPGIT_HOME` 环境变量、`~/.deepgit` 数据目录与 `<!-- deepgit:begin -->` 托管标记
> 都是既有接口，不跟着改名；客户端私有目录会自动从 `~/.config/deepDolphin`、`~/.cache/deepDolphin`
> 迁移到 `~/.config/canopy`、`~/.cache/canopy`，自启条目 `deepdolphin.desktop → canopy.desktop`。

Canopy 是 UI 交互层与 AI 通道：业务核心全部在 [cambium](https://github.com/asdshuaishuai/moongit)
（仓颉引擎，AI 无关）。客户端**只经 CLI 子进程**调用引擎（`cambium <命令> --json`），没有 HTTP、没有 FFI。

**跨平台能力基准**：[PLATFORM-CHARTER.md](PLATFORM-CHARTER.md)（C1–C11）；**客户端施工台账**：[client/PLAN.md](client/PLAN.md)；
**客户端说明与状态**：[client/README.md](client/README.md)。

## 目录结构

```
Canopy/
  client/       Canopy — Compose Multiplatform 桌面客户端（唯一在研客户端）
  assets/icon/  应用图标母版与派生资源（client 打包时并入）
  docs/         客户端实拍与说明（`ui-cmp/`）；旧平台文档仅作历史参照
  AGENTS.md / README.md / PLATFORM-CHARTER.md
```

## 构建与运行

JDK 21 与 Gradle 装在家目录（`~/.local/jdk`、`~/.local/gradle`），脚本自动定位，**不需要 root**：

```sh
cd client
scripts/build.sh --test     # 编译 + 全量判据（末行 CMPTEST_SUMMARY passed=N skipped=S failed=M）
scripts/build.sh --run      # 编译后真窗口启动（需 DISPLAY）
gradle packageDeb           # jpackage 打 deb（或 packageAppImage）
scripts/install-user.sh     # 免 root 安装：~/.local/opt/canopy + ~/.local/bin/canopy + 应用菜单项
```

引擎发现链：`CAMBIUM_BIN` → `MOONGIT_BIN` / `DEEPGIT_BIN`（旧名兜底）→ 仓内构建 → PATH
（`cambium` / `moongit` / `deepgit`）。引擎安装见引擎仓 README；缺系统依赖请用户来装。

## 引擎 / 客户端职责边界

| 职责 | 归属 |
|---|---|
| git 采集、进度库、文档托管写入、AI 摘要 | **引擎** |
| 状态 / 仪表盘 / 里程碑 / 文档内容数据 | **引擎**（CLI 只读命令 + `--json`） |
| 更新 / git 操作 / 里程碑写操作 | **引擎**（CLI 写命令） |
| 引擎发现与拉起、数据渲染、Agent 通道、系统集成（自启 / 托盘 / 菜单栏） | **客户端** |

唯一耦合面 = 引擎 `--json` 键名与 MCP 工具输出。客户端零业务数据写入：客户端自己写盘的只有配置与自启条目。
