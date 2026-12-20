# Mlog Copilot

> [!NOTE]
> 若有反馈，请发送反馈到 bugsoc@qq.com / If you have any feedback, please send it to bugsoc@qq.com

- [中文](#中文)
- [English](#english)

---

## 中文

Mlog Copilot 是 Mindustry 游戏内的 Mlog 工作台。选择处理器，在配置栏点击终端图标；也可以在原版逻辑编辑器右上角打开。设置入口在工作台的齿轮按钮和游戏的模组设置里。

### 实机截图

以下画面来自 Windows 上运行的 Mindustry v160.1 客户端，加载了实际的 MlogCopilot 开发包。测试在独立沙盒内放置了一个微型处理器和两块信息板。模型回复由本地测试服务提供，画面、工具交互和处理器配置都由游戏实际执行。

![工作台左侧显示任务和工具记录，右侧对比应用前后的 Mlog](docs/screenshots/review.png)

| 选中处理器，从铅笔旁边的终端进入工作台 | 收起后在地图上跟踪任务 |
| --- | --- |
| ![处理器配置入口与两块已连接的信息板](docs/screenshots/processor.png) | ![HUD 显示生成阶段、用时、工具次数和停止按钮](docs/screenshots/hud.png) |

当程序需要指定输出目标时，玩家可以在地图上直接选择信息板、输入其他答案或跳过问题。

![游戏内 AskUser 卡片让玩家选择 message1 或 message2](docs/screenshots/ask-user.png)

<details>
<summary>查看竖屏和矮横屏布局</summary>

| 390 × 700 的任务页 | 390 × 700 的提问卡 |
| --- | --- |
| ![竖屏任务和示例](docs/screenshots/portrait.png) | ![竖屏提问和自定义回答](docs/screenshots/portrait-ask.png) |

![680 × 344 矮横屏的草稿与操作栏](docs/screenshots/landscape.png)

</details>

### 工作流

1. 在设置里选择平台、协议、模型及完整的 API 地址。可以先点「测试模型」，它会实际发送一条要求回复 OK 的请求，输出上限为 32 个 token。默认仅本次会话保存密钥，勾选记住后会写入本地明文设置。
2. 选择生成、改写或分析。可以点示例填入需求，再编辑后运行。Ctrl + Enter 也能启动。改写的输入是当前整份草稿。分析模式只生成报告，可以直接复制。
3. 宽屏并排显示任务和草稿，窄屏用页签切换。下箭头和返回键可收起工作台，后台继续执行。HUD 显示阶段、耗时和工具次数，进度条表示阶段估算。停止按钮会取消本轮工作。可以在设置里关闭常驻进度，提问仍会显示。
4. 需要补充信息时，Agent 可以调用 `ask_user`。选一个选项、输入自由文本或者跳过，结果会回到当前模型。一次任务最多提问 3 次，每个问题等待 5 分钟。不要在回答里填写密码或 API Key。
5. 查看带颜色的差异和诊断，可手工改草稿、复制、重新校验、重新读取目标。只有点击应用并确认后才写入。编辑器模式先写回原版画布，由原版关闭编辑器时提交。直接配置处理器时检查代码是否发生变化。单机和画布支持上一次应用的撤销，多人配置请求交由服务器裁决。

模型会收到任务、当前草稿及关联信息，并可以按需查询有上限的游戏快照。请在允许共享这些内容的地图和服务器上使用。切换地图会终止任务并关闭本局 MCP 桥接。收起工作台保留当前会话，切换到其他目标会提示处理正在进行的任务和未应用的草稿。

### 工具和模型

两种原生 API 协议为 Chat Completions 和 Responses。支持 SSE 和普通 JSON、并行工具分片、按调用 ID 回传、停止及超时。默认 8 轮工具、2 次修复、每次请求 120 秒。用完工具轮数后还允许一次无工具的最终回答。候选程序为空、区块不完整或校验未通过时不会自动写入。

| 用途 | 工具 |
| --- | --- |
| 地图与规则 | `get_game_context`、`get_rules`、`inspect_tile`、`inspect_region` |
| 建筑与处理器 | `list_buildings`、`inspect_processor`、`list_processors`、`plan_module` |
| 单位与内容 | `list_units`、`count_units`、`list_content` |
| Mlog | `get_mlog_reference`、`analyze_mlog`、`validate_mlog`、`check_mlog_links`、`preview_mlog_patch` |
| 任务协作 | `update_plan`、`ask_user` |

移植自 MlogCli 的 ProgramText、Vanilla、LinkReport 逻辑用于源码计数、原版解析与汇编校验、链接操作数分析。保留来源和许可于 `assets/licenses/`。无需另启 CLI。验证在当前游戏主线程调用原版解析器，其他模组的语法扩展可能影响结果。工具读取任务开始时的快照，不能修改游戏，也不会模拟执行完整的逻辑程序。

### 外部 AskUser MCP（可选）

内置 Agent 提问无需 Node.js、无需开启桥接。外部 MCP 客户端可通过 `tools/ask-user.mjs` 使用同一个游戏 HUD，只开放 `ask_user`。

- 在工作台点击 MCP，开启本局桥接并复制连接串。只绑定 127.0.0.1 的随机端口。连接串含本局令牌，请勿分享。
- 在本机的 MCP 客户端配置 stdio 服务，并将 args 中的示例路径替换为实际位置。使用 Node.js 运行脚本，将下方示例中的连接串占位值替换为刚复制的内容。脚本可复用同级 mindustry-mcp-server 已安装的 SDK，也可在 tools 目录运行 `npm install`。
- 地图改变或主动关闭后，旧连接串失效。重新开启时更新客户端环境变量并重启该服务。外部提问会标为 MCP，回答只返回发起请求的本机客户端。

```json
{
  "mcpServers": {
    "mlog-copilot": {
      "command": "node",
      "args": ["C:/dev/MlogCopilot/tools/ask-user.mjs"],
      "env": { "MLOG_ASK_USER": "<本局连接串>" }
    }
  }
}
```

### 本地开发

使用 Java 17 字节码。优先使用 `-PmindustryJar=...`、`MINDUSTRY_JAR` 或 MlogCli 同样的 `../构建/Mindustry-v160.1/Mindustry.jar`。缺失时回退到原来的本地 core/Arc 或 v159.7 依赖。下面的命令使用已安装的 Gradle 和本地依赖缓存。首次构建如需下载依赖，去掉 `--offline`。在 MlogCopilot 目录运行以下 PowerShell 命令。

```powershell
gradle -g "$HOME/.gradle" --offline test jarLocalDev
node --test tools/ask-user.test.mjs
$env:ANDROID_SDK_ROOT = (Resolve-Path ../commandlinetools-win-14742923_latest).Path
gradle -g "$HOME/.gradle" --offline deploy
powershell -NoProfile -ExecutionPolicy Bypass -File tools/smoke.ps1
```

`jarLocalDev` 生成桌面开发包，`deploy` 使用 Android SDK 的 D8 输出含桌面字节码和 classes.dex 的开发包。两者都会覆盖 `../构建/MlogCopilot/MlogCopilot-dev.jar`。需要 Android 字节码时最后运行 deploy。此处的 deploy 仅在本地打包。

冒烟测试需要支持 OpenGL 的桌面环境，在 `build/smoke` 创建隔离的客户端目录及本地模拟模型，加载实际模组，检查编辑器和沙盒地图上的处理器配置入口、HUD 提问、回答回传、预览、确认写入和撤销，截图保存在该目录。模拟模型不会访问真实 API。加上 `-Language en` 可以切换客户端语言并生成英文界面截图。

---

## English

Mlog Copilot is an in-game Mlog workbench for Mindustry. Select a processor and click the terminal icon in its configuration bar, or open the workbench from the top-right corner of the vanilla logic editor. Settings are available from the workbench gear button and the game's mod settings.

### Screenshots

These screenshots come from the Mindustry v160.1 client running on Windows with the actual MlogCopilot development build loaded. The test placed a micro processor and two message boards in an isolated sandbox. Model replies came from a local test service, while the UI, tool interactions, and processor configuration were executed by the game itself.

![Workbench showing tasks and tool history on the left, with the Mlog before and after applying on the right](docs/screenshots/en/review.png)

| Select a processor and enter the workbench from the terminal next to the pencil | Track the task on the map after collapsing the workbench |
| --- | --- |
| ![Processor configuration entry point with two connected message boards](docs/screenshots/en/processor.png) | ![HUD showing the generation phase, elapsed time, tool count, and stop button](docs/screenshots/en/hud.png) |

When a program needs an output target, the player can pick a message board directly on the map, type a different answer, or skip the question.

![In-game AskUser card asking the player to choose message1 or message2](docs/screenshots/en/ask-user.png)

<details>
<summary>View portrait and short landscape layouts</summary>

| Task page at 390 × 700 | Question card at 390 × 700 |
| --- | --- |
| ![Portrait task page and examples](docs/screenshots/en/portrait.png) | ![Portrait question card with a custom answer](docs/screenshots/en/portrait-ask.png) |

![Draft and action bar in a short 680 × 344 landscape layout](docs/screenshots/en/landscape.png)

</details>

### Workflow

1. In settings, choose the platform, protocol, model, and full API URL. You can click **Test model** first; it sends a real request asking for an OK reply with a 32-token output limit. By default the key is kept only for the current session; if you enable remember, it is stored in the local plaintext settings.
2. Choose generate, rewrite, or analyze. Click an example to fill in a request, then edit and run it. Ctrl + Enter also starts a run. Rewrite takes the entire current draft as input. Analyze mode only generates a report, which you can copy directly.
3. Wide screens show the task and draft side by side; narrow screens switch between tabs. The down arrow and the back button collapse the workbench while it keeps running in the background. The HUD shows the phase, elapsed time, and tool count, and the progress bar estimates the current phase. The stop button cancels the current run. You can disable the persistent progress in settings; questions still appear.
4. When the agent needs more information, it can call `ask_user`. Pick an option, enter free text, or skip; the answer returns to the current model. A task can ask at most 3 questions, and each question waits for 5 minutes. Do not enter passwords or API keys in answers.
5. Review the colored diff and diagnostics, and you can edit the draft, copy it, revalidate it, or reread the target by hand. Nothing is written until you click apply and confirm. Editor mode writes back to the vanilla canvas first, and the write is committed when the vanilla editor closes. When configuring a processor directly, it checks whether the code has changed. Singleplayer and the canvas support undoing the last apply; in multiplayer, configuration requests are decided by the server.

The model receives the task, the current draft, and related information, and can query bounded game snapshots on demand. Use it only on maps and servers where sharing this content is acceptable. Switching maps ends the task and closes the MCP bridge for that session. Collapsing the workbench keeps the current session; switching to another target prompts you to handle the running task and the unapplied draft.

### Tools and models

The two native API protocols are Chat Completions and Responses. SSE and plain JSON, parallel tool fragments, returning results by call ID, stop, and timeouts are supported. Defaults are 8 tool rounds, 2 repair attempts, and 120 seconds per request. After the tool rounds are used up, one final answer without tools is still allowed. A candidate program that is empty, has incomplete blocks, or fails validation is never written automatically.

| Purpose | Tools |
| --- | --- |
| Map and rules | `get_game_context`, `get_rules`, `inspect_tile`, `inspect_region` |
| Buildings and processors | `list_buildings`, `inspect_processor`, `list_processors`, `plan_module` |
| Units and content | `list_units`, `count_units`, `list_content` |
| Mlog | `get_mlog_reference`, `analyze_mlog`, `validate_mlog`, `check_mlog_links`, `preview_mlog_patch` |
| Task collaboration | `update_plan`, `ask_user` |

The ProgramText, Vanilla, and LinkReport logic ported from MlogCli handles source counting, vanilla parsing and assembly validation, and link operand analysis. Their origin and license are kept in `assets/licenses/`. No separate CLI is needed. Validation calls the vanilla parser on the current game main thread, so syntax extensions from other mods may affect the result. Tools read the snapshot taken when the task starts; they cannot modify the game and do not simulate execution of the full logic program.

### External AskUser MCP (optional)

Built-in agent questions need neither Node.js nor the bridge. External MCP clients can use `tools/ask-user.mjs` with the same in-game HUD; it exposes only `ask_user`.

- In the workbench, click MCP to enable the bridge for this session and copy the connection string. It binds only to a random port on 127.0.0.1. The connection string contains a session token; do not share it.
- Configure a stdio server in your local MCP client and replace the example path in args with the actual location. Run the script with Node.js and replace the connection string placeholder below with the one you just copied. The script can reuse the SDK installed in the sibling mindustry-mcp-server, or you can run `npm install` in the tools directory.
- The old connection string becomes invalid after the map changes or the bridge is closed manually. When you enable it again, update the client environment variable and restart the service. External questions are labeled MCP, and answers go only to the local client that asked.

```json
{
  "mcpServers": {
    "mlog-copilot": {
      "command": "node",
      "args": ["C:/dev/MlogCopilot/tools/ask-user.mjs"],
      "env": { "MLOG_ASK_USER": "<session connection string>" }
    }
  }
}
```

### Local development

The mod targets Java 17 bytecode. It prefers `-PmindustryJar=...`, `MINDUSTRY_JAR`, or the same `../构建/Mindustry-v160.1/Mindustry.jar` used by MlogCli. If none is available, it falls back to the local core/Arc jars or the v159.7 dependency. The commands below use the installed Gradle and the local dependency cache. Remove `--offline` on the first build if dependencies need to be downloaded. Run these PowerShell commands from the MlogCopilot directory.

```powershell
gradle -g "$HOME/.gradle" --offline test jarLocalDev
node --test tools/ask-user.test.mjs
$env:ANDROID_SDK_ROOT = (Resolve-Path ../commandlinetools-win-14742923_latest).Path
gradle -g "$HOME/.gradle" --offline deploy
powershell -NoProfile -ExecutionPolicy Bypass -File tools/smoke.ps1
```

`jarLocalDev` builds a desktop development jar, while `deploy` uses D8 from the Android SDK to produce a development jar containing desktop bytecode and `classes.dex`. Both overwrite `../构建/MlogCopilot/MlogCopilot-dev.jar`. Run deploy last when you need Android bytecode. The deploy task here only packages locally.

The smoke test requires a desktop environment with OpenGL support. It creates an isolated client directory and a local mock model in `build/smoke`, loads the actual mod, and checks the processor configuration entry points in the editor and on a sandbox map, HUD questions, answer round-trips, preview, confirmed writes, and undo. Screenshots are saved in that directory. The mock model never contacts the real API. Add `-Language en` to switch the client language and capture English screenshots. Add `-Language en` to switch the client language and capture English screenshots.
