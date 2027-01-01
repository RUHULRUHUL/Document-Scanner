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
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import kotlin.math.abs
import android.graphics.Color
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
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
import com.bugbd.pdfocr.databinding.SheetIdCardBinding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.radiobutton.MaterialRadioButton
import android.widget.RadioGroup
import java.text.NumberFormat
import com.bugbd.pdfocr.editor.MAX_PAGES_PER_SCAN
import com.bugbd.pdfocr.editor.launchPageScanner
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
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
    private var taking = false
    private var auto = true

    private val automatic = AutoShutter()
    private val sound = MediaActionSound()
    private var mode = SmartMode.CAMERA
    private var card = CardSize.BANK_CARD
    private var vertical = false
    /** A book is scanned two facing pages at a time, or one by one. */
    private var twoPages = true
    private var cardSheet: BottomSheetDialog? = null
    /** True from asking for the Play services scanner until it closes. */
    private var scanning = false
    /** Set once the Play services scanner proves unable to run here, so Document uses this camera. */
    private var ownDocument = false

    /** True while a Document is scanned by the Play services scanner rather than by this camera. */
    private val handedOver get() = mode == SmartMode.CAMERA && !ownDocument

    /** How many pictures the chosen mode takes. */
    private val limit
        get() = when (mode) {
            SmartMode.ID_CARD -> card.sides
            SmartMode.COLLAGE -> COLLAGE_LIMIT
            else -> MAX_PAGES_PER_SCAN
        }

    private val gallery = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PAGES_PER_SCAN)) { picked ->
        if (picked.isEmpty()) return@registerForActivityResult
        shots.addAll(picked.take(limit - shots.size).map { it.toString() })
        // A two sided card with one side chosen still waits for the other.
        if (mode == SmartMode.ID_CARD && shots.size < limit) {
            automatic.captured()
            showProgress()
        } else deliver()
    }

    private val scanner = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        scanning = false
        val pages = GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pages.orEmpty()
        // Closing the scanner leaves the camera on the mode it was on.
        if (result.resultCode != RESULT_OK || pages.isEmpty()) return@registerForActivityResult openCamera(ask = true)
        shots.clear()
        shots.addAll(pages.map { it.imageUri.toString() })
        mode = SmartMode.CAMERA
        deliver(scanned = true)
    }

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
        mode = SmartMode.entries[savedInstanceState?.getInt(EXTRA_MODE) ?: intent.getIntExtra(EXTRA_MODE, 0)]
        card = CardSize.entries[savedInstanceState?.getInt(EXTRA_CARD) ?: 0]
        vertical = savedInstanceState?.getBoolean(EXTRA_VERTICAL) ?: false
        twoPages = savedInstanceState?.getBoolean(EXTRA_TWO_PAGES) ?: true
        ownDocument = savedInstanceState?.getBoolean(KEY_OWN_DOCUMENT) ?: false
        addModes()
        showMode()
        binding.cardSize.setOnClickListener { chooseCard() }
        binding.orientation.addOnButtonCheckedListener { _, id, checked ->
            val tall = id == R.id.cardVertical
            if (!checked || tall == vertical) return@addOnButtonCheckedListener
            vertical = tall
            // A page being held for the other shape must settle again before it is taken.
            automatic.next()
            showProgress()
        }
        if (mode == SmartMode.ID_CARD && savedInstanceState == null) binding.root.post { chooseCard() }
        binding.gallery.setOnClickListener {
            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        binding.spread.addOnButtonCheckedListener { _, id, checked ->
            val both = id == R.id.spreadDouble
            if (!checked || both == twoPages) return@addOnButtonCheckedListener
            twoPages = both
            automatic.next()
            showProgress()
        }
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

        val fresh = savedInstanceState == null
        // A Document goes straight to its scanner; closing that shows this camera and its other modes.
        if (fresh && handedOver) openScanner { openCamera(ask = true) } else openCamera(fresh)
    }

    /** Starts this camera, first asking to use it when [ask] is set. */
    private fun openCamera(ask: Boolean) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            start()
        } else if (ask) {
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
        outState.putInt(EXTRA_MODE, mode.ordinal)
        outState.putInt(EXTRA_CARD, card.ordinal)
        outState.putBoolean(EXTRA_VERTICAL, vertical)
        outState.putBoolean(EXTRA_TWO_PAGES, twoPages)
        outState.putBoolean(KEY_OWN_DOCUMENT, ownDocument)
    }

    /** The strip of modes under the picture; swiping the picture moves along it too. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun addModes() {
        for (entry in SmartMode.entries) {
            val item = LayoutInflater.from(this).inflate(R.layout.camera_mode_item, binding.modes, false) as TextView
            item.setText(entry.label)
            item.setOnClickListener { select(entry) }
            binding.modes.addView(item)
        }
        val swipes = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            override fun onFling(first: MotionEvent?, second: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (abs(velocityX) <= abs(velocityY)) return false
                var step = if (velocityX < 0) 1 else -1
                if (binding.root.layoutDirection == View.LAYOUT_DIRECTION_RTL) step = -step
                SmartMode.entries.getOrNull(mode.ordinal + step)?.let(::select)
                return true
            }
        })
        binding.outline.setOnTouchListener { _, event -> swipes.onTouchEvent(event) }
    }

    private fun select(next: SmartMode) {
        // Tapping Document while it is selected opens its scanner.
        if (next == mode) return if (handedOver && shots.isEmpty()) openScanner() else Unit
        // Pictures taken for one kind of scan do not fit another.
        if (shots.isNotEmpty()) return Utils.showToast(this, getString(R.string.mode_locked))
        if (taking || scanning) return
        // The mode left stays selected behind the scanner, so closing it returns there.
        if (next == SmartMode.CAMERA && !ownDocument) openScanner() else show(next)
    }

    /** [instead] runs when there is no scanner to open, after this camera has taken over. */
    private fun openScanner(instead: () -> Unit = {}) {
        if (scanning || taking) return
        scanning = true
        // The scanner's screen leaves this one half alive, still holding the camera it needs.
        launchPageScanner(scanner, MAX_PAGES_PER_SCAN, beforeOpen = ::releaseCamera) {
            scanning = false
            ownDocument = true
            show(SmartMode.CAMERA)
            instead()
        }
    }

    private fun show(next: SmartMode) {
        mode = next
        automatic.next()
        showMode()
        showProgress()
        if (next == SmartMode.ID_CARD) chooseCard()
    }

    private fun showMode() {
        binding.title.setText(mode.label)
        // The scanner has its own automatic capture.
        binding.auto.isVisible = !handedOver
        for (i in 0 until binding.modes.childCount) binding.modes.getChildAt(i).isSelected = i == mode.ordinal
        binding.cardSize.isVisible = mode == SmartMode.ID_CARD
        binding.cardSize.text = getString(R.string.card_size, getString(card.label))
        // A passport page is always wider than it is tall.
        binding.orientation.isVisible = mode == SmartMode.ID_CARD && card.sides == 2
        binding.orientation.check(if (vertical) R.id.cardVertical else R.id.cardHorizontal)
        binding.spread.isVisible = mode == SmartMode.BOOK
        binding.spread.check(if (twoPages) R.id.spreadDouble else R.id.spreadSingle)
        binding.modeScroll.post {
            val item = binding.modes.getChildAt(mode.ordinal)
            binding.modeScroll.smoothScrollTo(item.left - (binding.modeScroll.width - item.width) / 2, 0)
        }
    }

    /** Shows how the chosen card will sit on an A4 page, with its real size and shape. */
    private fun chooseCard() {
        if (shots.isNotEmpty()) return Utils.showToast(this, getString(R.string.mode_locked))
        if (isFinishing || cardSheet?.isShowing == true) return
        val sheet = BottomSheetDialog(this)
        val views = SheetIdCardBinding.inflate(layoutInflater)
        fun choose(choice: CardSize) {
            card = choice
            views.page.card = choice
            if (choice.sides == 1) vertical = false
            views.page.vertical = vertical
            views.note.setText(if (choice.sides == 2) R.string.id_demo_two_sides else R.string.id_demo_one_side)
            showMode()
            showProgress()
        }
        val millimetres = NumberFormat.getInstance()
        val shape = NumberFormat.getInstance().apply { maximumFractionDigits = 2 }
        for (entry in CardSize.entries) {
            val row = MaterialRadioButton(this)
            row.id = View.generateViewId()
            row.text = getString(entry.label) + "\n" + getString(
                R.string.card_ratio, millimetres.format(entry.widthMm.toDouble()),
                millimetres.format(entry.heightMm.toDouble()), shape.format(entry.ratio.toDouble())
            )
            row.minHeight = resources.getDimensionPixelSize(R.dimen.touch_target)
            views.cards.addView(row, RadioGroup.LayoutParams(RadioGroup.LayoutParams.MATCH_PARENT, RadioGroup.LayoutParams.WRAP_CONTENT))
            row.isChecked = entry == card
            row.setOnClickListener { choose(entry) }
        }
        choose(card)
        views.start.setOnClickListener { sheet.dismiss() }
        sheet.setContentView(views.root)
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.behavior.skipCollapsed = true
        cardSheet = sheet
        sheet.show()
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
        // Both sides of one card are the same way up, so the choice holds once the first is taken.
        for (i in 0 until binding.orientation.childCount) binding.orientation.getChildAt(i).isEnabled = shots.isEmpty()
        binding.outline.guide(
            if (!idCard) null else if (vertical) 1 / card.ratio else card.ratio,
            if (idCard) getString(if (shots.isEmpty()) R.string.side_front else R.string.side_back) else ""
        )
        binding.outline.book(
            if (mode == SmartMode.BOOK) twoPages else null, getString(R.string.page_left), getString(R.string.page_right)
        )
        for (i in 0 until binding.spread.childCount) binding.spread.getChildAt(i).isEnabled = shots.isEmpty()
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
                else -> getString(
                    when {
                        handedOver -> R.string.hint_document
                        mode == SmartMode.BOOK && !twoPages -> R.string.hint_book_single
                        else -> mode.hint
                    }
                )
            }
        )
        binding.done.isVisible = shots.isNotEmpty() && limit > 1
        binding.done.text = getString(R.string.done_count, shots.size)
    }

    /** Only changes the text when it differs, so a screen reader does not repeat it on every frame. */
    private fun say(text: String) {
        if (binding.hint.text.toString() != text) binding.hint.text = text
    }

    private fun releaseCamera() {
        val provider = ProcessCameraProvider.getInstance(this)
        if (provider.isDone) provider.get().unbindAll()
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
        if (!auto || handedOver || taking || scanning || cardSheet?.isShowing == true) return
        val wasHolding = automatic.holding
        if (automatic.frame(found)) take()
        when {
            automatic.holding && !wasHolding -> say(getString(R.string.hold_still))
            wasHolding && !automatic.holding && !automatic.waiting -> showProgress()
        }
    }

    private fun take() {
        if (handedOver && shots.isEmpty()) return openScanner(::take)
        if (taking || scanning || !::capture.isInitialized || shots.size >= limit) return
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

    private fun deliver(scanned: Boolean = false) {
        setResult(
            RESULT_OK,
            Intent().putStringArrayListExtra(EXTRA_SHOTS, shots)
                .putExtra(EXTRA_MODE, mode.ordinal).putExtra(EXTRA_CARD, card.ordinal)
                .putExtra(EXTRA_VERTICAL, vertical).putExtra(EXTRA_SCANNED, scanned)
                .putExtra(EXTRA_TWO_PAGES, twoPages)
        )
        finish()
    }

    companion object {
        const val EXTRA_SHOTS = "shots"
        const val FOLDER = "camera"
        const val EXTRA_MODE = "mode"
        const val EXTRA_CARD = "card"
        const val EXTRA_VERTICAL = "vertical"
        const val EXTRA_SCANNED = "scanned"
        const val EXTRA_TWO_PAGES = "twoPages"
        private const val COLLAGE_LIMIT = 9
        private const val KEY_SHOTS = "shots"
        private const val KEY_OWN_DOCUMENT = "ownDocument"
        private const val KEY_AUTO = AppSettings.AUTO_CAPTURE
        private const val NOTICE_MILLIS = 2000L

        fun intent(context: Context, mode: SmartMode): Intent =
            Intent(context, CameraActivity::class.java).putExtra(EXTRA_MODE, mode.ordinal)
    }
}
