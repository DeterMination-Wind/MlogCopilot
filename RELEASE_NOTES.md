> [!NOTE]
> 需要 **Mindustry v159+**（桌面 / Android）；服务器不需要安装。
> Requires **Mindustry v159+** (desktop / Android). Servers do not need it.

## 中文

### 新特性与改进（v0.3.0）

- **完整 Agent 工作台架构升级（多轮会话、草稿编辑、实时纠偏与沙盒仿真）**：
  - **多轮会话与并列「会话」按钮**：工作台顶部新增与「生成 / 改写 / 分析」并列的 **会话** 按钮，支持按处理器新建、切换、删除独立会话与历史检查点
  - **工具化草稿编辑与局部检索**：新增 `get_draft` / `set_draft` / `edit_draft` / `validate_draft` / `search_code` 工具，支持增量局部修改、应用时显示 `+/-N` 行数统计，以及运行中通过 **纠偏（Steer）** 输入框实时追加指令
  - **离线 Mlog 沙盒仿真与处理器检查**：新增 `simulate_mlog`（基于 `LExecutor` 的 500 步 / 80ms 离线沙盒，支持 `mockVars` 与 `printbuffer` 输出检查）及 `inspect_processor(id?)`，无需写回即可验证逻辑行为
  - **交互体验升级**：新增真实 Token / Prompt Cache 命中统计条、可折叠思考（Thinking）预览、可折叠工具调用小卡片、自动压缩横幅与一键重试（Retry）
- **原生支持 OpenCode Go 端点**：
  - 预设列表新增 **OpenCode Go**（默认端点 `https://opencode.ai/zen/go/v1/chat/completions`，默认模型 `deepseek-flash`），访问 `opencode.ai` 域名时自动注入稳定会话级 `x-opencode-session`、`x-opencode-request`、`x-opencode-client`、`x-opencode-project` 与规范 `User-Agent` 请求头
- **KV-Cache 友好的自动上下文压缩与溢出恢复**：
  - 修复多轮工具调用超过 16 万字符直接报 `Tool context exceeds 160000 characters` 中断的问题
  - 正常增长严格 Append-Only 保护 KV/Prompt Cache，按 `/models` 探测或内置模型表（覆盖 128K ~ 1M）动态触发压缩，并在服务端 `context_length_exceeded` 时自动两阶段折叠并重试
  - 新增 429/5xx 指数退避重试、连续重复工具调用（Doom-loop）熔断与工具修复循环防抖
- **最大输出 Token 自动模式、`/models` 自动探测与 1M 上限**：
  - 默认改为「自动」模式（不传 `max_tokens`/`max_output_tokens`，由服务端按模型原生上限输出），手动上限提升至 **1,048,576 (1M)** 并提供 `自动 / 16K / 64K / 128K / 1M` 快捷按钮；探测结果按 `endpoint|model` 隔离持久化
- **校验与稳定性修复**：
  - 修复原版/LogicSugar 检查流程中的编译前校验与草稿保留问题；精简系统提示词中约 2.3K Token 的重复内置手册注入

## English

### New Features & Improvements (v0.3.0)

- **Full Agent Workbench Architecture (Multi-Turn Sessions, Draft Tools, Mid-Run Steering & Offline Sandbox)**:
  - **Multi-turn sessions & top-bar Session button**: Added a dedicated **Session** button alongside **Generate / Rewrite / Analyze** to create, switch, and delete per-processor sessions with checkpoints
  - **Structured draft editing & code search**: Added `get_draft`, `set_draft`, `edit_draft`, `validate_draft`, and `search_code` tools for incremental edits, `+/-N` line-diff stats on apply, and a live **Steer** input bar to redirect an active run
  - **Offline Mlog sandbox & processor inspection**: Added `simulate_mlog` (capped 500-step / 80ms offline `LExecutor` sandbox with `mockVars` and `printbuffer` capture) and `inspect_processor(id?)` to verify logic before writing back
  - **Workbench UX upgrades**: Real token & prompt-cache usage meter, collapsible Thinking preview, tap-to-expand tool-call cards, compaction status banner, and one-tap Retry
- **Native OpenCode Go Support**:
  - Added the **OpenCode Go** provider preset (`https://opencode.ai/zen/go/v1/chat/completions`, default model `deepseek-flash`) with automatic per-session `x-opencode-session`, `x-opencode-request`, `x-opencode-client`, `x-opencode-project`, and `User-Agent` headers scoped strictly to `opencode.ai`
- **KV-Cache-Friendly Context Compaction & Overflow Recovery**:
  - Eliminated the 160K-character crash; keeps normal growth append-only to preserve KV/prompt cache hit rates, meters against real `/models` or built-in context windows (128K–1M), and performs two-stage overflow folding on provider `context_length_exceeded` errors
  - Added 429/5xx exponential backoff retry, doom-loop circuit breaking, and anti-oscillation tool-enabled repair loops
- **Auto Max Output Tokens, `/models` Probing & 1M Manual Cap**:
  - Defaults to Auto (omits `max_tokens`/`max_output_tokens` so providers use the model's native maximum), raises manual cap to **1,048,576 (1M)** with `Auto / 16K / 64K / 128K / 1M` quick presets, and scopes probed limits by `endpoint|model`
- **Validation & Reliability Fixes**:
  - Improved LogicSugar compile-before-validate flow and draft preservation during checks; trimmed ~2.3K tokens of duplicated reference payload from system instructions
