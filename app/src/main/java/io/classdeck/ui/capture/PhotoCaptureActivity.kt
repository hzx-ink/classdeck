package io.classdeck.ui.capture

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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import io.classdeck.R
import io.classdeck.databinding.ActivityPhotoCaptureBinding
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 原生拍照页。
 *
 * 用 CameraX 自控预览：各厂商相机 App 返回的方向和尺寸不一致，
 * 而书的照片经常需要补拍，所以预览和确认都放在自己手里。
 */
class PhotoCaptureActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPhotoCaptureBinding
    private var imageCapture: ImageCapture? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var cameraExecutor: ExecutorService? = null
    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var pendingFile: File? = null

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants[Manifest.permission.CAMERA] == true) showCamera()
            else binding.permissionLayer.visibility = View.VISIBLE
        }

    private val galleryLauncher =
        registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
            if (uris.isEmpty()) return@registerForActivityResult
            val files = uris.mapNotNull { copyToCache(it) }
            if (files.isEmpty()) {
                showError()
            } else {
                finishWith(files)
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

        if (savedInstanceState == null) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            if (granted) showCamera() else permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
        }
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
            runCatching {
                val provider = future.get()
                cameraProvider = provider

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(binding.preview.surfaceProvider)
                }
                imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setTargetRotation(binding.preview.display?.rotation ?: 0)
                    .build()

                val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
                provider.unbindAll()
                provider.bindToLifecycle(this, selector, preview, imageCapture)
                binding.btnFlip.visibility =
                    if (provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) View.VISIBLE else View.GONE
            }.onFailure {
                galleryLauncher.launch("image/*")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun takePhoto() {
        val capture = imageCapture ?: return
        binding.btnShutter.isEnabled = false
        val file = newTempJpeg()
        pendingFile = file

        capture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    binding.btnShutter.isEnabled = true
                    showReview(fixOrientation(file) ?: file)
                }

                override fun onError(exception: ImageCaptureException) {
                    binding.btnShutter.isEnabled = true
                    showError()
                }
            }
        )
    }

    /** 部分机型只写 EXIF 不转像素，这里补一次物理旋转，避免图片倒着。 */
    private fun fixOrientation(file: File): File? = runCatching {
        val orientation = ExifInterface(file).getAttributeInt(
            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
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
            Matrix().apply { postRotate(degrees) }, true
        )
        FileOutputStream(file).use { rotated.compress(Bitmap.CompressFormat.JPEG, 90, it) }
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
        val f = pendingFile ?: return
        finishWith(listOf(f))
    }

    private fun finishWith(files: List<File>) {
        val uris = files.map { FileProvider.getUriForFile(this, "$packageName.fileprovider", it) }
        setResult(
            RESULT_OK,
            Intent().apply {
                putParcelableArrayListExtra(EXTRA_URIS, ArrayList(uris))
                putStringArrayListExtra(EXTRA_PATHS, ArrayList(files.map { it.absolutePath }))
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

    private fun showError() =
        Toast.makeText(this, R.string.capture_failed, Toast.LENGTH_SHORT).show()

    private fun copyToCache(uri: Uri): File? = runCatching {
        val dir = File(cacheDir, "captures").apply { mkdirs() }
        val out = File(dir, "pick_${System.currentTimeMillis()}.jpg")
        contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(out).use { output -> input.copyTo(output) }
        } ?: return null
        if (out.length() == 0L) { out.delete(); return null }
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
        const val EXTRA_URIS = "uris"
        const val EXTRA_PATHS = "paths"

        fun intent(context: Context): Intent =
            Intent(context, PhotoCaptureActivity::class.java)
    }
}
