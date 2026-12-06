# CodeSpace Android — AI Extension Clone & Install Backend v51.27

## Summary

v51.27 advances the v51.26 AI Clone & Install button from a chat-prompt-only workflow to an Android-native extension manager. The Marketplace card still sends the exact selected extension identity and version to CodeSpace AI, while the AI can now call the `ext_vscode_manager` tool to search, install, list, activate, smoke-test, and uninstall supported extensions through Android Local APIs.

This is a constrained Android Web Extension implementation, not full desktop VS Code extension parity.

## What changed

### 1. Android-native extension manager

Added `app/src/main/java/com/codespace/android/AndroidVscodeExtensionManager.kt`.

Implemented:
- Open VSX extension search and exact-version candidate resolution.
- Download of the published VSIX package from the fixed Open VSX HTTPS origin.
- DNS resolution through `AndroidNetworkGuard`, then pinning the TCP socket to one of the validated public IP addresses while preserving the original hostname for TLS SNI/certificate validation.
- Mandatory Open VSX SHA-256 digest retrieval and comparison. The downloaded package is re-hashed before install.
- VSIX archive checks: 5,000 files maximum, 80 MB aggregate uncompressed size, 20 MB per entry, 150:1 compression-ratio ceiling, safe relative paths, duplicate-path rejection, and CRC verification during extraction.
- Manifest identity/version validation, VS Code engine range check against API 1.90.0, browser entry-point validation, supported contribution-point checks, and conservative Web API compatibility inspection.
- Rejection of Node-only packages, native-only packages, runtime npm dependencies, extension-to-extension dependencies, unsupported contribution points, and packages without a supported contributed command.
- Extraction into app-private storage, a second post-extraction manifest/entry-point review, and a hash-checked browser entry asset endpoint.
- Install registry, installed listing, and uninstall.
- Bounded storage: maximum 24 installed extensions / 256 MB; candidate cache maximum 24 packages / 120 MB with a 7-day age limit. Abandoned install staging folders are cleaned before a new install.
- Synchronized search/install/uninstall operations and idempotent handling of an already valid installed extension, including when the install quota is full.

### 2. Android Local API integration

Added device routes in `MainActivity.kt`:
- `/ext/marketplace/search`
- `/ext/marketplace/install`
- `/ext/marketplace/installed`
- `/ext/marketplace/activate`
- `/ext/marketplace/asset`
- `/ext/marketplace/test`
- `/ext/marketplace/uninstall`

The device capability advertises `extensions=true`, and the bridge client routes these device-owned calls to Android even when the AI model is hosted remotely.

### 3. Permission and execution lifecycle

Extension operations use a dedicated native approval function. Search, install, activation, command execution, and uninstall always request explicit confirmation, even when the general workspace permission setting is `Allow all`.

Installing a package does not execute it. Installed extensions do not auto-activate merely because the Extension page is opened. Activation requires a separate confirmation. Each command invocation requires another confirmation and must match a command declared by the installed extension manifest.

### 4. AI tool and Marketplace workflow

Added `ext_vscode_manager` with `search`, `install`, `list`, `activate`, `test`, and `uninstall` operations. The AI install workflow:
1. Searches Open VSX again for the exact selected `publisher.name` and version.
2. Installs only the matching compatible VSIX candidate.
3. Checks the installed registry result.
4. Requests activation and waits for the Web Worker to confirm activation.
5. Invokes one declared command as a smoke test, behind a separate native approval.
6. Reports installation, activation, and command-test results independently.

The Marketplace AI prompt explicitly tells the agent not to claim success if activation or testing fails, not to claim complete VS Code API parity, and not to claim complete security certification.

## Compatibility scope and limitations

### Supported in this Android backend

Only packages that pass the current CodeSpace Web-extension filter are installable. The package must provide a browser JavaScript entry point, declare a compatible `engines.vscode` range for API 1.90.0, register a supported contributed command, and avoid the currently blocked APIs and dependencies.

