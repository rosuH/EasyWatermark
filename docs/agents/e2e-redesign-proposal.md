# e2e 链路改造方案（调研报告）

2026-12-11 · 状态：提案，未实施，待 owner 决定

**结论：** 现有链路的问题不在设备驱动工具，而在它只产出"证据"不产出"判定"——Agent Device 回放按设计只能停在 `review_required`，所以必须有人点 Confirm。改造方向是让每条链路以机器可检查的断言收尾，把约 3.7 万行自研 harness 换成"进程内测试 + 少量确定性设备流 + 一条命令出结论"，取消人工 Confirm。

---

## 1. 现状诊断

数字来自对仓库的盘点，关键项我已复核。

### 1.1 规模

| 部分 | 规模 |
|---|---|
| `scripts/` 下 testmap / e2e 脚本（Python、JS、Swift） | 约 2.6 万行（复核：25,693 行，不含测试） |
| 其中 `generate_testmap.py`（生成 `map.html`） | 7,595 行 |
| 其中 `testmap_run.py`（唯一 runner） | 6,720 行 |
| `tests/testmap/`（React 控制台、第二个 AI runner） | 约 6,100 行 |
| harness 自测 `test_*.py` | 约 4,900 行 |
| `map.yaml` + `copy.yaml` + `agent-device-cases.json` | 1,241 + 654 + 735 行 |
| 回放脚本 `.ad` / `.json` | 64 个文件，约 3,000 行 |

引入它的 PR #440 一次改了 189 个文件、+54,844 行。

### 1.2 为什么必须人工确认

- Agent Device 回放结束状态是 `executed_review_required`，任务状态是 `review_required`。任务自己永远到不了"产品通过"。README 原话："`review_required` means replay finished and still needs review; it is not product acceptance."
- 回放脚本只有操作步骤，没有对结果的断言。所以"是否符合预期"只能靠人看截图，再手填 `verify.md`，再逐条 edge 点 Confirm。
- Confirm 的 token 写在页面 `<meta>` 里，任何能加载页面的脚本都拿得到。它靠文字规则约束，不是技术隔离。

### 1.3 这道闸门实际没有在运转

- `docs/testmap/runs/confirmations.json` 里历史上只有 2 次确认，都在 2026-08-21/22，早于切换到 Agent Device（已复核）。
- 最新一份 verify 报告（2026-11-17）写着 "Pending owner click"，15 行任务全部 `human_confirm=False`。
- 最近 3 次手动运行（2026-11-16）全部 `blocked`。21 条运行记录里只有 2 条 `passed`。

### 1.4 其他复杂度来源

- 两套 AI runner 并存：Grok 规划 + Jev 选控件的 hybrid，以及 ADR-0039 的 `e2e` / `@e2e-dev/mobile` journey。前者依赖本机 Magpie 端点（`127.0.0.1:3425`）和一个外部 API key。
- iOS hybrid 选图要求每次新建专用模拟器、空相册、全量 PhotoKit 授权，文档写明"没有仓库内的 provisioning CLI"。
- iOS 手势脚本绑定 402×874 视口。
- 正式运行固定跑 3 次，必须显式给出设备序列号。
- 废弃的 Artemis 仍留着 `testmap_artemis.py`（590 行）和 `artemis-cases.json`。
- `agent-device` 钉在 0.21.2；上游发布页最新至少是 0.21.48（2026-12-09），落后 40 多个补丁版本。

### 1.5 已经很好的部分（要保留）

- 进程内测试很厚：`shared/desktopTest` 291 个 `@Test`，`iosTest` 221 个，`commonTest` 270 个，`app/src/test` 133 个。
- PR CI 已经跑 `:shared:desktopTest`、`:app:testDebugUnitTest`、`:shared:iosSimulatorArm64Test`。
- `commonMain` 里有 139 处 `testTag`，Android 侧已接 `testTagsAsResourceId`，iOS 侧 `PickerFlowUITests`（25 个测试）已经在用这些标识做真断言。
- `map.yaml` 的"改动 → 受影响路径"选择逻辑（`e2e_select.py`，556 行）和 `TestMapGuardTest` 是确定性的，成本低。

