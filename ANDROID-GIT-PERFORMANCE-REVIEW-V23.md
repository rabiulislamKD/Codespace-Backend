# Android Git performance review — v23

## Findings from reviewing v22

- `localGitStatus()` counted every commit on both sides of the upstream comparison on each status request. This could make frequent Source Control polling increasingly expensive on long-lived repositories.
- `localGitDiff()` formatted the entire patch into an unbounded `ByteArrayOutputStream`, then truncated the resulting string. The response was capped, but peak memory was not.
- The status file list was capped at 800 without indicating that additional changed paths had been omitted.

## Changes

- Ahead/behind history traversal is capped at 10,000 commits per direction. The response includes `trackingCountsCapped` when a cap is reached; these are bounded counts, not guaranteed full counts for very large divergence.
- Diff formatting now writes through a bounded output stream, retaining at most the requested 1,000–300,000 byte budget while formatting. Response includes `truncated` and `maxBytes`.
- Status responses include `filesTruncated` when the 800-path display cap omits additional entries.

## Validation

- `node verify-android-git.cjs`
- `node verify-android-workspace-search-behavior.cjs`
- `node verify-android-workspace-search-bounds.cjs`

These are source/behavior harness checks. They do not replace Android Gradle compilation, JGit integration tests on-device, or profiling against large real repositories.
