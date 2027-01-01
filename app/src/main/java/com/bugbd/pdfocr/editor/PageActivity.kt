package com.bugbd.pdfocr.editor

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.databinding.ActivityPageBinding
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.ui.BaseActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** One page with its crop, rotation, filter and adjustments. Every change is saved as it is made. */
class PageActivity : BaseActivity() {
    private lateinit var binding: ActivityPageBinding
    private lateinit var project: Project
    private var index = 0
    private var cropping = false
    private var erasing = false
    private var drawing: Job? = null
    private lateinit var filterStrip: FilterStrip

    /** Pages that a crop made here applies to, when it was opened from a selection. */
    private val targets by lazy { intent.getIntArrayExtra(EXTRA_TARGETS) }
    private val page get() = project.pages[index]

    private val scanner = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val scanned = GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pages?.firstOrNull()
        if (scanned != null) swapImage { project.copyScan(applicationContext, scanned.imageUri) }
    }

    private val picker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) swapImage { project.copyImage(applicationContext, uri) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val loaded = Project.byName(this, intent.getStringExtra(EditorActivity.EXTRA_PROJECT).orEmpty())
        if (loaded == null) return finish()
        project = loaded
        index = (savedInstanceState?.getInt(KEY_INDEX) ?: intent.getIntExtra(EXTRA_INDEX, 0))
            .coerceIn(0, project.pages.lastIndex)

        enableEdgeToEdge()
        binding = ActivityPageBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        filterStrip = FilterStrip(binding.filters, lifecycleScope) { filter -> change { it.copy(filter = filter) } }
        bind(binding.strength) { edit, value -> edit.copy(strength = value) }
        bind(binding.brightness) { edit, value -> edit.copy(brightness = value) }
        bind(binding.contrast) { edit, value -> edit.copy(contrast = value) }
        bind(binding.sharpness) { edit, value -> edit.copy(sharpness = value) }
        bind(binding.noise) { edit, value -> edit.copy(noise = value) }

        binding.back.setOnClickListener { finish() }
        // Changes are already stored as they are made; Done says so and leaves the page.
        binding.done.setOnClickListener {
            Utils.showToast(this, getString(R.string.changes_saved))
            finish()
        }
        binding.previous.setOnClickListener { turn(-1) }
        binding.next.setOnClickListener { turn(1) }
        binding.rotate.setOnClickListener { change { it.rotated() } }
        binding.crop.setOnClickListener { setCropping(true) }
        binding.erase.setOnClickListener { setErasing(true) }
        binding.eraseCancel.setOnClickListener { setErasing(false) }
        binding.eraseUndo.setOnClickListener { binding.eraseView.undo() }
        binding.eraseDone.setOnClickListener { finishErase() }
        binding.eraseRestore.setOnClickListener {
            change { it.copy(erase = emptyList()) }
            setErasing(false)
        }
        binding.adjust.setOnClickListener {
            binding.adjustPanel.isVisible = !binding.adjustPanel.isVisible
            // The sliders take the room of the filter pictures, so that the page stays large.
            binding.filters.isVisible = !binding.adjustPanel.isVisible
        }
        binding.retake.setOnClickListener { launchPageScanner(scanner, 1) }
        binding.replace.setOnClickListener {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        binding.applyAll.setOnClickListener { applyLookToAll() }
        binding.delete.setOnClickListener { confirmDelete() }
        binding.cropCancel.setOnClickListener { if (targets != null) finish() else setCropping(false) }
        binding.cropReset.setOnClickListener { showCrop(FULL_PAGE) }
        binding.cropDone.setOnClickListener { finishCrop(targets?.toList() ?: listOf(index)) }
        binding.cropAll.setOnClickListener { finishCrop(project.pages.indices.toList()) }

        setCropping(savedInstanceState?.getBoolean(KEY_CROPPING) ?: (targets != null))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_INDEX, index)
        outState.putBoolean(KEY_CROPPING, cropping)
    }

    private fun bind(slider: Slider, update: (PageEdit, Int) -> PageEdit) {
        slider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) change { update(it, value.roundToInt()) }
        }
    }

    private fun change(update: (PageEdit) -> PageEdit) {
        project.pages[index] = update(page)
        project.persist()
        showControls()
        draw()
    }

    private fun turn(step: Int) {
        index = (index + step).coerceIn(0, project.pages.lastIndex)
        setErasing(false)
        setCropping(false)
    }

    private fun showControls() {
        binding.title.text = getString(R.string.page_of, index + 1, project.pages.size)
        binding.previous.isInvisible = cropping || erasing || index == 0
        binding.next.isInvisible = cropping || erasing || index == project.pages.lastIndex
        if (!cropping && !erasing) filterStrip.show(project.original(page), page, page.filter)
        binding.strengthRow.isVisible = page.filter != Filter.ORIGINAL
        binding.strength.value = page.strength.toFloat()
        binding.brightness.value = page.brightness.toFloat()
        binding.contrast.value = page.contrast.toFloat()
        binding.sharpness.value = page.sharpness.toFloat()
        binding.noise.value = page.noise.toFloat()
        binding.panel.isVisible = !cropping && !erasing
        // Cropping and erasing have their own Done below the picture.
        binding.done.isVisible = !cropping && !erasing
        binding.erasePanel.isVisible = erasing
        binding.cropPanel.isVisible = cropping
        binding.cropAll.isVisible = targets == null && project.pages.size > 1
    }

    /** Redraws the preview; a newer change replaces one that is still waiting. */
    private fun draw() {
        if (cropping) return
        val edit = page
        drawing?.cancel()
        drawing = lifecycleScope.launch {
            delay(60)
            binding.busy.isVisible = true
            val bitmap = render(edit)
            binding.busy.isVisible = false
            if (bitmap != null) binding.preview.setImageBitmap(bitmap)
        }
    }

    private suspend fun render(edit: PageEdit, side: Int = PREVIEW_SIDE): Bitmap? = withContext(Dispatchers.Default) {
        try {
            renderPage(project.original(edit), edit, side)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    /** Erasing works on the uncropped original, turned the way the page is. */
    private fun setErasing(on: Boolean) {
        erasing = on
        showControls()
        binding.eraseView.clear()
        binding.eraseView.isVisible = on
        binding.preview.isVisible = !on
        if (!on) return draw()
        val edit = page
        drawing?.cancel()
        drawing = lifecycleScope.launch {
            render(PageEdit(edit.file, rotation = edit.rotation, erase = edit.erase))?.let { binding.eraseView.show(it) }
        }
    }

    private fun finishErase() {
        val dabs = binding.eraseView.dabs
        if (dabs.isEmpty()) return setErasing(false)
        val rotation = page.rotation
        // Dabs were drawn on the turned picture; store them on the original.
        val added = ArrayList<Float>(dabs.size)
        for (i in dabs.indices step 3) {
            val (x, y) = rotatePoint(dabs[i], dabs[i + 1], 360 - rotation)
            added.add(x)
            added.add(y)
            // The radius is a share of the width, which is the other side when turned a quarter.
            added.add(if (rotation % 180 == 0) dabs[i + 2] else dabs[i + 2] * eraseAspect())
        }
        project.pages[index] = page.copy(erase = page.erase + added)
        project.persist()
        setErasing(false)
    }

    /** Height over width of the original. */
    private fun eraseAspect(): Float {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(project.original(page).path, bounds)
        return if (bounds.outWidth > 0) bounds.outHeight.toFloat() / bounds.outWidth else 1f
    }

    private fun setCropping(on: Boolean) {
        cropping = on
        showControls()
        binding.cropView.isVisible = on
        binding.preview.isVisible = !on
        if (on) showCrop(page.crop) else draw()
    }

    /** Shows the whole original, turned the way the page is, with the corners on it. */
    private fun showCrop(corners: List<Float>) {
        val edit = page
        val shown = ArrayList<Float>(8)
        for (i in 0 until 4) {
            val (x, y) = rotatePoint(corners[i * 2], corners[i * 2 + 1], edit.rotation)
            shown.add(x)
            shown.add(y)
        }
        drawing?.cancel()
        drawing = lifecycleScope.launch {
            render(PageEdit(edit.file, rotation = edit.rotation))?.let { binding.cropView.show(it, shown) }
        }
    }

    private fun finishCrop(pages: List<Int>) {
        val rotation = page.rotation
        val shown = binding.cropView.corners
        val corners = ArrayList<Float>(8)
        for (i in 0 until 4) {
            val (x, y) = rotatePoint(shown[i * 2], shown[i * 2 + 1], 360 - rotation)
            corners.add(x)
            corners.add(y)
        }
        // Corners within a hair of the edges mean the page was left whole.
        val crop = if (corners.indices.all { kotlin.math.abs(corners[it] - FULL_PAGE[it]) < 0.005f }) FULL_PAGE else corners
        pages.filter { it in project.pages.indices }.forEach { project.pages[it] = project.pages[it].copy(crop = crop) }
        project.persist()
        if (targets != null) finish() else setCropping(false)
    }

    private fun applyLookToAll() {
        val look = page
        project.pages.indices.forEach {
            project.pages[it] = project.pages[it].copy(
                filter = look.filter, strength = look.strength, brightness = look.brightness,
                contrast = look.contrast, sharpness = look.sharpness, noise = look.noise
            )
        }
        project.persist()
        Utils.showToast(this, getString(R.string.applied_to_all, project.pages.size))
    }

    /** A new picture for this page starts uncropped and unturned but keeps the chosen look. */
    private fun swapImage(load: () -> PageEdit) {
        lifecycleScope.launch {
            binding.busy.isVisible = true
            val loaded = withContext(Dispatchers.IO) { runCatching(load).getOrNull() }
            binding.busy.isVisible = false
            if (loaded == null) {
                Utils.showToast(this@PageActivity, getString(R.string.file_unreadable))
            } else {
                change { it.copy(file = loaded.file, crop = FULL_PAGE, rotation = 0, erase = emptyList()) }
            }
        }
    }

    private fun confirmDelete() {
        if (project.pages.size == 1) return Utils.showToast(this, getString(R.string.keep_one_page))
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.delete_pages_title, 1))
            .setPositiveButton(R.string.delete) { _, _ ->
                project.pages.removeAt(index)
                project.persist()
                index = index.coerceAtMost(project.pages.lastIndex)
                setCropping(false)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    companion object {
        private const val EXTRA_INDEX = "index"
        private const val EXTRA_TARGETS = "targets"
        private const val KEY_INDEX = "index"
        private const val KEY_CROPPING = "cropping"

        fun intent(context: Context, project: Project, index: Int, targets: IntArray? = null): Intent =
            Intent(context, PageActivity::class.java)
                .putExtra(EditorActivity.EXTRA_PROJECT, project.folder.name)
                .putExtra(EXTRA_INDEX, index)
                .apply { targets?.let { putExtra(EXTRA_TARGETS, it) } }
    }
}
