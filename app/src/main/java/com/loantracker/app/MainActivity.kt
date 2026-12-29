package com.loanledger.app

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

  private lateinit var webView: WebView
  private var filePathCallback: ValueCallback<Array<Uri>>? = null
  private val targetUrl = "https://rohan07-king.github.io/loan-ledger/"

  private val webFileChooser = registerForActivityResult(
    ActivityResultContracts.StartActivityForResult()
  ) { result ->
    val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
    filePathCallback?.onReceiveValue(uris)
    filePathCallback = null
  }

  private val jsonPickerLauncher = registerForActivityResult(
    ActivityResultContracts.OpenDocument()
  ) { uri: Uri? ->
    if (uri == null) {
      runJs("window.receiveAndroidBackupJson && window.receiveAndroidBackupJson('');")
      return@registerForActivityResult
    }
    try {
      val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
      val encoded = Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
      runJs(
        "if(window.receiveAndroidBackupJson){" +
          "const bytes=Uint8Array.from(atob('" + encoded + "'),c=>c.charCodeAt(0));" +
          "window.receiveAndroidBackupJson(new TextDecoder().decode(bytes));" +
        "}"
      )
    } catch (_: Exception) {
      Toast.makeText(this, "JSON read failed", Toast.LENGTH_SHORT).show()
    }
  }

  @SuppressLint("SetJavaScriptEnabled")
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    webView = WebView(this)
    setContentView(webView)

    with(webView.settings) {
      javaScriptEnabled = true
      domStorageEnabled = true
      databaseEnabled = true
      allowFileAccess = true
      allowContentAccess = true
      mediaPlaybackRequiresUserGesture = false
      mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
    }

    webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")
    webView.webViewClient = object : WebViewClient() {
      override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = false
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
          val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
          }
          webFileChooser.launch(intent)
          true
        } catch (_: Exception) {
          this@MainActivity.filePathCallback = null
          false
        }
      }
    }

    onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
      override fun handleOnBackPressed() {
        webView.evaluateJavascript(
          "(function(){const m=document.querySelector('.modal.open,.modal.show,[data-modal-open=\"true\"]');if(m){m.dispatchEvent(new Event('close'));return 'MODAL';}return 'NONE';})()"
        ) { res ->
          if (res != null && res.contains("MODAL")) return@evaluateJavascript
          if (webView.canGoBack()) {
            webView.goBack()
          } else {
            isEnabled = false
            onBackPressedDispatcher.onBackPressed()
          }
        }
      }
    })

    webView.loadUrl(targetUrl)
  }

  private fun runJs(script: String) {
    runOnUiThread { webView.evaluateJavascript(script, null) }
  }

  private fun writeBytesToLoanTrackerFolder(bytes: ByteArray, fileName: String, mimeType: String): File? {
    return try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = ContentValues().apply {
          put(MediaStore.Downloads.DISPLAY_NAME, fileName)
          put(MediaStore.Downloads.MIME_TYPE, mimeType)
          put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/loan-traker")
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
      }
      val dir = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
        "loan-traker"
      )
      if (!dir.exists()) dir.mkdirs()
      val outFile = File(dir, fileName)
      FileOutputStream(outFile).use { it.write(bytes) }
      outFile
    } catch (_: Exception) {
      null
    }
  }

  inner class AndroidBridge {
    @JavascriptInterface
    fun exportPdfBase64ToLoanTracker(base64: String, baseName: String): String {
      return try {
        val cleanName = baseName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val fileName = if (cleanName.endsWith(".pdf", true)) cleanName else "$cleanName.pdf"
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        val saved = writeBytesToLoanTrackerFolder(bytes, fileName, "application/pdf")
        if (saved != null) "OK:Download/loan-traker/$fileName" else "ERR:SAVE_FAILED"
      } catch (e: Exception) {
        "ERR:${e.message}"
      }
    }

    @JavascriptInterface
    fun openPdfPreview(base64: String, fileName: String) {
      try {
        val safeName = if (fileName.endsWith(".pdf", true)) fileName else "$fileName.pdf"
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        val file = writeBytesToLoanTrackerFolder(bytes, safeName, "application/pdf") ?: return
        val uri = FileProvider.getUriForFile(
          this@MainActivity,
          "${applicationContext.packageName}.fileprovider",
          file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
          setDataAndType(uri, "application/pdf")
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runOnUiThread { startActivity(Intent.createChooser(intent, "Preview PDF")) }
      } catch (_: Exception) {
        runOnUiThread { Toast.makeText(this@MainActivity, "PDF preview error", Toast.LENGTH_SHORT).show() }
      }
    }

    @JavascriptInterface
    fun pickJsonBackup() {
      runOnUiThread {
        jsonPickerLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
      }
    }

    @JavascriptInterface
    fun exportJsonToDownloads(jsonStr: String, baseName: String): String {
      val fileName = "$baseName.json"
      val saved = writeBytesToLoanTrackerFolder(jsonStr.toByteArray(Charsets.UTF_8), fileName, "application/json")
      return if (saved != null) "OK:Download/loan-traker/$fileName" else "ERR:SAVE_FAILED"
    }

    @JavascriptInterface
    fun exportCsvToDownloads(csvStr: String, baseName: String): String {
      val fileName = "$baseName.csv"
      val saved = writeBytesToLoanTrackerFolder(csvStr.toByteArray(Charsets.UTF_8), fileName, "text/csv")
      return if (saved != null) "OK:Download/loan-traker/$fileName" else "ERR:SAVE_FAILED"
    }
  }
}
