# Android Web Extension Tree Views — CodeSpace 3.18.4

## Added

- The restricted Web Extension Host exposes `TreeItem`, `TreeItemCollapsibleState`, `EventEmitter`, `ThemeIcon`, `window.registerTreeDataProvider()` and `window.createTreeView()`.
- Provider root items are requested through `getChildren(undefined)` and serialized into bounded UI data (maximum 200 items; labels/descriptions/tooltips are length-limited).
- `onDidChangeTreeData` triggers a refresh.
- Tree items with commands invoke the registered extension command through the existing command host.
- The installed-extension card renders contributed root tree items.
- Marketplace compatibility inspection admits the `views` and `viewsContainers` contribution points for browser extensions using the implemented API.

## Scope and limitations

This is an initial root-level tree-view implementation, not full VS Code TreeView parity. Nested expansion/reveal, selection APIs, drag-and-drop, context menus, view welcome content, icons/theme resource resolution and Node-host TreeDataProvider support are not implemented. Node-host extensions that require custom TreeDataProvider views remain excluded by the Node compatibility inspector. Browser extensions still run in the restricted Web Worker sandbox.

All workspace mutations continue to use the existing native approval-gated filesystem bridge. Tree item labels and metadata are treated as untrusted extension output and inserted as text, not HTML.

## Verification

- Android extension-host source verifier: 16/16
- Web extension marketplace/runtime verifier: 24/24
- Node extension-host verifier: 58/58 (including expected rejection of unsupported Node tree providers)
- Advanced extension integration verifier: 14/14
- All Android verifier scripts: 17 scripts passed
- Core test suite: 127/127
- Android browser bundle regenerated from 28 source modules

These are source/host-side tests. No Android APK build or physical-device acceptance test is claimed.
