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
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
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
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private lateinit var rootLayout: FrameLayout
    private lateinit var webView: WebView
    private lateinit var offlineOverlay: LinearLayout
    private val appUrl = "https://rohan07-king.github.io/loan-ledger/"
    private var isShowingOfflineError = false

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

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
