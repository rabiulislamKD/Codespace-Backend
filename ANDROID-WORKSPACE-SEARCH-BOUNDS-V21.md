# Android workspace search bounds — v21

## Change

`UWBFileOperations.searchFiles` now applies explicit limits to recursive SAF content searches:

- Maximum 200 returned matches (default remains 60).
- Maximum 300 files scanned per request.
- Maximum recursion depth of 20.
- Maximum 256 KiB per file and 16 MiB total file bytes read.
- Dependency, build, VCS, agent, and hidden directories/files are skipped.
- Reads are performed in 8 KiB chunks into a bounded buffer; binary files are skipped by extension and NUL-byte detection unless binary inclusion is requested.
- Response includes `bytesScanned` and sets `truncated` when a search limit, unreadable directory, or unreadable file prevents a complete scan.

The existing request fields and `matches` / `filesScanned` response fields remain. `maxResults` is clamped rather than trusted, preventing callers from requesting unbounded result accumulation.

## Verification

Run `node verify-android-workspace-search-bounds.cjs` and the existing Android SAF, terminal, local services, and bridge verifiers. These are source-level checks; they do not replace Kotlin compilation or on-device SAF performance tests.
