> [!NOTE]
> 需要 **Mindustry v159+**（桌面 / Android）；服务器不需要安装。
> Requires **Mindustry v159+** (desktop / Android). Servers do not need it.

## 中文

### DeepSeek 与主流推理 API 厂商协议兼容热修复（v0.3.4）

- **修复 DeepSeek 思考模式 `HTTP 400: reasoning_text / reasoning_content must be passed back`**：
  - Chat Completions 统一捕获 `reasoning_content`、`reasoning` 与 `reasoning_text` 流式/非流式别名；Responses API 完整捕获 `response.reasoning_text.delta` / `.done` 并在缺失 `output_item.done` 时自动合成标准 `reasoning` 条目
  - 将思考链透传升级为全轮次（覆盖工具调用轮、纯文本多轮、引导/修复轮与跨协议切换），DeepSeek/Kimi/GLM 工具轮空思考自动补发 `reasoning_content: ""`，Responses API 关闭思考自动发送 `reasoning: {"effort":"none"}`
  - 若因上下文压缩等原因仍触发思考链回传 400 错误，`AgentRunner` 自动降级为非思考模式重试一次，防止会话永久卡死
- **同步支持主流 OpenAI 兼容推理 API 厂商特殊协议**：
  - **Google Gemini / Vertex AI**：完整捕获并原样回传 `tool_calls[].extra_content`（含 `google.thought_signature` / `vertex.thought_signature`）
  - **OpenRouter & MiniMax M2/M2.5**：按序聚合流式 `reasoning_details` 数组（含加密块与签名）并无改序原样回传；MiniMax 思考模式自动附带 `reasoning_split: true`
  - **OpenAI o1/o3/o4/GPT-5 & Moonshot Kimi K2.5/K3**：OpenAI 推理系列自动改用 `max_completion_tokens` 并省略非法 `temperature`；Kimi K2.5/K3 与 `deepseek-reasoner` 自动省略自定义 `temperature`
  - **智谱 GLM / Z.AI & 阿里云百炼 Qwen**：智谱端点思考模式自动附带 `clear_thinking: false`；阿里云百炼自动映射 `enable_thinking`

### Android 启动崩溃热修复、自动缓存恢复与全面稳定性加固（v0.3.3）

- **修复 Android 端 `AbstractMethodError` 启动崩溃与 `minSdk 14` 全量兼容**：
  - 显式实现 `arc.ApplicationListener` 全部 8 个回调方法，移除 `src/main/java` 中残留的 Java 8+ API（`Comparator.comparing*`、`Double.isFinite`、`default` 接口方法），并为 `d8` 补齐 `--classpath` 脱糖依赖
  - 新增静态扫描单元测试防止后续引入 Android API 24+ 符号；`SugarBridge` 优先从 `Vars.mods.mainLoader()` 加载以兼容 Android `DexClassLoader`
- **新增全程自动缓存与崩溃恢复横幅**：
  - Agent 每轮修改草稿、手动编辑（1.5s 异步防抖）、切换标签页、关闭工作台、切后台（有界 150ms flush）或切图前均自动原子落盘；支持 `codeHash` 防撕裂校验、损坏 meta 降级、密钥脱敏、惰性列表元数据加载与 Windows 保留文件名/路径穿越防护
  - 重启游戏打开工作台后顶部自动展示恢复横幅，一键恢复崩溃前的代码与提示词
- **纯 CPU 仿真沙盒、并发与协议加固**：
  - `MlogSimulator` 改为纯 CPU 沙盒（主线程编组组装、5 秒超时与允许指令白名单），屏蔽世界/单位/建筑副作用并报告 `skippedOps`；禁用 LLM 自行提权 `world` 标志
  - `AgentRunner` 修复取消竞态（`AtomicReference` + 线程封闭）、线性化 DSML 扫描防止 ReDoS 并忽略代码块内误触发；`SseHttpClient` 限制断连线程池并增强密钥脱敏与 HTTP-date `Retry-After`；`OpenAIJson` 移除非工具模式下的隐式 `response_format: json_object`；`ModelLimits` 修正 `glm-4.6` 与 `o1/o3/o4` 锚定匹配；`ProcessorApplier` 增加联机 PvP 队伍权限校验；`AskUserBridge` 增加 1.5s 读超时与常量时间 Token 校验
