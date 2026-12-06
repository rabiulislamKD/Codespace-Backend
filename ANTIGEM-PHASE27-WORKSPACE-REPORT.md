# Phase 27 — Persistent Chat Workspace & Background Tool Tabs

Scope: Android Home/Code page only (`app/src/main/assets/codespace-web`). Desktop `my-chat-agent-v3.html` is untouched; shared `src-js` changes are feature-detected (`WS_SHELL = !!#wsbar`) so the desktop shell behaves as before. No backend, OpenCode, provider, permission or Kotlin code was changed.

## Architecture found
- `#app` grid: title bar, menu bar, tool dock, editor/browser pane, small chat pane, terminal panel.
- Tab manager (`15-editor.js`): `tabs[]` of file/table/diff/preview; one shared textarea; `activeTab === null` = nothing open.
- Native Android browser: a WebView positioned by `setBrowserBounds`; hiding it only sets bounds invisible (never closes it).
- Terminal (`17-terminal.js`): separate bottom panel; sessions live on the bridge and are read by cursor.
- AI tool calls: `afterTool()` opens files, `showPanel()` opens the browser, `showTerminal()` for background commands.
- One composer, one `send()`, one queue (`csQueueMessage`), one Send/Stop button. Reused unchanged.

## Changed files
- `index.html`: removed `#titlebar`, `#chatToolDock`, `#split`, `#chatHead`, fake browser tab strip. Added `#wsbar` (tab strip + Plan), moved `#work` and `#termPanel` into `#chatPane` between `#chat` and `#composer`; added `#ctxImportBtn` and `#ctxReviewDlg`. Bridge dot + settings moved into the menu row.
- `css/09-workspace.css` (new): single-column grid, tab strip, status dots, compact composer on tool tabs, responsive rules.
- `src-js/15-editor.js`: Chat is permanent first tab; `term` tab type; `setTabState`; per-tab scroll/selection restore; hidden views stay mounted; AI-opened files open in background and are capped at 14 clean background files; `showPanel` no longer pulls a person off a tab they chose while the AI is working.
- `src-js/17-terminal.js`: terminal is a tab; switching away keeps polling/output; closing the tab only detaches the viewer (no kill).
- `src-js/31-workspace-shell.js` (new): tab activity indicators; context import with review, secret masking.
- `src-js/07-meters-approvals.js` (1 line), `09-browser-bridge.js` (2 call sites), `19-activitybar-composer.js` (send() accepts a header/ext on attached text), `22-menubar.js` (dock actions moved into View menu, "Chat" in Go, "Add Tab Context to Message…").
- `app/.../js/app.js` rebuilt; stray per-module copies in `app/.../js/` re-synced.
- Tests: `android-parity-preservation.test.js` and `fixtures/phase26-ui-hashes.json` re-pinned for the authorized UI change; new `tests/ui-workspace/` browser suite.

## UI implementation
- Rows: menu (26px) + tab strip (33px). Chat is the first tab and opens fully expanded (~77% of a 860px phone screen; the rest is menu, tabs, composer, status).
- Tool tabs: Browser, Terminal, each opened file. Dots: spinner = working, green = finished/changed in background, red = failed. Cleared when the tab is viewed.
- Composer is the one existing composer on every tab. On tool tabs it shrinks to `[+] [add tab context] message … Send/Stop`; model/mode selectors are on the Chat tab.
- Context import (button on tool tabs, also Selection menu): editor = selection or file; browser = URL + title (query secrets masked; select page text and use the existing paperclip for page text); terminal = selected output or last 80 lines; table/diff supported. Always shown in an editable review dialog. Nothing is read from disk or network; `.env`, keys, credentials files are path-only; credential-looking strings are masked (and re-masked after edits).
- Wide screens: conversation and composer capped at 980px.

## Tests (actual results)
- Browser suite (`tests/ui-workspace`, Chromium, stubbed bridge + native browser): **102/102 passed** (34 checks × phone 412×860, desktop 1280×800, tablet 820×1180). Covers all 12 requested items except the real-device parts below.
- Repo suite: baseline 474/511 pass (37 pre-existing environment failures). After: same 37 failures; one other test (`v47 [8b]` process signalling) failed once under full-suite load and passes 28/28 alone ×3.
- JS syntax check of rebuilt bundle: OK.

## Not verified / known limits
- No Android device or Gradle build here; Kotlin untouched, but on-device behaviour is untested. In particular the native WebView is `GONE` while another tab is shown; navigation state is kept, but agent actions that need rendering (e.g. screenshots) while the browser is hidden should be checked on a device. To limit risk, the first AI browser action still brings Browser to the front; if the person then picks another tab, later AI browser calls in that run do not pull them back.
- Terminal polling covers the active session only (existing behaviour); other sessions keep buffering on the bridge.
- Desktop `my-chat-agent-v3.html` was not redesigned.
