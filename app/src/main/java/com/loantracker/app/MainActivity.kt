package com.loantracker.app

import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    private val pickJsonLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri == null) return@registerForActivityResult
            try {
                val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                val escaped = org.json.JSONObject.quote(text)
                runOnUiThread {
                    webView.evaluateJavascript(
                        "window.receiveAndroidBackupJson && window.receiveAndroidBackupJson($escaped);",
                        null
                    )
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Failed to read backup file", Toast.LENGTH_SHORT).show()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        try {
            webView = WebView(this).apply {
                setBackgroundColor(android.graphics.Color.parseColor("#0B4EA2"))
            }
            setContentView(webView)

            val settings = webView.settings
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.allowFileAccess = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW

            webView.webViewClient = object : WebViewClient() {
                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        runOnUiThread {
                            Toast.makeText(
                                this@MainActivity,
                                "Page load error. Check internet connection.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }
            webView.webChromeClient = WebChromeClient()
            webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")

            webView.loadUrl("https://rohan07-king.github.io/loan-ledger/")
        } catch (e: Exception) {
            Toast.makeText(this, "Startup error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    private fun saveBytesToDownloads(bytes: ByteArray, fileName: String, mimeType: String): String {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/loan-traker")
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return "ERR:uri"
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return "ERR:stream"
                "OK:Downloads/loan-traker/$fileName"
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "loan-traker")
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, fileName)
                FileOutputStream(file).use { it.write(bytes) }
                "OK:${file.absolutePath}"
            }
        } catch (e: Exception) {
            "ERR:${e.message}"
        }
    }

    inner class AndroidBridge {

        @JavascriptInterface
        fun exportJsonToDownloads(jsonStr: String, baseName: String): String {
            val safe = baseName.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            return saveBytesToDownloads(jsonStr.toByteArray(Charsets.UTF_8), "$safe.json", "application/json")
        }

        @JavascriptInterface
        fun exportCsvToDownloads(csvStr: String, baseName: String): String {
            val safe = baseName.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            return saveBytesToDownloads(csvStr.toByteArray(Charsets.UTF_8), "$safe.csv", "text/csv")
        }

        @JavascriptInterface
        fun exportPdfBase64ToLoanTracker(base64Data: String, baseName: String): String {
            val bytes = Base64.decode(base64Data, Base64.DEFAULT)
            val safe = baseName.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            return saveBytesToDownloads(bytes, "$safe.pdf", "application/pdf")
        }

        @JavascriptInterface
        fun savePdfBase64(base64Data: String, fileName: String): String {
            val bytes = Base64.decode(base64Data, Base64.DEFAULT)
            val safe = if (fileName.endsWith(".pdf", true)) fileName else "$fileName.pdf"
            return saveBytesToDownloads(bytes, safe, "application/pdf")
        }

        @JavascriptInterface
        fun openPdfPreview(base64Data: String, fileName: String) {
            runOnUiThread {
                try {
                    val bytes = Base64.decode(base64Data, Base64.DEFAULT)
                    val cacheDir = File(cacheDir, "pdfs").apply { if (!exists()) mkdirs() }
                    val safe = if (fileName.endsWith(".pdf", true)) fileName else "$fileName.pdf"
                    val outFile = File(cacheDir, safe)
                    FileOutputStream(outFile).use { it.write(bytes) }

                    val uri = FileProvider.getUriForFile(
                        this@MainActivity,
                        "${packageName}.fileprovider",
                        outFile
                    )
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/pdf")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(intent, "Open PDF"))
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "Cannot open PDF preview", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun pickJsonBackup() {
            runOnUiThread {
                try {
                    pickJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "File picker unavailable", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
