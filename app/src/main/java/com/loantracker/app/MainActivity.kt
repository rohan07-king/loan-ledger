package com.loantracker.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var rootLayout: FrameLayout
    private lateinit var webView: WebView
    private lateinit var offlineOverlay: LinearLayout
    private val appUrl = "https://rohan07-king.github.io/loan-ledger/"
    private var isShowingOfflineError = false
    private var backupFileCallback: ValueCallback<Array<Uri>>? = null

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val backupPickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            val cb = backupFileCallback
            backupFileCallback = null
            if (cb == null) return@registerForActivityResult
            if (uri != null) {
                cb.onReceiveValue(arrayOf(uri))
            } else {
                cb.onReceiveValue(null)
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        ReminderReceiver.ensureChannel(this)
        requestNotificationPermissionIfNeeded()

        try {
            rootLayout = FrameLayout(this).apply {
                setBackgroundColor(Color.parseColor("#0B4EA2"))
            }

            webView = WebView(this).apply {
                setBackgroundColor(Color.parseColor("#0B4EA2"))
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.databaseEnabled = true
                settings.allowFileAccess = true
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                settings.cacheMode = WebSettings.LOAD_DEFAULT
                addJavascriptInterface(AndroidBridge(this@MainActivity), "AndroidBridge")
            }

            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

            webView.webChromeClient = WebChromeClient()
            webView.webViewClient = object : WebViewClient() {
                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) {
                        isShowingOfflineError = true
                        webView.settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                        showOfflineOverlay(true)
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (url != null && url.startsWith(appUrl) && !isShowingOfflineError) {
                        webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
                        showOfflineOverlay(false)
                    }
                    if (url == appUrl && !isShowingOfflineError) {
                        showOfflineOverlay(false)
                    }
                }
            }

            offlineOverlay = buildOfflineOverlay()
            rootLayout.addView(
                webView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            rootLayout.addView(
                offlineOverlay,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )

            setContentView(rootLayout)
            webView.loadUrl(appUrl)

            onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (offlineOverlay.visibility == View.VISIBLE) {
                        retryLoad()
                    } else if (webView.canGoBack()) {
                        webView.goBack()
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            })
        } catch (_: Exception) {
            finish()
        }
    }

    private fun buildOfflineOverlay(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0B4EA2"))
            setPadding(48, 48, 48, 48)
            visibility = View.GONE

            val titleView = TextView(this@MainActivity).apply {
                text = "Connection issue"
                setTextColor(Color.WHITE)
                textSize = 22f
                gravity = Gravity.CENTER
            }

            val subtitleView = TextView(this@MainActivity).apply {
                text = "Check internet or try again."
                setTextColor(Color.parseColor("#D9E8FF"))
                textSize = 15f
                gravity = Gravity.CENTER
                setPadding(0, 16, 0, 40)
            }

            val retryButton = Button(this@MainActivity).apply {
                text = "Retry"
                setBackgroundColor(Color.WHITE)
                setTextColor(Color.parseColor("#0B4EA2"))
                setPadding(64, 24, 64, 24)
                setOnClickListener { retryLoad() }
            }

            addView(titleView)
            addView(subtitleView)
            addView(retryButton)
        }
    }

    private fun retryLoad() {
        isShowingOfflineError = false
        showOfflineOverlay(false)
        webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
        webView.loadUrl(appUrl)
    }

    private fun showOfflineOverlay(show: Boolean) {
        offlineOverlay.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun openBackupRestorePicker(callback: ValueCallback<Array<Uri>>) {
        backupFileCallback?.onReceiveValue(null)
        backupFileCallback = callback
        runOnUiThread {
            try {
                backupPickerLauncher.launch(arrayOf("application/json", "text/csv", "text/comma-separated-values", "*/*"))
            } catch (_: Exception) {
                backupFileCallback = null
                callback.onReceiveValue(null)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        try {
            CookieManager.getInstance().flush()
        } catch (_: Exception) { }
    }

    override fun onStop() {
        super.onStop()
        try {
            CookieManager.getInstance().flush()
        } catch (_: Exception) { }
    }

    class AndroidBridge(private val activity: MainActivity) {
        private val context: Context get() = activity

        @JavascriptInterface
        fun showTestReminder(title: String, message: String) {
            ReminderReceiver.showNotification(context, 1001, title, message)
        }

        @JavascriptInterface
        fun scheduleReminder(id: Int, title: String, message: String, triggerAtMillis: Long) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, ReminderReceiver::class.java).apply {
                putExtra("id", id)
                putExtra("title", title)
                putExtra("message", message)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                id,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }

        @JavascriptInterface
        fun exportJsonToDownloads(jsonContent: String, baseName: String = "loan-ledger-backup"): String {
            return writeToDownloads(
                fileName = buildTimestampedName(baseName, "json"),
                mimeType = "application/json",
                content = jsonContent
            )
        }

        @JavascriptInterface
        fun exportCsvToDownloads(csvContent: String, baseName: String = "loan-ledger-export"): String {
            return writeToDownloads(
                fileName = buildTimestampedName(baseName, "csv"),
                mimeType = "text/csv",
                content = csvContent
            )
        }

        @JavascriptInterface
        fun readBackupFromUri(uriString: String): String {
            return try {
                val uri = Uri.parse(uriString)
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            } catch (_: Exception) {
                ""
            }
        }

        private fun buildTimestampedName(baseName: String, ext: String): String {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val clean = baseName.replace(Regex("[^a-zA-Z0-9._-]"), "-")
            return "${clean}-v5.5-${stamp}.${ext}"
        }

        private fun writeToDownloads(fileName: String, mimeType: String, content: String): String {
            return try {
                val bytes = content.toByteArray(Charsets.UTF_8)
                val savedPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, mimeType)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/LoanTracker")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: return "ERROR:Failed to create download entry"
                    resolver.openOutputStream(uri)?.use { it.write(bytes) }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    "Downloads/LoanTracker/$fileName"
                } else {
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "LoanTracker"
                    )
                    if (!dir.exists()) dir.mkdirs()
                    val file = File(dir, fileName)
                    FileOutputStream(file).use { it.write(bytes) }
                    file.absolutePath
                }
                activity.runOnUiThread {
                    Toast.makeText(context, "Saved: $fileName", Toast.LENGTH_SHORT).show()
                }
                "OK:$savedPath"
            } catch (e: Exception) {
                "ERROR:${e.message ?: "Export failed"}"
            }
        }
    }
}
