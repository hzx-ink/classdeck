package io.classdeck.ui.classroom

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.classdeck.net.PersistentCookieJar
import io.classdeck.ui.theme.ClassDeckTheme

/**
 * 课堂播放页。
 *
 * 用 WebView 加载服务端自己的 `/classroom/{id}`：PPT 画布、白板、
 * 语音、多智能体讨论、交互动效全部由 OpenMAIC 前端实现，
 * 我们不去复刻它——复刻必然失真，而且要跟着上游版本一直追。
 *
 * 关键点是**共享 cookie**：WebView 与服务端 API 必须用同一个 owner，
 * 否则 App 里看到的课，WebView 会当成"别人的"而 404。所以这里从
 * PersistentCookieJar 把 cookie 同步进 CookieManager，并让两边双向写回。
 */
class ClassroomActivity : ComponentActivity() {

    private lateinit var webView: WebView
    private var progress by mutableStateOf(0f)
    private var title by mutableStateOf("")
    private var failed by mutableStateOf(false)

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val stageId = intent.getStringExtra(EXTRA_STAGE_ID).orEmpty()
        val stageName = intent.getStringExtra(EXTRA_STAGE_NAME).orEmpty()
        val base = intent.getStringExtra(EXTRA_BASE).orEmpty()
        val cookieJar = (application as io.classdeck.ClassDeckApp).cookies
        val url = "$base/classroom/$stageId"

        title = stageName
        syncCookiesIntoWebView(base, cookieJar)

        setContent {
            // 课堂是深色的，标题栏也跟着深色，避免一条亮色横杠
            ClassDeckTheme(forceDark = true) {
                Surface(
                    Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface)
                                .height(52.dp)
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { finish() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                            }
                            Text(
                                title.ifBlank { "课堂" },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (progress in 0.01f..0.99f) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().height(2.dp)
                            )
                        } else if (failed) {
                            Box(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text(
                                    "课堂加载失败。确认服务端还在跑，并且这节课程属于当前账号。",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    webView = this
                                    setupWebView(this, cookieJar, base)
                                    loadUrl(url)
                                }
                            }
                        )
                    }
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (::webView.isInitialized && webView.canGoBack()) webView.goBack()
                else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun setupWebView(web: WebView, jar: PersistentCookieJar, base: String) {
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // 服务端页面里如果有 file input（上传材料），给 WebView 保留基本能力
            allowFileAccess = true
        }

        // 深色底，避免加载过程中白闪；与 OpenMAIC 的播放器配色一致
        web.setBackgroundColor(android.graphics.Color.parseColor("#0E1116"))
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            runCatching {
                web.settings.forceDark = WebSettings.FORCE_DARK_AUTO
            }
        }

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }

        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                failed = false
                progress = 0.05f
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                progress = 1f
                // WebView 里服务端可能续期 cookie，写回我们的 jar，保证 API 侧同步
                runCatching { CookieManager.getInstance().flush() }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: android.webkit.WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    failed = true
                    progress = 1f
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val u = request?.url?.toString() ?: return false
                // 站内链接留在 WebView，站外交给系统浏览器
                return if (!u.startsWith(base, ignoreCase = true)) {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) }
                    true
                } else false
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress = newProgress / 100f
            }

            override fun onReceivedTitle(view: WebView?, t: String?) {
                // 只在没有课程名时回退用网页标题；否则会把标题栏换成 URL 之类的噪音
                if (title.isBlank() && !t.isNullOrBlank()) title = t
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                // 课堂里的语音互动需要麦克风；这里只放行音频，其余拒绝
                request ?: return
                val audio = request.resources.filter {
                    it == PermissionRequest.RESOURCE_AUDIO_CAPTURE
                }
                if (audio.isNotEmpty()) request.grant(audio.toTypedArray())
                else request.deny()
            }
        }
    }

    /**
     * 把 API 侧的 cookie 灌进 WebView。
     * 没有这一步，WebView 会是一个全新的匿名身份，打开课程就是 404。
     */
    private fun syncCookiesIntoWebView(base: String, jar: PersistentCookieJar) {
        runCatching {
            val mgr = CookieManager.getInstance()
            mgr.setAcceptCookie(true)
            val url = parseBaseUrlOrNull(base) ?: return@runCatching
            jar.loadForRequest(url).forEach { c ->
                val header = buildString {
                    append(c.name).append('=').append(c.value)
                    append("; Path=").append(c.path)
                    if (c.domain.isNotBlank()) append("; Domain=").append(c.domain)
                    if (c.expiresAt > 0) append("; Max-Age=").append(
                        ((c.expiresAt - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
                    )
                    if (c.secure) append("; Secure")
                    append("; SameSite=Lax")
                }
                mgr.setCookie(base, header)
            }
            mgr.flush()
        }
    }

    override fun onDestroy() {
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_STAGE_ID = "stage_id"
        const val EXTRA_STAGE_NAME = "stage_name"
        const val EXTRA_BASE = "base"

        fun intent(context: android.content.Context, base: String, stageId: String, name: String): Intent =
            Intent(context, ClassroomActivity::class.java)
                .putExtra(EXTRA_BASE, base)
                .putExtra(EXTRA_STAGE_ID, stageId)
                .putExtra(EXTRA_STAGE_NAME, name)
    }
}

private fun parseBaseUrlOrNull(s: String): okhttp3.HttpUrl? =
    runCatching { java.net.URI(s) }.getOrNull()?.let { u ->
        val scheme = u.scheme?.lowercase().takeIf { it == "http" || it == "https" } ?: return null
        val host = u.host ?: return null
        runCatching {
            okhttp3.HttpUrl.Builder()
                .scheme(scheme)
                .host(host)
                .apply { if (u.port > 0) port(u.port) }
                .build()
        }.getOrNull()
    }