- **移动端与弹窗 UI 优化**：
  - 窄屏手机（`< 430px`）自动切换双行操作栏避免按钮挤压；修复 `SettingsDialog` 防重入叠窗、草稿管理弹窗 `@copy` 字面量与 `Save` 按钮图标重叠问题

### 关键崩溃修复与持久化增强（v0.3.2）

- **修复点击「应用 / 诊断」必现的 15 秒主线程自死锁（Windows 崩溃 / Android ANR）**：
  - 修复 `CopilotDialog.check()` 在主线程调用 `MlogValidator.validateInGame()` 导致 `Core.app.post` + `FutureTask.get(15s)` 自死锁的严重问题；主线程改为直接同步校验，并在 `MlogValidator` 中增加主线程检测保护
  - 复用校验阶段已编译的 LogicSugar 结果，避免应用时在主线程重复触发两次 `SugarCompiler.compile()`
- **新增草稿保存、崩溃自动恢复与配置即时落盘**：
  - 所有设置保存与切后台（`ApplicationListener.pause()`）立即调用 `Core.settings.forceSave()`，修复 Android 崩溃后 API Key、勾选状态与 Agent 偏好回滚为默认值的问题
  - 新增 Android API 14 安全的原子存储 `DraftStore`（`mlogcopilot/saved/` 与 `mlogcopilot/recovery/`）：任务完成/报错/取消、切后台或切图断线前自动保存恢复快照
  - 工具栏新增 **保存 / 历史草稿** 入口（处理器不可写或校验失败时同样可用），支持本地保存 `.mlog` 草稿，并一键载入/复制自动崩溃恢复快照、当前会话检查点与已保存草稿
- **修复 AskUser 浮窗输入框无法点击与选项截断**：
  - 改用 `topmostVisibleDialog()` 逆序查找顶层可见弹窗，修复点击输入框或滚动选项时 `Core.scene.getDialog()` 返回 `null` 导致浮窗被移出并强制丢失焦点的问题（同步修复工作台 `Ctrl+Enter` 快捷键）
  - 选项按钮固定宽度并启用左对齐自动换行 + `pack()`，输入法弹出时禁止重建浮窗，自定义答案输入框支持回车直接提交
- **大脚本变更页防卡顿、复制清理与 Android API 14 兼容加固**：
  - 变更页与诊断页改为分块 `Label` 渲染（每块 32/24 行，超出 600 行折叠提示），`DiffUtil` 内存上限降至 1 MB 并复用缓存 Diff
  - 复制代码自动去除空行，系统提示词强化禁止空行与数字行号 `jump`
  - 修复 `Hashing`（`StandardCharsets`）与 `AskUserBridge`（`try(Socket)`）在低版本 Android API 14–18 下的兼容性，补齐会话代际防串扰、防双击确认、联机 `ApplyStatus.UNKNOWN` 保护与处理器失效判空

## English

### DeepSeek & Multi-Provider Reasoning API Compatibility Hotfix (v0.3.4)

- **Fixed DeepSeek Thinking Mode `HTTP 400: reasoning_text / reasoning_content must be passed back`**:
  - Captures all OpenAI-compatible reasoning aliases (`reasoning_content`, `reasoning`, `reasoning_text`) on Chat Completions and `response.reasoning_text.delta` / `.done` on Responses API (synthesizing valid `reasoning` items if `output_item.done` is omitted)
  - Preserves turn-level reasoning metadata across **all** assistant turns (tool turns, text-only multi-turn replies, steering/repair turns, and cross-protocol switches), pads empty `reasoning_content: ""` on DeepSeek/Kimi/GLM tool turns when thinking is enabled, and sends `reasoning: {"effort":"none"}` when disabling thinking on DeepSeek Responses API
  - Adds automatic single-retry non-thinking fallback in `AgentRunner` if a compacted or cross-provider history still triggers a strict reasoning pass-back HTTP 400
