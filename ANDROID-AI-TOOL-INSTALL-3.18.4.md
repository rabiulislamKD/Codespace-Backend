# Android AI tool installation — CodeSpace 3.18.4

The AI `install_tool` action now has a native Android Local installation path.

## Supported installation ecosystems

- **npm**: installs package-registry packages into the app-private workspace `node_modules`, resolves bounded dependency trees, verifies registry integrity metadata, and never runs lifecycle scripts. Use the `install_tool` action with `ecosystem: "npm"` and a `packages` array.
- **PyPI**: installs verified universal `py3-none-any` wheels into CodeSpace's app-private Python site-packages. SHA-256 digests are checked; build hooks and native extensions are not run/installed. Use `ecosystem: "pypi"` and a `packages` array.

Each AI install requires the tool approval dialog and a second native approval at the package installer. Installed packages are checked against the package inventory and recorded in `.codespace-tools/installed-tools.json`. The Installed Tools manager can list records and uninstall the recorded npm/PyPI packages through the same native approval gates.

## Platform limits

Android Local is not a rooted Linux distribution. It does not provide apt, apk, pkg, sudo, a general pip executable, or permission to install arbitrary system binaries. The current PyPI installer intentionally rejects native wheels and source distributions. The npm installer does not run package scripts and does not make every package's CLI executable; packages requiring native addons, lifecycle builds, or unsupported platform binaries are not supported. For those tools, use a supported Android-compatible package or provide a separately reviewed Android/ARM64 build integrated into the app.

Desktop installs continue to use the existing exact-command approval workflow. Never bypass approval or execute an unreviewed remote installer.
