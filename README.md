# MlogCopilot

> [!NOTE]
> 若有反馈，请发送反馈到bugsoc@qq.com / If you have any feedback, please send it to bugsoc@qq.com

MlogCopilot is an independent Java mod for vanilla Mindustry v159.7. It keeps model providers behind a small HTTP/SSE adapter and routes generated Mlog through deterministic validation and a user-confirmed preview before calling the original processor configuration path.

The first local build is intentionally a development build:

```powershell
.\gradlew.bat -g ..\.gradle-user-home test
.\gradlew.bat -g ..\.gradle-user-home jarLocalDev
```

The artifact is written to `..\构建\MlogCopilot\MlogCopilot-dev.jar`. The `deploy` task additionally merges desktop and Android bytecode via D8 and always runs `androidDex`, which throws a GradleException if no Android SDK is found (set `ANDROID_SDK_ROOT`/`ANDROID_HOME` or provide `.tmp-ovulam-android-sdk`) — there is no fallback to a desktop-only jar.

## Features

- **Settings UI**: in-game settings page (`SettingsDialog`/`MlogCopilotSettings`) for the model platform, API key and reasoning settings, installed from the mod's client init.
- **Agent framework**: `AgentRunner` executes LLM agent requests (`AgentRequest`) with phase tracking, event emission (`AgentEventListener`), cancellation, tool calls and `ProcessorApplier`-based Mlog application.
- **Game snapshot**: `GameSnapshot.capture()` collects world state (tiles, buildings, processors, units, content) with hard size caps, and `ModulePlanBuilder` turns a snapshot region into a `ModulePlan` for AI-assisted module construction.
- **Mlog pipeline**: lexer, parser-free lowering, validator (`MlogValidator`) and patch application (`MlogPatch`) for deterministic generated-Mlog handling.
