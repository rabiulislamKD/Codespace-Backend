package com.codespace.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.util.Log
import org.json.JSONObject

/**
 * Foreground service that runs the UWB WebSocket bridge server.
 * This service survives browser/WebView closure and maintains SAF permissions.
 */
class UWBBridgeService : Service() {

    companion object {
        const val ACTION_START = "com.codespace.android.UWB_START"
        const val ACTION_STOP = "com.codespace.android.UWB_STOP"
        const val ACTION_STATUS = "com.codespace.android.UWB_STATUS"
        const val EXTRA_WORKSPACE_URI = "workspace_uri"
        const val EXTRA_PORT = "port"

        private const val CHANNEL_ID = "uwb_bridge"
        private const val NOTIFICATION_ID = 31830
        private const val PREFS_NAME = "uwb_service"
        private const val PREFS_WORKSPACE_URI = "workspace_uri"
        private const val PREFS_PORT = "port"
    }

    private val TAG = "UWBBridgeService"
    private var webSocketServer: UWBWebSocketServer? = null
    private var messageHandler: UWBMessageHandler? = null
    private var fileOperations: UWBFileOperations? = null
    private var authManager: UWBAuthManager? = null
    private var workspaceUri: Uri? = null
    private var port = 8080
    private var notificationManager: NotificationManager? = null

    private val binder = UWBBinder()

    inner class UWBBinder : Binder() {
        fun getService(): UWBBridgeService = this@UWBBridgeService
    }

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        createNotificationChannel()
        authManager = runCatching { UWBAuthManager(this) }.getOrNull()
        Log.i(TAG, "UWB Bridge Service created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startBridge(intent)
            ACTION_STOP -> stopBridge()
            ACTION_STATUS -> sendStatusBroadcast()
        }
        return START_STICKY
    }

    private fun startBridge(intent: Intent) {
        if (webSocketServer != null) {
            Log.w(TAG, "Bridge already running")
            return
        }
        if (authManager == null) {
            Log.e(TAG, "Auth manager unavailable (Keystore error)")
            stopSelf()
            return
        }

        val uriString = intent.getStringExtra(EXTRA_WORKSPACE_URI)
            ?: getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(PREFS_WORKSPACE_URI, null)
        if (uriString == null) {
            Log.e(TAG, "No workspace URI provided")
            stopSelf()
            return
        }

        workspaceUri = Uri.parse(uriString)
        port = intent.getIntExtra(EXTRA_PORT, 8080)

        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(PREFS_WORKSPACE_URI, uriString)
            .putInt(PREFS_PORT, port)
            .apply()

        val ops = UWBFileOperations(this, contentResolver, workspaceUri!!)
        fileOperations = ops
        if (!ops.checkPermission()) {
            Log.e(TAG, "SAF permission not granted for workspace")
            stopSelf()
            return
        }

        val handler = UWBMessageHandler(ops, authManager!!)
        messageHandler = handler
        val server = UWBWebSocketServer("0.0.0.0", port, handler)
        handler.server = server
        webSocketServer = server
        server.start()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, buildNotification("Running"), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFICATION_ID, buildNotification("Running"))
            }
        } catch (t: Throwable) {
            // Never let a foreground-notification problem crash the whole app. The bridge
            // can still serve the remote agent from the background in this case.
            Log.e(TAG, "startForeground failed: ${t.message}", t)
            runCatching { notificationManager?.notify(NOTIFICATION_ID, buildNotification("Running (background)")) }
        }
        sendStatusBroadcast()
        Log.i(TAG, "UWB Bridge started on port $port for workspace: $workspaceUri")
    }

    private fun stopBridge() {
        webSocketServer?.stop()
        webSocketServer = null
        messageHandler?.shutdown()
        messageHandler = null
        fileOperations = null

        stopForeground(true)
        stopSelf()
        Log.i(TAG, "UWB Bridge stopped")
    }

    private fun sendStatusBroadcast() {
        val status = JSONObject().apply {
            put("running", webSocketServer?.isRunning() == true)
            put("port", port)
            put("workspaceUri", workspaceUri?.toString() ?: "")
            put("deviceToken", getDeviceToken())
        }
        sendBroadcast(Intent("com.codespace.android.UWB_STATUS_CHANGED").putExtra("status", status.toString()))
    }

    // ---- Public API for MainActivity ----

    fun getDeviceToken(): String = authManager?.getDeviceToken() ?: ""

    fun getStatus(): JSONObject = JSONObject().apply {
        put("running", webSocketServer?.isRunning() == true)
        put("port", port)
        put("workspaceUri", workspaceUri?.toString() ?: "")
        put("deviceToken", getDeviceToken())
        put("workspaceLabel", fileOperations?.getWorkspaceLabel() ?: "")
        put("hasPermission", fileOperations?.checkPermission() ?: false)
    }

    fun createSessionToken(clientId: String): JSONObject? {
        val token = getDeviceToken()
        return if (token.isNotBlank()) authManager?.createSessionToken(clientId, token) else null
    }

    fun isRunning(): Boolean = webSocketServer?.isRunning() == true

    fun getPort(): Int = port

    fun getWorkspaceUri(): Uri? = workspaceUri

    // ---- Notification ----

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "CodeSpace UWB Bridge",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Universal Workspace Bridge - connects remote AI agents to Android files"
                setShowBadge(false)
            }
            notificationManager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(status: String): Notification {
        val label = fileOperations?.getWorkspaceLabel() ?: "No workspace"
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("CodeSpace UWB Bridge")
            .setContentText("$status: $label")
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOnlyAlertOnce(true)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        stopBridge()
        super.onDestroy()
        Log.i(TAG, "UWB Bridge Service destroyed")
    }
}
