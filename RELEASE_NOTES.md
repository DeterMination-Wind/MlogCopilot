> [!NOTE]
> 需要 **Mindustry v159+**（桌面 / Android）；服务器不需要安装。
> Requires **Mindustry v159+** (desktop / Android). Servers do not need it.

## 中文

### 默认配置 `max_tokens` 越界修复与 Release CI 优化（v0.3.5）

- **修复默认 Auto 模式下触发 `HTTP 400: Invalid max_tokens value` 报错**：
  - 当最大输出 Token 设为默认 **Auto（`0`）** 时，`AgentRunner` 不再把 `/models` 探测或本地推断的上限强行写入请求体，而是省略 `max_tokens` 由 API 服务端使用原生默认上限（同时保留内部上限用于上下文压缩计算）
  - `ModelLimits` 过滤部分中转站将 `context_length` 误报到 `max_tokens` 字段的异常值
  - 即使用户手动填写了超过模型上限的 `max_tokens`（如触发 `valid range of max_tokens is [1, 393216]`），`AgentRunner` 会自动解析服务端返回的有效上限并钳位（或省略 `max_tokens`）后重试一次
- **发布流程优化**：
  - `RELEASE_NOTES.md` 仅包含当前版本更新内容，不再附带历史版本正文
  - GitHub Release CI 发布的安装包统一命名为 `MlogCopilot-vx.x.x.jar`（例如 `MlogCopilot-v0.3.5.jar`）

## English

### Default `max_tokens` Out-of-Range Fix & Release CI Polish (v0.3.5)

- **Fixed `HTTP 400: Invalid max_tokens value` on Default Auto Configuration**:
  - In default **Auto (`0`)** max-output-token mode, `AgentRunner` now omits `max_tokens` on the wire so the provider uses its native default limit (while keeping the detected/inferred limit internally for context compaction thresholds)
  - `ModelLimits` ignores bogus `/models` entries where a proxy reports `context_length` in the `max_tokens` field
  - If a manually configured `max_tokens` exceeds the provider's valid range (e.g., `valid range of max_tokens is [1, 393216]`), `AgentRunner` automatically parses the upper bound (or omits `max_tokens`) and retries once
- **Release Workflow Polish**:
  - `RELEASE_NOTES.md` now contains only the current release's changelog
  - GitHub Release CI publishes versioned assets named `MlogCopilot-vx.x.x.jar` (e.g. `MlogCopilot-v0.3.5.jar`)
