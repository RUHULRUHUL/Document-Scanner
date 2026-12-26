package com.bugbd.pdfocr.smart

import com.bugbd.pdfocr.settings.AppSettings
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import coil.load
import android.media.MediaActionSound
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.graphics.Color
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.databinding.ActivityCameraBinding
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.local_bd.PreferenceManager
import com.bugbd.pdfocr.ui.BaseActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.util.concurrent.Executors

/** The app's own camera. Takes pictures by hand or by itself once a page holds still. */
class CameraActivity : BaseActivity() {
    private lateinit var binding: ActivityCameraBinding
    private lateinit var capture: ImageCapture
    private val analysisThread = Executors.newSingleThreadExecutor()
    private val shots = ArrayList<String>()
    private val limit by lazy { intent.getIntExtra(EXTRA_LIMIT, 50) }
    private var taking = false
    private var auto = true

    private val automatic = AutoShutter()
    private val sound = MediaActionSound()
    private val mode by lazy { SmartMode.entries[intent.getIntExtra(EXTRA_MODE, 0)] }

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) start() else {
            Utils.showToast(this, getString(R.string.camera_denied))
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The camera screen is black in either theme, so the system bars need light icons.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        binding = ActivityCameraBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        savedInstanceState?.getStringArrayList(KEY_SHOTS)?.let { shots.addAll(it) }

        binding.title.setText(mode.label)
        val preferences = PreferenceManager(this)
        auto = preferences.get(KEY_AUTO, true, Boolean::class)
        binding.auto.isChecked = auto
        binding.auto.setOnCheckedChangeListener { _, on ->
            auto = on
            automatic.next()
            showProgress()
            preferences.set(KEY_AUTO, on)
        }
        binding.close.setOnClickListener { leave() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
        binding.shutter.setOnClickListener { take() }
        binding.done.setOnClickListener { deliver() }
        binding.nextPage.setOnClickListener {
            automatic.next()
            showProgress()
        }
        sound.load(MediaActionSound.SHUTTER_CLICK)
        // Coming back to a half finished scan must not photograph the same page again.
        if (shots.isNotEmpty()) automatic.captured()
        showProgress()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            start()
        } else if (savedInstanceState == null) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.camera_reason_title)
                .setMessage(R.string.camera_reason)
                .setPositiveButton(R.string.allow) { _, _ -> permission.launch(Manifest.permission.CAMERA) }
                .setNegativeButton(R.string.cancel) { _, _ -> finish() }
                .setOnCancelListener { finish() }
                .show()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(KEY_SHOTS, shots)
    }

    override fun onDestroy() {
        analysisThread.shutdown()
        sound.release()
        super.onDestroy()
    }

    /** Says what happened and what to do now: the last page taken, or the page being waited for. */
    private fun showProgress() {
        val idCard = mode == SmartMode.ID_CARD
        val waiting = automatic.waiting && shots.isNotEmpty()
        binding.captured.isVisible = waiting
        if (waiting) {
            binding.capturedImage.load(Uri.parse(shots.last()))
            binding.capturedText.text =
                if (idCard) getString(R.string.front_captured) else getString(R.string.page_captured, shots.size)
            binding.nextPage.setText(if (idCard) R.string.next_side else R.string.continue_scan)
        }
        say(
            when {
                waiting && idCard -> getString(R.string.hint_id_back)
                waiting -> getString(R.string.place_next_page)
                idCard && shots.size == 1 -> getString(R.string.hint_id_back)
                shots.isNotEmpty() -> getString(R.string.ready_for_page, shots.size + 1)
                else -> getString(mode.hint)
            }
        )
        binding.done.isVisible = shots.isNotEmpty() && limit > 1
        binding.done.text = getString(R.string.done_count, shots.size)
    }

    /** Only changes the text when it differs, so a screen reader does not repeat it on every frame. */
    private fun say(text: String) {
        if (binding.hint.text.toString() != text) binding.hint.text = text
    }

    private fun start() {
        val provider = ProcessCameraProvider.getInstance(this)
        provider.addListener({
            try {
                val shape = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()
                val preview = Preview.Builder().setResolutionSelector(shape).build()
                preview.surfaceProvider = binding.preview.surfaceProvider
                capture = ImageCapture.Builder().setResolutionSelector(shape)
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
                val analysis = ImageAnalysis.Builder().setResolutionSelector(shape)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(analysisThread, ::look)
                provider.get().unbindAll()
                provider.get().bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture, analysis)
            } catch (e: Exception) {
                Utils.showToast(this, getString(R.string.camera_failed))
                finish()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    /** Looks for the page in one preview frame, turned the way the phone is held. */
    private fun look(image: ImageProxy) {
        val degrees = image.imageInfo.rotationDegrees
        val plane = image.planes[0]
        val buffer = plane.buffer
        val step = (maxOf(image.width, image.height) / 200).coerceAtLeast(1)
        val w = image.width / step
        val h = image.height / step
        val outWidth = if (degrees % 180 == 0) w else h
        val outHeight = if (degrees % 180 == 0) h else w
        val gray = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val value = buffer.get(y * step * plane.rowStride + x * step * plane.pixelStride).toInt() and 0xFF
            val (tx, ty) = when (degrees) {
                90 -> (h - 1 - y) to x
                180 -> (w - 1 - x) to (h - 1 - y)
                270 -> y to (w - 1 - x)
                else -> x to y
            }
            gray[ty * outWidth + tx] = value
        }
        image.close()
        val found = Detect.page(gray, outWidth, outHeight)
        runOnUiThread { onFrame(found, outWidth.toFloat() / outHeight) }
    }

    private fun onFrame(found: List<Float>?, ratio: Float) {
        if (isFinishing || isDestroyed) return
        binding.outline.show(found, ratio)
        if (!auto || taking) return
        val wasHolding = automatic.holding
        if (automatic.frame(found)) take()
        when {
            automatic.holding && !wasHolding -> say(getString(R.string.hold_still))
            wasHolding && !automatic.holding && !automatic.waiting -> showProgress()
        }
    }

    private fun take() {
        if (taking || !::capture.isInitialized || shots.size >= limit) return
        taking = true
        binding.shutter.isEnabled = false
        val file = File(File(cacheDir, FOLDER).apply { mkdirs() }, "shot-${System.currentTimeMillis()}.jpg")
        capture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                    taking = false
                    binding.shutter.isEnabled = true
                    binding.shutter.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    shots.add(Uri.fromFile(file).toString())
                    sound.play(MediaActionSound.SHUTTER_CLICK)
                    automatic.captured()
                    if (shots.size >= limit) return deliver()
                    showProgress()
                    // Long enough to read the notice before it can be dismissed.
                    binding.nextPage.isEnabled = false
                    binding.nextPage.postDelayed({ binding.nextPage.isEnabled = true }, NOTICE_MILLIS)
                }

                override fun onError(exception: ImageCaptureException) {
                    taking = false
                    binding.shutter.isEnabled = true
                    Utils.showToast(this@CameraActivity, getString(R.string.camera_failed))
                }
            }
        )
    }

    private fun leave() {
        if (shots.isEmpty()) return finish()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.discard_photos)
            .setPositiveButton(R.string.discard) { _, _ ->
                File(cacheDir, FOLDER).deleteRecursively()
                finish()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun deliver() {
        setResult(RESULT_OK, Intent().putStringArrayListExtra(EXTRA_SHOTS, shots))
        finish()
    }

    companion object {
        const val EXTRA_SHOTS = "shots"
        const val FOLDER = "camera"
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_LIMIT = "limit"
        private const val KEY_SHOTS = "shots"
        private const val KEY_AUTO = AppSettings.AUTO_CAPTURE
        private const val NOTICE_MILLIS = 2000L

        fun intent(context: Context, mode: SmartMode, limit: Int): Intent =
            Intent(context, CameraActivity::class.java)
                .putExtra(EXTRA_MODE, mode.ordinal)
                .putExtra(EXTRA_LIMIT, limit)
    }
}
