package com.loantracker.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private lateinit var webView: WebView
    private val appUrl = "https://rohan07-king.github.io/loan-ledger/"
    private var isShowingOfflineError = false
    private val mainHandler = Handler(Looper.getMainLooper())

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        ReminderReceiver.ensureChannel(this)
        requestNotificationPermissionIfNeeded()

        try {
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
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            webView.webChromeClient = WebChromeClient()
            webView.webViewClient = object : WebViewClient() {
                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) {
                        isShowingOfflineError = true
                        mainHandler.post {
                            renderOfflineView()
                        }
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (url != null && url.startsWith(appUrl) && !isShowingOfflineError) {
                        webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
                    }
                    if (url == appUrl) {
                        isShowingOfflineError = false
                    }
                }
            }

            webView.loadUrl(appUrl)
            setContentView(webView)

            onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (webView.canGoBack()) {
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

    private fun renderOfflineView() {
        if (!::webView.isInitialized) return
        webView.settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
        val offlineHtml = """
            <html>
            <body style="font-family:sans-serif;display:flex;align-items:center;justify-content:center;color:#fff;background:#0B4EA2;height:100vh;margin:0;">
                <div style="text-align:center;">
                    <h2 style="margin-bottom:8px;">Connection issue</h2>
                    <p style="opacity:0.85;margin-bottom:20px;">Check internet or try again.</p>
                    <a href="$appUrl" style="display:inline-block;padding:12px 24px;background:#fff;color:#0B4EA2;border-radius:8px;text-decoration:none;font-weight:600;">Retry</a>
                </div>
            </body>
            </html>
        """.trimIndent()
        webView.loadDataWithBaseURL(appUrl, offlineHtml, "text/html", "UTF-8", null)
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

    class AndroidBridge(private val context: Context) {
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
    }
}
