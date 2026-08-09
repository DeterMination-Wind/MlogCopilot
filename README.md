# MlogCopilot

MlogCopilot is an independent Java mod for vanilla Mindustry v159.7. It keeps model providers behind a small HTTP/SSE adapter and routes generated Mlog through deterministic validation and a user-confirmed preview before calling the original processor configuration path.

The first local build is intentionally a development build:

```powershell
.\gradlew.bat -g ..\.gradle-user-home test
.\gradlew.bat -g ..\.gradle-user-home jarLocalDev
```

The artifact is written to `..\构建\MlogCopilot\MlogCopilot-dev.jar`. `deploy` additionally uses D8 to merge desktop and Android bytecode when an Android SDK is available.