The implemented Web host is a restricted API subset. Passing the compatibility filter does not mean that every extension feature will work.

### Not implemented in v51.27

- GitHub repository/source or GitHub Release VSIX fallback. The AI workflow reports this honestly rather than running arbitrary repository scripts.
- Node.js extension execution in Android Local.
- Native `.node` addons, native executables, desktop-only extension APIs, and full VS Code API parity.
- Open VSX publisher signature verification. The package SHA-256 protects file integrity against a digest mismatch, but it does not prove publisher identity. The response explicitly reports `publisherSignatureVerified=false`; the Open VSX namespace verification flag is kept separate and is not described as a digital signature.
- Malware scanning or a full supply-chain audit.
- Comprehensive feature certification. The built-in test invokes one declared command only; it is a smoke test.

Open VSX is a separate, vendor-neutral registry, not the Microsoft Visual Studio Marketplace. Some extensions, including some Microsoft-published extensions, may not be available there. The Open VSX API exposes package download and SHA-256 metadata, and its CLI documents separate signature verification against registry public keys; this version uses the digest but does not implement signature verification. Sources: Open VSX API description and file metadata【turn522363search0】; Open VSX use in VS Code forks【turn522363search7】; Open VSX CLI signature verification description【turn522363search5】.

## Source verification results

| Check | Result |
|---|---:|
| AI Clone & Install static source checks | 29/29 passed |
| AI workflow runtime-mock checks | 4/4 passed |
| Marketplace compatibility verifier | 24/24 passed |
| Existing Agent Server Marketplace integration | 10/10 passed |
| Existing Node extension-host integration | 58/58 passed |
| Existing extension-host regression tests | 13/13 passed |
| Android Local API verifier | 28/28 passed |
| Android SAF workspace verifier | 24/24 passed |
| Kotlin `AndroidVscodeExtensionManager` compilation with lightweight JSON/network stubs | Passed |
| JavaScript syntax checks for changed modules | Passed |
| Android web bundle generation / source-asset synchronization | Passed; 34 manifest modules, 35 source assets synchronized |

The 4 AI workflow runtime-mock tests cover: successful install/activation/smoke test; command-test failure without falsely reporting activation failure; activation failure after successful install; and the Marketplace card sending the selected extension metadata to the chat composer.

A separate Android native bridge test process did not terminate cleanly within the execution window and is not counted as a passing suite.

## Build and device validation status

- Full Android Gradle/Kotlin app build: **not run**. No Gradle executable or Gradle wrapper is present in this workspace.
- Full Android classpath compile of `MainActivity.kt`: **not run**. An Android SDK `android.jar` was not available here.
- APK generation: **not performed**.
- Emulator / physical Android device validation: **not performed**.
- Live Open VSX download, real extension installation, Web Worker activation, and command execution: **not performed**. Those must be exercised in the Android app on a device with network access and the expected permission prompts.

The Kotlin check covers the new extension-manager class against lightweight stubs only; it does not replace the Android build. The source and mock integration checks must not be interpreted as device validation.

## Independent second review

A separate review was performed after the first implementation pass. It found and corrected:
- Candidate-cache quota accounting read the file size after deletion; size is now captured before deletion.
- Interrupted install staging directories could remain and consume storage; stale staging directories are removed before a new install.
- Concurrent candidate/install operations could race; the cache-mutating and install/uninstall manager operations are synchronized.
- Reinstalling an already installed extension at the 24-extension limit could be incorrectly rejected; existing valid identity is now checked before enforcing the new-install quota.
- The global `Allow all` permission mode could otherwise suppress extension execution prompts; extension operations now use a separate always-confirm native approval path.
- Open VSX namespace verification metadata could be mistaken for a cryptographic publisher signature; the AI metadata now explicitly distinguishes the two.

No APK or live-device claim is made because those validations were unavailable in this environment.
