package io.openmaic.mobile.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import io.openmaic.mobile.BuildConfig
import io.openmaic.mobile.MaicApp
import io.openmaic.mobile.R
import io.openmaic.mobile.databinding.ActivityMainBinding
import io.openmaic.mobile.util.UrlRules
import io.openmaic.mobile.web.NativeBridge

/**
 * OpenMAIC 的安卓外壳本身。
 *
 * 设计取向：服务端是唯一事实来源，App 只是一个"好用的窗口"。
 * 所以不做页面抓取、不改 DOM 逻辑、不在本地存课程，只补齐浏览器内核在手机上缺的那几块：
 * 原生拍照/相册、文件上传、麦克风与摄像头授权、全屏媒体、下载、返回键、断线重连。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var baseUrl: String
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingMultiple: Boolean = false
    private var pendingPermissionRequest: PermissionRequest? = null

    private val captureLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            val uris: List<Uri>? = when {
                result.resultCode != RESULT_OK || data == null -> null
                else -> {
                    val list = data.getParcelableArrayListExtra<Uri>(PhotoCaptureActivity.EXTRA_URIS)
                    when {
                        !list.isNullOrEmpty() -> list
                        data.data != null -> listOf(data.data!!)
                        else -> null
                    }
                }
            }

            val cb = pendingFileCallback
            pendingFileCallback = null
            if (uris.isNullOrEmpty()) {
                cb?.onReceiveValue(null)
            } else {
                val effective = if (pendingMultiple) uris else uris.take(1)
                cb?.onReceiveValue(effective.toTypedArray())
            }
            pendingMultiple = false
        }

    private val mediaPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val request = pendingPermissionRequest
            pendingPermissionRequest = null
            if (request == null) return@registerForActivityResult
            val wanted = request.resources
            val granted = wanted.filter { res ->
                val perm = when (res) {
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE -> android.Manifest.permission.CAMERA
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE -> android.Manifest.permission.RECORD_AUDIO
                    else -> null
                }
                perm == null || grants[perm] == true
            }
            if (granted.isNotEmpty()) {
                request.grant(granted.toTypedArray())
            } else {
                request.deny()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        baseUrl = MaicApp.prefs.serverUrl ?: run {
            startActivity(Intent(this, SetupActivity::class.java))
            finish()
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        applyInsets()

        configureWebView()
        restoreOrLoad()

        binding.btnRetry.setOnClickListener { reload() }
        binding.btnServer.setOnClickListener { changeServer() }
        binding.fabCamera.setOnClickListener { startCapture(PhotoCaptureActivity.MODE_CAMERA) }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.webView.canGoBack()) {
                    binding.webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val web = binding.webView
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
            displayZoomControls = false
            setSupportZoom(false)
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(false)
            allowFileAccess = true
            allowContentAccess = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = buildUserAgent(userAgentString)
            // OpenMAIC 的课堂依赖 IndexedDB / 本地缓存
            setGeolocationEnabled(false)
        }

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }

        web.addJavascriptInterface(
            NativeBridge(this, web) { mode -> startCapture(mode) }.also { bridge ->
                bridge.onFullscreenRequest = { enabled -> applyImmersive(enabled) }
            },
            NativeBridge.NAME
        )

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val url = request.url.toString()
                return routeUrl(url, request.isForMainFrame)
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                binding.progress.visibility = View.VISIBLE
                binding.statusBar.visibility = View.GONE
            }

            override fun onPageFinished(view: WebView, url: String?) {
                binding.progress.visibility = View.GONE
                if (url != null && UrlRules.isHttp(url)) {
                    MaicApp.prefs.lastPath = Uri.parse(url).path
                }
                updateCameraFab()
                injectMobileHints(view)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: android.webkit.WebResourceError
            ) {
                if (request.isForMainFrame) showOffline()
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                binding.progress.progress = newProgress
                binding.progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }

            override fun onShowFileChooser(
                view: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                // 原生接管：手机上直接给"拍照 / 相册 / 文件"
                pendingFileCallback = callback
                showSourceChooser(params)
                return true
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                pendingPermissionRequest = request
                val needed = mutableListOf<String>()
                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources) {
                    needed += android.Manifest.permission.CAMERA
                }
                if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in request.resources) {
                    needed += android.Manifest.permission.RECORD_AUDIO
                }
                if (needed.isEmpty()) {
                    request.grant(request.resources)
                } else {
                    mediaPermissionLauncher.launch(needed.toTypedArray())
                }
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                binding.webView.visibility = View.GONE
                binding.fullscreenContainer.addView(view)
                binding.fullscreenContainer.visibility = View.VISIBLE
                applyImmersive(true)
            }

            override fun onHideCustomView() {
                binding.fullscreenContainer.removeAllViews()
                binding.fullscreenContainer.visibility = View.GONE
                binding.webView.visibility = View.VISIBLE
                applyImmersive(false)
            }
        }

        web.setDownloadListener { url, _, _, mime, _ ->
            download(url, mime)
        }
    }

    private fun showSourceChooser(params: WebChromeClient.FileChooserParams?) {
        val accept = params?.acceptTypes?.joinToString(",") ?: ""
        val wantsImage = accept.isBlank() || accept.contains("image", true)
        // mode 取自 FileChooserParams：MODE_OPEN_MULTIPLE 说明网页允许一次传多个
        pendingMultiple = params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE

        val options = if (wantsImage) {
            arrayOf(
                getString(R.string.chooser_camera),
                getString(R.string.chooser_gallery),
                getString(R.string.chooser_file)
            )
        } else {
            arrayOf(getString(R.string.chooser_gallery), getString(R.string.chooser_file))
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.chooser_title)
            .setItems(options) { _, which ->
                val label = options[which]
                when (label) {
                    getString(R.string.chooser_camera) -> startCapture(PhotoCaptureActivity.MODE_CAMERA)
                    getString(R.string.chooser_gallery) -> startCapture(PhotoCaptureActivity.MODE_GALLERY)
                    else -> startCapture(PhotoCaptureActivity.MODE_FILE)
                }
            }
            .setOnCancelListener {
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = null
                pendingMultiple = false
            }
            .show()
    }

    private fun startCapture(mode: String) {
        try {
            captureLauncher.launch(
                PhotoCaptureActivity.intent(this, mode, multiple = pendingMultiple)
            )
        } catch (e: ActivityNotFoundException) {
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = null
            pendingMultiple = false
        }
    }

    private fun routeUrl(url: String, isMainFrame: Boolean): Boolean {
        if (!UrlRules.isHttp(url)) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            return true
        }
        if (UrlRules.sameOrigin(url, baseUrl)) return false

        // 外站链接交给系统浏览器，避免在课堂里迷路
        return try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun download(url: String, mime: String?) {
        try {
            val request = android.app.DownloadManager.Request(Uri.parse(url)).apply {
                setNotificationVisibility(
                    android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                setDestinationInExternalPublicDir(
                    android.os.Environment.DIRECTORY_DOWNLOADS,
                    android.webkit.URLUtil.guessFileName(url, null, mime)
                )
                addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
                addRequestHeader("User-Agent", binding.webView.settings.userAgentString)
            }
            (getSystemService(DOWNLOAD_SERVICE) as android.app.DownloadManager).enqueue(request)
            android.widget.Toast.makeText(this, R.string.download_started, android.widget.Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        }
    }

    /** 让网页知道自己跑在原生壳里，便于前端做轻微适配（不影响老页面）。 */
    private fun injectMobileHints(view: WebView) {
        val js = """
            (function(){
              try{
                document.documentElement.classList.add('openmaic-android');
                document.documentElement.setAttribute('data-openmaic-native','android');
                var m=document.querySelector('meta[name=viewport]');
                if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}
                if(!/viewport-fit/.test(m.content)) m.content=(m.content||'width=device-width, initial-scale=1')+', viewport-fit=cover';
              }catch(e){}
            })();
        """.trimIndent()
        view.evaluateJavascript(js, null)
    }

    private fun updateCameraFab() {
        // 只有在支持上传的页面才显示悬浮拍照键，避免课堂播放时挡住白板
        binding.webView.evaluateJavascript(
            "(function(){try{return String(document.querySelectorAll('input[type=file]').length>0)}catch(e){return 'false'}})()"
        ) { value ->
            binding.fabCamera.visibility =
                if (value.trim('"').toBoolean()) View.VISIBLE else View.GONE
        }
    }

    private fun applyImmersive(enabled: Boolean) {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (enabled) hide(WindowInsetsCompat.Type.systemBars())
            else show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun restoreOrLoad() {
        val lastPath = MaicApp.prefs.lastPath
        val start = if (lastPath.isNullOrBlank()) "$baseUrl/" else "$baseUrl$lastPath"
        binding.webView.loadUrl(start)
    }

    private fun reload() {
        binding.statusBar.visibility = View.GONE
        binding.webView.reload()
    }

    private fun showOffline() {
        binding.statusTitle.setText(R.string.offline_title)
        binding.statusBody.setText(R.string.offline_body)
        binding.statusBar.visibility = View.VISIBLE
        binding.progress.visibility = View.GONE
    }

    private fun changeServer() {
        MaicApp.prefs.serverUrl = null
        startActivity(Intent(this, SetupActivity::class.java))
        finish()
    }

    private fun buildUserAgent(original: String): String {
        // 去掉 "wv" 标记：部分网页（含不少教育平台）会据此判定为"不可用浏览器"而禁用上传
        return original.replace("; wv", "").replace(" Version/4.0", "")
    }

    override fun onPause() {
        super.onPause()
        binding.webView.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onResume() {
        super.onResume()
        binding.webView.onResume()
    }

    override fun onDestroy() {
        pendingFileCallback?.onReceiveValue(null)
        pendingPermissionRequest?.deny()
        binding.webView.destroy()
        super.onDestroy()
    }
}
