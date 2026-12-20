> [!NOTE]
> 需要 **Mindustry v159+**（桌面 / Android）；服务器不需要安装。
> Requires **Mindustry v159+** (desktop / Android). Servers do not need it.

## 中文

### 问题修复（v0.1.1）

- **修复模型输出原始 DSML 工具调用标记泄漏进草稿代码、导致 `Invalid code. Expected space after string/token.` 校验/导入报错的问题**
- **修复「变更」预览页点击复制会复制带 `--- current` / `+++ proposed` / `+` 的 diff 文本、导致粘贴或从剪贴板导入写入 `+` 并报错的问题**
- **修复退出逻辑编辑器后重新回到同一处理器编辑时会话、提示词与草稿被清空的问题，并避免读取到关闭清理后的空画布**
- **改进与 LogicSugar（尤其是移动端）的兼容性**：
  - 自动避让 LogicSugar 顶栏与提示横幅，窄屏下切换为紧凑图标按钮，不再遮挡 `0/1000` 与工具栏
  - 检测 LogicSugar「代码视图」模式，避免直接写入画布被覆盖，并在打开工作台时收起移动端软键盘
  - 支持在移动端 `TsMobileEditorDialog` 中继续显示任务进度 HUD 与 AskUser 提问卡片并自动避让顶栏
  - 增强编辑器写入回滚保护，避免回滚异常或意外清空画布
- **将 `java.util.function.*` 替换为 Arc 内置函数接口（`arc.func.Cons` / `Func`），提升低版本 Android D8 构建兼容性**

## English

### Bug Fixes (v0.1.1)

- **Fixed leaked raw DSML tool-call markup entering draft code and causing `Invalid code. Expected space after string/token.` validation and import errors**
- **Fixed the Copy button on the Diff tab copying unified diff prefixes (`--- current` / `+++ proposed` / `+`), which previously broke clipboard imports and injected `+` into code**
- **Fixed returning to edit the same processor after closing the logic editor clearing the active session, prompt, and draft, and guarded against reading a cleared canvas on hide**
- **Improved compatibility with LogicSugar (especially on mobile)**:
  - Dynamically offsets the Copilot launcher below LogicSugar's top bar and notice banner, switching to a compact icon button on narrow screens so it no longer covers `0/1000` or toolbar buttons
  - Detects LogicSugar Code Mode to prevent silent overwrites when switching back to Block Mode, and dismisses the mobile IME when opening the workbench
  - Keeps progress HUD and AskUser cards visible inside `TsMobileEditorDialog` with automatic top-bar clearance
  - Hardened editor canvas write rollback and unexpected empty-canvas detection
- **Replaced `java.util.function.*` with Arc functional interfaces (`arc.func.Cons` / `Func`) for better Android D8 `--min-api 14` compatibility**
