package com.codespace.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.Process
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class NodeRuntimeService : Service() {
    companion object {
        const val ACTION_RUN = "com.codespace.android.NODE_RUN"
        const val ACTION_STOP = "com.codespace.android.NODE_STOP"
        const val EXTRA_ID = "node_id"
        const val EXTRA_ARGS = "node_args"
        const val EXTRA_CWD = "node_cwd"
        const val EXTRA_LOG = "node_log"
        const val EXTRA_STATUS = "node_status"
        private const val CHANNEL_ID = "codespace_local_node"
        private const val NOTIFICATION_ID = 31824

        // The Android service runs in :node_runtime. Load both libraries in
        // that process (loading them only from MainActivity would not work).
        init {
            System.loadLibrary("node")
            System.loadLibrary("codespace_node")
        }
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val running = AtomicBoolean(false)

    private external fun nativeStartNode(args: Array<String>, cwd: String, home: String, tmp: String, logPath: String, statusPath: String, hookPath: String, nodeExecutablePath: String): Int
    private external fun nativeStopNodeProcessGroup(): Int

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                // Stop the isolated Node process group, including non-detached
                // child_process.spawn()/fork() descendants, without touching UI.
                runCatching { nativeStopNodeProcessGroup() }
                Process.killProcess(Process.myPid())
                return START_NOT_STICKY
            }
            ACTION_RUN -> startRun(intent, startId)
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun startRun(intent: Intent, startId: Int) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return stopSelf(startId)
        val args = intent.getStringArrayListExtra(EXTRA_ARGS)?.toTypedArray() ?: emptyArray()
        val cwdRaw = intent.getStringExtra(EXTRA_CWD) ?: ""
        val logRaw = intent.getStringExtra(EXTRA_LOG) ?: ""
        val statusRaw = intent.getStringExtra(EXTRA_STATUS) ?: ""
        val sessionsRoot = File(filesDir, "node-runtime/sessions").canonicalFile
        val dir = File(sessionsRoot, id).canonicalFile
        val log = File(logRaw).canonicalFile
        val status = File(statusRaw).canonicalFile
        try {
            require(id.matches(Regex("^andnode_[a-f0-9]{16}$"))) { "Invalid Node session ID" }
            require(dir.path.startsWith(sessionsRoot.path + File.separator)) { "Invalid Node session directory" }
            require(log.parentFile == dir && status.parentFile == dir) { "Node log/status must be inside its session directory" }
            require(args.isNotEmpty() && args.size <= 80 && args.all { it.length <= 4096 && !it.contains('\u0000') }) { "Invalid Node arguments" }
            val roots = mutableListOf(File(filesDir, "workspace").canonicalFile)
            try {
                getSharedPreferences("codespace", MODE_PRIVATE).getString("workspace_dir", "")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { File(it).canonicalFile.takeIf { f -> f.isDirectory }?.let { f -> roots.add(f) } }
                val prefs = getSharedPreferences("codespace", MODE_PRIVATE)
                prefs.getString("saf_execution_root", "")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { File(it).canonicalFile.takeIf { f -> f.isDirectory }?.let { f -> roots.add(f) } }
                prefs.getString("workspace_tree_uri", "")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { tree -> roots.add(AndroidSafExecutionWorkspace.root(this, AndroidSafExecutionWorkspace.identityFor(tree))) }
            } catch (_: Throwable) { }
            val cwd = File(cwdRaw).canonicalFile
            require(roots.any { root -> cwd.path == root.path || cwd.path.startsWith(root.path + File.separator) }) { "Node working directory escapes the Local workspace" }
            require(cwd.isDirectory) { "Node working directory does not exist" }
            require(dir.isDirectory) { "Node session directory does not exist" }
        } catch (e: Exception) {
            writeStatus(status, JSONObject().put("status", "error").put("error", (e.message ?: "Invalid Node run").take(500)))
            stopSelf(startId)
            return
        }
        if (!running.compareAndSet(false, true)) {
            // Do not stop the service here: an earlier Node session owns this
            // process and must be allowed to finish normally.
            writeStatus(status, JSONObject().put("status", "error").put("error", "A Node.js runtime session is already active"))
            return
        }

        try {
            startForeground(NOTIFICATION_ID, buildNotification("Running Node.js project script"))
        } catch (e: Exception) {
            writeStatus(status, JSONObject().put("status", "error").put("error", (e.message ?: "Foreground service could not start").take(800)))
            stopSelf(startId)
            return
        }
        val prior = readStatus(status)
        writeStatus(status, JSONObject(prior.toString()).put("status", "running").put("pid", Process.myPid()).put("startedAt", System.currentTimeMillis()))

        worker.execute {
            try {
                val home = File(filesDir, "node-runtime/home").apply { mkdirs() }
                val tmp = cacheDir
                val hook = File(dir, "node-exit-hook.cjs")
                val hookSource = nodeExitHook(status.absolutePath)
                hook.writeText(hookSource, Charsets.UTF_8)
                val runner = File(applicationInfo.nativeLibraryDir, "libcodespace-node-runner.so")
                val runnerPath = if (runner.isFile && runner.canExecute()) runner.absolutePath else ""
                val rc = nativeStartNode(args, cwdRaw, home.absolutePath, tmp.absolutePath, log.absolutePath, status.absolutePath, hook.absolutePath, runnerPath)
                val previous = readStatus(status)
                if (previous.optString("status") == "running") {
                    writeStatus(status, JSONObject(previous.toString()).put("status", if (rc == 0) "done" else "error")
                        .put("exitCode", rc).put("pid", Process.myPid()).put("endedAt", System.currentTimeMillis())
                        .put("error", if (rc == 0) JSONObject.NULL else "Node.js exited with code $rc"))
                }
            } catch (e: Throwable) {
                val previous = readStatus(status)
                writeStatus(status, JSONObject(previous.toString()).put("status", "error")
                    .put("error", (e.message ?: e.javaClass.simpleName).take(1200))
                    .put("pid", Process.myPid()).put("endedAt", System.currentTimeMillis()))
            } finally {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
                // node::Start is a one-shot embedded runtime. A new script
                // must receive a fresh service process rather than attempting
                // to initialize Node a second time in this one.
                Process.killProcess(Process.myPid())
            }
        }
    }

    private fun nodeExitHook(statusPath: String): String {
        val statusJson = JSONObject.quote(statusPath)
        return """'use strict';
const fs = require('node:fs');
const statusPath = $statusJson;
const nodeExecutable = process.env.CODESPACE_NODE_EXECUTABLE || '';
if (nodeExecutable) {
  try { Object.defineProperty(process, 'execPath', { configurable: true, enumerable: true, writable: true, value: nodeExecutable }); } catch (_) {}
}
const limit = 1500000;
// Detached children can escape the parent process group and survive a stop or
// foreground timeout. Keep children in the managed group for reliable cleanup.
const childProcess = require('node:child_process');
const androidShell = process.env.CODESPACE_NODE_SHELL || '/system/bin/sh';
const activeChildren = new Set();
const maxActiveChildren = 8;
function childOptions(method, args) {
  if (method === 'exec' || method === 'execSync') {
    let options = args[1];
    if (options == null || typeof options === 'function') {
      options = { shell: androidShell };
      args.splice(1, 0, options);
    } else if (typeof options === 'object') {
      options = { ...options, shell: options.shell || androidShell };
      args[1] = options;
    }
    return options;
  }
  const index = Array.isArray(args[1]) ? 2 : 1;
  let options = args[index];
  if (options && typeof options === 'object' && options.shell === true) {
    options = { ...options, shell: androidShell };
    args[index] = options;
  }
  return options;
}
for (const method of ['spawn', 'spawnSync', 'exec', 'execSync', 'execFile', 'execFileSync', 'fork']) {
  const original = childProcess[method];
  if (typeof original !== 'function') continue;
  childProcess[method] = function (...args) {
    const options = childOptions(method, args);
    if (options && options.detached === true) {
      const error = new Error('CodeSpace Android does not support detached child processes; detached children cannot be safely stopped with the parent runtime.');
      error.code = 'ERR_CODESPACE_DETACHED_CHILD_UNSUPPORTED';
      throw error;
    }
    const synchronous = method.endsWith('Sync');
    if (!synchronous && activeChildren.size >= maxActiveChildren) {
      const error = new Error('CodeSpace Android allows at most ' + maxActiveChildren + ' active child processes per Node process.');
      error.code = 'ERR_CODESPACE_CHILD_PROCESS_LIMIT';
      throw error;
    }
    const child = original.apply(this, args);
    if (!synchronous && child && typeof child.once === 'function') {
      activeChildren.add(child);
      let released = false;
      const release = () => { if (!released) { released = true; activeChildren.delete(child); } };
      child.once('close', release);
      child.once('error', release);
    }
    return child;
  };
}
try { require('node:module').syncBuiltinESMExports(); } catch (_) {}
for (const stream of [process.stdout, process.stderr]) {
  const original = stream.write.bind(stream);
  let used = 0;
  let warned = false;
  stream.write = function (chunk, encoding, callback) {
    const input = Buffer.isBuffer(chunk) ? chunk : Buffer.from(String(chunk), typeof encoding === 'string' ? encoding : undefined);
    const allowed = Math.max(0, Math.min(input.length, limit - used));
    used += allowed;
    if (allowed > 0) original(input.subarray(0, allowed));
    if (allowed < input.length && !warned) {
      warned = true;
      original(Buffer.from('\n[CodeSpace: Node output truncated at 1.5 MB]\n'));
    }
    const done = typeof encoding === 'function' ? encoding : callback;
    if (typeof done === 'function') done();
    return true;
  };
}
process.on('exit', code => {
  try {
    let prior = {};
    try { prior = JSON.parse(fs.readFileSync(statusPath, 'utf8')); } catch (_) {}
    // Forked/spawned Node children inherit NODE_OPTIONS. Only the owning
    // embedded process may finalize the parent runtime session.
    if (Number(prior.pid) !== process.pid) return;
    const tmp = statusPath + '.exit.tmp';
    fs.writeFileSync(tmp, JSON.stringify({...prior, status: code === 0 ? 'done' : 'error', exitCode: code, pid: process.pid, endedAt: Date.now(), via: 'node-exit-hook'}));
    fs.renameSync(tmp, statusPath);
  } catch (_) {}
});
""".trimIndent()
    }

    private fun readStatus(file: File): JSONObject = try {
        if (file.isFile && file.length() <= 32_000) JSONObject(file.readText(Charsets.UTF_8)) else JSONObject()
    } catch (_: Exception) { JSONObject() }

    private fun writeStatus(file: File, value: JSONObject) {
        try {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(value.toString(), Charsets.UTF_8)
            if (file.exists()) file.delete()
            tmp.renameTo(file)
        } catch (_: Exception) { }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "CodeSpace Local runtime", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun buildNotification(message: String): Notification {
        if (Build.VERSION.SDK_INT >= 26) {
            return Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
                .setContentTitle("CodeSpace Local Node.js")
                .setContentText(message)
                .setOngoing(true)
                .build()
        }
        @Suppress("DEPRECATION")
        return Notification.Builder(this)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle("CodeSpace Local Node.js")
            .setContentText(message)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        running.set(false)
        worker.shutdownNow()
        super.onDestroy()
    }
}