---

## 2. 外部调研结论

### 2.1 设备驱动工具

| 工具 | 最新状态 | 回放时不需要 LLM | Android / iOS / 桌面 JVM | 判断 |
|---|---|---|---|---|
| [agent-device](https://github.com/callstack/agent-device) | 至少 0.21.48（12-09），几乎每天发版 | 是（`.ad`，可导出 Maestro YAML） | 是 / 是 / 否 | 工具不过时，过时的是外面那层 |
| [Maestro](https://github.com/mobile-dev-inc/Maestro/releases) | CLI 2.13.0（11-27），2–4 周一版 | 是（YAML，自带断言） | 是 / 仅模拟器 / 否 | 确定性回放最成熟 |
| [mobile-mcp](https://github.com/mobile-next/mobile-mcp) | 活跃 | 否 | 是 / 是 / 否 | 只适合探索 |
| [Argent](https://github.com/software-mansion/argent) | 0.38.0 | 是（录制回放） | 是 / 是 / 否 | 仓库里已用于商店截图，与 e2e 无关 |
| [Android CLI + Journeys](https://developer.android.com/tools/agents/android-cli/journeys) | 官方 | 否，每次由 agent 解释 | 仅 Android | 只适合探索 |
| [Xcode 27 MCP](https://developer.apple.com/documentation/xcode-release-notes/xcode-27-release-notes.md) | 官方 | 否 | 仅 iOS | 只适合探索 |

要点：

- Maestro 自带 [MCP server](https://docs.maestro.dev/get-started/maestro-mcp)，Claude Code / Codex 可以直接写、跑、调试 flow。
- Maestro 官方有[系统相册选图配方](https://docs.maestro.dev/examples/recipes/choose-images-from-the-gallery)：用 `addMedia` 预置图片，再按固定 ID 点选（Android Photo Picker 和 iOS PHPicker 都覆盖）。它依赖系统控件 ID，换系统大版本可能要改。
- Maestro 的 AI 命令（`assertWithAI` 等）必须走 Maestro Cloud，截图会离开本机。本方案不使用它们。
- 没有任何工具覆盖桌面 JVM 窗口。桌面只能靠 Compose 桌面测试。

### 2.2 Compose Multiplatform 自带测试栈

- CMP 1.11.1 起非 Android 目标支持 [v2 测试 API](https://kotlinlang.org/docs/multiplatform/whats-new-compose-111.html)，旧的 `runComposeUiTest` 被标记弃用；v2 默认用 `StandardTestDispatcher`。仓库在 1.12.0，可以迁。API 仍标 Experimental。
- [Roborazzi](https://github.com/takahirom/roborazzi) 支持 CMP 桌面和 iOS 的截图比对（`verifyRoborazziDesktop`）。iOS 仍标 experimental。
- `testTag` 会[映射为 iOS 的 `accessibilityIdentifier`](https://kotlinlang.org/docs/multiplatform/compose-ios-accessibility.html)，XCTest 可见。
- [UI Automator 2.4](https://developer.android.com/jetpack/androidx/releases/test-uiautomator)（2026-07 稳定）有新 DSL 和内置等待，适合驱动跨进程的 Photo Picker。

### 2.3 无人值守验证的做法

- VLM 当裁判不够可靠。[MobileJudgeBench](https://arxiv.org/html/2608.11434v1) 里最好的裁判准确率约 91%，各模型共同的弱点是"界面看起来对就判通过"。结论：VLM 只能做参考意见，不能做闸门。
- 证据应先查真实状态（文件、语义树），再看像素。出处：[VAGEN](https://arxiv.org/abs/2602.00575)。
- Claude Code [最佳实践](https://code.claude.com/docs/en/best-practices)："Give Claude something it can run that comes back pass or fail"；必须每次发生的事做成 hook，而不是靠人点。
- 没有找到推荐"每次固定跑 3 次"的来源。通行做法是失败后重试一次，重试才过的记为 flaky 并跟踪。

---

## 3. 目标方案

### 3.1 原则

1. **判定由断言给出。** 每条链路必须以机器可检查的结果收尾，否则不算覆盖。
2. **能在进程内测的不上设备。** 设备流只留给跨进程的环节。
3. **回放时不用 LLM。** agent 只负责写 flow 和修 flow。
4. **一条命令，一个结论。** 输出 `PASS` / `FAIL` / `UNCOVERED`，不存在"待人工确认"状态。
5. **如实说明没覆盖什么。** 未覆盖项写进报告，不伪装成通过。

### 3.2 三层结构

**第 1 层：进程内（已有，进 PR CI）**

- 继续用 `desktopTest` / `iosTest` / `commonTest`，迁到 v2 测试 API。
- 现在的 L1 witness PNG 是"给人看的最终状态图"。改成 Roborazzi 桌面比对，带容差。是否进 PR CI 受 ADR-0010 约束，见第 6 节。
- 编辑器内部的 edge（面板切换、样式、布局、模板）全部归这一层，注入假的选图结果（`MediaRef`）即可。

**第 2 层：设备冒烟（新，本地一条命令）**

- 只覆盖跨进程的核心旅程，预计 6–8 条：冷启动、系统选图进编辑器、导出保存、分享进入（share-in）、导出失败恢复、iOS 相册读取授权。
- 每个平台一份确定性 flow，以断言收尾。
- 导出类旅程追加一个宿主侧文件检查：导出文件存在、可解码、尺寸与原图一致、无 EXIF、水印区域像素与原图不同。这部分逻辑现有的 `testmap_pick_export_evidence.py` 已经有，可以精简后复用。
- 每次运行前重置应用数据、预置固定图片、关闭动画。
- 跑 1 次；失败自动重试 1 次；重试才过的记 flaky，不算失败但写进报告。

**第 3 层：针对本次改动的探索（不做闸门）**

- agent 用 `agent-device`（升级到最新）或 `mobile-mcp` 实际操作改动涉及的界面，把截图附进报告。
- 只在视觉设计类改动时，报告里附一组前后对比图供你事后看。不阻塞，不需要点击。

### 3.3 第 2 层用什么工具

推荐 **Maestro**，理由：

- YAML 自带 `assertVisible` 等断言，flow 本身就能给出通过或失败。
- 一个 CLI 同时跑 Android 和 iOS 模拟器，有官方的系统选图配方和 `addMedia`。
- 有 MCP，agent 写和修 flow 的成本低。
- `agent-device` 能导出 Maestro YAML，现有 64 个回放脚本可以作为迁移起点。

风险：Maestro 在 Compose Multiplatform iOS 上的可用性**没有验证**。历史上有两个相关 issue（[#1549](https://github.com/mobile-dev-inc/maestro/issues/1549)、[#1746](https://github.com/mobile-dev-inc/maestro/issues/1746)），都针对 CMP 1.6–1.7，已关闭。本仓库的 XCUITest 已经能按标识找到 CMP 控件，Maestro 的 iOS 驱动也基于 XCTest，所以大概率可行，但需要先做验证。

备选（验证不通过时）：iOS 沿用并扩充现有 `PickerFlowUITests`，Android 用 UI Automator 2.4 写对应的仪器测试。代价是两套语言各写一遍，好处是零新增工具。

### 3.4 新的使用方式

```bash
scripts/verify.sh            # 按当前 diff 选择并运行，输出结论
scripts/verify.sh --all      # 发版前全量
```

- 步骤：按 diff 选路径 → 跑进程内测试 → 跑选中的设备流 → 写 `build/verify/<sha>.json` 和一页摘要。
- 设备自动选取已启动的模拟器；没有就启动一个固定配置的，结束后关掉自己启动的。
- 退出码即结论。agent 的合入建议以这个文件为准。

### 3.5 删除和保留

| 处理 | 内容 |
|---|---|
| 删除 | 控制台（`testmap_console.py`、`tests/testmap/web/`、视频流 `testmap_h264.py` / `testmap_stream.py`）；Confirm 机制和 `confirmations.json`；手填的 `verify.md` 模板；hybrid AI 控制器和 pilot 脚本；ADR-0039 的 journey runner；Artemis 全部残留；`map.html` 生成；固定 3 次重复；`testmap_run.py` / `testmap_setup.py` / `testmap_devices.py` 的绝大部分 |
| 保留并精简 | `map.yaml`（去掉 `#agent` / L 层级的展示用字段）、`e2e_select.py`、`TestMapGuardTest`、`coverage.md` 生成、导出文件检查逻辑 |
| 新增 | `e2e/flows/`（Maestro YAML）、`scripts/verify.sh`、导出检查脚本、Roborazzi 依赖 |

预计自研 harness 从约 3.7 万行降到 2 千行以内。根目录 `package.json` 里的 `ai` 和 `@ai-sdk/*` 依赖可以移除。

### 3.6 需要同步改的规则和文档

- `AGENTS.md`：**Verify** 一条和 **Human Confirm** 一条。
- `docs/CONTEXT.md` 的 Verification 一节。
- `eval/README.md`、`skills/e2e-testmap/SKILL.md`、`docs/agents/e2e-walk.md`、`docs/testmap/README.md`。
- 新 ADR-0048（Proposed；master 上已用到 0047），取代 ADR-0037 / 0038 / 0039 和历史 0032 的 testmap 契约。

---

## 4. 实施步骤

| 阶段 | 内容 | 完成标准 |
|---|---|---|
| P0 验证 | Maestro 在 Android 和 iOS 模拟器上跑通"选图 → 编辑 → 导出"，含系统选图；Roborazzi 桌面出一张比对图 | 两个平台各连续 5 次通过；否则改走备选方案 |
| P1 最小闸门 | `scripts/verify.sh`、3 条核心旅程、导出文件检查；与旧链路并行 | 对一次真实改动能给出结论；故意引入一个回归能被拦下 |
| P2 补齐 | 其余跨进程旅程；编辑器内部 edge 确认都有进程内测试；迁 v2 测试 API | `coverage.md` 里每条 core / normal edge 都有带断言的用例或明确标 UNCOVERED |
| P3 清理 | 删除旧 harness，更新文档、技能和 ADR | 旧脚本和控制台不再存在；`AGENTS.md` 规则已改 |
| P4 可选 | 夜间在 GitHub Actions 的 Android 模拟器上跑设备冒烟 | 不作为 PR 必需检查 |

P0 和 P1 不动现有文件，可随时放弃。P3 的删除不可逆（靠 Git 历史恢复），需要你单独确认。

---

## 4a. P0 验证结果（2026-12-11）

两项都通过，设备层按推荐方案走 Maestro，不需要启用备选。

### Maestro：选图 → 编辑 → 导出

| 平台 | 连续 5 次 | 导出文件检查 | 每次耗时 |
|---|---|---|---|
| Android（`EWM_API35` 模拟器，3.0.4 调试包） | 5/5 | 5/5 | 31–37 秒 |
| iOS（新建 iPhone 17 Pro，iOS 27.0，3.1.0 构建） | 5/5 | 5/5 | 44–47 秒 |

- 没有重试，没有坐标点击。Maestro 自身日志里最后 10 次会话全部步骤完成、零失败。
- iOS 上 Compose 控件可按标识和文字定位：`testTag` 显示为 `resource-id`，选中状态也能断言。
- 文件：`e2e/flows/`、`e2e/run-maestro.sh`、`e2e/check_export.py`。复现：`e2e/run-maestro.sh android <serial> 5`、`e2e/run-maestro.sh ios <udid> 5`。

已知弱点：

- Android 选图前有固定 6 秒等待（系统选图器索引新图有延迟）。P1 要换成条件等待，或在启动应用前预置图片。
- 两端都依赖系统选图器的内部控件 ID。
- 选图按"最新一张"选，区分不了预置图和上一次导出的同一张图。靠每次清状态规避。
- Maestro 默认授予权限，首次相册授权弹窗没有被测到。
- 导出检查证明了：有新图、可解码、1200×900、不是原图拷贝。没有证明水印画进了像素。
- 两端用的是不同版本的旧构建，编辑步骤各写了一份；用当前代码构建后要重新对标识。
- 不要在系统选图器停留在屏幕上时新开 Maestro 会话，iOS 驱动会在约 2 分钟后超时。
- Android 文本框里 `eraseText` 从光标处删除，会把文字弄乱；改文字的步骤要另想办法。

### Roborazzi：桌面截图比对

- Roborazzi 1.81.0 在 AGP 9.3.1、CMP 1.12.0、Kotlin 2.4.10 上一次配置成功，configuration cache 和 isolated projects 都开着。主工作区未提交的改动把 Kotlin 升到了 2.4.20，那个组合没有验证。
- 未改动时比对通过（0 / 48,000 像素差异）；故意把按钮文字改一个字符后比对失败，并生成了"基准 | 差异 | 实际"对比图；还原后通过；强制重跑两次都是 0 差异。
- 首次构建加录制 58 秒，热比对 1–3 秒。完整 `:shared:desktopTest` 仍然通过。
- 改动在 worktree `.claude/worktrees/agent-a719423e8c88b4649`，未提交：版本目录 +7 行、根构建 +2 行、`shared/build.gradle.kts` +8 行、一个测试、一张 3.9 KB 的基准图。

注意：

- 只验证了本机 macOS。Ubuntu CI 用软件渲染，文字抗锯齿会不同，需要单独的基准图或容差。本机建议用默认的严格比对（0 像素差异）。
- 用到 Roborazzi 的测试只能放在 `desktopTest`，不能放 `uiTest`，因为 `uiTest` 同时编进 iOS 测试。
- 基准图是任务输入，不加 `--rerun` 时重复比对会直接命中缓存而不重新执行。

## 4b. P1 结果（2026-12-12）

P1 的两条完成标准都达到了。所有文件在基于 master（3.2.1）的 worktree `.claude/worktrees/agent-a719423e8c88b4649`，未提交。

- **入口**：`scripts/verify.sh [--all] [--platform android,ios] [--skip-device] [--skip-build] [--base REF] [--reuse-device]`。退出码 0 / 1 / 2 对应 `PASS` / `FAIL` / `UNCOVERED`。报告写到 `build/verify/<sha>[-dirty].json` 和同名 `.md`。
- **规模**：`e2e/` 加 `scripts/verify.sh` 共约 1,080 行（含 214 行桩测试）。
- **旅程**：`cold-launch`、`pick-to-editor`、`pick-edit-export`，登记在 `e2e/journeys.json`。两端共用编辑步骤，只有系统选图器分平台。每条在两端各连续 3 次通过，无重试。
- **导出检查**：新文件、可解码、尺寸一致、12 个色块内 1%–60% 像素变化且至少 8 块被标记、变化像素变暗（证明"黑色"设置进了文件）、原图的 EXIF/GPS 全部消失。实测 Android 5.35%、iOS 3.69%，无水印时 0.00%。
- **真实改动的结论**：当前工作区 diff 跑 `scripts/verify.sh`，13 项检查全过，`PASS`，约 5 分钟。`--all` 为 `UNCOVERED`：10 条 edge 没有任何带断言的用例，逐条列出。
- **回归验收**：把 `CommonWatermarkPipeline.kt` 的水印 alpha 改成 0，应用仍显示导出成功，闸门给出 `FAIL`（退出码 1），像素检查的原因是"changed 0.00% … no watermark"。还原后恢复。这次运行的日志被后续运行覆盖，没有留存；事后单独用无水印重编码图复核过检查脚本，确实判失败。
- **设备**：闸门只用自己的 `EWM_API35`（端口 5584，只读）和 `EWM-Verify` 模拟器，结束后关闭；用别的已启动设备需要显式 `--reuse-device`。

还弱的地方：

- 报告和日志按 `<sha>[-dirty]` 命名，同一提交上的多次运行互相覆盖。
- Gradle 测试任务命中缓存时只花 0.5 秒，没有重新执行。输入没变时这是对的，但报告里看不出"是否真的跑了"。
- flow 依赖英文界面文字和系统选图器的内部控件 ID。
- 没跑过的路径：重试后通过（flaky）、Ctrl-C 清理、新建模拟器（只有桩测试）、Android 选图器重开循环。
- 桌面端没有设备旅程；首次相册授权弹窗仍未覆盖。
- Roborazzi 目前只有一张基准图。

## 4c. P2–P4 结果（2026-12-12）

4b 列出的弱点里，报告互相覆盖、看不出是否真的执行、首次相册授权未覆盖、金图只有一张，都已解决。决定记录在 ADR-0048（2026-12-26 由 owner 签字，Accepted）。

- **覆盖**：`map.yaml` 的 30 条 edge 全部有带断言的用例，`scripts/verify.sh --all --tier release` 结论 `PASS`，未覆盖 0 项。
  - 审计发现原有 127 条用例引用里 32 条并不断言对应 edge（14 条恒真或只是冒烟，18 条指向别的 edge），已删除并换成真实测试。
  - 设备层共 17 条登记项：14 条 Maestro 旅程、1 条升级回归、Android 仪器测试和 iOS XCUITest 各 1 条（预览双指手势，Maestro 做不了捏合和旋转）。
  - 进程内金图 8 张（Roborazzi，桌面渲染）。
- **分层**：L1 进程内测试和金图；L2 设备旅程加导出文件检查；L3 从 3.2.0 覆盖安装到当前版本，检查颜色、模板、导出格式保留且能导出；L4 性能绊线。
- **按影响范围选择**：默认档 `change` 按 diff 选检查；`quick` 只跑 L1；`release` 全跑。
- **性能**：7 个指标（JVM 管线耗时、APK 体积、dex 方法数、两端冷启动、两端导出耗时），基线在 `e2e/perf/baseline.json`。阈值是基线上浮 `max(25%, 3×波动)`。三次全量运行波动都在 4% 以内。冷启动加 800 ms 延迟时判 `FAIL`（1455 ms 对阈值 866 ms）。
- **自动触发**：`AGENTS.md` 要求 agent 改产品代码后自己跑闸门；`.claude/settings.json` 的 Stop 钩子在未验证时拦住收尾；`scripts/hooks/pre-push` 可选启用；`.github/workflows/verify-nightly.yml` 每晚跑 release 档。
- **旧 harness 已删除**：约 5.4 万行，包括控制台、Agent Device 脚本和适配器、`eval/`、技能 `e2e-testmap`、根目录 `package.json`，以及产品代码里只服务旧脚本的导出控制钩子（release 构建里本来就是空操作）。
- **耗时**：`release` 档全量 29–45 分钟（最终验收 29 分钟，38 项检查加 4 项准备全过，无重试）；`change` 档取决于 diff，P1 时一次编辑器改动约 5 分钟。
- **回归证明**：把管线里的水印 alpha 改成 0，闸门判 `FAIL`：四个 Gradle 测试任务失败，两端所有带导出的旅程（12 条）和升级回归失败，不涉及导出的旅程照常通过。已还原。

**评审后的修正（同日）**：PR 评审指出两处覆盖判定过宽，已修正。

- 引用的测试必须在结果文件里"成功且未跳过"才算覆盖；被 `@Ignore` 的测试现在会让对应 edge 报 `UNCOVERED`。
- 平台壳（`app`、`iosApp`、`desktopApp`）只由本平台的检查覆盖。新增桌面检查：跑 `:desktopApp:test` 和无界面导出，再用同一个导出检查脚本验文件。
- 修正后 `--all --tier release` 一度是 `UNCOVERED`：桌面壳有 6 条 edge 没有真实断言（选图、追加选图、图标选择、系统分享、字体选择导出、预览手势）。
- 这 6 条随后由 `DesktopWindowShellTest`（`:desktopApp:test`）补上：无界面驱动真实的窗口组合，只替换原生对话框和"在文件夹中显示"这几个系统边界（`DesktopWindowEdges`，默认实现是原代码）。每条测试做过破坏性证明。之后全量结论回到 `PASS`，未覆盖 0 项。
- 桌面仍未测到的：真实的 AWT 文件对话框、Finder 调用、窗口边框、File 菜单和快捷键、macOS 关于处理、导出文件夹选择器。真实窗口只做过一次人工冒烟（自动打开图片后编辑器和水印正常）；File 菜单和导出面板因当时屏幕锁定没有看到。
- 已修：桌面端改配置后只写存储就重绘，重绘读的却是稍后才同步的 Session 配置，可能画出旧配置且不再重绘（Tile › Single、选字体都能在测试里稳定复现；真实窗口慢速单次操作 45 次未出现）。现在先用 `applyConfigIf` 发布已提交的配置再重绘，与 Android、iOS 一致；测试里的绕过已删除，并断言了两处预览。

还弱的地方：

- 夜间工作流还没有在 GitHub 上跑过，要推送后才能验证。
- `export-perf@ios` 在一次全量运行里首次失败、重试通过（Maestro 报 iOS driver 未就绪），紧跟在 XCUITest 之后。可能是 `xcodebuild test` 干扰了 Maestro 的 driver，未确认；最终验收那次没有复现。
- 分支合并前，默认档拿整个分支和 `origin/master` 比，所以每次都选中全部检查；按 diff 缩小范围的效果要合并后才看得到，目前只有桩测试和 P1 的一次实测。
- 性能数字来自模拟器，只能抓大幅退化；性能结论仍需真机证据。
- flow 依赖英文界面。准备脚本会检查设备语言，不会强制切换。
- 桌面端没有设备旅程，只有进程内测试和金图。
- `font-select-export` 证明字体被选中且导出带水印，不能从像素证明字体进了导出文件。
- 分享旅程停在系统分享面板；Android 分享进入只覆盖单图。
- Ctrl-C 清理路径没有真实演练过。

## 5. 取消人工确认后失去什么

- **审美和设计意图。** 断言能证明"按钮在、文件导出了、水印画上了"，证明不了"好看、符合设计"。视觉设计类改动建议你事后看一眼对比图。
- **断言没写到的行为。** 覆盖范围等于断言范围。报告会列出未覆盖项。
- **真机差异。** Maestro 不支持 iOS 真机，闸门只在模拟器上跑。真机问题仍靠你的 iPhone 手动跑。
- **系统控件变更。** 系统选图的控件 ID 随系统大版本变化时，对应 flow 会失败，需要 agent 修。

---

## 6. 未解决和需要你决定的事项

需要你决定：

1. **是否完全取消 Confirm。** 建议完全取消，视觉改动只附图不阻塞。
2. **设备层用 Maestro 还是原生测试。** 建议先做 P0 验证再定。
3. **`map.yaml` 的去留。** 建议保留并精简；另一种选择是彻底换成一个几十行的旅程清单。
4. **Roborazzi 比对是否进 PR CI。** ADR-0010 规定严格金图不进 PR CI，带容差的跨平台比对是否算例外需要你定。
5. **是否要 P4 夜间 CI。**

调研中没有核实的点：

- Maestro 在 CMP 1.12 iOS 上的实际表现（P0 解决）。
- `agent-device` 是否已发布 0.22.0：一路调研说 12-10 已发，我看到的发布页缓存最新是 0.21.48。
- 截图比对的容差取值，没有找到一手来源，需要在本机实测。
- GitHub Actions 上模拟器的运行时长和稳定性。
- Maestro CLI 自身是否上报使用统计及如何关闭。这只涉及开发工具，不影响应用本身的离线承诺，但采用前应确认。
- Robolectric 对 API 36 的支持、ATD 镜像对 API 36/37 的支持。
