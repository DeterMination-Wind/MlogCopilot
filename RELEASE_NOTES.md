> [!NOTE]
> 需要 **Mindustry v159+**（桌面 / Android）；服务器不需要安装。
> Requires **Mindustry v159+** (desktop / Android). Servers do not need it.

## 中文

### 新特性与改进（v0.2.0）

- **完整 Mlog 指令参数签名、内置变量与特殊常量手册**：补全全部 Mlog 指令签名、运行时枚举、内置变量与特殊常量清单，并支持 `get_mlog_reference(query)` 按关键词筛选
- **可插拔知识库系统（设置中可自由勾选）**：
  - 内置 **Mlog 核心避坑指南**（含 `ubind` 出生顺序与死亡步进 swap-and-pop 陷阱、多处理器防抢 flag、`strictEqual null`、v160 越界返回 `null` 等）与 **实战模板库**
  - 通过 Git 子模块（浅克隆 + 稀疏检出 `doc/syntax`）挂载**上游 Mindcode 文档**：`MINDUSTRY-TIPS-N-TRICKS`、`MINDUSTRY-8`、`BEST-PRACTICES` 与 `FUNCTIONS-82`
  - 支持 **自定义本地知识库**（`mlogcopilot/knowledge` 目录下的 `.md` / `.mlog` / `.txt`，并在设置界面提供桌面/安卓通用的「粘贴导入」弹窗）
  - System Prompt 仅注入紧凑目录索引，AI 按需调用 `search_knowledge` / `read_knowledge_entry` 分页检索，控制 token 占用
- **LogicSugar 封装积木优先引导与自动编译**：
  - 检测到 LogicSugar 模组时自动启用 **LogicSugar 封装积木手册**，引导模型优先使用 `unitbind` / `unitnext` / `unitfor` / `unitfree` / `unitpool` / `unitpoolop` / `flaglayout` 以及结构化 `ifbegin`/`forbegin`/`whilebegin`/`switchbegin`/`funcdef`/`printfmt`/`array` 等积木
  - `MlogValidator` 与 `CopilotDialog` 集成 `SugarBridge` 反射编译校验：在 LogicSugar 画布中直接保留语法糖积木，在原版编辑器或直接写回处理器时自动编译为 100% 原版兼容的 Mlog

## English

### New Features & Improvements (v0.2.0)

- **Complete Mlog Instruction Signatures, Built-ins & Constants**: Added full instruction parameter signatures, runtime enums, built-in variables, and special constants with keyword-filtered `get_mlog_reference(query)`
- **Pluggable Knowledge Base (Toggleable in Settings)**:
  - Ships built-in **Core Mlog Pitfalls** (including `ubind` spawn-order & mid-list death swap-and-pop shifting, unique processor unit flags, `strictEqual null`, v160 out-of-bounds `null`) and **Practical Mlog Patterns**
  - Bundles **upstream Mindcode docs** via shallow sparse Git submodule (`doc/syntax`): `MINDUSTRY-TIPS-N-TRICKS`, `MINDUSTRY-8`, `BEST-PRACTICES`, and `FUNCTIONS-82`
  - Adds **Custom Local Knowledge** (`mlogcopilot/knowledge` for `.md` / `.mlog` / `.txt`) with a Desktop & Android paste-to-import dialog in Settings
  - Injects only a compact table-of-contents index into the System Prompt; the agent queries `search_knowledge` and paginated `read_knowledge_entry` on demand
- **LogicSugar Encapsulated Blocks Preference & Compilation**:
  - Automatically activates the **LogicSugar Encapsulated Blocks** pack when LogicSugar is installed, guiding the AI to prefer `unitbind`/`unitnext`/`unitfor`/`unitfree`/`unitpool`/`unitpoolop`/`flaglayout`, structured control flow, `funcdef`, `printfmt`, and `array`
  - `MlogValidator` and `CopilotDialog` integrate reflective `SugarBridge` compilation: preserves LogicSugar blocks in `SugarLogicDialog` while automatically compiling to vanilla-compatible Mlog when writing to vanilla editors or directly to processors
