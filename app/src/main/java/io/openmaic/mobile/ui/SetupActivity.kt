package io.openmaic.mobile.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import io.openmaic.mobile.BuildConfig
import io.openmaic.mobile.MaicApp
import io.openmaic.mobile.R
import io.openmaic.mobile.databinding.ActivitySetupBinding
import io.openmaic.mobile.util.UrlRules
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * 第一次打开时要填服务器地址。
 *
 * 之所以不内置一个"官方地址"直接进去：OpenMAIC 的课程、生成任务、媒体都在
 * 你自己那台服务器上，连错服务器的结果就是看得见界面、学不到自己的课。
 */
class SetupActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySetupBinding
    private val io = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 已经配置过就直接进，避免每次冷启动都停在设置页
        val saved = MaicApp.prefs.serverUrl
        if (!saved.isNullOrBlank()) {
            openMain(saved)
            return
        }

        binding = ActivitySetupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.inputUrl.setText(MaicApp.DEFAULT_SERVER)
        binding.btnConnect.setOnClickListener { connect() }
        binding.btnDemo.setOnClickListener {
            binding.inputUrl.setText(MaicApp.DEMO_SERVER)
            connect()
        }
    }

    private fun connect() {
        val url = UrlRules.normalize(binding.inputUrl.text?.toString().orEmpty())
        if (url == null) {
            showStatus(getString(R.string.setup_invalid), isError = true)
            return
        }
        binding.checking.visibility = View.VISIBLE
        binding.btnConnect.isEnabled = false
        showStatus(getString(R.string.setup_testing), isError = false)

        io.execute {
            val ok = probe(url)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                binding.checking.visibility = View.GONE
                binding.btnConnect.isEnabled = true
                if (ok) {
                    showStatus(getString(R.string.setup_ok), isError = false)
                    MaicApp.prefs.serverUrl = url
                    openMain(url)
                } else {
                    showStatus(getString(R.string.setup_unreachable), isError = true)
                }
            }
        }
    }

    /** 只做一次轻量的可达性检查，不解析页面内容。 */
    private fun probe(url: String): Boolean = try {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6000
            readTimeout = 6000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "OpenMAIC-Android/${BuildConfig.VERSION_NAME}")
        }
        val code = conn.responseCode
        conn.disconnect()
        code in 200..499
    } catch (e: Exception) {
        false
    }

    private fun openMain(url: String) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(EXTRA_URL, url)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }

    private fun showStatus(text: String, isError: Boolean) {
        binding.status.visibility = View.VISIBLE
        binding.status.text = text
        binding.status.setTextColor(
            ContextCompat.getColor(this, if (isError) R.color.danger else R.color.text_secondary)
        )
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
    }
}
