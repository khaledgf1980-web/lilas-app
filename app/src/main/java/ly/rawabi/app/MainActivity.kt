package ly.rawabi.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var offline: View
    private val ui = Handler(Looper.getMainLooper())

    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingPermission: PermissionRequest? = null
    private var printWeb: WebView? = null
    private var lastRelogin = 0L
    private var loggingOut = false

    private val homeUrl: String get() = BuildConfig.BASE_URL + BuildConfig.START_PATH
    private val baseHost: String? get() = Uri.parse(BuildConfig.BASE_URL).host

    private val fileChooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val cb = fileCallback ?: return@registerForActivityResult
        fileCallback = null
        cb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res.resultCode, res.data))
    }

    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val req = pendingPermission ?: return@registerForActivityResult
        pendingPermission = null
        if (granted) req.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) else req.deny()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        web = findViewById(R.id.web)
        progress = findViewById(R.id.progress)
        offline = findViewById(R.id.offline)
        findViewById<Button>(R.id.retry).setOnClickListener { offline.visibility = View.GONE; startApp() }

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = getString(R.string.app_name)
        toolbar.subtitle = getString(R.string.toolbar_sub)
        toolbar.inflateMenu(R.menu.main)
        toolbar.menu.findItem(R.id.m_logout)?.isVisible = BuildConfig.IS_STAFF
        toolbar.setNavigationOnClickListener { goBack() }
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.m_home -> { offline.visibility = View.GONE; web.loadUrl(homeUrl); true }
                R.id.m_refresh -> { offline.visibility = View.GONE; web.reload(); true }
                R.id.m_call -> { openExternal(Uri.parse("tel:" + BuildConfig.DIST_PHONE)); true }
                R.id.m_logout -> { askLogout(); true }
                else -> false
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { goBack() }
        })

        setupWeb()

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState)
        } else {
            startApp(intent.getBooleanExtra(EXTRA_FRESH, false))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    /** للمستخدمين: تجديد الجلسة بالبيانات المحفوظة ثم فتح المنظومة. للزبائن: فتح البوابة مباشرة. */
    private fun startApp(fresh: Boolean = false) {
        if (!BuildConfig.IS_STAFF || fresh) { web.loadUrl(homeUrl); return }
        val u = Session.user(this); val p = Session.pass(this)
        if (u.isNullOrEmpty() || p.isNullOrEmpty()) { goLogin(null); return }
        progress.visibility = View.VISIBLE
        progress.isIndeterminate = true
        Thread {
            val r = Session.login(u, p)
            ui.post {
                if (isFinishing) return@post
                progress.isIndeterminate = false
                when (r) {
                    is Session.Result.Denied -> { Session.clear(this); goLogin(r.message) }
                    else -> web.loadUrl(homeUrl) // نجاح، أو انقطاع (نجرب بالجلسة المحفوظة)
                }
            }
        }.start()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWeb() {
        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        @Suppress("DEPRECATION")
        s.databaseEnabled = true
        s.mediaPlaybackRequiresUserGesture = false
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        s.userAgentString = s.userAgentString + " RawabiApp/" + BuildConfig.VERSION_NAME

        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(web, true)

        web.addJavascriptInterface(Bridge(), "AndroidApp")

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme ?: ""
                if ((scheme == "http" || scheme == "https") && uri.host == baseHost) return false
                if (scheme == "blob" || scheme == "data" || scheme == "about" || scheme == "javascript") return false
                openExternal(uri)
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                progress.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView, url: String?) {
                progress.visibility = View.GONE
                view.evaluateJavascript(Inject.script(BuildConfig.IS_STAFF), null)
                CookieManager.getInstance().flush()
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    progress.visibility = View.GONE
                    offline.visibility = View.VISIBLE
                }
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.setProgressCompat(newProgress, true)
                if (newProgress >= 100) progress.visibility = View.GONE
            }

            override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = cb
                return try {
                    fileChooser.launch(params.createIntent()); true
                } catch (e: ActivityNotFoundException) {
                    fileCallback = null; false
                }
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                ui.post {
                    if (request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) {
                        if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                            request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                        } else {
                            pendingPermission = request
                            cameraPermission.launch(Manifest.permission.CAMERA)
                        }
                    } else request.deny()
                }
            }
        }

        web.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (url.startsWith("http")) {
                try {
                    val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
                    val req = DownloadManager.Request(Uri.parse(url))
                        .setMimeType(mimeType)
                        .addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
                        .addRequestHeader("User-Agent", userAgent)
                        .setTitle(name)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                    (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                    toast("جاري التحميل: $name")
                } catch (e: Exception) {
                    toast("تعذر التحميل")
                }
            }
        }
    }

    private fun goBack() {
        if (offline.visibility == View.VISIBLE) { offline.visibility = View.GONE }
        if (web.canGoBack()) web.goBack()
        else AlertDialog.Builder(this)
            .setMessage("الخروج من التطبيق؟")
            .setPositiveButton("خروج") { _, _ -> finish() }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun askLogout() {
        AlertDialog.Builder(this)
            .setTitle("تسجيل الخروج")
            .setMessage("سيُطلب منك اسم المستخدم وكلمة المرور في المرة القادمة. متابعة؟")
            .setPositiveButton("خروج") { _, _ -> doLogout() }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun doLogout() {
        if (loggingOut) return
        loggingOut = true
        progress.visibility = View.VISIBLE
        progress.isIndeterminate = true
        Thread {
            Session.serverLogout()
            ui.post {
                Session.clear(this)
                web.clearHistory()
                goLogin(null)
            }
        }.start()
    }

    private fun goLogin(msg: String?) {
        val i = Intent(this, LoginActivity::class.java)
        if (msg != null) i.putExtra(LoginActivity.EXTRA_MSG, msg)
        startActivity(i)
        finish()
    }

    private fun openExternal(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: Exception) {
            toast("لا يوجد تطبيق لفتح هذا الرابط")
        }
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    // ---------- الطباعة ----------
    private fun printView(v: WebView) {
        val pm = getSystemService(PRINT_SERVICE) as PrintManager
        val job = getString(R.string.app_name) + " - " + System.currentTimeMillis()
        pm.print(job, v.createPrintDocumentAdapter(job), PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
    }

    private fun printHtml(html: String) {
        val pw = WebView(this)
        pw.settings.javaScriptEnabled = false
        pw.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                ui.postDelayed({ printView(view) }, 600)
            }
        }
        printWeb = pw
        pw.loadDataWithBaseURL(BuildConfig.BASE_URL, html, "text/html", "UTF-8", null)
    }

    // ---------- حفظ الملفات (PDF / Excel / CSV) ----------
    private fun saveDataUrl(rawName: String, dataUrl: String) {
        try {
            val comma = dataUrl.indexOf(',')
            val meta = dataUrl.substring(5, comma)
            val mime = meta.substringBefore(';').ifBlank { "application/octet-stream" }
            val bytes = if (meta.contains("base64")) Base64.decode(dataUrl.substring(comma + 1), Base64.DEFAULT)
                        else Uri.decode(dataUrl.substring(comma + 1)).toByteArray()
            var name = rawName.ifBlank { "file" }.replace(Regex("[\\\\/:*?\"<>|]"), "-")
            if (!name.contains('.')) {
                MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.let { name += ".$it" }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val cv = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                    ?: throw IllegalStateException()
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                ui.post { toast("تم الحفظ في التنزيلات: $name"); openSaved(uri, mime) }
            } else {
                val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
                val f = File(dir, name)
                FileOutputStream(f).use { it.write(bytes) }
                ui.post { toast("تم الحفظ: ${f.absolutePath}") }
            }
        } catch (e: Exception) {
            ui.post { toast("تعذر حفظ الملف") }
        }
    }

    private fun openSaved(uri: Uri, mime: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: Exception) {
        }
    }

    // ---------- الجسر بين صفحة المنظومة والتطبيق ----------
    inner class Bridge {
        @JavascriptInterface
        fun print() { ui.post { printView(web) } }

        @JavascriptInterface
        fun printHtml(html: String) { ui.post { this@MainActivity.printHtml(html) } }

        @JavascriptInterface
        fun saveData(name: String, dataUrl: String) { Thread { saveDataUrl(name, dataUrl) }.start() }

        @JavascriptInterface
        fun logout() { ui.post { if (BuildConfig.IS_STAFF) doLogout() } }

        /** ظهرت شاشة دخول المنظومة: انتهت الجلسة على الخادم — نجدّدها بالبيانات المحفوظة */
        @JavascriptInterface
        fun sessionLost() {
            ui.post {
                if (!BuildConfig.IS_STAFF || loggingOut) return@post
                val now = System.currentTimeMillis()
                if (now - lastRelogin < 60_000) return@post
                lastRelogin = now
                val u = Session.user(this@MainActivity); val p = Session.pass(this@MainActivity)
                if (u.isNullOrEmpty() || p.isNullOrEmpty()) { goLogin(null); return@post }
                Thread {
                    val r = Session.login(u, p)
                    ui.post {
                        when (r) {
                            is Session.Result.Ok -> web.loadUrl(homeUrl)
                            is Session.Result.Denied -> { Session.clear(this@MainActivity); goLogin(r.message) }
                            else -> {}
                        }
                    }
                }.start()
            }
        }
    }

    companion object {
        const val EXTRA_FRESH = "fresh"
    }
}
