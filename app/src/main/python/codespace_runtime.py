"""Bounded Python execution helper for CodeSpace Android.

This runs user-approved project code inside the app's Android UID. It is not an
OS sandbox: Python code has the same app-private file and network permissions
as CodeSpace. Execution is serialized and has cooperative line-trace timeouts.
"""
from __future__ import annotations

import contextlib
import io
import json
import os
import sys
import time
import traceback
from typing import Any

_SITE_PACKAGES = ""


def set_site_packages(path: str) -> None:
    """Set the app-private pure-Python package directory for subsequent runs."""
    global _SITE_PACKAGES
    candidate = os.path.realpath(path)
    if not os.path.isdir(candidate):
        os.makedirs(candidate, exist_ok=True)
    _SITE_PACKAGES = candidate


class BoundedWriter:
    def __init__(self, limit: int):
        self.limit = max(1024, min(int(limit), 100_000))
        self.parts: list[str] = []
        self.length = 0
        self.truncated = False

    def write(self, value: str) -> int:
        text = str(value)
        remaining = self.limit - self.length
        if remaining > 0:
            piece = text[:remaining]
            self.parts.append(piece)
            self.length += len(piece)
        if len(text) > max(remaining, 0):
            self.truncated = True
        return len(text)

    def flush(self) -> None:
        return None

    def isatty(self) -> bool:
        return False

    def getvalue(self) -> str:
        value = "".join(self.parts)
        return value + ("\n[output truncated by CodeSpace]" if self.truncated else "")


def run(source: str, filename: str, cwd: str, argv_json: str,
        timeout_seconds: int = 30, output_limit: int = 60_000) -> str:
    """Execute one approved script and return a JSON result string."""
    started = time.monotonic()
    timeout_seconds = max(1, min(int(timeout_seconds), 120))
    stdout = BoundedWriter(output_limit)
    stderr = BoundedWriter(output_limit)
    old_cwd = os.getcwd()
    old_argv = sys.argv
    old_path = list(sys.path)
    old_stdout, old_stderr, old_stdin = sys.stdout, sys.stderr, sys.stdin
    old_trace = sys.gettrace()
    timed_out = False
    exit_code = 0
    error = ""

    try:
        os.chdir(cwd)
        try:
            args = json.loads(argv_json or "[]")
        except Exception as exc:
            raise ValueError("Arguments must be a JSON array") from exc
        if not isinstance(args, list) or len(args) > 64 or any(not isinstance(x, str) or len(x) > 1024 for x in args):
            raise ValueError("Arguments must be at most 64 strings of at most 1024 characters")

        sys.argv = [filename] + args
        sys.stdout, sys.stderr, sys.stdin = stdout, stderr, io.StringIO("")
        script_dir = os.path.dirname(os.path.abspath(filename)) if not filename.startswith("<") else ""
        if script_dir and script_dir not in sys.path:
            sys.path.insert(0, script_dir)
        if cwd not in sys.path:
            sys.path.insert(0, cwd)
        if _SITE_PACKAGES and os.path.isdir(_SITE_PACKAGES):
            for entry in os.scandir(_SITE_PACKAGES):
                if entry.is_dir(follow_symlinks=False):
                    package_dir = os.path.realpath(entry.path)
                    if package_dir not in sys.path:
                        sys.path.insert(0, package_dir)
        deadline = started + timeout_seconds

        def deadline_trace(frame: Any, event: str, arg: Any):
            if time.monotonic() > deadline:
                raise TimeoutError("Python execution exceeded its time limit")
            return deadline_trace

        sys.settrace(deadline_trace)
        namespace = {
            "__name__": "__main__",
            "__file__": filename,
            "__package__": None,
            "__builtins__": __builtins__,
        }
        exec(compile(source, filename, "exec"), namespace, namespace)
    except TimeoutError as exc:
        timed_out = True
        exit_code = 124
        error = str(exc)
        stderr.write(error + "\n")
    except SystemExit as exc:
        code = exc.code
        exit_code = code if isinstance(code, int) else (0 if code is None else 1)
    except BaseException:
        exit_code = 1
        error = traceback.format_exc()
        stderr.write(error)
    finally:
        sys.settrace(old_trace)
        sys.stdout, sys.stderr, sys.stdin = old_stdout, old_stderr, old_stdin
        sys.argv = old_argv
        sys.path[:] = old_path
        try:
            os.chdir(old_cwd)
        except Exception:
            pass

    result = {
        "ok": exit_code == 0 and not timed_out,
        "exitCode": exit_code,
        "stdout": stdout.getvalue(),
        "stderr": stderr.getvalue(),
        "error": error[:12_000],
        "timedOut": timed_out,
        "durationMs": int((time.monotonic() - started) * 1000),
        "runtime": "Chaquopy Python 3.13",
        "executionBoundary": "Android app UID; not an OS-level project sandbox",
    }
    return json.dumps(result, ensure_ascii=False)


def self_test() -> str:
    """Small runtime smoke test used by the Android runtime status endpoint."""
    import platform
    return json.dumps({
        "ok": True,
        "implementation": "Chaquopy",
        "python": platform.python_version(),
        "machine": platform.machine(),
        "executable": sys.executable,
    })
