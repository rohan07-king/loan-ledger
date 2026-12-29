package com.loantracker.app

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var pendingAttachTarget: String = "pay"
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var startupPermissionsRequested: Boolean = false

    private val requestPermissionsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
            // App continues normally regardless of allow/deny
        }

    private val pickJsonLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri == null) return@registerForActivityResult
            try {
                val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                val escaped = JSONObject.quote(text)
                runOnUiThread {
                    if (::webView.isInitialized) {
                        webView.evaluateJavascript(
                            "window.receiveAndroidBackupJson && window.receiveAndroidBackupJson($escaped);",
                            null
                        )
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Failed to read backup file", Toast.LENGTH_SHORT).show()
                }
            }
        }

    private val pickAttachmentLauncher =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
            if (uris.isEmpty()) return@registerForActivityResult
            val target = pendingAttachTarget.ifBlank { "pay" }
            uris.take(4).forEach { uri ->
                sendUriAttachmentToWeb(uri, target)
            }
        }

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = filePathCallback ?: return@registerForActivityResult
            filePathCallback = null
            if (result.resultCode != RESULT_OK || result.data == null) {
                callback.onReceiveValue(null)
                return@registerForActivityResult
            }
            val data = result.data!!
            val uris = mutableListOf<Uri>()
            val clip = data.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) {
                    clip.getItemAt(i).uri?.let { uris.add(it) }
                }
            } else {
                data.data?.let { uris.add(it) }
            }
            callback.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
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

            webView.webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    this@MainActivity.filePathCallback?.onReceiveValue(null)
                    this@MainActivity.filePathCallback = filePathCallback
                    return try {
                        val intent = fileChooserParams?.createIntent()
                            ?: Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "*/*"
                            }
                        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                        fileChooserLauncher.launch(intent)
                        true
                    } catch (e: Exception) {
                        this@MainActivity.filePathCallback = null
                        Toast.makeText(this@MainActivity, "File chooser unavailable", Toast.LENGTH_SHORT).show()
                        false
                    }
                }
            }

            webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")
            webView.loadUrl("https://rohan07-king.github.io/loan-ledger/")

            requestStartupPermissionsIfNeeded()
        } catch (e: Exception) {
            Toast.makeText(this, "Startup error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun requestStartupPermissionsIfNeeded() {
        if (startupPermissionsRequested) return
        startupPermissionsRequested = true

        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (needed.isNotEmpty()) {
            requestPermissionsLauncher.launch(needed.toTypedArray())
        }
    }

    private fun getFileNameFromUri(uri: Uri): String {
        var name = "attachment"
        try {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val fetched = cursor.getString(idx)
                        if (!fetched.isNullOrBlank()) name = fetched
                    }
                }
            }
        } catch (_: Exception) {}
        return name
    }

    private fun sendUriAttachmentToWeb(uri: Uri, target: String) {
        try {
            val mime = contentResolver.getType(uri) ?: "application/octet-stream"
            val name = getFileNameFromUri(uri)
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return
            if (bytes.size > 4 * 1024 * 1024) {
                runOnUiThread {
                    Toast.makeText(this, "$name is too large (max 4MB)", Toast.LENGTH_SHORT).show()
                }
                return
            }
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            val dataUrl = "data:$mime;base64,$b64"
            val js = "window.receiveAndroidAttachment && window.receiveAndroidAttachment(" +
                "${JSONObject.quote(name)}, " +
                "${JSONObject.quote(mime)}, " +
                "${JSONObject.quote(dataUrl)}, " +
                "${JSONObject.quote(target)});"
            runOnUiThread {
                if (::webView.isInitialized) {
                    webView.evaluateJavascript(js, null)
                }
            }
        } catch (e: Exception) {
            runOnUiThread {
                Toast.makeText(this, "Failed to attach file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Deprecated("Use OnBackPressedDispatcher")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            @Suppress("DEPRECATION")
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

        @JavascriptInterface
        fun pickAttachmentImage(target: String) {
            pendingAttachTarget = target.ifBlank { "pay" }
            runOnUiThread {
                try {
                    pickAttachmentLauncher.launch(arrayOf("image/*"))
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "Image picker unavailable", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun pickAttachmentPdf(target: String) {
            pendingAttachTarget = target.ifBlank { "pay" }
            runOnUiThread {
                try {
                    pickAttachmentLauncher.launch(arrayOf("application/pdf"))
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "PDF picker unavailable", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
