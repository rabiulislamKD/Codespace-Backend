package com.codespace.android

/** Native Android PTY bridge backed by bionic forkpty/openpty (API 23+). */
internal object NativePty {
    init { System.loadLibrary("codespace_pty") }

    /** Returns [masterFd, childPid, errno]. On failure masterFd and childPid are negative. */
    fun start(cwd: String, home: String, tmp: String, shell: String, cols: Int, rows: Int): IntArray =
        startWithEnv(cwd, home, tmp, shell, cols, rows, "")

    /**
     * Phase 13: starts a PTY with an explicit, already-validated environment string
     * (`KEY=value\n...`). The native side builds a fresh environment instead of
     * inheriting the app process environment, preventing accidental credential leaks.
     */
    external fun startWithEnv(cwd: String, home: String, tmp: String, shell: String, cols: Int, rows: Int, env: String): IntArray
    /** Blocking read; null means the PTY reached EOF or was closed. */
    external fun read(fd: Int, maxBytes: Int): ByteArray?
    /** Writes all bytes or returns a negative errno value. */
    external fun write(fd: Int, bytes: ByteArray): Int
    /** Returns zero on success, otherwise a negative errno value. */
    external fun resize(fd: Int, cols: Int, rows: Int): Int
    /** Returns the child's exit code, Int.MIN_VALUE on timeout, or negative errno. */
    external fun waitForExit(pid: Int, timeoutMs: Int): Int
    /** HUP/TERM/KILL the PTY process group, reap the child and close the master fd. */
    external fun stop(fd: Int, pid: Int): Int
    /**
     * Phase 13: sends a named signal to the PTY foreground process group without
     * closing the session. Supports SIGINT, SIGTERM, SIGKILL and CTRL+C (upstream
     * `terminal_kill_process` schema). Returns zero or a negative errno.
     */
    external fun signal(fd: Int, pid: Int, name: String): Int
    external fun closeFd(fd: Int)
    /** Gracefully then forcibly stops a dedicated process group owned by this app. */
    external fun stopProcessGroup(groupPid: Int): Int
}