- **Expanded Reasoning & Tool-Calling Dialect Support Across Major Providers**:
  - **Google Gemini / Vertex AI (OpenAI-compatible)**: Captures and replays `tool_calls[].extra_content` (`thought_signature`) verbatim
  - **OpenRouter & MiniMax M2/M2.5**: Aggregates streamed `reasoning_details` arrays in order and replays them verbatim; enables `reasoning_split: true` on MiniMax endpoints when thinking is enabled
  - **OpenAI o1/o3/o4/GPT-5 & Moonshot Kimi K2.5/K3**: Uses `max_completion_tokens` for OpenAI o-series/GPT-5 on Chat Completions and omits unsupported custom `temperature` on OpenAI reasoning, Kimi K2.5/K3, and `deepseek-reasoner`
  - **Zhipu GLM / Z.AI & Alibaba DashScope (Qwen)**: Emits `clear_thinking: false` on Zhipu/Z.AI endpoints when thinking is enabled, and maps `enable_thinking` on DashScope endpoints

### Android Startup Crash Hotfix & Auto-Cache Recovery (v0.3.3)

- **Continuous Auto-Caching & Instant Reopen Recovery Banner**:
  - Automatically persists draft updates asynchronously in the background on every mid-run `DraftBuffer` update, manual draft edit (1.5s debounce), tab switch, dialog hide, app pause, and world reset
  - Reopening the workbench after a crash immediately displays a top recovery banner with timestamp and line count for one-tap code & prompt restoration

- **Fixed Android `AbstractMethodError: arc.ApplicationListener.update()` Crash**:
  - Explicitly implemented all 8 `arc.ApplicationListener` methods in `CopilotDialog` so Mindustry's `minSdk 14` desugared Android DEX never hits an unimplemented Java 8 `default` interface method on frame update

### Critical Crash Fixes & Persistence Improvements (v0.3.2)

- **Fixed Guaranteed 15s Main-Thread Self-Deadlock on Apply & Diagnostics (Windows Crash / Android ANR)**:
  - Fixed `CopilotDialog.check()` calling worker-only `MlogValidator.validateInGame()` on the Arc/GL main thread (`Core.app.post` + `FutureTask.get(15s)`), which caused Android ANRs after 5s and Windows `Timeout` crashes after 15s
  - Cached compiled LogicSugar output from validation so Apply no longer runs `SugarCompiler.compile()` twice synchronously
- **Added Draft Saving, Automatic Crash Recovery & Immediate Settings Flush**:
  - Added immediate `Core.settings.forceSave()` on settings save and app `pause()` so API keys, remember-key toggles, and agent preferences survive unexpected Android kills
  - Added Android API 14-safe atomic `DraftStore` (`mlogcopilot/saved/` and `mlogcopilot/recovery/`) with automatic recovery snapshots on run finish/error/cancel, app pause, and world reset
  - Added a **Save / Saved Drafts** toolbar action (always enabled when idle, even when the processor is unwritable or validation fails) to save local `.mlog` drafts and load/copy crash recovery snapshots, session checkpoints, and saved drafts
- **Fixed AskUser Input Focus Loss & Option Wrapping**:
  - Replaced `Core.scene.getDialog()` with `topmostVisibleDialog()` z-order lookup so tapping the custom answer `TextField` or scrolling options no longer reparents the HUD and strips focus (also fixed `Ctrl+Enter` in `Workbench`)
  - Wrapped option buttons cleanly with fixed content width + left alignment + `pack()`, guarded HUD rebuilds during active text input/IME, and added `Enter` submission
- **Chunked Diff Rendering, Clean Clipboard Copy & Android API 14 Hardening**:
  - Rendered Diff and Diagnostics in chunked `Label` blocks (32/24 lines per chunk, 600-line cap), lowered `DiffUtil` DP cap to ~1 MB, and reused cached diffs on Apply
  - Stripped blank lines on code copy and reinforced prompt rules against blank lines and numeric `jump` targets
  - Replaced API 19 `StandardCharsets.UTF_8` in `Hashing` and `try(Socket)` in `AskUserBridge` for strict Android API 14 compatibility; added run-generation commit guards, confirm double-tap guards, multiplayer pending-apply protection, and invalid-processor guards
