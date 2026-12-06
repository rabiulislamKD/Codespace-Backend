# Automatic terminal debug/repair message removal

The terminal workflow previously polled diagnostics and automatically called the agent with an unsolicited `AUTOMATIC DEBUG / REPAIR + VERIFICATION LOOP` prompt after a failed command. This behavior has been disabled.

Terminal workflow status refresh remains passive and continues every five seconds. It does not call the agent, modify project files, or launch verification commands automatically. Users can still explicitly ask the agent to diagnose or repair a failure. Existing permission gates and the separate opt-in Phase 12 repair workflow are unchanged.

Changed implementation: `codespace-core-3.18.4/src-js/17-terminal.js`.
Generated bundles rebuilt: desktop `codespace-core-3.18.4/js/app.js`; Android `app/src/main/assets/codespace-web/js/app.js`.
