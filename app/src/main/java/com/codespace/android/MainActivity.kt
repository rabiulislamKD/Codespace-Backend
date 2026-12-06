package com.codespace.android

import android.app.Activity
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import android.os.Environment
import android.util.Log
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.view.Gravity
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.webkit.*
import android.widget.*
import android.content.Context
import android.provider.OpenableColumns
import android.provider.MediaStore
import android.provider.Settings
import androidx.documentfile.provider.DocumentFile
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import com.google.firebase.Timestamp
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialManagerCallback
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.net.URL
import java.net.HttpURLConnection
import java.net.URLConnection
import java.util.concurrent.Executors
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.TimeUnit
import java.util.Date
import java.util.UUID
import java.util.Locale
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.errors.GitAPIException
import org.eclipse.jgit.diff.DiffFormatter
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.storage.file.FileRepositoryBuilder
import org.eclipse.jgit.treewalk.filter.PathFilter
import org.eclipse.jgit.util.io.DisabledOutputStream
import org.eclipse.jgit.transport.URIish
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider

/**
 * WebView has no public customSelectionActionModeCallback API.  Intercept the
 * selection ActionMode instead so the "Attach to chat" item can coexist with
 * Android's native selection handles.
 */
private class SelectionActionWebView(context: Context) : WebView(context) {
    var onAttachSelection: ((text: String, url: String, title: String) -> Unit)? = null

    override fun startActionMode(callback: android.view.ActionMode.Callback): android.view.ActionMode? =
        super.startActionMode(AttachSelectionCallback(callback))

    override fun startActionMode(callback: android.view.ActionMode.Callback, type: Int): android.view.ActionMode? =
        super.startActionMode(AttachSelectionCallback(callback), type)

    private inner class AttachSelectionCallback(
        private val delegate: android.view.ActionMode.Callback
    ) : android.view.ActionMode.Callback {
        override fun onCreateActionMode(mode: android.view.ActionMode, menu: android.view.Menu): Boolean {
            if (!delegate.onCreateActionMode(mode, menu)) return false
            menu.add(0, 0x4353, 10, "Attach to chat")
                .setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_NEVER)
            return true
        }

        override fun onPrepareActionMode(mode: android.view.ActionMode, menu: android.view.Menu): Boolean =
            delegate.onPrepareActionMode(mode, menu)

        override fun onActionItemClicked(mode: android.view.ActionMode, item: android.view.MenuItem): Boolean {
            if (item.itemId != 0x4353) return delegate.onActionItemClicked(mode, item)
            val js = "(()=>{const a=document.activeElement;let v='';if(a&&/^(INPUT|TEXTAREA)$/.test(a.tagName)){try{v=String(a.value||'').slice(a.selectionStart||0,a.selectionEnd||0)}catch(e){}}const s=String(window.getSelection?window.getSelection().toString():'').trim()||v.trim();return JSON.stringify({text:s,url:location.href,title:document.title||''})})()"
            evaluateJavascript(js) { raw ->
                runCatching {
                    val decoded = JSONTokener(raw ?: "null").nextValue() as? String ?: return@runCatching
                    val data = JSONObject(decoded)
                    val text = data.optString("text").trim()
                    if (text.isNotBlank()) {
                        onAttachSelection?.invoke(text, data.optString("url"), data.optString("title"))
                    }
                }
            }
            mode.finish()
            return true
        }

        override fun onDestroyActionMode(mode: android.view.ActionMode) = delegate.onDestroyActionMode(mode)
    }
}

class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var workspaceFrame: FrameLayout
    private lateinit var appWeb: WebView
    private lateinit var browserHost: FrameLayout
    private lateinit var address: EditText
    private lateinit var status: TextView
    private lateinit var sandbox: Spinner
    private val browserTabs = mutableListOf<WebView>()
    private var activeTab = 0
    private var bridgeConfigSeeded = false
    @Volatile private var appWebReady = false
    @Volatile private var firebaseHistoryAutoSyncUid: String? = null
    @Volatile private var firebaseHistoryRestoreUid: String? = null
    @Volatile private var firebaseHistoryRestoreAutoMode = false
    private val browserAgentHandler = Handler(Looper.getMainLooper())
    @Volatile private var activityDestroyed = false
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingWorkspaceTree = false
    private val prefs by lazy { getSharedPreferences("codespace", MODE_PRIVATE) }
    private val firebaseSecureRandom = SecureRandom()
    @Volatile private var firebasePairFinalizing = false
    private var firebasePairRequestListener: ListenerRegistration? = null
    private var firebaseDeviceListener: ListenerRegistration? = null
    private val firebaseHistoryBusy = AtomicBoolean(false)
    private val firebaseHistoryPendingAutoPayload = java.util.concurrent.atomic.AtomicReference<String?>(null)
    private val firebaseHistoryMaxBytes = 12L * 1024L * 1024L
    private val firebaseHistoryMaxCompressedBytes = 10L * 1024L * 1024L
    private val executor = Executors.newFixedThreadPool(4)
    // Dedicated, bounded pool for native bridge calls. A fixed pool backed by the
    // default unbounded queue can retain unlimited WebView requests when tools stall.
    // Keep the original 8-worker ceiling, but cap queued work and reject overload cleanly.
    private val bridgeExecutor = ThreadPoolExecutor(
        4, 8, 30L, TimeUnit.SECONDS,
        ArrayBlockingQueue<Runnable>(64),
        java.util.concurrent.ThreadFactory { task -> Thread(task, "codespace-native-bridge") },
        ThreadPoolExecutor.AbortPolicy()
    )
    private val pythonExecutor = Executors.newSingleThreadExecutor()
    private val pythonExecutionLock = Any()
    @Volatile private var pythonReady = false
    @Volatile private var pythonStartupError: String? = null

    // UWB Bridge
    private var uwbBridgeService: UWBBridgeService? = null
    private var uwbServiceBound = false
    private val uwbServiceConnection = object : android.content.ServiceConnection {
        override fun onServiceConnected(name: android.content.ComponentName, service: IBinder) {
            val binder = service as UWBBridgeService.UWBBinder
            uwbBridgeService = binder.getService()
            uwbServiceBound = true
            Log.i("MainActivity", "UWB Bridge Service connected")
            // If we have a SAF workspace AND we're in a remote mode, start the bridge
            if (hasSafWorkspace() && isRemoteMode() && uwbBridgeService != null) {
                startUWBBridgeForCurrentWorkspace()
            }
        }
        override fun onServiceDisconnected(name: android.content.ComponentName) {
            uwbBridgeService = null
            uwbServiceBound = false
        }
    }

    /** True if current sandbox mode is Render (1) or GitHub (2) */
    private fun isRemoteMode(): Boolean {
        val mode = prefs.getInt("sandbox_mode", 0).coerceIn(0, sandboxModes.lastIndex)
        return mode == 1 || mode == 2
    }
    private data class NativeTerminalSession(
        val id: String,
        val command: String,
        val cwd: String,
        val process: Process? = null,
        @Volatile var ptyFd: Int = -1,
        val ptyPid: Int = -1,
        val shell: String = "sh",
        val cols: Int = 80,
        val rows: Int = 24,
        val envKeys: String = "",
        val startedAt: Long = System.currentTimeMillis(),
        val output: StringBuilder = StringBuilder(),
        val stdout: StringBuilder = StringBuilder(),
        val stderr: StringBuilder = StringBuilder(),
        var baseOffset: Int = 0,
        @Volatile var exited: Boolean = false,
        @Volatile var exitCode: Int? = null
    )
    private val nativeTerminals = ConcurrentHashMap<String, NativeTerminalSession>()
    // SAF sync-out is expensive (provider enumeration + hashing). Run it only after a
    // terminal has actually changed the mirror, and never on every status poll.
    private val safExecutionSyncNeeded = AtomicBoolean(false)
    private val safExecutionSyncInFlight = AtomicBoolean(false)
    @Volatile private var safExecutionSyncLastAttemptMs = 0L
    private val openCodeMcpPending = ConcurrentHashMap<String, java.util.concurrent.CompletableFuture<String>>()
    /** SAF tree identity is captured per MCP process so workspace switching cannot redirect its export. */
    private val safMcpWorkspaceBindings = ConcurrentHashMap<String, Pair<String, String>>()
    private val nativeHttpJobs = ConcurrentHashMap<String, HttpURLConnection>()
    private val nativeHttpCancelled = ConcurrentHashMap<String, AtomicBoolean>()
    /** Single controlled supervisor/client for the real AntiGem OpenCode bridge. */
    private val antiGemBridge by lazy { AndroidAntiGemOpenCodeBridge.get(this) }
    private val browserConsoleEvents = java.util.Collections.synchronizedList(mutableListOf<JSONObject>())
    private val browserNetworkEvents = java.util.Collections.synchronizedList(mutableListOf<JSONObject>())
    private val browserCdpNetworkRows = ConcurrentHashMap<String, JSONObject>()
    private val browserNetworkSequence = java.util.concurrent.atomic.AtomicLong(0)
    private val browserConsoleSequence = java.util.concurrent.atomic.AtomicLong(0)
    @Volatile private var browserNetworkCursor = 0L
    @Volatile private var browserConsoleCursor = 0L
    private val appWorkspaceRoot by lazy { File(filesDir, "workspace").apply { mkdirs() } }
    /** The active Local workspace root: the app-private default, or a folder the user picked on shared storage. */
    private val localRoot: File get() = if (hasSafWorkspace())
        AndroidSafExecutionWorkspace.root(this, workspaceIdentity())
    else customWorkspaceDir() ?: appWorkspaceRoot
    private fun nativeToolHome(): File {
        val home = AndroidNativeToolHome.ensure(this).home
        runCatching { AndroidInstalledTools.migrateLegacy(home, localRoot) }
        return home
    }
    private fun customWorkspaceDir(): File? =
        prefs.getString("workspace_dir", "")?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isDirectory }
    private fun usesDeviceStorageWorkspace(): Boolean = customWorkspaceDir() != null
    private val renderBase get() = prefs.getString("render_url", "")!!.trim().trimEnd('/')
    private val renderToken get() = (prefs.getString("render_token", "") ?: "").trim()
    private val renderCredentialsPresent get() = renderBase.startsWith("https://") && renderToken.isNotBlank()
    private val renderConfigured get() = renderCredentialsPresent && prefs.getBoolean("render_verified", true)
    private val githubBase get() = prefs.getString("github_url", "")!!.trim().trimEnd('/')
    private val githubToken get() = (prefs.getString("github_token", "") ?: "").trim()
    private val githubCredentialsPresent get() = githubBase.startsWith("https://") && githubToken.isNotBlank()
    private val githubConfigured get() = githubCredentialsPresent && prefs.getBoolean("github_verified", true)
    // 0 = Local, 1 = Render, 2 = GitHub Codespace. Auto is intentionally gone: a sandbox
    // provider must be explicit so the header never claims a remote that is not connected.
    private val sandboxModes = listOf("Local", "Render", "GitHub")
    private var syncingSandboxSpinner = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { AndroidNativeToolHome.ensure(this) }
            .onFailure { CrashLog.write(this, "startup", "Native tool home init failed: ${it.message}") }
        CrashLog.write(this, "startup", "MainActivity.onCreate begin")
        // v47.5: the background AI service needs the notification visible on Android 13+.
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            runCatching { requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 31855) }
        }

        // Phase 14: reconcile terminal metadata left by a previous app process before the UI loads.
        Thread { runCatching { phase14ReconcileTerminals() } }.apply { isDaemon = true; name = "codespace-phase14-reconcile" }.start()

        // Start Python initialization on background thread to avoid ANR on slow devices
        pythonExecutor.execute {
            try {
                if (!Python.isStarted()) Python.start(AndroidPlatform(this@MainActivity))
                pythonReady = true
                CrashLog.write(this@MainActivity, "startup", "Python available")
            } catch (t: Throwable) {
                pythonStartupError = (t.message ?: t.javaClass.simpleName).take(500)
                CrashLog.write(this@MainActivity, "startup", "Python start failed: ${android.util.Log.getStackTraceString(t).take(4000)}")
            }
        }
        
        try {
            CookieManager.getInstance().setAcceptCookie(true)
            WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
            CrashLog.write(this, "startup", "buildShell begin")
            buildShell()
            CrashLog.write(this, "startup", "buildShell done; loading UI")
            appWeb.loadUrl("file:///android_asset/codespace-web/index.html")
            restoreBrowserTabs()
            restoreFirebasePairingState()
            CrashLog.write(this, "startup", "onCreate complete")
        } catch (t: Throwable) {
            CrashLog.write(this, "startup", "CRASH during onCreate: ${android.util.Log.getStackTraceString(t).take(20000)}")
            showStartupFailure(t)
        }
    }

    private fun showStartupFailure(error: Throwable) {
        val details = android.util.Log.getStackTraceString(error)
        runCatching {
            val view = TextView(this).apply {
                text = "CodeSpace could not start.\n\n$details"
                setTextColor(0xFFFF6B6B.toInt())
                setBackgroundColor(0xFF10131A.toInt())
                textSize = 11f
                setPadding(24, 72, 24, 24)
                setTextIsSelectable(true)
            }
            setContentView(view)
        }
    }

    // Keep Android's native selection handles while adding an explicit Attach to chat action.
    private fun installSelectionActionMode(web: WebView) {
        (web as? SelectionActionWebView)?.onAttachSelection = { text, url, title ->
            attachBrowserSelection(text, url, title)
        }
    }

    private fun newWebView(): WebView = SelectionActionWebView(this).apply webApply@ {
        installSelectionActionMode(this)
        // Keep native touch scrolling and Android's standard selection handles/context actions.
        isVerticalScrollBarEnabled = true
        isHorizontalScrollBarEnabled = true
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        isNestedScrollingEnabled = true
        setBackgroundColor(0xFFFFFFFF.toInt())
        setOnCreateContextMenuListener { menu, view, _ ->
            val web = view as? WebView ?: return@setOnCreateContextMenuListener
            val hit = web.hitTestResult ?: return@setOnCreateContextMenuListener
            val hitUrl = hit.extra.orEmpty()
            if (hitUrl.isBlank()) return@setOnCreateContextMenuListener
            val isImage = hit.type == WebView.HitTestResult.IMAGE_TYPE || hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
            val isLink = hit.type == WebView.HitTestResult.ANCHOR_TYPE || hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE
            if (!isImage && !isLink) return@setOnCreateContextMenuListener
            menu.setHeaderTitle(if (isImage) "Image" else "Link")
            menu.add("Attach to chat").setOnMenuItemClickListener {
                val payload = JSONObject().put("kind", if (isImage) "image" else "link")
                    .put("url", hitUrl).put("text", hitUrl)
                    .put("page", JSONObject().put("url", web.url ?: "").put("title", web.title ?: ""))
                attachBrowserElement(payload); true
            }
            menu.add("Copy address").setOnMenuItemClickListener { copyToClipboard(hitUrl); true }
            if (isImage) menu.add("Open image").setOnMenuItemClickListener { web.loadUrl(hitUrl); true }
        }
        settings.javaScriptEnabled = true
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.loadsImagesAutomatically = true
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(false)
        settings.allowFileAccess = false
        settings.allowContentAccess = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.userAgentString = settings.userAgentString
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                recordBrowserNetwork(view, request.method, request.url.toString(), request.isForMainFrame, null, null, 0)
                return super.shouldInterceptRequest(view, request)
            }
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                recordBrowserNetwork(view, request.method, request.url.toString(), request.isForMainFrame, errorResponse.statusCode, "HTTP ${errorResponse.statusCode}", 0)
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                recordBrowserNetwork(view, request.method, request.url.toString(), request.isForMainFrame, null, error.description?.toString()?.take(300), 0)
                if (request.isForMainFrame && view === currentBrowser()) browserLoading = false
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme?.lowercase()
                if (scheme != "https" && scheme != "http") return true
                return false
            }
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                if (view === currentBrowser()) {
                    browserLoading = true; browserLoadGeneration++
                    lastBrowserUrl = url ?: ""; lastBrowserVisible = browserHost.visibility == View.VISIBLE
                    address.setText(url ?: ""); status.text = "Loading"; updateBrowserUi(url.orEmpty(), view.title.orEmpty(), true)
                }
            }
            override fun onPageFinished(view: WebView, url: String?) {
                installBrowserNetworkProbe(view)
                if (view === currentBrowser()) {
                    browserLoading = false
                    lastBrowserUrl = url ?: ""; lastBrowserVisible = browserHost.visibility == View.VISIBLE
                    address.setText(url ?: ""); status.text = "Ready"; updateBrowserUi(url.orEmpty(), view.title.orEmpty(), false)
                }
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                val text = message.message()
                if (text.startsWith("__CODESPACE_NET__")) {
                    try {
                        val row = JSONObject(text.removePrefix("__CODESPACE_NET__"))
                        recordBrowserNetwork(this@webApply, row.optString("method", "GET"), row.optString("url", ""), false,
                            row.optInt("status", 0).takeIf { it in 0..599 }, row.optString("error", "").ifBlank { null }, row.optInt("durationMs", 0))
                    } catch (_: Exception) { }
                    return true
                }
                // CDP Runtime/Log events provide the same messages while attached. Keep
                // WebChromeClient as the fallback only to avoid duplicate console entries.
                if (!AndroidWebViewCdp.isConnectedTo(this@webApply)) {
                    val row = JSONObject().put("level", message.messageLevel().name.lowercase()).put("message", text.take(2000))
                        .put("source", message.sourceId().take(1000)).put("line", message.lineNumber())
                        .put("time", System.currentTimeMillis()).put("seq", browserConsoleSequence.incrementAndGet())
                    synchronized(browserConsoleEvents) { browserConsoleEvents.add(row); while (browserConsoleEvents.size > 300) browserConsoleEvents.removeAt(0) }
                }
                return true
            }
            override fun onShowFileChooser(webView: WebView?, callback: ValueCallback<Array<Uri>>?, params: FileChooserParams?): Boolean {
                fileCallback?.onReceiveValue(null); fileCallback = callback
                val intent = params?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).setType("*/*")
                intent.addCategory(Intent.CATEGORY_OPENABLE)
                if (params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                startActivityForResult(Intent.createChooser(intent, "Choose file"), REQ_FILE)
                return true
            }
            override fun onPermissionRequest(request: PermissionRequest?) {
                // Websites do not receive camera/microphone permissions automatically.
                request?.deny()
            }
        }
        setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = mimeType ?: "application/octet-stream"
                putExtra(Intent.EXTRA_TITLE, URLUtil.guessFileName(url, contentDisposition, mimeType))
            }
            pendingDownloadUrl = url
            try {
                startActivityForResult(intent, REQ_SAVE)
            } catch (e: Exception) {
                pendingDownloadUrl = null
                status.text = "Could not open save location: ${e.message ?: "file picker unavailable"}"
            }
        }
    }

    private fun safeDiagnosticUrl(raw: String): String = AndroidWebViewCdp.sanitizeUrl(raw)

    private fun recordBrowserNetwork(web: WebView, method: String, rawUrl: String, mainFrame: Boolean, statusCode: Int?, error: String?, durationMs: Int) {
        // CDP is authoritative for its attached WebView. Other tabs retain the fallback.
        if (AndroidWebViewCdp.isConnectedTo(web)) return
        if (!(rawUrl.startsWith("https://", true) || rawUrl.startsWith("http://", true))) return
        val row = JSONObject().put("method", method.take(16)).put("url", safeDiagnosticUrl(rawUrl)).put("mainFrame", mainFrame)
            .put("time", System.currentTimeMillis()).put("seq", browserNetworkSequence.incrementAndGet())
            .put("durationMs", durationMs.coerceAtLeast(0))
        if (statusCode != null) row.put("status", statusCode)
        if (!error.isNullOrBlank()) row.put("error", error.take(300))
        synchronized(browserNetworkEvents) { browserNetworkEvents.add(row); while (browserNetworkEvents.size > 500) browserNetworkEvents.removeAt(0) }
    }

    private fun installBrowserNetworkProbe(web: WebView) {
        val js = """(()=>{if(window.__codespaceNetProbe)return;window.__codespaceNetProbe=true;const send=(m,u,s,d,e)=>{try{console.debug('__CODESPACE_NET__'+JSON.stringify({method:String(m||'GET'),url:String(u||location.href),status:Number(s||0),durationMs:Math.min(300000,Number(d||0)),error:String(e||'')}))}catch(_){}};const f=window.fetch;if(f)window.fetch=function(...a){const q=a[0],u=typeof q==='string'?q:(q&&q.url)||location.href,m=(a[1]&&a[1].method)||(q&&q.method)||'GET',t=performance.now();return f.apply(this,a).then(r=>{send(m,u,r.status,performance.now()-t,'');return r},e=>{send(m,u,0,performance.now()-t,String(e));throw e})};const xo=XMLHttpRequest.prototype.open,xs=XMLHttpRequest.prototype.send;XMLHttpRequest.prototype.open=function(m,u,...r){this.__csM=m;this.__csU=u;return xo.call(this,m,u,...r)};XMLHttpRequest.prototype.send=function(...a){const t=performance.now();this.addEventListener('loadend',()=>send(this.__csM,this.__csU,this.status,performance.now()-t,this.status>=400?'HTTP '+this.status:(this.status?'':'XHR failed')),{once:true});return xs.apply(this,a)}})()"""
        runOnUiThread { try { if (web.isAttachedToWindow) web.evaluateJavascript(js, null) } catch (_: Exception) { } }
    }

    private fun browserDiagnostics(args: JSONObject): JSONObject {
        val network = JSONArray(); val console = JSONArray()
        // Drain native Chromium CDP events when the user has explicitly connected DevTools.
        val cdpBatch = runCatching { AndroidWebViewCdp.drain(350, includeBodies = args.optBoolean("include_bodies", false)) }.getOrNull()
        val cdpEvents = cdpBatch?.optJSONArray("events") ?: JSONArray()
        for (i in 0 until cdpEvents.length()) {
            val event = cdpEvents.optJSONObject(i) ?: continue
            val method = event.optString("method")
            val params = event.optJSONObject("params") ?: JSONObject()
            val req = params.optJSONObject("request") ?: JSONObject()
            val res = params.optJSONObject("response") ?: JSONObject()
            val record = event.optJSONObject("requestRecord") ?: JSONObject()
            if (method == "Network.requestWillBeSent" || method == "Network.responseReceived" || method == "Network.loadingFinished" || method == "Network.loadingFailed" || method.startsWith("Network.webSocket")) {
                val url = record.optString("url", req.optString("url", res.optString("url", params.optString("url", ""))))
                val requestId = record.optString("requestId", params.optString("requestId", ""))
                val existing = if (requestId.isNotBlank()) browserCdpNetworkRows[requestId] else null
                val row = existing ?: JSONObject().put("time", System.currentTimeMillis())
                    .put("seq", browserNetworkSequence.incrementAndGet()).put("source", "CDP")
                row.put("method", record.optString("method", req.optString("method", row.optString("method", "GET"))))
                    .put("url", safeDiagnosticUrl(url.ifBlank { row.optString("url", "") }))
                    .put("type", params.optString("type", if (method.startsWith("Network.webSocket")) "WebSocket" else row.optString("type", "Network")))
                    .put("cdpMethod", method)
                if (requestId.isNotBlank()) row.put("requestId", requestId)
                if (record.has("status")) row.put("status", record.optInt("status")) else if (res.has("status")) row.put("status", res.optInt("status"))
                if (record.has("requestHeaders")) row.put("requestHeaders", record.optJSONObject("requestHeaders"))
                if (record.has("responseHeaders")) row.put("responseHeaders", record.optJSONObject("responseHeaders"))
                if (record.has("postData")) row.put("requestBody", record.optString("postData").take(64 * 1024))
                if (record.has("responseBody")) row.put("responseBody", record.optString("responseBody").take(512 * 1024))
                if (record.has("responseBodyOmitted")) row.put("responseBodyOmitted", record.optString("responseBodyOmitted"))
                if (record.has("error")) row.put("error", record.optString("error"))
                if (method.startsWith("Network.webSocket")) {
                    row.put("webSocket", true)
                    val handshakeRequest = params.optJSONObject("request") ?: JSONObject()
                    val handshakeResponse = params.optJSONObject("response") ?: JSONObject()
                    if (handshakeRequest.has("headers")) row.put("requestHeaders", handshakeRequest.optJSONObject("headers"))
                    if (handshakeResponse.has("headers")) row.put("responseHeaders", handshakeResponse.optJSONObject("headers"))
                    if (handshakeResponse.has("payloadData")) row.put("frame", handshakeResponse.optString("payloadData").take(64 * 1024))
                    if (handshakeResponse.has("opcode")) row.put("frameOpcode", handshakeResponse.optInt("opcode"))
                    if (handshakeResponse.has("mask")) row.put("frameMask", handshakeResponse.optBoolean("mask"))
                }
                if (requestId.isNotBlank()) {
                    browserCdpNetworkRows[requestId] = row
                    if (browserCdpNetworkRows.size > 1200) browserCdpNetworkRows.keys.firstOrNull()?.let { browserCdpNetworkRows.remove(it) }
                }
                if (existing == null) synchronized(browserNetworkEvents) { browserNetworkEvents.add(row); while (browserNetworkEvents.size > 1000) browserNetworkEvents.removeAt(0) }
            } else if (method == "Runtime.consoleAPICalled" || method == "Runtime.exceptionThrown" || method == "Log.entryAdded") {
                val message = if (method == "Runtime.consoleAPICalled") {
                    val parts = params.optJSONArray("args") ?: JSONArray()
                    (0 until parts.length()).mapNotNull { n -> parts.optJSONObject(n)?.let { it.optString("value", it.optString("description", "[object]")) } }.joinToString(" ")
                } else if (method == "Runtime.exceptionThrown") params.optJSONObject("exceptionDetails")?.optJSONObject("exception")?.optString("description", "JavaScript exception") ?: "JavaScript exception"
                else params.optJSONObject("entry")?.optString("text", "Browser log entry") ?: "Browser log entry"
                if (message.startsWith("__CODESPACE_NET__")) continue
                val row = JSONObject().put("level", params.optString("type", if (method == "Runtime.exceptionThrown") "error" else "log").lowercase())
                    .put("message", message.take(4000)).put("source", "CDP:${method}")
                    .put("time", System.currentTimeMillis()).put("seq", browserConsoleSequence.incrementAndGet())
                synchronized(browserConsoleEvents) { browserConsoleEvents.add(row); while (browserConsoleEvents.size > 600) browserConsoleEvents.removeAt(0) }
            }
        }
        synchronized(browserNetworkEvents) {
            val filter = args.optString("filter", "").lowercase()
            val failedOnly = args.optBoolean("failed_only", false)
            browserNetworkEvents.filter { row ->
                val url = row.optString("url", "").lowercase()
                (args.optBoolean("all", false) || row.optLong("seq", 0) > browserNetworkCursor) &&
                    (filter.isBlank() || url.contains(filter)) && (!failedOnly || row.optInt("status", 0) >= 400 || row.has("error"))
            }.takeLast(200).forEach { network.put(JSONObject(it.toString())) }
            browserNetworkCursor = maxOf(browserNetworkCursor, browserNetworkEvents.maxOfOrNull { it.optLong("seq", 0) } ?: 0L)
            if (args.optBoolean("clear", false)) { browserNetworkEvents.clear(); browserCdpNetworkRows.clear(); browserNetworkCursor = browserNetworkSequence.get() }
        }
        synchronized(browserConsoleEvents) {
            browserConsoleEvents.filter { args.optBoolean("all", false) || it.optLong("seq", 0) > browserConsoleCursor }.takeLast(200).forEach { console.put(JSONObject(it.toString())) }
            browserConsoleCursor = maxOf(browserConsoleCursor, browserConsoleEvents.maxOfOrNull { it.optLong("seq", 0) } ?: 0L)
            if (args.optBoolean("clear", false)) { browserConsoleEvents.clear(); browserConsoleCursor = browserConsoleSequence.get() }
        }
        return JSONObject().put("ok", true).put("url", safeDiagnosticUrl(lastBrowserUrl)).put("network", network).put("console", console)
            .put("cdp", cdpBatch?.optBoolean("connected", false) ?: false)
            .put("cdpTargetUrl", AndroidWebViewCdp.status().optString("url"))
            .put("networkCapture", if (cdpBatch?.optBoolean("connected", false) == true) "Chrome DevTools Protocol for the attached tab; WebView/fetch/XHR fallback for other tabs. Request/response bodies and WebSocket frame payloads are opt-in and bounded" else "fetch/XHR and WebView callbacks only; connect browser_devtools first for CDP headers, bodies and WebSocket events")
    }

    private fun browserUpload(args: JSONObject): JSONObject {
        val selector = args.optString("selector", "input[type=file]").ifBlank { "input[type=file]" }
        require(selector.length <= 1000 && !selector.contains('\u0000')) { "Invalid file-input selector" }
        val files = args.optJSONArray("files") ?: JSONArray()
        require(files.length() in 1..10) { "Choose between 1 and 10 workspace files" }

        val browserRef = AtomicReference<WebView?>()
        val selectedLatch = CountDownLatch(1)
        runOnUiThread { browserRef.set(currentBrowser()); selectedLatch.countDown() }
        require(selectedLatch.await(2, TimeUnit.SECONDS)) { "Could not resolve the active browser tab for upload" }
        val uploadWeb = browserRef.get() ?: throw IllegalStateException("Open a browser page before uploading files")
        val uploadId = UUID.randomUUID().toString().replace("-", "")
        val idJs = JSONObject.quote(uploadId)
        val selectorJs = JSONObject.quote(selector)
        fun evalTrue(script: String, label: String) {
            val value = browserEvaluateOn(uploadWeb, script, 8000).trim()
            require(value == "true") { "$label failed; the page may have navigated or rejected the upload transfer" }
        }
        val init = "(()=>{window.__csUploadSessions=window.__csUploadSessions||Object.create(null);window.__csUploadSessions[$idJs]={selector:$selectorJs,files:[]};return true})()"
        var completed = false
        try {
            evalTrue(init, "Browser upload initialization")
            var total = 0L
            val chunkBytes = 32 * 1024 // Base64 plus script wrapper stays comfortably below browserEvaluate's 64 KB limit.
            for (i in 0 until files.length()) {
                val rel = files.optString(i, "")
                require(rel.isNotBlank() && !rel.startsWith("/") && !rel.contains('\u0000')) { "Invalid workspace-relative file path" }
                val name: String
                val input: InputStream
                if (hasSafWorkspace()) {
                    val doc = safDocument(rel)
                    require(doc.isFile) { "Upload target is not a file: $rel" }
                    require(doc.length() <= 0L || doc.length() <= 10L * 1024L * 1024L) { "Each browser upload file is limited to 10 MB" }
                    name = doc.name ?: rel.substringAfterLast('/')
                    input = contentResolver.openInputStream(doc.uri) ?: throw IllegalStateException("Cannot read workspace file: $rel")
                } else {
                    val file = safeFile(rel).canonicalFile
                    require(file.isFile && file.path.startsWith(localRoot.canonicalPath + File.separator)) { "Upload file is outside the Local workspace or is not a file: $rel" }
                    require(file.length() <= 10L * 1024L * 1024L) { "Each browser upload file is limited to 10 MB" }
                    name = file.name
                    input = FileInputStream(file)
                }
                val mime = URLConnection.guessContentTypeFromName(name) ?: "application/octet-stream"
                val meta = "(()=>{const s=window.__csUploadSessions?.[$idJs];if(!s)return false;s.files.push({name:${JSONObject.quote(name)},type:${JSONObject.quote(mime)},size:0,chunks:[]});return true})()"
                evalTrue(meta, "Browser upload file preparation")
                var count = 0
                input.use { source ->
                    val buffer = ByteArray(chunkBytes)
                    while (true) {
                        val n = source.read(buffer)
                        if (n < 0) break
                        if (n == 0) continue
                        count += n
                        total += n
                        require(count <= 10 * 1024 * 1024) { "Each browser upload file is limited to 10 MB" }
                        require(total <= 20L * 1024L * 1024L) { "Combined browser upload is limited to 20 MB" }
                        val chunk = Base64.encodeToString(buffer, 0, n, Base64.NO_WRAP)
                        val append = "(()=>{const f=window.__csUploadSessions?.[$idJs]?.files?.[$i];if(!f)return false;f.chunks.push(${JSONObject.quote(chunk)});return true})()"
                        evalTrue(append, "Browser upload chunk transfer")
                    }
                }
                val setSize = "(()=>{const f=window.__csUploadSessions?.[$idJs]?.files?.[$i];if(!f)return false;f.size=$count;return true})()"
                evalTrue(setSize, "Browser upload file finalization")
            }

            val finish = """(()=>{const id=$idJs;const sessions=window.__csUploadSessions;const s=sessions&&sessions[id];try{if(!s)return JSON.stringify({ok:false,error:'Upload session expired'});const e=document.querySelector(s.selector);if(!e||e.type!=='file')return JSON.stringify({ok:false,error:'File input not found'});const dt=new DataTransfer();for(const f of s.files){let size=0;const parts=[];for(let ci=0;ci<f.chunks.length;ci++){const chunk=f.chunks[ci];f.chunks[ci]=null;const bin=atob(chunk),bytes=new Uint8Array(bin.length);for(let j=0;j<bin.length;j++)bytes[j]=bin.charCodeAt(j);size+=bytes.length;parts.push(bytes)}if(size!==f.size)throw new Error('Transferred file size mismatch');f.chunks.length=0;dt.items.add(new File(parts,f.name,{type:f.type,lastModified:Date.now()}))}e.files=dt.files;e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));return JSON.stringify({ok:true,url:location.href,uploaded:[...e.files].map(x=>({name:x.name,size:x.size,type:x.type})),count:e.files.length})}catch(x){return JSON.stringify({ok:false,error:String(x).slice(0,400)})}finally{if(sessions)delete sessions[id];if(sessions&&Object.keys(sessions).length===0)delete window.__csUploadSessions}})()"""
            val result = browserAgentParse(browserEvaluateOn(uploadWeb, finish, 15000))
            require(result.optBoolean("ok")) { result.optString("error", "Browser file upload failed") }
            completed = true
            return result
        } finally {
            if (!completed) {
                val cleanup = "(()=>{if(window.__csUploadSessions){delete window.__csUploadSessions[$idJs];if(Object.keys(window.__csUploadSessions).length===0)delete window.__csUploadSessions}return true})()"
                runCatching { browserEvaluateOn(uploadWeb, cleanup, 2000) }
            }
        }
    }

    private var pendingDownloadUrl: String? = null

    private fun buildShell() {
        // Android starts in the actual CodeSpace IDE. The standalone browser remains an
        // internal browser surface and is never the app's home screen.
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF10131A.toInt())
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(8, 2, 8, 2)
        }
        val brand = TextView(this).apply {
            text = "CodeSpace"
            setTextColor(-1)
            textSize = 13.5f
            setPadding(2, 0, 8, 0)
        }
        sandbox = Spinner(this).apply {
            adapter = object : ArrayAdapter<String>(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, sandboxModes) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val view = super.getView(position, convertView, parent)
                    (view as? TextView)?.apply { textSize = 10f; setPadding(2, 0, 2, 0) }
                    return view
                }
                override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val view = super.getDropDownView(position, convertView, parent)
                    (view as? TextView)?.apply { textSize = 11.5f; setPadding(10, 5, 10, 5) }
                    return view
                }
            }
            // A saved remote mode without verified URL/token must not strand the app on
            // the Local adapter while the header claims that server is active.
            val storedMode = prefs.getInt("sandbox_mode", 0).coerceIn(0, sandboxModes.lastIndex)
            val initialMode = when {
                storedMode == 1 && !renderConfigured -> 0
                storedMode == 2 && !githubConfigured -> 0
                else -> storedMode
            }
            if (initialMode != storedMode) prefs.edit().putInt("sandbox_mode", initialMode).apply()
            setSelection(initialMode)
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
                override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    if (syncingSandboxSpinner) return
                    // A remote provider needs a URL and token; ask for them instead of
                    // switching to a blank bridge.
                    if (!applySandboxMode(pos, syncSpinner = false)) {
                        syncingSandboxSpinner = true
                        setSelection(prefs.getInt("sandbox_mode", 0).coerceIn(0, sandboxModes.lastIndex))
                        syncingSandboxSpinner = false
                        openProviderDialogSoon(pos)
                    }
                }
            }
        }
        header.addView(brand)
        header.addView(sandbox, LinearLayout.LayoutParams(0, 22, 0.5f))
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // Retained as the native browser's internal address state; the visible address bar
        // is rendered by the CodeSpace Browser panel inside the IDE.
        address = EditText(this).apply { setSingleLine(true) }

        workspaceFrame = FrameLayout(this).apply { clipChildren = true }
        browserHost = FrameLayout(this).apply {
            setBackgroundColor(0xFFFFFFFF.toInt())
            elevation = 8f
            visibility = View.GONE
            isClickable = true
            clipChildren = true
        }

        appWeb = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            // HTML file inputs return user-granted content:// URIs. Keep file:// access off,
            // but permit WebView to read the selected content URI for chat attachments.
            settings.allowContentAccess = true
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            addJavascriptInterface(NativeAgentBridge(), "CodeSpaceNative")
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    val level = message.messageLevel()
                    val text = message.message()
                    if (level == ConsoleMessage.MessageLevel.ERROR || text.contains("Uncaught", true)) {
                        CrashLog.write(this@MainActivity, "web-console",
                            "${level.name}: ${text.take(4000)} (${message.sourceId().take(600)}:${message.lineNumber()})")
                    }
                    return false
                }

                // The IDE/chat runs in appWeb (not the separate in-app browser WebView).
                // Without this callback, HTML file inputs look clickable but Android never
                // opens a document picker when the user taps the composer's + button.
                override fun onShowFileChooser(
                    webView: WebView?,
                    callback: ValueCallback<Array<Uri>>?,
                    params: WebChromeClient.FileChooserParams?
                ): Boolean {
                    fileCallback?.onReceiveValue(null)
                    fileCallback = callback
                    val intent = try {
                        params?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).setType("*/*")
                    } catch (_: Exception) {
                        Intent(Intent.ACTION_GET_CONTENT).setType("*/*")
                    }
                    intent.addCategory(Intent.CATEGORY_OPENABLE)
                    if (params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                    return try {
                        startActivityForResult(Intent.createChooser(intent, "Attach files"), REQ_FILE)
                        true
                    } catch (e: Exception) {
                        fileCallback?.onReceiveValue(null)
                        fileCallback = null
                        status.text = "Could not open file picker: ${e.message ?: "Unknown error"}"
                        CrashLog.write(this@MainActivity, "file-picker", "Could not launch attachment picker: ${e.message}")
                        false
                    }
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    if (view === appWeb) {
                        appWebReady = true
                        if (!bridgeConfigSeeded) {
                            bridgeConfigSeeded = true
                            syncBridgeConfig(true)
                        }
                        startFirebaseHistoryAutoSync()
                    }
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url.toString()
                    if (u.startsWith("file:///android_asset/")) return false
                    navigate(u)
                    return true
                }
            }
        }
        workspaceFrame.addView(appWeb, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        workspaceFrame.addView(browserHost, FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT))
        root.addView(workspaceFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        status = TextView(this).apply {
            text = "CodeSpace ready"
            setTextColor(0xFF9AA4B2.toInt())
            textSize = 9f
            setPadding(8, 1, 8, 2)
        }
        root.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)
        appWeb.visibility = View.VISIBLE
        browserHost.visibility = View.GONE
    }

    private fun setAndroidBrowserBounds(x: Int, y: Int, width: Int, height: Int, visible: Boolean) {
        runOnUiThread {
            if (!::browserHost.isInitialized || !::workspaceFrame.isInitialized) return@runOnUiThread
            if (!visible || width < 2 || height < 2 || currentBrowser() == null) {
                lastBrowserVisible = false
                browserHost.visibility = View.GONE
                return@runOnUiThread
            }
            lastBrowserVisible = true
            val density = resources.displayMetrics.density.coerceAtLeast(1f)
            // The JS rectangle is in WebView CSS pixels. Convert it to this view's
            // pixels and clamp it to the workspace so a stale/oversized rect can never
            // draw the native page over the chat, terminal or Android header.
            val frameW = workspaceFrame.width.takeIf { it > 0 }
            val frameH = workspaceFrame.height.takeIf { it > 0 }
            var left = (x * density).toInt().coerceAtLeast(0)
            var top = (y * density).toInt().coerceAtLeast(0)
            if (frameW != null) left = left.coerceAtMost((frameW - 1).coerceAtLeast(0))
            if (frameH != null) top = top.coerceAtMost((frameH - 1).coerceAtLeast(0))
            var w = (width * density).toInt().coerceAtLeast(1)
            var h = (height * density).toInt().coerceAtLeast(1)
            if (frameW != null) w = w.coerceAtMost((frameW - left).coerceAtLeast(0))
            if (frameH != null) h = h.coerceAtMost((frameH - top).coerceAtLeast(0))
            if (w < 2 || h < 2) {
                lastBrowserVisible = false
                browserHost.visibility = View.GONE
                return@runOnUiThread
            }
            val params = (browserHost.layoutParams as? FrameLayout.LayoutParams)
                ?: FrameLayout.LayoutParams(w, h, Gravity.TOP or Gravity.LEFT)
            params.width = w
            params.height = h
            params.leftMargin = left
            params.topMargin = top
            browserHost.layoutParams = params
            browserHost.visibility = View.VISIBLE
            browserHost.bringToFront()
        }
    }

    private fun updateBrowserUi(url: String, title: String, loading: Boolean) {
        if (!::appWeb.isInitialized) return
        val u = JSONObject.quote(url)
        val t = JSONObject.quote(title)
        val state = if (loading) "Native Android browser · loading" else "Native Android browser · page loaded"
        val st = JSONObject.quote(state)
        val secure = JSONObject.quote(if (url.startsWith("https:")) "🔒" else "ⓘ")
        appWeb.evaluateJavascript("(()=>{const a=document.getElementById('bAddr'),t=document.getElementById('bTabTitle'),i=document.getElementById('bInfo'),s=document.getElementById('bStreamStatus'),e=document.getElementById('bEmpty'),q=document.getElementById('bSecureIcon');if(a&&document.activeElement!==a)a.value=$u;if(q)q.textContent=$secure;if(t)t.textContent=$t||'Website';if(i)i.textContent=($t?$t+' · ':'')+$u;if(s)s.textContent=$st;if(e)e.hidden=true})()", null)
    }

    private fun copyToClipboard(value: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("CodeSpace", value))
        status.text = "Copied to clipboard"
    }

    private fun attachEditorCodeSelection(text: String) {
        if (!::appWeb.isInitialized) return
        val encoded = JSONObject.quote(text.take(30000))
        appWeb.evaluateJavascript("if(window.CodeSpaceReceiveEditorSelection)window.CodeSpaceReceiveEditorSelection($encoded)", null)
    }

    private fun attachBrowserSelection(text: String, pageUrl: String, pageTitle: String) {
        val payload = JSONObject().put("kind", "selection").put("text", text.take(30000))
            .put("page", JSONObject().put("url", pageUrl).put("title", pageTitle))
        attachBrowserElement(payload)
    }

    private fun attachBrowserElement(payload: JSONObject) {
        runOnUiThread {
            if (!::appWeb.isInitialized) return@runOnUiThread
            val encoded = JSONObject.quote(payload.toString())
            appWeb.evaluateJavascript("(()=>{try{const p=JSON.parse($encoded);if(window.CodeSpaceReceiveBrowserAttachment)window.CodeSpaceReceiveBrowserAttachment(p);return true}catch(e){return false}})()", null)
            status.text = "Browser content attached to chat"
        }
    }

    private fun currentBrowser(): WebView? = browserTabs.getOrNull(activeTab)

    /**
     * Break Activity/listener references before destroying a WebView. WebViewClient,
     * WebChromeClient and the selection/context-menu callbacks are Activity-owned here;
     * leaving them installed can keep the Activity reachable after a tab is closed.
     */
    private fun releaseWebView(web: WebView, javascriptInterfaceName: String? = null) {
        (web as? SelectionActionWebView)?.onAttachSelection = null
        web.setOnCreateContextMenuListener(null)
        if (!javascriptInterfaceName.isNullOrBlank()) {
            runCatching { web.removeJavascriptInterface(javascriptInterfaceName) }
        }
        (web.parent as? ViewGroup)?.removeView(web)
        runCatching { web.stopLoading() }
        runCatching { web.setWebChromeClient(null) }
        // Replace the Activity-capturing client with a neutral instance before destroy.
        runCatching { web.webViewClient = WebViewClient() }
        runCatching { web.removeAllViews() }
        runCatching { web.destroy() }
    }

    private fun navigate(raw: String) {
        val value = raw.trim(); if (value.isEmpty()) return
        val url = if (value.matches(Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*"))) value else if (value.contains('.') && !value.contains(' ')) "https://$value" else "https://www.google.com/search?q=" + Uri.encode(value)
        if (!url.startsWith("https://") && !url.startsWith("http://")) { status.text = "Only HTTP(S) pages are supported"; return }
        lastBrowserUrl = url
        val web = currentBrowser()
        if (web == null) addBrowserTab(url) else web.loadUrl(url)
    }
    /** Detach CDP away from the UI thread; connect/disconnect serialize around socket handshakes. */
    private fun disconnectBrowserCdpAsync() {
        Thread({
            AndroidWebViewCdp.disconnect()
            runOnUiThread {
                // A new CDP connection may have been opened while this close worker waited
                // for an in-flight connect/disconnect lock. Do not disable debugging under it.
                if (!AndroidWebViewCdp.isConnected()) WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
            }
        }, "codespace-cdp-close").apply { isDaemon = true; start() }
    }

    /** Destroy every native browser tab so the agent no longer sees a page after the user closes it. */
    private fun closeAllBrowserTabs() {
        runOnUiThread {
            if (AndroidWebViewCdp.isConnected()) disconnectBrowserCdpAsync()
            browserTabs.toList().forEach { w -> releaseWebView(w) }
            browserTabs.clear(); activeTab = -1
            lastBrowserUrl = ""; lastBrowserVisible = false
            prefs.edit().remove("browser_tabs").remove("browser_active_tab").apply()
            if (::browserHost.isInitialized) browserHost.visibility = View.GONE
            if (::address.isInitialized) address.setText("")
            updateTabBar()
            status.text = "Browser closed"
        }
    }
    private fun addBrowserTab(url: String) {
        if (browserTabs.size >= 8) { status.text = "Maximum 8 browser tabs"; return }
        val web = newWebView(); browserTabs.add(web); activeTab = browserTabs.lastIndex
        browserHost.addView(web, FrameLayout.LayoutParams(-1, -1)); showTab(activeTab); web.loadUrl(url)
        updateTabBar(); saveBrowserTabs()
    }
    private fun showTab(index: Int) {
        if (index !in browserTabs.indices) return
        val nextWeb = browserTabs[index]
        activeTab = index
        browserLoading = false; browserLoadGeneration++
        browserTabs.forEachIndexed { i, w ->
            if (i == index) {
                runCatching { w.onResume() }
                w.visibility = View.VISIBLE
            } else {
                w.visibility = View.GONE
                runCatching { w.onPause() }
            }
        }
        address.setText(currentBrowser()?.url ?: ""); updateTabBar(); saveBrowserTabs()
    }
    private fun restoreBrowserTabs() {
        val raw = prefs.getString("browser_tabs", "") ?: ""
        val urls = try { val a = org.json.JSONArray(raw); (0 until a.length()).mapNotNull { a.optString(it).takeIf { u -> u.startsWith("https://") || u.startsWith("http://") } }.take(8) } catch (_: Exception) { emptyList() }
        if (urls.isEmpty()) addBrowserTab("about:blank") else {
            val savedActive = prefs.getInt("browser_active_tab", urls.lastIndex)
            urls.forEach { addBrowserTab(it) }
            showTab(savedActive.coerceIn(0, browserTabs.lastIndex))
        }
    }

    private fun saveBrowserTabs() {
        if (!::address.isInitialized) return
        val array = org.json.JSONArray()
        browserTabs.take(8).forEach { w -> array.put(w.url ?: "about:blank") }
        prefs.edit().putString("browser_tabs", array.toString()).putInt("browser_active_tab", activeTab.coerceAtLeast(0)).apply()
    }

    private fun updateTabBar() {
        // The refreshed layout has no native tab strip; the IDE renders tabs itself.
        val bar = root.findViewById<LinearLayout>(ID_TABBAR) ?: return
        bar.removeAllViews()
        browserTabs.forEachIndexed { i, w ->
            val label = (w.title ?: w.url ?: "Tab ${i+1}").take(18)
            val b = TextView(this).apply { text = if (i == activeTab) "● $label" else label; textSize = 11f; setTextColor(if (i == activeTab) 0xFFFFFFFF.toInt() else 0xFF9AA4B2.toInt()); setPadding(8, 6, 8, 6); setOnClickListener { showTab(i) }; setOnLongClickListener { if (browserTabs.size > 1) { releaseWebView(w); browserTabs.removeAt(i); activeTab = (activeTab.coerceAtMost(browserTabs.lastIndex)).coerceAtLeast(0); showTab(activeTab); saveBrowserTabs() }; true } }
            bar.addView(b)
        }
    }
    private fun showTabs() { val labels = browserTabs.mapIndexed { i, w -> "${i+1}. ${(w.title ?: w.url ?: "New tab").take(50)}" }.toTypedArray(); AlertDialogBuilder.show(this, "Browser tabs", labels) { showTab(it) } }

    private fun browserEvaluate(script: String, timeoutMs: Long = 8_000): String {
        require(script.length <= 64_000) { "Browser script exceeds 64 KB" }
        val latch = CountDownLatch(1)
        val result = AtomicReference<String>("null")
        runOnUiThread {
            val web = currentBrowser()
            if (web == null) { result.set("null"); latch.countDown() }
            else web.evaluateJavascript(script) { value -> result.set(value ?: "null"); latch.countDown() }
        }
        if (!latch.await(timeoutMs.coerceIn(500, 15_000), TimeUnit.MILLISECONDS)) throw java.util.concurrent.TimeoutException("Browser operation timed out")
        return result.get()
    }

    /** Evaluate against a captured WebView instance so a tab switch cannot redirect a multi-step operation. */
    private fun browserEvaluateOn(web: WebView, script: String, timeoutMs: Long = 8_000): String {
        require(script.length <= 64_000) { "Browser script exceeds 64 KB" }
        val latch = CountDownLatch(1)
        val result = AtomicReference<String>("null")
        runOnUiThread {
            try {
                web.evaluateJavascript(script) { value -> result.set(value ?: "null"); latch.countDown() }
            } catch (e: Exception) {
                result.set(JSONObject.quote("__CODESPACE_EVAL_ERROR__:${e.message ?: e.javaClass.simpleName}"))
                latch.countDown()
            }
        }
        if (!latch.await(timeoutMs.coerceIn(500, 15_000), TimeUnit.MILLISECONDS)) throw java.util.concurrent.TimeoutException("Browser operation timed out")
        val value = result.get()
        if (value.startsWith("\"__CODESPACE_EVAL_ERROR__:")) throw IllegalStateException(JSONTokener(value).nextValue().toString().removePrefix("__CODESPACE_EVAL_ERROR__:"))
        return value
    }

    private fun browserPageInfo(): JSONObject = browserAgentParse(browserEvaluate("JSON.stringify({ok:true,url:location.href,title:document.title,readyState:document.readyState,body:(document.body?.innerText||'').slice(0,12000)})"))

    /**
     * Wait for a real page transition instead of returning the previous page's DOM. The
     * JavaScript bridge is synchronous, so this is bounded and never waits for a whole
     * slow network load: after the timeout the caller gets a clear "still loading" result.
     */
    private fun waitForBrowserLoad(targetUrl: String, generationBefore: Long, timeoutMs: Long = 8_000): JSONObject {
        val started = android.os.SystemClock.uptimeMillis()
        val deadline = started + timeoutMs.coerceIn(500, 15_000)
        var last = JSONObject().put("ok", true).put("url", lastBrowserUrl.ifBlank { targetUrl }).put("title", "Loading")
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            val info = runCatching { browserPageInfo() }.getOrNull()
            if (info != null && info.optBoolean("ok", false)) {
                last = info
                val href = info.optString("url", "")
                val ready = info.optString("readyState", "")
                val navigated = browserLoadGeneration != generationBefore
                val elapsed = android.os.SystemClock.uptimeMillis() - started
                val sameTarget = href.isNotBlank() && href == targetUrl
                if (!browserLoading && href.isNotBlank() && href != "about:blank" &&
                    (ready == "interactive" || ready == "complete") &&
                    (navigated || (sameTarget && elapsed >= 350))) return info
            }
            try { Thread.sleep(120) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); break }
        }
        return last.put("ok", true).put("loading", true)
            .put("note", "Page is still loading; call browser_wait or browser_read again.")
    }

    private fun browserWaitForNavigation(generationBefore: Long, fallbackUrl: String, timeoutMs: Long = 6_000): JSONObject? {
        if (browserLoadGeneration == generationBefore && !browserLoading) {
            try { Thread.sleep(180) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); return null }
            if (browserLoadGeneration == generationBefore && !browserLoading) return null
        }
        return waitForBrowserLoad(fallbackUrl, generationBefore, timeoutMs)
    }

    private fun browserHistoryAction(action: String): JSONObject {
        val generation = browserLoadGeneration
        val available = AtomicBoolean(false)
        val latch = CountDownLatch(1)
        runOnUiThread {
            try {
                val web = currentBrowser()
                if (web != null) when (action) {
                    "back" -> { available.set(web.canGoBack()); if (available.get()) web.goBack() }
                    "forward" -> { available.set(web.canGoForward()); if (available.get()) web.goForward() }
                    "reload" -> {
                        val url = web.url.orEmpty()
                        if (url.isBlank() || url == "about:blank") available.set(false)
                        else { available.set(true); web.reload() }
                    }
                }
            } finally { latch.countDown() }
        }
        require(latch.await(2, TimeUnit.SECONDS)) { "The browser did not respond" }
        require(available.get()) {
            when (action) {
                "back" -> "There is no previous page in this browser tab"
                "forward" -> "There is no next page in this browser tab"
                else -> "Open a page before reloading it"
            }
        }
        return waitForBrowserLoad(lastBrowserUrl, generation)
    }

    /** Diagnostics reads synchronized snapshots and the local CDP socket; it must run off the UI thread. */
    private fun browserDiagnosticsOnWorker(args: JSONObject): JSONObject = browserDiagnostics(args)

    /* ---------- v47.5: reliable AI browser screenshots ---------- */
    private fun browserImageHasContent(dataUrl: String): Boolean {
        val raw = dataUrl.substringAfter("base64,", "")
        if (raw.length < 200) return false
        val bytes = try { Base64.decode(raw, Base64.NO_WRAP) } catch (_: Exception) { return false }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false
        return try {
            val w = bitmap.width; val h = bitmap.height
            if (w < 2 || h < 2) return false
            val step = Math.max(1, Math.min(w, h) / 48)
            var minL = 255; var maxL = 0
            var y = 0
            while (y < h) {
                var x = 0
                while (x < w) {
                    val c = bitmap.getPixel(x, y)
                    val lum = (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
                    if (lum < minL) minL = lum
                    if (lum > maxL) maxL = lum
                    x += step
                }
                y += step
            }
            // A white/black/flat frame has almost no luminance spread. Real pages always have some.
            maxL - minL >= 12
        } finally { bitmap.recycle() }
    }

    private fun ensureBrowserCdp(url: String): Boolean {
        val web = currentBrowser() ?: return false
        if (AndroidWebViewCdp.isConnectedTo(web)) return true
        WebView.setWebContentsDebuggingEnabled(true)
        repeat(6) {
            try { AndroidWebViewCdp.connect(url, web); return true } catch (_: Exception) { Thread.sleep(150) }
        }
        return false
    }

    private fun cdpBrowserScreenshot(url: String): JSONObject? {
        if (!ensureBrowserCdp(url)) return null
        val captured = AndroidWebViewCdp.capturePageJpeg(12000)
        val image = captured.optString("data", "")
        if (!browserImageHasContent(image)) return null
        return JSONObject().put("ok", true).put("source", "cdp").put("mimeType", "image/jpeg")
            .put("url", url).put("title", captured.optString("title", ""))
            .put("bytes", captured.optInt("bytes", 0)).put("image", image)
    }

    private fun drawBrowserScreenshot(): JSONObject {
        val latch = CountDownLatch(1)
        val result = AtomicReference<JSONObject>(JSONObject().put("ok", false).put("error", "Browser screenshot failed"))
        runOnUiThread {
            try {
                val web = currentBrowser() ?: throw IllegalStateException("No active browser tab")
                val hostVisibility = browserHost.visibility
                val tabVisibility = web.visibility
                // v47.5: a GONE WebView has no compositor frame, so View.draw() returns white.
                // Make it laid out and visible for one frame, capture, then restore its state.
                browserHost.visibility = View.VISIBLE
                web.visibility = View.VISIBLE
                web.requestLayout(); web.invalidate()
                web.postDelayed({
                    try {
                        val w = web.width.coerceAtLeast(1); val h = web.height.coerceAtLeast(1)
                        val scale = minOf(1f, 1280f / w, 1280f / h)
                        val bitmap = Bitmap.createBitmap((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), Bitmap.Config.RGB_565)
                        val canvas = Canvas(bitmap); canvas.scale(scale, scale); web.draw(canvas)
                        val out = ByteArrayOutputStream()
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 72, out); bitmap.recycle()
                        val bytes = out.toByteArray()
                        require(bytes.size <= 2_000_000) { "Screenshot exceeds 2 MB" }
                        val image = "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
                        result.set(JSONObject().put("ok", true).put("source", "browser-draw").put("mimeType", "image/jpeg")
                            .put("url", web.url ?: "").put("title", web.title ?: "").put("image", image))
                    } catch (e: Exception) {
                        result.set(JSONObject().put("ok", false).put("error", e.message ?: "Browser screenshot failed"))
                    } finally {
                        browserHost.visibility = hostVisibility
                        web.visibility = tabVisibility
                        latch.countDown()
                    }
                }, 220)
            } catch (e: Exception) {
                result.set(JSONObject().put("ok", false).put("error", e.message ?: "Browser screenshot failed"))
                latch.countDown()
            }
        }
        if (!latch.await(7, TimeUnit.SECONDS)) throw java.util.concurrent.TimeoutException("Screenshot timed out")
        return result.get()
    }

    private fun localBrowserBridgeCall(body: JSONObject): JSONObject {
        val action = body.optString("action", "").trim()
        val args = body.optJSONObject("args") ?: JSONObject()
        require(action in setOf("open", "back", "forward", "reload", "read", "tabs", "screenshot", "click", "type", "scroll", "eval", "wait", "console", "network", "upload", "dom_snapshot", "a11y_tree", "cdp_enable", "cdp_status", "cdp_targets", "cdp_request", "cdp_events", "cdp_disconnect", "press_key", "hover", "select", "download")) { "Unsupported Android browser action: $action" }
        when (action) {
            "cdp_status" -> return AndroidWebViewCdp.status()
            "cdp_targets" -> return AndroidWebViewCdp.targets()
            "cdp_enable" -> {
                if (!requestLocalApproval("Enable browser DevTools (CDP)", "Opens a local DevTools socket for this app's WebView until it is disconnected.")) throw SecurityException("Browser DevTools access was denied or timed out")
                WebView.setWebContentsDebuggingEnabled(true)
                val activeWeb = currentBrowser() ?: throw IllegalStateException("Open a browser tab before connecting DevTools")
                // v47.3: in release builds WebView debugging was off when the WebViews were created,
                // so the devtools socket can take a moment to publish the browser page target. Retry
                // briefly instead of failing the first /json/list read.
                var connected: JSONObject? = null
                var lastError: Exception? = null
                repeat(10) {
                    if (connected != null) return@repeat
                    try { connected = AndroidWebViewCdp.connect(lastBrowserUrl, activeWeb) }
                    catch (e: Exception) { lastError = e; Thread.sleep(200) }
                }
                val result = connected ?: throw IllegalStateException(
                    "WebView DevTools did not expose the browser page: " + (lastError?.message ?: "no target"))
                return result.put("ok", true).put("warning", "WebView remote debugging is enabled for this app process. Disable it when finished to close the local DevTools socket.")
            }
            "cdp_disconnect" -> {
                AndroidWebViewCdp.disconnect()
                WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
                return JSONObject().put("ok", true).put("connected", false)
            }
            "cdp_request" -> {
                val method = args.optString("method", "")
                val params = args.optJSONObject("params") ?: JSONObject()
                require(method.isNotBlank() && method.length <= 128) { "A valid CDP method is required" }
                val readOnlyCdp = setOf("Target.getTargets", "Page.getFrameTree", "Page.getNavigationHistory", "DOM.getDocument", "DOM.querySelector", "DOM.querySelectorAll", "DOM.describeNode", "Accessibility.getFullAXTree")
                if (method !in readOnlyCdp && !requestLocalApproval("Send browser DevTools command", "Method: $method\nParameters: ${params.toString().take(600)}")) throw SecurityException("Browser DevTools command was denied or timed out")
                val result = AndroidWebViewCdp.command(method, params, args.optLong("timeoutMs", 8000))
                return JSONObject().put("ok", true).put("method", method).put("result", result)
            }
            "cdp_events" -> {
                if (args.optBoolean("include_bodies", false) && !requestLocalApproval(
                        "Capture browser request and WebSocket bodies",
                        "This may expose page/API content or secrets. Capture is bounded to five response bodies, 512 KiB each, 2 MiB total, and 64 KiB per WebSocket frame."
                    )) throw SecurityException("Browser body capture was denied or timed out")
                return AndroidWebViewCdp.drain(args.optInt("limit", 250), args.optBoolean("include_bodies", false)).put("ok", true)
            }
            "console", "network" -> {
                if (action == "network" && args.optBoolean("include_bodies", false) && !requestLocalApproval(
                        "Capture browser request and response bodies",
                        "This may expose page/API content or secrets. Capture is bounded to five response bodies, 512 KiB each, and 2 MiB total."
                    )) throw SecurityException("Browser body capture was denied or timed out")
                val result = browserDiagnosticsOnWorker(args)
                return if (action == "console") JSONObject().put("ok", true).put("url", result.optString("url")).put("console", result.optJSONArray("console")) else result
            }
            "upload" -> {
                val names = args.optJSONArray("files")?.let { a -> (0 until a.length()).joinToString(", ") { a.optString(it, "").take(80) } } ?: ""
                if (!requestLocalApproval("Upload workspace files to web page", "Files: ${names.take(400)}\nPage: ${"$lastBrowserUrl".take(160)}")) throw SecurityException("Browser file upload was denied or timed out")
                return browserUpload(args)
            }
            "dom_snapshot" -> {
                val max = args.optInt("max_nodes", 250).coerceIn(20, 500)
                val js = "(()=>{const out=[];const walk=(e,d)=>{if(!e||out.length>=$max||d>12)return;const tag=e.tagName.toLowerCase(),id=e.id?'#'+e.id:'',cl=typeof e.className==='string'&&e.className.trim()?'.'+e.className.trim().split(/\\s+/).slice(0,3).join('.'):'';const txt=(e.innerText||e.getAttribute('aria-label')||'').trim().replace(/\\s+/g,' ').slice(0,100);out.push({level:d,tag,id,classes:cl,role:e.getAttribute('role')||'',text:txt});for(const c of e.children)walk(c,d+1)};walk(document.body,0);return JSON.stringify({ok:true,url:location.href,snapshot:out.map(x=>'  '.repeat(x.level)+x.tag+x.id+x.classes+(x.role?' [role='+x.role+']':'')+(x.text?' '+x.text:'')).join('\\n'),count:out.length})})()"
                return browserAgentParse(browserEvaluate(js))
            }
            "a11y_tree" -> {
                val js = "(()=>{const out=[];const name=e=>{const a=e.getAttribute('aria-label');if(a)return a;const by=e.getAttribute('aria-labelledby');if(by)return by.split(/\\s+/).map(id=>document.getElementById(id)?.innerText||'').join(' ').trim();if(e.labels?.length)return [...e.labels].map(x=>x.innerText).join(' ').trim();return (e.getAttribute('alt')||e.getAttribute('title')||e.innerText||e.value||'').trim().replace(/\\s+/g,' ').slice(0,180)};const role=e=>e.getAttribute('role')||({A:'link',BUTTON:'button',INPUT:(e.type==='checkbox'?'checkbox':e.type==='radio'?'radio':e.type==='submit'?'button':'textbox'),TEXTAREA:'textbox',SELECT:'combobox',IMG:'img',H1:'heading',H2:'heading',H3:'heading',NAV:'navigation',MAIN:'main',FORM:'form',UL:'list',OL:'list',LI:'listitem'}[e.tagName]||'generic');for(const e of document.querySelectorAll('body *')){if(out.length>=350)break;const r=role(e),n=name(e),rect=e.getBoundingClientRect(),visible=!!(rect.width&&rect.height&&getComputedStyle(e).visibility!=='hidden'&&getComputedStyle(e).display!=='none');if(!visible||(!n&&!['main','navigation','form','list','listitem'].includes(r)))continue;out.push({role:r,name:n,value:(e.value||'').slice(0,160),disabled:!!e.disabled,checked:!!e.checked,level:Math.min(10,(e.parentElement?(()=>{let d=0,p=e.parentElement;while(p&&p!==document.body&&d<10){d++;p=p.parentElement}return d})():0)})}return JSON.stringify({ok:true,url:location.href,count:out.length,nodes:out})})()"
                return browserAgentParse(browserEvaluate(js))
            }
            "open" -> {
                val raw = args.optString("url", "").trim(); val uri = try { java.net.URI(raw) } catch (_: Exception) { null }
                require(uri != null && !uri.host.isNullOrBlank() && (uri.scheme.equals("https", true) || (uri.scheme.equals("http", true) && (uri.host.equals("localhost", true) || uri.host == "127.0.0.1")))) { "Android browser agent opens HTTPS sites and HTTP localhost only" }
                val generation = browserLoadGeneration
                runOnUiThread { navigate(raw) }
                return waitForBrowserLoad(raw, generation)
            }
            "back" -> return browserHistoryAction("back")
            "forward" -> return browserHistoryAction("forward")
            "reload" -> return browserHistoryAction("reload")
            "tabs" -> {
                val use=args.optInt("use",-1); if(use>=0){require(use in browserTabs.indices){"Browser tab index is unavailable"};runOnUiThread{showTab(use)}}
                val rows = browserTabsSnapshot()
                return JSONObject().put("tabs", rows).put("count", rows.length())
            }
            "read" -> {
                val page = browserAgentParse(browserEvaluate("JSON.stringify({ok:true,url:location.href,title:document.title,readyState:document.readyState,text:(document.body?.innerText||'').slice(0,16000),scrollY:window.scrollY,pageHeight:document.documentElement.scrollHeight,vw:innerWidth,vh:innerHeight,links:[...document.links].slice(0,80).map(a=>({text:(a.innerText||'').trim().slice(0,160),url:a.href})),elements:[...document.querySelectorAll('a,button,input,textarea,select,[role=button],[contenteditable=true]')].slice(0,100).map((e,i)=>({index:i,tag:e.tagName,role:e.getAttribute('role')||'',text:(e.innerText||e.value||'').trim().slice(0,160),selector:e.id?'#'+CSS.escape(e.id):e.getAttribute('name')?e.tagName.toLowerCase()+'[name=\"'+CSS.escape(e.getAttribute('name'))+'\"]':e.tagName.toLowerCase(),type:e.type||'',href:e.href||'',disabled:!!e.disabled}))})"))
                page.put("console", browserDiagnostics(JSONObject()).optJSONArray("console") ?: JSONArray())
                return page
            }
            "click" -> {
                val selector = args.optString("selector", ""); val x = args.optInt("x", -1); val y = args.optInt("y", -1)
                val hasCoordinates = x >= 0 && y >= 0
                require((selector.isNotBlank() && selector.length <= 1000) || hasCoordinates) { "A CSS selector or viewport coordinates are required" }
                val target = if (hasCoordinates) "document.elementFromPoint(${x.coerceIn(0,10000)},${y.coerceIn(0,10000)})" else "document.querySelector(${JSONObject.quote(selector)})"
                val generation = browserLoadGeneration
                val raw = browserEvaluate("(()=>{const e=$target;if(!e)return JSON.stringify({ok:false,error:'Element not found'});e.scrollIntoView({block:'center'});e.click();return JSON.stringify({ok:true,url:location.href,title:document.title,text:(e.innerText||'').slice(0,250)})})()")
                val result = browserAgentParse(raw); require(result.optBoolean("ok")) { result.optString("error", "Browser click failed") }
                return browserWaitForNavigation(generation, result.optString("url", lastBrowserUrl)) ?: result
            }
            "type" -> {
                val selector=args.optString("selector", ""); val value=args.optString("text", ""); require(selector.length in 1..1000 && value.length<=20000) { "Invalid browser type arguments" }
                val clear=args.optBoolean("clear",false);val submit=args.optBoolean("submit",false)
                val js="(()=>{const e=document.querySelector(${JSONObject.quote(selector)});if(!e)return JSON.stringify({ok:false,error:'Element not found'});e.scrollIntoView({block:'center'});e.focus();const old=(e.value!==undefined?e.value:(e.textContent||''));const v=${JSONObject.quote(value)};const next=${if(clear) "v" else "String(old)+v"};if(e.tagName==='INPUT'||e.tagName==='TEXTAREA'){const p=e.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;const d=Object.getOwnPropertyDescriptor(p,'value');if(d&&d.set)d.set.call(e,next);else e.value=next}else if(e.isContentEditable)e.textContent=next;else return JSON.stringify({ok:false,error:'Target is not an editable field'});for(let i=0;i<v.length;i++)e.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:v[i]}));e.dispatchEvent(new Event('change',{bubbles:true}));${if(submit) "e.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',code:'Enter',bubbles:true,cancelable:true}));e.dispatchEvent(new KeyboardEvent('keyup',{key:'Enter',code:'Enter',bubbles:true}));" else ""}return JSON.stringify({ok:true,url:location.href,title:document.title,length:next.length})})()"
                val generation = browserLoadGeneration
                val result=browserAgentParse(browserEvaluate(js)); require(result.optBoolean("ok")) { result.optString("error", "Browser typing failed") }
                return browserWaitForNavigation(generation, result.optString("url", lastBrowserUrl)) ?: result
            }
            "scroll" -> {
                val dy=args.optInt("pixels", args.optInt("dy", 600)).coerceIn(-5000,5000)
                val to=args.optString("to","")
                val selector=args.optString("selector", "")
                val script=when(to.lowercase()) { "top" -> if(selector.isBlank()) "window.scrollTo({top:0,behavior:'smooth'})" else "document.querySelector(${JSONObject.quote(selector)})?.scrollTo({top:0,behavior:'smooth'})"; "bottom" -> if(selector.isBlank()) "window.scrollTo({top:document.documentElement.scrollHeight,behavior:'smooth'})" else "(()=>{const e=document.querySelector(${JSONObject.quote(selector)});if(e)e.scrollTo({top:e.scrollHeight,behavior:'smooth'})})()"; else -> if(selector.isBlank()) "window.scrollBy({top:$dy,behavior:'smooth'})" else "(()=>{const e=document.querySelector(${JSONObject.quote(selector)});if(e)e.scrollBy({top:$dy,behavior:'smooth'})})()" }
                browserEvaluate("$script;JSON.stringify({ok:true,url:location.href,scrollY:window.scrollY,pageHeight:document.documentElement.scrollHeight})")
                return JSONObject().put("ok",true).put("url",lastBrowserUrl)
            }
            "wait" -> {
                val selector=args.optString("selector", ""); val text=args.optString("text", "")
                require((selector.isNotBlank() && selector.length<=1000) || (text.isNotBlank() && text.length<=4000)) { "A CSS selector or visible text is required" }
                val timeout=args.optInt("timeoutMs",5000).coerceIn(250,15000); val end=android.os.SystemClock.uptimeMillis()+timeout
                val probe = if (selector.isNotBlank()) "(()=>{try{return !!document.querySelector(${JSONObject.quote(selector)})}catch(_){return false}})()"
                    else "(()=>{try{return ((document.body&&document.body.innerText)||'').includes(${JSONObject.quote(text)})}catch(_){return false}})()"
                while(android.os.SystemClock.uptimeMillis()<end) {
                    if(browserEvaluate(probe) == "true") return JSONObject().put("ok",true).put("found",true).put("selector",selector).put("text",text)
                    Thread.sleep(200)
                }
                return JSONObject().put("ok",false).put("found",false).put("timedOut",true).put("selector",selector).put("text",text)
            }
            "press_key" -> {
                val key=args.optString("key", ""); require(key.length in 1..32 && key.none { it.isISOControl() }) { "A valid key is required" }
                val modifiers=args.optJSONObject("modifiers") ?: JSONObject()
                val js="(()=>{const e=document.activeElement||document.body;const init={key:${JSONObject.quote(key)},bubbles:true,cancelable:true,ctrlKey:${modifiers.optBoolean("ctrl")},altKey:${modifiers.optBoolean("alt")},shiftKey:${modifiers.optBoolean("shift")},metaKey:${modifiers.optBoolean("meta")}};for(const type of ['keydown','keypress','keyup'])e.dispatchEvent(new KeyboardEvent(type,init));return JSON.stringify({ok:true,key:init.key,activeTag:e.tagName||'BODY'})})()"
                return browserAgentParse(browserEvaluate(js))
            }
            "hover" -> {
                val selector=args.optString("selector", ""); val hx=args.optInt("x",-1); val hy=args.optInt("y",-1)
                val hasCoordinates=hx>=0 && hy>=0
                require((selector.isNotBlank() && selector.length<=1000) || hasCoordinates) { "A CSS selector or viewport coordinates are required" }
                val target=if(hasCoordinates) "document.elementFromPoint(${hx.coerceIn(0,10000)},${hy.coerceIn(0,10000)})" else "document.querySelector(${JSONObject.quote(selector)})"
                val js="(()=>{const e=$target;if(!e)return JSON.stringify({ok:false,error:'Element not found'});e.scrollIntoView({block:'center',inline:'nearest'});const r=e.getBoundingClientRect(),x=r.left+r.width/2,y=r.top+r.height/2;for(const type of ['pointerover','pointerenter','mouseover','mouseenter','pointermove','mousemove'])e.dispatchEvent(new PointerEvent(type,{bubbles:true,clientX:x,clientY:y,pointerType:'mouse'}));return JSON.stringify({ok:true,tag:e.tagName,text:(e.innerText||e.getAttribute('aria-label')||'').trim().slice(0,200)})})()"
                val result=browserAgentParse(browserEvaluate(js)); require(result.optBoolean("ok")) { result.optString("error", "Hover failed") }; return result
            }
            "select" -> {
                val selector=args.optString("selector", ""); val value=args.optString("value", "")
                require(selector.isNotBlank() && selector.length<=1000 && value.length<=4000) { "A selector and select value are required" }
                val js="(()=>{const e=document.querySelector(${JSONObject.quote(selector)});if(!e)return JSON.stringify({ok:false,error:'Element not found'});if(e.tagName!=='SELECT')return JSON.stringify({ok:false,error:'Target is not a SELECT element'});const v=${JSONObject.quote(value)};const option=[...e.options].find(o=>o.value===v||o.text.trim()===v);if(!option)return JSON.stringify({ok:false,error:'No matching option',options:[...e.options].slice(0,80).map(o=>({value:o.value,text:o.text.trim()}))});e.value=option.value;e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));return JSON.stringify({ok:true,value:e.value,text:option.text.trim()})})()"
                val result=browserAgentParse(browserEvaluate(js)); require(result.optBoolean("ok")) { result.optString("error", "Select failed") }; return result
            }
            "download" -> {
                val rawUrl=args.optString("url", "").trim()
                val selector=args.optString("selector", "").trim()
                if(rawUrl.isNotBlank()) {
                    val uri=try { java.net.URI(rawUrl) } catch (_: Exception) { null }
                    require(uri!=null && !uri.host.isNullOrBlank() && (uri.scheme.equals("https",true) || (uri.scheme.equals("http",true) && (uri.host.equals("localhost",true) || uri.host=="127.0.0.1")))) { "Downloads must use HTTPS or localhost HTTP" }
                    require(currentBrowser() != null) { "No active browser tab" }
                    runOnUiThread { navigate(rawUrl) }
                    return JSONObject().put("ok",true).put("started",true).put("url",rawUrl).put("note","If the response is a downloadable file, Android will show its system Save As picker.")
                }
                require(selector.isNotBlank() && selector.length<=1000) { "Provide a download URL or link selector" }
                val js="(()=>{const e=document.querySelector(${JSONObject.quote(selector)});if(!e)return JSON.stringify({ok:false,error:'Download link not found'});const href=e.href||e.getAttribute('href')||'';e.click();return JSON.stringify({ok:true,href:href||null,text:(e.innerText||e.getAttribute('aria-label')||'').trim().slice(0,180)})})()"
                val result=browserAgentParse(browserEvaluate(js)); require(result.optBoolean("ok")) { result.optString("error", "Download click failed") }
                return result.put("started",true).put("note","If the link triggers a file download, Android will show its system Save As picker.")
            }
            "eval" -> {
                val code=args.optString("code", "")
                require(code.isNotBlank() && code.length<=16_000) { "JavaScript must be between 1 and 16000 characters" }
                val timeoutMs=args.optInt("timeout_ms", 30_000).coerceIn(1_000, 60_000)
                val runId="cs_${java.util.UUID.randomUUID().toString().replace("-", "")}" 
                val quotedCode=JSONObject.quote(code)
                // Run inside the page's own async context. The result is stored on that page
                // and polled from Android because evaluateJavascript cannot await a Promise.
                val start="""(()=>{const id=${JSONObject.quote(runId)},src=$quotedCode;window.__codespaceAsyncRuns=window.__codespaceAsyncRuns||{};const slot={done:false};window.__codespaceAsyncRuns[id]=slot;(async()=>{try{let value;try{value=await (new Function('return ('+src+')')).call(window)}catch(expressionError){value=await (new Function('return (async function(){'+src+'\n}).call(window)')).call(window)}let encoded;try{encoded=JSON.stringify(value===undefined?null:value)}catch(serialError){encoded=JSON.stringify(String(value))}slot.result=encoded===undefined?null:JSON.parse(encoded);slot.ok=true}catch(error){slot.ok=false;slot.error=String(error&&error.stack||error).slice(0,4000)}finally{slot.url=location.href;slot.title=document.title;slot.done=true}})();return JSON.stringify({ok:true,started:true,id:id})})()"""
                val startResult=browserAgentParse(browserEvaluate(start, 8_000))
                require(startResult.optBoolean("started")) { startResult.optString("error", "Could not start asynchronous page script") }
                val deadline=android.os.SystemClock.uptimeMillis()+timeoutMs
                var completed: JSONObject?=null
                while(android.os.SystemClock.uptimeMillis()<deadline) {
                    val poll="(()=>{const all=window.__codespaceAsyncRuns||{},x=all[${JSONObject.quote(runId)}];if(!x)return JSON.stringify({ok:false,error:'Page context was replaced or navigated before the script completed'});if(!x.done)return JSON.stringify({pending:true});delete all[${JSONObject.quote(runId)}];return JSON.stringify({ok:!!x.ok,result:x.result,error:x.error||null,url:x.url||location.href,title:x.title||document.title})})()"
                    val state=browserAgentParse(browserEvaluate(poll, 8_000))
                    if(!state.optBoolean("pending",false)) { completed=state; break }
                    Thread.sleep(100)
                }
                val result=completed ?: run {
                    // Drop the page-visible result slot even though arbitrary page JS cannot be forcibly cancelled.
                    runCatching { browserEvaluate("(()=>{if(window.__codespaceAsyncRuns)delete window.__codespaceAsyncRuns[${JSONObject.quote(runId)}];return true})()", 2_000) }
                    JSONObject().put("ok",false).put("timedOut",true).put("error","JavaScript did not finish within ${timeoutMs} ms. The page task may still be running.")
                }
                result.put("console", browserDiagnostics(JSONObject()).optJSONArray("console") ?: JSONArray())
                return result
            }
            "screenshot" -> {
                // v47.5: DevTools captures the page compositor even when the browser overlay is
                // hidden. Only if that fails or yields a flat/blank frame do we force the WebView
                // visible for one frame and use View.draw() as a fallback.
                val url = lastBrowserUrl
                val viaCdp = try { cdpBrowserScreenshot(url) } catch (e: Exception) { null }
                if (viaCdp != null) return viaCdp
                val drawn = drawBrowserScreenshot()
                if (drawn.optBoolean("ok") && !browserImageHasContent(drawn.optString("image", ""))) {
                    return JSONObject().put("ok", false)
                        .put("error", "Browser screenshot is blank after both DevTools and visible-view capture. Reload the page and retry.")
                }
                return drawn
            }
        }
        throw IllegalStateException("Unsupported browser action")
    }

    private fun browserAgentId(id: String): Boolean = id.matches(Regex("^[A-Za-z0-9_-]{1,80}$"))
    private fun browserAgentArgs(id: String, selector: String): Boolean = browserAgentId(id) && selector.isNotBlank() && selector.length <= 1000 && !selector.contains('\u0000')
    private fun browserAgentParse(raw: String?): JSONObject = try {
        val decoded = JSONTokener(raw ?: "null").nextValue()
        when (decoded) { is String -> JSONObject(decoded); is JSONObject -> decoded; else -> JSONObject().put("ok", false).put("error", "Browser returned an invalid result") }
    } catch (_: Exception) { JSONObject().put("ok", false).put("error", "Could not decode browser result") }
    private fun emitBrowserAgent(id: String, payload: JSONObject) {
        if (!::appWeb.isInitialized || !browserAgentId(id)) return
        val detail=JSONObject(payload.toString()).put("id",id)
        runOnUiThread { if(::appWeb.isInitialized) appWeb.evaluateJavascript("window.dispatchEvent(new CustomEvent('codespace-browser-agent-result',{detail:${detail}}))",null) }
    }

    private fun emitNativeHttp(id: String, type: String, payload: JSONObject = JSONObject()) {
        if (!::appWeb.isInitialized) return
        val detail = JSONObject(payload.toString()).put("id", id).put("type", type)
        val js = "window.dispatchEvent(new CustomEvent('codespace-native-http',{detail:${detail}}))"
        runOnUiThread { if (::appWeb.isInitialized) appWeb.evaluateJavascript(js, null) }
    }

    private fun startNativeHttp(id: String, rawUrl: String, headersJson: String, body: String) {
        require(id.matches(Regex("[A-Za-z0-9_-]{8,80}"))) { "Invalid request id" }
        require(rawUrl.length <= 4096 && body.length <= 12 * 1024 * 1024) { "Request is too large" }
        val target = URL(rawUrl)
        val protocol = target.protocol.lowercase()
        require(protocol == "https" || (protocol == "http" && (target.host.equals("localhost", true) || target.host == "127.0.0.1" || target.host == "::1" || target.host == "[::1]"))) { "Native HTTP allows HTTPS providers and HTTP loopback only" }
        cancelNativeHttp(id)
        val cancelled = AtomicBoolean(false)
        nativeHttpCancelled[id] = cancelled
        executor.execute {
            var connection: HttpURLConnection? = null
            try {
                val h = JSONObject(headersJson.ifBlank { "{}" })
                connection = target.openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 30000
                connection.readTimeout = 300000
                connection.doOutput = true
                connection.setRequestProperty("Accept", "text/event-stream, application/json")
                val keys = h.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key.length <= 128 && !key.equals("Host", true) && !key.equals("Content-Length", true) && !key.equals("Connection", true) && !key.equals("Transfer-Encoding", true)) connection.setRequestProperty(key, h.optString(key))
                }
                nativeHttpJobs[id] = connection
                if (cancelled.get()) throw java.io.InterruptedIOException("Request cancelled")
                connection.outputStream.use { out -> out.write(body.toByteArray(Charsets.UTF_8)); out.flush() }
                if (cancelled.get()) throw java.io.InterruptedIOException("Request cancelled")
                val statusCode = connection.responseCode
                val responseHeaders = JSONObject()
                connection.headerFields.forEach { (key, values) -> if (key != null && !values.isNullOrEmpty()) responseHeaders.put(key.lowercase(), values.joinToString(", ")) }
                emitNativeHttp(id, "headers", JSONObject().put("status", statusCode).put("statusText", connection.responseMessage ?: "").put("headers", responseHeaders))
                val stream = try { if (statusCode >= 400) connection.errorStream else connection.inputStream } catch (_: Exception) { connection.errorStream }
                if (stream != null) stream.use { input ->
                    // Larger reads reduce Base64 conversion and WebView/UI-thread event overhead
                    // for high-throughput model streams without introducing an artificial flush delay.
                    val buffer = ByteArray(32 * 1024)
                    while (!cancelled.get()) {
                        val n = input.read(buffer); if (n < 0) break
                        val bytes = if (n == buffer.size) buffer.copyOf() else buffer.copyOf(n)
                        emitNativeHttp(id, "chunk", JSONObject().put("data", Base64.encodeToString(bytes, Base64.NO_WRAP)))
                    }
                }
                if (cancelled.get()) emitNativeHttp(id, "cancelled") else emitNativeHttp(id, "done")
            } catch (e: Exception) {
                if (!cancelled.get()) emitNativeHttp(id, "error", JSONObject().put("message", (e.message ?: "Native network error").take(500)))
            } finally {
                nativeHttpJobs.remove(id); nativeHttpCancelled.remove(id); connection?.disconnect()
            }
        }
    }

    private fun cancelNativeHttp(id: String) {
        nativeHttpCancelled[id]?.set(true)
        nativeHttpJobs.remove(id)?.disconnect()
    }


    // Android-native configuration, project analysis, lexical index and bounded task manager.
    // Command/test/build/lint jobs require an explicit approval and run only in the app-private Local workspace.
    private val localConfigFile by lazy { File(filesDir, "config/app.json") }
    private val localIndexFile by lazy { File(filesDir, "index/workspace-index.json") }
    private val localTaskFile by lazy { File(filesDir, "tasks/tasks.json") }
    // OpenCode CLI state is kept app-private. The Android Local sandbox cannot execute the
    // glibc/Bun OpenCode binary, but the status/auth endpoints stay functional so Settings
    // and the chat engine selector report a clear state instead of "not implemented".
    private val openCodeAuthFile by lazy { File(filesDir, "opencode/auth.json") }
    // v46: cached dynamic model discovery (timestamp -> result). The list comes from the real
    // installed CLI (`opencode models`), never a hardcoded provider list.
    @Volatile private var openCodeModelsCache: Pair<Long, JSONObject>? = null
    private val openCodeProviderLabels = linkedMapOf(
        "opencode" to "OpenCode Zen",
        "anthropic" to "Anthropic (Claude)",
        "openai" to "OpenAI",
        "openrouter" to "OpenRouter",
        "google" to "Google Gemini",
        "groq" to "Groq",
        "deepseek" to "DeepSeek",
        "mistral" to "Mistral",
        "xai" to "xAI"
    )
    private val localTasks = ConcurrentHashMap<String, JSONObject>()
    private val localTaskCancels = ConcurrentHashMap<String, AtomicBoolean>()
    private val localTaskProcesses = ConcurrentHashMap<String, Process>()
    private val localTaskLock = Any()

    private fun localConfigGet(): JSONObject {
        val app = if (localConfigFile.isFile && localConfigFile.length() <= 1_000_000L) try { JSONObject(localConfigFile.readText(Charsets.UTF_8)) } catch (_: Exception) { JSONObject() } else JSONObject()
        return JSONObject().put("app", if (app.length() == 0) JSONObject.NULL else app).put("file", "app-private/config/app.json")
    }

    private fun localConfigSet(body: JSONObject): JSONObject {
        val app = body.optJSONObject("app") ?: throw IllegalArgumentException("Missing config object")
        val encoded = app.toString()
        require(encoded.toByteArray(Charsets.UTF_8).size <= 1_000_000) { "Config is too large (1 MB maximum)" }
        // Provider credentials remain in CodeSpace's existing app config. The file is private to this app.
        localConfigFile.parentFile?.mkdirs()
        val tmp = File(localConfigFile.parentFile, "app.json.tmp")
        tmp.writeText(encoded, Charsets.UTF_8)
        if (localConfigFile.exists()) require(localConfigFile.delete()) { "Could not replace config" }
        require(tmp.renameTo(localConfigFile)) { "Could not persist config" }
        return JSONObject().put("saved", true).put("file", "app-private/config/app.json")
    }

    private data class WorkspaceItem(val path: String, val directory: Boolean, val size: Long, val modified: Long)
    private fun localWorkspaceInventory(maxFiles: Int = 1800): Pair<List<WorkspaceItem>, Boolean> {
        val out = ArrayList<WorkspaceItem>()
        var truncated = false
        val excluded = setOf(".git", "node_modules", ".gradle", ".agent", "build", "dist", "target", ".next")
        if (hasSafWorkspace()) {
            fun walk(dir: DocumentFile, prefix: String, depth: Int) {
                if (depth > 18 || out.size >= maxFiles) { truncated = true; return }
                val children = try { dir.listFiles().sortedBy { it.name?.lowercase() ?: "" } } catch (_: Exception) { truncated = true; emptyList() }
                for (child in children) {
                    if (out.size >= maxFiles) { truncated = true; return }
                    val name = child.name ?: continue
                    if (name in excluded || name.startsWith(".env") || name.endsWith(".pem") || name.endsWith(".key")) continue
                    val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                    val isDir = child.isDirectory
                    out.add(WorkspaceItem(rel, isDir, if (isDir) 0L else child.length(), child.lastModified()))
                    if (isDir) walk(child, rel, depth + 1)
                }
            }
            walk(safRoot(), "", 0)
        } else {
            fun walk(dir: File, prefix: String, depth: Int) {
                if (depth > 18 || out.size >= maxFiles) { truncated = true; return }
                val children = dir.listFiles()?.sortedBy { it.name.lowercase() } ?: run { truncated = true; return }
                for (child in children) {
                    if (out.size >= maxFiles) { truncated = true; return }
                    if (child.isSymbolicLinkCompat() || child.name in excluded || child.name.startsWith(".env") || child.name.endsWith(".pem") || child.name.endsWith(".key")) continue
                    val rel = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                    out.add(WorkspaceItem(rel, child.isDirectory, if (child.isFile) child.length() else 0L, child.lastModified()))
                    if (child.isDirectory) walk(child, rel, depth + 1)
                }
            }
            walk(localRoot, "", 0)
        }
        return out to truncated
    }

    private fun localWorkspaceRead(rel: String, maxBytes: Int = 180_000): String? = try {
        if (hasSafWorkspace()) {
            val doc = safDocument(rel)
            if (!doc.isFile || doc.length() > maxBytes) null else contentResolver.openInputStream(doc.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(maxBytes) }
        } else {
            val f = safeFile(rel)
            if (!f.isFile || f.length() > maxBytes) null else f.readText(Charsets.UTF_8).take(maxBytes)
        }
    } catch (_: Exception) { null }

    // Phase 26: workspace-owned batch edits and symbol rename enforce NATIVE approval themselves.
    // The web UI's own approval cannot be trusted here because a direct bridge call skips it.
    // Everything is validated before approval, nothing is written until approval is granted, and
    // WorkspaceTransaction.execute() writes, verifies and rolls back every touched file on failure.
    private fun localWorkspaceReadBytes(rel: String, maxBytes: Int): ByteArray? = try {
        if (hasSafWorkspace()) {
            val doc = safDocument(rel)
            if (!doc.isFile || doc.length() > maxBytes) null
            else contentResolver.openInputStream(doc.uri)?.let { WorkspaceTransaction.readBounded(it, maxBytes) }
        } else {
            val f = safeFile(rel)
            if (!f.isFile || f.length() > maxBytes) null
            else java.io.FileInputStream(f).let { WorkspaceTransaction.readBounded(it, maxBytes) }
        }
    } catch (_: Exception) { null }

    private fun localWorkspaceWrite(rel: String, content: String) {
        localWorkspaceWriteBytes(rel, content.toByteArray(Charsets.UTF_8), true)
    }

    private fun localWorkspaceWriteBytes(rel: String, bytes: ByteArray, recordHistory: Boolean) {
        require(bytes.size <= 1_000_000) { "Write exceeds the file size limit" }
        if (hasSafWorkspace()) {
            val (parent, name) = safParentAndName(rel)
            val existing = parent.findFile(name)
            if (recordHistory) localHistoryPush(rel, existing != null, null)
            val target = existing ?: parent.createFile("application/octet-stream", name) ?: throw IllegalStateException("Could not create file")
            require(target.isFile) { "Destination is not a file" }
            contentResolver.openOutputStream(target.uri, "wt")?.use { it.write(bytes) } ?: throw IllegalStateException("Could not open file for writing")
        } else {
            val file = safeFile(rel)
            require(file != localRoot.canonicalFile) { "Missing file path" }
            if (recordHistory) localHistoryPush(rel, file.isFile, null)
            file.parentFile?.mkdirs()
            file.outputStream().use { it.write(bytes) }
        }
    }

    private fun workspaceTxIo(): WorkspaceTransaction.Io = object : WorkspaceTransaction.Io {
        override fun read(rel: String, maxBytes: Int): ByteArray? = localWorkspaceReadBytes(rel, maxBytes)
        override fun write(rel: String, data: ByteArray) { localWorkspaceWriteBytes(rel, data, true) }
        override fun restore(rel: String, data: ByteArray) { localWorkspaceWriteBytes(rel, data, false) }
    }

    private fun workspaceTxApproval(): WorkspaceTransaction.Approval =
        WorkspaceTransaction.Approval { action, summary -> requestLocalApproval(action, summary) }

    /** Canonical workspace-relative path: rejects traversal, control characters and the workspace root itself. */
    private fun localWorkspaceRelativePath(raw: String): String {
        val trimmed = raw.trim()
        if (hasSafWorkspace()) return WorkspaceTransaction.normalizeRelative(trimmed)
        val root = localRoot.canonicalFile
        val candidate = if (trimmed.startsWith("/")) {
            WorkspaceTransaction.normalizeRelative(trimmed)
            safeFile(trimmed)
        } else {
            safeFile(WorkspaceTransaction.normalizeRelative(trimmed))
        }
        require(candidate != root) { "Missing file path" }
        return WorkspaceTransaction.normalizeRelative(candidate.relativeTo(root).path.replace(File.separatorChar, '/'))
    }

    private fun workspaceTxFailure(outcome: WorkspaceTransaction.Outcome): JSONObject {
        val errors = JSONArray()
        for (i in outcome.rollbackPaths.indices) {
            errors.put(JSONObject().put("path", outcome.rollbackPaths[i]).put("error", outcome.rollbackErrors[i]))
        }
        return JSONObject().put("ok", false)
            .put("error", outcome.error ?: "Edit failed")
            .put("rolledBack", outcome.rolledBack)
            .put("rollbackErrors", errors)
            .put("appliedBeforeFailure", outcome.completed)
            .put("applied", 0)
            .put("results", JSONArray())
    }

    private fun localFsEditBatch(body: JSONObject): JSONObject {
        val edits = body.optJSONArray("edits")
        require(edits != null && edits.length() > 0) { "No edits given" }
        require(edits.length() <= 50) { "Too many edits in one batch (maximum 50)" }
        val items = ArrayList<WorkspaceTransaction.Item>()
        val seen = HashSet<String>()
        // Phase 1: validate and plan EVERYTHING. Nothing below this loop has run yet, and no file is touched here.
        for (i in 0 until edits.length()) {
            val e = edits.optJSONObject(i) ?: throw IllegalArgumentException("Edit #${i + 1} is not an object")
            val rawPath = e.opt("path") as? String ?: throw IllegalArgumentException("Edit #${i + 1} is missing a text path")
            val rel = localWorkspaceRelativePath(rawPath)
            require(seen.add(rel.lowercase())) { "Duplicate path in edit batch: $rel" }
            require(!WorkspaceTransaction.isGitInternal(rel)) { "Refusing to edit Git internals: $rel" }
            require(!WorkspaceTransaction.hasBinaryExtension(rel)) { "Refusing to edit a binary file: $rel" }
            val originalBytes = localWorkspaceReadBytes(rel, WorkspaceTransaction.MAX_FILE_BYTES)
                ?: throw IllegalArgumentException("Not a readable text file within the 1 MB limit: $rel")
            val original = WorkspaceTransaction.decodeStrictUtf8(originalBytes)
                ?: throw IllegalArgumentException("Refusing to edit a file that is not valid UTF-8 text: $rel")
            if (e.has("expected_content")) {
                val expected = e.opt("expected_content") as? String
                    ?: throw IllegalArgumentException("expected_content must be text for $rel")
                require(WorkspaceTransaction.encodeUtf8Strict(expected).contentEquals(originalBytes)) {
                    "File changed after the language-server preview was created: $rel. No files were changed."
                }
            }
            val hasContent = e.has("content")
            val hasOldText = e.has("old_text")
            require(hasContent != hasOldText) { "Edit for $rel must provide either content or old_text, not both and not neither" }
            val updated: String = if (hasContent) {
                e.opt("content") as? String ?: throw IllegalArgumentException("content must be text for $rel")
            } else {
                val old: String = (e.opt("old_text") as? String)?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalArgumentException("old_text is required for $rel")
                val replacement: String = if (e.has("new_text")) (e.opt("new_text") as? String ?: throw IllegalArgumentException("new_text must be text for $rel")) else ""
                val replaceAll = e.optBoolean("replace_all", false)
                val n = original.split(old).size - 1
                require(n > 0) { "old_text not found in $rel — nothing was changed" }
                require(n == 1 || replaceAll) { "old_text appears $n times in $rel; pass replace_all:true — nothing was changed" }
                if (replaceAll) original.split(old).joinToString(replacement) else original.replaceFirst(old, replacement)
            }
            items.add(WorkspaceTransaction.Item(rel, originalBytes, WorkspaceTransaction.encodeUtf8Strict(updated)))
        }
        WorkspaceTransaction.validate(items)
        // Phase 2: native approval, then verified writes with reverse-order rollback (see WorkspaceTransaction).
        val changedPaths = items.filter { it.changed() }.map { it.path }
        val summary = WorkspaceTransaction.summarize("${changedPaths.size} file(s) will be edited", changedPaths)
        val outcome = WorkspaceTransaction.execute(items, workspaceTxIo(), workspaceTxApproval(), "Apply batch edit", summary)
        if (!outcome.ok) return workspaceTxFailure(outcome)
        val results = JSONArray()
        for (item in items) results.put(JSONObject().put("path", item.path).put("bytes", item.updated.size).put("changed", item.changed()))
        return JSONObject().put("ok", true).put("applied", outcome.applied).put("results", results)
    }

    // LIMITATION (also returned to the caller as "note"): this is a plain-text, identifier-boundary
    // rename. It is NOT language-aware: it also renames same-named identifiers on unrelated types,
    // text in comments and strings, and keys in data files. Scanning and planning live in
    // WorkspaceRenamePlanner (pure JVM, covered by tests/java); nothing is written until approval.
    private fun localIndexRename(body: JSONObject): JSONObject {
        val symbol = ((body.opt("symbol") as? String) ?: "").trim()
        val newName = ((body.opt("new_name") as? String) ?: "").trim()
        val dryRun = body.optBoolean("dry_run", false)
        // Phase 1: complete, read-only scan. Any gap in the scan refuses the whole rename.
        val (inventory, truncated) = localWorkspaceInventory(2400)
        val entries = inventory.map { WorkspaceRenamePlanner.Entry(it.path, it.directory, it.size) }
        val plan = WorkspaceRenamePlanner.build(symbol, newName, entries, truncated, workspaceTxIo())
        val files = JSONArray()
        for (i in plan.items.indices) files.put(JSONObject().put("path", plan.items[i].path).put("changed", plan.counts[i]).put("skipped", false))
        val result = JSONObject().put("symbol", symbol).put("newName", newName).put("totalReplacements", plan.totalReplacements)
            .put("files", files).put("generatedFilesExcluded", JSONArray(plan.generatedExcluded)).put("note", WorkspaceRenamePlanner.NOTE)
        if (plan.items.isEmpty()) return result.put("ok", true)
        WorkspaceTransaction.validate(plan.items)
        if (dryRun) return result.put("ok", true).put("dryRun", true).put("applied", false)

        // Phase 2: native approval for the complete plan, then verified writes with rollback.
        val summary = WorkspaceTransaction.summarize("$symbol → $newName: ${plan.totalReplacements} replacement(s) in ${plan.items.size} file(s)", plan.items.map { it.path })
        val outcome = WorkspaceTransaction.execute(plan.items, workspaceTxIo(), workspaceTxApproval(), "Rename symbol", summary)
        if (!outcome.ok) {
            return workspaceTxFailure(outcome).put("symbol", symbol).put("newName", newName).put("totalReplacements", 0).put("files", JSONArray())
        }
        return result.put("ok", true).put("applied", true)
    }

    /**
     * Developer-intelligence endpoints for the Android Local/SAF workspace. Desktop builds
     * run tsc/eslint/ruff/npm here, but Android cannot spawn those tools. We still return
     * the exact response shapes the shared Web UI expects, with real workspace-derived data
     * where possible (manifests, scripts, basic health) and honest "unavailable" notes
     * elsewhere, so the tools report facts instead of a 501 stub error.
     */
    private fun localDevEndpoint(pathname: String, body: JSONObject): JSONObject {
        val notes = JSONArray().put("Android Local workspace: desktop linters/type-checkers/test runners are not available on-device.")
        return when (pathname) {
            "/dev/phase15-selftest" -> localPhase15SelfTest()
            "/dev/security-selftest" -> localSecurityEnvironmentSelfTest()
            "/dev/health" -> {
                val items = localWorkspaceInventory(1800).first.map { it.path }.toSet()
                val checks = JSONObject()
                    .put("hasManifest", items.any { it == "package.json" || it == "pyproject.toml" || it == "build.gradle" || it == "build.gradle.kts" })
                    .put("hasReadme", items.any { it.startsWith("README", true) })
                    .put("hasGit", items.any { it == ".git" })
                    .put("hasTests", items.any { it.startsWith("test", true) || it.startsWith("src/test", true) || it.contains("__tests__") })
                val issues = JSONArray()
                if (!checks.optBoolean("hasManifest")) issues.put("No recognized project manifest found")
                val good = listOf("hasManifest", "hasReadme", "hasGit", "hasTests").count { checks.optBoolean(it) }
                JSONObject().put("score", good * 25).put("issues", issues).put("checks", checks)
            }
            "/dev/deps" -> {
                val manifests = JSONObject()
                val deps = JSONArray(); val devDeps = JSONArray()
                val pkg = localWorkspaceRead("package.json", 180_000)
                if (pkg != null) {
                    try {
                        val obj = JSONObject(pkg)
                        manifests.put("package.json", true)
                        obj.optJSONObject("dependencies")?.let { d -> d.keys().forEach { deps.put(JSONObject().put("name", it).put("spec", d.opt(it)).put("ecosystem", "npm")) } }
                        obj.optJSONObject("devDependencies")?.let { d -> d.keys().forEach { devDeps.put(JSONObject().put("name", it).put("spec", d.opt(it)).put("ecosystem", "npm")) } }
                    } catch (_: Exception) { }
                }
                val req = localWorkspaceRead("requirements.txt", 180_000)
                if (req != null) {
                    manifests.put("requirements.txt", true)
                    req.lineSequence().map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("#") }.forEach {
                        deps.put(JSONObject().put("name", it).put("ecosystem", "pypi"))
                    }
                }
                val pyproj = localWorkspaceRead("pyproject.toml", 180_000)
                if (pyproj != null) manifests.put("pyproject.toml", true)
                JSONObject().put("manifests", manifests).put("dependencies", deps).put("devDependencies", devDeps)
                    .put("counts", JSONObject().put("dependencies", deps.length()).put("devDependencies", devDeps.length()))
                    .put("notes", notes)
            }
            "/dev/tests" -> {
                val commands = JSONArray()
                val pkg = localWorkspaceRead("package.json", 180_000)
                if (pkg != null) {
                    try {
                        val scripts = JSONObject(pkg).optJSONObject("scripts")
                        if (scripts?.has("test") == true) commands.put(JSONObject().put("command", "npm test").put("source", "package.json").put("script", "test"))
                    } catch (_: Exception) { }
                }
                JSONObject().put("ran", false).put("commands", commands).put("note", "Test commands can be detected but not executed in the Android Local workspace. Run them in a desktop/Codespace workspace.")
            }
            "/dev/lint" -> JSONObject().put("toolsUsed", JSONArray()).put("count", 0).put("issues", JSONArray()).put("notes", notes)
            "/dev/diagnostics" -> JSONObject().put("toolsUsed", JSONArray()).put("diagnostics", JSONArray()).put("notes", notes)
            "/dev/format" -> JSONObject().put("formatted", false).put("command", "").put("exitCode", -1)
                .put("output", "Formatting tools are not available in the Android Local workspace.").put("notes", notes)
            "/dev/unused" -> JSONObject().put("unused", JSONArray()).put("scannedSymbols", 0)
                .put("note", "Unused-symbol analysis is not available in the Android Local workspace.")
            "/ext/package/inspect" -> JSONObject().put("name", body.optString("name", ""))
                .put("note", "Package inspection is not available in the Android Local workspace.")
            else -> JSONObject().put("note", "Unknown dev endpoint")
        }
    }

    private fun localProjectUnderstand(): JSONObject {
        val (items, truncated) = localWorkspaceInventory()
        val files = items.filter { !it.directory }
        val langs = JSONObject()
        files.forEach { item ->
            val ext = item.path.substringAfterLast('.', "").lowercase().let { if (it.isEmpty()) "[no extension]" else ".$it" }
            langs.put(ext, langs.optInt(ext) + 1)
        }
        val top = org.json.JSONArray()
        items.map { it.path.substringBefore('/') }.distinct().take(80).forEach { top.put(it) }
        val manifests = listOf("package.json", "pyproject.toml", "requirements.txt", "Pipfile", "Cargo.toml", "go.mod", "composer.json", "Gemfile", "pom.xml", "build.gradle", "build.gradle.kts", "pubspec.yaml", "index.html", "README.md", "vite.config.ts", "vite.config.js", "next.config.js", "next.config.mjs", "angular.json", "manage.py", "artisan", "Dockerfile")
        val present = org.json.JSONArray()
        val texts = JSONObject()
        manifests.filter { f -> files.any { it.path == f } }.forEach { f -> present.put(f); localWorkspaceRead(f, 24_000)?.let { texts.put(f, it) } }
        val packageJson = try { JSONObject(texts.optString("package.json", "{}")) } catch (_: Exception) { JSONObject() }
        val deps = JSONObject().apply { packageJson.optJSONObject("dependencies")?.let { d -> d.keys().forEach { put(it, d.opt(it)) } }; packageJson.optJSONObject("devDependencies")?.let { d -> d.keys().forEach { put(it, d.opt(it)) } } }
        val frameworks = linkedSetOf<String>()
        val frameworkMap = listOf("react" to "React", "vue" to "Vue", "svelte" to "Svelte", "next" to "Next.js", "vite" to "Vite", "@angular/core" to "Angular", "express" to "Express", "fastify" to "Fastify", "electron" to "Electron", "typescript" to "TypeScript")
        frameworkMap.forEach { (dep, label) -> if (deps.has(dep)) frameworks.add(label) }
        if (texts.has("composer.json")) {
            val composer = try { JSONObject(texts.optString("composer.json")) } catch (_: Exception) { JSONObject() }
            val cdeps = composer.optJSONObject("require") ?: JSONObject()
            if (cdeps.has("laravel/framework")) frameworks.add("Laravel")
            if (cdeps.has("symfony/framework-bundle")) frameworks.add("Symfony")
        }
        if (texts.has("requirements.txt") || texts.has("pyproject.toml")) frameworks.add("Python project")
        if (texts.has("Cargo.toml")) frameworks.add("Rust")
        if (texts.has("go.mod")) frameworks.add("Go")
        if (texts.has("pubspec.yaml")) frameworks.add("Flutter/Dart")
        if (texts.has("pom.xml") || texts.has("build.gradle") || texts.has("build.gradle.kts")) frameworks.add("Java/JVM")
        val scripts = JSONObject(); packageJson.optJSONObject("scripts")?.let { src -> src.keys().asSequence().take(40).forEach { scripts.put(it, src.optString(it).take(300)) } }
        val entries = org.json.JSONArray()
        files.map { it.path }.filter { it.matches(Regex("^(src/)?(main|index|app|server)\\.(js|jsx|ts|tsx|mjs|cjs|py|java|go|rs)$", RegexOption.IGNORE_CASE)) || it in listOf("artisan", "manage.py", "main.dart") }.take(50).forEach { entries.put(it) }
        val recommended = org.json.JSONArray()
        if (scripts.has("test")) recommended.put(JSONObject().put("kind", "test").put("command", "npm test").put("reason", "package.json defines a test script"))
        if (scripts.has("build")) recommended.put(JSONObject().put("kind", "build").put("command", "npm run build").put("reason", "package.json defines a build script"))
        if (scripts.has("lint")) recommended.put(JSONObject().put("kind", "lint").put("command", "npm run lint").put("reason", "package.json defines a lint script"))
        val important = org.json.JSONArray()
        files.map { it.path }.filter { it.matches(Regex("(^|/)(src|app|pages|routes|api|server|backend|frontend|tests?|components|lib|config)(/|$)", RegexOption.IGNORE_CASE)) || it.substringAfterLast('/').startsWith("README", true) }.take(160).forEach { important.put(it) }
        return JSONObject().put("ok", true).put("root", activeWorkspacePath()).put("scannedAt", java.time.Instant.now().toString())
            .put("limits", JSONObject().put("maxFiles", 1800).put("manifestBytes", 180000)).put("fileCount", files.size).put("truncated", truncated)
            .put("topLevel", top).put("languageCounts", langs).put("frameworks", org.json.JSONArray(frameworks.toList()))
            .put("entryCandidates", entries).put("importantFiles", important).put("manifests", present).put("scripts", scripts)
            .put("recommendedCommands", recommended).put("projectType", frameworks.joinToString(", ").ifBlank { "Unknown / mixed project" })
            .put("notes", org.json.JSONArray().put("Scan uses filenames and selected manifest/config files only.").put("Secret-like files and source file contents are not included in this report.").put("Detected commands are suggestions only; none were executed."))
    }

    // ---------------------------------------------------------------- Phase 12 internal support
    // These routes are intentionally headless: no UI controls are added. They reuse the existing
    // project scanner, workspace state and permission-controlled file APIs; snapshots live in
    // app-private storage, never inside the user's workspace.
    private val phase12Dir: File by lazy { File(filesDir, "phase12").apply { mkdirs() } }
    private val phase12HistoryFile: File get() = File(phase12Dir, "history.json")

    private fun phase12TaskId(raw: String): String {
        val id = raw.trim()
        require(id.matches(Regex("^[A-Za-z0-9_-]{1,64}$"))) { "Invalid Phase 12 task id" }
        return id
    }

    private fun phase12SnapshotPath(raw: String): String {
        val p = raw.trim().replace('\\', '/')
        require(p.isNotBlank() && p.length <= 512 && !p.split('/').any { it == ".." || it == "." }) { "Invalid Phase 12 snapshot path" }
        require(!Regex("(^|/)(\\.env(\\..*)?|\\.git/|\\.ssh/|id_rsa|\\.npmrc|\\.aws/)", RegexOption.IGNORE_CASE).containsMatchIn(p)) { "Sensitive files are never snapshotted" }
        return p
    }

    /** Real project scan + real workspace state + real git status, in one read-only call. */
    private fun localPhase12Context(): JSONObject {
        val git = try { localGitStatus() } catch (e: Exception) { JSONObject().put("isRepo", false).put("error", (e.message ?: "Git status unavailable").take(200)) }
        return JSONObject().put("ok", true).put("project", localProjectUnderstand())
            .put("workspace", activeWorkspaceState()).put("git", git)
            .put("notes", "Project scan uses the existing CodeSpace scanner; no files are modified.")
    }

    private fun localPhase12SnapshotSave(body: JSONObject): JSONObject {
        val id = phase12TaskId(body.optString("taskId", ""))
        val input = body.optJSONArray("files") ?: throw IllegalArgumentException("Missing snapshot files")
        require(input.length() in 1..200) { "A snapshot must contain 1-200 files" }
        val files = org.json.JSONArray()
        for (i in 0 until input.length()) {
            val item = input.optJSONObject(i) ?: continue
            val path = phase12SnapshotPath(item.optString("path", ""))
            val content = item.optString("content", "")
            require(content.length <= 1_000_000) { "Snapshot file exceeds 1 MB: $path" }
            files.put(JSONObject().put("path", path).put("content", content).put("exists", true))
        }
        val out = File(phase12Dir, "snap_$id.json")
        val tmp = File(phase12Dir, "snap_$id.tmp")
        val payload = JSONObject().put("taskId", id).put("createdAt", System.currentTimeMillis()).put("files", files)
        tmp.writeText(payload.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(out)) { tmp.copyTo(out, true); tmp.delete() }
        return JSONObject().put("ok", true).put("taskId", id).put("count", files.length())
    }

    private fun localPhase12SnapshotLoad(body: JSONObject): JSONObject {
        val id = phase12TaskId(body.optString("taskId", ""))
        val file = File(phase12Dir, "snap_$id.json")
        require(file.isFile) { "No snapshot exists for this repair task" }
        val saved = try { JSONObject(file.readText(Charsets.UTF_8)) } catch (_: Exception) { throw IllegalStateException("Repair snapshot is unreadable") }
        return JSONObject().put("ok", true).put("taskId", id)
            .put("createdAt", saved.optLong("createdAt", 0L))
            .put("files", saved.optJSONArray("files") ?: org.json.JSONArray())
    }

    private fun localPhase12HistoryAppend(body: JSONObject): JSONObject {
        val record = JSONObject(body.toString())
        record.put("at", System.currentTimeMillis())
        record.put("taskId", phase12TaskId(record.optString("taskId", "")))
        val text = record.toString()
        require(text.length <= 40_000) { "Repair history record is too large" }
        synchronized(phase12HistoryFile) {
            val all = if (phase12HistoryFile.isFile) try { org.json.JSONArray(phase12HistoryFile.readText(Charsets.UTF_8)) } catch (_: Exception) { org.json.JSONArray() } else org.json.JSONArray()
            all.put(record)
            while (all.length() > 50) all.remove(0)
            val tmp = File(phase12Dir, "history.tmp")
            tmp.writeText(all.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(phase12HistoryFile)) { tmp.copyTo(phase12HistoryFile, true); tmp.delete() }
        }
        return JSONObject().put("ok", true).put("taskId", record.optString("taskId")).put("count", 1)
    }

    private fun localPhase12HistoryList(body: JSONObject): JSONObject {
        val limit = body.optInt("limit", 20).coerceIn(1, 50)
        val all = if (phase12HistoryFile.isFile) try { org.json.JSONArray(phase12HistoryFile.readText(Charsets.UTF_8)) } catch (_: Exception) { org.json.JSONArray() } else org.json.JSONArray()
        val out = org.json.JSONArray()
        for (i in maxOf(0, all.length() - limit) until all.length()) {
            val r = all.optJSONObject(i) ?: continue
            out.put(JSONObject().put("taskId", r.optString("taskId")).put("at", r.optLong("at", 0L))
                .put("status", r.optString("status")).put("problem", r.optString("problem").take(200))
                .put("verification", r.optJSONObject("verification")?.optBoolean("ok", false) ?: false)
                .put("rollback", r.optBoolean("rollback", false)))
        }
        return JSONObject().put("ok", true).put("records", out).put("total", all.length())
    }

    // ---------------------------------------------------------------- Phase 14 internal support
    // Headless reliability additions: real terminal metadata persistence, stale-process
    // reconciliation, an honest permission snapshot and a redacted approval audit log.
    // No UI control, setting, engine or remote route is added.
    private val phase14Dir: File by lazy { File(filesDir, "phase14").apply { mkdirs() } }
    private val phase14TerminalFile: File get() = File(phase14Dir, "terminals.json")
    private val phase14AuditFile: File get() = File(phase14Dir, "approval-audit.json")

    private fun phase14RecordApproval(action: String, decision: String) {
        val mode = prefs.getString("uwb_perm_mode", "smart") ?: "smart"
        val record = JSONObject().put("at", System.currentTimeMillis()).put("action", action.take(120))
            .put("decision", decision).put("mode", mode)
        runCatching {
            synchronized(phase14AuditFile) {
                val all = if (phase14AuditFile.isFile) try { org.json.JSONArray(phase14AuditFile.readText(Charsets.UTF_8)) } catch (_: Exception) { org.json.JSONArray() } else org.json.JSONArray()
                all.put(record)
                while (all.length() > 200) all.remove(0)
                val tmp = File(phase14Dir, "audit.tmp")
                tmp.writeText(all.toString(), Charsets.UTF_8)
                if (!tmp.renameTo(phase14AuditFile)) { tmp.copyTo(phase14AuditFile, true); tmp.delete() }
            }
        }
    }

    private fun phase14TerminalRemember(session: NativeTerminalSession) {
        if (session.process == null && session.ptyPid <= 0) return
        val record = JSONObject().put("id", session.id).put("pid", if (session.ptyPid > 0) session.ptyPid else -1)
            .put("cwd", session.cwd).put("shell", session.shell).put("command", session.command.take(300))
            .put("startedAt", session.startedAt)
        runCatching {
            synchronized(phase14TerminalFile) {
                val all = if (phase14TerminalFile.isFile) try { org.json.JSONArray(phase14TerminalFile.readText(Charsets.UTF_8)) } catch (_: Exception) { org.json.JSONArray() } else org.json.JSONArray()
                val kept = org.json.JSONArray()
                for (i in 0 until all.length()) {
                    val old = all.optJSONObject(i) ?: continue
                    if (old.optString("id") != session.id) kept.put(old)
                }
                kept.put(record)
                while (kept.length() > 40) kept.remove(0)
                val tmp = File(phase14Dir, "terminals.tmp")
                tmp.writeText(kept.toString(), Charsets.UTF_8)
                if (!tmp.renameTo(phase14TerminalFile)) { tmp.copyTo(phase14TerminalFile, true); tmp.delete() }
            }
        }
    }

    private fun phase14TerminalForget(id: String) {
        runCatching {
            synchronized(phase14TerminalFile) {
                if (!phase14TerminalFile.isFile) return@synchronized
                val all = try { org.json.JSONArray(phase14TerminalFile.readText(Charsets.UTF_8)) } catch (_: Exception) { return@synchronized }
                val kept = org.json.JSONArray()
                for (i in 0 until all.length()) {
                    val old = all.optJSONObject(i) ?: continue
                    if (old.optString("id") != id) kept.put(old)
                }
                val tmp = File(phase14Dir, "terminals.tmp")
                tmp.writeText(kept.toString(), Charsets.UTF_8)
                if (!tmp.renameTo(phase14TerminalFile)) { tmp.copyTo(phase14TerminalFile, true); tmp.delete() }
            }
        }
    }

    /** Called once at app start: metadata left from a previous process means the app died.
     *  Only a PID whose /proc/cwd and cmdline still match the recorded session is signalled. */
    private fun phase14ReconcileTerminals(): JSONObject {
        var scanned = 0; var stale = 0; var stopped = 0
        val errors = org.json.JSONArray()
        val remaining = org.json.JSONArray()
        val all = if (phase14TerminalFile.isFile) try { org.json.JSONArray(phase14TerminalFile.readText(Charsets.UTF_8)) } catch (_: Exception) { org.json.JSONArray() } else org.json.JSONArray()
        for (i in 0 until all.length()) {
            val rec = all.optJSONObject(i) ?: continue
            scanned++
            val pid = rec.optInt("pid", -1)
            val proc = File("/proc/$pid")
            var matched = false
            if (pid > 0 && proc.isDirectory) {
                val cwd = try { File(proc, "cwd").canonicalPath } catch (_: Exception) { "" }
                val cmd = try { String(File(proc, "cmdline").readBytes(), Charsets.UTF_8).replace('\u0000', ' ') } catch (_: Exception) { "" }
                val shell = rec.optString("shell", "sh")
                matched = cwd == rec.optString("cwd", "") && cmd.contains(shell)
            }
            if (matched) {
                val rc = try { NativePty.stopProcessGroup(pid) } catch (e: Exception) { Int.MIN_VALUE }
                if (rc == 0) stopped++ else { errors.put("pid=$pid stopResult=$rc"); remaining.put(rec) }
            } else stale++
        }
        if (remaining.length() == 0) runCatching { phase14TerminalFile.delete() }
        else runCatching {
            val tmp = File(phase14Dir, "terminals.tmp")
            tmp.writeText(remaining.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(phase14TerminalFile)) { tmp.copyTo(phase14TerminalFile, true); tmp.delete() }
        }
        return JSONObject().put("ok", errors.length() == 0).put("scanned", scanned).put("stale", stale)
            .put("stopped", stopped).put("errors", errors)
            .put("note", "Session metadata is not reattached; PTY file descriptors cannot survive app process death.")
    }

    private fun localWorkflowStatus(): JSONObject {
        val sessions = org.json.JSONArray()
        val terminals = try { localTerminalList().optJSONArray("terminals") } catch (_: Exception) { null } ?: org.json.JSONArray()
        for (i in 0 until terminals.length()) {
            val t = terminals.optJSONObject(i) ?: continue
            val running = !t.optBoolean("exited", false)
            sessions.put(JSONObject().put("id", t.optString("id")).put("name", t.optString("name", t.optString("command", "terminal").take(80)))
                .put("running", running).put("status", if (running) "running" else "stopped")
                .put("signal", JSONObject.NULL).put("exitCode", t.opt("code"))
                .put("cwd", t.optString("cwd")).put("result", t.optString("command").take(200)))
        }
        return JSONObject().put("ok", true).put("sessions", sessions)
            .put("note", "Real Android terminal sessions only; no simulated workflow stages or dev-server URLs.")
    }

    private fun localPermissionGet(): JSONObject {
        val mode = prefs.getString("uwb_perm_mode", "smart") ?: "smart"
        return JSONObject().put("ok", true).put("mode", mode).put("source", "native")
            .put("sensitiveOperationsRequireApproval", true)
            .put("note", "Read-only snapshot of the single native permission mode. /perm/set is intentionally absent: settings stay in the existing UI.")
    }

    private fun localAuditList(body: JSONObject): JSONObject {
        val limit = body.optInt("limit", 20).coerceIn(1, 100)
        val all = if (phase14AuditFile.isFile) try { org.json.JSONArray(phase14AuditFile.readText(Charsets.UTF_8)) } catch (_: Exception) { org.json.JSONArray() } else org.json.JSONArray()
        val out = org.json.JSONArray()
        for (i in maxOf(0, all.length() - limit) until all.length()) all.optJSONObject(i)?.let { out.put(it) }
        return JSONObject().put("ok", true).put("records", out).put("total", all.length())
    }

    /**
     * Item 8: debug-only on-device probe for the production child-process environment policy.
     * It launches only Android's system env utility, never executes workspace code, never
     * changes permission settings, and returns check names/status only (never environment values).
     */
    private fun localSecurityEnvironmentSelfTest(): JSONObject {
        require(BuildConfig.DEBUG) { "Security environment self-test is available only in debug builds" }

        val checks = JSONArray()
        var passed = 0
        fun record(name: String, ok: Boolean) {
            checks.put(JSONObject().put("name", name).put("ok", ok))
            if (ok) passed++
        }

        val marker = "codespace-security-probe-" + java.util.UUID.randomUUID().toString().replace("-", "")
        val builder = ProcessBuilder("/system/bin/env").redirectErrorStream(true)
        val inherited = builder.environment().toMap()
        val poisoned = linkedMapOf(
            "JAVA_TOOL_OPTIONS" to "-Dcodespace.security.selftest=must-not-leak",
            "_JAVA_OPTIONS" to "-Dcodespace.security.selftest=must-not-leak",
            "NODE_OPTIONS" to "--require=${File(cacheDir, ".codespace-selftest-${marker.takeLast(12)}.js").absolutePath}",
            "NODE_PATH" to File(cacheDir, ".codespace-selftest-modules-${marker.takeLast(12)}").absolutePath,
            "HTTP_PROXY" to "http://127.0.0.1:9",
            "HTTPS_PROXY" to "http://127.0.0.1:9",
            "API_ACCESS_TOKEN" to "codespace-selftest-secret-must-not-leak",
            "LD_PRELOAD" to File(cacheDir, ".codespace-selftest-${marker.takeLast(12)}.so").absolutePath,
            "LD_AUDIT" to File(cacheDir, ".codespace-selftest-audit-${marker.takeLast(12)}.so").absolutePath
        )
        poisoned.forEach { (key, value) -> builder.environment()[key] = value }

        val explicit = linkedMapOf(
            "HOME" to filesDir.canonicalPath,
            "TMPDIR" to cacheDir.canonicalPath,
            "PWD" to filesDir.canonicalPath,
            "PATH" to "/system/bin:/system/xbin",
            "LANG" to "C.UTF-8",
            "CODESPACE_SECURITY_PROBE" to marker
        )
        AndroidChildProcessEnvironment.configure(builder, explicit)
        val configured = builder.environment()
        record("inherited_proxy_java_node_secret_and_loader_variables_removed", poisoned.keys.none(configured::containsKey))
        record("explicit_child_environment_preserved", explicit.all { (key, value) -> configured[key] == value })

        fun normalizedAbsolute(value: String): Boolean = value.startsWith("/") &&
            value.toByteArray(Charsets.UTF_8).size <= 4096 &&
            value.removePrefix("/").split('/').none { it.isEmpty() || it == "." || it == ".." }
        fun expectedAndroidPath(key: String, value: String): Boolean = when (key) {
            "ANDROID_ROOT" -> value == "/system"
            "ANDROID_DATA" -> value == "/data"
            "ANDROID_STORAGE" -> value == "/storage"
            "ANDROID_RUNTIME_ROOT" -> value == "/apex/com.android.runtime"
            "ANDROID_TZDATA_ROOT" -> value == "/apex/com.android.tzdata"
            "EXTERNAL_STORAGE" -> normalizedAbsolute(value) && (value == "/storage" || value.startsWith("/storage/"))
            else -> false
        }
        val androidKeys = listOf("ANDROID_ROOT", "ANDROID_DATA", "ANDROID_STORAGE", "ANDROID_RUNTIME_ROOT", "ANDROID_TZDATA_ROOT", "EXTERNAL_STORAGE")
        val androidPathsOk = androidKeys.all { key ->
            val original = inherited[key]
            if (original != null && expectedAndroidPath(key, original)) configured[key] == original else !configured.containsKey(key)
        }
        record("android_runtime_roots_are_validated", androidPathsOk)

        val libraryRoots = listOf("/system/", "/system_ext/", "/apex/", "/vendor/", "/product/", "/odm/", "/data/user/0/com.codespace.android/")
        val loaderPath = configured["LD_LIBRARY_PATH"]
        val loaderPathsOk = loaderPath == null || loaderPath.split(':').all { path ->
            normalizedAbsolute(path) && (libraryRoots.any(path::startsWith) ||
                (path.startsWith("/data/app/") && path.contains("/com.codespace.android")))
        }
        record("native_library_paths_are_bounded_to_trusted_android_and_app_roots", loaderPathsOk)

        var childStarted = false
        var childExited = false
        var childOutputMatches = false
        var childOutputBounded = true
        var childReaderAlive = false
        try {
            val process = builder.start()
            childStarted = true
            val output = java.io.ByteArrayOutputStream()
            val overflow = java.util.concurrent.atomic.AtomicBoolean(false)
            val reader = Thread({
                try {
                    process.inputStream.use { input ->
                        val buffer = ByteArray(4096)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (output.size() + count <= 32 * 1024) output.write(buffer, 0, count)
                            else overflow.set(true) // Continue draining without retaining more output.
                        }
                    }
                } catch (_: Exception) { }
            }, "codespace-security-selftest-reader").apply { isDaemon = true; start() }
            val finished = process.waitFor(3, TimeUnit.SECONDS)
            if (!finished) {
                process.destroy()
                if (!process.waitFor(500, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                    process.waitFor(500, TimeUnit.MILLISECONDS)
                }
            }
            reader.join(1000)
            childReaderAlive = reader.isAlive
            childOutputBounded = !overflow.get() && output.size() <= 32 * 1024
            childExited = finished && process.exitValue() == 0 && !childReaderAlive
            val lines = output.toString("UTF-8").lineSequence().filter { it.contains('=') }.toList()
            val childNames = lines.map { it.substringBefore('=') }.toSet()
            val childMarker = lines.any { it == "CODESPACE_SECURITY_PROBE=$marker" }
            val leaked = poisoned.keys.any(childNames::contains)
            childOutputMatches = childMarker && !leaked && explicit.keys.all(childNames::contains)
        } catch (_: Exception) {
            childStarted = false
        }
        record("real_android_child_process_started", childStarted)
        record("real_android_child_process_exited_cleanly", childExited)
        record("child_process_contains_explicit_marker_and_no_poisoned_variables", childOutputMatches)
        record("child_process_output_is_bounded", childOutputBounded)

        val guard = ProcessBuilder("/system/bin/true")
        guard.environment()["CODESPACE_SELFTEST_SENTINEL"] = marker
        val beforeInvalidConfig = guard.environment().toMap()
        val invalidRejected = runCatching {
            AndroidChildProcessEnvironment.configure(guard, mapOf("LD_PRELOAD" to "/data/local/tmp/blocked.so"))
        }.isFailure
        record("reserved_loader_override_is_rejected", invalidRejected)
        record("invalid_configuration_is_rejected_before_environment_mutation", invalidRejected && guard.environment().toMap() == beforeInvalidConfig)

        val failed = checks.length() - passed
        return JSONObject()
            .put("ok", failed == 0)
            .put("platform", "android")
            .put("sdk", Build.VERSION.SDK_INT)
            .put("passed", passed)
            .put("failed", failed)
            .put("checks", checks)
            .put("note", "Debug-only ProcessBuilder environment self-test. This does not test MCP/LSP live servers or create an OS-level sandbox.")
    }

    /** Phase 15: debug-only, headless integration test that drives the REAL local terminal
     *  implementation. It never changes permission mode and never modifies the workspace.
     *  A caller with an "all" permission mode gets real PTY/write/read/resize/signal steps;
     *  otherwise privileged steps are explicitly reported as skipped, never as passed. */
    private fun localPhase15SelfTest(): JSONObject {
        require(BuildConfig.DEBUG) { "Phase 15 self-test is available only in debug builds" }
        val results = org.json.JSONArray()
        fun step(name: String, block: () -> JSONObject) {
            val row = try { JSONObject().put("name", name).put("ok", true).put("data", block()) }
            catch (e: Exception) { JSONObject().put("name", name).put("ok", false).put("error", (e.message ?: e.javaClass.simpleName).take(300)) }
            results.put(row)
        }
        val auto = (prefs.getString("uwb_perm_mode", "smart") ?: "smart") == "all"
        step("secret_env_rejected") {
            var rejected = false
            try { terminalEnvEntries(JSONObject().put("env", JSONObject().put("API_KEY", "x"))) }
            catch (e: Exception) { rejected = e.message?.contains("Sensitive", true) == true }
            if (!rejected) throw IllegalStateException("Sensitive API_KEY was not rejected")
            JSONObject().put("rejected", true)
        }
        step("permission_state") { localPermissionGet() }
        step("workflow_status") { localWorkflowStatus() }
        step("audit_list") { localAuditList(JSONObject().put("limit", 5)) }
        if (!auto) {
            step("terminal_real_operations") { JSONObject().put("skipped", true).put("reason", "Permission mode is not 'all'; approval dialog is required before terminal/command operations") }
            step("background_cancellation") { JSONObject().put("skipped", true).put("reason", "Permission mode is not 'all'; approval dialog is required before command execution") }
        } else {
            step("terminal_real_operations") {
                val start = localTerminalStart(JSONObject().put("shell", "sh").put("env", JSONObject().put("P15_PROBE", "ok")))
                val id = start.optString("id")
                try {
                    val written = localTerminalWrite(JSONObject().put("id", id).put("data", "echo P15_OK\n"))
                    var seen = false
                    for (i in 0 until 40) {
                        val read = localTerminalRead(JSONObject().put("id", id).put("since", 0))
                        if (read.optString("data").contains("P15_OK")) { seen = true; break }
                        Thread.sleep(100)
                    }
                    val resized = localTerminalResize(JSONObject().put("id", id).put("cols", 100).put("rows", 30))
                    val info = localTerminalInfo(JSONObject().put("id", id))
                    if (!seen) throw IllegalStateException("Real PTY output did not contain P15_OK")
                    JSONObject().put("id", id).put("written", written.optInt("written")).put("outputSeen", seen)
                        .put("resized", resized.optBoolean("resized")).put("metadata", info)
                } finally { localTerminalStop(id) }
            }
            step("multiple_sessions") {
                val a = localTerminalStart(JSONObject().put("shell", "sh"))
                val b = localTerminalStart(JSONObject().put("shell", "sh"))
                try {
                    val list = localTerminalList().optJSONArray("terminals") ?: org.json.JSONArray()
                    val count = (0 until list.length()).count { list.optJSONObject(it)?.optString("id") in setOf(a.optString("id"), b.optString("id")) }
                    JSONObject().put("first", a.optString("id")).put("second", b.optString("id")).put("visible", count)
                } finally { localTerminalStop(a.optString("id")); localTerminalStop(b.optString("id")) }
            }
            step("background_cancellation") {
                val run = localTerminalRun(JSONObject().put("command", "sleep 8").put("background", true))
                val id = run.optString("terminalId")
                val signalled = localTerminalSignal(JSONObject().put("id", id).put("signal", "SIGINT"))
                val read = localTerminalRead(JSONObject().put("id", id).put("since", 0))
                JSONObject().put("id", id).put("signalled", signalled.optBoolean("signaled"))
                    .put("exited", read.optBoolean("exited")).put("code", read.opt("code"))
            }
        }
        step("stale_process_reconciliation") { phase14ReconcileTerminals() }
        val allOk = (0 until results.length()).none { results.optJSONObject(it)?.optBoolean("ok") == false }
        val skipped = (0 until results.length()).count { results.optJSONObject(it)?.optBoolean("skipped") == true }
        return JSONObject().put("ok", allOk).put("autoApproveMode", auto).put("steps", results)
            .put("passed", results.length() - skipped).put("skipped", skipped)
            .put("note", "Real app-local code paths only; no UI automation and no mocked terminal result.")
    }

    /**
     * Resolve and probe every NativePty JNI entry point without spawning a process or
     * opening a PTY. Invalid descriptors/PIDs are intentional and must return the
     * documented errno/no-op results; missing or mismatched exports throw UnsatisfiedLinkError.
     */
    private fun nativePtyStatus(): Pair<Boolean, String> = try {
        val startProbe = NativePty.startWithEnv("", "", "", "", 0, 0, "")
        if (startProbe.size != 3 || startProbe[0] != -1 || startProbe[1] != -1 || startProbe[2] != 22) {
            false to "Native PTY startWithEnv ABI probe returned an unexpected result"
        } else if (NativePty.read(-1, 1) != null) {
            false to "Native PTY read ABI probe returned an unexpected result"
        } else if (NativePty.write(-1, byteArrayOf()) != -9) {
            false to "Native PTY write ABI probe returned an unexpected result"
        } else if (NativePty.resize(-1, 80, 24) != -9) {
            false to "Native PTY resize ABI probe returned an unexpected result"
        } else if (NativePty.waitForExit(-1, 0) != -22) {
            false to "Native PTY waitForExit ABI probe returned an unexpected result"
        } else if (NativePty.stop(-1, -1) != 0) {
            false to "Native PTY stop ABI probe returned an unexpected result"
        } else {
            NativePty.closeFd(-1)
            if (NativePty.signal(-1, -1, "SIGINT") != -22) {
                false to "Native PTY signal ABI probe returned an unexpected result"
            } else if (NativePty.stopProcessGroup(-1) != -22) {
                false to "Native PTY stopProcessGroup ABI probe returned an unexpected result"
            } else true to ""
        }
    } catch (t: Throwable) {
        val root = generateSequence(t) { it.cause }.last()
        false to "Native PTY JNI library is missing or ABI-incompatible (${root.javaClass.simpleName}: ${(root.message ?: "missing JNI symbol").take(180)}). Run android_native_pty_build with Termux, then android_apk_build to compile and package the matching library. A desktop Android NDK build is also supported."
    }

    private fun nativePtyAvailable(): Boolean = nativePtyStatus().first

    /**
     * Rebuild the mismatched ARM64 PTY JNI binary using the user's installed Termux NDK
     * toolchain. This is deliberately a dedicated operation, not a generic Termux shell API.
     */
    private fun localNativePtyBuild(body: JSONObject): JSONObject {
        val current = nativePtyStatus()
        if (current.first) {
            return JSONObject().put("ok", true).put("alreadyAvailable", true)
                .put("message", "The installed PTY JNI ABI already passes its native probes; no rebuild was needed.")
        }
        // Fail fast before asking for a destructive-operation approval. The builder repeats
        // these checks immediately before dispatch to avoid relying on this UI preflight.
        require(AndroidOpenCodeRuntime.isArm64()) {
            "The Termux PTY builder currently supports ARM64 Android devices only."
        }
        require(AndroidOpenCodeRuntime.termuxInstalled(this)) {
            "Termux is not installed. Install the official Termux app before building the ARM64 PTY library."
        }
        require(AndroidOpenCodeRuntime.termuxPermissionGranted(this)) {
            "CodeSpace needs Termux RUN_COMMAND permission. Grant it in Android Settings → Apps → CodeSpace → Permissions before starting the build."
        }
        val state = activeWorkspaceState()
        require(state.optBoolean("available", false)) {
            state.optString("error", "Open the CodeSpace Android source project before rebuilding the PTY library.")
        }
        require(!state.optBoolean("mirrored", false)) {
            "Termux cannot access the app-private SAF execution mirror. Select a direct shared-storage project folder (for example Internal storage/Website) for the native build."
        }
        val workspacePath = state.optString("posixPath", "")
        require(workspacePath.isNotBlank()) { "The selected workspace does not expose a direct filesystem path." }
        val workspaceRoot = File(workspacePath).canonicalFile
        val relativeProject = body.optString("project", ".").trim().ifBlank { "." }
        require(!relativeProject.startsWith("/") && !relativeProject.startsWith("\\") &&
            relativeProject.split('/', '\\').none { it == ".." || it.isBlank() }) {
            "Project must be a safe relative folder inside the opened workspace."
        }
        val projectRoot = File(workspaceRoot, relativeProject).canonicalFile
        require(projectRoot.path == workspaceRoot.path || projectRoot.path.startsWith(workspaceRoot.path + File.separator)) {
            "Project folder resolves outside the opened workspace."
        }
        require(projectRoot.isDirectory) { "The selected Android project folder does not exist." }
        require(AndroidOpenCodeRuntime.workspaceAccessible(this, projectRoot.path)) {
            "Termux cannot read and write the selected project. In Termux run termux-setup-storage, grant shared-storage access, restart Termux and try again."
        }
        require(File(projectRoot, "app/src/main/cpp/native-pty.cpp").isFile &&
            File(projectRoot, "app/build.gradle").isFile &&
            (File(projectRoot, "settings.gradle").isFile || File(projectRoot, "settings.gradle.kts").isFile)) {
            "The selected folder is not the CodeSpace Android source root. Expected app/src/main/cpp/native-pty.cpp and app/build.gradle."
        }
        if (!requestLocalApproval(
                "Build CodeSpace ARM64 terminal PTY with Termux",
                "Project: ${projectRoot.path}\nSource: app/src/main/cpp/native-pty.cpp\nOutput: app/src/main/termuxJniLibs/arm64-v8a\n\nTermux will run a fixed clang++ build with no shared C++ runtime dependency, verify all nine JNI exports and Android ELF dependencies, and stage only libcodespace_pty.so plus its SHA-256 manifest. The app’s existing libc++_shared.so remains unchanged. It will not install packages or run arbitrary project scripts."
            )) {
            throw SecurityException("The Termux native PTY build was denied or timed out. No build was started.")
        }
        return AndroidTermuxNativePtyBuilder.build(this, projectRoot)
    }

    /** Detect a JDK/Gradle/Android SDK toolchain provisioned for in-app APK builds. */
    private fun detectAndroidBuildToolchain(toolsHome: File, workspace: File): JSONObject {
        val roots = LinkedHashSet<String>()
        System.getenv("CODESPACE_TOOLCHAIN_HOME")?.takeIf { it.isNotBlank() }?.let { roots.add(it) }
        roots.add(File(toolsHome, "toolchain").absolutePath)
        roots.add("/storage/emulated/0/CodeSpaceToolchain")
        roots.add("/storage/emulated/0/Download/CodeSpaceToolchain")
        roots.add("/sdcard/CodeSpaceToolchain")
        roots.add("/sdcard/Download/CodeSpaceToolchain")

        var jdk: File? = null
        var gradle: File? = null
        var sdk: File? = null
        var detectedRoot = ""
        for (rootPath in roots) {
            val root = File(rootPath)
            val candidateJdk = File(root, "jdk")
            if (jdk == null && File(candidateJdk, "bin/java").isFile && File(candidateJdk, "bin/javac").isFile) {
                jdk = candidateJdk
                detectedRoot = root.absolutePath
            }
            val candidateGradle = File(root, "gradle/bin/gradle")
            if (gradle == null && candidateGradle.isFile) {
                gradle = candidateGradle
                if (detectedRoot.isEmpty()) detectedRoot = root.absolutePath
            }
            val candidateSdk = File(root, "android-sdk")
            if (sdk == null && File(candidateSdk, "platforms").isDirectory && File(candidateSdk, "build-tools").isDirectory) {
                sdk = candidateSdk
                if (detectedRoot.isEmpty()) detectedRoot = root.absolutePath
            }
        }

        val wrapper = File(workspace, "gradlew")
        val missing = mutableListOf<String>()
        if (jdk == null) missing.add("JDK (java + javac)")
        if (gradle == null && !wrapper.isFile) missing.add("Gradle wrapper or Gradle distribution")
        if (sdk == null) missing.add("Android SDK platform + build-tools")
        val ready = missing.isEmpty()
        return JSONObject()
            .put("ready", ready)
            .put("root", detectedRoot)
            .put("jdk", jdk?.absolutePath.orEmpty())
            .put("gradle", gradle?.absolutePath ?: if (wrapper.isFile) "wrapper:${wrapper.absolutePath}" else "")
            .put("sdk", sdk?.absolutePath.orEmpty())
            .put("missing", missing.joinToString(", "))
    }

    private fun ocReadyFor(status: JSONObject): Boolean =
        status.optBoolean("installed", false) && status.optString("termuxState", "UNKNOWN") == "OK"

    private fun localRuntimeCapabilities(): JSONObject {
        val status = AndroidOpenCodeRuntime.status(this, activeWorkspacePath(), openCodeSavedKeys())
        val runtimeStatus = localRuntimeStatus()
        val node = runtimeStatus.optJSONObject("node") ?: JSONObject()
        val python = runtimeStatus.optJSONObject("python") ?: JSONObject()
        val saf = hasSafWorkspace()
        fun row(name: String, installed: Boolean, executable: String, version: String, architecture: String,
                cwdAccess: String, readWrite: Boolean, environment: String, ready: Boolean, statusValue: String, reason: String) =
            JSONObject().put("name", name).put("installed", installed).put("executable", executable)
                .put("version", version).put("architecture", architecture).put("cwdAccess", cwdAccess)
                .put("readWrite", readWrite).put("environment", environment)
                .put("executionReady", ready).put("status", statusValue).put("failureReason", reason)

        val rows = org.json.JSONArray()
        val termuxInstalled = status.optBoolean("termuxInstalled", false)
        val termuxPermission = status.optBoolean("termuxPermissionGranted", false)
        val termuxState = status.optString("termuxState", "UNKNOWN")
        val shellStatus = androidShellStatus()
        val safGitStatus = try { AndroidTermuxGit.availability(this, prefs) } catch (t: Throwable) {
            JSONObject().put("available", false).put("reason", "SAF Git capability probe failed: ${t.message}")
        }
        val safGitReady = safGitStatus.optBoolean("available", false)
        val safUri = prefs.getString("workspace_tree_uri", "").orEmpty()
        val safPermission = if (saf && safUri.isNotBlank()) try {
            val uri = Uri.parse(safUri)
            contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }
        } catch (_: Throwable) { false } else false
        val genericTermuxReason = when {
            !termuxInstalled -> "Termux package not installed"
            !termuxPermission -> "Termux RUN_COMMAND permission not granted"
            else -> "No generic Termux shell execution endpoint is enabled. CodeSpace exposes only the audited OpenCode and SAF Git RUN_COMMAND bridges."
        }
        // Deprecated compatibility row: it now reports generic Termux shell truthfully, never
        // OpenCode availability and never depending on the absence of a SAF workspace.
        rows.put(row("termux_shell", termuxInstalled, "termux:/data/data/com.termux/files/usr/bin/bash",
            if (termuxInstalled) "Termux" else "", Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            if (saf) activeWorkspacePath() else activeWorkspacePath(), false,
            "Termux login shell; not exposed as a generic command runtime",
            false, "BLOCKED", genericTermuxReason))
        rows.put(row("termux_opencode", ocReadyFor(status), status.optString("command", "termux:opencode"),
            status.optString("version", ""), Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            if (saf) activeWorkspacePath() else activeWorkspacePath(), true,
            "opencode run --standalone --format json; isolated MCP-enabled server; Termux auth/config preserved",
            ocReadyFor(status), if (ocReadyFor(status)) "AVAILABLE" else "BLOCKED",
            status.optString("message", "")))
        rows.put(row("termux_git_saf", safGitReady, "termux:${AndroidTermuxGit.TERMUX_GIT_PATH}",
            safGitStatus.optString("version", ""), Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            safGitStatus.optString("workspacePath", if (saf) activeWorkspacePath() else ""), true,
            "Termux Git executable and arguments are separate; verified live SAF path via git -C; never the execution mirror",
            safGitReady, if (safGitReady) "AVAILABLE" else "BLOCKED",
            safGitStatus.optString("reason", "")))
        rows.put(row("termux_generic_shell", termuxInstalled, "termux:/data/data/com.termux/files/usr/bin/bash",
            if (termuxInstalled) "Termux" else "", Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            activeWorkspacePath(), false, "Not exposed; no generic Termux RUN_COMMAND endpoint",
            false, "BLOCKED", genericTermuxReason))
        rows.put(row("codespace_android_shell", shellStatus.optBoolean("available", false),
            shellStatus.optString("executable", ""), shellStatus.optString("version", ""),
            Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown", localRoot.absolutePath, true,
            shellStatus.optString("environment", ""), shellStatus.optBoolean("available", false),
            if (shellStatus.optBoolean("available", false)) "AVAILABLE" else "BLOCKED",
            shellStatus.optString("reason", "")))
        rows.put(row("codespace_node", BuildConfig.NODE_RUNTIME_INCLUDED,
            File(applicationInfo.nativeLibraryDir, "libcodespace-node-runner.so").absolutePath,
            node.optString("version", ""), Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            if (saf) localRoot.absolutePath else activeWorkspacePath(), true,
            "isolated service HOME/TMPDIR/NODE_OPTIONS; SAF uses the private execution mirror",
            BuildConfig.NODE_RUNTIME_INCLUDED && node.optBoolean("supportsChildProcesses", false),
            if (BuildConfig.NODE_RUNTIME_INCLUDED && node.optBoolean("supportsChildProcesses", false)) "AVAILABLE" else "PARTIAL",
            if (!node.optBoolean("supportsChildProcesses", false)) "Node runner library not executable" else ""))
        rows.put(row("codespace_python", pythonReady, "in-process:org.chaquo.python", python.optString("version", "3.13"),
            Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            if (saf) localRoot.absolutePath else activeWorkspacePath(), true,
            "in-process Chaquopy; SAF projects use the private execution mirror", pythonReady,
            if (pythonReady) "AVAILABLE" else "PARTIAL", pythonStartupError ?: ""))
        rows.put(row("saf_file_access", saf && safPermission,
            "android:DocumentFile/contentResolver", "SAF", Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            if (saf) activeWorkspacePath() else "", true,
            "Direct DocumentFile access for editor/file APIs; execution may use the private mirror",
            saf && safPermission, if (saf && safPermission) "AVAILABLE" else "BLOCKED",
            when {
                !saf -> "No SAF folder is selected"
                !safPermission -> "The selected SAF folder's read/write permission is missing or was revoked; select it again"
                else -> ""
            }))

        val nodeReady = BuildConfig.NODE_RUNTIME_INCLUDED && node.optBoolean("supportsChildProcesses", false)
        rows.put(row("nodejs_mobile", BuildConfig.NODE_RUNTIME_INCLUDED,
            File(applicationInfo.nativeLibraryDir, "libcodespace-node-runner.so").absolutePath,
            node.optString("version", ""), "arm64-v8a", localRoot.absolutePath,
            true, "isolated service HOME/TMPDIR/NODE_OPTIONS; SAF uses private execution mirror", nodeReady,
            if (nodeReady) "AVAILABLE" else "PARTIAL",
            if (!node.optBoolean("supportsChildProcesses", false)) "Node runner library not executable" else ""))

        val pyReady = pythonReady
        rows.put(row("chaquopy_python", pythonReady, "in-process:org.chaquo.python", python.optString("version", "3.13"),
            "arm64-v8a", localRoot.absolutePath, true,
            "site-packages under workspace; SAF uses private execution mirror", pyReady, if (pyReady) "AVAILABLE" else "PARTIAL",
            pythonStartupError ?: ""))

        val jgitOk = try { Class.forName("org.eclipse.jgit.api.Git") != null } catch (_: Throwable) { false }
        rows.put(row("jgit", jgitOk, "in-process:org.eclipse.jgit", "6.10.0", "arm64-v8a", activeWorkspacePath(),
            !saf, "in-process; no child environment", jgitOk && !saf,
            if (jgitOk && !saf) "AVAILABLE" else "BLOCKED",
            "JGit class unavailable"))

        val npmStatus = try { AndroidNodePackageManager.status(localRoot) } catch (_: Throwable) { JSONObject() }
        val npmReady = node.optBoolean("supportsNpmRegistryInstall", false)
        rows.put(row("npm", npmReady, "registry:registry.npmjs.org", npmStatus.optString("version", "registry"),
            "arm64-v8a", localRoot.absolutePath, true,
            "pure registry tarballs; lifecycle scripts disabled; SAF uses private execution mirror", npmReady,
            if (npmReady) "AVAILABLE" else "BLOCKED",
            "npm registry installer unavailable"))

        val pyPkgReady = pythonReady
        rows.put(row("pypi_installer", pyPkgReady, "registry:files.pythonhosted.org", "py3-none-any",
            "arm64-v8a", localRoot.absolutePath, true,
            "bounded PEP 440 subset; no native wheels; SAF uses private execution mirror", pyPkgReady,
            if (pyPkgReady) "AVAILABLE" else "BLOCKED",
            "Python runtime unavailable"))

        val ocReady = status.optBoolean("installed", false) && status.optString("termuxState", "UNKNOWN") == "OK"
        rows.put(row("opencode_cli", ocReady, status.optString("command", "termux:opencode"),
            status.optString("version", ""), "arm64-v8a", activeWorkspacePath(), !saf,
            "opencode run --standalone --format json; isolated MCP-enabled server; Termux auth/config preserved", ocReady,
            if (ocReady) "AVAILABLE" else "BLOCKED",
            status.optString("message", "")))

        val ptyStatus = nativePtyStatus()
        val ptyReady = ptyStatus.first
        rows.put(row("native_pty", ptyReady, "JNI:libcodespace_pty.so", "forkpty", "arm64-v8a",
            localRoot.absolutePath, true,
            "fresh controlled env; SAF projects run from the app-private mirror", ptyReady,
            if (ptyReady) "AVAILABLE" else "BLOCKED",
            ptyStatus.second))

        val tools = AndroidNativeToolHome.ensure(this)
        rows.put(row("codespace_native_tools", true, tools.bin.absolutePath, "bundled app-private tool home",
            Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown", tools.home.absolutePath, true,
            "CODESPACE_TOOLS_HOME and CODESPACE_TOOLS_BIN are added to shell environments; Gradle caches and tool inventory are app-private",
            true, "AVAILABLE", ""))
        val apkToolchain = detectAndroidBuildToolchain(tools.home, localRoot)
        val apkReady = tools.apkBuilder.isFile && apkToolchain.optBoolean("ready", false)
        rows.put(row("android_apk_builder", tools.apkBuilder.isFile, "sh ${tools.apkBuilder.absolutePath}",
            if (apkToolchain.optBoolean("ready", false)) "toolchain detected" else "helper installed",
            Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown", localRoot.absolutePath, true,
            "toolchain from CODESPACE_TOOLCHAIN_HOME or shared CodeSpaceToolchain; JAVA_HOME/ANDROID_HOME/PATH exported by helper; Gradle/Android caches stay app-private",
            apkReady, if (apkReady) "AVAILABLE" else if (tools.apkBuilder.isFile) "PARTIAL" else "BLOCKED",
            if (!tools.apkBuilder.isFile) "APK build helper is not installed"
            else apkToolchain.optString("missing")))

        return JSONObject().put("ok", true).put("workspaceKind", if (saf) "saf" else "local")
            .put("architecture", Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown")
            .put("runtimes", rows).put("generatedAt", System.currentTimeMillis())
    }

    private fun localProcessStatus(): JSONObject {
        val terminals = try { localTerminalList().optJSONArray("terminals") ?: org.json.JSONArray() } catch (_: Throwable) { org.json.JSONArray() }
        val nodes = try { localNodeTerminalList() } catch (_: Throwable) { org.json.JSONArray() }
        val out = org.json.JSONArray()
        for (i in 0 until terminals.length()) {
            val t = terminals.optJSONObject(i) ?: continue
            out.put(JSONObject().put("id", t.optString("id")).put("runtime", if (t.optBoolean("pty")) "native_pty" else "shell")
                .put("command", t.optString("command")).put("cwd", t.optString("cwd"))
                .put("running", !t.optBoolean("exited")).put("code", t.opt("code")))
        }
        for (i in 0 until nodes.length()) {
            val n = nodes.optJSONObject(i) ?: continue
            out.put(JSONObject().put("id", n.optString("id")).put("runtime", "nodejs_mobile")
                .put("command", n.optString("command")).put("cwd", n.optString("cwd"))
                .put("running", n.optString("status") == "running").put("code", n.opt("exitCode")))
        }
        return JSONObject().put("ok", true).put("processes", out)
    }

    private fun localProjectUnderstandDraft(): JSONObject {
        val scan = localProjectUnderstand()
        val entries = org.json.JSONArray()
        fun add(category: String, text: String) { entries.put(JSONObject().put("id", java.util.UUID.randomUUID().toString()).put("category", category).put("text", text.take(2000)).put("updatedAt", System.currentTimeMillis())) }
        add("architecture", "Project type/frameworks detected: ${scan.optString("projectType")}. Top-level folders: ${scan.optJSONArray("topLevel")?.let { a -> (0 until a.length()).joinToString(", ") { a.optString(it) } } ?: ""}.")
        val candidates = scan.optJSONArray("entryCandidates")
        if (candidates != null && candidates.length() > 0) add("entry-points", "Likely entry points: ${(0 until minOf(candidates.length(), 25)).joinToString(", ") { candidates.optString(it) }}. Verify before relying on this heuristic.")
        val scripts = scan.optJSONObject("scripts") ?: JSONObject()
        if (scripts.length() > 0) add("commands", "package.json scripts detected: ${scripts.keys().asSequence().take(20).joinToString("; ") { "$it=${scripts.optString(it)}" }}")
        return JSONObject().put("ok", true).put("scan", scan).put("proposedEntries", entries)
    }

    private fun localIndexRead(): JSONObject = if (localIndexFile.isFile && localIndexFile.length() <= 8L * 1024L * 1024L) try { JSONObject(localIndexFile.readText(Charsets.UTF_8)) } catch (_: Exception) { JSONObject() } else JSONObject()
    private fun localWorkspaceFingerprint(items: List<WorkspaceItem>): String = items.joinToString("\n") { "${it.path}|${it.directory}|${it.size}|${it.modified}" }.hashCode().toString(16)
    private fun localIndexStatus(): JSONObject {
        val index = localIndexRead(); val stats = index.optJSONObject("stats") ?: JSONObject()
        val indexed = index.optBoolean("indexed", false)
        val currentFingerprint = if (indexed) localWorkspaceFingerprint(localWorkspaceInventory(2400).first) else ""
        val stale = indexed && currentFingerprint != index.optString("fingerprint", "")
        return JSONObject().put("indexed", indexed).put("stale", stale).put("staleReason", if (stale) "Workspace files changed since the last index build" else "")
            .put("stats", stats).put("updatedAt", index.optLong("updatedAt", 0L))
    }
    private fun localIndexRebuild(): JSONObject {
        val (items, truncated) = localWorkspaceInventory(2400)
        val supported = items.filter { !it.directory && it.size <= 180_000L && it.path.substringAfterLast('.', "").lowercase() in setOf("js","jsx","ts","tsx","mjs","cjs","py","java","kt","go","rs","php","html","css","scss","json","md","yml","yaml","toml","xml","sh","bat","ps1","sql","dart","swift","c","h","cpp","hpp") }
        val rows = org.json.JSONArray(); val importRows = org.json.JSONArray(); var symbols = 0; var imports = 0
        val symbolRe = Regex("^\\s*(?:export\\s+)?(?:async\\s+)?(?:function|class|interface|type|enum|const|let|var|def|fn|struct|trait|public\\s+class)\\s+([A-Za-z_$][\\w$]*)")
        val importRe = Regex("(?:import\\s+(?:.*?\\s+from\\s+)?|from\\s+|require\\s*\\()\\s*['\"]([^'\"]+)['\"]")
        supported.take(1200).forEach { item ->
            val content = localWorkspaceRead(item.path, 180_000) ?: return@forEach
            val lineRows = org.json.JSONArray(); content.lineSequence().take(5000).forEachIndexed { i, line ->
                val m = symbolRe.find(line); if (m != null && lineRows.length() < 300) { lineRows.put(JSONObject().put("name", m.groupValues[1]).put("kind", line.trim().substringBefore(' ').take(24)).put("line", i + 1).put("text", line.trim().take(240))); symbols++ }
                val imp = importRe.find(line)
                if (imp != null) { imports++; importRows.put(JSONObject().put("from", item.path).put("specifier", imp.groupValues[1].take(300)).put("line", i + 1)) }
            }
            rows.put(JSONObject().put("path", item.path).put("size", item.size).put("symbols", lineRows))
        }
        val knownPaths = supported.map { it.path }.toSet(); var resolvedImports = 0
        for (i in 0 until importRows.length()) {
            val imp = importRows.optJSONObject(i) ?: continue; val spec = imp.optString("specifier")
            if (!spec.startsWith(".")) continue
            val parent = imp.optString("from").substringBeforeLast('/', "")
            val base = if (parent.isEmpty()) spec.removePrefix("./") else "$parent/${spec.removePrefix("./")}"
            val candidates = listOf(base, "$base.js", "$base.jsx", "$base.ts", "$base.tsx", "$base.mjs", "$base.cjs", "$base.py", "$base/index.js", "$base/index.ts", "$base/index.tsx")
            val resolved = candidates.firstOrNull { it in knownPaths }
            if (resolved != null) { imp.put("to", resolved); resolvedImports++ } else imp.put("to", JSONObject.NULL)
        }
        val stats = JSONObject().put("fileCount", rows.length()).put("symbolCount", symbols).put("importCount", imports).put("resolvedImportCount", resolvedImports).put("complete", !truncated && supported.size <= 1200).put("truncated", truncated)
        val index = JSONObject().put("indexed", true).put("stale", false).put("fingerprint", localWorkspaceFingerprint(items)).put("updatedAt", System.currentTimeMillis()).put("stats", stats).put("files", rows).put("imports", importRows)
        localIndexFile.parentFile?.mkdirs(); localIndexFile.writeText(index.toString(), Charsets.UTF_8)
        return JSONObject().put("ok", true).put("stats", stats)
    }
    private fun localIndexSearch(body: JSONObject): JSONObject {
        val index = localIndexRead(); require(index.optBoolean("indexed")) { "Build the code index first" }
        val q = body.optString("query", "").trim(); require(q.isNotEmpty() && q.length <= 200) { "Search query must contain 1–200 characters" }
        val terms = q.lowercase().split(Regex("[^a-z0-9_$]+") ).filter { it.length > 1 }
        val results = org.json.JSONArray(); val files = index.optJSONArray("files") ?: org.json.JSONArray()
        for (i in 0 until files.length()) {
            val file = files.optJSONObject(i) ?: continue; val path = file.optString("path"); if (body.has("path") && body.optString("path").isNotBlank() && !path.contains(body.optString("path"), true)) continue
            val content = localWorkspaceRead(path, 180_000) ?: continue
            content.lineSequence().forEachIndexed { lineNo, line ->
                val lower = line.lowercase(); val score = terms.count { lower.contains(it) }
                if (score > 0 && results.length() < body.optInt("limit", 30).coerceIn(1, 100)) results.put(JSONObject().put("path", path).put("line", lineNo + 1).put("score", score).put("symbol", "").put("text", line.trim().take(300)))
            }
        }
        return JSONObject().put("query", q).put("results", results).put("indexed", index.optJSONObject("stats") ?: JSONObject())
    }
    private fun localIndexSymbols(body: JSONObject): JSONObject {
        val index = localIndexRead(); require(index.optBoolean("indexed")) { "Build the code index first" }
        val q = body.optString("query", "").trim(); val rows = org.json.JSONArray(); val files = index.optJSONArray("files") ?: org.json.JSONArray()
        for (i in 0 until files.length()) { val f = files.optJSONObject(i) ?: continue; val syms = f.optJSONArray("symbols") ?: continue
            for (j in 0 until syms.length()) { val x = syms.optJSONObject(j) ?: continue; if (q.isBlank() || x.optString("name").contains(q, true)) rows.put(JSONObject(x.toString()).put("path", f.optString("path"))) }
        }
        return JSONObject().put("symbols", rows)
    }
    private fun localIndexReferences(body: JSONObject): JSONObject {
        val symbol = body.optString("symbol", "").trim(); require(symbol.matches(Regex("[A-Za-z_$][\\w$]{0,100}"))) { "Invalid symbol name" }
        val (items, _) = localWorkspaceInventory(2400); val refs = org.json.JSONArray(); val defs = org.json.JSONArray(); var truncated = false
        val indexFiles = localIndexRead().optJSONArray("files") ?: org.json.JSONArray()
        for (i in 0 until indexFiles.length()) { val f = indexFiles.optJSONObject(i) ?: continue; val syms = f.optJSONArray("symbols") ?: continue
            for (j in 0 until syms.length()) { val x = syms.optJSONObject(j) ?: continue; if (x.optString("name") == symbol) defs.put(JSONObject().put("path", f.optString("path")).put("line", x.optInt("line")).put("text", x.optString("text"))) }
        }
        items.filter { !it.directory && it.size <= 180_000L && it.path.substringAfterLast('.', "").lowercase() in setOf("js","jsx","ts","tsx","py","java","kt","go","rs","php","dart") }.forEach { item ->
            val content = localWorkspaceRead(item.path, 180_000) ?: return@forEach
            content.lineSequence().forEachIndexed { n, line -> if (Regex("\\b${Regex.escape(symbol)}\\b").containsMatchIn(line)) { if (refs.length() < body.optInt("limit", 100).coerceIn(1, 300)) refs.put(JSONObject().put("path", item.path).put("line", n + 1).put("text", line.trim().take(240))) else truncated = true } }
        }
        return JSONObject().put("symbol", symbol).put("definitions", defs).put("references", refs).put("truncated", truncated).put("note", "Text-based reference search; comments and strings may match.")
    }


    private fun localIndexRelated(body: JSONObject): JSONObject {
        val rel = body.optString("path", "").replace('\\', '/').removePrefix("./")
        require(rel.isNotBlank() && !rel.startsWith("/") && !rel.split('/').contains("..")) { "A safe project-relative file path is required" }
        val index = localIndexRead(); require(index.optBoolean("indexed")) { "Build the code index first" }
        val files = index.optJSONArray("files") ?: org.json.JSONArray(); val file = (0 until files.length()).mapNotNull { files.optJSONObject(it) }.firstOrNull { it.optString("path").equals(rel, true) } ?: throw IllegalArgumentException("File is not in the current code index: $rel")
        val imports = index.optJSONArray("imports") ?: org.json.JSONArray(); val outgoing = org.json.JSONArray(); val incoming = org.json.JSONArray(); val sameDir = org.json.JSONArray()
        for (i in 0 until imports.length()) { val x = imports.optJSONObject(i) ?: continue
            if (x.optString("from") == rel) outgoing.put(JSONObject().put("path", x.opt("to")).put("specifier", x.optString("specifier")).put("line", x.optInt("line")).put("resolved", !x.isNull("to")))
            if (x.optString("to") == rel) incoming.put(JSONObject().put("path", x.optString("from")).put("specifier", x.optString("specifier")).put("line", x.optInt("line")).put("resolved", true))
        }
        val dir = rel.substringBeforeLast('/', "")
        for (i in 0 until files.length()) { val x = files.optJSONObject(i) ?: continue; val path = x.optString("path"); if (path != rel && path.substringBeforeLast('/', "") == dir && sameDir.length() < 20) sameDir.put(path) }
        return JSONObject().put("path", rel).put("language", rel.substringAfterLast('.', "")).put("symbols", file.optJSONArray("symbols") ?: org.json.JSONArray()).put("imports", outgoing).put("importedBy", incoming).put("sameDirectory", sameDir)
    }
    private fun localIndexMap(): JSONObject {
        val index = localIndexRead(); require(index.optBoolean("indexed")) { "Build the code index first" }
        val files = index.optJSONArray("files") ?: org.json.JSONArray(); val dirs = linkedMapOf<String, Int>(); val symbols = org.json.JSONArray()
        for (i in 0 until files.length()) { val f = files.optJSONObject(i) ?: continue; val path = f.optString("path"); val dir = path.substringBeforeLast('/', "") ; dirs[dir] = (dirs[dir] ?: 0) + 1
            val syms = f.optJSONArray("symbols") ?: continue
            for (j in 0 until syms.length()) { val x = syms.optJSONObject(j) ?: continue; if (symbols.length() < 50) symbols.put(JSONObject(x.toString()).put("path", path).put("exported", false)) }
        }
        val top = org.json.JSONArray(); dirs.entries.sortedByDescending { it.value }.take(30).forEach { top.put(JSONObject().put("path", it.key).put("count", it.value)) }
        return JSONObject().put("root", activeWorkspacePath()).put("stats", index.optJSONObject("stats") ?: JSONObject()).put("topDirectories", top).put("symbols", symbols)
    }

    private fun localTaskSave() {
        synchronized(localTaskLock) { localTaskFile.parentFile?.mkdirs(); val arr = org.json.JSONArray(); localTasks.values.sortedByDescending { it.optLong("createdAt") }.take(50).forEach { arr.put(it) }; localTaskFile.writeText(JSONObject().put("tasks", arr).toString(), Charsets.UTF_8) }
    }
    private fun localTaskLoad() {
        if (localTasks.isNotEmpty() || !localTaskFile.isFile || localTaskFile.length() > 2_000_000L) return
        try {
            val arr = JSONObject(localTaskFile.readText()).optJSONArray("tasks") ?: return
            for (i in 0 until arr.length()) {
                val x = arr.optJSONObject(i) ?: continue
                if (x.optString("status") == "running" || x.optString("status") == "pending") {
                    x.put("status", "error").put("error", "App stopped before the task completed").put("endedAt", System.currentTimeMillis()).put("cancellable", false)
                    val retryableKind = x.optString("kind") in setOf("command", "tests", "test", "build", "lint", "web_crawl")
                    val retryablePayload = if (x.optString("kind") == "web_crawl") x.optJSONObject("params")?.optString("url", "").orEmpty().startsWith("https://", true) else x.optString("command").isNotBlank()
                    x.put("retryable", retryableKind && retryablePayload && x.optInt("attempts", 1) < 3)
                }
                localTasks[x.optString("id")] = x
            }
            localTaskSave()
        } catch (_: Exception) {}
    }
    private fun localTaskList(): JSONObject {
        localTaskLoad(); val rows = localTasks.values.sortedByDescending { it.optLong("createdAt") }.take(50)
        val tasks = org.json.JSONArray(); rows.forEach { tasks.put(it) }
        return JSONObject().put("tasks", tasks).put("counts", JSONObject().put("running", rows.count { it.optString("status") == "running" }).put("pending", rows.count { it.optString("status") == "pending" }).put("done", rows.count { it.optString("status") == "done" }).put("error", rows.count { it.optString("status") == "error" }))
    }
    private fun localTaskRetry(body: JSONObject): JSONObject {
        localTaskLoad()
        val sourceId = body.optString("id", body.optString("taskId", ""))
        val previous = localTasks[sourceId] ?: throw IllegalArgumentException("Task not found: $sourceId")
        require(previous.optString("status") in setOf("error", "cancelled")) { "Only failed or cancelled tasks can be retried" }
        require(previous.optString("kind") in setOf("command", "tests", "test", "build", "lint", "web_crawl")) { "This local task type cannot be retried" }
        val previousAttempts = previous.optInt("attempts", 1)
        require(previousAttempts < 3) { "This task has reached the three-attempt retry limit" }
        val result = previous.optJSONObject("result")
        val retryCommand = result?.optString("command", "").orEmpty().ifBlank { previous.optString("command", "") }
        val retryKind = previous.optString("kind")
        if (retryKind != "web_crawl") require(retryCommand.isNotBlank()) { "The previous task has no saved command to retry" }
        val retryRequest = JSONObject().put("kind", retryKind)
            .put("label", "Retry: ${previous.optString("label", retryKind)}")
            .put("command", retryCommand)
            .put("cwd", result?.optString("cwd", "").orEmpty().ifBlank { previous.optString("cwd", ".") })
            .put("timeout", previous.optInt("timeout", 600))
        if (retryKind == "web_crawl") {
            val savedParams = previous.optJSONObject("params") ?: JSONObject()
            require(savedParams.optString("url").startsWith("https://", true)) { "The previous web-crawl task has no saved HTTPS URL" }
            retryRequest.put("params", savedParams)
        }
        val created = localTaskCreate(retryRequest)
        val newId = created.optString("id")
        localTasks[newId]?.put("attempts", previousAttempts + 1)?.put("retryOf", sourceId)
        localTaskSave()
        return localTasks[newId]?.let { JSONObject(it.toString()) } ?: created
    }

    private fun localTaskCreate(body: JSONObject): JSONObject {
        localTaskLoad()
        val kind = body.optString("kind", "")
        val supported = setOf("index_rebuild", "diagnostics", "command", "tests", "test", "build", "lint", "web_crawl")
        require(kind in supported) { "Unsupported Android Local background task type: $kind" }
        if (localTasks.values.count { it.optString("status") == "running" } >= 1) throw IllegalStateException("One Android Local background task is already running")
        val params = body.optJSONObject("params") ?: JSONObject()
        val command = body.optString("command", params.optString("command", "")).trim()
        if (kind in setOf("command", "tests", "test", "build", "lint")) {
            prepareExecutionWorkspace()
            require(command.isNotEmpty() && command.length <= 1000 && !command.contains('\u0000')) { "Task command must contain 1–1000 characters" }
        }
        val cwd = if (kind in setOf("command", "tests", "test", "build", "lint")) safeFile(body.optString("cwd", params.optString("cwd", "."))).canonicalFile else localRoot.canonicalFile
        require(cwd.isDirectory && (cwd.path == localRoot.canonicalPath || cwd.path.startsWith(localRoot.canonicalPath + File.separator))) { "Task working directory must be inside the Local workspace" }
        if (kind in setOf("command", "tests", "test", "build", "lint")) {
            val timeout = body.optInt("timeout", params.optInt("timeout_seconds", params.optInt("timeout", 600))).coerceIn(1, 600)
            if (!requestLocalApproval("Start Android background task: $kind", "Folder: ${cwd.path}\nTimeout: ${timeout}s\n\n$ $command")) throw SecurityException("Background task execution was denied or timed out")
        }
        if (kind == "web_crawl") {
            val url = params.optString("url", body.optString("url", ""))
            require(url.startsWith("https://", true) && url.length <= 2048) { "Web-crawl task requires an HTTPS URL" }
            if (!requestLocalApproval("Crawl public website", "$url\nMaximum pages: ${params.optInt("max_pages", params.optInt("maxPages", 5)).coerceIn(1,20)}\nSame host only: ${params.optBoolean("sameHostOnly", true)}")) throw SecurityException("Web-crawl task was denied")
        }
        val id = "and_" + java.util.UUID.randomUUID().toString().replace("-", "").take(16)
        val savedParams = JSONObject(params.toString())
        if (kind == "web_crawl") {
            if (!savedParams.has("url")) savedParams.put("url", body.optString("url", ""))
            if (!savedParams.has("max_pages")) savedParams.put("max_pages", body.optInt("max_pages", 5))
            if (!savedParams.has("max_depth")) savedParams.put("max_depth", body.optInt("max_depth", 1))
            if (!savedParams.has("same_host_only")) savedParams.put("same_host_only", body.optBoolean("same_host_only", true))
        }
        val task = JSONObject().put("id", id).put("kind", kind).put("label", body.optString("label", kind).take(120)).put("status", "running")
            .put("createdAt", System.currentTimeMillis()).put("startedAt", System.currentTimeMillis()).put("attempts", 1).put("cancellable", true)
            .put("command", command).put("cwd", cwd.absolutePath).put("timeout", body.optInt("timeout", params.optInt("timeout_seconds", params.optInt("timeout", 600))).coerceIn(1,600))
            .put("params", savedParams)
            .put("progress", JSONObject().put("done", 0).put("total", 1).put("message", if (command.isBlank()) "starting" else "starting command"))
        localTasks[id] = task
        val cancel = AtomicBoolean(false)
        localTaskCancels[id] = cancel
        localTaskSave()
        executor.execute {
            var process: Process? = null
            try {
                if (cancel.get()) throw java.util.concurrent.CancellationException()
                val result = when (kind) {
                    "index_rebuild" -> localIndexRebuild()
                    "diagnostics" -> JSONObject()
                        .put("project", localProjectUnderstand())
                        .put("index", localIndexStatus())
                        .put("runtime", JSONObject().put("platform", "android").put("workspace", activeWorkspacePath()).put("safWorkspace", hasSafWorkspace()).put("ptyAvailable", nativePtyAvailable()).put("gitAvailable", if (hasSafWorkspace()) AndroidOpenCodeRuntime.termuxInstalled(this) && AndroidOpenCodeRuntime.termuxPermissionGranted(this) else true).put("gitRuntime", if (hasSafWorkspace()) "termux_git" else "jgit").put("nodeAvailable", BuildConfig.NODE_RUNTIME_INCLUDED).put("pythonAvailable", pythonReady).put("browser", "Android WebView"))
                    "web_crawl" -> AndroidLocalWebCrawler.crawl(params.optString("url", body.optString("url", "")), params.optInt("max_pages", params.optInt("maxPages", 5)), params.optInt("max_depth", params.optInt("depth", 1)), params.optBoolean("same_host_only", params.optBoolean("sameHostOnly", true))) { cancel.get() }
                    else -> {
                        val tools = AndroidNativeToolHome.ensure(this@MainActivity)
                        process = ProcessBuilder("/system/bin/sh", "-c", command).directory(cwd).redirectErrorStream(true).apply {
                            val workspaceToolBin = File(localRoot, ".codespace-tools/bin").absolutePath
                            AndroidChildProcessEnvironment.configure(this, linkedMapOf(
                                "PATH" to (tools.bin.absolutePath + ":" + workspaceToolBin + ":/system/bin:/system/xbin:/apex/com.android.runtime/bin"),
                                "CODESPACE_TOOLS_HOME" to tools.home.absolutePath,
                                "CODESPACE_TOOLS_BIN" to tools.bin.absolutePath,
                                "HOME" to localRoot.absolutePath,
                                "TMPDIR" to cacheDir.absolutePath,
                                "PWD" to cwd.absolutePath,
                                "LANG" to "C.UTF-8"
                            ))
                        }.start()
                        localTaskProcesses[id] = process!!
                        val output = StringBuilder()
                        val taskProcess = process!!
                        val reader = Thread({
                            try { taskProcess.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines -> lines.forEach { line -> synchronized(output) { output.append(line).append('\n'); if (output.length > 240_000) output.delete(0, output.length - 240_000) } } } } catch (_: Exception) { }
                        }, "codespace-task-output-${id.take(8)}").apply { isDaemon = true; start() }
                        val timeout = body.optInt("timeout", params.optInt("timeout_seconds", params.optInt("timeout", 600))).coerceIn(1, 600)
                        val finished = process!!.waitFor(timeout.toLong(), TimeUnit.SECONDS)
                        if (!finished) {
                            process!!.destroy()
                            if (!process!!.waitFor(1200, TimeUnit.MILLISECONDS)) process!!.destroyForcibly()
                        }
                        reader.join(1500)
                        if (cancel.get()) throw java.util.concurrent.CancellationException()
                        val code = if (finished) process!!.exitValue() else -1
                        val commandResult = JSONObject().put("command", command).put("cwd", cwd.absolutePath).put("exitCode", code)
                            .put("timedOut", !finished).put("output", synchronized(output) { output.toString() })
                            .put("ok", finished && code == 0)
                        if (!finished || code != 0) {
                            task.put("result", commandResult)
                            throw IllegalStateException(if (!finished) "Task timed out after ${timeout}s" else "Task exited with code $code")
                        }
                        commandResult
                    }
                }
                if (cancel.get()) throw java.util.concurrent.CancellationException()
                task.put("status", "done").put("result", result).put("progress", JSONObject().put("done", 1).put("total", 1).put("message", "completed"))
            } catch (e: Exception) {
                val cancelled = e is java.util.concurrent.CancellationException || cancel.get()
                task.put("status", if (cancelled) "cancelled" else "error").put("error", (e.message ?: "Task failed").take(500))
            } finally {
                localTaskProcesses.remove(id)
                localTaskCancels.remove(id)
                if (task.optString("status") == "running") task.put("status", "error").put("error", "Task exited without a final state")
                val failed = task.optString("status") == "error"
                val stopped = task.optString("status") == "cancelled"
                val attempts = task.optInt("attempts", 1)
                if (hasSafWorkspace() && kind in setOf("command", "tests", "test", "build", "lint")) {
                    val sync = finishExecutionWorkspace()
                    task.put("workspaceSync", sync)
                    if (!sync.optBoolean("ok", false)) task.put("syncWarning",
                        "Task finished but SAF synchronization has conflicts; review workspaceSync.")
                }
                task.put("cancellable", false)
                    .put("retryable", ((failed && task.optString("kind") in setOf("command", "tests", "test", "build", "lint") && task.optJSONObject("result") != null || stopped && task.optString("kind") in setOf("command", "tests", "test", "build", "lint") && task.optString("command").isNotBlank()) || (task.optString("kind") == "web_crawl" && (failed || stopped) && task.optJSONObject("params")?.optString("url", "").orEmpty().startsWith("https://", true))) && attempts < 3)
                    .put("endedAt", System.currentTimeMillis())
                localTaskSave()
            }
        }
        return JSONObject(task.toString())
    }
    private fun localTaskCancel(id: String): JSONObject {
        localTaskLoad(); val task = localTasks[id] ?: throw IllegalArgumentException("Task not found: $id")
        if (task.optString("status") == "running") {
            localTaskCancels[id]?.set(true)
            localTaskProcesses.remove(id)?.let { process ->
                process.destroy()
                try { if (!process.waitFor(800, TimeUnit.MILLISECONDS)) process.destroyForcibly() } catch (_: Exception) { process.destroyForcibly() }
            }
            task.put("status", "cancelled").put("cancellable", false)
                .put("retryable", (task.optString("kind") in setOf("command", "tests", "test", "build", "lint") && task.optString("command").isNotBlank() || task.optString("kind") == "web_crawl" && task.optJSONObject("params")?.optString("url", "").orEmpty().startsWith("https://", true)) && task.optInt("attempts", 1) < 3)
                .put("endedAt", System.currentTimeMillis()).put("error", "Cancelled by user")
            localTaskSave()
        }
        return JSONObject(task.toString())
    }


    /** File > Firebase Connect: Google Authentication plus same-account device pairing. */
    private fun showFirebaseConnectDialog() {
        val appReady = runCatching { FirebaseApp.getInstance(); true }.getOrDefault(false)
        if (!appReady) {
            android.app.AlertDialog.Builder(this)
                .setTitle("Firebase Connect")
                .setMessage("Firebase configuration is unavailable. Check app/google-services.json and Gradle sync.")
                .setPositiveButton("Close", null).show()
            return
        }
        val projectId = FirebaseApp.getInstance().options.projectId ?: "Unknown project"
        val appId = FirebaseApp.getInstance().options.applicationId
        val user = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
        val deviceId = prefs.getString("firebase_device_id", "").orEmpty()
        val message = buildString {
            append("Project: ").append(projectId)
            append("\nAndroid App ID: ").append(appId)
            append("\n\n")
            if (user == null) {
                append("Not signed in. Sign in with the same Google account used by CodeSpace Desktop.")
            } else {
                append("Signed in as: ").append(user.email ?: user.displayName ?: user.uid)
                append("\nFirebase UID: ").append(user.uid)
                append("\nDevice pairing: ").append(
                    if (prefs.getBoolean("firebase_pairing_complete", false)) "Paired or previously approved"
                    else if (prefs.getString("firebase_pair_request_id", null) != null) "Pairing request saved"
                    else "Not paired"
                )
                if (deviceId.isNotBlank()) append("\nAndroid device ID: ").append(deviceId.take(12)).append("…")
                append("\nChat history: automatic restore and backup are enabled for this Firebase account.")
                append("\n\nBoth apps must sign in to this same Firebase project and same Google account. Pairing approval is handled by the Desktop app.")
            }
        }
        val builder = android.app.AlertDialog.Builder(this)
            .setTitle("Firebase Connect")
            .setMessage(message)
            .setNegativeButton("Close", null)
        if (user == null) {
            builder.setItems(arrayOf("Sign in with Google")) { _, _ -> startFirebaseGoogleSignIn() }
        } else {
            val actions = arrayOf("Pair with Desktop", "Paired devices", "Sign out")
            builder.setItems(actions) { _, which ->
                when (which) {
                    0 -> createFirebasePairingRequest()
                    1 -> showFirebasePairedDevicesDialog(user.uid)
                    2 -> signOutFirebase()
                }
            }
        }
        builder.show()
    }

    /** Google ID token -> Firebase credential, using Android Credential Manager. */
    private fun startFirebaseGoogleSignIn() {
        val webClientId = runCatching { getString(R.string.default_web_client_id) }.getOrDefault("")
            .takeIf { it.isNotBlank() && !it.startsWith("PLACEHOLDER_") }
        if (webClientId.isNullOrBlank()) {
            android.app.AlertDialog.Builder(this)
                .setTitle("Google sign-in unavailable")
                .setMessage("This APK has no Web OAuth client ID. In Firebase Console add the app signing certificate SHA-1/SHA-256, download a fresh google-services.json into app/, then rebuild and reinstall.")
                .setPositiveButton("OK", null).show()
            return
        }
        // Google Identity Services rejects a placeholder serverClientId. Never send one to
        // Credential Manager; show an actionable configuration error instead of a silent failure.
        requestGoogleCredential(webClientId, filterAuthorized = false, retryOnNoCredential = true)
    }

    /**
     * Credential Manager can report NoCredentialException for a first-time account when
     * filterByAuthorizedAccounts=true. We first allow all accounts; if the provider still
     * reports no credential, retry once with the authorized-accounts filter (documented fallback).
     */
    private fun requestGoogleCredential(
        serverClientId: String,
        filterAuthorized: Boolean,
        retryOnNoCredential: Boolean
    ) {
        val request = try {
            val googleOption = GetGoogleIdOption.Builder()
                .setServerClientId(serverClientId)
                .setFilterByAuthorizedAccounts(filterAuthorized)
                .setAutoSelectEnabled(false)
                .build()
            GetCredentialRequest.Builder().addCredentialOption(googleOption).build()
        } catch (e: Exception) {
            showGoogleSignInError("Could not prepare Google sign-in: ${e.message ?: "configuration error"}")
            return
        }
        val manager = CredentialManager.create(this)
        val callbackExecutor = Executor { command -> runOnUiThread(command) }
        manager.getCredentialAsync(this, request, null, callbackExecutor,
            object : CredentialManagerCallback<GetCredentialResponse, GetCredentialException> {
                override fun onResult(result: GetCredentialResponse) {
                    val credential = result.credential
                    if (credential !is CustomCredential || credential.type != TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                        showGoogleSignInError("Google did not return a supported ID token credential.")
                        return
                    }
                    val idToken = try { GoogleIdTokenCredential.createFrom(credential.data).idToken }
                    catch (e: Exception) {
                        showGoogleSignInError("Could not read Google ID token: ${e.message ?: "invalid credential"}")
                        return
                    }
                    val firebaseCredential = GoogleAuthProvider.getCredential(idToken, null)
                    FirebaseAuth.getInstance().signInWithCredential(firebaseCredential)
                        .addOnCompleteListener(this@MainActivity) { task ->
                            if (task.isSuccessful) {
                                prefs.edit().putBoolean("firebase_enabled", true).apply()
                                restoreFirebasePairingState()
                                startFirebaseHistoryAutoSync()
                                Toast.makeText(this@MainActivity, "Signed in to CodeSpace Firebase", Toast.LENGTH_SHORT).show()
                                showFirebaseConnectDialog()
                            } else {
                                showGoogleSignInError("Google sign-in failed: ${task.exception?.localizedMessage ?: "Firebase rejected the Google credential"}")
                            }
                        }
                }

                override fun onError(e: GetCredentialException) {
                    // Cancellation is a user action; do not retry or show an error dialog.
                    if (e.javaClass.simpleName.contains("Cancel", true)) {
                        Toast.makeText(this@MainActivity, "Google sign-in cancelled", Toast.LENGTH_SHORT).show()
                        return
                    }
                    if (retryOnNoCredential && e is NoCredentialException) {
                        requestGoogleCredential(serverClientId, filterAuthorized = true, retryOnNoCredential = false)
                        return
                    }
                    val reason = e.localizedMessage?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                    showGoogleSignInError("Google sign-in failed: $reason\n\nIf this persists, verify in Firebase Console: Google provider enabled, app package com.codespace.android, signing SHA-1/SHA-256 registered, and reinstall the rebuilt APK.")
                }
            })
    }

    /**
     * Returns fingerprints for the certificate that signed THIS installed APK.
     * Debug, locally signed release, and Play App Signing certificates can differ.
     */
    @Suppress("DEPRECATION")
    private fun googleSignInSetupDiagnostics(): String {
        val (sha1, sha256) = runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageManager.getPackageInfo(
                    packageName,
                    android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
                )
            } else {
                packageManager.getPackageInfo(
                    packageName,
                    android.content.pm.PackageManager.GET_SIGNATURES
                )
            }
            val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.signingInfo?.apkContentsSigners
            } else {
                info.signatures
            }
            val certs = signatures?.map { it.toByteArray() }.orEmpty()
            fun fingerprint(algorithm: String): String = certs.map { cert ->
                MessageDigest.getInstance(algorithm).digest(cert).joinToString(":") { byte ->
                    "%02X".format(byte.toInt() and 0xff)
                }
            }.distinct().joinToString("; ").ifBlank { "Unavailable" }
            fingerprint("SHA-1") to fingerprint("SHA-256")
        }.getOrElse { "Unavailable" to "Unavailable" }
        val projectId = runCatching { FirebaseApp.getInstance().options.projectId }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: "Unavailable"
        val webClientId = runCatching { getString(R.string.default_web_client_id) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: "Unavailable"
        return buildString {
            append("Package: ").append(packageName)
            append("\nFirebase project: ").append(projectId)
            append("\nWeb OAuth client ID: ").append(webClientId)
            append("\nInstalled APK SHA-1: ").append(sha1)
            append("\nInstalled APK SHA-256: ").append(sha256)
            append("\n\nIn the same Firebase/Google Cloud project, enable Google under Authentication, register this package with the installed APK SHA-1 (and SHA-256) as an Android OAuth client, and keep the Web OAuth client ID above as the Credential Manager serverClientId. Then download a fresh google-services.json and rebuild/reinstall.")
        }
    }

    private fun showGoogleSignInError(message: String) {
        val needsSetupDetails = message.contains("28444", ignoreCase = true) ||
            message.contains("developer console is not set up correctly", ignoreCase = true) ||
            message.contains("DEVELOPER_ERROR", ignoreCase = true)
        val diagnostics = if (needsSetupDetails) googleSignInSetupDiagnostics() else ""
        val displayMessage = if (needsSetupDetails) {
            message + "\n\nGoogle OAuth setup details:\n" + diagnostics
        } else message
        val builder = android.app.AlertDialog.Builder(this)
            .setTitle(if (needsSetupDetails) "Google sign-in configuration" else "Google sign-in failed")
            .setMessage(displayMessage)
            .setPositiveButton("OK", null)
        if (needsSetupDetails) {
            builder.setNeutralButton("Copy setup details") { _, _ ->
                runCatching {
                    val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("CodeSpace Google sign-in setup", diagnostics))
                    Toast.makeText(this, "Google sign-in setup details copied", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(this, "Could not copy setup details: ${it.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            }
        }
        builder.show()
    }

    private fun firebaseDeviceId(): String {
        val existing = prefs.getString("firebase_device_id", "")?.trim().orEmpty()
        if (existing.isNotBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString("firebase_device_id", created).apply()
        return created
    }

    private fun newFirebasePairCode(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return buildString { repeat(8) { append(alphabet[firebaseSecureRandom.nextInt(alphabet.length)]) } }
    }

    /** Creates a short-lived request visible only under the signed-in user's Firestore namespace. */
    private fun createFirebasePairingRequest() {
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            Toast.makeText(this, "Sign in with Google first.", Toast.LENGTH_SHORT).show()
            return
        }
        val db = runCatching { FirebaseFirestore.getInstance() }.getOrElse {
            Toast.makeText(this, "Firestore is unavailable: ${it.message}", Toast.LENGTH_LONG).show(); return
        }
        val uid = user.uid
        val savedRequestId = prefs.getString("firebase_pair_request_id", "")?.trim().orEmpty()
        val savedCode = prefs.getString("firebase_pair_code", "")?.trim().orEmpty()
        val savedExpiry = prefs.getLong("firebase_pair_expires_at_ms", 0L)
        if (!prefs.getBoolean("firebase_pairing_complete", false) && savedRequestId.isNotBlank() &&
            savedCode.isNotBlank() && savedExpiry > System.currentTimeMillis()) {
            listenToFirebasePairRequest(uid, savedRequestId)
            showFirebasePairingCode(savedCode)
            return
        }
        val requestId = UUID.randomUUID().toString().replace("-", "")
        val deviceId = firebaseDeviceId()
        val code = newFirebasePairCode()
        val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(80).ifBlank { "Android device" }
        val now = System.currentTimeMillis()
        val requestData = hashMapOf<String, Any>(
            "uid" to uid,
            "requestId" to requestId,
            "pairCode" to code,
            "deviceId" to deviceId,
            "deviceName" to deviceName,
            "platform" to "android",
            "appVersion" to BuildConfig.VERSION_NAME,
            "status" to "pending",
            "createdAt" to FieldValue.serverTimestamp(),
            "expiresAt" to Timestamp(Date(now + 10 * 60 * 1000L))
        )
        db.collection("users").document(uid).collection("pairingRequests").document(requestId)
            .set(requestData)
            .addOnSuccessListener {
                prefs.edit().putString("firebase_pair_request_id", requestId)
                    .putString("firebase_pair_code", code)
                    .putLong("firebase_pair_expires_at_ms", now + 10 * 60 * 1000L)
                    .putBoolean("firebase_pairing_complete", false).apply()
                listenToFirebasePairRequest(uid, requestId)
                showFirebasePairingCode(code)
            }
            .addOnFailureListener { e ->
                Toast.makeText(this, "Could not create pairing request: ${e.localizedMessage ?: "Firestore error"}", Toast.LENGTH_LONG).show()
            }
    }

    private fun showFirebasePairingCode(code: String) {
        android.app.AlertDialog.Builder(this)
            .setTitle("Pair Code: $code")
            .setMessage("On CodeSpace Desktop, open File → Firebase Connect, find the pending Android device, verify this code, and approve it.\n\nThis code expires in 10 minutes. Both apps must be signed in to the same Google account in the codespace-d9c7a Firebase project.")
            .setPositiveButton("Done", null)
            .setNeutralButton("Copy code") { _, _ -> copyToClipboard(code); Toast.makeText(this, "Pair code copied", Toast.LENGTH_SHORT).show() }
            .show()
    }

    private fun listenToFirebasePairRequest(uid: String, requestId: String) {
        firebasePairRequestListener?.remove()
        val ref = FirebaseFirestore.getInstance().collection("users").document(uid)
            .collection("pairingRequests").document(requestId)
        firebasePairRequestListener = ref.addSnapshotListener { snapshot, error ->
            if (error != null) {
                runOnUiThread { Toast.makeText(this, "Pairing listener: ${error.localizedMessage ?: "connection error"}", Toast.LENGTH_LONG).show() }
                return@addSnapshotListener
            }
            val data = snapshot?.data ?: return@addSnapshotListener
            when (data["status"] as? String) {
                "approved" -> finalizeFirebasePairing(uid, requestId, data)
                "rejected" -> runOnUiThread {
                    prefs.edit().remove("firebase_pair_request_id").remove("firebase_pair_code")
                        .remove("firebase_pair_expires_at_ms").apply()
                    firebasePairRequestListener?.remove(); firebasePairRequestListener = null
                    Toast.makeText(this, "Desktop rejected the pairing request. You can create another request.", Toast.LENGTH_LONG).show()
                }
                "paired" -> {
                    prefs.edit().putBoolean("firebase_pairing_complete", true)
                        .remove("firebase_pair_request_id").remove("firebase_pair_code")
                        .remove("firebase_pair_expires_at_ms").apply()
                    firebasePairRequestListener?.remove(); firebasePairRequestListener = null
                    listenToFirebaseDevice(uid, data["deviceId"] as? String ?: firebaseDeviceId())
                }
            }
        }
    }

    /** Device registration is only attempted after Desktop changes this request to approved. */
    private fun finalizeFirebasePairing(uid: String, requestId: String, requestData: Map<String, Any>) {
        if (firebasePairFinalizing || FirebaseAuth.getInstance().currentUser?.uid != uid) return
        val expiry = requestData["expiresAt"] as? Timestamp
        if (expiry != null && expiry.toDate().time < System.currentTimeMillis()) {
            Toast.makeText(this, "This pairing request expired. Create a new one.", Toast.LENGTH_LONG).show()
            return
        }
        firebasePairFinalizing = true
        val deviceId = requestData["deviceId"] as? String ?: firebaseDeviceId()
        val deviceRef = FirebaseFirestore.getInstance().collection("users").document(uid)
            .collection("devices").document(deviceId)
        val deviceData = hashMapOf<String, Any>(
            "uid" to uid,
            "deviceId" to deviceId,
            "pairRequestId" to requestId,
            "deviceName" to (requestData["deviceName"] as? String ?: "Android device"),
            "platform" to "android",
            "appVersion" to BuildConfig.VERSION_NAME,
            "status" to "active",
            "pairedAt" to FieldValue.serverTimestamp(),
            "lastSeenAt" to FieldValue.serverTimestamp()
        )
        deviceRef.set(deviceData, SetOptions.merge()).addOnSuccessListener {
            FirebaseFirestore.getInstance().collection("users").document(uid)
                .collection("pairingRequests").document(requestId)
                .update(mapOf("status" to "paired", "pairedAt" to FieldValue.serverTimestamp()))
                .addOnSuccessListener {
                    firebasePairFinalizing = false
                    prefs.edit().putBoolean("firebase_pairing_complete", true)
                        .remove("firebase_pair_request_id").remove("firebase_pair_code")
                        .remove("firebase_pair_expires_at_ms").apply()
                    listenToFirebaseDevice(uid, deviceId)
                    Toast.makeText(this, "CodeSpace Android paired with Desktop", Toast.LENGTH_LONG).show()
                }
                .addOnFailureListener { e ->
                    firebasePairFinalizing = false
                    Toast.makeText(this, "Device registered, but pairing confirmation failed: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
        }.addOnFailureListener { e ->
            firebasePairFinalizing = false
            Toast.makeText(this, "Could not register paired device: ${e.localizedMessage ?: "Firestore error"}", Toast.LENGTH_LONG).show()
        }
    }

    private fun listenToFirebaseDevice(uid: String, deviceId: String) {
        firebaseDeviceListener?.remove()
        firebaseDeviceListener = FirebaseFirestore.getInstance().collection("users").document(uid)
            .collection("devices").document(deviceId).addSnapshotListener { snapshot, error ->
                if (error != null) return@addSnapshotListener
                val state = snapshot?.getString("status")
                if (snapshot != null && (!snapshot.exists() || state == "revoked")) {
                    prefs.edit().putBoolean("firebase_pairing_complete", false).apply()
                    runOnUiThread { Toast.makeText(this, "Desktop device pairing was revoked.", Toast.LENGTH_LONG).show() }
                    firebaseDeviceListener?.remove()
                    firebaseDeviceListener = null
                }
            }
    }

    private fun restoreFirebasePairingState() {
        val user = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull() ?: return
        val requestId = prefs.getString("firebase_pair_request_id", "")?.trim().orEmpty()
        if (requestId.isNotBlank() && !prefs.getBoolean("firebase_pairing_complete", false)) {
            listenToFirebasePairRequest(user.uid, requestId)
        }
        if (prefs.getBoolean("firebase_pairing_complete", false)) {
            val deviceId = prefs.getString("firebase_device_id", "")?.trim().orEmpty()
            if (deviceId.isNotBlank()) listenToFirebaseDevice(user.uid, deviceId)
        }
    }

    private fun showFirebasePairedDevicesDialog(uid: String) {
        val collection = FirebaseFirestore.getInstance().collection("users").document(uid).collection("devices")
        collection.get().addOnSuccessListener { result ->
            val docs = result.documents.filter { it.getString("status") == "active" }
            if (docs.isEmpty()) {
                android.app.AlertDialog.Builder(this).setTitle("Paired devices")
                    .setMessage("No active devices are paired yet. Use Pair with Desktop to create a request.")
                    .setPositiveButton("OK", null)
                    .setNeutralButton("Sign out") { _, _ -> signOutFirebase() }.show()
                return@addOnSuccessListener
            }
            val labels = docs.map { doc ->
                val name = doc.getString("deviceName") ?: "Device"
                val platform = doc.getString("platform") ?: "unknown"
                "$name · $platform"
            }.toTypedArray()
            android.app.AlertDialog.Builder(this).setTitle("Paired devices · ${docs.size}")
                .setItems(labels) { _, index ->
                    val chosen = docs[index]
                    android.app.AlertDialog.Builder(this)
                        .setTitle("Revoke ${chosen.getString("deviceName") ?: "device"}?")
                        .setMessage("That device will lose its CodeSpace pairing record. It can pair again with a new approval.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Revoke") { _, _ -> chosen.reference.delete()
                            .addOnSuccessListener { Toast.makeText(this, "Device pairing revoked", Toast.LENGTH_SHORT).show() }
                            .addOnFailureListener { e -> Toast.makeText(this, "Could not revoke device: ${e.localizedMessage}", Toast.LENGTH_LONG).show() }
                        }.show()
                }
                .setNegativeButton("Close", null)
                .setNeutralButton("Sign out") { _, _ -> signOutFirebase() }
                .show()
        }.addOnFailureListener { e -> Toast.makeText(this, "Could not load paired devices: ${e.localizedMessage}", Toast.LENGTH_LONG).show() }
    }

    /**
     * Automatically reconcile history once the WebView has hydrated its local IndexedDB.
     * Existing cloud data is always restored/merged first; only an account with no cloud
     * snapshot is initialized from this device. This ordering prevents an empty new device
     * from overwriting the user's existing cloud history.
     */
    private fun startFirebaseHistoryAutoSync() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        if (!appWebReady || activityDestroyed || firebaseHistoryAutoSyncUid == uid) return
        firebaseHistoryAutoSyncUid = uid
        val metadataRef = FirebaseFirestore.getInstance().collection("users").document(uid)
            .collection("chatHistory").document("current")
        metadataRef.get().addOnSuccessListener { doc ->
            if (activityDestroyed || FirebaseAuth.getInstance().currentUser?.uid != uid) return@addOnSuccessListener
            if (doc.exists()) restoreFirebaseChatHistory(autoMode = true)
            else beginFirebaseHistoryBackup(silent = true)
        }.addOnFailureListener {
            if (firebaseHistoryAutoSyncUid == uid) firebaseHistoryAutoSyncUid = null
            // Retry on the next foreground transition; never upload local data when the
            // cloud metadata lookup failed because that could replace a newer backup.
        }
    }

    private fun enableFirebaseHistoryAutoBackup() {
        if (activityDestroyed || !::appWeb.isInitialized) return
        appWeb.evaluateJavascript("try { window.CodeSpaceFirebaseHistory && window.CodeSpaceFirebaseHistory.enableAutoBackup(); true; } catch (_) { false; }", null)
    }

    /** Starts a full IndexedDB-backed snapshot; automatic calls stay silent. */
    private fun beginFirebaseHistoryBackup(silent: Boolean = false) {
        if (FirebaseAuth.getInstance().currentUser == null) {
            Toast.makeText(this, "Sign in to Firebase first.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!firebaseHistoryBusy.compareAndSet(false, true)) {
            Toast.makeText(this, "A Firebase history operation is already running.", Toast.LENGTH_SHORT).show()
            return
        }
        val script = """(() => {
            const api = window.CodeSpaceFirebaseHistory;
            const bridge = window.CodeSpaceNative;
            const backupMethod = "${if (silent) "firebaseInitialAutoBackupChatHistory" else "firebaseBackupChatHistory"}";
            if (!api || typeof api.exportSnapshot !== 'function' || !bridge || typeof bridge[backupMethod] !== 'function') {
                const errorMethod = "${if (silent) "firebaseAutoHistoryBridgeError" else "firebaseHistoryBridgeError"}";
                if (bridge && typeof bridge[errorMethod] === 'function') bridge[errorMethod]('Chat history backup is not ready. Reload CodeSpace and try again.');
                return;
            }
            Promise.resolve(api.exportSnapshot()).then(payload => {
                if (typeof payload !== 'string') throw new Error('Could not serialize local chat history.');
                bridge[backupMethod](payload);
            }).catch(error => {
                const errorMethod = "${if (silent) "firebaseAutoHistoryBridgeError" else "firebaseHistoryBridgeError"}";
                if (typeof bridge[errorMethod] === 'function') bridge[errorMethod](String(error && error.message || error || 'History export failed'));
            });
            return true;
        })()"""
        runOnUiThread {
            if (activityDestroyed || !::appWeb.isInitialized) {
                firebaseHistoryBusy.set(false)
                return@runOnUiThread
            }
            appWeb.evaluateJavascript(script) { result ->
                if ((result == null || result == "null") && firebaseHistoryBusy.get()) {
                    reportFirebaseHistoryError("Could not start the chat history export from CodeSpace.")
                }
            }
        }
    }

    /** Called by the WebView bridge with a bounded JSON snapshot. */
    private fun uploadFirebaseHistorySnapshot(payload: String, silent: Boolean = false) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid.isNullOrBlank()) {
            reportFirebaseHistoryError("Your Firebase session expired. Sign in again.", silent)
            return
        }
        var tempFile: File? = null
        try {
            if (payload.length.toLong() > firebaseHistoryMaxBytes) {
                throw IOException("Chat history is larger than the 12 MiB backup limit.")
            }
            val raw = payload.toByteArray(Charsets.UTF_8)
            if (raw.isEmpty() || raw.size.toLong() > firebaseHistoryMaxBytes) {
                throw IOException("The chat history snapshot is empty or too large to back up.")
            }
            val snapshot = JSONObject(payload)
            if (snapshot.optInt("schemaVersion", -1) != 1) throw IOException("Unsupported chat history backup format.")
            val sessions = snapshot.optJSONArray("sessions") ?: throw IOException("The chat history snapshot has no session list.")
            if (sessions.length() > 2000) throw IOException("The backup contains more than 2,000 chats.")
            for (index in 0 until sessions.length()) {
                val session = sessions.optJSONObject(index) ?: throw IOException("Invalid chat record at position ${index + 1}.")
                val id = session.optString("id", "")
                if (!id.matches(Regex("[A-Za-z0-9_-]{1,128}")) || session.optJSONArray("messages") == null) {
                    throw IOException("A chat record is missing a valid ID or message list.")
                }
            }

            val localFile = File(cacheDir, "codespace-history-${UUID.randomUUID()}.json.gz")
            tempFile = localFile
            GZIPOutputStream(BufferedOutputStream(FileOutputStream(localFile))).use { gzip -> gzip.write(raw) }
            if (localFile.length() <= 0L || localFile.length() > firebaseHistoryMaxCompressedBytes) {
                throw IOException("Compressed backup exceeds the 10 MiB upload limit.")
            }
            val checksum = MessageDigest.getInstance("SHA-256").digest(raw)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val snapshotUpdatedAtMs = System.currentTimeMillis()
            val storagePath = "users/$uid/chat-history/snapshots/${snapshotUpdatedAtMs}-${firebaseDeviceId()}.json.gz"
            val storageRef = FirebaseStorage.getInstance().reference.child(storagePath)
            val storageMetadata = StorageMetadata.Builder()
                .setContentType("application/gzip")
                .setCustomMetadata("uid", uid)
                .setCustomMetadata("schemaVersion", "1")
                .setCustomMetadata("sha256", checksum)
                .build()
            storageRef.putFile(Uri.fromFile(localFile), storageMetadata)
                .addOnSuccessListener {
                    if (FirebaseAuth.getInstance().currentUser?.uid != uid) {
                        localFile.delete()
                        reportFirebaseHistoryError("Firebase account changed during backup. No history pointer was updated.", silent)
                        return@addOnSuccessListener
                    }
                    val metadataRef = FirebaseFirestore.getInstance().collection("users").document(uid)
                        .collection("chatHistory").document("current")
                    val metadata = hashMapOf<String, Any>(
                        "schemaVersion" to 1,
                        "storagePath" to storagePath,
                        "updatedAt" to FieldValue.serverTimestamp(),
                        "snapshotUpdatedAtMs" to snapshotUpdatedAtMs,
                        "updatedByDeviceId" to firebaseDeviceId(),
                        "sessionCount" to sessions.length(),
                        "uncompressedBytes" to raw.size.toLong(),
                        "compressedBytes" to localFile.length(),
                        "sha256" to checksum
                    )
                    FirebaseFirestore.getInstance().runTransaction { transaction ->
                        val current = transaction.get(metadataRef)
                        val currentTime = current.getLong("snapshotUpdatedAtMs") ?: 0L
                        val previousPath = current.getString("storagePath").orEmpty()
                        val shouldPublish = snapshotUpdatedAtMs > currentTime
                        if (shouldPublish) transaction.set(metadataRef, metadata)
                        Pair(shouldPublish, previousPath)
                    }.addOnSuccessListener { publication ->
                        localFile.delete()
                        if (publication.first) {
                            val previousPath = publication.second
                            if (previousPath.startsWith("users/$uid/chat-history/snapshots/") && previousPath != storagePath) {
                                runCatching { FirebaseStorage.getInstance().reference.child(previousPath).delete() }
                            }
                            reportFirebaseHistorySuccess("Chat history backup completed: ${sessions.length()} chats saved to your Firebase account.", silent)
                        } else {
                            storageRef.delete()
                            reportFirebaseHistorySuccess("A newer Firebase backup already exists. The older snapshot was not made current.", silent)
                        }
                    }.addOnFailureListener { error ->
                        localFile.delete()
                        storageRef.delete()
                        reportFirebaseHistoryError("Uploaded snapshot could not be registered: ${error.localizedMessage ?: "Firestore error"}", silent)
                    }
                }
                .addOnFailureListener { error ->
                    localFile.delete()
                    reportFirebaseHistoryError("Firebase Storage upload failed: ${error.localizedMessage ?: "network or rules error"}", silent)
                }
        } catch (error: Exception) {
            tempFile?.delete()
            reportFirebaseHistoryError(error.localizedMessage ?: "Could not prepare the Firebase chat history backup.", silent)
        }
    }

    /** Explain the non-destructive merge before importing cloud history into the local workspace. */
    private fun confirmFirebaseHistoryRestore() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Restore chat history?")
            .setMessage("CodeSpace will merge the latest backup from this Firebase account. Local-only chats are kept; for matching chat IDs, the newer version wins. An active chat response must be stopped before restore. A backup does not include inline image attachments.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Merge history") { _, _ -> restoreFirebaseChatHistory() }
            .show()
    }

    /** Downloads, bounds, decompresses and verifies the latest snapshot before JS sees it. */
    private fun restoreFirebaseChatHistory(autoMode: Boolean = false, operationAlreadyBusy: Boolean = false) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid.isNullOrBlank()) {
            if (operationAlreadyBusy) reportFirebaseHistoryError("Firebase sign-in is required for history restore.", autoMode)
            else Toast.makeText(this, "Sign in to Firebase first.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!operationAlreadyBusy && !firebaseHistoryBusy.compareAndSet(false, true)) {
            if (autoMode) firebaseHistoryAutoSyncUid = null
            else Toast.makeText(this, "A Firebase history operation is already running.", Toast.LENGTH_SHORT).show()
            return
        }
        firebaseHistoryRestoreUid = uid
        firebaseHistoryRestoreAutoMode = autoMode
        val metadataRef = FirebaseFirestore.getInstance().collection("users").document(uid)
            .collection("chatHistory").document("current")
        metadataRef.get().addOnSuccessListener { doc ->
            if (FirebaseAuth.getInstance().currentUser?.uid != uid) {
                reportFirebaseHistoryError("Firebase account changed before restore could start.", autoMode)
                return@addOnSuccessListener
            }
            if (!doc.exists()) {
                if (autoMode) {
                    if (operationAlreadyBusy) firebaseHistoryBusy.set(false)
                    beginFirebaseHistoryBackup(silent = true)
                } else reportFirebaseHistoryError("No chat history backup was found for this Firebase account. Back up history from your other device first.", autoMode)
                return@addOnSuccessListener
            }
            val storagePath = doc.getString("storagePath").orEmpty()
            val requiredPrefix = "users/$uid/chat-history/snapshots/"
            val expectedCompressedBytes = doc.getLong("compressedBytes") ?: -1L
            val expectedUncompressedBytes = doc.getLong("uncompressedBytes") ?: -1L
            val expectedHash = doc.getString("sha256").orEmpty()
            if (!storagePath.startsWith(requiredPrefix) || !storagePath.endsWith(".json.gz") ||
                expectedCompressedBytes !in 1..firebaseHistoryMaxCompressedBytes ||
                expectedUncompressedBytes !in 1..firebaseHistoryMaxBytes ||
                !expectedHash.matches(Regex("[a-f0-9]{64}")) || doc.getLong("schemaVersion") != 1L) {
                reportFirebaseHistoryError("The Firebase history index is invalid or uses an unsupported format.", autoMode)
                return@addOnSuccessListener
            }
            val tempFile = File(cacheDir, "codespace-history-restore-${UUID.randomUUID()}.json.gz")
            FirebaseStorage.getInstance().reference.child(storagePath).getFile(Uri.fromFile(tempFile))
                .addOnSuccessListener {
                    if (tempFile.length() != expectedCompressedBytes || tempFile.length() > firebaseHistoryMaxCompressedBytes) {
                        tempFile.delete()
                        reportFirebaseHistoryError("Downloaded backup size does not match its Firebase metadata.", autoMode)
                        return@addOnSuccessListener
                    }
                    try {
                        executor.execute {
                            try {
                                val json = readAndVerifyFirebaseHistory(tempFile, expectedHash, expectedUncompressedBytes)
                                if (FirebaseAuth.getInstance().currentUser?.uid != uid || activityDestroyed) {
                                    tempFile.delete()
                                    reportFirebaseHistoryError("Firebase account or app state changed before restore completed.", autoMode)
                                    return@execute
                                }
                                runOnUiThread {
                                    tempFile.delete()
                                    if (activityDestroyed || !::appWeb.isInitialized) {
                                        reportFirebaseHistoryError("CodeSpace closed before the history could be restored.", autoMode)
                                        return@runOnUiThread
                                    }
                                    val quoted = JSONObject.quote(json)
                                    val script = """(() => {
                                        const bridge = window.CodeSpaceNative;
                                        const done = result => { try { if (bridge && typeof bridge.firebaseHistoryImportComplete === 'function') bridge.firebaseHistoryImportComplete(JSON.stringify(result)); } catch (_) {} };
                                        try {
                                            const api = window.CodeSpaceFirebaseHistory;
                                            if (!api || typeof api.importSnapshot !== 'function') throw new Error('CodeSpace history restore module is unavailable. Reload the app and try again.');
                                            Promise.resolve(api.importSnapshot($quoted)).then(done).catch(error => done({ok:false,error:String(error && error.message || error || 'History restore failed')}));
                                        } catch (error) { done({ok:false,error:String(error && error.message || error || 'History restore failed')}); }
                                        return true;
                                    })()"""
                                    appWeb.evaluateJavascript(script) { result ->
                                        if ((result == null || result == "null") && firebaseHistoryBusy.get()) {
                                            reportFirebaseHistoryError("Could not start the Firebase history import in CodeSpace.", autoMode)
                                        }
                                    }
                                }
                            } catch (error: Exception) {
                                tempFile.delete()
                                reportFirebaseHistoryError(error.localizedMessage ?: "Could not verify the Firebase history backup.", autoMode)
                            }
                        }
                    } catch (error: Exception) {
                        tempFile.delete()
                        reportFirebaseHistoryError("Could not start history decompression: ${error.localizedMessage ?: "background executor unavailable"}", autoMode)
                    }
                }
                .addOnFailureListener { error ->
                    tempFile.delete()
                    reportFirebaseHistoryError("Firebase Storage download failed: ${error.localizedMessage ?: "network or rules error"}", autoMode)
                }
        }.addOnFailureListener { error ->
            reportFirebaseHistoryError("Could not read Firebase history metadata: ${error.localizedMessage ?: "Firestore error"}", autoMode)
        }
    }

    private fun readAndVerifyFirebaseHistory(file: File, expectedHash: String, expectedBytes: Long): String {
        if (!file.isFile || file.length() <= 0L || file.length() > firebaseHistoryMaxCompressedBytes) {
            throw IOException("The downloaded Firebase backup file is invalid or too large.")
        }
        val output = ByteArrayOutputStream(expectedBytes.coerceAtMost(1024L * 1024L).toInt())
        GZIPInputStream(BufferedInputStream(FileInputStream(file))).use { gzip ->
            val buffer = ByteArray(32 * 1024)
            var total = 0L
            while (true) {
                val count = gzip.read(buffer)
                if (count < 0) break
                total += count
                if (total > firebaseHistoryMaxBytes || total > expectedBytes) {
                    throw IOException("The Firebase history backup expands beyond the permitted size.")
                }
                output.write(buffer, 0, count)
            }
        }
        val raw = output.toByteArray()
        if (raw.size.toLong() != expectedBytes) throw IOException("The restored history size does not match the Firebase index.")
        val actualHash = MessageDigest.getInstance("SHA-256").digest(raw)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (!actualHash.equals(expectedHash, ignoreCase = true)) throw IOException("The Firebase history checksum did not match; restore was stopped to protect local chats.")
        val json = String(raw, Charsets.UTF_8)
        val parsed = JSONObject(json)
        if (parsed.optInt("schemaVersion", -1) != 1 || parsed.optJSONArray("sessions") == null) {
            throw IOException("The Firebase history backup format is not supported.")
        }
        return json
    }

    private fun finishFirebaseHistoryOperation() {
        firebaseHistoryBusy.set(false)
        val pending = firebaseHistoryPendingAutoPayload.getAndSet(null)
        if (!pending.isNullOrBlank() && FirebaseAuth.getInstance().currentUser != null &&
            firebaseHistoryBusy.compareAndSet(false, true)) performFirebaseHistoryAutoSync(pending)
    }

    /** Pull the latest cloud snapshot, merge it into local IndexedDB, then publish the merge. */
    private fun performFirebaseHistoryAutoSync(localPayload: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid.isNullOrBlank()) { reportFirebaseHistoryError("Firebase sign-in is required for automatic history sync.", silent = true); return }
        val metadataRef = FirebaseFirestore.getInstance().collection("users").document(uid)
            .collection("chatHistory").document("current")
        metadataRef.get().addOnSuccessListener { doc ->
            if (FirebaseAuth.getInstance().currentUser?.uid != uid || activityDestroyed) {
                reportFirebaseHistoryError("Firebase account changed during automatic history sync.", silent = true)
            } else if (doc.exists()) {
                restoreFirebaseChatHistory(autoMode = true, operationAlreadyBusy = true)
            } else {
                try { executor.execute { uploadFirebaseHistorySnapshot(localPayload, silent = true) } }
                catch (_: Exception) { reportFirebaseHistoryError("Automatic history backup could not be queued.", silent = true) }
            }
        }.addOnFailureListener {
            // Do not upload local data when cloud metadata cannot be read.
            reportFirebaseHistoryError("Could not check the Firebase history backup before syncing.", silent = true)
        }
    }

    private fun reportFirebaseHistoryError(message: String, silent: Boolean = false) {
        finishFirebaseHistoryOperation()
        if (silent) { firebaseHistoryAutoSyncUid = null; return }
        if (activityDestroyed) return
        runOnUiThread {
            if (!activityDestroyed) Toast.makeText(this, "Firebase history: ${message.take(500)}", Toast.LENGTH_LONG).show()
        }
    }

    private fun reportFirebaseHistorySuccess(message: String, silent: Boolean = false) {
        finishFirebaseHistoryOperation()
        if (silent) { enableFirebaseHistoryAutoBackup(); return }
        if (activityDestroyed) return
        runOnUiThread {
            if (!activityDestroyed) Toast.makeText(this, message.take(500), Toast.LENGTH_LONG).show()
            enableFirebaseHistoryAutoBackup()
        }
    }

    private fun signOutFirebase() {
        firebasePairRequestListener?.remove(); firebasePairRequestListener = null
        firebaseDeviceListener?.remove(); firebaseDeviceListener = null
        runCatching { FirebaseAuth.getInstance().signOut() }
        firebaseHistoryAutoSyncUid = null
        firebaseHistoryRestoreUid = null
        firebaseHistoryPendingAutoPayload.set(null)
        firebaseHistoryRestoreAutoMode = false
        if (::appWeb.isInitialized) appWeb.evaluateJavascript("try { window.CodeSpaceFirebaseHistory && window.CodeSpaceFirebaseHistory.disableAutoBackup(); true; } catch (_) { false; }", null)
        prefs.edit().putBoolean("firebase_enabled", false).apply()
        Toast.makeText(this, "Signed out of CodeSpace Firebase", Toast.LENGTH_SHORT).show()
    }

    inner class NativeAgentBridge {
        @JavascriptInterface fun openCodeMcpResult(id: String, resultJson: String) {
            openCodeMcpPending.remove(id)?.complete(resultJson.take(1_100_000))
        }
        @JavascriptInterface fun firebaseConnect() { runOnUiThread { showFirebaseConnectDialog() } }
        @JavascriptInterface fun firebaseBackupChatHistory(payload: String) {
            try { executor.execute { uploadFirebaseHistorySnapshot(payload) } }
            catch (error: Exception) { reportFirebaseHistoryError("Could not queue the Firebase history backup: ${error.localizedMessage ?: "background executor unavailable"}") }
        }
        @JavascriptInterface fun firebaseInitialAutoBackupChatHistory(payload: String) {
            // Initial sync already owns firebaseHistoryBusy from beginFirebaseHistoryBackup().
            try { executor.execute { uploadFirebaseHistorySnapshot(payload, silent = true) } }
            catch (error: Exception) { reportFirebaseHistoryError("Automatic backup could not be queued: ${error.localizedMessage ?: "background executor unavailable"}", silent = true) }
        }
        @JavascriptInterface fun firebaseAutoBackupChatHistory(payload: String) {
            if (!firebaseHistoryBusy.compareAndSet(false, true)) {
                firebaseHistoryPendingAutoPayload.set(payload)
                return
            }
            performFirebaseHistoryAutoSync(payload)
        }
        @JavascriptInterface fun firebaseHistoryBridgeError(message: String) { reportFirebaseHistoryError(message.take(500)) }
        @JavascriptInterface fun firebaseAutoHistoryBridgeError(message: String) { reportFirebaseHistoryError(message.take(500), silent = true) }
        @JavascriptInterface fun firebaseHistoryImportComplete(resultJson: String) {
            runOnUiThread {
                val result = runCatching { JSONObject(resultJson) }.getOrNull()
                if (result == null || !result.optBoolean("ok", false)) {
                    firebaseHistoryAutoSyncUid = null
                    val silentRestore = firebaseHistoryRestoreAutoMode
                    firebaseHistoryRestoreAutoMode = false
                    firebaseHistoryRestoreUid = null
                    reportFirebaseHistoryError(result?.optString("error")?.takeIf { it.isNotBlank() } ?: "History restore failed.", silentRestore)
                } else {
                    val silentRestore = firebaseHistoryRestoreAutoMode
                    firebaseHistoryRestoreAutoMode = false
                    firebaseHistoryBusy.set(false)
                    firebaseHistoryPendingAutoPayload.set(null)
                    // Publish the merged result so the cloud contains conversations unique
                    // to either device. This runs only after a verified restore completed.
                    val restoreUid = firebaseHistoryRestoreUid
                    firebaseHistoryRestoreUid = null
                    Handler(Looper.getMainLooper()).postDelayed({
                        if (!activityDestroyed && !restoreUid.isNullOrBlank() && FirebaseAuth.getInstance().currentUser?.uid == restoreUid) {
                            beginFirebaseHistoryBackup(silent = true)
                        }
                    }, 700)
                    val added = result.optInt("importedCount")
                    val updated = result.optInt("mergedCount")
                    val skipped = result.optInt("skippedCount")
                    val persisted = result.optBoolean("indexedDbSaved")
                    val message = "Restored history: $added added, $updated updated, $skipped skipped; ${result.optInt("totalSessions")} chats on this device." +
                        if (persisted) "" else " Local IndexedDB save could not be confirmed; the fallback copy was kept."
                    if (!silentRestore && !activityDestroyed) Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                }
            }
        }
        @JavascriptInterface fun startNativeHttp(id: String, url: String, headersJson: String, body: String) {
            try { this@MainActivity.startNativeHttp(id, url, headersJson, body) }
            catch (e: Exception) { emitNativeHttp(id, "error", JSONObject().put("message", (e.message ?: "Invalid native request").take(500))) }
        }
        @JavascriptInterface fun cancelNativeHttp(id: String) { this@MainActivity.cancelNativeHttp(id) }
        @JavascriptInterface fun clipboardWrite(value: String) { runOnUiThread { copyToClipboard(value.take(100000)) } }
        @JavascriptInterface fun clipboardRead(): String {
            return runCatching {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString()?.take(100000).orEmpty()
            }.getOrDefault("")
        }
        @JavascriptInterface fun browserNavigate(url: String) { runOnUiThread { navigate(url) } }
        @JavascriptInterface fun browserBack() { runOnUiThread { currentBrowser()?.let { if (it.canGoBack()) it.goBack() } } }
        @JavascriptInterface fun browserForward() { runOnUiThread { currentBrowser()?.let { if (it.canGoForward()) it.goForward() } } }
        @JavascriptInterface fun browserReload() { runOnUiThread { currentBrowser()?.reload() } }
        /** Explicit 📎 action: attaches the current selection, or a bounded page excerpt. */
        @JavascriptInterface fun attachBrowserSelection() {
            val js = "(()=>{try{const s=String(window.getSelection?window.getSelection().toString():'').trim();const a=document.activeElement;let v='';if(a&&/^(INPUT|TEXTAREA)$/.test(a.tagName)){try{v=String(a.value||'').slice(a.selectionStart||0,a.selectionEnd||0)}catch(e){}}const sel=(s||v).trim();return JSON.stringify({text:(sel||String(document.body?.innerText||'').trim().slice(0,12000)).slice(0,30000),url:location.href,title:document.title||'',selected:!!sel})}catch(e){return JSON.stringify({text:'',url:location.href,title:document.title||'',selected:false})}})()"
            try {
                val raw = browserEvaluate(js)
                val outer = JSONTokener(raw).nextValue() as? String ?: return
                val p = JSONObject(outer)
                val text = p.optString("text").trim()
                if (text.isBlank()) { runOnUiThread { status.text = "Nothing to attach from this page" }; return }
                val payload = JSONObject().put("kind", if (p.optBoolean("selected")) "selection" else "page")
                    .put("text", text)
                    .put("page", JSONObject().put("url", p.optString("url")).put("title", p.optString("title")))
                attachBrowserElement(payload)
            } catch (e: Exception) {
                runOnUiThread { status.text = "Could not attach browser content: ${e.message?.take(160).orEmpty()}" }
            }
        }
        @JavascriptInterface fun browserClear() { runOnUiThread { currentBrowser()?.loadUrl("about:blank"); status.text = "Browser tab cleared" } }
        @JavascriptInterface fun browserClose() { closeAllBrowserTabs() }
        @JavascriptInterface fun browserClick(selector: String) { browserAgentClick("legacy", selector) }
        @JavascriptInterface fun browserType(selector: String, value: String) { browserAgentType("legacy", selector, value) }
        @JavascriptInterface fun browserScroll(x: Int, y: Int) { val sx=x.coerceIn(-5000,5000); val sy=y.coerceIn(-5000,5000); runOnUiThread { currentBrowser()?.evaluateJavascript("window.scrollBy(${sx},${sy})", null) } }
        @JavascriptInterface fun browserInspect() { browserAgentInspect("legacy") }
        @JavascriptInterface fun browserScreenshot() { runOnUiThread { saveScreenshot() } }
        // Result-bearing browser-agent methods. They operate only on the currently selected
        // WebView and return structured events to the CodeSpace app origin; external pages
        // never receive this JavaScript interface.
        @JavascriptInterface fun browserAgentClick(id: String, selector: String) {
            if (!browserAgentArgs(id, selector)) return
            runOnUiThread { val web=currentBrowser(); if(web==null){emitBrowserAgent(id, JSONObject().put("ok",false).put("error","No active browser tab"));return@runOnUiThread}
                val js="(()=>{try{const e=document.querySelector(${JSONObject.quote(selector)});if(!e)return JSON.stringify({ok:false,error:'Element not found'});e.scrollIntoView({block:'center',inline:'nearest'});e.click();return JSON.stringify({ok:true,tag:e.tagName,text:(e.innerText||e.getAttribute('aria-label')||'').slice(0,300)})}catch(x){return JSON.stringify({ok:false,error:String(x).slice(0,400)})}})()"
                web.evaluateJavascript(js){ raw -> emitBrowserAgent(id, browserAgentParse(raw)) }
            }
        }
        @JavascriptInterface fun browserAgentType(id: String, selector: String, value: String) {
            if (!browserAgentArgs(id, selector) || value.length > 20000) return
            runOnUiThread { val web=currentBrowser(); if(web==null){emitBrowserAgent(id,JSONObject().put("ok",false).put("error","No active browser tab"));return@runOnUiThread}
                val js="(()=>{try{const e=document.querySelector(${JSONObject.quote(selector)});if(!e)return JSON.stringify({ok:false,error:'Element not found'});e.scrollIntoView({block:'center'});e.focus();const v=${JSONObject.quote(value)};const p=e.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:e.tagName==='INPUT'?HTMLInputElement.prototype:null;const d=p&&Object.getOwnPropertyDescriptor(p,'value');if(d&&d.set)d.set.call(e,v);else if(e.isContentEditable)e.textContent=v;else e.value=v;e.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:v}));e.dispatchEvent(new Event('change',{bubbles:true}));return JSON.stringify({ok:true,tag:e.tagName,length:v.length})}catch(x){return JSON.stringify({ok:false,error:String(x).slice(0,400)})}})()"
                web.evaluateJavascript(js){ raw -> emitBrowserAgent(id,browserAgentParse(raw)) }
            }
        }
        @JavascriptInterface fun browserAgentKey(id: String, key: String) {
            if (!browserAgentId(id) || key.length !in 1..32 || key.any { it.isISOControl() }) return
            runOnUiThread { currentBrowser()?.evaluateJavascript("(()=>{const e=document.activeElement||document.body;for(const type of ['keydown','keyup'])e.dispatchEvent(new KeyboardEvent(type,{key:${JSONObject.quote(key)},bubbles:true,cancelable:true}));return JSON.stringify({ok:true,key:${JSONObject.quote(key)}})})()") { raw -> emitBrowserAgent(id,browserAgentParse(raw)) } }
        }
        @JavascriptInterface fun browserAgentWaitFor(id: String, selector: String, timeoutMs: Int) {
            if (activityDestroyed || !browserAgentArgs(id,selector)) return
            val timeout=timeoutMs.coerceIn(250,15000); val deadline=android.os.SystemClock.uptimeMillis()+timeout
            val finished=AtomicBoolean(false)
            val poll=object:Runnable{ override fun run(){ if(activityDestroyed || finished.get())return; val web=currentBrowser(); if(web==null){if(finished.compareAndSet(false,true))emitBrowserAgent(id,JSONObject().put("ok",false).put("error","No active browser tab"));return}
                web.evaluateJavascript("(()=>{try{return !!document.querySelector(${JSONObject.quote(selector)})}catch(e){return false}})()") { raw ->
                    if(activityDestroyed || finished.get())return@evaluateJavascript
                    val found=raw=="true"
                    if(found || android.os.SystemClock.uptimeMillis()>=deadline){if(finished.compareAndSet(false,true))emitBrowserAgent(id,JSONObject().put("ok",found).put("found",found).put("selector",selector).put("timedOut",!found))}
                    else if (!activityDestroyed) browserAgentHandler.postDelayed(this,200)
                }
            }}
            runOnUiThread { if (!activityDestroyed) browserAgentHandler.post(poll) }
        }
        @JavascriptInterface fun browserAgentInspect(id: String) {
            if(!browserAgentId(id))return
            runOnUiThread { currentBrowser()?.evaluateJavascript("JSON.stringify({title:document.title,url:location.href,readyState:document.readyState,body:(document.body?.innerText||'').slice(0,16000),links:[...document.links].slice(0,80).map(a=>({text:(a.innerText||'').trim().slice(0,200),url:a.href})),inputs:[...document.querySelectorAll('input,textarea,select,button,[contenteditable=true]')].slice(0,100).map(e=>({tag:e.tagName,type:e.type||'',name:e.name||'',placeholder:e.placeholder||'',ariaLabel:e.getAttribute('aria-label')||'',text:(e.innerText||'').slice(0,200),disabled:!!e.disabled}))})") { raw -> emitBrowserAgent(id,browserAgentParse(raw)) } ?: emitBrowserAgent(id,JSONObject().put("ok",false).put("error","No active browser tab")) }
        }
        @JavascriptInterface fun browserAgentScreenshot(id: String) {
            if(!browserAgentId(id))return
            runOnUiThread { val web=currentBrowser(); if(web==null){emitBrowserAgent(id,JSONObject().put("ok",false).put("error","No active browser tab"));return@runOnUiThread}
                try { val w=web.width.coerceAtLeast(1);val h=web.height.coerceAtLeast(1);val scale=minOf(1f,1280f/w,1280f/h);val bitmap=Bitmap.createBitmap((w*scale).toInt().coerceAtLeast(1),(h*scale).toInt().coerceAtLeast(1),Bitmap.Config.RGB_565);val canvas=Canvas(bitmap);canvas.scale(scale,scale);web.draw(canvas);val out=ByteArrayOutputStream();bitmap.compress(Bitmap.CompressFormat.JPEG,68,out);bitmap.recycle();val bytes=out.toByteArray();if(bytes.size>2_000_000)throw IllegalStateException("Screenshot exceeds 2 MB");emitBrowserAgent(id,JSONObject().put("ok",true).put("source","browser").put("mimeType","image/jpeg").put("base64",Base64.encodeToString(bytes,Base64.NO_WRAP)).put("width",(w*scale).toInt()).put("height",(h*scale).toInt())) } catch(e:Exception){emitBrowserAgent(id,JSONObject().put("ok",false).put("error",(e.message?:"Screenshot failed").take(300)))}
            }
        }
        @JavascriptInterface fun setRenderUrl(url: String) { val safe = url.trim().trimEnd('/'); if (safe.startsWith("https://")) prefs.edit().putString("render_url", safe).apply() }
        @JavascriptInterface fun setBrowserBounds(x: Int, y: Int, width: Int, height: Int, visible: Boolean) {
            setAndroidBrowserBounds(x.coerceIn(0, 10000), y.coerceIn(0, 10000), width.coerceIn(0, 10000), height.coerceIn(0, 10000), visible)
        }
        // v47.5: called at the start/end of every AI turn. Keeps the app alive in the background.
        @JavascriptInterface fun setAiBackground(active: Boolean, label: String) {
            if (active) AiRuntimeService.start(this@MainActivity, label)
            else AiRuntimeService.stop(this@MainActivity)
        }
        @JavascriptInterface fun pickWorkspaceFolder() { runOnUiThread { chooseWorkspaceFolder() } }
        @JavascriptInterface fun localWorkspacePath(): String = activeWorkspacePath()
        @JavascriptInterface fun localWrite(path: String, content: String): String {
            if (hasSafWorkspace()) return safFsWrite(path, content).toString()
            require(content.length <= 1_000_000) { "Write exceeds 1 MB limit" }
            val target = safeFile(path)
            if (!usesDeviceStorageWorkspace()) require(workspaceSizeBytes() - (if (target.isFile) target.length() else 0L) + content.toByteArray(Charsets.UTF_8).size <= 250L * 1024L * 1024L) { "Local workspace quota is 250 MB" }
            val approved = requestLocalApproval("Write file", path)
            if (!approved) return "DENIED: user did not approve this file write"
            return target.let { f -> f.parentFile?.mkdirs(); f.writeText(content); "saved:${f.name}" }
        }
        @JavascriptInterface fun localRead(path: String): String = if (hasSafWorkspace()) safFsRead(path).optString("content") else safeFile(path).let { if (it.isFile && it.length() < 1_000_000) it.readText() else "" }
        @JavascriptInterface fun localList(path: String): String = if (hasSafWorkspace()) safFsList(path, false).optJSONArray("entries")?.let { a -> (0 until a.length()).joinToString("\n") { a.optString(it) } } ?: "" else safeFile(path).listFiles()?.map { it.name + if (it.isDirectory) "/" else "" }?.sorted()?.joinToString("\n") ?: ""
        @JavascriptInterface fun sandboxMode(): String = sandboxModes[prefs.getInt("sandbox_mode", 0).coerceIn(0, sandboxModes.lastIndex)]
        @JavascriptInterface fun bridgeConfig(): String {
            // The native preferences are the source of truth. The page also mirrors this into
            // localStorage, but a stale localStorage value must never win after a mode switch.
            val mode = prefs.getInt("sandbox_mode", 0).coerceIn(0, sandboxModes.lastIndex)
            val isRemote = mode == 1 || mode == 2
            val remote = when (mode) {
                1 -> if (renderConfigured) renderBase to renderToken else null
                2 -> if (githubConfigured) githubBase to githubToken else null
                else -> null
            }
            
            // In Local mode, don't query UWB service status (avoids IPC calls)
            val uwb = if (isRemote) uwbBridgeService?.getStatus() ?: JSONObject().put("running", false)
            else JSONObject().put("running", false)
            
            return JSONObject()
                .put("bridgeUrl", remote?.first ?: "codespace-native://local")
                .put("bridgeToken", remote?.second ?: "android-local-native")
                .put("sandboxMode", sandboxModes[mode])
                .put("remote", remote != null)
                // v47.3: the AI brain may be a remote Render/GitHub sandbox, but the browser,
                // terminal and picked workspace folder remain physically on this device. Expose
                // that explicitly so the WebView can route device-owned tools locally instead of
                // guessing from the bridge URL shape.
                .put("deviceCapabilities", JSONObject()
                    .put("browser", true)
                    .put("terminal", true)
                    .put("localFiles", true)
                    .put("extensions", true))
                .put("uwbBridge", JSONObject()
                    .put("running", uwb.optBoolean("running"))
                    .put("port", uwb.optInt("port", 8080))
                    .put("workspaceUri", uwb.optString("workspaceUri"))
                    .put("deviceToken", uwb.optString("deviceToken"))
                    .put("hasPermission", uwb.optBoolean("hasPermission"))
                )
                .toString()
        }
        @JavascriptInterface fun setSandboxMode(mode: String): String {
            val raw = mode.trim().lowercase()
            if (raw in setOf("configure", "render-configure", "settings")) {
                openRenderDialogSoon()
                return JSONObject().put("ok", false).put("reason", "render-configure")
                    .put("mode", sandboxModes[prefs.getInt("sandbox_mode", 0).coerceIn(0, sandboxModes.lastIndex)]).toString()
            }
            if (raw in setOf("configure-github", "github-configure", "codespace-configure", "github-settings")) {
                openGithubDialogSoon()
                return JSONObject().put("ok", false).put("reason", "github-configure")
                    .put("mode", sandboxModes[prefs.getInt("sandbox_mode", 0).coerceIn(0, sandboxModes.lastIndex)]).toString()
            }
            val idx = when (raw) {
                "local", "on-device", "device", "0" -> 0
                "render", "server", "free", "free-server", "remote", "1" -> 1
                "github", "github-codespace", "codespace", "gh", "2" -> 2
                // v20 saved Auto as index 2. Preserve the old intent without adding a
                // fourth provider: prefer Render when it is configured, otherwise Local.
                "auto" -> if (renderConfigured) 1 else 0
                else -> -1
            }
            if (idx < 0) return JSONObject().put("ok", false).put("error", "Unknown sandbox mode: $mode").toString()
            if (idx == 1 && !renderConfigured) {
                openRenderDialogSoon()
                return JSONObject().put("ok", false).put("reason", "render-unconfigured")
                    .put("mode", sandboxModes[prefs.getInt("sandbox_mode", 0).coerceIn(0, sandboxModes.lastIndex)]).toString()
            }
            if (idx == 2 && !githubConfigured) {
                openGithubDialogSoon()
                return JSONObject().put("ok", false).put("reason", "github-unconfigured")
                    .put("mode", sandboxModes[prefs.getInt("sandbox_mode", 0).coerceIn(0, sandboxModes.lastIndex)]).toString()
            }
            runOnUiThread { applySandboxMode(idx) }
            return JSONObject().put("ok", true).put("mode", sandboxModes[idx]).put("reloading", true).toString()
        }
        @JavascriptInterface fun renderEndpoint(): String = renderBase
        @JavascriptInterface fun githubEndpoint(): String = githubBase
        @JavascriptInterface fun testRemoteBridge(url: String, token: String): String {
            // Settings > Bridge uses this instead of browser fetch: the WebView origin is
            // file://, so a remote POST can fail with "Failed to fetch" because of CORS even
            // when the server is healthy. This reports the real HTTP error instead.
            return try {
                val safe = url.trim().trimEnd('/')
                val info = remoteRequest(safe, token.trim(), "/info", "{}")
                JSONObject().put("ok", true).put("info", JSONObject(info)).toString()
            } catch (e: Exception) {
                JSONObject().put("ok", false).put("error", e.message ?: e.javaClass.simpleName).toString()
            }
        }
        @JavascriptInterface fun setRemoteBridge(url: String, token: String): String {
            val safe = url.trim().trimEnd('/')
            val tok = token.trim()
            if (safe == "codespace-native://local" || safe == "http://127.0.0.1:8787" || safe == "http://localhost:8787") {
                runOnUiThread { applySandboxMode(0, syncSpinner = true, reload = true) }
                return JSONObject().put("ok", true).put("mode", "Local").toString()
            }
            if (!safe.startsWith("https://") || tok.isBlank()) {
                return JSONObject().put("ok", false).put("error", "Enter an HTTPS bridge URL and its token").toString()
            }
            val host = try { Uri.parse(safe).host ?: "" } catch (_: Exception) { "" }
            if (host.isBlank()) return JSONObject().put("ok", false).put("error", "Enter a valid HTTPS URL").toString()
            return when {
                host.endsWith(".app.github.dev") -> {
                    prefs.edit().putString("github_url", safe).putString("github_token", tok).putBoolean("github_verified", true).apply()
                    runOnUiThread { applySandboxMode(2, syncSpinner = true, reload = true) }
                    JSONObject().put("ok", true).put("mode", "GitHub").toString()
                }
                host.endsWith(".onrender.com") -> {
                    prefs.edit().putString("render_url", safe).putString("render_token", tok).putBoolean("render_verified", true).apply()
                    runOnUiThread { applySandboxMode(1, syncSpinner = true, reload = true) }
                    JSONObject().put("ok", true).put("mode", "Render").toString()
                }
                else -> JSONObject().put("ok", false)
                    .put("error", "Use Sandbox → Configure GitHub… for this agent server").toString()
            }
        }
        
        // ============================================================
        // UWB (Universal Workspace Bridge) JavaScriptInterface
        // ============================================================
        
        @JavascriptInterface fun uwbGetStatus(): String {
            return uwbBridgeService?.getStatus()?.toString() ?: JSONObject().put("running", false).toString()
        }
        
        @JavascriptInterface fun uwbGetDeviceToken(): String {
            return uwbBridgeService?.getDeviceToken() ?: ""
        }
        
        @JavascriptInterface fun uwbCreateSessionToken(clientId: String): String {
            return uwbBridgeService?.createSessionToken(clientId)?.toString() 
                ?: JSONObject().put("ok", false).put("error", "UWB bridge not running").toString()
        }
        
        @JavascriptInterface fun uwbStartBridge(): String {
            if (!hasSafWorkspace()) {
                return JSONObject().put("ok", false).put("error", "No SAF workspace selected").toString()
            }
            if (!isRemoteMode()) {
                return JSONObject().put("ok", false).put("error", "UWB bridge only runs in remote modes (Render/GitHub). Switch sandbox mode first.").toString()
            }
            startUWBBridgeForCurrentWorkspace()
            return JSONObject().put("ok", true).put("message", "UWB bridge starting").toString()
        }
        
        @JavascriptInterface fun uwbStopBridge(): String {
            val intent = Intent(this@MainActivity, UWBBridgeService::class.java).apply {
                action = UWBBridgeService.ACTION_STOP
            }
            startService(intent)
            return JSONObject().put("ok", true).put("message", "UWB bridge stopping").toString()
        }
        
        @JavascriptInterface fun uwbGetConnectionInfo(): String {
            val service = uwbBridgeService
            if (service == null || !service.isRunning()) {
                return JSONObject().put("running", false).toString()
            }
            val deviceToken = service.getDeviceToken()
            val port = service.getPort()
            val localIp = getLocalIpAddress()
            return JSONObject().put("running", true)
                .put("deviceToken", deviceToken)
                .put("port", port)
                .put("localIp", localIp)
                .put("wsUrl", "ws://$localIp:$port/uws")
                .put("workspaceLabel", service.getWorkspaceUri()?.let { DocumentFile.fromTreeUri(this@MainActivity, it)?.name } ?: "")
                .toString()
        }

        @JavascriptInterface fun runLocal(command: String): String = runLocalCommand(command)

        /**
         * Async variant of localApiCall. Runs on a background executor so the WebView's
         * JavaScript thread is never blocked while a tool executes. This is critical for
         * browser tools: browserEvaluate() injects JS on that same thread via
         * evaluateJavascript(), so a synchronous bridge call would deadlock the tool.
         * When finished, calls window.__csNativeCb(callbackId, replyJson) on the UI thread.
         */
        @JavascriptInterface fun localApiCallAsync(pathname: String, bodyJson: String, callbackId: String) {
            val deliver: (String) -> Unit = { reply ->
                val safeId = JSONObject.quote(callbackId)
                val safeReply = JSONObject.quote(reply)
                val js = "try{window.__csNativeCb&&window.__csNativeCb($safeId,$safeReply)}catch(e){}"
                runOnUiThread {
                    try {
                        if (::appWeb.isInitialized) appWeb.evaluateJavascript(js, null)
                    } catch (_: Exception) { }
                }
            }
            try {
                bridgeExecutor.execute {
                    val reply: String = try {
                        localApiCall(pathname, bodyJson)
                    } catch (t: Throwable) {
                        JSONObject().put("status", 500)
                            .put("error", (t.message ?: t.javaClass.simpleName).take(1000)).toString()
                    }
                    deliver(reply)
                }
            } catch (_: RejectedExecutionException) {
                deliver(JSONObject().put("status", 429)
                    .put("error", "Native tool bridge is busy. Retry when the current operations finish.").toString())
            }
        }

        @JavascriptInterface fun localApiCall(pathname: String, bodyJson: String): String {
            return try {
                val body = JSONObject(bodyJson.ifBlank { "{}" })
                val data = when (pathname) {
                    "/bridge/status" -> JSONObject().put("connected", true).put("mode", "android-webview").put("browser", browserPageOpen()).put("browserTabs", browserTabs.size).put("tabs", browserTabs.size)
                    "/bridge/call" -> localBrowserBridgeCall(body)
                    "/browser/close" -> { closeAllBrowserTabs(); JSONObject().put("ok", true).put("closed", true) }
                    "/ai/background" -> {
                        val active = body.optBoolean("active", false)
                        if (active) AiRuntimeService.start(this@MainActivity, body.optString("label", ""))
                        else AiRuntimeService.stop(this@MainActivity)
                        JSONObject().put("ok", true).put("active", active)
                    }
                    "/info" -> JSONObject()
                        .put("root", activeWorkspacePath())
                        .put("platform", "android")
                        .put("shell", androidShellStatus().optString("executable", "/system/bin/sh"))
                        .put("shellVersion", androidShellStatus().optString("version", "Android /system/bin/sh"))
                        .put("shells", androidShellInventory())
                        .put("commandExecution", true)
                        .put("node", localRuntimeStatus().optJSONObject("node"))
                        .put("nodePackages", true)
                        .put("toolInstallers", JSONArray().put("npm").put("pypi"))
                        .put("toolInstallLimitations", "Android Local: npm registry packages with lifecycle scripts disabled; PyPI py3-none-any wheels only; no apt/apk/pkg/sudo or arbitrary system binaries. Shell: " + androidShellDescription() + ". Bundled Bash is reported only when its verified executable actually exists.")
                        .put("installedToolsManager", true)
                        .put("python", localRuntimeStatus().optJSONObject("python"))
                        .put("git", if (hasSafWorkspace()) AndroidOpenCodeRuntime.termuxInstalled(this@MainActivity.applicationContext) && AndroidOpenCodeRuntime.termuxPermissionGranted(this@MainActivity.applicationContext) else true)
                        .put("gitRuntime", if (hasSafWorkspace()) "termux_git" else "jgit")
                        .put("gitSafMirrorPolicy", "never")
                        .put("browser", true)
                        .put("browserShown", browserOverlayVisible())
                        .put("browserOpen", browserPageOpen())
                        .put("browserTabs", browserTabs.size)
                        .put("browserUrl", lastBrowserUrl)
                        .put("workspaceKind", if (hasSafWorkspace()) "saf" else if (usesDeviceStorageWorkspace()) "device" else "app-private")
                        .put("workspaceId", workspaceIdentity())
                        .put("provider", "android-native-bridge")
                        .put("safWorkspace", hasSafWorkspace())
                        .put("workspaceLabel", if (hasSafWorkspace()) "Selected folder" else if (usesDeviceStorageWorkspace()) shortStoragePath(localRoot) else "App workspace")
                        // SAF process execution uses a private POSIX mirror with conflict-safe sync.
                        // File APIs continue to address the selected SAF tree directly..
                        .put("fileProvider", "android-native-bridge")
                        .put("shells", androidShellInventory())
                        .put("ptyAvailable", nativePtyAvailable())
                        .put("terminalEmulator", true)
                        .put("localConfig", true)
                        .put("projectUnderstanding", true)
                        .put("codeIndex", true)
                        .put("backgroundTasks", "index_rebuild,diagnostics,command,tests,build,lint,web_crawl,retry")
                        .put("localSkills", true).put("mcpHttpTransport", true).put("mcpStdioTransport", true).put("sqliteDatabase", true).put("sqliteDatabaseSafMirror", hasSafWorkspace())
                        .put("checkpoints", true)
                        .put("checkpointLimits", JSONObject().put("maxFiles", checkpointMaxFiles).put("maxFileBytes", checkpointMaxFileBytes).put("maxTotalBytes", checkpointMaxTotalBytes))
                        .put("dataDir", filesDir.absolutePath)
                        .put("configFile", "")
                        .put("mysql", false)
                        // UWB Bridge info
                        .put("uwbBridge", JSONObject().apply {
                            put("running", uwbBridgeService?.isRunning() ?: false)
                            put("port", uwbBridgeService?.getPort() ?: 8080)
                            put("workspaceUri", uwbBridgeService?.getWorkspaceUri()?.toString() ?: "")
                            put("deviceToken", uwbBridgeService?.getDeviceToken() ?: "")
                            put("hasPermission", uwbBridgeService?.getStatus()?.optBoolean("hasPermission") ?: false)
                        })
                    // The sandbox tools are advertised by the shared Web UI. Android Local has no
                    // Docker/Podman/Wasmtime runtime, so report that honestly instead of returning
                    // a 501 that looks like a broken bridge. No provider is auto-selected and
                    // commands never silently fall back to an unisolated host sandbox.
                    "/sandbox/capabilities" -> localSandboxCapabilities()
                    "/sandbox/profiles" -> JSONObject().put("manifestVersion", 0).put("profiles", JSONArray())
                    "/sandbox/list" -> JSONObject().put("sandboxes", JSONArray())
                        .put("counts", JSONObject().put("active", 0).put("max", 0))
                    "/codespace/install-location" -> localInstallLocation()
                    "/workflow/diagnostics" -> localWorkflowDiagnostics()
                    "/workspace/set" -> {
                        require(!hasSafWorkspace()) { "Use the app's folder picker to change a system-folder workspace" }
                        val dir = File(body.optString("path", "").trim())
                        val canonical = dir.canonicalFile
                        require(canonical.path != "/" && canonical.isDirectory && canonical.canRead()) { "Not a readable folder: ${body.optString("path", "")}" }
                        prefs.edit().putString("workspace_dir", canonical.path).apply()
                        status.text = "Workspace: ${canonical.name}"
                        return localApiCall("/info", "{}")
                    }
                    "/workspace/close" -> {
                        prefs.edit().remove("workspace_dir").remove("workspace_tree_uri").apply()
                        status.text = "Workspace: app storage"
                        return localApiCall("/info", "{}")
                    }
                    "/browser/diagnostics" -> {
                        // Panel/tool diagnostics must not consume rows other callers have not read yet.
                        val savedNetwork = browserNetworkCursor
                        val savedConsole = browserConsoleCursor
                        val diag = try {
                            browserDiagnosticsOnWorker(JSONObject().put("all", true))
                        } finally {
                            browserNetworkCursor = savedNetwork
                            browserConsoleCursor = savedConsole
                        }
                        JSONObject().put("ok", diag.optBoolean("ok", true)).put("url", diag.optString("url"))
                            .put("requests", diag.optJSONArray("network") ?: JSONArray())
                            .put("console", diag.optJSONArray("console") ?: JSONArray())
                            .put("cdp", diag.optBoolean("cdp", false))
                            .put("networkCapture", diag.optString("networkCapture"))
                    }
                    "/diag/log" -> {
                        // Lets the web UI drop breadcrumbs into the same on-device diagnostics
                        // file as the startup log (workspace/explorer debugging).
                        CrashLog.write(this@MainActivity, "web", body.optString("msg", "").take(4000))
                        JSONObject().put("ok", true)
                    }
                    "/opencode/status" -> openCodeStatus()
                    "/opencode/bridge/status" -> { ensureAntiGemEventListener(); antiGemBridge.status() }
                    "/opencode/bridge/start" -> {
                        ensureAntiGemEventListener()
                        val ws = antiGemResolveWorkspace()
                        if (!ws.optBoolean("ok")) JSONObject().put("ok", false).put("error", ws.optString("error"))
                        else antiGemBridge.start(ws.optString("path"), this@MainActivity).put("mirrored", ws.optBoolean("mirrored"))
                    }
                    "/opencode/bridge/stop" -> antiGemBridge.stop()
                    "/opencode/bridge/call" -> {
                        val method = body.optString("method", "GET").uppercase()
                        val path = body.optString("path", "")
                        val callBody = if (body.has("body")) body.optJSONObject("body") else null
                        antiGemBridge.call(method, path, callBody)
                    }
                    "/opencode/bridge/events/start" -> { ensureAntiGemEventListener(); antiGemBridge.startEvents(body.optString("sessionId", "")) }
                    "/opencode/bridge/events/stop" -> antiGemBridge.stopEvents(body.optString("sessionId", ""))
                    "/opencode/termux/permission" -> {
                        AndroidOpenCodeRuntime.requestTermuxPermission(this@MainActivity)
                        JSONObject().put("ok", true)
                            .put("granted", AndroidOpenCodeRuntime.termuxPermissionGranted(this@MainActivity))
                    }
                    "/opencode/models" -> openCodeModels(body)
                    "/opencode/auth/get" -> openCodeAuthView()
                    "/opencode/auth/set" -> openCodeAuthSet(body)
                    "/opencode/keys/list" -> openCodeKeysList()
                    "/opencode/keys/add" -> openCodeKeysAdd(body)
                    "/opencode/keys/select" -> openCodeKeysSelect(body)
                    "/opencode/keys/remove" -> openCodeKeysRemove(body)
                    "/opencode/keys/rotate" -> openCodeKeysRotate(body)
                    "/opencode/install" -> openCodeInstall(body)
                    "/opencode/run" -> openCodeRun(body)
                    "/opencode/run/read" -> AndroidOpenCodeRuntime.readSession(body.optString("sessionId", ""), body.optLong("since", 0))
                    "/opencode/run/cancel" -> AndroidOpenCodeRuntime.cancel(this@MainActivity, body.optString("sessionId", ""))
                    "/opencode/run/probe" -> AndroidOpenCodeRuntime.probeSession(this@MainActivity, body.optString("sessionId", ""))
                    "/opencode/run/timeout" -> {
                        val ms = body.optLong("timeoutMs", 0L)
                        if (ms > 0) {
                            AndroidOpenCodeRuntime.setRunTimeoutMs(ms)
                            prefs.edit().putLong("opencode_run_timeout_ms", AndroidOpenCodeRuntime.runTimeoutMs()).apply()
                        }
                        JSONObject().put("ok", true).put("timeoutMs", AndroidOpenCodeRuntime.runTimeoutMs())
                    }
                    "/opencode/run/watchdog" -> {
                        val ms = body.optLong("watchdogMs", 0L)
                        if (ms > 0) {
                            AndroidOpenCodeRuntime.setNoOutputWatchdogMs(ms)
                            prefs.edit().putLong("opencode_no_output_watchdog_ms", ms).apply()
                        }
                        JSONObject().put("ok", true).put("watchdogMs", AndroidOpenCodeRuntime.noOutputWatchdogMs())
                    }
                    "/opencode/workspace/sync-in" -> openCodeSyncIn()
                    "/opencode/workspace/sync-out" -> openCodeSyncOut()
                    "/workspace/state" -> activeWorkspaceState()
                    "/workspace/active" -> activeWorkspaceState()
                    "/workspace/dirs" -> if (hasSafWorkspace()) safWorkspaceDirs(body.optString("path", activeWorkspacePath())) else localWorkspaceDirs(body.optString("path", localRoot.absolutePath))
                    "/fs/list" -> if (hasSafWorkspace()) safFsList(body.optString("path", activeWorkspacePath()), body.optBoolean("recursive", false)) else localFsList(body.optString("path", ""), body.optBoolean("recursive", false))
                    "/fs/read" -> if (hasSafWorkspace()) safFsRead(body.optString("path", "")) else localFsRead(body.optString("path", ""))
                    "/fs/write" -> if (hasSafWorkspace()) safFsWrite(body.optString("path", ""), body.optString("content", ""), body.optString("b64", "")) else localFsWrite(body.optString("path", ""), body.optString("content", ""), body.optString("b64", ""))
                    "/fs/create" -> localFsCreateExclusive(body.optString("path", ""), body.optBoolean("ignoreIfExists", false))
                    "/fs/editbatch" -> localFsEditBatch(body)
                    "/apk/inspect" -> localApkInspect(body.optString("path", ""))
                    "/apk/extract" -> localApkExtract(body.optString("path", ""), body.optString("destination", ""))
                    "/fs/mkdir" -> if (hasSafWorkspace()) safFsMkdir(body.optString("path", "")) else localFsMkdir(body.optString("path", ""))
                    "/fs/delete" -> if (hasSafWorkspace()) safFsDelete(body.optString("path", ""), body.optBoolean("recursive", false), body.optBoolean("ignoreIfNotExists", false), body.optBoolean("lsp_resource", false)) else localFsDelete(body.optString("path", ""), body.optBoolean("recursive", false), body.optBoolean("ignoreIfNotExists", false), body.optBoolean("lsp_resource", false))
                    "/fs/rename" -> if (hasSafWorkspace()) safFsRename(body.optString("path", ""), body.optString("to", ""), body.optBoolean("ignoreIfExists", false), body.optBoolean("lsp_resource", false)) else localFsRename(body.optString("path", ""), body.optString("to", ""), body.optBoolean("ignoreIfExists", false), body.optBoolean("lsp_resource", false))
                    "/fs/search" -> if (hasSafWorkspace()) safFsSearch(body.optString("path", activeWorkspacePath()), body.optString("query", "")) else localFsSearch(body.optString("path", "."), body.optString("query", ""))
                    "/fs/stat" -> if (hasSafWorkspace()) safFsStat(body.optString("path", "")) else localFsStat(body.optString("path", ""))
                    "/fs/history" -> localFsHistory(body.optString("path", ""))
                    "/fs/undo" -> localFsUndoRedo(body.optString("path", ""), "undo")
                    "/fs/redo" -> localFsUndoRedo(body.optString("path", ""), "redo")
                    "/sessions/save" -> localSessionSave(body)
                    "/sessions/list" -> localSessionList()
                    "/sessions/get" -> localSessionGet(body.optString("id", ""))
                    "/sessions/delete" -> localSessionDelete(body.optString("id", ""))
                    "/project-memory/get" -> localProjectMemoryGet()
                    "/project-memory/set" -> localProjectMemorySet(body)
                    "/config/get" -> localConfigGet()
                    "/config/set" -> localConfigSet(body)
                    "/project/understand" -> localProjectUnderstand()
                    "/project/understand/draft-memory" -> localProjectUnderstandDraft()
                    "/index/status" -> localIndexStatus()
                    "/index/rename" -> localIndexRename(body)
                    "/index/rebuild" -> localIndexRebuild()
                    "/index/search" -> localIndexSearch(body)
                    "/index/symbols" -> localIndexSymbols(body)
                    "/index/references" -> localIndexReferences(body)
                    "/index/related" -> localIndexRelated(body)
                    "/index/map" -> localIndexMap()
                    "/task/list" -> localTaskList()
                    "/task/create" -> localTaskCreate(body)
                    "/task/retry" -> localTaskRetry(body)
                    "/task/cancel" -> localTaskCancel(body.optString("id", ""))
                    "/skills/list" -> AndroidLocalSkills.list(File(filesDir, "skills"), File(localRoot, ".agent/skills"))
                    "/skills/get" -> AndroidLocalSkills.get(File(filesDir, "skills"), File(localRoot, ".agent/skills"), body.optString("name", ""), body.optString("file", ""))
                    "/skills/install" -> localSkillInstall(body)
                    "/skills/remove" -> localSkillRemove(body)
                    "/mcp/list" -> AndroidLocalMcp.list()
                    "/mcp/connect" -> localMcpConnect(body)
                    "/mcp/connect-stdio" -> localMcpStdioConnect(body)
                    "/mcp/tools/list" -> AndroidLocalMcp.listTools(body.optString("id", ""))
                    "/mcp/tools/call" -> localMcpToolCall(body)
                    "/mcp/disconnect" -> localMcpDisconnect(body)
                    "/database/list" -> localDatabaseList()
                    "/database/open" -> localDatabaseOpen(body)
                    "/database/close" -> localDatabaseClose(body)
                    "/database/query" -> localDatabaseQuery(body)
                    "/database/schema" -> localDatabaseSchema(body)
                    "/web/crawl" -> {
                        val url = body.optString("url", "")
                        require(url.startsWith("https://", true)) { "Android Local crawler accepts HTTPS URLs only" }
                        val pages = body.optInt("max_pages", body.optInt("maxPages", 5)).coerceIn(1, 20)
                        val depth = body.optInt("max_depth", body.optInt("depth", 1)).coerceIn(0, 2)
                        val sameHost = body.optBoolean("same_host_only", body.optBoolean("sameHostOnly", true))
                        if (!requestLocalApproval("Crawl public website", "$url\nMaximum pages: $pages\nMaximum depth: $depth\nSame host only: $sameHost")) throw SecurityException("Web crawl was denied")
                        AndroidLocalWebCrawler.crawl(url, pages, depth, sameHost)
                    }
                    "/tools/installed" -> { val home = nativeToolHome(); AndroidInstalledTools.list(home).put("storagePath", home.absolutePath) }
                    "/tools/record" -> AndroidInstalledTools.record(nativeToolHome(), body)
                    "/tools/update-status" -> AndroidInstalledTools.updateStatus(nativeToolHome(), body)
                    "/tools/remove-record" -> AndroidInstalledTools.remove(nativeToolHome(), body)
                    "/runtime/status" -> localRuntimeStatus()
                    "/runtime/capabilities" -> localRuntimeCapabilities()
                    "/runtime/native-pty/build" -> localNativePtyBuild(body)
                    "/process/status" -> localProcessStatus()
                    "/runtime/python/run" -> localPythonRun(body, true)
                    "/runtime/python/exec" -> localPythonRun(body, false)
                    "/runtime/python/packages/list" -> { prepareExecutionWorkspace(); AndroidPythonPackageManager.list(localRoot) }
                    "/runtime/python/packages/install" -> {
                        prepareExecutionWorkspace()
                        val rows = body.optJSONArray("packages") ?: JSONArray()
                        val specs = (0 until rows.length()).map { rows.optString(it, "") }.filter { it.isNotBlank() }
                        if (!requestLocalApproval("Install Python packages (verified pure-Python wheels)", "Packages: ${specs.joinToString(", ")}\nProject: ${localRoot.absolutePath}\nTransitive dependencies are resolved with bounded version constraints. Only verified py3-none-any wheels from official PyPI hosts are accepted; build/install scripts and native extensions are rejected.")) throw SecurityException("Python package installation was denied")
                        AndroidPythonPackageManager.install(localRoot, specs).also { result ->
                            if (hasSafWorkspace()) result.put("workspaceSync", finishExecutionWorkspace())
                        }
                    }
                    "/runtime/python/packages/remove" -> {
                        prepareExecutionWorkspace()
                        val name = body.optString("name", "")
                        if (!requestLocalApproval("Remove Python package", "$name\nProject: ${localRoot.absolutePath}")) throw SecurityException("Python package removal was denied")
                        AndroidPythonPackageManager.remove(localRoot, name).also { result ->
                            if (hasSafWorkspace()) result.put("workspaceSync", finishExecutionWorkspace())
                        }
                    }
                    "/runtime/node/status" -> localRuntimeStatus().optJSONObject("node") ?: JSONObject()
                    "/runtime/node/packages/status" -> { prepareExecutionWorkspace(); AndroidNodePackageManager.status(localRoot) }
                    "/runtime/node/packages/list" -> { prepareExecutionWorkspace(); AndroidNodePackageManager.list(localRoot) }
                    "/runtime/node/packages/install" -> {
                        prepareExecutionWorkspace()
                        val rows = body.optJSONArray("packages") ?: JSONArray()
                        val specs = (0 until rows.length()).map { rows.optString(it, "") }.filter { it.isNotBlank() }
                        if (!requestLocalApproval("Install Node.js packages (lifecycle scripts disabled)", "Packages: ${specs.joinToString(", ")}\nProject: ${localRoot.absolutePath}\nOnly public npm registry tarballs are accepted. Package scripts will not run.")) throw SecurityException("Node package installation was denied")
                        AndroidNodePackageManager.install(localRoot, specs).also { result ->
                            if (hasSafWorkspace()) result.put("workspaceSync", finishExecutionWorkspace())
                        }
                    }
                    "/runtime/node/packages/remove" -> {
                        prepareExecutionWorkspace()
                        val name = body.optString("name", "")
                        if (!requestLocalApproval("Remove Node.js package", "$name\nProject: ${localRoot.absolutePath}")) throw SecurityException("Node package removal was denied")
                        AndroidNodePackageManager.remove(localRoot, name).also { result ->
                            if (hasSafWorkspace()) result.put("workspaceSync", finishExecutionWorkspace())
                        }
                    }
                    "/runtime/node/run", "/runtime/node/exec" -> localNodeRun(body)
                    "/runtime/node/debug/start" -> localNodeRun(JSONObject(body.toString()).put("debug", true).put("background", true))
                    "/runtime/node/debug/targets" -> AndroidNodeInspector.targets(body.optInt("port", 0))
                    "/runtime/node/debug/connect" -> {
                        val id = body.optString("id", "node-debug")
                        val port = body.optInt("port", 0)
                        if (!requestLocalApproval("Attach Node debugger", "Connect to local Node inspector at 127.0.0.1:$port")) throw SecurityException("Debugger attach was denied")
                        AndroidNodeInspector.connect(id, port)
                    }
                    "/runtime/node/debug/request" -> {
                        val id = body.optString("id", "")
                        val method = body.optString("method", "")
                        val params = body.optJSONObject("params") ?: JSONObject()
                        if (!requestLocalApproval("Send Node debugger command", "Session: $id\nMethod: $method\nParameters: ${params.toString().take(1200)}")) throw SecurityException("Debugger request was denied")
                        AndroidNodeInspector.request(id, method, params, body.optLong("timeout_ms", 10_000))
                    }
                    "/runtime/node/debug/events" -> AndroidNodeInspector.events(body.optString("id", ""), body.optInt("limit", 100))
                    "/runtime/node/debug/disconnect" -> AndroidNodeInspector.disconnect(body.optString("id", ""))
                    "/runtime/node/dap/initialize" -> AndroidNodeDapAdapter.initialize()
                    "/runtime/node/dap/attach" -> {
                        val id = body.optString("id", "node-dap")
                        val port = body.optInt("port", 0)
                        if (!requestLocalApproval("Attach Node DAP debugger", "Connect to Node Inspector at 127.0.0.1:$port")) throw SecurityException("DAP debugger attach was denied")
                        AndroidNodeDapAdapter.attach(id, port)
                    }
                    "/runtime/node/dap/request" -> {
                        val id = body.optString("id", "")
                        val command = body.optString("command", "")
                        val args = body.optJSONObject("arguments") ?: JSONObject()
                        if (command !in setOf("threads", "stackTrace", "scopes", "variables", "loadedSources")) {
                            if (!requestLocalApproval("Node debugger: $command", "DAP session: $id\nArguments: ${args.toString().take(1000)}")) throw SecurityException("DAP request was denied")
                        }
                        AndroidNodeDapAdapter.request(id, body.optInt("seq", 1), command, args)
                    }
                    "/runtime/node/dap/events" -> AndroidNodeDapAdapter.events(body.optString("id", ""), body.optInt("limit", 100))
                    "/runtime/node/dap/disconnect" -> AndroidNodeDapAdapter.disconnect(body.optString("id", ""))
                    "/lsp/list" -> AndroidLanguageServerHost.list()
                    "/lsp/status" -> AndroidLanguageServerHost.status(body.optString("id", ""))
                    "/lsp/start" -> localLanguageServerStart(body)
                    "/lsp/autostart" -> localLanguageServerAutoStart(body)
                    "/lsp/setup-baseline" -> localLanguageServerSetupBaseline()
                    "/lsp/initialize" -> AndroidLanguageServerHost.initialize(body.optString("id", ""))
                    "/lsp/initialized" -> AndroidLanguageServerHost.initialized(body.optString("id", ""))
                    "/lsp/send" -> AndroidLanguageServerHost.send(body.optString("id", ""), body.optJSONObject("message") ?: JSONObject())
                    "/lsp/request" -> AndroidLanguageServerHost.request(body.optString("id", ""), body.optString("method", ""), body.optJSONObject("params") ?: JSONObject())
                    "/lsp/notify" -> AndroidLanguageServerHost.notify(body.optString("id", ""), body.optString("method", ""), body.optJSONObject("params") ?: JSONObject())
                    "/lsp/read" -> AndroidLanguageServerHost.read(body.optString("id", ""), body.optInt("limit", 50), body.optInt("waitMs", 0))
                    "/lsp/response" -> AndroidLanguageServerHost.response(body.optString("id", ""), body.optString("requestId", ""), body.optBoolean("remove", true))
                    "/lsp/cancel" -> AndroidLanguageServerHost.cancelRequest(body.optString("id", ""), body.optString("requestId", ""))
                    "/lsp/diagnostics" -> AndroidLanguageServerHost.diagnostics(body.optString("id", ""), body.optString("uri", "").ifBlank { null })
                    "/lsp/document/open" -> AndroidLanguageServerHost.openDocument(body.optString("id", ""), localRoot, body.optString("path", ""), body.optString("languageId", "plaintext"), body.optString("text", ""))
                    "/lsp/document/change" -> AndroidLanguageServerHost.changeDocument(body.optString("id", ""), localRoot, body.optString("path", ""), body.optString("text", ""))
                    "/lsp/document/save" -> AndroidLanguageServerHost.saveDocument(body.optString("id", ""), localRoot, body.optString("path", ""), body.optBoolean("includeText", false))
                    "/lsp/document/close" -> AndroidLanguageServerHost.closeDocument(body.optString("id", ""), localRoot, body.optString("path", ""))
                    "/lsp/completion" -> AndroidLanguageServerHost.documentRequest(body.optString("id", ""), localRoot, body.optString("path", ""), "textDocument/completion", body.optInt("line", 0), body.optInt("character", 0), withLspPartialResultToken(JSONObject(body.optJSONObject("context")?.toString() ?: "{}"), body))
                    "/lsp/hover" -> AndroidLanguageServerHost.documentRequest(body.optString("id", ""), localRoot, body.optString("path", ""), "textDocument/hover", body.optInt("line", 0), body.optInt("character", 0))
                    "/lsp/definition" -> AndroidLanguageServerHost.documentRequest(body.optString("id", ""), localRoot, body.optString("path", ""), "textDocument/definition", body.optInt("line", 0), body.optInt("character", 0))
                    "/lsp/references" -> AndroidLanguageServerHost.documentRequest(body.optString("id", ""), localRoot, body.optString("path", ""), "textDocument/references", body.optInt("line", 0), body.optInt("character", 0), withLspPartialResultToken(JSONObject().put("context", JSONObject().put("includeDeclaration", body.optBoolean("includeDeclaration", true))), body))
                    "/lsp/document-symbols" -> AndroidLanguageServerHost.request(body.optString("id", ""), "textDocument/documentSymbol", withLspPartialResultToken(JSONObject().put("textDocument", JSONObject().put("uri", AndroidLanguageServerHost.documentUri(localRoot, body.optString("path", "")))), body))
                    "/lsp/formatting" -> AndroidLanguageServerHost.request(body.optString("id", ""), "textDocument/formatting", JSONObject().put("textDocument", JSONObject().put("uri", AndroidLanguageServerHost.documentUri(localRoot, body.optString("path", "")))).put("options", JSONObject().put("tabSize", body.optInt("tabSize", 2).coerceIn(1, 8)).put("insertSpaces", body.optBoolean("insertSpaces", true))))
                    "/lsp/rename" -> AndroidLanguageServerHost.documentRequest(body.optString("id", ""), localRoot, body.optString("path", ""), "textDocument/rename", body.optInt("line", 0), body.optInt("character", 0), JSONObject().put("newName", body.optString("newName", "")))
                    "/lsp/signature-help" -> AndroidLanguageServerHost.documentRequest(body.optString("id", ""), localRoot, body.optString("path", ""), "textDocument/signatureHelp", body.optInt("line", 0), body.optInt("character", 0))
                    "/lsp/code-actions" -> AndroidLanguageServerHost.request(body.optString("id", ""), "textDocument/codeAction", JSONObject().put("textDocument", JSONObject().put("uri", AndroidLanguageServerHost.documentUri(localRoot, body.optString("path", "")))).put("range", JSONObject().put("start", JSONObject().put("line", body.optInt("line", 0)).put("character", body.optInt("character", 0))).put("end", JSONObject().put("line", body.optInt("endLine", body.optInt("line", 0))).put("character", body.optInt("endCharacter", body.optInt("character", 0))))).put("context", JSONObject().put("diagnostics", body.optJSONArray("diagnostics") ?: JSONArray())))
                    "/lsp/document-highlights" -> AndroidLanguageServerHost.documentRequest(body.optString("id", ""), localRoot, body.optString("path", ""), "textDocument/documentHighlight", body.optInt("line", 0), body.optInt("character", 0))
                    "/lsp/stop" -> AndroidLanguageServerHost.stop(body.optString("id", ""))
                    "/run" -> localTerminalRun(body)
                    "/term/start" -> localTerminalStart(body)
                    "/term/read" -> localTerminalRead(body)
                    "/term/write" -> localTerminalWrite(body)
                    "/term/resize" -> localTerminalResize(body)
                    "/term/stop", "/term/close" -> localTerminalStop(body.optString("id", ""))
                    "/term/kill" -> localTerminalSignal(body.put("signal", body.optString("signal", "SIGTERM")))
                    "/term/cancel" -> localTerminalSignal(body.put("signal", body.optString("signal", "SIGINT")))
                    "/term/signal" -> localTerminalSignal(body)
                    "/term/info" -> localTerminalInfo(body)
                    "/term/list" -> localTerminalList()
                    "/term/reconcile" -> phase14ReconcileTerminals()
                    "/workflow/status" -> localWorkflowStatus()
                    "/perm/get" -> localPermissionGet()
                    "/audit/list" -> localAuditList(body)
                    "/checkpoints/list" -> localCheckpointList()
                    "/checkpoints/create" -> localCheckpointCreate(body.optString("note", ""))
                    "/checkpoints/compare" -> localCheckpointCompare(body.optString("id", ""))
                    "/checkpoints/restore" -> localCheckpointRestore(body.optString("id", ""), body.optBoolean("removeAdded", false))
                    "/checkpoints/delete" -> localCheckpointDelete(body.optString("id", ""))
                    "/phase12/context" -> localPhase12Context()
                    "/phase12/snapshot/save" -> localPhase12SnapshotSave(body)
                    "/phase12/snapshot/load" -> localPhase12SnapshotLoad(body)
                    "/phase12/history/append" -> localPhase12HistoryAppend(body)
                    "/phase12/history/list" -> localPhase12HistoryList(body)
                    "/git/status" -> localGitStatus()
                    "/git/diff" -> localGitDiff(body)
                    "/git/stage" -> localGitStage(body)
                    "/git/unstage" -> localGitUnstage(body)
                    "/git/discard" -> localGitDiscard(body)
                    "/git/commit" -> localGitCommit(body)
                    "/git/log" -> localGitLog(body)
                    "/git/branches" -> localGitBranches()
                    "/git/init" -> localGitInit()
                    "/git/checkout" -> localGitCheckout(body)
                    "/git/remotes" -> localGitRemotes()
                    "/git/remote/add" -> localGitRemoteAdd(body)
                    "/git/remote/remove" -> localGitRemoteRemove(body)
                    "/git/fetch" -> localGitFetch(body)
                    "/git/push" -> localGitPush(body)
                    "/git/pull" -> localGitPull(body)
                    "/git/show" -> localGitShow(body)
                    "/git/rev-parse" -> localGitRevParse(body)
                    "/git/switch" -> localGitSwitch(body)
                    "/git/restore" -> localGitRestore(body)
                    "/git/merge" -> localGitMerge(body)
                    "/git/reset" -> localGitReset(body)
                    "/git/branch/create" -> localGitBranchCreate(body)
                    "/git/branch/delete" -> localGitBranchDelete(body)
                    "/git/add" -> localGitAdd(body)
                    "/git/operation" -> localGitOperation(body)
                    "/git/cancel" -> safGitCancel(body)
                    "/git/active" -> AndroidTermuxGit.activeOperations()
                    "/ext/marketplace/search" -> {
                        if (!requestExtensionApproval("Search VS Code extensions", "Registry: Open VSX\nQuery: ${body.optString("query", "").take(120)}\nAndroid compatibility search downloads and inspects a small number of bounded VSIX packages.")) throw SecurityException("Marketplace search was denied")
                        AndroidVscodeExtensionManager.search(this@MainActivity.filesDir, body)
                    }
                    "/ext/marketplace/install" -> {
                        val id = body.optString("id", "").take(180)
                        val version = body.optString("version", "").take(80)
                        if (!requestExtensionApproval("Install VS Code extension", "$id@$version\nSource: Open VSX VSIX\nThe package will be checksum-verified, inspected and extracted into app-private storage. Extension code will not execute during installation.")) throw SecurityException("Extension installation was denied")
                        AndroidVscodeExtensionManager.install(this@MainActivity.filesDir, body)
                    }
                    "/ext/marketplace/installed" -> AndroidVscodeExtensionManager.installed(this@MainActivity.filesDir)
                    "/ext/marketplace/activate" -> {
                        val key = body.optString("key", "")
                        val installed = AndroidVscodeExtensionManager.installed(this@MainActivity.filesDir).optJSONArray("items") ?: JSONArray()
                        val selected = (0 until installed.length()).mapNotNull { installed.optJSONObject(it) }.firstOrNull { it.optString("key") == key }
                            ?: throw IllegalArgumentException("Installed extension key was not found")
                        val label = selected.optString("displayName", selected.optString("id", key)).take(120)
                        val identity = selected.optString("id", key).take(180) + "@" + selected.optString("version", "unknown").take(80)
                        if (!requestExtensionApproval("Run VS Code extension", "$label\n$identity\nThe validated extension browser entry will run in a restricted Web Worker. Workspace writes remain separately permission-gated; extension network access is disabled.")) throw SecurityException("Extension activation was denied")
                        JSONObject().put("ok", true).put("key", key).put("id", selected.optString("id")).put("approved", true)
                    }
                    "/ext/marketplace/asset" -> AndroidVscodeExtensionManager.browserAsset(this@MainActivity.filesDir, body)
                    "/ext/marketplace/test" -> {
                        val key = body.optString("key", "")
                        val command = body.optString("command", "").take(160)
                        val installed = AndroidVscodeExtensionManager.installed(this@MainActivity.filesDir).optJSONArray("items") ?: JSONArray()
                        val selected = (0 until installed.length()).mapNotNull { installed.optJSONObject(it) }.firstOrNull { it.optString("key") == key }
                            ?: throw IllegalArgumentException("Installed extension key was not found")
                        val commands = selected.optJSONArray("commands") ?: JSONArray()
                        val declared = (0 until commands.length()).mapNotNull { commands.optJSONObject(it)?.optString("command") }.filter { it.isNotBlank() }
                        if (command !in declared) throw IllegalArgumentException("Only a command declared by this installed extension can be tested")
                        val label = selected.optString("displayName", selected.optString("id", key)).take(120)
                        if (!requestExtensionApproval("Run VS Code extension command", "$label\n${selected.optString("id")}@${selected.optString("version")}\nCommand: $command\nThe extension command may change workspace or application state. Workspace file writes still require their own permission.")) throw SecurityException("Extension command test was denied")
                        JSONObject().put("ok", true).put("key", key).put("command", command).put("approved", true)
                    }
                    "/ext/marketplace/uninstall" -> {
                        val key = body.optString("key", "")
                        if (!requestExtensionApproval("Uninstall VS Code extension", key)) throw SecurityException("Extension uninstall was denied")
                        AndroidVscodeExtensionManager.uninstall(this@MainActivity.filesDir, body)
                    }
                    "/dev/health", "/dev/diagnostics", "/dev/tests", "/dev/lint", "/dev/deps", "/dev/format", "/dev/unused", "/dev/phase15-selftest", "/dev/security-selftest", "/ext/package/inspect" -> localDevEndpoint(pathname, body)
                    else -> throw UnsupportedOperationException("${pathname} is not implemented in the Android Local sandbox yet")
                }
                JSONObject().put("status", 200).put("data", data).toString()
            } catch (e: UnsupportedOperationException) {
                JSONObject().put("status", 501).put("error", e.message ?: "Not implemented locally").toString()
            } catch (e: SecurityException) {
                JSONObject().put("status", 403).put("error", e.message ?: "Local access denied").toString()
            } catch (e: Exception) {
                JSONObject().put("status", 400).put("error", e.message ?: "Local API request failed").toString()
            }
        }
        /**
         * True when the user has picked ANY local folder — SAF tree picker (workspace_tree_uri)
         * or the built-in device-storage browser (workspace_dir, used for internal-storage
         * folders). Must live on NativeAgentBridge so the WebUI sees
         * window.CodeSpaceNative.hasLocalWorkspace and routes file/workspace calls to the device
         * in remote modes (otherwise /info hits the remote server with root:null).
         */
        @JavascriptInterface fun hasLocalWorkspace(): Boolean = hasSafWorkspace() || usesDeviceStorageWorkspace()

        /** Permission mode synced from the Web UI so native file approvals match the UI setting. */
        @JavascriptInterface fun setPermissionMode(mode: String) {
            val safe = when (mode.trim().lowercase()) {
                "all", "ask", "smart", "auto" -> mode.trim().lowercase()
                else -> return
            }
            prefs.edit().putString("uwb_perm_mode", safe).apply()
        }
    }


    private fun localSkillInstall(body: JSONObject): JSONObject {
        val scope = body.optString("scope", "user")
        val name = body.optString("name", "").take(64)
        val source = body.optString("source", "").take(2048)
        val content = body.optString("content", "")
        require(content.length <= 1_000_000) { "Skill content exceeds 1 MB" }
        val target = if (scope == "project") File(localRoot, ".agent/skills/$name") else File(filesDir, "skills/$name")
        if (!requestLocalApproval("Install or replace local skill", "Scope: $scope\nName: $name\nSource: ${source.take(400)}\nTarget: ${target.absolutePath}")) throw SecurityException("Skill installation was denied")
        return AndroidLocalSkills.install(File(filesDir, "skills"), File(localRoot, ".agent/skills"), name, content, source, scope)
    }

    private fun localSkillRemove(body: JSONObject): JSONObject {
        val name = body.optString("name", "")
        if (!requestLocalApproval("Remove local skill", name)) throw SecurityException("Skill removal was denied")
        return AndroidLocalSkills.remove(File(filesDir, "skills"), File(localRoot, ".agent/skills"), name)
    }

    private fun localMcpConnect(body: JSONObject): JSONObject {
        val id = body.optString("id", "").ifBlank { "mcp_" + java.util.UUID.randomUUID().toString().replace("-", "").take(12) }
        val endpoint = body.optString("endpoint", body.optString("url", ""))
        val label = body.optString("name", body.optString("label", id))
        if (!requestLocalApproval("Connect to MCP server", "$label\n$endpoint\nCredentials are held in memory only and are not saved to workspace files.")) throw SecurityException("MCP connection was denied")
        return AndroidLocalMcp.connect(id, label, endpoint, body.optString("token", ""))
    }

    private fun localMcpStdioConnect(body: JSONObject): JSONObject {
        val saf = hasSafWorkspace()
        // A persistent stdio process owns the SAF execution mirror until it exits. Import
        // the selected tree first, and reject a second concurrent workspace execution.
        if (saf) prepareExecutionWorkspace()
        val id = body.optString("id", "").ifBlank { "mcp_" + java.util.UUID.randomUUID().toString().replace("-", "").take(12) }
        val executable = body.optString("executable", "")
        val name = body.optString("name", id)
        val argsArray = body.optJSONArray("args") ?: org.json.JSONArray()
        val args = (0 until argsArray.length()).map { argsArray.optString(it) }
        val cwd = safeFile(body.optString("cwd", ".")).canonicalPath
        val safBinding = if (saf) Pair(prefs.getString("workspace_tree_uri", "") ?: "", workspaceIdentity()) else null
        if (safBinding != null) {
            val ext = File(executable).extension.lowercase()
            require(ext in setOf("sh", "run", "command")) {
                "SAF MCP stdio currently supports executable shell launchers (.sh, .run, .command) because SAF does not preserve portable executable mode bits."
            }
            safMcpWorkspaceBindings[id] = safBinding
        }
        if (!requestLocalApproval("Start local MCP stdio server", "Name: $name\nExecutable: $executable\nArguments: ${args.joinToString(" ").take(600)}\nWorking folder: $cwd\nThe server process runs with the CodeSpace Android app's permissions; this is not an OS sandbox. Use only trusted MCP servers and do not leave detached child processes.\n${if (saf) "SAF mode: runs in the private mirror; additions/edits are synchronized after each tool call and when the process exits. File deletions are not propagated automatically; conflicts preserve the mirror copy." else "Workspace: app-private Local."}")) {
            safMcpWorkspaceBindings.remove(id)
            throw SecurityException("MCP stdio launch was denied")
        }
        return try {
            AndroidLocalMcp.connectStdio(id, name, executable, args, cwd, localRoot) {
                if (safBinding != null) {
                    val sync = AndroidSafExecutionWorkspace.syncOut(this, safBinding.first, safBinding.second)
                    if (sync.optBoolean("ok", false)) safMcpWorkspaceBindings.remove(id, safBinding)
                    sync.optBoolean("ok", false)
                } else true
            }
        } catch (failure: Throwable) {
            if (safBinding != null) {
                val sync = runCatching { AndroidSafExecutionWorkspace.syncOut(this, safBinding.first, safBinding.second) }.getOrNull()
                if (sync?.optBoolean("ok", false) == true) safMcpWorkspaceBindings.remove(id, safBinding)
                else throw IllegalStateException("MCP startup failed (${failure.message}); SAF mirror export also failed. Resolve the workspace conflict, then call mcp_disconnect with session ID $id to retry export.", failure)
            }
            throw failure
        }
    }

    private fun localMcpToolCall(body: JSONObject): JSONObject {
        val id = body.optString("id", "")
        val name = body.optString("name", "")
        val safBinding = safMcpWorkspaceBindings[id]
        if (safBinding != null) {
            require(AndroidLocalMcp.isStdio(id)) {
                "SAF MCP session $id has stopped. Disconnect it to retry any pending final workspace export."
            }
            require(hasSafWorkspace() && (prefs.getString("workspace_tree_uri", "") ?: "") == safBinding.first && workspaceIdentity() == safBinding.second) {
                "This MCP server belongs to a different SAF workspace. Switch back to its original folder or disconnect the server."
            }
        }
        val tools = AndroidLocalMcp.listTools(id).optJSONArray("tools") ?: org.json.JSONArray()
        val metadata = (0 until tools.length()).mapNotNull { tools.optJSONObject(it) }.firstOrNull { it.optString("name") == name }
        require(metadata != null) { "MCP tool was not advertised by the connected server" }
        val args = body.optJSONObject("arguments") ?: JSONObject()
        val description = metadata.optString("description", "").take(500)
        if (!requestLocalApproval("Run MCP tool: $name", "Server: $id\n$description\nArguments: ${args.toString().take(1200)}")) throw SecurityException("MCP tool execution was denied")
        val safStdio = safBinding != null
        if (safStdio) {
            val imported = AndroidSafExecutionWorkspace.syncIn(this, safBinding!!.first, safBinding!!.second)
            require(imported.optBoolean("ok", false)) {
                "SAF MCP sync-in failed for session $id; tool was not run. ${imported.optString("error", imported.optJSONArray("conflicts")?.toString().orEmpty())}"
            }
        }
        val result = AndroidLocalMcp.callTool(id, name, args)
        if (safStdio) {
            val sync = AndroidSafExecutionWorkspace.syncOut(this, safBinding!!.first, safBinding!!.second)
            result.put("workspaceSync", sync)
            require(sync.optBoolean("ok", false)) {
                "MCP tool ran for session $id in the private mirror, but SAF export failed. Mirror changes were preserved; resolve the conflict and disconnect session $id to retry export: ${sync.optString("error", sync.optJSONArray("conflicts")?.toString().orEmpty())}"
            }
        }
        return result
    }

    private fun localMcpDisconnect(body: JSONObject): JSONObject {
        val id = body.optString("id", "")
        val safBinding = safMcpWorkspaceBindings[id]
        val disconnected = AndroidLocalMcp.disconnect(id)
        require(disconnected.optBoolean("disconnected", false)) {
            "MCP server $id could not be stopped safely. Its workspace mirror was not exported; retry disconnect after the process exits."
        }
        require(!disconnected.optBoolean("finalExportPending", false)) {
            "MCP server $id stopped, but its SAF final export still conflicts. Mirror changes were preserved; resolve the conflict and retry mcp_disconnect with session ID $id."
        }
        if (safBinding != null) {
            val sync = AndroidSafExecutionWorkspace.syncOut(this, safBinding.first, safBinding.second)
            disconnected.put("workspaceSync", sync)
            if (sync.optBoolean("ok", false)) safMcpWorkspaceBindings.remove(id, safBinding)
            require(sync.optBoolean("ok", false)) {
                "MCP server $id disconnected, but final SAF export needs attention. Mirror changes were preserved; retry mcp_disconnect with session ID $id after resolving the conflict: ${sync.optString("error", sync.optJSONArray("conflicts")?.toString().orEmpty())}"
            }
        }
        return disconnected
    }

    private val localDatabaseMaxBytes: Long get() = if (hasSafWorkspace()) 64L * 1024L * 1024L else 128L * 1024L * 1024L

    private fun localDatabaseList(): JSONObject {
        if (hasSafWorkspace() && !AndroidLocalDatabase.hasOpen(localRoot)) prepareExecutionWorkspace()
        return AndroidLocalDatabase.list(localRoot).put("workspace", if (hasSafWorkspace()) "saf-mirror" else "local")
    }

    private fun localDatabaseOpen(body: JSONObject): JSONObject {
        val name = body.optString("name", "")
        val create = body.optBoolean("create", false)
        if (create && !requestLocalApproval("Create local SQLite database", name)) throw SecurityException("Database creation was denied")
        if (hasSafWorkspace()) {
            require(!AndroidLocalDatabase.hasOpen(localRoot)) { "Close the currently open SQLite database before opening another SAF workspace database" }
            prepareExecutionWorkspace()
        }
        val opened = AndroidLocalDatabase.open(localRoot, name, create, localDatabaseMaxBytes)
        if (hasSafWorkspace() && create) {
            // Persist database creation before reporting success; the mirror remains the execution copy.
            AndroidLocalDatabase.close(localRoot, name, localDatabaseMaxBytes)
            val sync = finishExecutionWorkspace()
            require(sync.optBoolean("ok", false)) {
                "SQLite database was created in the private SAF mirror but could not be exported. Resolve the reported workspace conflict and retry: ${sync.optString("error", sync.optJSONArray("conflicts")?.toString().orEmpty())}"
            }
            return AndroidLocalDatabase.open(localRoot, name, false, localDatabaseMaxBytes).put("workspaceSync", sync)
        }
        return opened
    }

    private fun localDatabaseClose(body: JSONObject): JSONObject {
        val name = body.optString("name", "")
        val closed = AndroidLocalDatabase.close(localRoot, name, localDatabaseMaxBytes)
        if (!hasSafWorkspace()) return closed
        val sync = finishExecutionWorkspace()
        return closed.put("workspaceSync", sync).put("syncOk", sync.optBoolean("ok", false))
    }

    private fun localDatabaseSchema(body: JSONObject): JSONObject {
        return AndroidLocalDatabase.schema(localRoot, body.optString("name", ""), localDatabaseMaxBytes)
    }

    private fun localDatabaseQuery(body: JSONObject): JSONObject {
        val sql = body.optString("sql", "")
        val readOnly = sql.trimStart().startsWith("SELECT", true) || sql.trimStart().startsWith("WITH", true) || sql.trimStart().startsWith("EXPLAIN", true) || Regex("^PRAGMA\\s+(table_info|table_xinfo|table_list|index_list|index_info|foreign_key_list|database_list|compile_options|foreign_key_check)\\b", RegexOption.IGNORE_CASE).containsMatchIn(sql.trim())
        if (!readOnly && !requestLocalApproval("Execute SQLite write statement", "Database: ${body.optString("name")}\nSQL: ${sql.take(1000)}")) throw SecurityException("Database write was denied")
        val name = body.optString("name", "")
        val result = AndroidLocalDatabase.query(localRoot, name, sql, localDatabaseMaxBytes)
        if (hasSafWorkspace() && !readOnly) {
            AndroidLocalDatabase.close(localRoot, name, localDatabaseMaxBytes)
            val sync = finishExecutionWorkspace()
            result.put("workspaceSync", sync).put("databaseClosed", true)
            if (sync.optBoolean("ok", false)) {
                AndroidLocalDatabase.open(localRoot, name, false, localDatabaseMaxBytes)
                result.put("databaseReopened", true)
            } else {
                result.put("databaseReopened", false)
                    .put("syncWarning", "The write is safe in the private mirror, but SAF export conflicted. The database remains closed until the conflict is resolved.")
            }
        }
        return result
    }

    private fun localLanguageServerResolveBin(packageName: String, commandName: String): String? {
        val root = localRoot.canonicalFile
        val modules = File(root, "node_modules")
        if (!modules.isDirectory || java.nio.file.Files.isSymbolicLink(modules.toPath())) return null
        val rawPackageDir = File(modules, packageName)
        if (java.nio.file.Files.isSymbolicLink(rawPackageDir.toPath())) return null
        val packageDir = rawPackageDir.canonicalFile
        val modulesRoot = modules.canonicalFile
        if (!packageDir.path.startsWith(modulesRoot.path + File.separator) || !packageDir.isDirectory) return null
        val manifest = File(packageDir, "package.json")
        if (!manifest.isFile || manifest.length() > 1_000_000L || java.nio.file.Files.isSymbolicLink(manifest.toPath())) return null
        val packageJson = runCatching { JSONObject(manifest.readText(Charsets.UTF_8)) }.getOrNull() ?: return null
        val bin = packageJson.opt("bin")
        val raw = when (bin) {
            is String -> bin
            is JSONObject -> bin.optString(commandName, "")
            else -> ""
        }.trim()
        if (raw.isBlank() || raw.length > 1024 || raw.contains('\\') || raw.contains('\u0000')) return null
        val relative = raw.removePrefix("./")
        if (File(relative).isAbsolute || relative.split('/').any { it.isBlank() || it == "." || it == ".." }) return null
        var rawTarget = packageDir
        for (part in relative.split('/')) {
            rawTarget = File(rawTarget, part)
            if (java.nio.file.Files.isSymbolicLink(rawTarget.toPath())) return null
        }
        val target = rawTarget.canonicalFile
        if (!target.path.startsWith(packageDir.path + File.separator) || !target.isFile) return null
        val extension = target.extension.lowercase()
        val nodeShebang = if (extension.isBlank()) runCatching {
            target.bufferedReader().use { it.readLine()?.trim()?.let { line -> line.startsWith("#!") && line.contains("node", true) } == true }
        }.getOrDefault(false) else false
        if (extension !in setOf("js", "cjs", "mjs") && !nodeShebang) return null
        return root.toPath().relativize(target.toPath()).toString().replace(File.separatorChar, '/')
    }

    @Synchronized
    private fun localLanguageServerSetupBaseline(): JSONObject {
        if (hasSafWorkspace()) throw UnsupportedOperationException("Language-server setup requires the app-private Local workspace.")
        val root = localRoot.canonicalFile
        val toolsDir = File(root, ".codespace-tools")
        val rawConfigFile = File(toolsDir, "lsp.json")
        require(!java.nio.file.Files.isSymbolicLink(toolsDir.toPath()) && !java.nio.file.Files.isSymbolicLink(rawConfigFile.toPath())) {
            "LSP configuration path cannot contain a symbolic link"
        }
        require(!toolsDir.exists() || toolsDir.isDirectory) { "LSP tools path is not a directory" }
        val configFile = rawConfigFile.canonicalFile
        require(configFile.path.startsWith(root.path + File.separator)) { "Invalid LSP configuration location" }
        require(!rawConfigFile.exists() || rawConfigFile.isFile) { "LSP configuration path is not a regular file" }
        val currentConfig = if (configFile.isFile) {
            require(configFile.length() <= 32_000L) { "LSP configuration exceeds 32 KB" }
            JSONObject(configFile.readText(Charsets.UTF_8))
        } else JSONObject()
        require(!currentConfig.has("servers") || currentConfig.optJSONArray("servers") != null) { "LSP configuration 'servers' must be an array" }
        val currentServers = currentConfig.optJSONArray("servers") ?: JSONArray()
        require(currentServers.length() <= 64) { "LSP configuration contains too many server entries" }

        val baselinePackages = listOf(
            "typescript-language-server" to listOf("typescript-language-server"),
            "pyright" to listOf("pyright-langserver"),
            "vscode-langservers-extracted" to listOf("vscode-html-language-server", "vscode-css-language-server", "vscode-json-language-server")
        )
        val beforeRows = AndroidNodePackageManager.list(localRoot).optJSONArray("packages") ?: JSONArray()
        val beforeNames = (0 until beforeRows.length()).mapNotNull { beforeRows.optJSONObject(it)?.optString("name") }.toSet()
        val specs = baselinePackages.filter { (name, bins) -> name !in beforeNames || bins.any { localLanguageServerResolveBin(name, it) == null } }
            .map { it.first }.distinct().let { missing -> if ("typescript" !in beforeNames) missing + "typescript" else missing }
        if (!requestLocalApproval(
                if (specs.isEmpty()) "Configure baseline language servers" else "Install baseline language servers",
                "Packages to install or repair: ${if (specs.isEmpty()) "none" else specs.joinToString(", ")}\nLanguages: JavaScript, TypeScript, Python, HTML, CSS/SCSS and JSON\nProject: ${localRoot.absolutePath}\nDownloads use the official npm registry. Lifecycle scripts remain disabled; native add-ons and peer-dependency conflict solving are not supported."
            )) throw SecurityException("Language-server setup was denied")
        if (!toolsDir.exists()) require(toolsDir.mkdirs()) { "Could not create the Local language-server configuration directory" }

        val install = if (specs.isEmpty()) JSONObject().put("installed", JSONArray()).put("failed", JSONArray())
            else AndroidNodePackageManager.install(localRoot, specs)
        val installedRows = install.optJSONArray("installed") ?: JSONArray()
        val installedPackages = AndroidNodePackageManager.list(localRoot).optJSONArray("packages") ?: JSONArray()
        val installedNames = (0 until installedPackages.length()).mapNotNull { installedPackages.optJSONObject(it)?.optString("name") }.toSet()
        val existingLanguages = mutableSetOf<String>()
        val merged = JSONArray()
        val unavailable = JSONArray()
        for (i in 0 until currentServers.length()) {
            val entry = currentServers.optJSONObject(i) ?: continue
            val language = entry.optString("language", "").trim().lowercase()
            val executable = entry.optString("executable", "").trim()
            val args = entry.optJSONArray("args") ?: JSONArray()
            val valid = runCatching {
                if (language.isBlank() || executable.isBlank()) false
                else if (executable == "node") {
                    if (args.length() == 0) false else {
                        val raw = args.optString(0)
                        val script = (if (File(raw).isAbsolute) File(raw) else File(root, raw)).canonicalFile
                        script.isFile && script.path.startsWith(root.path + File.separator) && script.extension.lowercase() in setOf("js", "cjs", "mjs")
                    }
                } else {
                    val binRoot = File(root, ".codespace-tools/bin").canonicalFile
                    val bin = (if (File(executable).isAbsolute) File(executable) else File(root, executable)).canonicalFile
                    bin.isFile && bin.canExecute() && bin.path.startsWith(binRoot.path + File.separator)
                }
            }.getOrDefault(false)
            if (valid) { merged.put(JSONObject(entry.toString())); existingLanguages.add(language) }
            else unavailable.put(JSONObject().put("language", language).put("reason", "Removed stale language-server configuration; the executable or entrypoint is missing or outside the trusted tools/workspace directory"))
        }
        val added = JSONArray()

        fun addServer(language: String, packageName: String, binName: String) {
            if (language in existingLanguages) return
            val missingTypeScriptPeer = packageName == "typescript-language-server" && "typescript" !in installedNames
            if (packageName !in installedNames || missingTypeScriptPeer) {
                unavailable.put(JSONObject().put("language", language)
                    .put("package", if (missingTypeScriptPeer) "typescript" else packageName)
                    .put("reason", if (missingTypeScriptPeer) "TypeScript peer package was not installed" else "Package was not installed"))
                return
            }
            val entrypoint = localLanguageServerResolveBin(packageName, binName)
            if (entrypoint == null) {
                unavailable.put(JSONObject().put("language", language).put("package", packageName).put("reason", "Could not resolve a safe JavaScript entrypoint from package.json"))
                return
            }
            val server = JSONObject().put("language", language).put("executable", "node")
                .put("args", JSONArray().put(entrypoint).put("--stdio"))
            merged.put(server); added.put(server); existingLanguages.add(language)
        }

        addServer("javascript", "typescript-language-server", "typescript-language-server")
        addServer("typescript", "typescript-language-server", "typescript-language-server")
        addServer("python", "pyright", "pyright-langserver")
        addServer("html", "vscode-langservers-extracted", "vscode-html-language-server")
        addServer("css", "vscode-langservers-extracted", "vscode-css-language-server")
        addServer("scss", "vscode-langservers-extracted", "vscode-css-language-server")
        addServer("json", "vscode-langservers-extracted", "vscode-json-language-server")

        currentConfig.put("servers", merged)
        val temporary = File(toolsDir, "lsp.json.codespace.tmp")
        try {
            temporary.writeText(currentConfig.toString(2) + "\n", Charsets.UTF_8)
            try {
                java.nio.file.Files.move(
                    temporary.toPath(), configFile.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: Exception) {
                java.nio.file.Files.move(temporary.toPath(), configFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temporary.exists()) temporary.delete()
        }
        return JSONObject().put("installed", installedRows).put("installFailures", install.optJSONArray("failed") ?: JSONArray())
            .put("configured", added).put("unavailable", unavailable).put("config", ".codespace-tools/lsp.json")
            .put("scriptsRun", false).put("message", if (unavailable.length() == 0) "Baseline language servers are installed and configured. Open a supported file to start its server." else "Some language servers could not be configured; see unavailable entries.")
    }

    private fun withLspPartialResultToken(params: JSONObject, body: JSONObject): JSONObject {
        val token = body.optString("partialResultToken", "")
        if (token.isNotBlank()) {
            require(token.length <= 120 && token.matches(Regex("^codespace-partial-[a-zA-Z0-9_-]{8,48}-[1-9][0-9]{0,17}$"))) {
                "Invalid CodeSpace partial-result token"
            }
            params.put("partialResultToken", token)
        }
        return params
    }

    private fun localLanguageServerAutoStart(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) throw UnsupportedOperationException("Language servers currently require the app-private Local workspace.")
        val language = body.optString("language", "").trim().lowercase()
        require(language.matches(Regex("^[a-z0-9_+.-]{1,64}$"))) { "Invalid language ID" }
        val configFile = File(localRoot, ".codespace-tools/lsp.json").canonicalFile
        require(configFile.path.startsWith(localRoot.canonicalPath + File.separator)) { "Invalid LSP configuration location" }
        if (!configFile.isFile) return JSONObject().put("configured", false).put("available", false).put("reason", "Create .codespace-tools/lsp.json to configure a language server")
        require(configFile.length() <= 32_000L) { "LSP configuration exceeds 32 KB" }
        val config = JSONObject(configFile.readText(Charsets.UTF_8))
        val entries = config.optJSONArray("servers") ?: org.json.JSONArray()
        val entry = (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
            .firstOrNull { it.optString("language", "").equals(language, true) }
            ?: return JSONObject().put("configured", true).put("available", false).put("reason", "No server configured for $language")
        val executableRaw = entry.optString("executable", "").trim()
        require(executableRaw.isNotBlank() && executableRaw.length <= 2048) { "Language server executable is missing" }
        val executable = if (executableRaw == "node") "node" else if (File(executableRaw).isAbsolute) File(executableRaw).canonicalPath else File(localRoot, executableRaw).canonicalPath
        val rawArgs = entry.optJSONArray("args") ?: org.json.JSONArray()
        require(rawArgs.length() <= 32) { "Too many language-server arguments" }
        val args = (0 until rawArgs.length()).map { rawArgs.optString(it) }
        val id = "lsp_${java.util.UUID.randomUUID().toString().replace("-", "").take(16)}"
        if (!requestLocalApproval("Start $language language server", "$executable\nArguments: ${args.joinToString(" ").take(500)}\nConfiguration: .codespace-tools/lsp.json")) {
            throw SecurityException("Starting the language server was denied")
        }
        return AndroidLanguageServerHost.start(localRoot, id, language, executable, args, File(applicationInfo.nativeLibraryDir, "libcodespace-node-runner.so")).put("configured", true)
    }

    private fun localLanguageServerStart(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) throw UnsupportedOperationException("Language servers currently require the app-private Local workspace.")
        val id = body.optString("id", "").trim()
        val language = body.optString("language", "").trim()
        val executable = body.optString("executable", "").trim()
        val rawArgs = body.optJSONArray("args") ?: org.json.JSONArray()
        require(rawArgs.length() <= 32) { "Too many language-server arguments" }
        val args = (0 until rawArgs.length()).map { rawArgs.optString(it) }
        require(requestLocalApproval("Start language server ($language)", executable + if (args.isEmpty()) "" else "\nArguments: ${args.joinToString(" ").take(500)}")) { "Starting the language server was denied" }
        return AndroidLanguageServerHost.start(localRoot, id, language, executable, args, File(applicationInfo.nativeLibraryDir, "libcodespace-node-runner.so"))
    }

    // Native workspace checkpoints. Snapshots are stored in app-private storage and use the
    // same exclusion/size policy for app-private and SAF workspaces. Restore always creates a
    // safety snapshot first; files added later are preserved unless the caller explicitly opts in.
    private val checkpointRoot by lazy { File(filesDir, "checkpoints").apply { mkdirs() } }
    private val checkpointMaxFiles = 5000
    private val checkpointMaxFileBytes = 8L * 1024L * 1024L
    private val checkpointMaxTotalBytes = 100L * 1024L * 1024L
    private fun checkpointId(raw: String): String {
        require(raw.matches(Regex("^[A-Za-z0-9_-]{8,64}$"))) { "Invalid checkpoint ID" }
        return raw
    }
    private fun checkpointMeta(id: String): File = File(File(checkpointRoot, checkpointId(id)), "meta.json")
    private fun checkpointZip(id: String): File = File(File(checkpointRoot, checkpointId(id)), "workspace.zip")
    private fun checkpointReadBytes(path: String, max: Long): ByteArray? {
        return if (hasSafWorkspace()) {
            val doc = try { safDocument(path) } catch (_: Exception) { null } ?: return null
            if (!doc.isFile || doc.length() > max) return null
            contentResolver.openInputStream(doc.uri)?.use { input -> input.readBytes().takeIf { it.size.toLong() <= max } }
        } else {
            val file = safeFile(path)
            if (!file.isFile || file.length() > max || file.isSymbolicLinkCompat()) return null
            file.inputStream().use { it.readBytes().takeIf { it.size.toLong() <= max } }
        }
    }
    private fun checkpointHash(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private fun checkpointExcluded(path: String): Boolean {
        val n = path.substringAfterLast('/').lowercase()
        return path.split('/').any { it in setOf(".git", "node_modules", ".gradle", "build", "dist", "target", ".next", "vendor", "__pycache__") } ||
            n.startsWith(".env") || n.endsWith(".pem") || n.endsWith(".key") || n.endsWith(".p12") || n.endsWith(".pfx") || n in setOf("id_rsa", "id_ed25519", "credentials.json")
    }
    private fun localCheckpointCreate(note: String, internal: Boolean = false): JSONObject {
        val (items, inventoryTruncated) = localWorkspaceInventory(checkpointMaxFiles + 1)
        val id = "cp_" + java.util.UUID.randomUUID().toString().replace("-", "")
        val dir = File(checkpointRoot, id).apply { mkdirs() }
        val zipFile = File(dir, "workspace.zip")
        val skipped = JSONObject().put("tooLarge", 0).put("unreadable", 0).put("excluded", 0).put("totalLimit", 0)
        var count = 0; var total = 0L; var complete = !inventoryTruncated
        try {
            ZipOutputStream(zipFile.outputStream().buffered()).use { zip ->
                for (item in items) {
                    if (item.directory) continue
                    if (checkpointExcluded(item.path)) { skipped.put("excluded", skipped.optInt("excluded") + 1); complete = false; continue }
                    if (count >= checkpointMaxFiles) { skipped.put("totalLimit", skipped.optInt("totalLimit") + 1); complete = false; break }
                    if (item.size > checkpointMaxFileBytes) { skipped.put("tooLarge", skipped.optInt("tooLarge") + 1); complete = false; continue }
                    val bytes = try { checkpointReadBytes(item.path, checkpointMaxFileBytes) } catch (_: Exception) { null }
                    if (bytes == null) { skipped.put("unreadable", skipped.optInt("unreadable") + 1); complete = false; continue }
                    if (total + bytes.size > checkpointMaxTotalBytes) { skipped.put("totalLimit", skipped.optInt("totalLimit") + 1); complete = false; break }
                    val entry = ZipEntry(item.path).apply { time = item.modified.takeIf { it > 0 } ?: System.currentTimeMillis() }
                    zip.putNextEntry(entry); zip.write(bytes); zip.closeEntry()
                    total += bytes.size; count++
                }
            }
            val meta = JSONObject().put("id", id).put("note", note.take(200)).put("createdAt", System.currentTimeMillis())
                .put("fileCount", count).put("totalBytes", total).put("complete", complete).put("checkpointSkipped", skipped)
                .put("workspace", if (hasSafWorkspace()) "saf" else "app-private")
            checkpointMeta(id).writeText(meta.toString(), Charsets.UTF_8)
            checkpointTrim(id)
            return meta
        } catch (e: Exception) {
            dir.deleteRecursively(); throw e
        }
    }
    private fun checkpointTrim(keepId: String) {
        val dirs = checkpointRoot.listFiles()?.filter { it.isDirectory && checkpointMeta(it.name).isFile }?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        dirs.forEachIndexed { index, dir ->
            val size = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            total += size
            if (dir.name != keepId && (index >= 20 || total > 500L * 1024L * 1024L)) dir.deleteRecursively()
        }
    }
    private fun localCheckpointList(): JSONObject {
        val rows = org.json.JSONArray()
        checkpointRoot.listFiles()?.filter { it.isDirectory && checkpointMeta(it.name).isFile && checkpointZip(it.name).isFile }
            ?.sortedByDescending { checkpointMeta(it.name).lastModified() }?.take(50)?.forEach { dir ->
                try { rows.put(JSONObject(checkpointMeta(dir.name).readText(Charsets.UTF_8))) } catch (_: Exception) { }
            }
        return JSONObject().put("checkpoints", rows)
    }
    private fun checkpointReadEntry(zip: ZipInputStream, limit: Long): ByteArray {
        val out = ByteArrayOutputStream(); val buffer = ByteArray(16 * 1024); var count = 0L
        while (true) { val n = zip.read(buffer); if (n < 0) break; count += n; require(count <= limit) { "Checkpoint entry exceeds per-file limit" }; out.write(buffer, 0, n) }
        return out.toByteArray()
    }
    private fun checkpointEntries(id: String): LinkedHashMap<String, ByteArray> {
        val zipFile = checkpointZip(id); require(zipFile.isFile && zipFile.length() <= checkpointMaxTotalBytes + 2_000_000L) { "Checkpoint archive is missing or exceeds limits" }
        val out = linkedMapOf<String, ByteArray>(); var total = 0L
        ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) { zip.closeEntry(); continue }
                val name = entry.name.replace('\\', '/')
                require(name.isNotBlank() && !name.startsWith('/') && !name.split('/').any { it == ".." || it.isBlank() } && !checkpointExcluded(name)) { "Unsafe path in checkpoint" }
                require(!out.containsKey(name) && out.size < checkpointMaxFiles) { "Checkpoint contains duplicate or too many files" }
                val bytes = checkpointReadEntry(zip, checkpointMaxFileBytes)
                require(total + bytes.size <= checkpointMaxTotalBytes) { "Checkpoint exceeds restore limits" }
                out[name] = bytes; total += bytes.size; zip.closeEntry()
            }
        }
        return out
    }
    private fun localCheckpointCompare(rawId: String): JSONObject {
        val id = checkpointId(rawId); val metaFile = checkpointMeta(id); require(metaFile.isFile) { "Checkpoint not found" }
        val meta = JSONObject(metaFile.readText(Charsets.UTF_8)); val saved = checkpointEntries(id)
        val (items, currentTruncated) = localWorkspaceInventory(checkpointMaxFiles + 1)
        val current = items.filter { !it.directory && !checkpointExcluded(it.path) }.associateBy { it.path }
        val modified = org.json.JSONArray(); val missing = org.json.JSONArray(); val added = org.json.JSONArray()
        for ((path, bytes) in saved) {
            val now = current[path]
            if (now == null) missing.put(path) else {
                val actual = checkpointReadBytes(path, checkpointMaxFileBytes)
                if (actual == null || checkpointHash(actual) != checkpointHash(bytes)) modified.put(path)
            }
        }
        current.keys.filter { !saved.containsKey(it) }.sorted().forEach { added.put(it) }
        val skipped = meta.optJSONObject("checkpointSkipped") ?: JSONObject()
        return JSONObject().put("id", id).put("modified", modified).put("missing", missing).put("added", added)
            .put("modifiedCount", modified.length()).put("missingCount", missing.length()).put("addedCount", added.length())
            .put("complete", meta.optBoolean("complete", false) && !currentTruncated)
            .put("checkpointSkipped", skipped)
    }
    private fun localCheckpointRestore(rawId: String, removeAdded: Boolean): JSONObject {
        val id = checkpointId(rawId); val meta = JSONObject(checkpointMeta(id).readText(Charsets.UTF_8))
        val cmp = localCheckpointCompare(id); val modified = cmp.optJSONArray("modified")!!; val missing = cmp.optJSONArray("missing")!!; val added = cmp.optJSONArray("added")!!
        require(modified.length() + missing.length() + (if (removeAdded) added.length() else 0) > 0) { "Workspace already matches this checkpoint" }
        if (removeAdded) require(cmp.optBoolean("complete")) { "Cannot delete later-added files because the checkpoint or current scan is incomplete" }
        if (!requestLocalApproval("Restore workspace checkpoint", "${modified.length()} modified, ${missing.length()} missing${if (removeAdded) ", ${added.length()} added files to delete" else "; later-added files will be kept"}")) throw SecurityException("Checkpoint restore was denied")
        val safety = localCheckpointCreate("Safety before restore of $id", true)
        val saved = checkpointEntries(id); var restored = 0; var removed = 0
        val targets = linkedSetOf<String>()
        for (i in 0 until modified.length()) targets.add(modified.getString(i))
        for (i in 0 until missing.length()) targets.add(missing.getString(i))
        targets.forEach { path ->
            val bytes = saved[path] ?: return@forEach
            if (hasSafWorkspace()) {
                val rel = safRelative(path); val parts = rel.split('/'); var parent = safRoot()
                for (part in parts.dropLast(1)) parent = parent.findFile(part) ?: parent.createDirectory(part) ?: throw IllegalStateException("Could not recreate folder for $path")
                val name = parts.last(); val existing = parent.findFile(name)
                require(existing == null || existing.isFile) { "Cannot overwrite a directory: $path" }
                val doc = existing ?: parent.createFile("application/octet-stream", name) ?: throw IllegalStateException("Could not recreate $path")
                contentResolver.openOutputStream(doc.uri, "wt")?.use { it.write(bytes) } ?: throw IllegalStateException("Could not write $path")
            } else {
                val target = safeFile(path); target.parentFile?.mkdirs(); target.outputStream().use { it.write(bytes) }
            }
            restored++
        }
        if (removeAdded) for (i in 0 until added.length()) {
            val path = added.getString(i)
            val ok = if (hasSafWorkspace()) {
                val doc = try { safDocument(path) } catch (_: Exception) { null }
                doc != null && doc.isFile && doc.delete()
            } else {
                val f = safeFile(path); f.isFile && !f.isSymbolicLinkCompat() && f.delete()
            }
            if (ok) removed++
        }
        return JSONObject().put("ok", true).put("restoredCount", restored).put("removedAddedCount", removed)
            .put("safetyCheckpointId", safety.optString("id")).put("safetyCheckpointComplete", safety.optBoolean("complete"))
            .put("incompleteCheckpoint", !meta.optBoolean("complete", false) || !cmp.optBoolean("complete", false))
    }
    private fun localCheckpointDelete(rawId: String): JSONObject {
        val id = checkpointId(rawId); require(checkpointMeta(id).isFile) { "Checkpoint not found" }
        if (!requestLocalApproval("Delete workspace checkpoint", id)) throw SecurityException("Checkpoint deletion was denied")
        val dir = File(checkpointRoot, id); require(dir.canonicalPath.startsWith(checkpointRoot.canonicalPath + File.separator))
        require(dir.deleteRecursively()) { "Could not delete checkpoint" }
        return JSONObject().put("ok", true).put("id", id)
    }

    // Native JGit support for the app-private workspace. SAF document trees are intentionally
    // excluded because JGit requires random-access filesystem semantics that DocumentFile does not provide.
    private fun localGitRequireWorkspace(): File {
        if (hasSafWorkspace()) throw UnsupportedOperationException("Native JGit is used only for the app-private Local workspace. SAF folders are handled by the audited Termux Git bridge against the live folder.")
        val rootDir = localRoot.canonicalFile
        require(rootDir.isDirectory) { "Local workspace is unavailable" }
        return rootDir
    }

    private fun localGitOpen(): Git {
        val rootDir = localGitRequireWorkspace()
        val gitDir = File(rootDir, ".git")
        if (!gitDir.exists() || !gitDir.isDirectory) throw IllegalStateException("This workspace is not a standard Git repository. Initialize a repository first; linked worktrees are not supported yet.")
        return Git.open(rootDir)
    }

    private fun localGitPath(raw: String): String {
        val value = raw.replace('\\', '/').trim()
        require(value.isNotEmpty() && value.length <= 1024 && !value.startsWith('/') && !value.matches(Regex("^[A-Za-z]:.*"))) { "Invalid Git path" }
        val parts = value.split('/')
        require(parts.none { it.isBlank() || it == "." || it == ".." }) { "Git path must stay inside the workspace" }
        require(parts.firstOrNull() != ".git") { "Direct .git access is not allowed" }
        return parts.joinToString("/")
    }

    // ---------------------------------------------------------------------
    // SAF-aware Termux Git bridge
    // ---------------------------------------------------------------------
    // JGit remains the implementation for the app-private Local workspace. A SAF folder is
    // handled by Termux's real Git binary against the verified live shared-storage path; the
    // app-private SAF execution mirror is never used as a repository.

    private fun safGitWorkspace(): AndroidTermuxGit.Workspace =
        AndroidTermuxGit.resolveSafWorkspace(this, prefs).getOrElse {
            throw IllegalStateException(it.message ?: "The selected SAF workspace is unavailable")
        }

    private fun safGitRun(
        args: List<String>,
        kind: AndroidTermuxGit.Kind,
        timeoutMs: Int = 30_000,
        commitIdentity: Pair<String, String>? = null,
        remoteTransport: Boolean = false
    ): JSONObject = AndroidTermuxGit.runForSelectedWorkspace(this, prefs, args, kind, timeoutMs, commitIdentity, remoteTransport)

    private fun safGitRunAt(
        workspace: AndroidTermuxGit.Workspace,
        args: List<String>,
        kind: AndroidTermuxGit.Kind,
        timeoutMs: Int = 30_000,
        remoteTransport: Boolean = false,
        remoteTransportUrls: List<String> = emptyList()
    ): JSONObject = AndroidTermuxGit.runForWorkspace(this, workspace, args, kind, timeoutMs, remoteTransport, remoteTransportUrls)

    private fun safGitRemoteUrls(
        workspace: AndroidTermuxGit.Workspace,
        remote: String,
        push: Boolean = false
    ): List<String> {
        require(TermuxGitPolicy.isSafeRemoteName(remote)) { "Invalid Git remote name" }
        val args = if (push) listOf("remote", "get-url", "--push", "--all", remote)
            else listOf("remote", "get-url", "--all", remote)
        val result = safGitRequireOk(safGitRunAt(workspace, args, AndroidTermuxGit.Kind.READ, 15_000, true))
        val urls = result.optString("stdout", "").lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()
        require(TermuxGitPolicy.remoteTransportKind(urls) != null) {
            "SAF remote operations require effective HTTPS or SSH URLs without embedded passwords, mixed transports, unsafe hostnames, query strings or fragments."
        }
        return urls
    }

    private fun safGitVerifyRemoteTransport(urls: List<String>) {
        when (TermuxGitPolicy.remoteTransportKind(urls)) {
            "https" -> Unit
            "ssh" -> safGitRequireOk(AndroidTermuxGit.verifySshHostKeys(this, urls))
            else -> throw IllegalArgumentException("The effective Git remote URLs do not use one supported secure transport.")
        }
    }

    private fun safGitCurrentBranch(workspace: AndroidTermuxGit.Workspace): String {
        val r = safGitRequireOk(safGitRunAt(workspace, listOf("rev-parse", "--abbrev-ref"), AndroidTermuxGit.Kind.READ, 15_000, true))
        val branch = r.optString("stdout", "").trim()
        require(branch != "HEAD" && TermuxGitPolicy.isSafeRefName(branch)) { "Switch to a named branch before using this remote operation." }
        return branch
    }

    private fun safGitRequireClean(workspace: AndroidTermuxGit.Workspace) {
        val r = safGitRequireOk(safGitRunAt(workspace, listOf("status", "--porcelain=v1", "--untracked-files=all"), AndroidTermuxGit.Kind.READ, 20_000, true))
        require(r.optString("stdout", "").isBlank()) {
            "Pull is blocked while the SAF workspace has staged, modified or untracked files. Commit or safely back up those changes first."
        }
    }

    private fun safGitRequireNoConfiguredFilters(workspace: AndroidTermuxGit.Workspace) {
        val args = listOf("config", "--name-only", "--get-regexp", "^filter\\..*\\.(clean|smudge|process)$")
        val r = safGitRunAt(workspace, args, AndroidTermuxGit.Kind.READ, 15_000, true)
        if (r.optBoolean("ok", false)) {
            require(r.optString("stdout", "").isBlank()) {
                "Pull is blocked because this repository or Termux has configured Git clean/smudge/process filters. They can execute external programs during checkout; remove or review them in Termux before retrying."
            }
        } else {
            require(r.optInt("exitCode", -999) == 1 && r.optString("stdout", "").isBlank()) {
                r.optString("error", "Could not verify Git filter configuration safely.")
            }
        }
    }

    private fun safGitRequireOk(result: JSONObject): JSONObject {
        if (!result.optBoolean("ok", false)) {
            val message = result.optString("error", "").ifBlank {
                result.optString("stderr", "").ifBlank { "Termux Git command failed" }
            }
            throw IllegalStateException(message.take(4000))
        }
        return result
    }

    private fun safGitApproval(action: String, detail: String) {
        if (!requestLocalApproval(action, detail.take(1200))) throw SecurityException("$action was denied")
    }

    private fun safGitPath(raw: String): String {
        val value = raw.replace('\\', '/').trim()
        require(TermuxGitPolicy.isSafePathspec(value, allowRoot = false)) { "Git path must stay inside the workspace" }
        return value
    }

    private fun safGitPaths(body: JSONObject, allowAll: Boolean = true): List<String> {
        val arr = body.optJSONArray("paths")
        val raw = if (arr != null) (0 until arr.length()).map { arr.optString(it) } else listOf(body.optString("path", ""))
        require(raw.isNotEmpty() && raw.size <= 200) { "Select between 1 and 200 paths" }
        val out = mutableListOf<String>()
        for (item in raw) {
            val value = item.replace('\\', '/').trim()
            if (value == ".") {
                require(allowAll) { "Select specific paths for this Git operation" }
                continue
            }
            require(TermuxGitPolicy.isSafePathspec(value, allowRoot = false)) { "Git path must stay inside the workspace" }
            if (value !in out) out.add(value)
        }
        return out
    }

    private fun safGitFile(workspacePath: String, relative: String): File {
        val base = File(workspacePath).canonicalFile
        val target = File(base, relative).canonicalFile
        require(target.path == base.path || target.path.startsWith(base.path + File.separator)) { "Git path escapes workspace" }
        return target
    }

    private fun safGitMaskRemoteUrl(raw: String): String {
        val withoutUserInfo = raw.replace(Regex("(?i)(https?://)[^/@\\s]+@"), "$1***@")
        return withoutUserInfo.substringBefore('?').substringBefore('#').take(1000)
    }

    private fun safGitRepoJson(workspacePath: String): JSONObject =
        AndroidTermuxGit.repoState(workspacePath)

    private fun safGitStatus(): JSONObject {
        val workspace = safGitWorkspace()
        val repo = safGitRepoJson(workspace.posixPath)
        if (repo.optString("ambiguousAncestor").isNotBlank() ||
            (repo.optString("error").isNotBlank() && repo.optString("gitEntry") in setOf("unsupported", "file", "directory"))) {
            throw IllegalStateException(repo.optString("error"))
        }
        if (!repo.optBoolean("isRepo", false)) {
            return JSONObject().put("isRepo", false).put("runtime", "termux_git")
                .put("workspacePath", workspace.posixPath).put("repo", repo)
        }
        val r = safGitRequireOk(safGitRun(listOf("status", "--porcelain=v1", "--branch"), AndroidTermuxGit.Kind.READ))
        val files = JSONArray()
        var branch = ""
        var upstream = ""
        var ahead = 0
        var behind = 0
        var truncated = false
        for (line in r.optString("stdout").lineSequence()) {
            if (line.startsWith("## ")) {
                var header = line.removePrefix("## ").trim()
                if (header.startsWith("No commits yet on ")) {
                    branch = header.removePrefix("No commits yet on ").trim()
                } else if (header.startsWith("HEAD (no branch)")) {
                    branch = ""
                } else {
                    val aheadMatch = Regex("\\[ahead (\\d+)(?:, behind (\\d+))?]").find(header)
                    val behindMatch = Regex("\\[behind (\\d+)]").find(header)
                    ahead = aheadMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                    behind = aheadMatch?.groupValues?.getOrNull(2)?.toIntOrNull()
                        ?: behindMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                    header = header.substringBefore(" [")
                    branch = header.substringBefore("...")
                    upstream = if (header.contains("...")) header.substringAfter("...") else ""
                }
                continue
            }
            if (line.length < 3) continue
            if (files.length() >= 800) { truncated = true; continue }
            val index = line[0].toString()
            val work = line[1].toString()
            var path = line.substring(3)
            val untracked = index == "?" && work == "?"
            var originalPath = ""
            if (path.contains(" -> ")) {
                originalPath = path.substringBefore(" -> ")
                path = path.substringAfter(" -> ")
            }
            files.put(JSONObject().put("path", path)
                .put("index", if (index == " " || index == "?") "" else index)
                .put("work", if (work == " " || work == "?") (if (untracked) "U" else "") else work)
                .put("untracked", untracked)
                .also { if (originalPath.isNotBlank()) it.put("originalPath", originalPath) })
        }
        return JSONObject().put("isRepo", true).put("branch", branch).put("upstream", upstream)
            .put("isLinkedWorktree", repo.optBoolean("isLinkedWorktree", false))
            .put("ahead", ahead).put("behind", behind).put("trackingCountsCapped", false)
            .put("files", files).put("filesTruncated", truncated)
            .put("runtime", "termux_git").put("workspacePath", workspace.posixPath).put("repo", repo)
    }

    private fun safGitDiff(body: JSONObject): JSONObject {
        val workspace = safGitWorkspace()
        val repo = safGitRepoJson(workspace.posixPath)
        if (!repo.optBoolean("isRepo", false)) throw IllegalStateException("This folder is not a Git repository. Initialize it explicitly first.")
        val maxPatchBytes = body.optInt("max", 300000).coerceIn(1000, 300000)
        val rawPath = if (body.optBoolean("all")) "" else body.optString("path", "").trim()
        val path = if (rawPath.isBlank() || rawPath == ".") "" else safGitPath(rawPath)
        val args = mutableListOf("diff", "--no-color", "--no-ext-diff")
        if (body.optBoolean("staged")) args.add("--cached")
        if (path.isNotBlank()) { args.add("--"); args.add(path) }
        val r = safGitRequireOk(safGitRun(args, AndroidTermuxGit.Kind.READ))
        var patch = r.optString("stdout")
        var truncated = patch.length >= 200_000
        if (!body.optBoolean("staged") && body.optBoolean("untracked") && path.isNotBlank()) {
            val target = safGitFile(workspace.posixPath, path)
            if (target.isFile && target.length() <= 1_000_000L) {
                val lines = target.readLines(Charsets.UTF_8).take(12000)
                patch = "--- /dev/null\n+++ b/$path\n@@ -0,0 +1,${lines.size} @@\n" +
                    lines.joinToString("\n") { "+$it" } + if (lines.isEmpty()) "" else "\n"
            }
        }
        if (patch.length > maxPatchBytes) { patch = patch.take(maxPatchBytes); truncated = true }
        return JSONObject().put("patch", patch).put("truncated", truncated).put("maxBytes", maxPatchBytes)
            .put("runtime", "termux_git").put("workspacePath", workspace.posixPath)
    }

    private fun safGitStage(body: JSONObject): JSONObject {
        val paths = safGitPaths(body)
        val args = if (paths.isEmpty() || body.optBoolean("all")) listOf("add", "-A") else listOf("add", "--") + paths
        safGitApproval("Stage Git changes", if (paths.isEmpty()) "All changes in the selected SAF folder" else paths.joinToString(", "))
        val r = safGitRequireOk(safGitRun(args, AndroidTermuxGit.Kind.WRITE))
        return JSONObject().put("ok", true).put("staged", JSONArray(paths)).put("stdout", r.optString("stdout"))
            .put("runtime", "termux_git")
    }

    private fun safGitUnstage(body: JSONObject): JSONObject {
        val paths = safGitPaths(body)
        val args = if (paths.isEmpty()) listOf("reset") else listOf("reset", "--") + paths
        safGitApproval("Unstage Git changes", if (paths.isEmpty()) "All staged changes" else paths.joinToString(", "))
        safGitRequireOk(safGitRun(args, AndroidTermuxGit.Kind.WRITE))
        return JSONObject().put("ok", true).put("runtime", "termux_git")
    }

    private fun safGitDiscard(body: JSONObject): JSONObject {
        val path = safGitPath(body.optString("path", ""))
        require(!body.optBoolean("untracked")) {
            "Deleting untracked files is not enabled through the SAF Git bridge. Delete the file explicitly from Explorer after backing it up."
        }
        safGitApproval("Discard Git changes", path)
        safGitRequireOk(safGitRun(
            listOf("restore", "--source=HEAD", "--staged", "--worktree", "--", path),
            AndroidTermuxGit.Kind.WRITE
        ))
        return JSONObject().put("ok", true).put("runtime", "termux_git")
    }

    private fun safGitCommit(body: JSONObject): JSONObject {
        val message = body.optString("message", "").trim()
        require(message.isNotEmpty() && message.length <= 500) { "Write a commit message (maximum 500 characters)" }
        val name = prefs.getString("git_user_name", "CodeSpace Android")!!.trim().ifEmpty { "CodeSpace Android" }.take(100)
        val email = prefs.getString("git_user_email", "codespace@localhost")!!.trim().ifEmpty { "codespace@localhost" }
        require(email.length <= 254 && email.contains('@') && email.none { it.isISOControl() }) { "Set a valid Git author email in Android settings" }
        require(name.none { it.isISOControl() }) { "Set a valid Git author name in Android settings" }
        safGitApproval("Create Git commit", message)
        if (body.optBoolean("all")) {
            safGitRequireOk(safGitRun(listOf("add", "-A"), AndroidTermuxGit.Kind.WRITE))
        }
        val r = safGitRequireOk(safGitRun(listOf("commit", "-m", message), AndroidTermuxGit.Kind.WRITE, 45_000, name to email))
        val out = r.optString("stdout").trim()
        val hash = Regex("\\[[^\\]]+\\s+([0-9a-f]{7,40})]").find(out)?.groupValues?.getOrNull(1).orEmpty()
        return JSONObject().put("ok", true).put("out", out.take(2000)).put("hash", hash)
            .put("runtime", "termux_git")
    }

    private fun safGitLog(body: JSONObject): JSONObject {
        val n = body.optInt("n", 15).coerceIn(1, 50)
        safGitWorkspace()
        val r = safGitRequireOk(safGitRun(
            listOf("log", "--max-count=$n", "--format=%h%x1f%s%x1f%an%x1f%ct"),
            AndroidTermuxGit.Kind.READ
        ))
        val rows = JSONArray()
        for (line in r.optString("stdout").lineSequence()) {
            if (line.isBlank()) continue
            val parts = line.split('\u001f')
            if (parts.size < 4) continue
            val epoch = parts[3].toLongOrNull() ?: 0L
            rows.put(JSONObject().put("hash", parts[0]).put("subject", parts[1]).put("author", parts[2])
                .put("when", android.text.format.DateUtils.getRelativeTimeSpanString(epoch * 1000L).toString()))
        }
        return JSONObject().put("commits", rows).put("runtime", "termux_git")
    }

    private fun safGitBranches(): JSONObject {
        val r = safGitRequireOk(safGitRun(
            listOf("branch", "--list", "--format=%(refname:short)"),
            AndroidTermuxGit.Kind.READ
        ))
        val branches = JSONArray()
        r.optString("stdout").lineSequence().map { it.trim() }.filter { it.isNotBlank() }.forEach { branches.put(it) }
        return JSONObject().put("branches", branches).put("runtime", "termux_git")
    }

    private fun safGitInit(): JSONObject {
        val workspace = safGitWorkspace()
        val repo = safGitRepoJson(workspace.posixPath)
        if (repo.optBoolean("isRepo", false)) throw IllegalStateException("This folder is already a Git repository. Existing repositories are never overwritten.")
        if (repo.optString("error").isNotBlank()) throw IllegalStateException(repo.optString("error"))
        safGitApproval("Initialize Git repository", workspace.posixPath)
        safGitRequireOk(safGitRun(listOf("init"), AndroidTermuxGit.Kind.WRITE))
        return JSONObject().put("ok", true).put("runtime", "termux_git").put("workspacePath", workspace.posixPath)
    }

    private fun safGitCheckout(body: JSONObject): JSONObject {
        val branch = body.optString("branch", "").trim()
        require(TermuxGitPolicy.isSafeRefName(branch)) { "Invalid branch name" }
        val create = body.optBoolean("create")
        safGitApproval(if (create) "Create Git branch" else "Switch Git branch", branch)
        val args = if (create) listOf("checkout", "-b", branch) else listOf("checkout", branch)
        safGitRequireOk(safGitRun(args, AndroidTermuxGit.Kind.WRITE))
        return JSONObject().put("ok", true).put("branch", branch).put("runtime", "termux_git")
    }

    private fun safGitSwitch(body: JSONObject): JSONObject {
        val branch = body.optString("branch", "").trim()
        require(TermuxGitPolicy.isSafeRefName(branch)) { "Invalid branch name" }
        val create = body.optBoolean("create")
        safGitApproval(if (create) "Create Git branch" else "Switch Git branch", branch)
        val args = if (create) listOf("switch", "-c", branch) else listOf("switch", branch)
        safGitRequireOk(safGitRun(args, AndroidTermuxGit.Kind.WRITE))
        return JSONObject().put("ok", true).put("branch", branch).put("runtime", "termux_git")
    }

    private fun safGitBranchCreate(body: JSONObject): JSONObject {
        val branch = body.optString("branch", body.optString("name", "")).trim()
        require(TermuxGitPolicy.isSafeRefName(branch)) { "Invalid branch name" }
        safGitApproval("Create Git branch", branch)
        safGitRequireOk(safGitRun(listOf("branch", branch), AndroidTermuxGit.Kind.WRITE))
        return JSONObject().put("ok", true).put("branch", branch).put("runtime", "termux_git")
    }

    private fun safGitBranchDelete(body: JSONObject): JSONObject {
        val branch = body.optString("branch", body.optString("name", "")).trim()
        require(TermuxGitPolicy.isSafeRefName(branch)) { "Invalid branch name" }
        safGitApproval("Delete merged Git branch", branch)
        safGitRequireOk(safGitRun(listOf("branch", "-d", branch), AndroidTermuxGit.Kind.WRITE))
        return JSONObject().put("ok", true).put("deleted", branch).put("runtime", "termux_git")
    }

    private fun safGitRestore(body: JSONObject): JSONObject {
        val paths = safGitPaths(body, allowAll = false)
        require(paths.isNotEmpty()) { "Select at least one path to restore" }
        val staged = body.optBoolean("staged")
        safGitApproval(if (staged) "Restore staged Git paths" else "Restore working-tree Git paths", paths.joinToString(", "))
        val args = if (staged) listOf("restore", "--staged", "--") + paths else listOf("restore", "--worktree", "--") + paths
        safGitRequireOk(safGitRun(args, AndroidTermuxGit.Kind.WRITE))
        return JSONObject().put("ok", true).put("runtime", "termux_git")
    }

    private fun safGitMerge(body: JSONObject): JSONObject {
        val ref = body.optString("ref", body.optString("branch", "")).trim()
        require(TermuxGitPolicy.isSafeRefName(ref)) { "Select a valid branch or tag to merge" }
        safGitApproval("Merge Git branch", ref)
        val args = mutableListOf("merge", "--no-edit")
        if (body.optBoolean("ff_only")) args.add("--ff-only")
        args.add(ref)
        safGitRequireOk(safGitRun(args, AndroidTermuxGit.Kind.WRITE, 60_000))
        return JSONObject().put("ok", true).put("merged", ref).put("runtime", "termux_git")
    }

    private fun safGitReset(body: JSONObject): JSONObject {
        val mode = body.optString("mode", "mixed").lowercase()
        require(mode == "soft" || mode == "mixed") {
            "Hard resets and destructive resets are blocked by the SAF Git bridge. Use soft or mixed reset, or restore specific paths."
        }
        val ref = body.optString("ref", "HEAD").trim().ifBlank { "HEAD" }
        require(TermuxGitPolicy.isSafeCommitish(ref)) { "Invalid Git revision" }
        safGitApproval("Reset Git index ($mode)", ref)
        safGitRequireOk(safGitRun(listOf("reset", "--$mode", ref), AndroidTermuxGit.Kind.WRITE))
        return JSONObject().put("ok", true).put("runtime", "termux_git").put("mode", mode).put("ref", ref)
    }

    private fun safGitShow(body: JSONObject): JSONObject {
        val ref = body.optString("ref", "HEAD").trim().ifBlank { "HEAD" }
        require(TermuxGitPolicy.isSafeCommitish(ref)) { "Invalid Git revision" }
        val args = mutableListOf("show", "--no-color", "--format=%h%x1f%s%x1f%an%x1f%ct")
        if (body.optBoolean("stat")) args.add("--stat")
        args.add(ref)
        val r = safGitRequireOk(safGitRun(args, AndroidTermuxGit.Kind.READ, 45_000))
        return JSONObject().put("output", r.optString("stdout").take(200_000)).put("ref", ref)
            .put("runtime", "termux_git").put("truncated", r.optString("stdout").length >= 200_000)
    }

    private fun safGitRevParse(body: JSONObject): JSONObject {
        val key = body.optString("key", "HEAD")
        val args = when (key) {
            "--is-inside-work-tree", "--show-toplevel", "--git-dir", "--abbrev-ref" -> listOf("rev-parse", key)
            "HEAD" -> listOf("rev-parse", "HEAD")
            else -> {
                require(TermuxGitPolicy.isSafeCommitish(key)) { "Invalid Git revision" }
                listOf("rev-parse", key)
            }
        }
        val r = safGitRequireOk(safGitRun(args, AndroidTermuxGit.Kind.READ))
        return JSONObject().put("value", r.optString("stdout").trim()).put("runtime", "termux_git")
    }

    private fun safGitRemotes(): JSONObject {
        val r = safGitRequireOk(safGitRun(listOf("remote", "-v"), AndroidTermuxGit.Kind.READ))
        val fetch = LinkedHashMap<String, MutableList<String>>()
        val push = LinkedHashMap<String, MutableList<String>>()
        for (line in r.optString("stdout").lineSequence()) {
            if (line.isBlank()) continue
            val parts = line.split('\t')
            if (parts.size < 2) continue
            val name = parts[0].trim()
            val url = safGitMaskRemoteUrl(parts[1].substringBefore(" (").trim())
            val target = if (parts[1].contains("(push)")) push else fetch
            val urls = target.getOrPut(name) { mutableListOf() }
            if (url.isNotBlank() && url !in urls && urls.size < 10) urls.add(url)
        }
        val rows = JSONArray()
        (fetch.keys + push.keys).distinct().forEach { name ->
            val fetchUrls = fetch[name].orEmpty()
            val pushUrls = push[name].orEmpty()
            rows.put(JSONObject().put("name", name)
                .put("url", fetchUrls.firstOrNull().orEmpty())
                .put("pushUrl", pushUrls.firstOrNull() ?: fetchUrls.firstOrNull().orEmpty())
                .put("fetchUrls", fetchUrls.size).put("pushUrls", pushUrls.size))
        }
        return JSONObject().put("remotes", rows).put("runtime", "termux_git")
    }

    private fun safGitRemoteAdd(body: JSONObject): JSONObject {
        val name = body.optString("name", "origin").trim()
        val url = body.optString("url", "").trim()
        require(TermuxGitPolicy.isSafeRemoteName(name)) { "Invalid Git remote name" }
        require(TermuxGitPolicy.isSafeRemoteUrl(url)) {
            "Use a clean HTTPS URL, ssh://user@host/path/repository.git, or user@host:path/repository.git. Do not put passwords or tokens in the URL."
        }
        safGitApproval("Add Git remote", "$name → ${safGitMaskRemoteUrl(url)}")
        safGitRequireOk(safGitRun(listOf("remote", "add", name, url), AndroidTermuxGit.Kind.WRITE))
        return JSONObject().put("ok", true).put("remote", name).put("url", safGitMaskRemoteUrl(url))
            .put("runtime", "termux_git")
    }

    private fun safGitRemoteRemove(body: JSONObject): JSONObject {
        val name = body.optString("name", "").trim()
        require(TermuxGitPolicy.isSafeRemoteName(name)) { "Invalid Git remote name" }
        safGitApproval("Remove Git remote", name)
        safGitRequireOk(safGitRun(listOf("remote", "remove", name), AndroidTermuxGit.Kind.WRITE))
        return JSONObject().put("ok", true).put("removed", name).put("runtime", "termux_git")
    }

    /** SAF fetch uses the approved HTTPS or SSH transport and writes remote-tracking refs only. */
    private fun safGitFetch(body: JSONObject): JSONObject {
        val remote = body.optString("remote", "origin").trim().ifBlank { "origin" }
        require(TermuxGitPolicy.isSafeRemoteName(remote)) { "Invalid Git remote name" }
        val initialWorkspace = safGitWorkspace()
        val approvedUrls = safGitRemoteUrls(initialWorkspace, remote)
        safGitApproval("Fetch SAF Git remote", "$remote\n${approvedUrls.joinToString("\n")}\nOnly remote-tracking branch refs will be updated; tags and submodules are disabled")
        return AndroidTermuxGit.withSelectedWorkspaceWriteLock(this, prefs) { workspace ->
            require(workspace.identity == initialWorkspace.identity && workspace.posixPath == initialWorkspace.posixPath) {
                "The selected SAF folder changed while approval was pending. Review the folder and retry the fetch."
            }
            val currentUrls = safGitRemoteUrls(workspace, remote)
            require(currentUrls == approvedUrls) { "The Git remote changed while approval was pending. Review the remote and retry." }
            safGitVerifyRemoteTransport(currentUrls)
            val args = listOf("fetch", "--no-tags", "--no-recurse-submodules", remote, "+refs/heads/*:refs/remotes/$remote/*")
            val result = safGitRequireOk(safGitRunAt(workspace, args, AndroidTermuxGit.Kind.WRITE, 120_000, true, currentUrls))
            JSONObject().put("ok", true).put("remote", remote).put("updated", result.optString("stdout", "").take(2000))
                .put("out", "Fetched remote $remote using ${TermuxGitPolicy.remoteTransportKind(currentUrls)?.uppercase()}").put("runtime", "termux_git")
        }
    }

    /** SAF pull is fetch plus a clean-tree fast-forward only merge under one write lock. */
    private fun safGitPull(body: JSONObject): JSONObject {
        val remote = body.optString("remote", "origin").trim().ifBlank { "origin" }
        require(TermuxGitPolicy.isSafeRemoteName(remote)) { "Invalid Git remote name" }
        val initialWorkspace = safGitWorkspace()
        val initialBranch = safGitCurrentBranch(initialWorkspace)
        val remoteBranch = body.optString("remoteBranch", initialBranch).trim().ifBlank { initialBranch }
        require(TermuxGitPolicy.isSafeRefName(remoteBranch)) { "Invalid remote branch name" }
        val initialHead = safGitRequireOk(safGitRunAt(initialWorkspace, listOf("rev-parse", "HEAD"), AndroidTermuxGit.Kind.READ, 15_000, true))
            .optString("stdout", "").trim()
        require(initialHead.matches(Regex("^[0-9a-fA-F]{40,64}$"))) { "Create the first Git commit before pulling into this repository." }
        safGitRequireClean(initialWorkspace)
        safGitRequireNoConfiguredFilters(initialWorkspace)
        val approvedUrls = safGitRemoteUrls(initialWorkspace, remote)
        safGitApproval("Pull SAF Git changes (fast-forward only)", "$remote/$remoteBranch → $initialBranch\n${approvedUrls.joinToString("\n")}\nRequires a clean tree. No merge commit, hooks, filters, tags or submodules will run.")
        return AndroidTermuxGit.withSelectedWorkspaceWriteLock(this, prefs) { workspace ->
            require(workspace.identity == initialWorkspace.identity && workspace.posixPath == initialWorkspace.posixPath) {
                "The selected SAF folder changed while approval was pending. Review the folder and retry the pull."
            }
            val currentUrls = safGitRemoteUrls(workspace, remote)
            require(currentUrls == approvedUrls) { "The Git remote changed while approval was pending. Review the remote and retry." }
            safGitVerifyRemoteTransport(currentUrls)
            val branch = safGitCurrentBranch(workspace)
            require(branch == initialBranch) { "The current branch changed while approval was pending. Retry the pull." }
            val currentHead = safGitRequireOk(safGitRunAt(workspace, listOf("rev-parse", "HEAD"), AndroidTermuxGit.Kind.READ, 15_000, true))
                .optString("stdout", "").trim()
            require(currentHead == initialHead) { "The current commit changed while approval was pending. Retry the pull." }
            safGitRequireClean(workspace)
            safGitRequireNoConfiguredFilters(workspace)
            val fetchArgs = listOf("fetch", "--no-tags", "--no-recurse-submodules", remote,
                "+refs/heads/$remoteBranch:refs/remotes/$remote/$remoteBranch")
            safGitRequireOk(safGitRunAt(workspace, fetchArgs, AndroidTermuxGit.Kind.WRITE, 120_000, true, currentUrls))
            // Recheck immediately before the worktree-changing merge in case another process
            // modified the selected folder outside CodeSpace while fetch was in progress.
            require(safGitCurrentBranch(workspace) == initialBranch) { "The current branch changed during fetch; the fetched remote ref is retained, but the pull was not merged." }
            safGitRequireClean(workspace)
            val mergeRef = "refs/remotes/$remote/$remoteBranch"
            val merge = safGitRequireOk(safGitRunAt(workspace, listOf("merge", "--ff-only", "--no-edit", mergeRef), AndroidTermuxGit.Kind.WRITE, 120_000, true))
            val upstream = safGitRunAt(workspace,
                listOf("branch", "--set-upstream-to=$remote/$remoteBranch", initialBranch),
                AndroidTermuxGit.Kind.WRITE, 15_000, true)
            JSONObject().put("ok", true).put("remote", remote).put("branch", initialBranch).put("remoteBranch", remoteBranch)
                .put("upstreamConfigured", upstream.optBoolean("ok", false))
                .put("out", merge.optString("stdout", "").trim().ifBlank { "Fast-forward pull completed." }.take(2000))
                .put("runtime", "termux_git")
        }
    }

    /** SAF push sends only the selected committed branch; force and tag pushes are blocked. */
    private fun safGitPush(body: JSONObject): JSONObject {
        val remote = body.optString("remote", "origin").trim().ifBlank { "origin" }
        require(TermuxGitPolicy.isSafeRemoteName(remote)) { "Invalid Git remote name" }
        val initialWorkspace = safGitWorkspace()
        val branch = safGitCurrentBranch(initialWorkspace)
        val remoteBranch = body.optString("remoteBranch", branch).trim().ifBlank { branch }
        require(TermuxGitPolicy.isSafeRefName(remoteBranch)) { "Invalid remote branch name" }
        val head = safGitRequireOk(safGitRunAt(initialWorkspace, listOf("rev-parse", "HEAD"), AndroidTermuxGit.Kind.READ, 15_000, true))
            .optString("stdout", "").trim()
        require(head.matches(Regex("^[0-9a-fA-F]{40,64}$"))) { "Create the first Git commit before pushing this repository." }
        val approvedUrls = safGitRemoteUrls(initialWorkspace, remote, push = true)
        safGitApproval("Push SAF Git commit(s) to remote", "$branch → $remote/$remoteBranch\n${approvedUrls.joinToString("\n")}\nOnly committed branch history is sent. Uncommitted files are not included. Force push and tag push are disabled.")
        return AndroidTermuxGit.withSelectedWorkspaceWriteLock(this, prefs) { workspace ->
            require(workspace.identity == initialWorkspace.identity && workspace.posixPath == initialWorkspace.posixPath) {
                "The selected SAF folder changed while approval was pending. Review the folder and retry the push."
            }
            val currentUrls = safGitRemoteUrls(workspace, remote, push = true)
            require(currentUrls == approvedUrls) { "The Git push URL changed while approval was pending. Review the remote and retry." }
            safGitVerifyRemoteTransport(currentUrls)
            require(safGitCurrentBranch(workspace) == branch) { "The current branch changed while approval was pending. Retry the push." }
            val currentHead = safGitRequireOk(safGitRunAt(workspace, listOf("rev-parse", "HEAD"), AndroidTermuxGit.Kind.READ, 15_000, true))
                .optString("stdout", "").trim()
            require(currentHead == head) { "The current commit changed while approval was pending. Review the commit and retry the push." }
            val args = listOf("push", "--porcelain", "--no-follow-tags", remote, "refs/heads/$branch:refs/heads/$remoteBranch")
            val result = safGitRequireOk(safGitRunAt(workspace, args, AndroidTermuxGit.Kind.WRITE, 120_000, true, currentUrls))
            val upstream = safGitRunAt(workspace,
                listOf("branch", "--set-upstream-to=$remote/$remoteBranch", branch),
                AndroidTermuxGit.Kind.WRITE, 15_000, true)
            JSONObject().put("ok", true).put("remote", remote).put("branch", branch).put("remoteBranch", remoteBranch)
                .put("upstreamConfigured", upstream.optBoolean("ok", false))
                .put("out", "Pushed $branch to $remote/$remoteBranch\n" + result.optString("stdout", "").trim().take(1800))
                .put("runtime", "termux_git")
        }
    }

    private fun safGitCancel(body: JSONObject): JSONObject {
        val id = body.optString("operationId", "").trim()
        return if (id.isBlank()) AndroidTermuxGit.cancelAll() else AndroidTermuxGit.cancel(id)
    }

    private fun localGitOperation(body: JSONObject): JSONObject {
        val op = body.optString("operation", "").trim()
        return when (op) {
            "status" -> localGitStatus()
            "diff" -> localGitDiff(body)
            "log" -> localGitLog(body)
            "branches" -> localGitBranches()
            "show" -> localGitShow(body)
            "remotes" -> localGitRemotes()
            "rev_parse" -> localGitRevParse(body)
            "init" -> localGitInit()
            "add" -> localGitStage(body)
            "restore" -> if (hasSafWorkspace()) safGitRestore(body) else localGitDiscard(body)
            "commit" -> localGitCommit(body)
            "switch" -> localGitSwitch(body)
            "checkout" -> localGitCheckout(body)
            "branch_create" -> localGitBranchCreate(body)
            "branch_delete" -> localGitBranchDelete(body)
            "merge" -> localGitMerge(body)
            "reset" -> localGitReset(body)
            "cancel" -> safGitCancel(body)
            else -> throw IllegalArgumentException("Unsupported Git operation: $op")
        }
    }

    private fun localGitShow(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitShow(body)
        throw UnsupportedOperationException("Git show is available in the SAF Termux Git bridge. Use the Local workspace commands for the app-private JGit repository.")
    }

    private fun localGitRevParse(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitRevParse(body)
        localGitOpen().use { git ->
            val key = body.optString("key", "HEAD")
            val value = when (key) {
                "--is-inside-work-tree" -> "true"
                "--show-toplevel" -> git.repository.workTree.canonicalPath
                "--git-dir" -> git.repository.directory.canonicalPath
                "--abbrev-ref" -> git.repository.branch ?: "HEAD"
                "HEAD" -> git.repository.resolve(Constants.HEAD)?.name ?: ""
                else -> {
                    require(TermuxGitPolicy.isSafeCommitish(key)) { "Invalid Git revision" }
                    git.repository.resolve(key)?.name ?: ""
                }
            }
            return JSONObject().put("value", value)
        }
    }

    private fun localGitSwitch(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitSwitch(body)
        return localGitCheckout(body)
    }

    private fun localGitBranchCreate(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitBranchCreate(body)
        val branch = body.optString("branch", body.optString("name", "")).trim()
        require(TermuxGitPolicy.isSafeRefName(branch)) { "Invalid branch name" }
        if (!requestLocalApproval("Create Git branch", branch)) throw SecurityException("Create Git branch was denied")
        localGitOpen().use { git -> git.branchCreate().setName(branch).call() }
        return JSONObject().put("ok", true).put("branch", branch)
    }

    private fun localGitBranchDelete(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitBranchDelete(body)
        val branch = body.optString("branch", body.optString("name", "")).trim()
        require(TermuxGitPolicy.isSafeRefName(branch)) { "Invalid branch name" }
        if (!requestLocalApproval("Delete merged Git branch", branch)) throw SecurityException("Delete Git branch was denied")
        localGitOpen().use { git -> git.branchDelete().setBranchNames(branch).call() }
        return JSONObject().put("ok", true).put("deleted", branch)
    }

    private fun localGitMerge(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitMerge(body)
        throw UnsupportedOperationException("Git merge is available in the SAF Termux Git bridge. Use the Local workspace commands for the app-private JGit repository.")
    }

    private fun localGitReset(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitReset(body)
        throw UnsupportedOperationException("Git reset is available in the SAF Termux Git bridge. Use the Local workspace commands for the app-private JGit repository.")
    }

    private fun localGitRestore(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitRestore(body)
        return localGitDiscard(body)
    }

    private fun localGitAdd(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitStage(body)
        return localGitStage(body)
    }

    private fun localGitStatus(): JSONObject {
        if (hasSafWorkspace()) return safGitStatus()
        val rootDir = localGitRequireWorkspace()
        val gitDir = File(rootDir, ".git")
        if (!gitDir.exists()) return JSONObject().put("isRepo", false)
        localGitOpen().use { git ->
            val st = git.status().call()
            val branch = try { git.repository.branch ?: "" } catch (_: Exception) { "" }
            val remote = try { git.repository.config.getString("branch", branch, "remote") ?: "" } catch (_: Exception) { "" }
            val mergeRef = try { git.repository.config.getString("branch", branch, "merge") ?: "" } catch (_: Exception) { "" }
            val trackingRef = if (remote == ".") mergeRef else if (remote.isNotBlank() && mergeRef.startsWith("refs/heads/")) "refs/remotes/$remote/${mergeRef.removePrefix("refs/heads/")}" else ""
            val upstream = if (trackingRef.isNotBlank()) trackingRef.removePrefix("refs/remotes/") else ""
            val (ahead, behind) = try {
                val head = git.repository.resolve(Constants.HEAD)
                val base = if (trackingRef.isNotBlank()) git.repository.resolve(trackingRef) else null
                // Status is polled frequently by the Source Control UI. Never walk an
                // unbounded history here: cap each side and expose that the count is bounded.
                if (head != null && base != null) Pair(
                    git.log().addRange(base, head).setMaxCount(10000).call().count(),
                    git.log().addRange(head, base).setMaxCount(10000).call().count()
                ) else Pair(0, 0)
            } catch (_: Exception) { Pair(0, 0) }
            val files = org.json.JSONArray()
            fun add(paths: Set<String>, index: String, work: String, untracked: Boolean = false) {
                paths.sorted().take(800 - files.length()).forEach { path -> files.put(JSONObject().put("path", path).put("index", index).put("work", work).put("untracked", untracked)) }
            }
            add(st.added, "A", "")
            add(st.changed, "M", "")
            add(st.removed, "D", "")
            add(st.missing, "", "D")
            add(st.modified, "", "M")
            add(st.conflicting, "U", "U")
            add(st.untracked, "", "U", true)
            return JSONObject().put("isRepo", true).put("branch", branch).put("upstream", upstream)
                .put("ahead", ahead).put("behind", behind).put("trackingCountsCapped", ahead >= 10000 || behind >= 10000)
                .put("files", files).put("filesTruncated", st.added.size + st.changed.size + st.removed.size + st.missing.size + st.modified.size + st.conflicting.size + st.untracked.size > files.length())
        }
    }

    private fun localGitDiff(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitDiff(body)
        localGitOpen().use { git ->
            val maxPatchBytes = body.optInt("max", 300000).coerceIn(1000, 300000)
            val out = ByteArrayOutputStream(minOf(maxPatchBytes, 64 * 1024))
            var patchTruncated = false
            val boundedOut = object : java.io.OutputStream() {
                override fun write(value: Int) {
                    if (out.size() < maxPatchBytes) out.write(value) else patchTruncated = true
                }
                override fun write(bytes: ByteArray, offset: Int, length: Int) {
                    val remaining = (maxPatchBytes - out.size()).coerceAtLeast(0)
                    val accepted = minOf(length, remaining)
                    if (accepted > 0) out.write(bytes, offset, accepted)
                    if (accepted < length) patchTruncated = true
                }
            }
            val path = if (body.optBoolean("all")) "" else localGitPath(body.optString("path", ""))
            DiffFormatter(boundedOut).use { fmt ->
                fmt.setRepository(git.repository)
                fmt.setDetectRenames(true)
                val cmd = git.diff().setShowNameAndStatusOnly(false)
                if (body.optBoolean("staged")) cmd.setCached(true)
                if (path.isNotEmpty()) cmd.setPathFilter(PathFilter.create(path))
                fmt.format(cmd.call())
            }
            var patch = out.toString(Charsets.UTF_8.name())
            if (!body.optBoolean("staged") && body.optBoolean("untracked") && path.isNotEmpty()) {
                val f = File(localGitRequireWorkspace(), path).canonicalFile
                require(f.path.startsWith(localGitRequireWorkspace().canonicalPath + File.separator)) { "Git path escapes workspace" }
                if (f.isFile && f.length() <= 1_000_000L) {
                    val lines = f.readLines(Charsets.UTF_8).take(12000)
                    patch = "--- /dev/null\n+++ b/$path\n@@ -0,0 +1,${lines.size} @@\n" + lines.joinToString("\n") { "+$it" } + if (lines.isEmpty()) "" else "\n"
                }
            }
            if (patch.length > maxPatchBytes) { patch = patch.take(maxPatchBytes); patchTruncated = true }
            return JSONObject().put("patch", patch).put("truncated", patchTruncated).put("maxBytes", maxPatchBytes)
        }
    }

    private fun localGitPaths(body: JSONObject): List<String> {
        val arr = body.optJSONArray("paths")
        val raw = if (arr != null) (0 until arr.length()).map { arr.optString(it) } else listOf(body.optString("path", ""))
        require(raw.isNotEmpty() && raw.size <= 200) { "Select between 1 and 200 paths" }
        return raw.map { localGitPath(it) }.distinct()
    }

    private fun localGitStage(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitStage(body)
        val paths = localGitPaths(body)
        if (!requestLocalApproval("Stage Git changes", paths.joinToString(", ").take(700))) throw SecurityException("Git staging was denied")
        localGitOpen().use { git -> paths.forEach { git.add().addFilepattern(it).call() } }
        return JSONObject().put("ok", true).put("staged", org.json.JSONArray(paths))
    }

    private fun localGitUnstage(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitUnstage(body)
        val paths = localGitPaths(body)
        if (!requestLocalApproval("Unstage Git changes", paths.joinToString(", ").take(700))) throw SecurityException("Git unstage was denied")
        localGitOpen().use { git -> paths.forEach { git.reset().addPath(it).call() } }
        return JSONObject().put("ok", true)
    }

    private fun localGitDiscard(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitDiscard(body)
        val path = localGitPath(body.optString("path", ""))
        if (!requestLocalApproval("Discard Git changes", path)) throw SecurityException("Git discard was denied")
        val target = File(localGitRequireWorkspace(), path).canonicalFile
        require(target.path.startsWith(localGitRequireWorkspace().canonicalPath + File.separator)) { "Git path escapes workspace" }
        localGitOpen().use { git ->
            if (body.optBoolean("untracked")) {
                if (target.isDirectory) target.deleteRecursively() else if (target.exists()) target.delete()
            } else {
                val repoPath = git.repository.workTree.canonicalFile.toPath().relativize(target.toPath()).toString().replace('\\', '/')
                git.checkout().addPath(repoPath).call()
                git.reset().addPath(repoPath).call()
            }
        }
        return JSONObject().put("ok", true)
    }

    private fun localGitCommit(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitCommit(body)
        val message = body.optString("message", "").trim()
        require(message.isNotEmpty() && message.length <= 500) { "Write a commit message (maximum 500 characters)" }
        if (!requestLocalApproval("Create Git commit", message)) throw SecurityException("Git commit was denied")
        val name = prefs.getString("git_user_name", "CodeSpace Android")!!.trim().ifEmpty { "CodeSpace Android" }
        val email = prefs.getString("git_user_email", "codespace@localhost")!!.trim().ifEmpty { "codespace@localhost" }
        require(email.length <= 254 && email.contains('@')) { "Set a valid Git author email in Android settings" }
        localGitOpen().use { git ->
            if (body.optBoolean("all")) git.add().addFilepattern(".").setUpdate(false).call()
            val commit = git.commit().setMessage(message).setAuthor(PersonIdent(name.take(100), email)).call()
            return JSONObject().put("ok", true).put("out", "[${commit.name.take(7)}] ${commit.shortMessage}").put("hash", commit.name)
        }
    }

    private fun localGitLog(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitLog(body)
        val rows = org.json.JSONArray()
        try {
            localGitOpen().use { git ->
                git.log().setMaxCount(body.optInt("n", 15).coerceIn(1, 50)).call().forEach { c ->
                    rows.put(JSONObject().put("hash", c.name.take(7)).put("subject", c.shortMessage)
                        .put("author", c.authorIdent?.name ?: "Unknown").put("when", android.text.format.DateUtils.getRelativeTimeSpanString(c.commitTime * 1000L).toString()))
                }
            }
        } catch (e: IllegalStateException) { if (!e.message.orEmpty().contains("not a Git repository")) throw e }
        return JSONObject().put("commits", rows)
    }

    private fun localGitBranches(): JSONObject {
        if (hasSafWorkspace()) return safGitBranches()
        val branches = org.json.JSONArray()
        localGitOpen().use { git ->
            git.branchList().setListMode(org.eclipse.jgit.api.ListBranchCommand.ListMode.ALL).call()
                .filter { it.name.startsWith("refs/heads/") }.forEach { branches.put(it.name.removePrefix("refs/heads/")) }
        }
        return JSONObject().put("branches", branches)
    }

    private fun localGitInit(): JSONObject {
        if (hasSafWorkspace()) return safGitInit()
        val rootDir = localGitRequireWorkspace()
        if (!requestLocalApproval("Initialize Git repository", rootDir.name)) throw SecurityException("Git initialization was denied")
        Git.init().setDirectory(rootDir).call().use { }
        return JSONObject().put("ok", true)
    }

    private fun localGitCheckout(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitCheckout(body)
        val branch = body.optString("branch", "").trim()
        require(branch.matches(Regex("^[A-Za-z0-9_./-]{1,100}$")) && !branch.startsWith("-") && !branch.contains("..")) { "Invalid branch name" }
        if (!requestLocalApproval(if (body.optBoolean("create")) "Create Git branch" else "Switch Git branch", branch)) throw SecurityException("Git checkout was denied")
        localGitOpen().use { git ->
            val cmd = git.checkout().setName(branch)
            if (body.optBoolean("create")) cmd.setCreateBranch(true)
            cmd.call()
        }
        return JSONObject().put("ok", true).put("branch", branch)
    }


    private fun localGitRemoteName(raw: String): String {
        val name = raw.trim()
        require(TermuxGitPolicy.isSafeRemoteName(name)) { "Invalid Git remote name" }
        return name
    }

    private fun localGitBranchName(git: Git, raw: String = ""): String {
        val branch = raw.trim().ifBlank { git.repository.branch ?: "" }
        require(branch.isNotBlank() && branch != "HEAD" && branch.matches(Regex("^[A-Za-z0-9_./-]{1,120}$")) &&
            !branch.startsWith("-") && !branch.startsWith("/") && !branch.endsWith("/") &&
            !branch.contains("..") && !branch.contains("//") && !branch.endsWith(".lock")) { "A valid checked-out branch is required; detached HEAD is not supported" }
        return branch
    }

    private fun localGitSafeRemoteUrl(raw: String): String {
        return try {
            val uri = java.net.URI(raw)
            if (uri.host != null) java.net.URI(uri.scheme, null, uri.host, uri.port, uri.path, null, null).toASCIIString().take(1000)
            else raw.replace(Regex("(?i)(https?://)[^/@]+@"), "$1•••@").take(1000)
        } catch (_: Exception) {
            raw.replace(Regex("(?i)(https?://)[^/@]+@"), "$1•••@").take(1000)
        }
    }

    private fun localGitRequireHttpsRemote(git: Git, nameRaw: String): String {
        val name = localGitRemoteName(nameRaw)
        val remote = git.remoteList().call().firstOrNull { it.name == name }
            ?: throw IllegalArgumentException("Git remote '$name' was not found")
        val fetchUris = remote.getURIs()
        require(fetchUris.isNotEmpty()) { "Git remote '$name' has no fetch URL" }
        fetchUris.forEach { fetchUri ->
            val fetch = try { java.net.URI(fetchUri.toString()) } catch (_: Exception) { throw IllegalArgumentException("Remote '$name' has an invalid fetch URL") }
            require(fetch.scheme.equals("https", true) && !fetch.host.isNullOrBlank() && fetch.rawUserInfo == null && fetch.query == null && fetch.fragment == null) {
                "Android Local Git supports HTTPS remotes without embedded credentials. Remove and re-add this remote using clean HTTPS URLs."
            }
        }
        remote.getPushURIs().forEach { pushUri ->
            val push = try { java.net.URI(pushUri.toString()) } catch (_: Exception) { throw IllegalArgumentException("Remote '$name' has an invalid push URL") }
            require(push.scheme.equals("https", true) && !push.host.isNullOrBlank() && push.rawUserInfo == null && push.query == null && push.fragment == null) {
                "Android Local Git only pushes to clean HTTPS URLs. Remove the remote's unsupported push URL before continuing."
            }
        }
        return name
    }

    private fun localGitCredentials(body: JSONObject): UsernamePasswordCredentialsProvider? {
        val secret = body.optString("token", "")
        require(secret.length <= 4096 && secret.none { it == '\n' || it == '\r' || it == '\u0000' }) { "Git credential is too long or contains invalid characters" }
        if (secret.isBlank()) return null
        val username = body.optString("username", "").trim().ifBlank { "x-access-token" }
        require(username.length in 1..256 && username.none { it.isISOControl() }) { "Invalid Git HTTPS username" }
        return UsernamePasswordCredentialsProvider(username, secret.toCharArray())
    }

    private fun localGitSetUpstream(git: Git, branch: String, remote: String, remoteBranch: String) {
        val config = git.repository.config
        config.setString("branch", branch, "remote", remote)
        config.setString("branch", branch, "merge", "refs/heads/$remoteBranch")
        config.save()
    }

    private fun localGitRemotes(): JSONObject {
        if (hasSafWorkspace()) return safGitRemotes()
        val rows = org.json.JSONArray()
        localGitOpen().use { git ->
            git.remoteList().call().forEach { remote ->
                val urls = remote.getURIs()
                val pushUrls = remote.getPushURIs()
                rows.put(JSONObject().put("name", remote.name)
                    .put("url", urls.firstOrNull()?.toString()?.let { localGitSafeRemoteUrl(it) } ?: "")
                    .put("pushUrl", pushUrls.firstOrNull()?.toString()?.let { localGitSafeRemoteUrl(it) } ?: "")
                    .put("fetchUrls", urls.size).put("pushUrls", pushUrls.size))
            }
        }
        return JSONObject().put("remotes", rows)
    }

    private fun localGitRemoteAdd(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitRemoteAdd(body)
        val name = localGitRemoteName(body.optString("name", "origin"))
        val rawUrl = body.optString("url", "").trim()
        require(rawUrl.length in 12..2048) { "Enter an HTTPS Git remote URL" }
        val parsed = try { java.net.URI(rawUrl) } catch (_: Exception) { throw IllegalArgumentException("The Git remote URL is invalid") }
        require(parsed.scheme.equals("https", true) && !parsed.host.isNullOrBlank() && parsed.rawUserInfo == null && parsed.query == null && parsed.fragment == null && !parsed.path.isNullOrBlank()) {
            "Use a clean HTTPS URL, for example https://github.com/owner/repository.git. Do not put a token in the URL."
        }
        if (!requestLocalApproval("Add HTTPS Git remote", "$name → ${localGitSafeRemoteUrl(rawUrl)}")) throw SecurityException("Adding the Git remote was denied")
        localGitOpen().use { git ->
            require(git.remoteList().call().none { it.name == name }) { "A Git remote named '$name' already exists" }
            git.remoteAdd().setName(name).setUri(URIish(rawUrl)).call()
        }
        return JSONObject().put("ok", true).put("remote", name).put("url", localGitSafeRemoteUrl(rawUrl))
    }

    private fun localGitRemoteRemove(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitRemoteRemove(body)
        val name = localGitRemoteName(body.optString("name", ""))
        if (!requestLocalApproval("Remove Git remote", name)) throw SecurityException("Removing the Git remote was denied")
        localGitOpen().use { git ->
            require(git.repository.config.getString("remote", name, "url") != null) { "Git remote '$name' was not found" }
            val config = git.repository.config
            config.getSubsections("branch").toList().forEach { branch ->
                if (config.getString("branch", branch, "remote") == name) {
                    config.unset("branch", branch, "remote")
                    config.unset("branch", branch, "merge")
                }
            }
            config.save()
            git.remoteRemove().apply { setName(name) }.call()
        }
        return JSONObject().put("ok", true).put("removed", name)
    }

    private fun localGitResolveRemote(git: Git, body: JSONObject, branch: String): String {
        val configured = git.repository.config.getString("branch", branch, "remote") ?: ""
        val requested = body.optString("remote", "").trim()
        val name = localGitRemoteName(requested.ifBlank { configured.ifBlank { "origin" } })
        return localGitRequireHttpsRemote(git, name)
    }

    private fun localGitResolveRemoteBranch(git: Git, body: JSONObject, branch: String): String {
        val configured = git.repository.config.getString("branch", branch, "merge")
            ?.removePrefix("refs/heads/").orEmpty()
        val name = body.optString("remoteBranch", "").trim().ifBlank { configured.ifBlank { branch } }
        require(name.matches(Regex("^[A-Za-z0-9_./-]{1,120}$")) && !name.startsWith("-") && !name.startsWith("/") &&
            !name.endsWith("/") && !name.contains("..") && !name.contains("//") && !name.endsWith(".lock")) { "Invalid remote branch name" }
        return name
    }

    private fun localGitFetch(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitFetch(body)
        localGitOpen().use { git ->
            val branch = localGitBranchName(git)
            val remote = localGitResolveRemote(git, body, branch)
            if (!requestLocalApproval("Fetch Git remote", "Remote: $remote\nBranch: ${body.optString("remoteBranch", branch)}\nOnly remote-tracking refs will be updated")) throw SecurityException("Git fetch was denied")
            val credentials = localGitCredentials(body)
            try {
                val result = git.fetch().setRemote(remote).setTimeout(45).also { if (credentials != null) it.setCredentialsProvider(credentials) }.call()
                val updates = org.json.JSONArray()
                result.getTrackingRefUpdates().take(100).forEach { update ->
                    updates.put(JSONObject().put("remoteRef", update.getRemoteName()).put("result", update.getResult()?.name ?: "UNKNOWN"))
                }
                return JSONObject().put("ok", true).put("remote", remote).put("updated", result.getTrackingRefUpdates().size)
                    .put("updates", updates).put("out", result.getMessages().trim().take(2000))
            } finally { credentials?.clear() }
        }
    }

    private fun localGitPull(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitPull(body)
        localGitOpen().use { git ->
            val branch = localGitBranchName(git)
            require(git.status().call().isClean) { "Pull is blocked while the workspace has staged, modified or untracked files. Commit or safely back up those changes first." }
            val remote = localGitResolveRemote(git, body, branch)
            val remoteBranch = localGitResolveRemoteBranch(git, body, branch)
            if (!requestLocalApproval("Pull Git changes (fast-forward only)", "${remote}/${remoteBranch} → ${branch}\nThe Local working tree is clean")) throw SecurityException("Git pull was denied")
            val credentials = localGitCredentials(body)
            try {
                val command = git.pull().setRemote(remote).setRemoteBranchName(remoteBranch)
                    .setRebase(false).setFastForward(org.eclipse.jgit.api.MergeCommand.FastForwardMode.FF_ONLY).setTimeout(45)
                if (credentials != null) command.setCredentialsProvider(credentials)
                val result = command.call()
                val mergeStatus = result.getMergeResult()?.getMergeStatus()?.name ?: "FETCHED"
                require(result.isSuccessful) { "Git pull did not complete cleanly (status: $mergeStatus). No automatic merge commit or force operation was attempted." }
                localGitSetUpstream(git, branch, remote, remoteBranch)
                return JSONObject().put("ok", true).put("remote", remote).put("branch", branch).put("remoteBranch", remoteBranch)
                    .put("mergeStatus", mergeStatus).put("out", if (mergeStatus == "ALREADY_UP_TO_DATE") "Already up to date" else "Fast-forwarded to ${remote}/${remoteBranch}")
            } finally { credentials?.clear() }
        }
    }

    private fun localGitPush(body: JSONObject): JSONObject {
        if (hasSafWorkspace()) return safGitPush(body)
        localGitOpen().use { git ->
            val branch = localGitBranchName(git)
            require(git.repository.resolve(Constants.HEAD) != null) { "Create the first commit before pushing this repository" }
            val remote = localGitResolveRemote(git, body, branch)
            val remoteBranch = localGitResolveRemoteBranch(git, body, branch)
            if (!requestLocalApproval("Push Git commit(s) to remote", "${branch} → ${remote}/${remoteBranch}\nOnly committed objects are sent. Uncommitted files are not included.")) throw SecurityException("Git push was denied")
            val credentials = localGitCredentials(body)
            try {
                val refSpec = RefSpec("refs/heads/$branch:refs/heads/$remoteBranch")
                val results = git.push().setRemote(remote).setRefSpecs(refSpec).setForce(false).setTimeout(45)
                    .also { if (credentials != null) it.setCredentialsProvider(credentials) }.call()
                val updates = org.json.JSONArray()
                var updateCount = 0
                var allAccepted = true
                results.forEach { result ->
                    result.getRemoteUpdates().forEach { update ->
                        updateCount++
                        val state = update.getStatus().name
                        if (state != "OK" && state != "UP_TO_DATE") allAccepted = false
                        updates.put(JSONObject().put("ref", update.getRemoteName()).put("status", state)
                            .put("message", update.getMessage().orEmpty().take(500)))
                    }
                }
                require(updateCount > 0 && allAccepted) { "The remote rejected the push or did not confirm the ref update. Review the returned Git status before retrying." }
                localGitSetUpstream(git, branch, remote, remoteBranch)
                return JSONObject().put("ok", true).put("remote", remote).put("branch", branch).put("remoteBranch", remoteBranch)
                    .put("updates", updates).put("out", "Pushed $branch to $remote/$remoteBranch")
            } finally { credentials?.clear() }
        }
    }


    private val localHistoryDir: File by lazy { File(filesDir, "file-history").apply { mkdirs() } }
    private fun localHistoryFile(path: String): File {
        val identity = (if (hasSafWorkspace()) prefs.getString("workspace_tree_uri", "") else localRoot.canonicalPath) + "|" + path
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        val key = digest.joinToString("") { "%02x".format(it) }
        return File(localHistoryDir, "$key.json")
    }
    private fun localHistoryData(path: String): JSONObject {
        val file = localHistoryFile(path)
        return if (file.isFile && file.length() <= 6L * 1024L * 1024L) try { JSONObject(file.readText(Charsets.UTF_8)) } catch (_: Exception) { JSONObject() } else JSONObject()
    }
    private fun localHistorySave(path: String, data: JSONObject) {
        val target = localHistoryFile(path); val tmp = File(localHistoryDir, target.name + ".tmp")
        tmp.writeText(data.toString(), Charsets.UTF_8); if (target.exists()) target.delete(); require(tmp.renameTo(target)) { "Could not persist file history" }
    }
    private fun localHistoryPush(path: String, existed: Boolean, content: String?) {
        if (content != null && content.toByteArray(Charsets.UTF_8).size > 400_000) return
        if (existed && content == null) return
        val data = localHistoryData(path); val undo = data.optJSONArray("undo") ?: org.json.JSONArray(); val row = JSONObject().put("t", System.currentTimeMillis()).put("exists", existed).put("size", content?.toByteArray(Charsets.UTF_8)?.size ?: 0)
        if (content != null) row.put("content", Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
        undo.put(row); while (undo.length() > 10) undo.remove(0)
        data.put("undo", undo).put("redo", org.json.JSONArray()); localHistorySave(path, data)
    }
    private fun localHistoryContent(path: String): Pair<Boolean, String?> {
        return if (hasSafWorkspace()) {
            val doc = try { safDocument(path) } catch (_: Exception) { null }
            if (doc == null || !doc.exists()) false to null else {
                require(doc.isFile && doc.length() <= 400_000L) { "File history supports text files up to 400 KB" }
                true to (contentResolver.openInputStream(doc.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: "")
            }
        } else {
            val f = safeFile(path)
            if (!f.exists()) false to null else { require(f.isFile && f.length() <= 400_000L) { "File history supports text files up to 400 KB" }; true to f.readText(Charsets.UTF_8) }
        }
    }
    private fun localHistoryWrite(path: String, existed: Boolean, content: String?) {
        if (hasSafWorkspace()) {
            val doc = try { safDocument(path) } catch (_: Exception) { null }
            if (!existed) { if (doc != null && doc.exists()) require(doc.delete()) { "Could not remove file during history restore" }; return }
            val (parent, name) = safParentAndName(path)
            val target = doc ?: parent.createFile("text/plain", name) ?: throw IllegalStateException("Could not recreate file")
            contentResolver.openOutputStream(target.uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use { it.write(content ?: "") } ?: throw IllegalStateException("Could not restore file")
        } else {
            val f = safeFile(path)
            if (!existed) { if (f.exists()) require(f.delete()) { "Could not remove file during history restore" }; return }
            f.parentFile?.mkdirs(); f.writeText(content ?: "", Charsets.UTF_8)
        }
    }
    private fun localFsHistory(path: String): JSONObject {
        require(path.isNotBlank()) { "Missing file path" }
        if (hasSafWorkspace()) safRelative(path) else safeFile(path)
        val data = localHistoryData(path)
        fun metadata(name: String): org.json.JSONArray {
            val out = org.json.JSONArray(); val src = data.optJSONArray(name) ?: org.json.JSONArray()
            for (i in 0 until src.length()) { val x = src.optJSONObject(i) ?: continue; out.put(JSONObject().put("t", x.optLong("t")).put("size", x.optInt("size"))) }
            return out
        }
        return JSONObject().put("path", path).put("undo", metadata("undo")).put("redo", metadata("redo"))
    }
    private fun localFsUndoRedo(path: String, mode: String): JSONObject {
        require(path.isNotBlank() && mode in setOf("undo", "redo")) { "Invalid file history request" }
        if (hasSafWorkspace()) safRelative(path) else safeFile(path)
        if (!requestLocalApproval(if (mode == "undo") "Undo file change" else "Redo file change", path)) throw SecurityException("File history action was denied")
        val data = localHistoryData(path); val fromName = if (mode == "undo") "undo" else "redo"; val toName = if (mode == "undo") "redo" else "undo"
        val from = data.optJSONArray(fromName) ?: org.json.JSONArray(); val to = data.optJSONArray(toName) ?: org.json.JSONArray()
        require(from.length() > 0) { "No $mode history for this file" }
        val current = localHistoryContent(path); val version = from.optJSONObject(from.length() - 1) ?: throw IllegalStateException("Invalid history record")
        val restoreExists = version.optBoolean("exists", true)
        val restored = if (version.has("content")) String(Base64.decode(version.optString("content"), Base64.DEFAULT), Charsets.UTF_8) else null
        val currentText = current.second
        val currentRow = JSONObject().put("t", System.currentTimeMillis()).put("exists", current.first).put("size", currentText?.toByteArray(Charsets.UTF_8)?.size ?: 0)
        if (currentText != null) currentRow.put("content", Base64.encodeToString(currentText.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
        from.remove(from.length() - 1); to.put(currentRow); while (to.length() > 10) to.remove(0)
        localHistoryWrite(path, restoreExists, restored)
        data.put(fromName, from).put(toName, to); localHistorySave(path, data)
        return JSONObject().put("ok", true).put("path", path).put("restoredBytes", restored?.toByteArray(Charsets.UTF_8)?.size ?: 0).put("remaining", from.length())
    }

    private val localSessionsDir: File by lazy { File(filesDir, "sessions").apply { mkdirs() } }

    private fun localSessionId(raw: String): String {
        require(raw.matches(Regex("^[A-Za-z0-9_-]{4,64}$"))) { "Invalid session id" }
        return raw
    }

    private fun localSessionSave(body: JSONObject): JSONObject {
        val id = localSessionId(body.optString("id", ""))
        val session = body.optJSONObject("session") ?: throw IllegalArgumentException("Missing session data")
        val encoded = session.toString()
        require(encoded.toByteArray(Charsets.UTF_8).size <= 8 * 1024 * 1024) { "Session exceeds 8 MB" }
        val target = File(localSessionsDir, "$id.json")
        val temp = File(localSessionsDir, "$id.json.tmp")
        temp.writeText(encoded, Charsets.UTF_8)
        if (target.exists()) target.delete()
        require(temp.renameTo(target)) { "Could not persist session" }
        return JSONObject().put("saved", true)
    }

    private fun localSessionList(): JSONObject {
        val rows = org.json.JSONArray()
        localSessionsDir.listFiles()?.filter { it.isFile && it.name.matches(Regex("^[A-Za-z0-9_-]{4,64}\\.json$")) }
            ?.mapNotNull { f -> try { f to JSONObject(f.readText(Charsets.UTF_8)) } catch (_: Exception) { null } }
            ?.sortedByDescending { it.second.optLong("updated", 0L) }
            ?.take(300)?.forEach { (file, session) ->
                rows.put(JSONObject().put("id", file.name.removeSuffix(".json"))
                    .put("title", session.optString("title", "Untitled"))
                    .put("updated", session.optLong("updated", 0L))
                    .put("count", session.optJSONArray("messages")?.length() ?: 0))
            }
        return JSONObject().put("sessions", rows)
    }

    private fun localSessionGet(rawId: String): JSONObject {
        val file = File(localSessionsDir, localSessionId(rawId) + ".json")
        require(file.isFile && file.length() <= 8L * 1024L * 1024L) { "Session not found or too large" }
        return JSONObject().put("session", JSONObject(file.readText(Charsets.UTF_8)))
    }

    private fun localSessionDelete(rawId: String): JSONObject {
        val file = File(localSessionsDir, localSessionId(rawId) + ".json")
        if (file.exists()) require(file.delete()) { "Could not delete session" }
        return JSONObject().put("deleted", true)
    }

    private fun localProjectMemoryFile(): File = File(localRoot, ".agent/project-memory.json").canonicalFile.also {
        require(it.path.startsWith(localRoot.canonicalPath + File.separator)) { "Project memory path escapes workspace" }
    }

    private fun localProjectMemoryGet(): JSONObject {
        val file = localProjectMemoryFile()
        val data = if (file.isFile && file.length() <= 256 * 1024L) JSONObject(file.readText(Charsets.UTF_8)) else JSONObject()
        val source = data.optJSONArray("entries") ?: org.json.JSONArray()
        val entries = org.json.JSONArray()
        for (i in 0 until minOf(source.length(), 80)) {
            val x = source.optJSONObject(i) ?: continue
            entries.put(JSONObject().put("id", x.optString("id", ""))
                .put("text", x.optString("text", "").take(2000))
                .put("category", x.optString("category", "note").take(40))
                .put("updatedAt", x.optLong("updatedAt", 0L)))
        }
        return JSONObject().put("ok", true).put("file", ".agent/project-memory.json")
            .put("updatedAt", data.opt("updatedAt")).put("entries", entries)
    }

    private fun localProjectMemorySet(body: JSONObject): JSONObject {
        val incoming = body.optJSONArray("entries") ?: org.json.JSONArray()
        require(incoming.length() <= 80) { "Project memory is limited to 80 entries" }
        val entries = org.json.JSONArray()
        for (i in 0 until incoming.length()) {
            val x = incoming.optJSONObject(i) ?: continue
            val note = x.optString("text", "").trim().take(2000)
            if (note.isNotEmpty()) entries.put(JSONObject().put("id", x.optString("id", java.util.UUID.randomUUID().toString()))
                .put("text", note).put("category", x.optString("category", "note").take(40)).put("updatedAt", System.currentTimeMillis()))
        }
        val target = localProjectMemoryFile()
        if (!requestLocalApproval("Save project memory", "${entries.length()} notes in .agent/project-memory.json"))
            throw SecurityException("Project memory save was denied")
        target.parentFile?.mkdirs()
        val data = JSONObject().put("version", 1).put("updatedAt", System.currentTimeMillis()).put("entries", entries)
        require(data.toString().toByteArray(Charsets.UTF_8).size <= 256 * 1024) { "Project memory exceeds 256 KB" }
        target.writeText(data.toString(), Charsets.UTF_8)
        return JSONObject().put("ok", true).put("count", entries.length()).put("updatedAt", data.getLong("updatedAt"))
    }

    private fun localFsSearch(path: String, query: String): JSONObject {
        val q = query.trim().lowercase()
        require(q.isNotEmpty() && q.length <= 200) { "Search query must contain 1–200 characters" }
        val base = safeFile(path)
        require(base.isDirectory) { "Folder not found" }
        val matches = org.json.JSONArray()
        var scanned = 0
        var stopped = false
        fun walk(dir: File, relative: String) {
            val children = dir.listFiles()?.sortedBy { it.name.lowercase() } ?: return
            for (child in children) {
                if (child.name in setOf(".git", "node_modules", ".gradle", ".agent")) continue
                if (child.isSymbolicLinkCompat()) continue
                if (child.isDirectory) walk(child, if (relative.isEmpty()) child.name else "$relative/${child.name}")
                else if (child.isFile && child.length() <= 1_000_000L && !child.name.lowercase().matches(Regex(".*\\.(png|jpe?g|gif|webp|pdf|zip|7z|exe|dll|so|apk|mp[34]|gguf|bin)$"))) {
                    if (++scanned > 400) { stopped = true; return }
                    val lines = try { child.readLines(Charsets.UTF_8) } catch (_: Exception) { emptyList() }
                    lines.forEachIndexed { index, line -> if (matches.length() < 60 && line.lowercase().contains(q)) {
                        val name = if (relative.isEmpty()) child.name else "$relative/${child.name}"
                        matches.put("$name:${index + 1}: ${line.trim().take(200)}")
                    } }
                }
                if (matches.length() >= 60 || stopped) return
            }
        }
        walk(base, "")
        if (stopped || matches.length() >= 60) matches.put("…(search limit reached)")
        return JSONObject().put("matches", matches)
    }

    private fun localWorkspaceDirs(path: String): JSONObject {
        val dir = safeFile(path).canonicalFile
        require(dir.isDirectory) { "Folder not found: $path" }
        val dirs = org.json.JSONArray()
        dir.listFiles()?.filter { it.isDirectory && !it.isSymbolicLinkCompat() }?.sortedBy { it.name.lowercase() }?.take(500)?.forEach { dirs.put(it.name) }
        val parent = if (dir == localRoot.canonicalFile) JSONObject.NULL else (dir.parentFile?.path ?: JSONObject.NULL)
        val places = org.json.JSONArray().put(JSONObject().put("name", "Local workspace").put("path", localRoot.canonicalPath))
        return JSONObject().put("path", dir.path).put("sep", File.separator).put("parent", parent)
            .put("dirs", dirs).put("truncated", (dir.listFiles()?.count { it.isDirectory } ?: 0) > 500)
            .put("places", places).put("recent", org.json.JSONArray().put(localRoot.canonicalPath)).put("current", localRoot.canonicalPath)
    }

    private fun openCodeAuthRead(): JSONObject {
        return try {
            if (openCodeAuthFile.isFile) JSONObject(openCodeAuthFile.readText(Charsets.UTF_8)) else JSONObject()
        } catch (_: Exception) { JSONObject() }
    }

    private fun openCodeAuthKeys(auth: JSONObject = openCodeAuthRead()): JSONObject =
        auth.optJSONObject("keys") ?: JSONObject()

    private fun openCodeAuthView(): JSONObject {
        val auth = openCodeAuthRead()
        val keys = openCodeAuthKeys(auth)
        val rows = JSONArray()
        openCodeProviderLabels.forEach { (id, label) ->
            val saved = keys.optString(id, "").isNotBlank()
            rows.put(JSONObject().put("id", id).put("label", label).put("saved", saved)
                .put("hint", if (saved) "…" + keys.optString(id).takeLast(4) else ""))
        }
        keys.keys().asSequence().filter { it !in openCodeProviderLabels }.forEach { id ->
            val key = keys.optString(id, "")
            if (key.isNotBlank()) rows.put(JSONObject().put("id", id).put("label", id).put("saved", true).put("hint", "…" + key.takeLast(4)))
        }
        return JSONObject().put("providers", rows).put("model", auth.optString("model", ""))
    }

    /* v47.2: OpenCode model ids are case-sensitive. Prefer the exact id from the last discovery
       (so "Opencode/big-pickle" becomes "opencode/big-pickle" while "…/-Free" keeps its case);
       otherwise at least lowercase the provider prefix before the first slash. */
    private fun normalizeOpenCodeModelId(raw: String): String {
        val m = raw.trim()
        if (m.isEmpty()) return m
        val ids = openCodeModelsCache?.second?.optJSONArray("models")
        if (ids != null) {
            for (i in 0 until ids.length()) {
                val id = ids.optString(i, "")
                if (id.equals(m, ignoreCase = true)) return id
            }
        }
        val slash = m.indexOf('/')
        return if (slash > 0) m.substring(0, slash).lowercase() + m.substring(slash) else m
    }

    private fun openCodeAuthSet(body: JSONObject): JSONObject {
        val auth = openCodeAuthRead()
        if (body.has("model")) {
            val model = body.optString("model", "").trim()
            require(model.isEmpty() || model.matches(Regex("^[A-Za-z0-9._\\-/:+]{1,120}$"))) {
                "The model name has characters OpenCode does not accept. Use provider/model, for example opencode/big-pickle."
            }
            // v47.1: a bare name is accepted by the character check but rejected by the CLI with
            // "Invalid model reference: <name> (unknown)". Require the provider prefix up front.
            require(model.isEmpty() || model.contains('/')) {
                "OpenCode needs a provider prefix. Use provider/model, for example opencode/big-pickle."
            }
            auth.put("model", normalizeOpenCodeModelId(model))
        }
        if (body.has("provider")) {
            val id = body.optString("provider", "").trim().lowercase()
            require(id.matches(Regex("^[a-z0-9][a-z0-9_-]{0,40}$"))) {
                "Provider ids use lowercase letters, digits, - and _ (for example opencode or anthropic)."
            }
            val keys = openCodeAuthKeys(auth)
            if (body.optBoolean("clear", false)) keys.remove(id)
            else {
                val raw = body.opt("key")
                require(raw == null || raw == JSONObject.NULL || raw is String) { "The API key must be text." }
                if (raw is String && raw.trim().isNotEmpty()) {
                    val key = raw.trim()
                    require(key.length in 8..500 && key.none { it.isWhitespace() || it == '\u0000' }) {
                        "That does not look like an API key (no spaces, 8 to 500 characters)."
                    }
                    keys.put(id, key)
                }
            }
            auth.put("keys", keys)
        }
        openCodeModelsCache = null // v46: keys/model changed → the discovered model list may differ
        openCodeAuthFile.parentFile?.mkdirs()
        val text = auth.toString(2)
        val temp = File(openCodeAuthFile.parentFile, "auth.json.new")
        temp.writeText(text, Charsets.UTF_8)
        if (!temp.renameTo(openCodeAuthFile)) { openCodeAuthFile.writeText(text, Charsets.UTF_8); temp.delete() }
        // Keep the saved keys owner-only (0600); best effort on FUSE-backed storage.
        runCatching {
            openCodeAuthFile.setReadable(false, false)
            openCodeAuthFile.setWritable(false, false)
            openCodeAuthFile.setReadable(true, true)
            openCodeAuthFile.setWritable(true, true)
        }
        return openCodeAuthView()
    }

    // ---- Multiple OpenCode API keys (profiles) -------------------------------------------
    // Stored in auth.json under "key_profiles": [{id, provider, key, label}] with "active_key_id".
    // One can be active at a time; the active key is written into the CLI config on each run so
    // exhausting one key's quota is handled by selecting the next one — no provider switching.

    private fun openCodeKeyProfiles(auth: JSONObject): org.json.JSONArray =
        auth.optJSONArray("key_profiles") ?: org.json.JSONArray()

    private fun saveOpenCodeAuth(auth: JSONObject) {
        openCodeModelsCache = null // v46: keys/model changed → the discovered model list may differ
        openCodeAuthFile.parentFile?.mkdirs()
        val text = auth.toString(2)
        val temp = File(openCodeAuthFile.parentFile, "auth.json.new")
        temp.writeText(text, Charsets.UTF_8)
        if (!temp.renameTo(openCodeAuthFile)) { openCodeAuthFile.writeText(text, Charsets.UTF_8); temp.delete() }
        runCatching {
            openCodeAuthFile.setReadable(false, false); openCodeAuthFile.setWritable(false, false)
            openCodeAuthFile.setReadable(true, true); openCodeAuthFile.setWritable(true, true)
        }
    }

    private fun openCodeKeysList(): JSONObject {
        val auth = openCodeAuthRead()
        val arr = openCodeKeyProfiles(auth)
        val active = auth.optString("active_key_id", "")
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            val key = p.optString("key", "")
            out.put(JSONObject()
                .put("id", p.optString("id", ""))
                .put("provider", p.optString("provider", ""))
                .put("label", p.optString("label", ""))
                .put("hint", if (key.length >= 4) "…" + key.takeLast(4) else "")
                .put("active", p.optString("id", "") == active))
        }
        return JSONObject().put("ok", true).put("keys", out).put("activeId", active)
    }

    private fun openCodeKeysAdd(body: JSONObject): JSONObject {
        val provider = body.optString("provider", "").trim().lowercase()
        require(provider.matches(Regex("^[a-z0-9][a-z0-9_-]{0,40}$"))) { "Invalid provider id" }
        val key = body.optString("key", "").trim()
        require(key.length in 8..500 && key.none { it.isWhitespace() || it == '\u0000' }) { "Invalid API key (no spaces, 8-500 chars)" }
        var label = body.optString("label", "").trim().take(80)
        if (label.isBlank()) label = "$provider …" + key.takeLast(4)
        val auth = openCodeAuthRead()
        val arr = openCodeKeyProfiles(auth)
        val id = "key_" + java.util.UUID.randomUUID().toString().replace("-", "").take(12)
        arr.put(JSONObject().put("id", id).put("provider", provider).put("key", key).put("label", label))
        auth.put("key_profiles", arr)
        if (!auth.has("active_key_id") || auth.optString("active_key_id", "").isBlank()) auth.put("active_key_id", id)
        saveOpenCodeAuth(auth)
        return openCodeKeysList().put("added", id)
    }

    private fun openCodeKeysSelect(body: JSONObject): JSONObject {
        val id = body.optString("id", "").trim()
        val auth = openCodeAuthRead()
        val arr = openCodeKeyProfiles(auth)
        var found = false
        for (i in 0 until arr.length()) if (arr.optJSONObject(i)?.optString("id", "") == id) { found = true; break }
        require(found) { "Unknown key id" }
        auth.put("active_key_id", id)
        saveOpenCodeAuth(auth)
        // Mirror into the legacy keys map so the active provider key is used by the CLI config.
        val active = (0 until arr.length()).map { arr.optJSONObject(it) }.first { it?.optString("id", "") == id }
        val keys = openCodeAuthKeys(auth)
        keys.put(active!!.optString("provider", ""), active.optString("key", ""))
        auth.put("keys", keys)
        saveOpenCodeAuth(auth)
        return openCodeKeysList().put("selected", id)
    }

    private fun openCodeKeysRemove(body: JSONObject): JSONObject {
        val id = body.optString("id", "").trim()
        val auth = openCodeAuthRead()
        val arr = openCodeKeyProfiles(auth)
        val kept = org.json.JSONArray()
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            if (p.optString("id", "") != id) kept.put(p)
        }
        auth.put("key_profiles", kept)
        if (auth.optString("active_key_id", "") == id) {
            auth.put("active_key_id", if (kept.length() > 0) kept.optJSONObject(0)?.optString("id", "") ?: "" else "")
        }
        saveOpenCodeAuth(auth)
        return openCodeKeysList().put("removed", id)
    }

    /** Select the next saved key (round-robin). Used for automatic fallback when a key is
     *  rate-limited / exhausted. Returns rotated=false when no alternative exists. */
    private fun openCodeKeysRotate(body: JSONObject): JSONObject {
        val auth = openCodeAuthRead()
        val arr = openCodeKeyProfiles(auth)
        if (arr.length() <= 1) return openCodeKeysList().put("rotated", false)
        val current = auth.optString("active_key_id", "")
        var currentIdx = -1
        for (i in 0 until arr.length()) if (arr.optJSONObject(i)?.optString("id", "") == current) { currentIdx = i; break }
        val nextIdx = ((currentIdx + 1) % arr.length() + arr.length()) % arr.length()
        val next = arr.optJSONObject(nextIdx) ?: return openCodeKeysList().put("rotated", false)
        if (next.optString("id", "") == current) return openCodeKeysList().put("rotated", false)
        val select = JSONObject().put("id", next.optString("id", ""))
        return openCodeKeysSelect(select).put("rotated", true).put("label", next.optString("label", ""))
    }

    private fun openCodeSavedKeys(): JSONArray {
        val saved = JSONArray()
        val keys = openCodeAuthKeys(openCodeAuthRead())
        keys.keys().forEach { id -> if (keys.optString(id).isNotBlank()) saved.put(id) }
        return saved
    }

    private fun openCodeStatus(): JSONObject {
        return AndroidOpenCodeRuntime.status(this, activeWorkspacePath(), openCodeSavedKeys())
    }

    /**
     * v46: DYNAMIC OpenCode model discovery. The list is produced by the real installed CLI
     * (`opencode models`), parsed as one `provider/model` id per line, and grouped Free/Paid by
     * model id (the `-free` suffix plus the known no-suffix `opencode/big-pickle` exception). Never hardcoded
     * provider list, and CodeSpace providers are never included. On a discovery failure the caller
     * gets `ok=false` + a clear error so the UI can report it and keep the current selection.
     */
    private fun openCodeModels(body: JSONObject = JSONObject()): JSONObject {
        val auth = openCodeAuthRead()
        var configured = auth.optString("model", "").trim()
        val force = body.optBoolean("refresh", false)
        val cached = openCodeModelsCache
        if (!force && cached != null && System.currentTimeMillis() - cached.first < 5 * 60 * 1000L) {
            // Refresh the configured model from auth (it may have changed) without re-running the CLI.
            // v47.2: a saved id that differs only by case is replaced with the exact discovered id.
            val ids = cached.second.optJSONArray("models")
            if (ids != null) for (i in 0 until ids.length()) {
                val id = ids.optString(i, "")
                if (id.equals(configured, ignoreCase = true) && id != configured) {
                    configured = id; auth.put("model", id); saveOpenCodeAuth(auth); break
                }
            }
            return JSONObject(cached.second.toString()).put("configured", configured).put("cached", true)
        }
        // Use exactly the normal Termux shared-server invocation. Never fall back to --standalone:
        // that private server can expose a different model/config/session view than chat execution.
        val discovered = discoverOpenCodeModels()
        val ids = parseOpenCodeModelIds(discovered.optString("stdout", ""))
        val stdout = discovered.optString("stdout", "")
        if (!discovered.optBoolean("ok", false) || ids.isEmpty()) {
            val stderr = discovered.optString("stderr", "")
            val err = when {
                stdout.isBlank() && stderr.isBlank() -> "OpenCode CLI did not return a model list (the command produced no output). Check the CLI in Settings → OpenCode CLI."
                stdout.isNotBlank() && ids.isEmpty() -> "OpenCode CLI returned output but no provider/model entries. Check the CLI version and provider sign-in in Settings → OpenCode CLI."
                else -> stderr.ifBlank { discovered.optString("error", "") }.ifBlank { "OpenCode CLI did not return a model list." }
            }.replace(Regex("\\s+"), " ").take(240)
            AndroidOpenCodeRuntime.logDiag(this, "models-discovery failed state=${discovered.optString("state")} exit=${discovered.optInt("exitCode")} stdoutLines=${stdout.split('\n').size} stderrLines=${stderr.split('\n').size} parsed=${ids.size}")
            return JSONObject().put("ok", false).put("error", err)
                .put("models", org.json.JSONArray()).put("free", org.json.JSONArray()).put("paid", org.json.JSONArray())
                .put("configured", configured).put("default", configured).put("source", "cli")
        }
        // v47.2: repair a previously saved mis-cased id (Opencode/big-pickle → opencode/big-pickle)
        // without changing the user's choice: only an exact case-insensitive match is substituted.
        val exact = ids.firstOrNull { it.equals(configured, ignoreCase = true) }
        if (exact != null && exact != configured) {
            configured = exact
            auth.put("model", exact)
            saveOpenCodeAuth(auth)
            AndroidOpenCodeRuntime.logDiag(this, "models-discovery normalized saved model to exact id")
        }
        val models = org.json.JSONArray()
        val free = org.json.JSONArray()
        val paid = org.json.JSONArray()
        ids.forEach { id ->
            models.put(id)
            if (isFreeOpenCodeModelId(id)) free.put(id) else paid.put(id)
        }
        val result = JSONObject().put("ok", true)
            .put("models", models).put("free", free).put("paid", paid)
            .put("configured", configured)
            .put("default", if (configured.isNotBlank() && ids.contains(configured)) configured else (ids.firstOrNull() ?: ""))
            .put("source", "cli").put("error", JSONObject.NULL)
        openCodeModelsCache = System.currentTimeMillis() to result
        AndroidOpenCodeRuntime.logDiag(this, "models-discovery ok count=${ids.size} free=${free.length()} paid=${paid.length()}")
        return result
    }

    /**
     * Free-model labels cannot be inferred from a `-free` suffix alone: OpenCode also lists
     * temporary free models without that suffix (currently `opencode/big-pickle`). This mirrors
     * the live OpenCode Console catalog; the CLI-discovered model list itself remains authoritative.
     */
    private fun isFreeOpenCodeModelId(id: String): Boolean =
        id.trim().lowercase(Locale.ROOT).endsWith("-free") ||
            id.trim().equals("opencode/big-pickle", ignoreCase = true)

    /** One `provider/model` id per non-empty CLI output line; anything else is ignored. */
    private fun parseOpenCodeModelIds(stdout: String): List<String> = stdout.split('\n')
        .map { it.trim() }
        .filter { it.length in 3..200 && it.contains('/') && it.matches(Regex("^[A-Za-z0-9._\\-/:+]+$")) }
        .distinct()

    /**
     * Run the real `opencode models` through Termux. Preserve the native Termux config/auth when
     * no external provider keys were saved in CodeSpace. Injecting an empty generated config here
     * can make model discovery differ from a normal Termux `opencode models` invocation, even
     * though the actual chat runner correctly avoids replacing native config in that situation.
     */
    private fun discoverOpenCodeModels(): JSONObject {
        val auth = openCodeAuthRead()
        val keys = openCodeAuthKeys(auth)
        val hasExternalKeys = keys.keys().asSequence().any { keys.optString(it).isNotBlank() }
        val cfg = if (hasExternalKeys) writeOpenCodeConfig(keys, auth.optString("model", ""), "off") else null
        // Do not use --standalone: model discovery must see the same shared Termux server and
        // native config/auth as `opencode models` and the chat run.
        val bin = AndroidOpenCodeRuntime.TERMUX_OPCODE_PATH
        val envPrefix = if (cfg != null) "env OPENCODE_CONFIG=${shQuote(cfg.absolutePath)} " else ""
        val cmd = "${envPrefix}'$bin' models"
        AndroidOpenCodeRuntime.logDiag(this, "models-discovery dispatch standalone=false externalConfig=${cfg != null} externalProviderCount=${keys.length()}")
        return AndroidOpenCodeRuntime.execCapture(this, cmd, 60_000)
    }

    /**
     * Installation guidance for the Termux RUN_COMMAND runtime. This never reports success unless
     * a subsequent --version probe through the same Termux executable succeeds.
     */
    private fun openCodeInstall(body: JSONObject): JSONObject {
        val treeUri = prefs.getString("workspace_tree_uri", "")
        val deviceDir = prefs.getString("workspace_dir", "")
        val resolved = AndroidOpenCodeWorkspace.resolve(this, treeUri, deviceDir)
        val msg = if (AndroidOpenCodeRuntime.termuxInstalled(this)) {
            "Termux is installed. In Termux run: pkg install nodejs-lts && npm i -g opencode-ai, then enable Termux settings → External apps → 'Allow external apps to run commands'. Then press Recheck in Settings → OpenCode CLI."
        } else {
            "Install Termux (F-Droid), then in Termux run: pkg install nodejs-lts && npm i -g opencode-ai, enable Termux settings → External apps → 'Allow external apps to run commands', and grant CodeSpace the Termux RUN_COMMAND permission. This chat integration uses the Termux runtime. Then press Recheck."
        }
        return JSONObject().put("ok", true).put("installed", false)
            .put("message", msg)
            .put("workspaceReady", resolved.posixPath != null || resolved.mirror)
            .put("workspacePath", resolved.posixPath ?: AndroidOpenCodeWorkspace.mirrorPath(this))
    }

    private fun openCodeSyncIn(): JSONObject {
        val treeUri = prefs.getString("workspace_tree_uri", "") ?: ""
        if (treeUri.isBlank()) return JSONObject().put("ok", true).put("skipped", true)
        return AndroidOpenCodeWorkspace.syncIn(this, treeUri)
    }

    private fun openCodeSyncOut(): JSONObject {
        val treeUri = prefs.getString("workspace_tree_uri", "") ?: ""
        if (treeUri.isBlank()) return JSONObject().put("ok", true).put("skipped", true)
        return AndroidOpenCodeWorkspace.syncOut(this, treeUri)
    }

    /**
     * POSIX single-quote escaping for values interpolated into the Termux shell command.
     * Wrapping in single quotes makes every character literal; an embedded single quote is
     * closed, escaped and reopened, so prompts/paths can never inject shell syntax.
     */
    private fun shQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    /** Resolve the one workspace the native AntiGem bridge and its OpenCode server may use. */
    private fun antiGemResolveWorkspace(): JSONObject {
        val state = activeWorkspaceState()
        var workDir = state.optString("posixPath", "")
        var mirrored = state.optBoolean("mirrored", false)
        if (!state.optBoolean("available", false) || workDir.isBlank()) {
            return JSONObject().put("ok", false)
                .put("error", state.optString("error", "No workspace folder is open. Select a project folder first."))
        }
        val treeUri = prefs.getString("workspace_tree_uri", "") ?: ""
        var accessible = AndroidOpenCodeRuntime.workspaceAccessible(this, workDir)
        if (!accessible && treeUri.isNotBlank()) {
            val synced = AndroidOpenCodeWorkspace.syncIn(this, treeUri)
            if (synced.optBoolean("ok", false)) {
                workDir = AndroidOpenCodeWorkspace.mirrorPath(this)
                mirrored = true
                accessible = AndroidOpenCodeRuntime.workspaceAccessible(this, workDir)
            }
        }
        if (!accessible) {
            return JSONObject().put("ok", false)
                .put("error", "Termux cannot access the selected folder ($workDir). Run termux-setup-storage and allow all files for Termux, then try again.")
        }
        return JSONObject().put("ok", true).put("path", workDir).put("mirrored", mirrored)
    }

    private fun ensureAntiGemEventListener() {
        antiGemBridge.eventListener = { _, event ->
            runOnUiThread {
                try {
                    if (::appWeb.isInitialized) {
                        appWeb.evaluateJavascript(
                            "try{window.__csAntiGemEvent&&window.__csAntiGemEvent(" + JSONObject.quote(event.toString()) + ")}catch(e){}",
                            null
                        )
                    }
                } catch (_: Exception) { }
            }
        }
    }
    /** Launch the real OpenCode CLI against the selected Android workspace. */
    private fun openCodeRun(body: JSONObject): JSONObject {
        // Apply any user-configured execution timeout before launching.
        prefs.getLong("opencode_run_timeout_ms", 0L).takeIf { it > 0L }?.let { AndroidOpenCodeRuntime.setRunTimeoutMs(it) }
        prefs.getLong("opencode_no_output_watchdog_ms", 0L).takeIf { it > 0L }?.let { AndroidOpenCodeRuntime.setNoOutputWatchdogMs(it) }
        val probe = AndroidOpenCodeRuntime.probe(this)
        if (!probe.available) {
            return JSONObject().put("ok", false)
                .put("error", probe.error ?: "OpenCode CLI is not installed or not executable on this device.")
                .put("needsInstall", true)
        }
        val prompt = body.optString("prompt", "").trim()
        if (prompt.isBlank() || prompt.length > 100000) throw IllegalArgumentException("Prompt must be 1–100000 characters")

        // Use the SINGLE canonical workspace state (validated path + permission + SAF sync).
        // This is the same state the chat and file tools use, so OpenCode can never run against a
        // remote/empty workspace while an Android folder is selected.
        val state = activeWorkspaceState()
        var workDir = state.optString("posixPath", "")
        var mirrored = state.optBoolean("mirrored", false)
        if (!state.optBoolean("available", false) || workDir.isBlank()) {
            return JSONObject().put("ok", false)
                .put("error", state.optString("error", "No workspace folder is open. Select a project folder first."))
                .put("workspaceState", state)
        }
        val treeUri = prefs.getString("workspace_tree_uri", "") ?: ""

        // v44: Termux validates the RUN_COMMAND working directory and silently runs nothing when it
        // is not writable (RunCommandService → validateDirectoryFileExistenceAndPermissions → return
        // stopService). Probe the selected folder from Termux's own process; when a directly-mapped
        // SAF folder is not usable, run against the managed mirror (the SAME folder, synced) instead
        // of leaving the task stuck. The CLI process cwd is always a Termux-owned dir, so the shell
        // is guaranteed to start.
        var termuxAccessible = AndroidOpenCodeRuntime.workspaceAccessible(this, workDir)
        if (!termuxAccessible && treeUri.isNotBlank()) {
            AndroidOpenCodeRuntime.logDiag(this, "workspace not Termux-accessible; switching to SAF mirror for $workDir")
            val synced = AndroidOpenCodeWorkspace.syncIn(this, treeUri)
            if (synced.optBoolean("ok", false)) {
                workDir = AndroidOpenCodeWorkspace.mirrorPath(this)
                mirrored = true
                termuxAccessible = AndroidOpenCodeRuntime.workspaceAccessible(this, workDir)
            }
        }
        if (!termuxAccessible) {
            AndroidOpenCodeRuntime.logDiag(this, "workspace inaccessible from Termux: $workDir")
            return JSONObject().put("ok", false)
                .put("error", "Termux cannot access the selected folder ($workDir). In Termux run `termux-setup-storage`, and allow all files for Termux (Android Settings → Apps → Termux → Files and media), then try again — or choose a folder under shared storage.")
                .put("workspaceState", state)
        }

        // OpenCode auth/config: CodeSpace-saved external keys are added only when present.
        // Native Termux auth/config remains available through OpenCode's merge semantics.
        // A narrow generated overlay is also used to route CodeSpace's MCP tools securely.
        val auth = openCodeAuthRead()
        val keys = openCodeAuthKeys(auth)
        val model = body.optString("model", "").ifBlank { auth.optString("model", "") }
        // OpenCode's --session flag CONTINUES an existing session; it is not a client-side
        // session-creation parameter. Keep the OpenCode session id empty for a new chat and let
        // `opencode run` create the canonical ses_* id, which the JSONL stream reports back.
        val openCodeSessionId = body.optString("sessionId", "").trim()
            .takeIf { it.matches(Regex("^ses_[A-Za-z0-9_-]{4,200}$")) }.orEmpty()
        // This is CodeSpace's private polling/cancellation handle, not an OpenCode session id.
        val runHandle = "run_" + java.util.UUID.randomUUID().toString().replace("-", "")

        // Approval gate: OpenCode can read/write files and run commands in the workspace.
        if (!requestLocalApproval("Run OpenCode CLI", "$workDir\n\n${prompt.take(400)}")) {
            return JSONObject().put("ok", false).put("error", "OpenCode CLI execution was denied")
        }

        // Build the real CLI invocation. Provider entries are added to the generated overlay only
        // when saved external keys exist. The overlay itself is always required for the per-run
        // CodeSpace MCP gateway; OpenCode's merge behavior preserves native Termux config/auth.
        val hasExternalKeys = keys.keys().asSequence().any { keys.optString(it).isNotBlank() }
        // OpenCode gets CodeSpace's live tool registry over a loopback-only MCP gateway.
        // The gateway forwards each tool call back into the WebView's existing execTool()
        // path, preserving the same workspace routing and approval dialogs as built-in Agent.
        val mcpConfig = AndroidOpenCodeMcpGateway.start { request -> dispatchOpenCodeMcp(request) }
        // OPENCODE_CONFIG is a merge layer (global + custom + project), not a replacement
        // for the native Termux config. Always create this non-empty overlay for the MCP link.
        val cfgFile = writeOpenCodeConfig(keys, model, body.optString("thinkLevel", "off"), mcpConfig)
        // The installed OpenCode v2 CLI has NO `--dir` flag (verified with `opencode run --help`).
        // The selected workspace is the CLI's working directory. The RUN_COMMAND process cwd is a
        // Termux-owned dir (so Termux never aborts the launch); AndroidOpenCodeRuntime.startRun()
        // performs the explicit `cd` into the workspace and reports a distinct exit code if it fails.
        val autoFlag = if (body.optBoolean("autoApprove", false)) "--auto" else ""
        val sessionFlag = if (openCodeSessionId.isNotBlank()) "--session ${shQuote(openCodeSessionId)}" else ""
        val modelFlag = if (model.isNotBlank()) "--model ${shQuote(model)}" else ""
        // The temporary MCP endpoint and bearer token are per CodeSpace Activity. OpenCode's
        // default shared background server owns its own environment/config and can ignore this
        // process's OPENCODE_CONFIG/token. A private server is therefore required for MCP-enabled
        // runs. It still reads the same Termux HOME, global auth/config and OpenCode data paths.
        val envPrefix = "env OPENCODE_CONFIG=${shQuote(cfgFile.absolutePath)} CODESPACE_MCP_TOKEN=${shQuote(mcpConfig.token)} "
        val command = "${envPrefix}'${AndroidOpenCodeRuntime.TERMUX_OPCODE_PATH}' run --standalone --format json $modelFlag $sessionFlag $autoFlag -- ${shQuote(prompt)}"

        AndroidOpenCodeRuntime.logDiag(this, "dispatch runHandle=$runHandle openCodeSession=${openCodeSessionId.isNotBlank()} runtime=${probe.kind.name} workspace=$workDir " +
            "mirrored=$mirrored model=$model think=${body.optString("thinkLevel", "off")} promptLen=${prompt.length} externalKeys=${keys.keys().asSequence().count { keys.optString(it).isNotBlank() }} timeoutMs=${AndroidOpenCodeRuntime.runTimeoutMs()}")
        val session = AndroidOpenCodeRuntime.startRun(this, probe.kind, command, workDir, runHandle)
        return JSONObject()
            .put("ok", true)
            .put("runId", session.id)
            .put("sessionId", openCodeSessionId)
            .put("engine", "opencode-cli-android-local")
            .put("runtime", probe.kind.name)
            .put("mirrored", mirrored)
            .put("model", model)
            .put("posixPath", workDir)
            .put("workspaceId", state.optString("workspaceId", ""))
            .put("codespaceMcp", true)
            .put("started", session.started)
            .put("state", session.state)
            .put("timeoutMs", AndroidOpenCodeRuntime.runTimeoutMs())
    }

    /** Dispatch MCP requests through the same WebView tool registry used by CodeSpace Agent. */
    private fun dispatchOpenCodeMcp(request: JSONObject): JSONObject {
        if (activityDestroyed || !::appWeb.isInitialized) throw IllegalStateException("CodeSpace tool host is not available")
        val id = "ocmcp_" + UUID.randomUUID().toString().replace("-", "")
        val future = java.util.concurrent.CompletableFuture<String>()
        openCodeMcpPending[id] = future
        val payload = JSONObject(request.toString())
        val js = "try{if(window.__csOpenCodeMcpDispatch){window.__csOpenCodeMcpDispatch(" + JSONObject.quote(id) + "," + JSONObject.quote(payload.toString()) + ")}else if(window.CodeSpaceNative){window.CodeSpaceNative.openCodeMcpResult(" + JSONObject.quote(id) + ",JSON.stringify({error:'CodeSpace Agent tools are still loading'}))}}catch(e){window.CodeSpaceNative&&window.CodeSpaceNative.openCodeMcpResult(" + JSONObject.quote(id) + ",JSON.stringify({error:String(e&&e.message||e)}))}"
        runOnUiThread { try { if (!activityDestroyed && ::appWeb.isInitialized) appWeb.evaluateJavascript(js, null) else future.complete(JSONObject().put("error", "CodeSpace is closing").toString()) } catch (e: Exception) { future.complete(JSONObject().put("error", e.message ?: "WebView dispatch failed").toString()) } }
        return try { JSONObject(future.get(AndroidOpenCodeMcpGateway.TOOL_TIMEOUT_MS, TimeUnit.MILLISECONDS)) }
        catch (e: Exception) { openCodeMcpPending.remove(id); JSONObject().put("error", (e.message ?: "CodeSpace tool timed out").take(500)) }
    }

    /**
     * Write OpenCode config to the Termux-readable shared staging dir. The config holds provider
     * API keys — never logged or echoed to chat. It lives in the hidden Downloads/.codespace-opencode
     * dir so the Termux process (different UID, with storage permission) can read it. Restrict to
     * owner where the filesystem permits; keys are never placed in the command string or logs.
     */
    private fun writeOpenCodeConfig(keys: JSONObject, model: String, thinkLevel: String, mcp: AndroidOpenCodeMcpGateway.Config? = null): File {
        val cfg = JSONObject()
        val providers = JSONObject()
        keys.keys().forEach { id ->
            val key = keys.optString(id, "")
            if (key.isBlank()) return@forEach
            providers.put(id, JSONObject()
                .put("name", openCodeProviderLabels[id] ?: id)
                .put("settings", JSONObject().put("apiKey", key)))
        }
        // OpenCode v2 stores provider credentials at providers.<id>.settings.apiKey.
        if (providers.length() > 0) cfg.put("providers", providers)
        if (model.isNotBlank()) cfg.put("model", model)
        val effort = when (thinkLevel.lowercase()) {
            "low", "fast" -> "low"
            "medium", "balanced" -> "medium"
            "high", "deep" -> "high"
            else -> ""
        }
        if (effort.isNotBlank()) cfg.put("reasoningEffort", effort)
        if (mcp != null) {
            val server = JSONObject().put("type", "remote").put("url", mcp.url)
                .put("disabled", false).put("oauth", false).put("codemode", false)
                // Expose every CodeSpace MCP tool directly instead of wrapping them in Code Mode.
                // This gateway implements the classic initialize/notifications handshake. Tell
                // current OpenCode clients not to probe the newer stateless 2026-07-28 protocol.
                .put("protocol", "legacy")
                .put("headers", JSONObject().put("Authorization", "Bearer {env:CODESPACE_MCP_TOKEN}"))
                .put("timeout", JSONObject().put("startup", 45_000).put("catalog", 60_000).put("execution", 600_000))
            // OpenCode v2 config schema: remote MCP servers belong under mcp.servers.<name>.
            cfg.put("mcp", JSONObject().put("servers", JSONObject().put("codespace", server)))
        }
        val f = File(AndroidOpenCodeRuntime.stagingDir(this), "opencode-config.json")
        f.writeText(cfg.toString(), Charsets.UTF_8)
        try { f.setReadable(true, false); f.setReadable(true, true); f.setWritable(true, true) } catch (_: Throwable) {}
        return f
    }

    private fun localFsList(path: String, recursive: Boolean): JSONObject {
        val dir = safeFile(path)
        require(dir.isDirectory) { "Folder not found: $path" }
        // listFiles() returns null when Android blocks directory reads (no “All files access”).
        require(dir.listFiles() != null) { "Android blocked reading this folder. Allow “All files access” for CodeSpace in Settings → Apps → CodeSpace → Special app access, then reopen the folder." }
        val entries = org.json.JSONArray()
        var count = 0
        fun walk(folder: File, prefix: String) {
            folder.listFiles()?.sortedBy { it.name.lowercase() }?.forEach { child ->
                if (child.name in setOf(".git", "node_modules", ".gradle")) return@forEach
                if (count >= 300) return
                val rel = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                entries.put(rel + if (child.isDirectory) "/" else "")
                count++
                if (recursive && child.isDirectory && !child.isSymbolicLinkCompat()) walk(child, rel)
            }
        }
        walk(dir, "")
        return JSONObject().put("entries", entries)
    }

    private fun localFsMkdir(path: String): JSONObject {
        require(path.isNotBlank()) { "Missing folder path" }
        val dir = safeFile(path)
        if (!requestLocalApproval("Create folder", path)) throw SecurityException("Folder creation was denied or timed out")
        require(dir.mkdirs() || dir.isDirectory) { "Could not create folder" }
        return JSONObject().put("created", true)
    }

    private fun localFsCreateExclusive(path: String, ignoreIfExists: Boolean): JSONObject {
        require(path.isNotBlank()) { "Missing file path" }
        val rel = localWorkspaceRelativePath(path)
        require(!WorkspaceTransaction.isGitInternal(rel)) { "Refusing to create files inside Git internals: $rel" }
        if (hasSafWorkspace()) {
            val (parent, name) = safParentAndName(rel)
            require(parent.isDirectory) { "Parent folder not found" }
            val before = parent.findFile(name)
            if (before != null) {
                if (ignoreIfExists) return JSONObject().put("created", false).put("ignored", true)
                throw IllegalArgumentException("Destination already exists: $rel")
            }
            if (!requestLocalApproval("Create file", rel)) throw SecurityException("File creation was denied or timed out")
            // SAF does not expose a portable atomic O_EXCL primitive. Create without opening or
            // truncating an existing document, then detect duplicate-name races and remove only
            // the newly returned document before refusing an ambiguous result.
            val created = parent.createFile("application/octet-stream", name)
                ?: throw IllegalStateException("Document provider could not create the file")
            if (!created.isFile) { created.delete(); throw IllegalStateException("Document provider did not create a regular file") }
            val matches = parent.listFiles().filter { it.name == name }
            if (matches.size != 1 || matches[0].uri != created.uri) {
                created.delete()
                throw IllegalStateException("Document provider reported a concurrent or ambiguous file creation; no file was overwritten")
            }
            return JSONObject().put("created", true).put("path", rel)
        }
        val file = safeFile(rel)
        require(file.parentFile?.isDirectory == true) { "Parent folder not found: ${file.parent}" }
        if (file.exists()) {
            if (ignoreIfExists) return JSONObject().put("created", false).put("ignored", true)
            throw IllegalArgumentException("Destination already exists: $rel")
        }
        if (!requestLocalApproval("Create file", rel)) throw SecurityException("File creation was denied or timed out")
        // File.createNewFile() is exclusive: it never opens or truncates an existing file.
        val created = file.createNewFile()
        if (!created) {
            if (ignoreIfExists && file.exists()) return JSONObject().put("created", false).put("ignored", true)
            throw IllegalArgumentException("Destination already exists or could not be created: $rel")
        }
        return JSONObject().put("created", true).put("path", rel)
    }

    private fun localFsDelete(path: String, recursive: Boolean, ignoreIfNotExists: Boolean = false, lspResource: Boolean = false): JSONObject {
        require(path.isNotBlank()) { "Missing path" }
        val rel = localWorkspaceRelativePath(path)
        if (lspResource) require(!WorkspaceTransaction.isGitInternal(rel)) { "Refusing to delete Git internals: $rel" }
        val target = safeFile(rel)
        require(target != localRoot.canonicalFile) { "Cannot delete the Local workspace root" }
        if (!target.exists()) {
            if (ignoreIfNotExists) return JSONObject().put("deleted", false).put("ignored", true)
            throw IllegalArgumentException("Path not found")
        }
        if (!requestLocalApproval("Delete ${if (target.isDirectory) "folder" else "file"}", rel)) throw SecurityException("Delete was denied or timed out")
        if (target.isFile && target.length() <= 400_000L) localHistoryPush(rel, true, target.readText(Charsets.UTF_8))
        if (target.isDirectory && !recursive) {
            val children = target.listFiles() ?: throw IllegalStateException("Android could not inspect the folder before deletion")
            require(children.isEmpty()) { "Folder is not empty" }
        }
        val removed = if (target.isDirectory && recursive) target.deleteRecursively() else target.delete()
        require(removed && !target.exists()) { "Could not completely delete path: $rel" }
        return JSONObject().put("deleted", true)
    }

    private fun localFsRename(path: String, to: String, ignoreIfExists: Boolean = false, lspResource: Boolean = false): JSONObject {
        require(path.isNotBlank() && to.isNotBlank()) { "Both source and destination paths are required" }
        val fromRel = localWorkspaceRelativePath(path); val toRel = localWorkspaceRelativePath(to)
        if (lspResource) {
            require(!WorkspaceTransaction.isGitInternal(fromRel) && !WorkspaceTransaction.isGitInternal(toRel)) { "Refusing to rename Git internals" }
        }
        val source = safeFile(fromRel); val target = safeFile(toRel)
        require(source != localRoot.canonicalFile && source.exists()) { "Source path not found" }
        require(target != localRoot.canonicalFile) { "Cannot replace the Local workspace root" }
        if (target.exists()) {
            if (ignoreIfExists) return JSONObject().put("renamed", false).put("ignored", true)
            throw IllegalArgumentException("Destination already exists")
        }
        require(target.parentFile?.isDirectory == true) { "Destination parent folder not found" }
        if (!requestLocalApproval("Move or rename", "$fromRel → $toRel")) throw SecurityException("Rename was denied or timed out")
        // Do not create missing parent folders. Files.move without REPLACE_EXISTING is the
        // native no-overwrite primitive; unlike File.renameTo(), it will not replace a target
        // created in the race between the earlier existence check and the move itself.
        try {
            java.nio.file.Files.move(source.toPath(), target.toPath())
        } catch (e: java.nio.file.FileAlreadyExistsException) {
            if (ignoreIfExists) return JSONObject().put("renamed", false).put("ignored", true)
            throw IllegalArgumentException("Destination already exists", e)
        }
        require(!source.exists() && target.exists()) { "Move did not complete as expected" }
        return JSONObject().put("renamed", true)
    }

    private fun localFsStat(path: String): JSONObject {
        val f = safeFile(path)
        require(f.exists()) { "Path not found: $path" }
        val mime = when {
            f.isDirectory -> "inode/directory"
            else -> contentResolver.getType(android.net.Uri.fromFile(f)) ?: "application/octet-stream"
        }
        return JSONObject().put("path", path).put("size", f.length()).put("mtime", f.lastModified())
            .put("isFile", f.isFile).put("isDirectory", f.isDirectory).put("mode", if (f.isDirectory) "0755" else "0644")
            .put("mimeType", mime)
    }

    private fun localFsRead(path: String): JSONObject {
        val file = safeFile(path)
        require(file.isFile) { "File not found: $path" }
        require(file.length() <= 1_000_000L) { "File is larger than 1 MB" }
        val lower = file.name.lowercase()
        require(!lower.matches(Regex(".*\\.(png|jpe?g|gif|webp|pdf|zip|7z|exe|dll|so|apk|mp[34]|gguf|bin)$"))) { "Refusing to read a binary file" }
        return JSONObject().put("content", file.readText(Charsets.UTF_8))
    }

    private fun localFsWrite(path: String, content: String, base64: String = ""): JSONObject {
        require(path.isNotBlank()) { "Missing file path" }
        require(!(content.isNotEmpty() && base64.isNotEmpty())) { "Send either text content or Base64 binary data, not both" }
        val bytes = if (base64.isNotEmpty()) {
            require(base64.length <= 11 * 1024 * 1024) { "Binary upload exceeds the 8 MB limit" }
            try { Base64.decode(base64, Base64.DEFAULT) } catch (_: IllegalArgumentException) { throw IllegalArgumentException("Invalid Base64 binary upload") }
        } else content.toByteArray(Charsets.UTF_8)
        require(bytes.size <= if (base64.isNotEmpty()) 8 * 1024 * 1024 else 1_000_000) { "Write exceeds the file size limit" }
        val file = safeFile(path)
        require(file != localRoot.canonicalFile) { "Missing file path" }
        if (!usesDeviceStorageWorkspace()) require(workspaceSizeBytes() - (if (file.isFile) file.length() else 0L) + bytes.size <= 250L * 1024L * 1024L) { "Local workspace quota is 250 MB" }
        if (!requestLocalApproval("Write ${if (base64.isNotEmpty()) "binary" else "text"} file", "$path (${bytes.size} bytes)")) throw SecurityException("Write permission was denied or timed out")
        if (file.exists()) localHistoryPush(path, true, if (base64.isEmpty() && file.isFile && file.length() <= 400_000L) file.readText(Charsets.UTF_8) else null) else localHistoryPush(path, false, null)
        file.parentFile?.mkdirs()
        file.outputStream().use { it.write(bytes) }
        return JSONObject().put("bytes", bytes.size).put("binary", base64.isNotEmpty())
    }

    /** Static APK metadata and archive inventory; never installs or executes the supplied APK. */
    private fun localApkInspect(path: String): JSONObject {
        require(!hasSafWorkspace()) { "APK inspection currently requires the app-private Local workspace" }
        val apk = safeFile(path)
        require(apk.isFile && apk.extension.equals("apk", true)) { "Select an APK file in the Local workspace" }
        require(apk.length() in 1..150L * 1024L * 1024L) { "APK must be between 1 byte and 150 MB" }
        val flags = android.content.pm.PackageManager.GET_ACTIVITIES or android.content.pm.PackageManager.GET_SERVICES or android.content.pm.PackageManager.GET_RECEIVERS or android.content.pm.PackageManager.GET_PROVIDERS or android.content.pm.PackageManager.GET_PERMISSIONS
        val info = packageManager.getPackageArchiveInfo(apk.absolutePath, flags)
        val entries = JSONArray(); val dex = JSONArray(); var count = 0; var total = 0L
        java.util.zip.ZipFile(apk).use { zip ->
            val iterator = zip.entries()
            while (iterator.hasMoreElements() && count < 12000) {
                val entry = iterator.nextElement(); count++
                if (entry.isDirectory) continue
                total += entry.size.coerceAtLeast(0L)
                val row = JSONObject().put("name", entry.name.take(500)).put("size", entry.size)
                if (entry.name.matches(Regex("classes(?:[0-9]+)?\\.dex"))) dex.put(row)
                if (entries.length() < 250) entries.put(row)
            }
        }
        val permissions = JSONArray(); info?.requestedPermissions?.forEach { permissions.put(it) }
        val activities = JSONArray(); info?.activities?.forEach { activities.put(it.name) }
        return JSONObject().put("ok", true).put("kind", "android-apk").put("file", path).put("bytes", apk.length())
            .put("packageName", info?.packageName ?: JSONObject.NULL).put("versionName", info?.versionName ?: JSONObject.NULL)
            .put("versionCode", info?.longVersionCode ?: JSONObject.NULL).put("minSdk", info?.applicationInfo?.minSdkVersion ?: JSONObject.NULL)
            .put("targetSdk", info?.applicationInfo?.targetSdkVersion ?: JSONObject.NULL).put("permissions", permissions)
            .put("activities", activities).put("dexFiles", dex).put("archiveEntryCount", count).put("uncompressedBytes", total)
            .put("entriesPreview", entries).put("manifestParsed", info != null)
            .put("analysisNote", "PackageManager parsed APK manifest metadata and ZIP inventory. DEX bytecode and binary resources are not converted into Java/Kotlin source by this endpoint; full decompilation requires a compatible JADX/APKTool runtime.")
    }

    /** Safe APK ZIP extraction for AI-assisted inspection; traversal paths are rejected. */
    private fun localApkExtract(path: String, destination: String): JSONObject {
        require(!hasSafWorkspace()) { "APK extraction currently requires the app-private Local workspace" }
        val apk = safeFile(path); require(apk.isFile && apk.extension.equals("apk", true)) { "Select an APK file" }
        require(apk.length() in 1..150L * 1024L * 1024L) { "APK must be between 1 byte and 150 MB" }
        val out = safeFile(destination.ifBlank { apk.nameWithoutExtension + "-extracted" })
        require(out != localRoot.canonicalFile && !out.exists()) { "Extraction destination must be a new workspace folder" }
        val baseWorkspaceBytes = if (usesDeviceStorageWorkspace()) 0L else workspaceSizeBytes()
        if (!requestLocalApproval("Extract APK archive", "${apk.name} → ${out.relativeTo(localRoot).path}\nAPK contents will be extracted as files; no code will be executed.")) throw SecurityException("APK extraction was denied")
        require(out.mkdirs()) { "Could not create extraction folder" }
        var files = 0; var total = 0L; val dex = JSONArray()
        try {
            java.util.zip.ZipFile(apk).use { zip ->
                val it = zip.entries()
                while (it.hasMoreElements()) {
                    val entry = it.nextElement(); if (entry.isDirectory) continue
                    require(++files <= 5000) { "APK contains too many files (limit 5,000)" }
                    val name = entry.name.replace('\\', '/')
                    require(name.isNotBlank() && !name.startsWith('/') && name.split('/').none { it.isBlank() || it == "." || it == ".." }) { "Unsafe APK archive path rejected" }
                    val target = File(out, name).canonicalFile
                    require(target.path.startsWith(out.canonicalPath + File.separator)) { "APK archive path escaped extraction folder" }
                    target.parentFile?.mkdirs()
                    target.outputStream().use { output -> zip.getInputStream(entry).use { input ->
                        val buffer = ByteArray(64 * 1024); var written = 0L
                        while (true) { val n = input.read(buffer); if (n < 0) break; written += n; total += n
                            require(written <= 32L * 1024L * 1024L && total <= 180L * 1024L * 1024L && baseWorkspaceBytes + total <= 250L * 1024L * 1024L) { "APK extraction exceeds size limits or Local workspace quota" }
                            output.write(buffer, 0, n)
                        }
                    } }
                    if (name.matches(Regex("classes(?:[0-9]+)?\\.dex"))) dex.put(name)
                }
            }
        } catch (e: Exception) { out.deleteRecursively(); throw e }
        return JSONObject().put("ok", true).put("destination", out.relativeTo(localRoot).path).put("files", files)
            .put("bytes", total).put("dexFiles", dex).put("decompiled", false)
            .put("nextStep", "Inspect AndroidManifest.xml, resources, assets and DEX files. Full Java/Kotlin decompilation requires JADX; this extraction does not pretend to decompile bytecode.")
    }

    private fun workspaceSizeBytes(): Long {
        var total = 0L; var visited = 0
        fun walk(dir: File) {
            if (visited++ > 10000 || total > 250L * 1024L * 1024L) return
            dir.listFiles()?.forEach { f ->
                if (f.isDirectory && !f.isSymbolicLinkCompat()) walk(f)
                else if (f.isFile) total += f.length()
            }
        }
        walk(localRoot); return total
    }
    private fun File.isSymbolicLinkCompat(): Boolean = try { java.nio.file.Files.isSymbolicLink(toPath()) } catch (_: Exception) { false }

    private fun safeFile(relative: String): File {
        val root = localRoot.canonicalFile
        val raw = relative.trim()
        val normalized = if (hasSafWorkspace()) when {
            raw == "saf://workspace" -> "."
            raw.startsWith("saf://workspace/") -> raw.removePrefix("saf://workspace/")
            else -> raw
        } else raw
        val candidate = if (File(normalized).isAbsolute) File(normalized) else File(root, normalized.trimStart('/'))
        val f = candidate.canonicalFile
        require(f.path == root.path || f.path.startsWith(root.path + File.separator)) { "Path escapes active workspace" }
        return f
    }

    /** Import the selected SAF tree before any process is allowed to execute. */
    private fun prepareExecutionWorkspace(): File {
        require(safMcpWorkspaceBindings.isEmpty()) {
            "An SAF MCP stdio server still owns its original workspace mirror. Disconnect it before starting another workspace execution."
        }
        if (!hasSafWorkspace()) return localRoot
        require(!AndroidLocalMcp.hasLiveStdioSessions()) {
            "An MCP stdio process is still running. Disconnect it before starting another SAF workspace execution."
        }
        require(!AndroidLocalDatabase.hasOpen(localRoot)) {
            "Close the open SQLite database before starting another SAF workspace execution."
        }
        require(nativeTerminals.values.none { !it.exited }) {
            "Another SAF workspace terminal is still running. Stop it before starting another execution."
        }
        require(localTasks.values.none { it.optString("status") == "running" }) {
            "Another SAF workspace task is still running. Wait for it to finish before starting another execution."
        }
        val nodeRunning = nodeSessionsRoot.listFiles()?.any { it.isDirectory &&
            it.name.matches(Regex("^andnode_[a-f0-9]{16}$")) &&
            readNodeStatus(it.name).optString("status") == "running" } == true
        val nodeServiceAlive = try {
            (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).runningAppProcesses
                ?.any { it.processName == "$packageName:node_runtime" } == true
        } catch (_: Throwable) { false }
        require(!nodeRunning || !nodeServiceAlive) {
            "A Node.js process is still running in this SAF workspace. Wait for it to finish before starting another execution."
        }
        val tree = prefs.getString("workspace_tree_uri", "") ?: ""
        require(tree.isNotBlank()) { "No SAF workspace is selected" }
        val result = AndroidSafExecutionWorkspace.syncIn(this, tree, workspaceIdentity())
        require(result.optBoolean("ok", false)) {
            val conflicts = result.optJSONArray("conflicts")
            "SAF workspace sync-in failed; execution was not started. ${result.optString("error", conflicts?.toString().orEmpty())}"
        }
        return localRoot
    }

    /** Export process changes only when the SAF baseline still matches. Conflicts are surfaced, never overwritten. */
    private fun finishExecutionWorkspace(): JSONObject {
        if (!hasSafWorkspace()) return JSONObject().put("ok", true).put("skipped", true)
        val tree = prefs.getString("workspace_tree_uri", "") ?: ""
        return AndroidSafExecutionWorkspace.syncOut(this, tree, workspaceIdentity())
    }

    private fun markSafExecutionDirty() {
        if (hasSafWorkspace()) safExecutionSyncNeeded.set(true)
    }

    private fun syncExecutionWorkspaceWhenIdle(nativeDone: Boolean, nodeDone: Boolean): JSONObject? {
        if (!hasSafWorkspace() || AndroidLocalDatabase.hasOpen(localRoot) || !nativeDone || !nodeDone || !safExecutionSyncNeeded.get()) return null
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - safExecutionSyncLastAttemptMs < 30_000L) return null
        if (!safExecutionSyncInFlight.compareAndSet(false, true)) return null
        safExecutionSyncLastAttemptMs = now
        return try {
            finishExecutionWorkspace().also { result ->
                if (result.optBoolean("ok", false)) safExecutionSyncNeeded.set(false)
            }
        } finally {
            safExecutionSyncInFlight.set(false)
        }
    }
    // Non-PTY Android shell sessions. Commands run as the app UID (never root) and are
    // explicitly approved. The shell process is not an OS-level workspace sandbox: Android
    // app permissions still govern its filesystem/network access. SAF folders cannot be cwd.
    private fun localTerminalId(raw: String): String {
        require(raw.matches(Regex("^[A-Za-z0-9_-]{12,64}$"))) { "Invalid terminal ID" }
        return raw
    }

    private fun appendTerminalOutput(session: NativeTerminalSession, stream: String, chunk: String) {
        synchronized(session) {
            val target = if (stream == "stderr") session.stderr else session.stdout
            target.append(chunk)
            if (target.length > 120_000) target.delete(0, target.length - 120_000)
            session.output.append(chunk)
            if (session.output.length > 200_000) {
                val trim = session.output.length - 200_000
                session.output.delete(0, trim)
                session.baseOffset += trim
            }
        }
    }

    private fun startTerminalReader(session: NativeTerminalSession, input: java.io.InputStream, stream: String): Thread {
        return Thread({
            try {
                input.use { source ->
                    val buffer = ByteArray(4096)
                    while (true) {
                        val n = source.read(buffer)
                        if (n < 0) break
                        appendTerminalOutput(session, stream, String(buffer, 0, n, Charsets.UTF_8))
                    }
                }
            } catch (e: Exception) {
                appendTerminalOutput(session, "stderr", "\n[terminal stream error: ${(e.message ?: "read failed").take(180)}]\n")
            }
        }, "codespace-term-${stream}-${session.id.take(8)}").apply { isDaemon = true; start() }
    }

    // A real Android pseudo-terminal. forkpty() gives /system/bin/sh a controlling
    // terminal, so readline, job control, Ctrl-C, resize and full-screen programs
    // behave like a terminal rather than a pair of ordinary pipes.
    private fun startPtyReader(session: NativeTerminalSession): Thread {
        return Thread({
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPLACE)
            val inputBuffer = java.nio.ByteBuffer.allocate(16_384)
            val outputBuffer = java.nio.CharBuffer.allocate(8_192)
            fun emitDecoded(endOfInput: Boolean) {
                inputBuffer.flip()
                val result = decoder.decode(inputBuffer, outputBuffer, endOfInput)
                if (result.isError) result.throwException()
                inputBuffer.compact()
                outputBuffer.flip()
                if (outputBuffer.hasRemaining()) appendTerminalOutput(session, "stdout", outputBuffer.toString())
                outputBuffer.clear()
                if (endOfInput) {
                    val flushed = decoder.flush(outputBuffer)
                    if (flushed.isError) flushed.throwException()
                    outputBuffer.flip()
                    if (outputBuffer.hasRemaining()) appendTerminalOutput(session, "stdout", outputBuffer.toString())
                    outputBuffer.clear()
                }
            }
            try {
                while (!session.exited && session.ptyFd >= 0) {
                    val bytes = NativePty.read(session.ptyFd, 8192) ?: break
                    if (bytes.isNotEmpty()) {
                        if (inputBuffer.remaining() < bytes.size) emitDecoded(false)
                        inputBuffer.put(bytes)
                        emitDecoded(false)
                    }
                }
                emitDecoded(true)
            } catch (e: Exception) {
                if (!session.exited) appendTerminalOutput(session, "stderr", "\n[PTY read error: ${(e.message ?: "read failed").take(180)}]\n")
            } finally {
                var waitCode: Int? = null
                if (!session.exited && session.ptyPid > 0) {
                    val code = try { NativePty.waitForExit(session.ptyPid, 2000) } catch (_: Exception) { Int.MIN_VALUE }
                    if (code == Int.MIN_VALUE) {
                        // EOF without a reaped shell must not leave an invisible background process.
                        try { NativePty.stop(session.ptyFd, session.ptyPid) } catch (_: Exception) {}
                        waitCode = -1
                    } else waitCode = code
                    synchronized(session) {
                        if (!session.exited) {
                            session.exited = true
                            session.exitCode = waitCode
                        }
                    }
                    phase14TerminalForget(session.id)
                }
                val fd = session.ptyFd
                if (fd >= 0) {
                    try { NativePty.closeFd(fd) } catch (_: Exception) {}
                    session.ptyFd = -1
                }
            }
        }, "codespace-pty-read-${session.id.take(8)}").apply { isDaemon = true; start() }
    }

    /** Returns the verified, ABI-matched GNU Bash runtime bundled in the APK. */
    private fun androidBashExecutable(): File? =
        AndroidBashRuntime.ensureInstalled(applicationContext, filesDir)

    /**
     * One authoritative Android shell resolution used by execution, inventory, /info and
     * runtime capabilities. Bundled Bash is only reported when the verified executable exists;
     * otherwise /system/bin/sh is reported and Bash is explicitly unavailable.
     */
    private fun androidShellStatus(): JSONObject {
        val bash = androidBashExecutable()
        return if (bash != null && bash.isFile && bash.canExecute()) {
            JSONObject().put("available", true).put("id", "bash")
                .put("executable", bash.absolutePath)
                .put("version", "GNU Bash 5.2.37-codespace1 (bundled, verified)")
                .put("environment", "Bionic-compatible bundled Bash; controlled app-private runtime")
                .put("reason", "")
        } else {
            JSONObject().put("available", true).put("id", "sh")
                .put("executable", "/system/bin/sh")
                .put("version", "Android /system/bin/sh")
                .put("environment", "Android system shell; bundled GNU Bash is unavailable or failed verification for this device")
                .put("reason", "Bash is unavailable or failed verification; /system/bin/sh is available. Use a Bash-enabled APK or choose shell=sh.")
        }
    }

    private fun androidShellDescription(): String {
        val shell = androidShellStatus()
        return shell.optString("version", "Android /system/bin/sh") + " (" + shell.optString("executable", "/system/bin/sh") + ")"
    }

    private fun androidShellExecutable(shell: String): File {
        return when (shell.trim().lowercase().ifBlank { "default" }) {
            "", "default", "sh" -> File("/system/bin/sh")
            "bash" -> androidBashExecutable()
                ?: throw UnsupportedOperationException("Bundled Android Bash is unavailable for this device ABI. Android Local provides /system/bin/sh; use a Bash-enabled APK or choose shell=sh.")
            else -> throw UnsupportedOperationException("Android Local supports /system/bin/sh and the bundled Android Bash runtime when available for this ABI")
        }
    }

    private fun androidShellInventory(): JSONArray {
        val shells = JSONArray().put(JSONObject().put("id", "sh").put("label", "Android shell (/system/bin/sh)"))
        if (androidBashExecutable() != null) shells.put(JSONObject().put("id", "bash").put("label", "Bash (bundled Android runtime)"))
        return shells
    }

    /** Phase 13: validated per-session environment variables. Sensitive names are rejected
     *  so agent-supplied environment data cannot smuggle credentials into a terminal. */
    private fun terminalEnvEntries(body: JSONObject): List<Pair<String, String>> {
        val env = body.optJSONObject("env") ?: return emptyList()
        val nameRe = Regex("^[A-Za-z_][A-Za-z0-9_]{0,63}$")
        val sensitiveRe = Regex("(KEY|TOKEN|SECRET|PASSWORD|CREDENTIAL|AUTH|PASS|PRIVATE|COOKIE)", RegexOption.IGNORE_CASE)
        val out = mutableListOf<Pair<String, String>>()
        val iterator = env.keys()
        while (iterator.hasNext()) {
            val key = iterator.next()
            require(nameRe.matches(key)) { "Invalid environment variable name: ${key.take(40)}" }
            require(!sensitiveRe.containsMatchIn(key)) { "Sensitive environment variables are not allowed: ${key.take(40)}" }
            val upperKey = key.uppercase(java.util.Locale.ROOT)
            require(upperKey !in setOf(
                "PATH", "HOME", "PWD", "TMPDIR", "LD_PRELOAD", "LD_LIBRARY_PATH",
                "NODE_OPTIONS", "NODE_PATH", "NODE_EXTRA_CA_CERTS", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "CLASSPATH",
                "PYTHONPATH", "PYTHONHOME", "PYTHONSTARTUP", "PYTHONINSPECT",
                "BASH_ENV", "ENV", "IFS", "SHELLOPTS", "BASHOPTS", "PROMPT_COMMAND",
                "GIT_CONFIG", "GIT_CONFIG_GLOBAL", "GIT_CONFIG_SYSTEM", "GIT_CONFIG_PARAMETERS", "GIT_CONFIG_COUNT",
                "GIT_SSH_COMMAND", "GIT_ASKPASS", "SSH_ASKPASS", "GIT_EXEC_PATH", "GIT_TEMPLATE_DIR",
                "CODESPACE_TOOLS_HOME", "CODESPACE_TOOLS_BIN"
            ) && !upperKey.startsWith("GIT_CONFIG_") &&
                !upperKey.startsWith("LD_") && !upperKey.startsWith("DYLD_") && !upperKey.startsWith("ANDROID_")) {
                "Environment variable is reserved by the Android runtime: ${key.take(40)}"
            }
            val value = env.optString(key)
            require(value.length <= 4096 && !value.contains('\n') && !value.contains('\u0000')) { "Invalid environment value for $key" }
            out += key to value
        }
        require(out.size <= 32) { "At most 32 environment variables may be set per terminal" }
        return out
    }
    private fun terminalEnvSpec(body: JSONObject): Pair<String, String> {
        val entries = terminalEnvEntries(body)
        return entries.joinToString("\n") { "${it.first}=${it.second}" } to entries.map { it.first }.sorted().joinToString(",")
    }

    private fun localTerminalStart(body: JSONObject): JSONObject {
        val ptyStatus = nativePtyStatus()
        check(ptyStatus.first) { "Interactive Android terminal cannot start: ${ptyStatus.second}" }
        prepareExecutionWorkspace()
        val shell = body.optString("shell", "sh").trim().lowercase().ifBlank { "sh" }
        val shellExecutable = androidShellExecutable(shell)
        require(nativeTerminals.values.count { !it.exited } < 8) { "Android Local allows at most 8 active terminal processes" }
        val cwd = safeFile(body.optString("cwd", ".").ifBlank { "." }).canonicalFile
        require(cwd.isDirectory) { "Terminal working folder does not exist" }
        val cols = body.optInt("cols", 80).coerceIn(20, 300)
        val rows = body.optInt("rows", 24).coerceIn(5, 120)
        if (!requestLocalApproval("Start interactive Android terminal", "Shell: ${shellExecutable.absolutePath}\nFolder: ${cwd.path}\nTerminal: ${cols}×${rows}")) {
            throw SecurityException("Terminal start was denied or timed out")
        }
        val (userEnvText, envKeys) = terminalEnvSpec(body)
        val tools = AndroidNativeToolHome.ensure(this)
        val envText = listOf("CODESPACE_TOOLS_HOME=${tools.home.absolutePath}", "CODESPACE_TOOLS_BIN=${tools.bin.absolutePath}", userEnvText)
            .filter { it.isNotBlank() }.joinToString("\n")
        val result = try {
            NativePty.startWithEnv(cwd.absolutePath, localRoot.absolutePath, cacheDir.absolutePath, shellExecutable.absolutePath, cols, rows, envText)
        } catch (t: LinkageError) {
            throw IllegalStateException("Interactive Android terminal JNI ABI changed after preflight. Rebuild and reinstall the APK with buildNativePtyAndroid.", t)
        }
        require(result.size >= 3) { "Android PTY native bridge returned an invalid result" }
        val fd = result[0]; val pid = result[1]; val errno = result[2]
        if (fd < 0 || pid <= 0) throw IllegalStateException("Could not create Android PTY (errno=$errno)")
        val id = "andterm_" + java.util.UUID.randomUUID().toString().replace("-", "").take(20)
        val session = NativeTerminalSession(id, "${shellExecutable.absolutePath} -i", cwd.absolutePath, null, fd, pid, shell, cols, rows, envKeys)
        nativeTerminals[id] = session
        phase14TerminalRemember(session)
        startPtyReader(session)
        trimNativeTerminals()
        return JSONObject().put("id", id).put("name", if (shell == "bash") "Android Bash" else "Android Shell").put("shell", shell)
            .put("cwd", cwd.absolutePath).put("pty", true).put("pid", pid)
            .put("startedAt", session.startedAt).put("exited", false).put("code", JSONObject.NULL)
            .put("cols", cols).put("rows", rows).put("env", envKeys)
    }

    private fun localTerminalWrite(body: JSONObject): JSONObject {
        val id = localTerminalId(body.optString("id", ""))
        val session = nativeTerminals[id] ?: throw IllegalArgumentException("Terminal session not found")
        val data = body.optString("data", "")
        val bytes = data.toByteArray(Charsets.UTF_8)
        require(bytes.size <= 16_384) { "Terminal input exceeds 16 KB" }
        require(!session.exited && session.ptyFd >= 0) { "Terminal is not running" }
        val written = if (session.ptyFd >= 0) NativePty.write(session.ptyFd, bytes) else {
            val out = session.process?.outputStream ?: throw IllegalStateException("Terminal input is unavailable")
            out.write(bytes); out.flush(); bytes.size
        }
        if (written < 0) throw IllegalStateException("Terminal input failed (errno=${-written})")
        if (data.contains('\n') || data.contains('\r')) markSafExecutionDirty()
        return JSONObject().put("written", written).put("terminalId", id)
    }

    private fun localTerminalResize(body: JSONObject): JSONObject {
        val id = localTerminalId(body.optString("id", ""))
        val session = nativeTerminals[id] ?: throw IllegalArgumentException("Terminal session not found")
        require(!session.exited && session.ptyFd >= 0) { "Terminal is not running" }
        val cols = body.optInt("cols", 80).coerceIn(20, 300)
        val rows = body.optInt("rows", 24).coerceIn(5, 120)
        val rc = NativePty.resize(session.ptyFd, cols, rows)
        if (rc != 0) throw IllegalStateException("Terminal resize failed (errno=${-rc})")
        return JSONObject().put("resized", true).put("cols", cols).put("rows", rows)
    }

    private fun localTerminalRun(body: JSONObject): JSONObject {
        val command = body.optString("command", "").trim()
        require(command.isNotEmpty() && command.length <= 1000 && !command.contains('\u0000')) { "Command must contain 1–1000 characters" }
        val shell = body.optString("shell", "default").trim().lowercase()
        val firstToken = Regex("\"([^\"]*)\"|'([^']*)'|(\\S+)").find(command)?.let { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: m.value.trim('\"', '\'') } ?: ""
        if (shell in setOf("node", "nodejs") || firstToken in setOf("node", "nodejs")) return localNodeRun(JSONObject(body.toString()).put("command", command))
        val pythonInvocation = shell == "python" || shell == "python3" || shell == "python3.13" || Regex("^python(?:3(?:\\.13)?)?\\s+").containsMatchIn(command)
        if (pythonInvocation) {
            require(!body.optBoolean("background", false)) { "Python jobs currently run in the foreground; background Python sessions are not available yet" }
            val tokens = Regex("\"([^\"]*)\"|'([^']*)'|(\\S+)").findAll(command).map { m -> m.groupValues.firstOrNull { it.isNotEmpty() && it != m.value } ?: m.value.trim('"', '\'') }.filter { it.isNotEmpty() }.toList()
            require(tokens.isNotEmpty()) { "Provide a .py script path" }
            val startsWithInterpreter = tokens.first() in setOf("python", "python3", "python3.13")
            val scriptIndex = if (startsWithInterpreter) 1 else 0
            require(scriptIndex < tokens.size) { "Provide a .py script path" }
            val scriptPath = tokens[scriptIndex]
            require(scriptPath.endsWith(".py", true) && !scriptPath.startsWith("-")) { "Android Python terminal mode currently runs .py script files. Use /runtime/python/exec for inline source." }
            val args = org.json.JSONArray()
            tokens.drop(scriptIndex + 1).forEach { arg -> require(arg.length <= 1024); args.put(arg) }
            return localPythonRun(JSONObject().put("path", scriptPath).put("args", args)
                .put("cwd", body.optString("cwd", "")).put("timeout", body.optInt("timeout", body.optInt("timeout_seconds", 30))), true)
        }
        prepareExecutionWorkspace()
        val shellExecutable = androidShellExecutable(shell)
        val selectedShell = if (shell.isBlank() || shell == "default") "sh" else shell
        val cwdRaw = body.optString("cwd", "").ifBlank { "." }
        val cwd = safeFile(cwdRaw).canonicalFile
        require(cwd.isDirectory) { "Command working folder does not exist" }
        require(nativeTerminals.values.count { !it.exited } < 8) { "Android Local allows at most 8 active terminal processes" }
        if (!requestLocalApproval("Run Android shell command", "Folder: ${cwd.path}\n\n$ $command")) throw SecurityException("Command execution was denied or timed out")

        // Android 10+ blocks direct execve() of app-data files (W^X policy).
        // Start the Bionic-linked Bash through Android's system linker instead.
        val launchArgs = if (selectedShell == "bash")
            listOf("/system/bin/linker64", shellExecutable.absolutePath, "-c", command)
        else listOf(shellExecutable.absolutePath, "-c", command)
        val envEntries = terminalEnvEntries(body)
        val tools = AndroidNativeToolHome.ensure(this)
        markSafExecutionDirty()
        val process = ProcessBuilder(launchArgs)
            .directory(cwd)
            .redirectErrorStream(false)
            .apply {
                val workspaceToolBin = File(localRoot, ".codespace-tools/bin").absolutePath
                val childEnvironment = linkedMapOf(
                    "PATH" to (tools.bin.absolutePath + ":" + workspaceToolBin + ":/system/bin:/system/xbin:/apex/com.android.runtime/bin"),
                    "CODESPACE_TOOLS_HOME" to tools.home.absolutePath,
                    "CODESPACE_TOOLS_BIN" to tools.bin.absolutePath,
                    "HOME" to localRoot.absolutePath,
                    "TMPDIR" to cacheDir.absolutePath,
                    "PWD" to cwd.absolutePath,
                    "LANG" to "C.UTF-8"
                )
                envEntries.forEach { (key, value) -> childEnvironment[key] = value }
                AndroidChildProcessEnvironment.configure(this, childEnvironment)
            }
            .start()
        val id = "andterm_" + java.util.UUID.randomUUID().toString().replace("-", "").take(20)
        val session = NativeTerminalSession(id, command, cwd.absolutePath, process, shell = selectedShell,
            envKeys = envEntries.map { it.first }.sorted().joinToString(","))
        nativeTerminals[id] = session
        phase14TerminalRemember(session)
        val outReader = startTerminalReader(session, process.inputStream, "stdout")
        val errReader = startTerminalReader(session, process.errorStream, "stderr")
        trimNativeTerminals()

        if (body.optBoolean("background", false)) {
            Thread({
                try { val code = process.waitFor(); synchronized(session) { session.exited = true; session.exitCode = code }; phase14TerminalForget(id) }
                catch (_: InterruptedException) { Thread.currentThread().interrupt() }
                finally { try { outReader.join(1000) } catch (_: Exception) {}; try { errReader.join(1000) } catch (_: Exception) {} }
            }, "codespace-term-wait-${id.take(8)}").apply { isDaemon = true; start() }
            return JSONObject().put("background", true).put("terminalId", id)
                .put("output", terminalSnapshot(session, 0).optString("data"))
                .put("exited", session.exited).put("code", session.exitCode ?: JSONObject.NULL)
        }

        val timeoutSeconds = body.optInt("timeout", body.optInt("timeout_seconds", 60)).coerceIn(1, 600)
        val finished = try { process.waitFor(timeoutSeconds.toLong(), TimeUnit.SECONDS) } catch (e: InterruptedException) {
            process.destroy(); Thread.currentThread().interrupt(); throw java.util.concurrent.CancellationException("Command wait interrupted")
        }
        if (!finished) {
            process.destroy()
            if (!process.waitFor(1500, TimeUnit.MILLISECONDS)) process.destroyForcibly()
        }
        val code = if (finished) process.exitValue() else -1
        synchronized(session) { session.exited = true; session.exitCode = code }
        phase14TerminalForget(id)
        try { outReader.join(1500) } catch (_: Exception) {}
        try { errReader.join(1500) } catch (_: Exception) {}
        val stdout: String; val stderr: String
        synchronized(session) { stdout = session.stdout.toString(); stderr = session.stderr.toString() }
        val response = JSONObject().put("exitCode", code).put("stdout", stdout).put("stderr", stderr)
            .put("timedOut", !finished).put("terminalId", id)
        if (hasSafWorkspace()) {
            val sync = finishExecutionWorkspace()
            response.put("workspaceSync", sync)
            if (!sync.optBoolean("ok", false)) response.put("warning", "Command finished but SAF sync has conflicts; review workspaceSync.")
        }
        return response
    }

    private fun terminalSnapshot(session: NativeTerminalSession, requestedSince: Int): JSONObject {
        synchronized(session) {
            val since = requestedSince.coerceAtLeast(0)
            val absoluteNext = session.baseOffset + session.output.length
            val effective = since.coerceIn(session.baseOffset, absoluteNext)
            val localStart = (effective - session.baseOffset).coerceIn(0, session.output.length)
            return JSONObject().put("data", session.output.substring(localStart))
                .put("next", absoluteNext).put("baseOffset", session.baseOffset)
                .put("truncated", since < session.baseOffset)
                .put("exited", session.exited)
                .put("code", session.exitCode ?: JSONObject.NULL)
        }
    }

    private fun localTerminalRead(body: JSONObject): JSONObject {
        val rawId = body.optString("id", "")
        if (rawId.startsWith("andnode_")) return localNodeTerminalSnapshot(rawId, body.optInt("since", 0))
        val id = localTerminalId(rawId)
        val session = nativeTerminals[id] ?: throw IllegalArgumentException("Terminal session not found or app process restarted")
        return terminalSnapshot(session, body.optInt("since", 0))
    }

    private fun localTerminalStop(rawId: String): JSONObject {
        if (rawId.startsWith("andnode_")) return localNodeTerminalStop(rawId)
        val id = localTerminalId(rawId)
        val session = nativeTerminals[id] ?: throw IllegalArgumentException("Terminal session not found")
        if (!session.exited) {
            if (session.ptyFd >= 0 && session.ptyPid > 0) {
                try { NativePty.stop(session.ptyFd, session.ptyPid) } catch (_: Exception) {}
                session.ptyFd = -1
            } else {
                session.process?.let { process ->
                    process.destroy()
                    if (!process.waitFor(1200, TimeUnit.MILLISECONDS)) process.destroyForcibly()
                }
            }
            synchronized(session) { session.exited = true; session.exitCode = -1 }
            phase14TerminalForget(id)
        }
        return JSONObject().put("stopped", true).put("terminalId", id)
    }

    /** Phase 13: upstream-compatible `terminal_kill_process` behavior using the existing
     *  PTY/process implementation. The signal itself always requires explicit approval. */
    private fun localTerminalSignal(body: JSONObject): JSONObject {
        val rawId = body.optString("id", body.optString("session_id", ""))
        if (rawId.startsWith("andnode_")) throw UnsupportedOperationException("Node runner sessions use /opencode/run/cancel")
        val id = localTerminalId(rawId)
        val session = nativeTerminals[id] ?: throw IllegalArgumentException("Terminal session not found")
        val signal = body.optString("signal", "SIGTERM").trim().uppercase()
        require(signal in setOf("SIGINT", "SIGTERM", "SIGKILL", "CTRL+C")) { "Unsupported terminal signal: ${signal.take(24)}" }
        if (!requestLocalApproval("Signal Android terminal process", "Session: $id\nSignal: $signal\nCommand: ${session.command.take(200)}")) {
            throw SecurityException("Terminal signal was denied or timed out")
        }
        if (session.exited) return JSONObject().put("signaled", false).put("exited", true)
            .put("terminalId", id).put("exitCode", session.exitCode ?: JSONObject.NULL)
        val code: Int
        if (session.ptyFd >= 0 && session.ptyPid > 0) {
            code = NativePty.signal(session.ptyFd, session.ptyPid, signal)
        } else {
            val process = session.process ?: throw IllegalStateException("Terminal process is unavailable")
            if (signal == "SIGKILL") process.destroyForcibly() else process.destroy()
            code = if (process.waitFor(1500, TimeUnit.MILLISECONDS)) process.exitValue() else -1
        }
        if (code >= 0) synchronized(session) { session.exited = true; session.exitCode = code }
        return JSONObject().put("signaled", true).put("terminalId", id).put("session_id", id)
            .put("signal", signal).put("exitCode", if (code >= 0) code else JSONObject.NULL)
    }

    /** Phase 13: upstream-compatible `terminal_read_output` metadata without a new server. */
    private fun localTerminalInfo(body: JSONObject): JSONObject {
        val rawId = body.optString("id", body.optString("session_id", ""))
        if (rawId.startsWith("andnode_")) return localNodeTerminalSnapshot(rawId, body.optInt("since", 0))
        val id = localTerminalId(rawId)
        val session = nativeTerminals[id] ?: throw IllegalArgumentException("Terminal session not found")
        return synchronized(session) {
            val ansi = Regex("""\u001B\[[0-9;?]*[ -\/]*[@-~]""")
            val clean = session.output.toString().replace(ansi, "").takeLast(120_000)
            JSONObject().put("id", id).put("session_id", id)
                .put("title", if (session.ptyPid > 0) "Android Shell" else session.command.take(80))
                .put("cwd", session.cwd).put("working_directory", session.cwd)
                .put("last_command", session.command)
                .put("exited", session.exited).put("is_running", !session.exited)
                .put("isCommandRunning", !session.exited)
                .put("startedAt", session.startedAt).put("started_at_ms", session.startedAt)
                .put("code", session.exitCode ?: JSONObject.NULL).put("exit_code", session.exitCode ?: JSONObject.NULL)
                .put("output", clean).put("next", session.baseOffset + session.output.length)
                .put("truncated", session.output.length > 120_000)
                .put("pty", session.ptyPid > 0).put("pid", session.ptyPid)
                .put("shell", session.shell).put("cols", session.cols).put("rows", session.rows)
                .put("env", session.envKeys)
        }
    }

    private fun localTerminalList(): JSONObject {
        val rows = org.json.JSONArray()
        nativeTerminals.values.sortedByDescending { it.startedAt }.take(20).forEach { s ->
            synchronized(s) {
                rows.put(JSONObject().put("id", s.id).put("command", s.command)
                    .put("cwd", s.cwd).put("startedAt", s.startedAt)
                    .put("name", if (s.ptyPid > 0) "Android Shell" else s.command.take(80))
                    .put("exited", s.exited).put("code", s.exitCode ?: JSONObject.NULL)
                    .put("exitCode", s.exitCode ?: JSONObject.NULL)
                    .put("isCommandRunning", !s.exited)
                    .put("workingDirectory", s.cwd).put("lastCommand", s.command)
                    .put("pid", s.ptyPid).put("cols", s.cols).put("rows", s.rows).put("env", s.envKeys)
                    .put("pty", s.ptyPid > 0).put("shell", s.shell)
                    .put("next", s.baseOffset + s.output.length))
            }
        }
        val nodeRows = localNodeTerminalList()
        for (i in 0 until nodeRows.length()) rows.put(nodeRows.optJSONObject(i))
        val nativeDone = nativeTerminals.values.none { !it.exited }
        val nodeDone = (0 until nodeRows.length()).none { nodeRows.optJSONObject(it)?.optString("status") == "running" }
        syncExecutionWorkspaceWhenIdle(nativeDone, nodeDone)?.let { sync ->
            if (!sync.optBoolean("ok", false)) rows.put(JSONObject().put("type", "sync-conflict")
                .put("message", "SAF sync conflict: ${sync.optString("error", sync.optJSONArray("conflicts")?.toString().orEmpty())}"))
        }
        return JSONObject().put("terminals", rows)
    }

    /** Truthful sandbox capability report for Android Local. There is deliberately no
     *  unisolated "host process" fallback here: /run and terminal sessions are not sandboxes. */
    private fun localSandboxCapabilities(): JSONObject {
        fun unavailable(provider: String, reason: String): JSONObject =
            JSONObject().put("provider", provider).put("available", false).put("reason", reason)
        val providers = JSONObject()
            .put("docker", unavailable("docker", "Android Local has no Docker Engine, docker CLI, or /var/run/docker.sock."))
            .put("podman", unavailable("podman", "Podman is not installed; Android Local cannot run a container runtime."))
            .put("wasmtime", unavailable("wasmtime", "Wasmtime is not bundled with the Android app; WASI modules cannot be run locally."))
            .put("mock", unavailable("mock", "The test-only mock provider is disabled in Android Local."))
        val nodeVersion = localRuntimeStatus().optJSONObject("node")?.optString("version", "")
            ?.takeIf { it.isNotBlank() } ?: ""
        return JSONObject()
            .put("platform", "android")
            .put("architecture", Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown")
            .put("node", if (nodeVersion.isBlank()) JSONObject.NULL else nodeVersion)
            .put("hostMemoryMb", (Runtime.getRuntime().maxMemory() / (1024L * 1024L)).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            .put("hostCpus", Runtime.getRuntime().availableProcessors())
            .put("providers", providers)
            .put("profiles", 0)
            .put("maxConcurrent", 0)
            .put("activeSandboxes", 0)
            .put("autoSelection", JSONObject()
                .put("policy", "Capability-based; no isolated sandbox provider is available in Android Local")
                .put("noFallbackToHost", true)
                .put("mockProvider", "disabled"))
            .put("generatedAt", java.time.Instant.now().toString())
            .put("note", "Android Local can run commands in the app UID through /run and terminal sessions, but that is NOT an isolated sandbox. Use a Linux host with Docker or Podman, or select Free server for the backend's container sandbox engine.")
    }

    private fun localInstallLocation(): JSONObject {
        val apk = File(applicationInfo.sourceDir)
        val nodeRunner = File(applicationInfo.nativeLibraryDir, "libcodespace-node-runner.so")
        val sourceFiles = JSONObject()
            .put("agentServer", false)
            .put("appHtml", true)
            .put("packageManifest", false)
            .put("sourceFragments", false)
            .put("stylesheets", true)
            .put("desktopMain", false)
            .put("webBundle", true)
            .put("bundledNodeRuntime", nodeRunner.isFile)
        return JSONObject()
            .put("schemaVersion", 1)
            .put("ok", apk.isFile)
            .put("installType", "android-apk")
            .put("paths", JSONObject()
                .put("installRoot", apk.parentFile?.absolutePath ?: apk.absolutePath)
                .put("launcherExecutable", apk.absolutePath)
                .put("backendFile", JSONObject.NULL)
                .put("portableDirectory", JSONObject.NULL)
                .put("resourcesDirectory", filesDir.absolutePath)
                .put("bundledNodeRuntime", if (nodeRunner.isFile) nodeRunner.absolutePath else JSONObject.NULL))
            .put("source", JSONObject()
                .put("files", sourceFiles)
                .put("sourceTreePresent", false)
                .put("sourceTreeWritable", false)
                .put("note", "Android APK: the Web UI is bundled in assets and the bridge/backends run inside the app process. No editable server source tree is installed."))
            .put("access", JSONObject()
                .put("installRootExists", apk.isFile)
                .put("installRootWritable", false))
            .put("discovery", "Resolved from the active APK and app directories; no filesystem scan was performed.")
    }

    private fun localWorkflowDiagnostics(): JSONObject {
        val errorPattern = Regex("\\b(error|failed|failure|exception|traceback|ELIFECYCLE|ERR!|cannot find module|not found|syntaxerror|typeerror|referenceerror)\\b", RegexOption.IGNORE_CASE)
        val urlPattern = Regex("https?://(?:localhost|127\\.0\\.0\\.1|0\\.0\\.0\\.0|\\[::1\\])(?::\\d{2,5})?(?:/[^\\s\"'<>]*)?", RegexOption.IGNORE_CASE)
        val sessions = JSONArray()
        var running = 0
        var failed = 0
        var withUrls = 0
        nativeTerminals.values.sortedByDescending { it.startedAt }.take(30).forEach { s ->
            val output = synchronized(s) { (s.stdout.toString() + "\n" + s.stderr.toString()).takeLast(30_000) }
            val errorLines = output.lineSequence().filter { errorPattern.containsMatchIn(it) }
                .distinct().toList().takeLast(30)
            val urls = urlPattern.findAll(output).map { it.value.trimEnd(')', ',', '.', ';') }
                .distinct().take(20).toList()
            val code = s.exitCode
            val status = when {
                !s.exited -> "running"
                code != null && code != 0 -> "failed"
                errorLines.isNotEmpty() -> "failed"
                else -> "stopped"
            }
            val result = when {
                status == "failed" -> "error detected"
                urls.isNotEmpty() -> "dev server"
                status == "running" -> "running"
                else -> "completed"
            }
            if (status == "running") running++
            if (status == "failed") failed++
            if (urls.isNotEmpty()) withUrls++
            sessions.put(JSONObject()
                .put("id", s.id)
                .put("name", if (s.ptyPid > 0) "Android Shell" else s.command.take(80))
                .put("cwd", s.cwd)
                .put("command", s.command)
                .put("status", status)
                .put("result", result)
                .put("running", !s.exited)
                .put("exited", s.exited)
                .put("exitCode", code ?: JSONObject.NULL)
                .put("urls", JSONArray(urls))
                .put("outputTail", output.takeLast(5000))
                .put("errorLines", JSONArray(errorLines)))
        }
        localNodeTerminalList().let { rows ->
            for (i in 0 until rows.length()) {
                val r = rows.optJSONObject(i) ?: continue
                val exited = r.optBoolean("exited", false)
                val rawCode = r.opt("code")
                val code = if (rawCode == null || rawCode == JSONObject.NULL) null else (rawCode as? Number)?.toInt()
                val status = if (!exited) "running" else if (code != null && code != 0) "failed" else "stopped"
                if (status == "running") running++
                if (status == "failed") failed++
                sessions.put(JSONObject()
                    .put("id", r.optString("id", ""))
                    .put("name", r.optString("command", "node").take(80))
                    .put("cwd", r.optString("cwd", ""))
                    .put("command", r.optString("command", "node"))
                    .put("status", status)
                    .put("result", if (status == "failed") "error detected" else if (status == "running") "running" else "completed")
                    .put("running", !exited)
                    .put("exited", exited)
                    .put("exitCode", code ?: JSONObject.NULL)
                    .put("urls", JSONArray())
                    .put("outputTail", "")
                    .put("errorLines", JSONArray()))
            }
        }
        return JSONObject()
            .put("root", activeWorkspacePath())
            .put("counts", JSONObject().put("running", running).put("failed", failed).put("withUrls", withUrls))
            .put("sessions", sessions)
            .put("generatedAt", java.time.Instant.now().toString())
            .put("note", "Android Local diagnostics report native terminal sessions. Error lines and URLs are heuristic; review before using them.")
    }

    // Chaquopy-backed, bundled Python 3.13 runtime. Python code runs under the Android
    // app UID and is NOT a separate OS sandbox. We serialize execution because this is
    // one embedded interpreter, and require a native approval for every invocation.
    private fun localRuntimeStatus(): JSONObject {
        val python = JSONObject()
            .put("available", pythonReady)
            .put("implementation", if (pythonReady) "Chaquopy" else JSONObject.NULL)
            .put("version", if (pythonReady) "3.13" else JSONObject.NULL)
            .put("error", pythonStartupError ?: JSONObject.NULL)
            .put("executionAvailable", pythonReady)
            .put("requiresAppPrivateWorkspace", false)
            .put("workspaceExecutionMode", if (hasSafWorkspace()) "private-saf-mirror" else "direct")
            .put("supportsScriptFiles", pythonReady)
            .put("supportsPipInstall", false)
            .put("supportsPurePythonWheelInstall", true)
            .put("supportsDependencyResolution", true)
            .put("dependencyResolver", "bounded-pep440-stable-subset")
            .put("pythonPackageDirectory", File(localRoot, ".codespace-python/site-packages").absolutePath)
            .put("supportsPty", false)
            .put("executionBoundary", "Android app UID; not an OS-level project sandbox")
        val node = JSONObject()
            .put("available", BuildConfig.NODE_RUNTIME_INCLUDED)
            .put("implementation", "nodejs-mobile")
            .put("version", BuildConfig.NODE_RUNTIME_VERSION)
            .put("release", "v24.22.1-0")
            .put("flavor", "full")
            .put("inspectorApiIncluded", true)
            .put("inspectorCdpBridgeAvailable", true)
            .put("debuggerAdapterAvailable", true)
            .put("debuggerEditorIntegrated", true)
            .put("debuggerRuntimes", "Node.js Local (.js, .cjs, .mjs)")
            .put("debuggerAdapter", "Editor-integrated DAP-compatible UI over the local Node Inspector CDP transport")
            .put("debuggerAdapterProtocol", "Android Local editor-integrated DAP-compatible launch, breakpoints, stack, variables, evaluation and control over Node Inspector")
            .put("sqliteAvailable", true)
            .put("executionAvailable", BuildConfig.NODE_RUNTIME_INCLUDED)
            .put("requiresAppPrivateWorkspace", false)
            .put("workspaceExecutionMode", if (hasSafWorkspace()) "private-saf-mirror" else "direct")
            .put("supportsScriptFiles", true)
            .put("supportsInlineEval", true)
            .put("supportsNpmInstall", false)
            .put("supportsNpmRegistryInstall", BuildConfig.NODE_RUNTIME_INCLUDED)
            .put("supportsChildProcesses", File(applicationInfo.nativeLibraryDir, "libcodespace-node-runner.so").let { it.isFile && it.canExecute() })
            .put("supportsFork", File(applicationInfo.nativeLibraryDir, "libcodespace-node-runner.so").let { it.isFile && it.canExecute() })
            .put("supportsDetachedChildProcesses", false)
            .put("maxActiveChildProcessesPerNodeProcess", 8)
            .put("childProcessLifecycle", "non-detached children share the managed Node process group; Stop/timeout terminates the group")
            .put("childProcessExecutable", if (File(applicationInfo.nativeLibraryDir, "libcodespace-node-runner.so").let { it.isFile && it.canExecute() }) File(applicationInfo.nativeLibraryDir, "libcodespace-node-runner.so").absolutePath else JSONObject.NULL)
            .put("supportsPty", false)
            .put("maxSourceBytes", 512 * 1024)
            .put("maxOutputBytes", 1_500_000)
            .put("maxTimeoutSeconds", 600)
            .put("executionBoundary", "Separate Android service process, same app UID; not an OS-level project sandbox")
        return JSONObject().put("platform", "android").put("python", python).put("node", node)
            .put("languageServers", AndroidLanguageServerHost.list())
            .put("languageServerSupervisorAvailable", true)
            .put("languageServerNodeRunnerBundled", BuildConfig.NODE_RUNTIME_INCLUDED)
            .put("languageServerExecutablesBundled", false)
            .put("maxPythonSourceBytes", 512 * 1024).put("maxPythonOutputChars", 60_000)
            .put("maxPythonTimeoutSeconds", 120).put("pythonConcurrency", 1)
    }

    private fun localPythonRun(body: JSONObject, fromFile: Boolean): JSONObject {
        prepareExecutionWorkspace()
        if (!pythonReady) throw IllegalStateException("The bundled Python runtime did not start: ${pythonStartupError ?: "unknown startup error"}")

        val rawPath = body.optString("path", "").trim()
        val source: String
        val filename: String
        val defaultCwd: File
        if (fromFile) {
            require(rawPath.isNotEmpty()) { "Select a Python script path" }
            val script = safeFile(rawPath).canonicalFile
            require(script.isFile && script.extension.equals("py", true)) { "Python script must be an existing .py file in the Local workspace" }
            require(script.length() <= 512L * 1024L) { "Python script exceeds the 512 KB limit" }
            source = script.readText(Charsets.UTF_8)
            filename = script.absolutePath
            defaultCwd = script.parentFile ?: localRoot
        } else {
            source = body.optString("source", "")
            require(source.isNotBlank() && source.toByteArray(Charsets.UTF_8).size <= 512 * 1024) { "Python source must contain 1–512 KB" }
            filename = body.optString("filename", "<codespace-inline>").take(180)
            defaultCwd = localRoot
        }

        val cwdRaw = body.optString("cwd", "").ifBlank { defaultCwd.absolutePath }
        val cwd = safeFile(cwdRaw).canonicalFile
        require(cwd.isDirectory) { "Python working folder does not exist" }
        val args = body.optJSONArray("args") ?: org.json.JSONArray()
        require(args.length() <= 64) { "Python accepts at most 64 arguments" }
        for (i in 0 until args.length()) require(args.opt(i) is String && args.optString(i).length <= 1024) { "Python arguments must be strings of at most 1024 characters" }
        val timeoutSeconds = body.optInt("timeout", 30).coerceIn(1, 120)
        val action = if (fromFile) "Run Python script" else "Execute Python code"
        if (!requestLocalApproval(action, "${filename.take(180)}\nWorking folder: ${cwd.path}\nTimeout: ${timeoutSeconds}s\n\n${source.take(900)}")) {
            throw SecurityException("Python execution was denied or timed out")
        }

        val future = pythonExecutor.submit<String> {
            synchronized(pythonExecutionLock) {
                val runtime = Python.getInstance().getModule("codespace_runtime")
                runtime.callAttr("set_site_packages", File(localRoot, ".codespace-python/site-packages").absolutePath)
                runtime.callAttr("run", source, filename, cwd.absolutePath, args.toString(), timeoutSeconds, 60_000)
                    .toString()
            }
        }
        val result = try {
            JSONObject(future.get((timeoutSeconds + 8).toLong(), TimeUnit.SECONDS))
        } catch (e: java.util.concurrent.TimeoutException) {
            future.cancel(true)
            throw IllegalStateException("Python execution did not return before the host timeout. A native extension or blocking system call may not respond to the Python line timer.")
        } catch (e: java.util.concurrent.ExecutionException) {
            throw IllegalStateException("Python runtime failed: ${(e.cause?.message ?: e.message ?: "unknown error").take(1200)}")
        }
        result.put("filename", filename).put("cwd", cwd.absolutePath)
        if (hasSafWorkspace()) {
            val sync = finishExecutionWorkspace()
            result.put("workspaceSync", sync)
            if (!sync.optBoolean("ok", false)) result.put("warning", "Python completed, but some changes could not be synchronized to the SAF folder. Review workspaceSync.conflicts.")
        }
        return result
    }

    private val nodeSessionsRoot by lazy { File(filesDir, "node-runtime/sessions").apply { mkdirs() } }

    private fun nodeSessionId(raw: String): String {
        require(raw.matches(Regex("^andnode_[a-f0-9]{16}$"))) { "Invalid Node session ID" }
        return raw
    }

    private fun nodeSessionDir(id: String): File {
        val dir = File(nodeSessionsRoot, nodeSessionId(id)).canonicalFile
        require(dir.path.startsWith(nodeSessionsRoot.canonicalPath + File.separator)) { "Invalid Node session path" }
        return dir
    }

    private fun nodeStatusFile(id: String) = File(nodeSessionDir(id), "status.json")
    private fun nodeOutputFile(id: String) = File(nodeSessionDir(id), "output.log")
    private fun readNodeStatus(id: String): JSONObject {
        val f = nodeStatusFile(id)
        return try { if (f.isFile && f.length() <= 32_000) JSONObject(f.readText(Charsets.UTF_8)) else JSONObject() } catch (_: Exception) { JSONObject() }
    }

    private fun writeNodeStatus(id: String, value: JSONObject) {
        val f = nodeStatusFile(id); f.parentFile?.mkdirs(); val tmp = File(f.parentFile, "status.json.tmp")
        tmp.writeText(value.toString(), Charsets.UTF_8)
        if (f.exists()) f.delete()
        require(tmp.renameTo(f)) { "Could not persist Node session status" }
    }

    private fun splitNodeCommand(raw: String): List<String> {
        val out = mutableListOf<String>(); val token = StringBuilder(); var quote: Char? = null; var escaped = false
        for (ch in raw) {
            if (escaped) { token.append(ch); escaped = false; continue }
            if (ch == '\\' && quote != '\'') { escaped = true; continue }
            if (quote != null) { if (ch == quote) quote = null else token.append(ch); continue }
            if (ch == '\'' || ch == '"') { quote = ch; continue }
            if (ch.isWhitespace()) { if (token.isNotEmpty()) { out.add(token.toString()); token.setLength(0) }; continue }
            token.append(ch)
        }
        require(quote == null && !escaped) { "Unclosed quote or escape in Node command" }
        if (token.isNotEmpty()) out.add(token.toString())
        return out
    }

    private fun localNodeRun(body: JSONObject): JSONObject {
        prepareExecutionWorkspace()
        val command = body.optString("command", "").trim()
        val shell = body.optString("shell", "").trim().lowercase()
        var tokens = if (command.isNotBlank()) splitNodeCommand(command) else emptyList()
        if (tokens.firstOrNull() in setOf("node", "nodejs")) tokens = tokens.drop(1)
        else require(shell in setOf("node", "nodejs") || command.isBlank()) { "Use the Node.js runtime command or the /runtime/node/run endpoint" }

        var source = body.optString("source", "")
        var scriptPath = body.optString("path", "").trim()
        val extraArgs = mutableListOf<String>()
        if (tokens.isNotEmpty()) {
            when (tokens.first()) {
                "-v", "--version" -> return JSONObject().put("version", BuildConfig.NODE_RUNTIME_VERSION).put("stdout", "v${BuildConfig.NODE_RUNTIME_VERSION}\n").put("exitCode", 0)
                "-e", "--eval", "-p", "--print" -> {
                    require(tokens.size >= 2) { "Provide JavaScript source after ${tokens.first()}" }
                    source = tokens[1]
                    extraArgs.addAll(tokens.drop(2))
                }
                else -> {
                    require(!tokens.first().startsWith("-")) { "Only script files, --version, and -e/--eval are supported by the Android Node launcher" }
                    scriptPath = tokens.first()
                    extraArgs.addAll(tokens.drop(1))
                }
            }
        }
        if (source.isNotBlank()) require(source.toByteArray(Charsets.UTF_8).size <= 512 * 1024) { "Node inline source exceeds 512 KB" }
        if (scriptPath.isNotBlank()) {
            val script = safeFile(scriptPath).canonicalFile
            require(script.isFile && script.extension.lowercase() in setOf("js", "cjs", "mjs")) { "Node script must be an existing .js, .cjs or .mjs file in the Local workspace" }
            require(script.length() <= 8L * 1024L * 1024L) { "Node script exceeds 8 MB" }
            scriptPath = script.absolutePath
        }
        require(source.isNotBlank() || scriptPath.isNotBlank()) { "Provide a JavaScript script path or inline source" }
        val argsArray = body.optJSONArray("args")
        if (argsArray != null) for (i in 0 until argsArray.length()) extraArgs.add(argsArray.optString(i))
        require(extraArgs.size <= 64 && extraArgs.all { it.length <= 1024 && !it.contains('\u0000') }) { "Node accepts at most 64 arguments, each up to 1024 characters" }

        val defaultCwd = if (scriptPath.isNotBlank()) File(scriptPath).parentFile ?: localRoot else localRoot
        val cwd = safeFile(body.optString("cwd", "").ifBlank { defaultCwd.absolutePath }).canonicalFile
        require(cwd.isDirectory) { "Node working folder does not exist" }
        val timeoutSeconds = body.optInt("timeout", body.optInt("timeout_seconds", 60)).coerceIn(1, 600)
        val debug = body.optBoolean("debug", false)
        val background = body.optBoolean("background", false) || debug
        val debugPort = if (debug) java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { it.localPort } else 0
        val display = if (source.isNotBlank()) "node -e ${source.take(240)}" else "node ${scriptPath.removePrefix(localRoot.canonicalPath).trimStart('/') } ${extraArgs.joinToString(" ").take(200)}".trim()
        if (!requestLocalApproval(if (debug) "Run Node.js under debugger" else "Run Node.js code", "${display.take(500)}\nWorking folder: ${cwd.path}\nNode.js ${BuildConfig.NODE_RUNTIME_VERSION}; timeout ${timeoutSeconds}s${if (debug) "\nNode inspector: 127.0.0.1:$debugPort (paused at start)" else ""}")) throw SecurityException("Node.js execution was denied or timed out")

        val processName = "$packageName:node_runtime"
        val activityManager = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
        val nodeProcessAlive = activityManager.runningAppProcesses?.any { it.processName == processName } == true
        val sessionDirs = nodeSessionsRoot.listFiles()?.filter { it.isDirectory && it.name.matches(Regex("^andnode_[a-f0-9]{16}$")) } ?: emptyList()
        if (!nodeProcessAlive) {
            // Reconcile stale session flags after Android reclaimed the service
            // process while CodeSpace itself remained alive.
            sessionDirs.forEach { dir ->
                val old = readNodeStatus(dir.name)
                if (old.optString("status") == "running") {
                    writeNodeStatus(dir.name, JSONObject(old.toString()).put("status", "error")
                        .put("error", "Node runtime process ended before recording its exit status")
                        .put("endedAt", System.currentTimeMillis()))
                }
            }
        }
        val existingRun = sessionDirs.any { readNodeStatus(it.name).optString("status") == "running" }
        require(!nodeProcessAlive && !existingRun) { "Another Node.js session is still active. Stop or wait for it before starting another." }

        val id = "andnode_" + java.util.UUID.randomUUID().toString().replace("-", "").take(16)
        val dir = nodeSessionDir(id).apply { mkdirs() }
        val log = File(dir, "output.log")
        val status = File(dir, "status.json")
        val args = mutableListOf("node", "--max-old-space-size=384")
        if (debug) args.add("--inspect-brk=127.0.0.1:$debugPort")
        if (source.isNotBlank()) { args.add(if (tokens.firstOrNull() in setOf("-p", "--print")) "--print" else "--eval"); args.add(source); if (extraArgs.isNotEmpty()) { args.add("--"); args.addAll(extraArgs) } }
        else { args.add(scriptPath); args.addAll(extraArgs) }
        writeNodeStatus(id, JSONObject().put("id", id).put("command", display.take(1000)).put("cwd", cwd.absolutePath).put("status", "running").put("startedAt", System.currentTimeMillis()).put("pid", JSONObject.NULL).put("debugPort", if (debug) debugPort else JSONObject.NULL).put("debugPausedAtStart", debug))

        try {
            val intent = Intent(this, NodeRuntimeService::class.java).apply {
                action = NodeRuntimeService.ACTION_RUN
                putExtra(NodeRuntimeService.EXTRA_ID, id)
                putStringArrayListExtra(NodeRuntimeService.EXTRA_ARGS, ArrayList(args))
                putExtra(NodeRuntimeService.EXTRA_CWD, cwd.absolutePath)
                putExtra(NodeRuntimeService.EXTRA_LOG, log.absolutePath)
                putExtra(NodeRuntimeService.EXTRA_STATUS, status.absolutePath)
            }
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        } catch (e: Exception) {
            writeNodeStatus(id, JSONObject().put("id", id).put("status", "error").put("error", (e.message ?: "Could not start Node runtime service").take(1000)))
            throw IllegalStateException("Could not start the Android Node.js runtime: ${e.message}")
        }

        if (background) return JSONObject().put("background", true).put("terminalId", id).put("nodeVersion", BuildConfig.NODE_RUNTIME_VERSION).put("debug", debug).put("debugPort", if (debug) debugPort else JSONObject.NULL).put("debuggerEndpoint", if (debug) "127.0.0.1:$debugPort" else JSONObject.NULL)
        val deadline = System.currentTimeMillis() + timeoutSeconds * 1000L
        var state = readNodeStatus(id)
        while (state.optString("status") == "running" && System.currentTimeMillis() < deadline) {
            try { Thread.sleep(120) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); break }
            state = readNodeStatus(id)
        }
        val snapshot = localNodeTerminalSnapshot(id, 0)
        state = readNodeStatus(id)
        if (state.optString("status") == "running") {
            // Foreground timeout means stop the process; only explicit
            // background:true requests are allowed to outlive this call.
            localNodeTerminalStop(id)
            return JSONObject().put("background", false).put("terminalId", id)
                .put("nodeVersion", BuildConfig.NODE_RUNTIME_VERSION).put("timedOut", true)
                .put("exitCode", -1).put("stdout", snapshot.optString("data"))
                .put("stderr", "Node.js execution timed out and was stopped")
        }
        return JSONObject().put("exitCode", state.optInt("exitCode", if (state.optString("status") == "done") 0 else -1))
            .put("stdout", snapshot.optString("data")).put("stderr", "").put("terminalId", id)
            .put("nodeVersion", BuildConfig.NODE_RUNTIME_VERSION).put("timedOut", false)
    }

    private fun localNodeTerminalSnapshot(idRaw: String, requestedSince: Int): JSONObject {
        val id = nodeSessionId(idRaw); val outputFile = nodeOutputFile(id)
        val state = readNodeStatus(id)
        val total = if (outputFile.isFile) outputFile.length() else 0L
        val maxRead = 1_800_000L
        val base = (total - maxRead).coerceAtLeast(0L).toInt()
        val since = requestedSince.coerceAtLeast(0)
        val effective = since.coerceIn(base, total.toInt())
        val start = effective.toLong()
        val count = (total - start).coerceIn(0L, 200_000L).toInt()
        val bytes = ByteArray(count)
        if (count > 0 && outputFile.isFile) java.io.RandomAccessFile(outputFile, "r").use { raf -> raf.seek(start); raf.readFully(bytes) }
        var stateName = state.optString("status", "running")
        if (stateName == "running" && state.optLong("pid", 0L) > 0L) {
            val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
            val alive = am.runningAppProcesses?.any { it.processName == "$packageName:node_runtime" } == true
            if (!alive) {
                stateName = "error"
                state.put("status", "error").put("error", "Node runtime process ended before recording an exit status").put("endedAt", System.currentTimeMillis())
                writeNodeStatus(id, state)
            }
        }
        return JSONObject().put("data", String(bytes, Charsets.UTF_8)).put("next", total.toInt()).put("baseOffset", base)
            .put("truncated", since < base).put("exited", stateName != "running")
            .put("code", if (state.has("exitCode")) state.optInt("exitCode") else JSONObject.NULL)
            .put("status", stateName).put("error", state.opt("error") ?: JSONObject.NULL)
    }

    private fun localNodeTerminalStop(idRaw: String): JSONObject {
        val id = nodeSessionId(idRaw); val state = readNodeStatus(id)
        if (state.optString("status") == "running") {
            writeNodeStatus(id, JSONObject(state.toString()).put("status", "cancelled").put("endedAt", System.currentTimeMillis()).put("error", "Stopped by user"))
            val nodePid = state.optInt("pid", -1)
            val groupStopped = nodePid > 0 && runCatching { NativePty.stopProcessGroup(nodePid) == 0 }.getOrDefault(false)
            if (!groupStopped) {
                try { startService(Intent(this, NodeRuntimeService::class.java).setAction(NodeRuntimeService.ACTION_STOP)) } catch (_: Exception) {}
            }
        }
        return JSONObject().put("stopped", true).put("terminalId", id)
    }

    private fun localNodeTerminalList(): org.json.JSONArray {
        val rows = org.json.JSONArray()
        nodeSessionsRoot.listFiles()?.filter { it.isDirectory && it.name.matches(Regex("^andnode_[a-f0-9]{16}$")) }
            ?.sortedByDescending { it.lastModified() }?.take(20)?.forEach { dir ->
                val id = dir.name; val state = readNodeStatus(id)
                rows.put(JSONObject().put("id", id).put("command", state.optString("command", "node")).put("cwd", state.optString("cwd", ""))
                    .put("startedAt", state.optLong("startedAt", dir.lastModified())).put("exited", state.optString("status") != "running")
                    .put("status", state.optString("status", "unknown")).put("code", state.opt("exitCode") ?: JSONObject.NULL)
                    .put("next", if (nodeOutputFile(id).isFile) nodeOutputFile(id).length() else 0L))
            }
        return rows
    }

    private fun trimNativeTerminals() {
        val closed = nativeTerminals.values.filter { it.exited }.sortedByDescending { it.startedAt }
        closed.drop(12).forEach { nativeTerminals.remove(it.id) }
    }

    private fun runLocalCommand(command: String): String {
        val raw = command.trim()
        if (raw.isEmpty() || raw.length > 1000 || raw.any { it in ";&|<>`$\n\r" }) return "DENIED: unsupported command syntax"
        val args = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val op = args.firstOrNull() ?: return ""
        fun pathArg(i: Int): File = safeFile(args.getOrElse(i) { "." })
        return try {
            when (op) {
                "pwd" -> localRoot.absolutePath
                "whoami" -> "app_${applicationInfo.uid}"
                "date" -> java.util.Date().toString()
                "echo" -> args.drop(1).joinToString(" ").take(4000)
                "ls" -> (pathArg(1).listFiles()?.map { it.name + if (it.isDirectory) "/" else "" } ?: emptyList()).sorted().joinToString("\n")
                "cat" -> pathArg(1).let { if (it.isFile && it.length() <= 256_000) it.readText() else "DENIED: file missing or exceeds 256 KB" }
                "mkdir" -> { val rel = args.getOrElse(1) { "." }; if (!requestLocalApproval("Create folder", rel)) "DENIED: approval declined" else pathArg(1).let { if (it.mkdirs() || it.isDirectory) "created" else "mkdir failed" } }
                "touch" -> { val rel = args.getOrElse(1) { "" }; if (!requestLocalApproval("Create file", rel)) "DENIED: approval declined" else pathArg(1).let { it.parentFile?.mkdirs(); if (!it.exists()) it.createNewFile(); "touched" } }
                else -> "DENIED: $op is not enabled in the Local sandbox on Android"
            }
        } catch (e: Exception) { "Local sandbox error: ${e.message}" }
    }

    /**
     * Extension packages are executable third-party code. Their network, install, activation,
     * command and uninstall actions always require a fresh confirmation, even when the general
     * workspace permission mode is set to "all".
     */
    private fun requestExtensionApproval(action: String, details: String): Boolean {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            phase14RecordApproval(action, "DENIED_MAIN_THREAD")
            return false
        }
        val latch = java.util.concurrent.CountDownLatch(1)
        var approved = false
        runOnUiThread {
            try {
                android.app.AlertDialog.Builder(this)
                    .setTitle("VS Code extension permission")
                    .setMessage("Allow $action?\n\n${details.take(1200)}\n\nThis confirmation is always required for extension actions, regardless of the general permission mode.")
                    .setPositiveButton("Allow") { _, _ -> approved = true; latch.countDown() }
                    .setNegativeButton("Deny") { _, _ -> latch.countDown() }
                    .setOnCancelListener { latch.countDown() }
                    .show()
            } catch (_: Exception) {
                latch.countDown()
            }
        }
        val result = try { latch.await(30, TimeUnit.SECONDS) && approved } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        phase14RecordApproval(action, if (result) "ALLOWED_BY_USER" else "DENIED_OR_TIMEOUT")
        return result
    }

    private fun requestLocalApproval(action: String, path: String): Boolean {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            phase14RecordApproval(action, "DENIED_MAIN_THREAD")
            return false
        }

        // Honor the permission mode chosen in the Web UI. The native file APIs previously
        // ignored it and prompted on every single write, making Local mode painfully slow.
        // "all" auto-approves everything; "smart"/"auto" auto-approve routine edits inside
        // the selected workspace but still ask for destructive/external actions; "ask"
        // always prompts. This mirrors the Web UI's permission semantics.
        when (prefs.getString("uwb_perm_mode", "smart") ?: "smart") {
            "all" -> { phase14RecordApproval(action, "AUTO_ALLOW_ALL"); return true }
            "smart", "auto" -> {
                // Phase 24: only explicitly safe workspace edits are routine. Prefix matching
                // used to auto-allow "Create Git commit", "Create local SQLite database",
                // "Move or rename" and other sensitive actions without a dialog.
                val routine = action in setOf("Write file", "Write text file", "Write binary file", "Create file", "Create folder")
                if (routine) { phase14RecordApproval(action, "AUTO_ALLOW_ROUTINE"); return true }
            }
        }

        val latch = java.util.concurrent.CountDownLatch(1)
        var approved = false
        runOnUiThread {
            try {
                android.app.AlertDialog.Builder(this)
                    .setTitle("Local workspace permission")
                    .setMessage("Allow $action?\n\n${path.take(240)}")
                    .setPositiveButton("Allow") { _, _ -> approved = true; latch.countDown() }
                    .setNegativeButton("Deny") { _, _ -> latch.countDown() }
                    .setOnCancelListener { latch.countDown() }
                    .show()
            } catch (_: Exception) {
                latch.countDown()
            }
        }
        val result = try { latch.await(30, TimeUnit.SECONDS) && approved } catch (_: InterruptedException) { Thread.currentThread().interrupt(); false }
        phase14RecordApproval(action, if (result) "ALLOWED_BY_USER" else "DENIED_OR_TIMEOUT")
        return result
    }

    private fun activeWorkspacePath(): String = if (hasSafWorkspace()) "saf://workspace" else localRoot.canonicalPath
    private fun hasSafWorkspace(): Boolean = !prefs.getString("workspace_tree_uri", "").isNullOrBlank()

    /**
     * SINGLE canonical, validated workspace state shared by the chat, file tools and OpenCode CLI.
     * Returns the real POSIX path to use for a child process (device-storage path, SAF direct path,
     * or the managed SAF mirror path after a successful sync-in), plus the workspace identity,
     * permission status and an actionable error when the folder is missing/revoked/unavailable.
     */
    private fun activeWorkspaceState(): JSONObject {
        val treeUri = prefs.getString("workspace_tree_uri", "")?.takeIf { it.isNotBlank() }
        val deviceDir = prefs.getString("workspace_dir", "")?.takeIf { it.isNotBlank() }
        val kind = if (treeUri != null) "saf" else if (deviceDir != null) "device" else "app-private"

        // Validate permissions for the selected folder; a revoked grant is an actionable error.
        var permissionOk = true
        var permError = ""
        if (treeUri != null) {
            try {
                val u = android.net.Uri.parse(treeUri)
                permissionOk = contentResolver.persistedUriPermissions.any {
                    it.uri == u && it.isReadPermission && it.isWritePermission
                }
                if (!permissionOk) permError = "The selected folder's permission was revoked. Open Folder and select it again."
            } catch (_: Throwable) { permissionOk = false; permError = "The selected folder URI is invalid. Select it again." }
        } else if (deviceDir != null) {
            val f = File(deviceDir)
            permissionOk = f.isDirectory && f.canRead() && f.canWrite()
            if (!permissionOk) permError = "The selected folder is no longer available or writable. Select it again."
        }

        val resolved = AndroidOpenCodeWorkspace.resolve(this, treeUri, deviceDir)
        var posixPath: String? = resolved.posixPath
        var mirrored = false
        var syncError = ""
        if (permissionOk && resolved.mirror && treeUri != null) {
            // Wait for SAF mirror initialization/synchronization before exposing the path.
            val synced = AndroidOpenCodeWorkspace.syncIn(this, treeUri)
            if (synced.optBoolean("ok", false)) {
                posixPath = AndroidOpenCodeWorkspace.mirrorPath(this)
                mirrored = true
            } else {
                syncError = synced.optString("error", "Could not initialize the workspace mirror")
            }
        }

        val available = permissionOk && !posixPath.isNullOrBlank()
        val err = when {
            kind == "app-private" -> "No folder selected. Use File > Open Folder and choose a project folder."
            permError.isNotBlank() -> permError
            syncError.isNotBlank() -> syncError
            posixPath.isNullOrBlank() -> "The selected folder has no usable local path on this device."
            else -> ""
        }
        return JSONObject()
            .put("ok", true)
            .put("available", available)
            .put("kind", kind)
            .put("root", activeWorkspacePath())
            .put("workspaceId", workspaceIdentity())
            .put("posixPath", posixPath ?: JSONObject.NULL)
            .put("mirrored", mirrored)
            .put("permissionOk", permissionOk)
            .put("platform", "android")
            .put("error", err)
    }

    /** Stable identity for the currently selected Android folder UUID, for cross-referencing state. */
    private fun workspaceIdentity(): String {
        val raw = prefs.getString("workspace_tree_uri", "")?.takeIf { it.isNotBlank() }
            ?: prefs.getString("workspace_dir", "")?.takeIf { it.isNotBlank() }
            ?: return "app-private"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }
    // Cached so the JavaBridge thread never touches WebView/View methods (those must run on the UI thread).
    @Volatile private var lastBrowserUrl: String = ""
    @Volatile private var lastBrowserVisible: Boolean = false
    @Volatile private var browserLoading: Boolean = false
    @Volatile private var browserLoadGeneration: Long = 0L
    private fun browserPageOpen(): Boolean = lastBrowserUrl.isNotBlank() && lastBrowserUrl != "about:blank"
    private fun browserOverlayVisible(): Boolean = lastBrowserVisible
    /** Reads WebView titles/URLs on the UI thread; the JavaBridge thread must never touch them. */
    private fun browserTabsSnapshot(): JSONArray {
        val latch = CountDownLatch(1)
        val rows = JSONArray()
        runOnUiThread {
            try {
                browserTabs.forEachIndexed { i, web ->
                    rows.put(JSONObject().put("id", i.toString()).put("title", web.title ?: "New tab")
                        .put("url", if (i == activeTab) lastBrowserUrl.ifBlank { "about:blank" } else (web.url ?: "about:blank"))
                        .put("current", i == activeTab))
                }
            } catch (_: Exception) { } finally { latch.countDown() }
        }
        try { latch.await(3, TimeUnit.SECONDS) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        return rows
    }

    private var pendingStorageAccessPicker = false
    private var pendingStorageResumeDir: File? = null

    /**
     * Open the built-in device-storage folder browser. This deliberately avoids the system
     * DocumentsUI picker (which often starts on "Recent" and hides real storage folders).
     * Android 11+ requires the "All files access" special permission for this; the system
     * DocumentsUI picker remains available as a fallback.
     */
    private fun chooseWorkspaceFolder() {
        // Always show CodeSpace's folder-source chooser first. Do not jump straight into
        // Android DocumentsUI: the user can deliberately choose it with the System picker button.
        android.app.AlertDialog.Builder(this)
            .setTitle("Open workspace folder")
            .setMessage("Choose how you want to browse for your project folder.")
            .setPositiveButton("Browse device storage") { _, _ -> chooseWorkspaceFolderDevice() }
            .setNeutralButton("System picker") { _, _ -> chooseWorkspaceFolderSaf() }
            .setNegativeButton("Cancel") { _, _ -> notifyWorkspacePicked(false, "", "", "", cancelled = true) }
            .setOnCancelListener { notifyWorkspacePicked(false, "", "", "", cancelled = true) }
            .show()
    }

    private fun chooseWorkspaceFolderDevice() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            android.app.AlertDialog.Builder(this)
                .setTitle("Device storage access")
                .setMessage("To browse your phone storage directly, allow CodeSpace “All files access” on the next screen, then come back and pick a folder.\n\nYou can also choose the System picker from the previous screen.")
                .setPositiveButton("Allow access") { _, _ -> requestAllFilesAccess(Environment.getExternalStorageDirectory()) }
                .setNeutralButton("System picker") { _, _ -> pendingStorageAccessPicker = false; chooseWorkspaceFolderSaf() }
                .setNegativeButton("Cancel") { _, _ -> pendingStorageAccessPicker = false; notifyWorkspacePicked(false, "", "", "", cancelled = true) }
                .setOnCancelListener { pendingStorageAccessPicker = false; notifyWorkspacePicked(false, "", "", "", cancelled = true) }
                .show()
            return
        }
        showDeviceFolderPicker(Environment.getExternalStorageDirectory())
    }

    private fun requestAllFilesAccess(resumeAt: File?) {
        pendingStorageAccessPicker = true
        pendingStorageResumeDir = resumeAt
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            try { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } catch (_: Exception) {}
        }
    }

    override fun onResume() {
        super.onResume()
        if (::appWeb.isInitialized) runCatching { appWeb.onResume() }
        browserTabs.forEachIndexed { index, web ->
            if (index == activeTab) runCatching { web.onResume() }
            else runCatching { web.onPause() }
        }

        // Ensure UWB bridge is stopped in Local mode (cleanup from previous runs)
        if (!isRemoteMode() && uwbBridgeService?.isRunning() == true) {
            stopUWBBridge()
        }
        
        // Bind to UWB Bridge Service only in remote modes (Render/GitHub)
        // Local mode uses native file APIs, not the UWB WebSocket bridge
        if (!uwbServiceBound && isRemoteMode()) {
            val intent = Intent(this, UWBBridgeService::class.java)
            bindService(intent, uwbServiceConnection, Context.BIND_AUTO_CREATE)
        }
        startFirebaseHistoryAutoSync()
        if (pendingStorageAccessPicker && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pendingStorageAccessPicker = false
            if (Environment.isExternalStorageManager()) {
                val start = pendingStorageResumeDir?.takeIf { it.isDirectory } ?: Environment.getExternalStorageDirectory()
                pendingStorageResumeDir = null
                showDeviceFolderPicker(start)
            } else {
                pendingStorageResumeDir = null
                notifyWorkspacePicked(false, "", "", "", cancelled = true)
            }
        }
    }

    override fun onPause() {
        if (::appWeb.isInitialized) runCatching { appWeb.onPause() }
        browserTabs.forEach { web -> runCatching { web.onPause() } }
        super.onPause()
        // Don't unbind here - keep service running in background
    }

    private fun chooseWorkspaceFolderSaf() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            try { putExtra("android.provider.extra.INITIAL_URI", Uri.parse("content://com.android.externalstorage.documents/root/primary")) } catch (_: Exception) {}
        }
        try { startActivityForResult(intent, REQ_WORKSPACE_TREE) }
        catch (e: Exception) {
            status.text = "No system folder picker: ${e.message}"
            notifyWorkspacePicked(false, "", "", e.message ?: "No system folder picker")
        }
    }

    private fun shortStoragePath(dir: File): String =
        dir.absolutePath.replace("/storage/emulated/0", "Internal storage").replace("/storage/emulated/0/", "Internal storage/")

    private fun showDeviceFolderPicker(start: File) {
        fun render(dir: File) {
            val canonical = try { dir.canonicalFile } catch (_: Exception) { dir }
            val rawList = try { canonical.listFiles() } catch (_: Exception) { null }
            val blocked = rawList == null
            val children: List<File> = rawList
                ?.filter { it.isDirectory && !it.isHidden && !it.isSymbolicLinkCompat() }
                ?.sortedBy { it.name.lowercase() } ?: emptyList()
            val storageRoot = try { Environment.getExternalStorageDirectory().canonicalFile } catch (_: Exception) { null }
            val up = canonical.parentFile?.takeIf { storageRoot == null || canonical.absolutePath != storageRoot.absolutePath }
            val titles = ArrayList<String>()
            val actions = ArrayList<() -> Unit>()
            titles.add("✓  Use this folder"); actions.add { setWorkspaceFolder(canonical) }
            if (blocked) {
                titles.add("⚠  Allow “All files access” for CodeSpace"); actions.add { requestAllFilesAccess(canonical) }
            }
            if (up != null) {
                titles.add("⬆  Up: " + (up.name.ifBlank { up.absolutePath })); actions.add { render(up) }
            }
            children.take(400).forEach { child -> titles.add("▸  " + child.name); actions.add { render(child) } }
            android.app.AlertDialog.Builder(this)
                .setTitle(shortStoragePath(canonical) + if (blocked) "  ·  not readable" else "")
                .setItems(titles.toTypedArray()) { _, which -> actions.getOrNull(which)?.invoke() }
                .setNeutralButton("System picker") { _, _ -> chooseWorkspaceFolderSaf() }
                .setNegativeButton("Cancel") { _, _ -> notifyWorkspacePicked(false, "", "", "", cancelled = true) }
                .setOnCancelListener { notifyWorkspacePicked(false, "", "", "", cancelled = true) }
                .show()
        }
        render(start)
    }

    private fun setWorkspaceFolder(dir: File) {
        runOnUiThread {
            try {
                val canonical = dir.canonicalFile
                require(canonical.isDirectory) { "This is not a folder" }
                require(canonical.listFiles() != null) { "Android did not allow reading this folder. Grant “All files access” in Settings → Apps → CodeSpace → Special app access, then pick it again." }
                prefs.edit().putString("workspace_dir", canonical.path).remove("workspace_tree_uri").apply()
                val label = shortStoragePath(canonical)
                status.text = "Workspace: $label"
                CrashLog.write(this, "workspace", "picked device folder: ${canonical.path}")
                notifyWorkspacePicked(true, label, canonical.path, "")
                syncBridgeConfig(false)
            } catch (e: Exception) {
                status.text = "Could not use folder: ${e.message}"
                CrashLog.write(this, "workspace", "folder rejected: ${dir.path} — ${e.message}")
                notifyWorkspacePicked(false, "", "", e.message ?: "Could not use folder")
            }
        }
    }

    private fun notifyWorkspacePicked(ok: Boolean, name: String, path: String, error: String, cancelled: Boolean = false) {
        if (!::appWeb.isInitialized) return
        val detail = JSONObject().put("ok", ok).put("cancelled", cancelled)
            .put("path", path).put("name", name).put("error", error)
        appWeb.evaluateJavascript("window.dispatchEvent(new CustomEvent('codespace-native-workspace-picked',{detail:${JSONObject.quote(detail.toString())}}))", null)
    }

    private fun safRoot(): DocumentFile {
        val raw = prefs.getString("workspace_tree_uri", "") ?: ""
        require(raw.isNotBlank()) { "Choose a workspace folder first" }
        val uri = Uri.parse(raw)
        require(contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }) { "Workspace folder permission expired; choose it again" }
        return DocumentFile.fromTreeUri(this, uri) ?: throw IllegalStateException("Cannot open selected workspace folder")
    }

    private fun safRelative(path: String): String {
        val p = path.trim()
        if (p.isBlank() || p == "." || p == "saf://workspace") return ""
        val rel = if (p.startsWith("saf://workspace/")) p.removePrefix("saf://workspace/") else p.trimStart('/')
        val parts = rel.split('/')
        require(parts.size <= 64 && parts.all { it.isNotBlank() && it != "." && it != ".." && !it.contains('\\') && it.length <= 255 }) { "Invalid workspace path" }
        return parts.joinToString("/")
    }

    private fun safDocument(path: String): DocumentFile {
        var node = safRoot()
        val rel = safRelative(path)
        if (rel.isEmpty()) return node
        for (part in rel.split('/')) node = node.findFile(part) ?: throw IllegalArgumentException("Path not found: $path")
        return node
    }

    private fun safParentAndName(path: String): Pair<DocumentFile, String> {
        val rel = safRelative(path)
        require(rel.isNotEmpty()) { "Workspace root cannot be changed" }
        val parts = rel.split('/')
        var parent = safRoot()
        for (part in parts.dropLast(1)) parent = parent.findFile(part) ?: throw IllegalArgumentException("Parent folder not found")
        return parent to parts.last()
    }

    private fun safPath(doc: DocumentFile): String {
        val rootUri = prefs.getString("workspace_tree_uri", "") ?: ""
        if (doc.uri == Uri.parse(rootUri) || doc.parentFile == null) return "saf://workspace"
        // SAF document IDs are opaque; construct stable virtual paths from the selected tree's relative display names.
        val chain = mutableListOf<String>(); var current: DocumentFile? = doc
        val root = safRoot(); var guard = 0
        while (current != null && current.uri != root.uri && guard++ < 64) { chain.add(current.name ?: "item"); current = current.parentFile }
        return "saf://workspace/" + chain.asReversed().joinToString("/")
    }

    private fun safWorkspaceDirs(path: String): JSONObject {
        val dir = safDocument(path); require(dir.isDirectory) { "Folder not found" }
        val children = dir.listFiles().filter { it.isDirectory }.sortedBy { (it.name ?: "").lowercase() }
        val dirs = org.json.JSONArray(); children.take(500).forEach { dirs.put(it.name ?: "") }
        val parent = if (safRelative(path).isEmpty()) JSONObject.NULL else "saf://workspace/" + safRelative(path).substringBeforeLast('/', "")
        return JSONObject().put("path", safPath(dir)).put("sep", "/").put("parent", parent)
            .put("dirs", dirs).put("truncated", children.size > 500)
            .put("places", org.json.JSONArray().put(JSONObject().put("name", "Selected Android folder").put("path", "saf://workspace")))
            .put("recent", org.json.JSONArray().put("saf://workspace")).put("current", "saf://workspace")
    }

    private fun safFsList(path: String, recursive: Boolean): JSONObject {
        val dir = safDocument(path); require(dir.isDirectory) { "Folder not found" }
        val entries = org.json.JSONArray(); var count = 0
        fun walk(folder: DocumentFile, prefix: String) {
            folder.listFiles().sortedBy { (it.name ?: "").lowercase() }.forEach { child ->
                val name = child.name ?: return@forEach
                if (name in setOf(".git", "node_modules", ".gradle") || count >= 300) return@forEach
                val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                entries.put(rel + if (child.isDirectory) "/" else ""); count++
                if (recursive && child.isDirectory && count < 300) walk(child, rel)
            }
        }
        walk(dir, ""); return JSONObject().put("entries", entries)
    }

    private fun safFsStat(path: String): JSONObject {
        val doc = safDocument(path)
        require(doc.exists()) { "Path not found: $path" }
        return JSONObject().put("path", path).put("size", doc.length()).put("mtime", doc.lastModified())
            .put("isFile", doc.isFile).put("isDirectory", doc.isDirectory)
            .put("mode", if (doc.isDirectory) "0755" else "0644")
            .put("mimeType", if (doc.isDirectory) "inode/directory" else (contentResolver.getType(doc.uri) ?: "application/octet-stream"))
    }

    private fun safFsRead(path: String): JSONObject {
        val doc = safDocument(path); require(doc.isFile) { "File not found" }
        require((doc.length()) in 0..1_000_000L) { "File is larger than 1 MB" }
        val name = (doc.name ?: "").lowercase()
        require(!name.matches(Regex(".*\\.(png|jpe?g|gif|webp|pdf|zip|7z|exe|dll|so|apk|mp[34]|gguf|bin)$"))) { "Refusing to read a binary file" }
        val content = contentResolver.openInputStream(doc.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        return JSONObject().put("content", content)
    }

    private fun safFsWrite(path: String, content: String, base64: String = ""): JSONObject {
        require(!(content.isNotEmpty() && base64.isNotEmpty())) { "Send either text content or Base64 binary data, not both" }
        val bytes = if (base64.isNotEmpty()) {
            require(base64.length <= 11 * 1024 * 1024) { "Binary upload exceeds the 8 MB limit" }
            try { Base64.decode(base64, Base64.DEFAULT) } catch (_: IllegalArgumentException) { throw IllegalArgumentException("Invalid Base64 binary upload") }
        } else content.toByteArray(Charsets.UTF_8)
        require(bytes.size <= if (base64.isNotEmpty()) 8 * 1024 * 1024 else 1_000_000) { "Write exceeds the file size limit" }
        val (parent, name) = safParentAndName(path)
        if (!requestLocalApproval("Write ${if (base64.isNotEmpty()) "binary" else "text"} file", "$path (${bytes.size} bytes)")) throw SecurityException("Write permission denied")
        val existing = parent.findFile(name)
        if (existing != null) localHistoryPush(path, true, if (base64.isEmpty() && existing.isFile && existing.length() <= 400_000L) contentResolver.openInputStream(existing.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } else null) else localHistoryPush(path, false, null)
        val target = existing ?: parent.createFile("application/octet-stream", name) ?: throw IllegalStateException("Could not create file")
        require(target.isFile) { "Destination is not a file" }
        contentResolver.openOutputStream(target.uri, "wt")?.use { it.write(bytes) } ?: throw IllegalStateException("Could not open file for writing")
        return JSONObject().put("bytes", bytes.size).put("binary", base64.isNotEmpty())
    }

    private fun safFsMkdir(path: String): JSONObject {
        val (parent, name) = safParentAndName(path)
        if (!requestLocalApproval("Create folder", path)) throw SecurityException("Folder creation denied")
        require(parent.findFile(name) == null) { "Folder already exists" }
        require(parent.createDirectory(name) != null) { "Could not create folder" }
        return JSONObject().put("created", true)
    }

    private fun safFsDelete(path: String, recursive: Boolean, ignoreIfNotExists: Boolean = false, lspResource: Boolean = false): JSONObject {
        val rel = safRelative(path)
        require(rel.isNotEmpty()) { "Cannot delete workspace root" }
        if (lspResource) require(!WorkspaceTransaction.isGitInternal(rel)) { "Refusing to delete Git internals: $rel" }
        val (parent, name) = safParentAndName(rel)
        val doc = parent.findFile(name)
        if (doc == null) {
            if (ignoreIfNotExists) return JSONObject().put("deleted", false).put("ignored", true)
            throw IllegalArgumentException("Path not found: $path")
        }
        require(doc.uri != safRoot().uri) { "Cannot delete workspace root" }
        if (doc.isDirectory && !recursive) require(doc.listFiles().isEmpty()) { "Folder is not empty" }
        if (!requestLocalApproval("Delete ${if (doc.isDirectory) "folder" else "file"}", rel)) throw SecurityException("Delete denied")
        if (doc.isFile && doc.length() <= 400_000L) localHistoryPush(rel, true, contentResolver.openInputStream(doc.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() })
        require(doc.delete()) { "Could not delete selected item" }; return JSONObject().put("deleted", true)
    }

    private fun safFsRename(path: String, to: String, ignoreIfExists: Boolean = false, lspResource: Boolean = false): JSONObject {
        val fromRel = safRelative(path); val toRel = safRelative(to)
        require(fromRel.isNotEmpty() && toRel.isNotEmpty()) { "Cannot rename the workspace root" }
        if (lspResource) require(!WorkspaceTransaction.isGitInternal(fromRel) && !WorkspaceTransaction.isGitInternal(toRel)) { "Refusing to rename Git internals" }
        val source = safDocument(fromRel); require(source.uri != safRoot().uri) { "Cannot rename workspace root" }
        val (parent, name) = safParentAndName(toRel)
        val existing = parent.findFile(name)
        if (existing != null) {
            if (ignoreIfExists) return JSONObject().put("renamed", false).put("ignored", true)
            throw IllegalArgumentException("Destination already exists")
        }
        if (source.isDirectory) {
            require(!toRel.startsWith("$fromRel/")) { "Cannot move a folder into itself or one of its descendants" }
        }
        if (!requestLocalApproval("Move or rename", "$fromRel → $toRel")) throw SecurityException("Rename denied")
        if (source.parentFile?.uri == parent.uri) {
            require(source.renameTo(name)) { "Provider does not support rename for this item" }
            return JSONObject().put("renamed", true).put("moved", false)
        }
        // SAF providers do not consistently implement DocumentsContract.moveDocument().
        // Cross-folder moves therefore use bounded copy + verification, then source deletion.
        // If copying fails, only newly created destination documents are rolled back.
        val created = mutableListOf<DocumentFile>()
        val sourceSnapshot = mutableListOf<Pair<DocumentFile, String?>>()
        var copiedEntries = 0
        var copiedBytes = 0L
        var verifiedTotalBytes = 0L
        fun listSafMoveChildren(folder: DocumentFile): List<DocumentFile> {
            val treeUri = Uri.parse(prefs.getString("workspace_tree_uri", "") ?: "")
            val parentId = DocumentsContract.getDocumentId(folder.uri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
            )
            val cursor = contentResolver.query(childrenUri, projection, null, null, null)
                ?: throw IllegalStateException("SAF provider returned no child cursor during move")
            val children = mutableListOf<DocumentFile>()
            val seenIds = HashSet<String>()
            val seenNames = HashSet<String>()
            cursor.use { rows ->
                val idIndex = rows.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIndex = rows.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                require(idIndex >= 0 && nameIndex >= 0) { "SAF provider omitted required move columns" }
                while (rows.moveToNext()) {
                    require(copiedEntries + children.size < 20_000) { "Move exceeds the 20,000-entry limit" }
                    val documentId = rows.getString(idIndex)
                        ?: throw IllegalStateException("SAF provider returned a child without a document ID")
                    val displayName = rows.getString(nameIndex).orEmpty()
                    require(displayName.isNotBlank() && displayName !in setOf(".", "..") &&
                        !displayName.contains('/') && !displayName.contains('\\')) {
                        "SAF provider returned an unsafe child name"
                    }
                    require(seenIds.add(documentId) && seenNames.add(displayName)) {
                        "SAF provider returned duplicate child IDs or names"
                    }
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
                    val child = DocumentFile.fromSingleUri(this@MainActivity, childUri)
                        ?: throw IllegalStateException("Could not open SAF child during move: $displayName")
                    require(child.name == displayName) { "SAF provider returned an inconsistent child name" }
                    children.add(child)
                }
            }
            return children
        }
        fun copyNode(from: DocumentFile, toParent: DocumentFile, childName: String, depth: Int): DocumentFile {
            require(depth <= 64) { "Move exceeds the 64-directory depth limit" }
            copiedEntries++
            require(copiedEntries <= 20_000) { "Move exceeds the 20,000-entry limit" }
            val target = if (from.isDirectory) {
                toParent.createDirectory(childName)
            } else {
                require(from.isFile) { "Unsupported SAF document type: $childName" }
                val mime = contentResolver.getType(from.uri)?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
                toParent.createFile(mime, childName)
            } ?: throw IllegalStateException("SAF provider could not create destination: $childName")
            created.add(target)
            require(target.name == childName && target.isDirectory == from.isDirectory) {
                "SAF provider changed the destination name or type for: $childName"
            }
            if (from.isDirectory) {
                val children = listSafMoveChildren(from)
                sourceSnapshot.add(from to null)
                for (child in children) {
                    val childNameActual = child.name ?: throw IllegalStateException("SAF provider returned an unnamed child")
                    require(childNameActual.isNotBlank() && childNameActual !in setOf(".", "..") && !childNameActual.contains('/') && !childNameActual.contains('\\')) {
                        "SAF provider returned an unsafe child name"
                    }
                    copyNode(child, target, childNameActual, depth + 1)
                }
            } else {
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                var fileBytes = 0L
                val input = contentResolver.openInputStream(from.uri)
                    ?: throw IllegalStateException("Cannot read SAF source: $childName")
                input.use { src ->
                    val output = contentResolver.openOutputStream(target.uri, "wt")
                        ?: throw IllegalStateException("Cannot write SAF destination: $childName")
                    output.use { dst ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val count = src.read(buffer)
                            if (count < 0) break
                            fileBytes += count
                            copiedBytes += count
                            require(fileBytes <= 64L * 1024L * 1024L) { "Move file exceeds the 64 MB per-file limit: $childName" }
                            require(copiedBytes <= 1024L * 1024L * 1024L) { "Move exceeds the 1 GB total data limit" }
                            digest.update(buffer, 0, count)
                            dst.write(buffer, 0, count)
                        }
                        dst.flush()
                    }
                }
                val expected = digest.digest()
                sourceSnapshot.add(from to expected.joinToString("") { "%02x".format(it) })
                val verify = java.security.MessageDigest.getInstance("SHA-256")
                var verifiedBytes = 0L
                val checkInput = contentResolver.openInputStream(target.uri)
                    ?: throw IllegalStateException("Cannot verify SAF destination: $childName")
                checkInput.use { stream ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        verifiedBytes += count
                        verifiedTotalBytes += count
                        require(verifiedBytes <= 64L * 1024L * 1024L) { "SAF destination verification exceeded the 64 MB file limit" }
                        require(verifiedTotalBytes <= 1024L * 1024L * 1024L) { "SAF destination verification exceeded the 1 GB total limit" }
                        verify.update(buffer, 0, count)
                    }
                }
                require(verifiedBytes == fileBytes) { "SAF destination size changed during verification: $childName" }
                require(java.security.MessageDigest.isEqual(expected, verify.digest())) {
                    "SAF copy verification failed: $childName"
                }
            }
            return target
        }
        val destination = try {
            copyNode(source, parent, name, 0)
        } catch (failure: Throwable) {
            created.asReversed().forEach { runCatching { it.delete() } }
            throw IllegalStateException("Cross-folder SAF move failed; source was preserved. ${failure.message ?: failure.javaClass.simpleName}", failure)
        }
        // Recheck each source file immediately before deleting it. Directories are removed
        // only when empty, so files added concurrently after enumeration are never deleted.
        // SAF has no compare-and-delete primitive; the provider's delete operation is the
        // final boundary after this immediate hash check.
        try {
            var recheckedBytes = 0L
            for ((node, expectedHash) in sourceSnapshot.asReversed()) {
                if (node.isDirectory) {
                    require(listSafMoveChildren(node).isEmpty()) {
                        "Source folder changed during move; new or remaining items were preserved"
                    }
                } else {
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                    val input = contentResolver.openInputStream(node.uri)
                        ?: throw IllegalStateException("Cannot recheck source before cleanup")
                    input.use { stream ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val count = stream.read(buffer)
                            if (count < 0) break
                            recheckedBytes += count
                            require(recheckedBytes <= 1024L * 1024L * 1024L) { "Source changed beyond the 1 GB move limit; source preserved" }
                            digest.update(buffer, 0, count)
                        }
                    }
                    val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
                    require(actualHash == expectedHash) {
                        "Source file changed during move; verified destination copy retained and source preserved"
                    }
                }
                require(node.delete()) {
                    "Destination was copied and verified, but source cleanup failed; both copies may remain"
                }
            }
        } catch (failure: Throwable) {
            throw IllegalStateException(
                "Destination copy was verified, but the original could not be fully removed. Check both locations before retrying. ${failure.message ?: "Provider deletion failed"}",
                failure
            )
        }
        return JSONObject().put("renamed", true).put("moved", true)
            .put("copiedEntries", copiedEntries).put("copiedBytes", copiedBytes)
            .put("destination", safPath(destination))
    }

    private fun safFsSearch(path: String, query: String): JSONObject {
        val q = query.trim().lowercase(); require(q.isNotEmpty() && q.length <= 200) { "Invalid search query" }
        val results = org.json.JSONArray(); var scanned = 0
        fun walk(dir: DocumentFile, prefix: String) {
            dir.listFiles().forEach { child ->
                val name = child.name ?: return@forEach
                if (name in setOf(".git", "node_modules", ".gradle", ".agent")) return@forEach
                if (child.isDirectory) walk(child, if (prefix.isEmpty()) name else "$prefix/$name")
                else if (child.isFile && child.length() <= 1_000_000L && ++scanned <= 400 && !name.lowercase().matches(Regex(".*\\.(png|jpe?g|gif|webp|pdf|zip|7z|exe|dll|so|apk|mp[34]|gguf|bin)$"))) {
                    val lines = try { contentResolver.openInputStream(child.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readLines() } ?: emptyList() } catch (_: Exception) { emptyList() }
                    lines.forEachIndexed { i, line -> if (results.length() < 60 && line.lowercase().contains(q)) results.put("${if (prefix.isEmpty()) name else "$prefix/$name"}:${i+1}: ${line.trim().take(200)}") }
                }
                if (results.length() >= 60 || scanned > 400) return
            }
        }
        walk(safDocument(path), ""); return JSONObject().put("matches", results)
    }

    /**
     * Start the UWB bridge service for the current SAF workspace.
     * This allows remote AI agents to access the Android folder via WebSocket.
     * Only starts in remote modes (Render/GitHub), not Local mode.
     */
    private fun startUWBBridgeForCurrentWorkspace() {
        if (!hasSafWorkspace()) return
        if (uwbBridgeService == null) return
        if (!isRemoteMode()) return // Don't start bridge in Local mode

        val uriString = prefs.getString("workspace_tree_uri", "") ?: return
        val intent = Intent(this, UWBBridgeService::class.java).apply {
            action = UWBBridgeService.ACTION_START
            putExtra(UWBBridgeService.EXTRA_WORKSPACE_URI, uriString)
            putExtra(UWBBridgeService.EXTRA_PORT, 8080)
        }
        try {
            startForegroundService(intent)
        } catch (e: Exception) {
            Log.w("MainActivity", "Failed to start UWB bridge service", e)
        }
    }

    private fun getLocalIpAddress(): String {
        try {
            for (iface in java.net.NetworkInterface.getNetworkInterfaces()) {
                for (addr in iface.inetAddresses) {
                    if (!addr.isLoopbackAddress && addr is java.net.Inet4Address) {
                        return addr.hostAddress
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("MainActivity", "Failed to get local IP", e)
        }
        return "127.0.0.1"
    }

    private fun applySandboxMode(index: Int, syncSpinner: Boolean = true, reload: Boolean = true): Boolean {
        val idx = index.coerceIn(0, sandboxModes.lastIndex)
        if (idx == 1 && !renderConfigured) return false
        if (idx == 2 && !githubConfigured) return false
        
        val previousMode = prefs.getInt("sandbox_mode", 0).coerceIn(0, sandboxModes.lastIndex)
        prefs.edit().putInt("sandbox_mode", idx).apply()
        
        if (syncSpinner && ::sandbox.isInitialized) {
            syncingSandboxSpinner = true
            sandbox.setSelection(idx)
            syncingSandboxSpinner = false
        }
        if (::status.isInitialized) status.text = if (idx == 0) "Sandbox: Local" else "Sandbox: ${sandboxModes[idx]} · remote"
        
        // Update UWB bridge based on new mode
        updateUWBBridgeForMode(idx, previousMode)
        
        syncBridgeConfig(reload)
        return true
    }

    /** Start or stop UWB bridge based on sandbox mode */
    private fun updateUWBBridgeForMode(newMode: Int, previousMode: Int) {
        val wasRemote = previousMode == 1 || previousMode == 2
        val nowRemote = newMode == 1 || newMode == 2

        if (wasRemote && !nowRemote) {
            // Switching from remote to Local: stop UWB bridge
            stopUWBBridge()
        } else if (!wasRemote && nowRemote) {
            // Switching from Local to remote: start UWB bridge if SAF workspace exists
            if (hasSafWorkspace() && uwbServiceBound && uwbBridgeService != null) {
                startUWBBridgeForCurrentWorkspace()
            } else if (hasSafWorkspace() && !uwbServiceBound) {
                // Bind service first, it will auto-start on connection
                val intent = Intent(this, UWBBridgeService::class.java)
                bindService(intent, uwbServiceConnection, Context.BIND_AUTO_CREATE)
            }
        }
        // If staying in remote mode, bridge stays as-is
    }

    /** Stop the UWB bridge service */
    private fun stopUWBBridge() {
        if (uwbBridgeService != null) {
            val intent = Intent(this, UWBBridgeService::class.java).apply {
                action = UWBBridgeService.ACTION_STOP
            }
            startService(intent)
        }
    }

    private fun restoreModeAfterRemoteTest(previousMode: Int) {
        // A failed test disables the candidate's verified flag. Keep the last working
        // provider if it is still valid; otherwise fall back to Local instead of a blank bridge.
        val fallback = when {
            previousMode == 1 && renderConfigured -> 1
            previousMode == 2 && githubConfigured -> 2
            else -> 0
        }
        applySandboxMode(fallback, syncSpinner = true, reload = true)
    }

    private fun openProviderDialogSoon(index: Int) {
        val anchor: View? = if (::root.isInitialized) root else null
        val open = {
            when (index.coerceIn(0, sandboxModes.lastIndex)) {
                1 -> configureRender()
                2 -> configureGithub()
            }
        }
        // A Spinner or a WebView <select> is still dismissing when this is requested.
        // Let that popup close before showing the AlertDialog, otherwise Android can
        // immediately dismiss the new dialog on some devices.
        if (anchor != null) {
            anchor.postDelayed({ if (!isFinishing && !isDestroyed) open() }, 180)
        } else {
            runOnUiThread { if (!isFinishing && !isDestroyed) open() }
        }
    }

    private fun openRenderDialogSoon() = openProviderDialogSoon(1)
    private fun openGithubDialogSoon() = openProviderDialogSoon(2)

    private fun configureRender() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
        val urlInput = EditText(this).apply { hint = "https://your-service.onrender.com"; setSingleLine(true); setText(renderBase) }
        val tokenInput = EditText(this).apply { hint = "CODESPACE_API_TOKEN"; setSingleLine(true); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD; setText(renderToken) }
        val error = TextView(this).apply { setTextColor(0xFFFF8A80.toInt()); textSize = 12f; setPadding(0, 8, 0, 0) }
        panel.addView(urlInput); panel.addView(tokenInput); panel.addView(error)
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Render Agent Server")
            .setMessage("Use your existing Render Agent Server URL and API token. The token is CODESPACE_API_TOKEN from Render and is stored in app-private preferences.")
            .setView(panel)
            .setPositiveButton("Save and test", null)
            .setNeutralButton("Clear") { _, _ ->
                prefs.edit().remove("render_url").remove("render_token").remove("render_verified").apply()
                if (prefs.getInt("sandbox_mode", 0) == 1) applySandboxMode(0, reload = true) else syncBridgeConfig(false)
                status.text = "Render configuration cleared"
            }.setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = urlInput.text.toString().trim().trimEnd('/')
                val token = tokenInput.text.toString().trim()
                val parsed = try { Uri.parse(value) } catch (_: Exception) { null }
                if (!value.startsWith("https://") || parsed?.host.isNullOrBlank()) {
                    error.text = "Enter a valid HTTPS URL"; return@setOnClickListener
                }
                if (token.isBlank()) {
                    error.text = "Enter the CODESPACE_API_TOKEN value"; return@setOnClickListener
                }
                error.text = ""
                dialog.dismiss()
                val previousMode = prefs.getInt("sandbox_mode", 0).coerceIn(0, sandboxModes.lastIndex)
                // Save the candidate credentials, but keep the current sandbox active until
                // /info succeeds. This avoids reloading the IDE into a broken Render bridge.
                prefs.edit().putString("render_url", value).putString("render_token", token).putBoolean("render_verified", false).apply()
                status.text = "Testing Render connection (cold start can take up to 60 s)…"
                executor.execute {
                    val result = try { renderRequest("/info", "{}") } catch (e: Exception) { "Connection failed: ${e.message}" }
                    val connected = try { JSONObject(result).optString("root").isNotBlank() } catch (_: Exception) { false }
                    runOnUiThread {
                        if (connected) {
                            prefs.edit().putBoolean("render_verified", true).apply()
                            applySandboxMode(1, syncSpinner = true, reload = true)
                            status.text = "Render connected"
                        } else {
                            prefs.edit().putBoolean("render_verified", false).apply()
                            restoreModeAfterRemoteTest(previousMode)
                            status.text = result.take(220)
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    private fun configureGithub() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
        val urlInput = EditText(this).apply { hint = "https://your-codespace-8787.app.github.dev"; setSingleLine(true); setText(githubBase) }
        val tokenInput = EditText(this).apply { hint = "CODESPACE_API_TOKEN"; setSingleLine(true); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD; setText(githubToken) }
        val error = TextView(this).apply { setTextColor(0xFFFF8A80.toInt()); textSize = 12f; setPadding(0, 8, 0, 0) }
        panel.addView(urlInput); panel.addView(tokenInput); panel.addView(error)
        val dialog = android.app.AlertDialog.Builder(this).setTitle("GitHub Codespace Agent Server")
            .setMessage("Run the CodeSpace agent server inside a GitHub Codespace on port 8787, set that port to Public, then paste the forwarded https://…-8787.app.github.dev URL and its CODESPACE_API_TOKEN. Enable the Docker-in-Docker devcontainer feature if you want real container sandboxes. Render remains available as a separate option.")
            .setView(panel)
            .setPositiveButton("Save and test", null)
            .setNeutralButton("Clear") { _, _ ->
                prefs.edit().remove("github_url").remove("github_token").remove("github_verified").apply()
                if (prefs.getInt("sandbox_mode", 0) == 2) applySandboxMode(0, reload = true) else syncBridgeConfig(false)
                status.text = "GitHub Codespace configuration cleared"
            }.setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = urlInput.text.toString().trim().trimEnd('/')
                val token = tokenInput.text.toString().trim()
                val parsed = try { Uri.parse(value) } catch (_: Exception) { null }
                if (!value.startsWith("https://") || parsed?.host.isNullOrBlank()) {
                    error.text = "Enter the public HTTPS port URL from the Codespace Ports panel"; return@setOnClickListener
                }
                if (token.isBlank()) {
                    error.text = "Enter the CODESPACE_API_TOKEN value"; return@setOnClickListener
                }
                error.text = ""
                dialog.dismiss()
                val previousMode = prefs.getInt("sandbox_mode", 0).coerceIn(0, sandboxModes.lastIndex)
                prefs.edit().putString("github_url", value).putString("github_token", token).putBoolean("github_verified", false).apply()
                status.text = "Testing GitHub Codespace connection…"
                executor.execute {
                    val result = try { githubRequest("/info", "{}") } catch (e: Exception) { "Connection failed: ${e.message}" }
                    val connected = try { JSONObject(result).optString("root").isNotBlank() } catch (_: Exception) { false }
                    runOnUiThread {
                        if (connected) {
                            prefs.edit().putBoolean("github_verified", true).apply()
                            applySandboxMode(2, syncSpinner = true, reload = true)
                            status.text = "GitHub Codespace connected"
                        } else {
                            prefs.edit().putBoolean("github_verified", false).apply()
                            restoreModeAfterRemoteTest(previousMode)
                            status.text = result.take(220)
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    private fun syncBridgeConfig(reload: Boolean) {
        if (!::appWeb.isInitialized) return
        val mode = prefs.getInt("sandbox_mode", 0).coerceIn(0, sandboxModes.lastIndex)
        // Never hand the WebView a blank bridge: a remote provider needs both a URL and a token.
        // A verified flag can become false after a failed connection test without changing the
        // saved URL/token, so the configured getters are the source of truth here.
        val remote: Pair<String, String>? = when (mode) {
            1 -> if (renderConfigured) renderBase to renderToken else null
            2 -> if (githubConfigured) githubBase to githubToken else null
            else -> null
        }
        val url = remote?.first ?: "codespace-native://local"
        val token = remote?.second ?: "android-local-native"
        val config = JSONObject().put("bridgeUrl", url).put("bridgeToken", token)
        val js = "(function(){try{localStorage.setItem('agent3.local',JSON.stringify($config));}catch(e){} })();"
        appWeb.evaluateJavascript(js) {
            if (reload) appWeb.reload()
        }
    }

    private fun remoteRequest(base: String, token: String, path: String, body: String): String {
        require(path.matches(Regex("^/(info|workspace/dirs|fs/list|fs/read|tools/installed)$"))) { "Endpoint is not allowed in connection test" }
        require(base.startsWith("https://") && token.isNotBlank()) { "Remote provider is not configured" }
        val conn = (URL(base + path).openConnection() as HttpURLConnection).apply {
            // Render's free instances sleep. A cold start can take 30–60 seconds, so the
            // old 10 s/15 s limits made a perfectly healthy service look disconnected.
            requestMethod = "POST"; connectTimeout = 30000; readTimeout = 120000; doOutput = true; useCaches = false
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer $token")
        }
        return try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IllegalStateException("HTTP $code: ${text.take(300)}")
            text.take(100000)
        } finally { conn.disconnect() }
    }

    private fun renderRequest(path: String, body: String): String = remoteRequest(renderBase, renderToken, path, body)
    private fun githubRequest(path: String, body: String): String = remoteRequest(githubBase, githubToken, path, body)

    private fun saveScreenshot() {
        val web = currentBrowser() ?: return
        val width = web.width.coerceAtLeast(1).coerceAtMost(4096)
        val height = web.height.coerceAtLeast(1).coerceAtMost(4096)
        require(width.toLong() * height.toLong() <= 16_000_000L) { "Browser screenshot exceeds the 16 MP limit" }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        web.draw(Canvas(bitmap))
        val out = ByteArrayOutputStream(); bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        val encoded = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "image/png"; putExtra(Intent.EXTRA_TITLE, "codespace-browser-${System.currentTimeMillis()}.png") }
        pendingScreenshot = encoded
        try {
            startActivityForResult(intent, REQ_SCREENSHOT)
        } catch (e: Exception) {
            pendingScreenshot = null
            status.text = "Could not open screenshot save location: ${e.message ?: "file picker unavailable"}"
        }
    }
    private var pendingScreenshot: String? = null

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == AndroidOpenCodeRuntime.REQ_TERMUX_PERMISSION) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
            CrashLog.write(this, "termux", "RUN_COMMAND permission result: " + (if (granted) "granted" else "denied"))
            // Notify the WebView so Settings can refresh without a manual reload.
            appWeb.evaluateJavascript("window.dispatchEvent(new CustomEvent('codespace-termux-permission',{detail:${JSONObject().put("granted", granted).toString().let { JSONObject.quote(it) }}}))", null)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_WORKSPACE_TREE) {
            var pickedPath = ""
            var pickedName = ""
            var pickError = ""
            if (resultCode == RESULT_OK && data?.data != null) {
                val uri = data.data!!
                val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                try {
                    require((flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0 && (flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0) { "The file picker did not grant read/write access" }
                    contentResolver.takePersistableUriPermission(uri, flags)
                    prefs.edit().putString("workspace_tree_uri", uri.toString()).remove("workspace_dir").apply()
                    pickedName = DocumentFile.fromTreeUri(this, uri)?.name ?: "Selected folder"
                    pickedPath = "saf://workspace"
                    status.text = "Local workspace: $pickedName"
                    syncBridgeConfig(false)
                    // Start UWB bridge for this workspace
                    startUWBBridgeForCurrentWorkspace()
                } catch (e: Exception) {
                    pickError = e.message ?: "Could not retain folder access"
                    status.text = "Could not retain folder access: $pickError"
                }
            }
            if (::appWeb.isInitialized) {
                val detail = JSONObject().put("ok", pickedPath.isNotBlank() && pickError.isBlank())
                    .put("cancelled", resultCode != RESULT_OK).put("path", pickedPath)
                    .put("name", pickedName).put("error", pickError)
                appWeb.evaluateJavascript("window.dispatchEvent(new CustomEvent('codespace-native-workspace-picked',{detail:${JSONObject.quote(detail.toString())}}))", null)
            }
        }
        if (requestCode == REQ_FILE) {
            val selected = mutableListOf<Uri>()
            if (resultCode == RESULT_OK && data != null) {
                data.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let(selected::add) }
                if (selected.isEmpty()) data.data?.let(selected::add)
            }
            fileCallback?.onReceiveValue(selected.take(20).toTypedArray().takeIf { it.isNotEmpty() }); fileCallback = null
        }
        if (requestCode == REQ_SAVE) {
            // Clear the one-shot URL for both success and cancellation. Otherwise a canceled
            // picker keeps a stale download URL in the Activity until another save is started.
            val url = pendingDownloadUrl
            pendingDownloadUrl = null
            val target = data?.data
            if (resultCode == RESULT_OK && target != null && !url.isNullOrBlank()) {
                val downloadAgent = currentBrowser()?.settings?.userAgentString ?: ""
                executor.execute {
                    try {
                        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 15000; readTimeout = 30000
                            setRequestProperty("User-Agent", downloadAgent)
                            CookieManager.getInstance().getCookie(url)?.let { setRequestProperty("Cookie", it) }
                        }
                        try {
                            if (conn.responseCode !in 200..299) throw IllegalStateException("Download HTTP ${conn.responseCode}")
                            if (conn.contentLengthLong > 100L * 1024L * 1024L) throw IllegalStateException("Download exceeds 100 MB limit")
                            val output = contentResolver.openOutputStream(target)
                                ?: throw IllegalStateException("Could not open the selected save location")
                            output.use { out -> conn.inputStream.use { input ->
                                val buf = ByteArray(64 * 1024); var total = 0L
                                while (true) {
                                    val n = input.read(buf); if (n < 0) break
                                    total += n
                                    if (total > 100L * 1024L * 1024L) throw IllegalStateException("Download exceeds 100 MB limit")
                                    out.write(buf, 0, n)
                                }
                            } }
                        } finally { conn.disconnect() }
                        runOnUiThread { status.text = "Download saved" }
                    } catch (e: Exception) { runOnUiThread { status.text = "Download failed: ${e.message}" } }
                }
            }
        }
        if (requestCode == REQ_SCREENSHOT) {
            // A 16 MP screenshot can be a large Base64 string. Release it immediately when
            // the picker returns, including cancellation, and write it off the UI thread.
            val encodedImage = pendingScreenshot
            pendingScreenshot = null
            val target = data?.data
            if (resultCode == RESULT_OK && target != null && !encodedImage.isNullOrBlank()) {
                executor.execute {
                    try {
                        val bytes = Base64.decode(encodedImage, Base64.DEFAULT)
                        val output = contentResolver.openOutputStream(target)
                            ?: throw IllegalStateException("Could not open the selected screenshot location")
                        output.use { it.write(bytes) }
                        runOnUiThread { status.text = "Screenshot saved" }
                    } catch (e: Exception) {
                        runOnUiThread { status.text = "Screenshot save failed: ${e.message}" }
                    }
                }
            }
        }
    }
    override fun onBackPressed() {
        // Back closes an open IDE dialog or navigates the visible browser; it never swaps
        // the application out of the CodeSpace workspace.
        if (browserHost.visibility == View.VISIBLE && currentBrowser()?.canGoBack() == true) {
            currentBrowser()?.goBack()
            return
        }
        if (::appWeb.isInitialized) {
            appWeb.evaluateJavascript("(()=>{const d=[...document.querySelectorAll('dialog[open]')].pop();if(d){d.close();return;}const e=new KeyboardEvent('keydown',{key:'Escape',bubbles:true,cancelable:true});document.dispatchEvent(e);if(document.activeElement&&document.activeElement.blur)document.activeElement.blur();})()", null)
        }
    }
    override fun onDestroy() {
        // Prevent a pending JavaScript callback from re-queuing a browser-agent poll after
        // the Activity has started shutting down.
        activityDestroyed = true
        AndroidOpenCodeMcpGateway.stop()
        openCodeMcpPending.values.forEach { it.complete(JSONObject().put("error", "CodeSpace closed").toString()) }
        openCodeMcpPending.clear()
        browserAgentHandler.removeCallbacksAndMessages(null)
        runCatching { fileCallback?.onReceiveValue(null) }
        fileCallback = null
        firebasePairRequestListener?.remove(); firebasePairRequestListener = null
        firebaseDeviceListener?.remove(); firebaseDeviceListener = null
        // The singleton SSE reader must never retain a destroyed Activity/WebView.
        antiGemBridge.eventListener = null
        antiGemBridge.stopEvents()
        runCatching { AiRuntimeService.stop(this) }
        if (uwbServiceBound) {
            unbindService(uwbServiceConnection)
            uwbServiceBound = false
        }
        nativeHttpCancelled.values.forEach { it.set(true) }
        nativeHttpJobs.values.forEach { it.disconnect() }
        nativeHttpJobs.clear()
        pendingDownloadUrl = null
        pendingScreenshot = null
        saveBrowserTabs()
        browserTabs.toList().forEach { web -> releaseWebView(web) }
        browserTabs.clear(); activeTab = -1
        if (::appWeb.isInitialized) releaseWebView(appWeb, "CodeSpaceNative")
        nativeTerminals.values.forEach { session ->
            try {
                if (session.ptyFd >= 0 && session.ptyPid > 0) NativePty.stop(session.ptyFd, session.ptyPid)
                else session.process?.let { process ->
                    if (process.isAlive) {
                        process.destroy()
                        if (!process.waitFor(300, TimeUnit.MILLISECONDS)) process.destroyForcibly()
                    }
                }
            } catch (_: Exception) {}
        }
        nativeTerminals.clear()
        AndroidLanguageServerHost.stopAll()
        AndroidNodeDapAdapter.clear()
        AndroidNodeInspector.clear()
        AndroidWebViewCdp.disconnect()
        WebView.setWebContentsDebuggingEnabled(false)
        AndroidLocalDatabase.closeAll()
        val pendingSafMcpExports = safMcpWorkspaceBindings.toMap()
        AndroidLocalMcp.clear()
        pendingSafMcpExports.forEach { (id, binding) ->
            if (!AndroidLocalMcp.isStdioAlive(id)) {
                val sync = runCatching { AndroidSafExecutionWorkspace.syncOut(this, binding.first, binding.second) }.getOrNull()
                if (sync?.optBoolean("ok", false) == true) safMcpWorkspaceBindings.remove(id, binding)
            }
        }
        pythonExecutor.shutdownNow()
        executor.shutdownNow()
        bridgeExecutor.shutdownNow()
        super.onDestroy()
    }

    companion object { const val REQ_WORKSPACE_TREE = 200; const val REQ_FILE = 201; const val REQ_SAVE = 202; const val REQ_SCREENSHOT = 203; const val ID_TABBAR = 301 }
}

private object AlertDialogBuilder {
    fun show(activity: Activity, title: String, items: Array<String>, onPick: (Int) -> Unit) {
        android.app.AlertDialog.Builder(activity).setTitle(title).setItems(items) { _, which -> onPick(which) }.setNegativeButton("Close", null).show()
    }
}
