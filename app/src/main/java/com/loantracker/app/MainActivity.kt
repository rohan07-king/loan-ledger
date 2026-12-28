package com.loantracker.app

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback

class MainActivity : ComponentActivity() {
    private lateinit var webView: WebView
    private val appUrl = "https://rohan07-king.github.io/loan-ledger/"
    private var isShowingOfflineError = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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

                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) {
                            isShowingOfflineError = true
                            view?.settings?.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                            val offlineHtml = """
                                <html>
                                <body style="font-family:sans-serif;display:flex;align-items:center;justify-content:center;height:100vh;margin:0;background:#0B4EA2;color:#ffffff;text-align:center;padding:24px;">
                                    <div>
                                        <h2 style="margin-bottom:8px;">Connection issue</h2>
                                        <p style="opacity:0.85;margin-bottom:20px;">Check internet or try again.</p>
                                        <a href="$appUrl" style="display:inline-block;padding:12px 24px;background:#ffffff;color:#0B4EA2;font-weight:bold;text-decoration:none;border-radius:8px;">Retry</a>
                                    </div>
                                </body>
                                </html>
                            """.trimIndent()
                            view?.loadDataWithBaseURL(appUrl, offlineHtml, "text/html", "UTF-8", null)
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        if (url != null && url.startsWith(appUrl) && !isShowingOfflineError) {
                            view?.settings?.cacheMode = WebSettings.LOAD_DEFAULT
                        }
                        if (url == appUrl) {
                            isShowingOfflineError = false
                        }
                    }
                }

                loadUrl(appUrl)
            }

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

    override fun onPause() {
        super.onPause()
        try {
            CookieManager.getInstance().flush()
        } catch (_: Exception) {
        }
    }

    override fun onStop() {
        super.onStop()
        try {
            CookieManager.getInstance().flush()
        } catch (_: Exception) {
        }
    }
}
