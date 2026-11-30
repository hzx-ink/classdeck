package io.openmaic.mobile.web

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import io.openmaic.mobile.ui.PhotoCaptureActivity

/**
 * 注入到页面里的 `window.OpenMAICNative`。
 *
 * 网页侧不需要改任何代码就能用；但如果 OpenMAIC 前端愿意探测这个对象，
 * 可以拿到更好的移动端体验（直接调原生相机、拿到设备信息等）。
 */
class NativeBridge(
    private val context: Context,
    private val webView: WebView,
    private val onPickImage: (String) -> Unit
) {

    @JavascriptInterface
    fun isAndroidNative(): Boolean = true

    @JavascriptInterface
    fun platform(): String = "android"

    @JavascriptInterface
    fun sdkInt(): Int = Build.VERSION.SDK_INT

    @JavascriptInterface
    fun deviceModel(): String = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    /** 原生相机，返回 dataURL（页面可直接当 <img src> 或塞进上传接口）。 */
    @JavascriptInterface
    fun takePhoto() {
        webView.post { onPickImage(PhotoCaptureActivity.MODE_CAMERA) }
    }

    @JavascriptInterface
    fun pickImage() {
        webView.post { onPickImage(PhotoCaptureActivity.MODE_GALLERY) }
    }

    @JavascriptInterface
    fun pickFile() {
        webView.post { onPickImage(PhotoCaptureActivity.MODE_FILE) }
    }

    /** 长按/点击外链时交给系统浏览器打开。 */
    @JavascriptInterface
    fun openExternal(url: String) {
        webView.post {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
        }
    }

    @JavascriptInterface
    fun toast(message: String) {
        webView.post { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }

    /** 页面主动要求全屏（例如进入课堂播放）。 */
    @JavascriptInterface
    fun setFullscreen(enabled: Boolean) {
        webView.post { onFullscreenRequest?.invoke(enabled) }
    }

    var onFullscreenRequest: ((Boolean) -> Unit)? = null

    companion object {
        const val NAME = "OpenMAICNative"
    }
}
