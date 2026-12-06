# v51.26 — AI Clone & Install hand-off

- Added an **AI Clone & Install** button to CodeSpace-compatible Marketplace result cards.
- The button sends the selected extension's identity, version and compatibility metadata through the existing AI chat composer.
- Added VSIX-first / official GitHub release `.vsix` fallback instructions, Android compatibility and permission checks, activation/feature-test requirements, and evidence-based reporting rules.
- Preserved the existing manual Marketplace Install action.
- Added compact Android card layout for the two actions.
- Added focused regression coverage for rendering and sending the AI request.
- Incremented Android source version to `3.19.1-android-v51.26` (`versionCode 31896`).

**Known blocker:** Android Local `MainActivity` still lacks the Marketplace install and extension-host routes. This update adds the AI hand-off button but does not yet complete end-to-end extension installation on Android. See `ANDROID-AI-EXTENSION-CLONE-V51.26-REPORT.md`.
