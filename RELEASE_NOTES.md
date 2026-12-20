> [!NOTE]
> 需要 **Mindustry v159+**（桌面 / Android）；服务器不需要安装。
> Requires **Mindustry v159+** (desktop / Android). Servers do not need it.

## 中文

### 修复与体验优化（v0.3.1）

- **单次请求改为「空闲超时（Idle Timeout）」**：
  - 修复原请求超时按整段请求墙钟时间硬算、导致持续思考/流式输出的推理模型满 120s 被中途截断的问题；现在每次收到流式数据都会刷新看门狗，只有真正无响应卡死超过设定秒数才会超时
- **报错/取消后支持直接追加消息并保留中间进度**：
  - 拆分「AI 请求失败」与本地校验/UI 提示，查看诊断页不再把主按钮变为「重试」
  - 请求报错后主按钮始终保持 **运行/发送**，可直接输入新消息继续追问，旁边提供独立 **重试** 按钮重跑失败提示词
  - 中途报错或取消时自动保留已完成的安全工具轮次与 `DraftBuffer` 草稿修改，追问无需从零开始
- **思考过程卡片支持平滑滚动与内存控制**：
  - 思考内容上限锁定 8,000 字符滚动尾窗（单会话 ≤ 16 KB），流式输出采用 420 字符分块 `Label` + 180ms 节流增量渲染与视口裁剪，消除卡顿与每帧 GC 抖动
  - 支持边界感知嵌套滚动（滚到顶/底后自然交还外层滚动）、点标题栏折叠不误触、向上回看历史时智能暂停自动滚底
- **OpenCode Go 预设与设置/会话交互修复**：
  - OpenCode Go 默认模型修正为 `deepseek-v4.1-flash`，`/models` 探测同步携带 OpenCode 请求头
  - 「测试模型」失败时显示安全的三位 HTTP 状态码，并对 DNS/TLS/连接拒绝与短探测快速失败；超时滑块补充 `s` 单位
  - `Steer` 输入框支持回车发送、失败不误清空、修复循环与末轮同样生效；`Ctrl+Enter` 不再在草稿编辑区误触发
  - 删除会话新增二次确认并同步刷新目标代码；重置会话补全清理全部残留状态；修复处理器被摧毁时污染草稿箱会话桶及中文自定义知识库文件名被截断成 `md.md` 的问题

## English

### Fixes & UX Improvements (v0.3.1)

- **Per-Request Idle Timeout Semantics**:
  - Replaced hard wall-clock deadlines on streaming calls with an idle watchdog in both `SseHttpClient` and `AgentRunner`, so actively streaming reasoning models are never cut off mid-response while stalled connections still time out cleanly
- **Post-Error Follow-Up & Partial Progress Preservation**:
  - Separated AI request failures from local validation/UI diagnostics so checking Diagnostics never hijacks the Run button
  - After a failed request, the primary **Run** button remains available for sending a new follow-up message alongside a dedicated **Retry** button for the failed prompt
  - Mid-run failures and cancellations now commit completed balanced tool turns and preserve `DraftBuffer` edits for seamless follow-up turns
- **Smooth, Memory-Bounded Scrollable Thinking Card**:
  - Capped retained thinking text to a rolling 8,000-character tail (~16 KB/session) rendered via 420-char chunked `Label`s with 180ms throttling and viewport culling to prevent GC churn and scroll stutter
  - Added edge-aware nested scrolling, header-only collapse toggle, and smart auto-scroll that pauses when scrolling up to read earlier reasoning
- **OpenCode Go, Settings & Session Flow Fixes**:
  - Updated OpenCode Go default model to `deepseek-v4.1-flash` and attached OpenCode headers to `/models` limit probes
  - Added safe HTTP status codes to Test Model feedback, fast-failed deterministic DNS/TLS/connect errors, and added `s` unit to the timeout slider
  - Added `Enter` submission and empty-input guard on the Steer bar, honored steering during repair and final rounds, scoped `Ctrl+Enter` away from the Draft editor, added delete-session confirmation, fixed stale state on session reset/switch and destroyed processors, and fixed non-ASCII custom knowledge filenames
