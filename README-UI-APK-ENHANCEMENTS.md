# CodeSpace Android UI and native tool updates

## Sidebar and footer

- Every sidebar view header receives a visible **×** close control.
- Footer shortcuts are ordered **Bridge → Workspace → Provider → Extensions → Tools → Connections**, followed by the existing Git and Terminal shortcuts and model/context indicators.
- Workspace, Provider, Extensions, Tools and Connections open their matching existing sidebar view. Tapping the active shortcut again closes that view. The header close control uses the same close behavior.
- Workspace opens the folder picker when no workspace is selected.

## Native tool storage

CodeSpace-managed global helper tools and their metadata now use the Android app-private path:

`<context.filesDir>/tools/`

Key locations:

- `tools/bin/` — shared helper commands added to Android Local shell `PATH`.
- `tools/installed-tools.json` — Installed Tools inventory and history.
- `tools/gradle-cache/` — Gradle user cache for APK builds.
- `tools/android-user/` — Android user/cache data for APK builds.

The Installed Tools metadata is migrated from the previous workspace `.codespace-tools/installed-tools.json` location on first access. `CODESPACE_TOOLS_HOME` and `CODESPACE_TOOLS_BIN` are exposed to Android Local shell and background command environments, so an AI agent can call installed helper commands by name from the shared `tools/bin` directory.

Project dependencies such as npm `node_modules` and Python `site-packages` remain project-scoped. They are deliberately not moved globally because package manifests, lockfiles, imports and language-server resolution are project-specific. Existing project tool directories continue to be searched for compatibility.

## Android APK build tool

The AI-callable `android_apk_build` tool invokes:

`sh "$CODESPACE_TOOLS_BIN/codespace-apk-build"`

Recommended sequence:

1. Call `android_apk_build(check_only=true)` to inspect prerequisites.
2. When ready, call `android_apk_build(variant="debug")` or `variant="release"` and approve the execution request.
3. The generated APK remains under the project's standard `build/outputs/apk/<variant>/` directory.

The helper requires a compatible full JDK (`java` and `javac`), a project Gradle wrapper or system Gradle, an Android SDK platform and Android build-tools. It does **not** bundle or silently install a JDK/SDK. Android SAF workspaces remain file-only and cannot run this local build command.
