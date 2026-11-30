package io.openmaic.mobile.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import io.openmaic.mobile.R
import io.openmaic.mobile.databinding.ActivityPhotoCaptureBinding
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 原生拍照/选图页。
 *
 * 用 CameraX 而不是 ACTION_IMAGE_CAPTURE：各厂商相机 App 行为差异太大，
 * 而且无法保证返回的是我们期望的方向和尺寸。这里自己控制预览 + 补拍 + 旋转校正。
 */
class PhotoCaptureActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPhotoCaptureBinding
    private var imageCapture: ImageCapture? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var cameraExecutor: ExecutorService? = null
    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var pendingFile: File? = null

    private val permissionLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants[Manifest.permission.CAMERA] == true) {
                showCamera()
            } else {
                binding.permissionLayer.visibility = View.VISIBLE
            }
        }

    private val galleryLauncher: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                val copied = copyToCache(uri)
                if (copied != null) finishWith(copied) else showError()
            }
        }

    private val fileLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                val copied = copyToCache(uri)
                if (copied != null) finishWith(copied) else showError()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPhotoCaptureBinding.inflate(layoutInflater)
        setContentView(binding.root)
        cameraExecutor = Executors.newSingleThreadExecutor()

        binding.btnClose.setOnClickListener { cancel() }
        binding.btnShutter.setOnClickListener { takePhoto() }
        binding.btnFlip.setOnClickListener { flipCamera() }
        binding.btnGallery.setOnClickListener { galleryLauncher.launch("image/*") }
        binding.btnRetake.setOnClickListener { resetToCamera() }
        binding.btnUse.setOnClickListener { confirmReview() }
        binding.btnPermission.setOnClickListener {
            startActivity(
                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.fromParts("package", packageName, null))
            )
        }

        when (intent.getStringExtra(EXTRA_MODE)) {
            MODE_GALLERY -> {
                galleryLauncher.launch("image/*")
            }
            MODE_FILE -> {
                fileLauncher.launch(arrayOf("*/*"))
            }
            else -> {
                requestCamera()
            }
        }
    }

    private fun requestCamera() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) showCamera() else permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
    }

    private fun showCamera() {
        binding.permissionLayer.visibility = View.GONE
        binding.controls.visibility = View.VISIBLE
        binding.preview.visibility = View.VISIBLE
        bindCamera()
    }

    private fun bindCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(binding.preview.surfaceProvider)
                }
                imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setTargetRotation(binding.preview.display?.rotation ?: 0)
                    .build()

                val selector = CameraSelector.Builder()
                    .requireLensFacing(lensFacing)
                    .build()

                provider.unbindAll()
                provider.bindToLifecycle(this, selector, preview, imageCapture)
                binding.btnFlip.visibility =
                    if (provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) View.VISIBLE else View.GONE
            } catch (e: Exception) {
                // 没有可用相机：直接回到相册，至少不至于卡死
                galleryLauncher.launch("image/*")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun takePhoto() {
        val capture = imageCapture ?: return
        binding.btnShutter.isEnabled = false
        val file = newTempJpeg()
        pendingFile = file

        val options = ImageCapture.OutputFileOptions.Builder(file).build()
        capture.takePicture(
            options,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    binding.btnShutter.isEnabled = true
                    val fixed = fixOrientation(file)
                    showReview(fixed ?: file)
                }

                override fun onError(exception: ImageCaptureException) {
                    binding.btnShutter.isEnabled = true
                    showError()
                }
            }
        )
    }

    /** CameraX 在部分机型上不会把 EXIF 旋转写进像素，这里补一次物理旋转。 */
    private fun fixOrientation(file: File): File? = runCatching {
        val orientation = ExifInterface(file).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return@runCatching file

        val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return@runCatching file
        val rotated = Bitmap.createBitmap(
            bitmap, 0, 0, bitmap.width, bitmap.height,
            Matrix().apply { postRotate(degrees) },
            true
        )
        FileOutputStream(file).use { rotated.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        if (rotated !== bitmap) bitmap.recycle()
        rotated.recycle()
        file
    }.getOrNull()

    private fun showReview(file: File) {
        pendingFile = file
        binding.controls.visibility = View.GONE
        binding.preview.visibility = View.GONE
        binding.hint.visibility = View.GONE
        binding.reviewLayer.visibility = View.VISIBLE
        binding.reviewImage.setImageURI(Uri.fromFile(file))
    }

    private fun resetToCamera() {
        binding.reviewLayer.visibility = View.GONE
        binding.preview.visibility = View.VISIBLE
        binding.controls.visibility = View.VISIBLE
        binding.hint.visibility = View.VISIBLE
        pendingFile?.delete()
        pendingFile = null
        bindCamera()
    }

    private fun confirmReview() {
        val file = pendingFile ?: return
        finishWith(file)
    }

    private fun finishWith(file: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        setResult(
            RESULT_OK,
            Intent().apply {
                data = uri
                putExtra(EXTRA_PATH, file.absolutePath)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        )
        finish()
    }

    private fun cancel() {
        pendingFile?.delete()
        setResult(RESULT_CANCELED)
        finish()
    }

    private fun flipCamera() {
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
            CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        bindCamera()
    }

    private fun showError() {
        Toast.makeText(this, R.string.capture_failed, Toast.LENGTH_SHORT).show()
    }

    /**
     * 外部 Uri 一律复制进我们自己的 cache 目录：
     * 1) 网页上传需要稳定的 file:// 或已授权的 content Uri；
     * 2) 避免页面长时间持有临时授权 Uri 后失效。
     */
    private fun copyToCache(uri: Uri): File? = runCatching {
        val dir = File(cacheDir, "captures").apply { mkdirs() }
        val ext = contentResolver.getType(uri)?.let { mime ->
            when {
                mime.contains("png") -> ".png"
                mime.contains("webp") -> ".webp"
                mime.contains("pdf") -> ".pdf"
                mime.contains("mp4") -> ".mp4"
                mime.contains("mpeg") -> ".mp3"
                mime.contains("wav") -> ".wav"
                mime.contains("zip") -> ".zip"
                mime.contains("presentation") -> ".pptx"
                mime.contains("word") -> ".docx"
                mime.contains("sheet") -> ".xlsx"
                else -> ".jpg"
            }
        } ?: ".bin"
        val out = File(dir, "picked_${System.currentTimeMillis()}$ext")
        contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(out).use { output -> input.copyTo(output) }
        } ?: return null
        if (out.length() == 0L) {
            out.delete()
            return null
        }
        out
    }.getOrNull()

    private fun newTempJpeg(): File {
        val dir = File(cacheDir, "captures").apply { mkdirs() }
        return File(dir, "shot_${System.currentTimeMillis()}.jpg")
    }

    override fun onDestroy() {
        cameraProvider?.unbindAll()
        cameraExecutor?.shutdown()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_PATH = "path"
        const val MODE_CAMERA = "camera"
        const val MODE_GALLERY = "gallery"
        const val MODE_FILE = "file"

        fun intent(context: Context, mode: String): Intent =
            Intent(context, PhotoCaptureActivity::class.java).putExtra(EXTRA_MODE, mode)
    }
}
