# CodeSpace Android — Python packages (3.18.4)

## What the Local installer does

The app-private Local workspace and SAF execution mirror have a direct PyPI installer that:

- accepts package names and a bounded subset of PEP 440 constraints (`==`, `!=`, `>=`, `<=`, `>`, `<`, `~=`, and `==`/`!=` numeric wildcards), for example `requests>=2.31,<3`;
- selects the newest stable numeric release which actually publishes a non-yanked `py3-none-any` wheel compatible with its `Requires-Python` metadata, then resolves `Requires-Dist` dependencies recursively;
- evaluates a bounded set of PEP 508 markers for the configured CPython 3.13.16 Android target (Python version, implementation, POSIX/Linux, ABI machine and extra markers), including correct `in`/`not in` substring semantics, reversed comparison operands, and the actual `python_full_version` marker value;
- verifies the wheel file size and PyPI SHA-256 digest before extraction;
- accepts only `py3-none-any` wheels from `files.pythonhosted.org` over HTTPS;
- rejects archive traversal, `.data` install schemes, native binary files, and package build/install hooks;
- stages each wheel before activation and rolls back new package versions/dependencies if that root install fails;
- removes all installed versions of a package by its normalized name.

Limits: 8 root requests per operation, 8 dependency levels, 64 resolved packages per root, 64 declared dependencies per wheel, 20 MB per wheel, 48 MB expanded per wheel, 4,000 files per wheel, and 120 MB installed package storage.

## Explicit limitations

This is a bounded dependency resolver, not full `pip`. It does not run `setup.py`, PEP 517 build backends, or install hooks. It does not install native extensions or source distributions. It does not support extras, direct URL/VCS dependencies, prereleases, epoch/local/post/dev versions, arbitrary PEP 440 version spellings, every PEP 508 marker variable, or dependency-conflict backtracking. Unsupported metadata fails the request rather than being silently ignored. Optional dependencies activated only by non-empty `extra` markers are not installed.

`supportsPipInstall` therefore remains `false`; the supported capability is verified pure-Python wheel installation with bounded dependency resolution. Package files are placed in `.codespace-python/site-packages` under the active execution workspace and added to the embedded Python `sys.path`. SAF package data remains in the private mirror and is not exported to the selected document tree.

## Native endpoints

- `POST /runtime/python/packages/list`
- `POST /runtime/python/packages/install` with `{"packages":["requests>=2.31,<3"]}`
- `POST /runtime/python/packages/remove` with `{"name":"requests"}`

Install and remove require Android user approval. Multiple root package requests are separated in the panel with semicolons or new lines; commas remain available inside a version constraint.


## v51.17 compatibility corrections

- PEP 508 `in` and `not in` now follow the specification's left-substring-of-right semantics. Reversed variable/string comparisons are normalized before evaluation. Unsupported marker variables and malformed expressions still fail closed.
- PyPI release selection no longer blindly chooses `info.version`: it searches stable numeric releases for a non-yanked universal wheel, so a newer source-only/native-only/yanked release does not block an older compatible pure-Python wheel.
- These changes do not add native wheel, source-distribution, extras, build-backend, or unrestricted pip support.
