package com.bugbd.pdfocr.pdfedit

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.convert.Box
import com.bugbd.pdfocr.databinding.ActivityPdfEditBinding
import com.bugbd.pdfocr.databinding.EditPictureItemBinding
import com.bugbd.pdfocr.databinding.EditToolItemBinding
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.ocr.OcrEngine
import com.bugbd.pdfocr.ocr.OcrLanguage
import com.bugbd.pdfocr.ocr.openPageSource
import com.bugbd.pdfocr.pdf.OpenPdf
import com.bugbd.pdfocr.pdf.PageRender
import com.bugbd.pdfocr.pdf.PdfEngine
import com.bugbd.pdfocr.pdf.PdfFiles
import com.bugbd.pdfocr.pdf.PdfTools
import com.bugbd.pdfocr.ui.BaseActivity
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

enum class EditTool(val label: Int, val icon: Int, val hint: Int, val kind: MarkKind? = null) {
    MOVE(R.string.edit_move, R.drawable.ic_select, R.string.hint_move),
    SIGN(R.string.edit_sign, R.drawable.ic_signature, R.string.hint_move),
    TEXT(R.string.edit_text, R.drawable.ic_text, R.string.hint_text),
    HIGHLIGHT(R.string.edit_highlight, R.drawable.ic_highlight, R.string.hint_mark, MarkKind.HIGHLIGHT),
    PEN(R.string.edit_pen, R.drawable.ic_edit, R.string.hint_pen, MarkKind.PEN),
    REDACT(R.string.edit_redact, R.drawable.ic_redact, R.string.hint_redact, MarkKind.REDACT),
    FORM(R.string.edit_form, R.drawable.ic_form, R.string.hint_form),
    UNDERLINE(R.string.edit_underline, R.drawable.ic_underline, R.string.hint_mark, MarkKind.UNDERLINE),
    STRIKE(R.string.edit_strike, R.drawable.ic_strike, R.string.hint_mark, MarkKind.STRIKE),
    SHAPE(R.string.edit_shape, R.drawable.ic_shapes, R.string.hint_shape, MarkKind.RECTANGLE),
    STAMP(R.string.edit_stamp, R.drawable.ic_stamp, R.string.hint_move)
}

/** Everything that must outlive turning the phone. */
class PdfEditViewModel : ViewModel() {
    var pdf: OpenPdf? = null
    var render: PageRender? = null
    var sizes: List<PageSize> = emptyList()
    var fields: List<FormField> = emptyList()
    val history = History()
    val pictures = mutableMapOf<String, Bitmap>()
    var page = 0
    var tool: EditTool? = null
    var shape = MarkKind.RECTANGLE
    var selected: Long? = null
    var ink = Color.BLACK
    var marker = PdfEditActivity.MARKER_COLORS[0]
    var lineSize = 2.5f
    var textSize = 16f
    private var ids = 0L

    val state get() = history.now
    val mark get() = state.marks.firstOrNull { it.id == selected }
    fun newId() = ++ids

    override fun onCleared() {
        render?.close()
    }
}

/** Adds text, drawings, signatures and black boxes to a PDF, fills in its form, and saves a new copy. */
class PdfEditActivity : BaseActivity(), EditView.Listener {
    private lateinit var binding: ActivityPdfEditBinding
    private val model: PdfEditViewModel by viewModels()
    private val tools = PdfTools(this)
    private val signatures by lazy { Signatures(applicationContext) }
    private val name by lazy { intent.getStringExtra(EXTRA_NAME).orEmpty() }
    private val toolButtons = mutableMapOf<EditTool, MaterialButton>()
    private var loading: Job? = null
    private var shownTool: EditTool? = null
    private var sheet: BottomSheetDialog? = null

    private val photo = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) signatureFromPhoto(uri)
    }

    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() = if (model.selected != null) onSelected(null) else close()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityPdfEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        PdfEngine.init(this)
        onBackPressedDispatcher.addCallback(this, back)
        binding.title.text = name
        binding.page.listener = this
        binding.page.pictures = { model.pictures[it] }
        binding.close.setOnClickListener { close() }
        binding.save.setOnClickListener { save() }
        binding.undo.setOnClickListener { step { undo() } }
        binding.redo.setOnClickListener { step { redo() } }
        binding.previous.setOnClickListener { goTo(model.page - 1) }
        binding.next.setOnClickListener { goTo(model.page + 1) }
        binding.change.setOnClickListener { model.mark?.let { askText(it, it.area.left, it.area.top) } }
        binding.duplicate.setOnClickListener { duplicate() }
        binding.toPages.setOnClickListener { toPages() }
        binding.delete.setOnClickListener { delete() }
        binding.find.setOnClickListener { findPrivate() }
        binding.size.addOnChangeListener { _, value, fromUser -> if (fromUser) resized(value, false) }
        binding.size.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) = Unit
            override fun onStopTrackingTouch(slider: Slider) = resized(slider.value, true)
        })
        for (tool in EditTool.entries) {
            val button = EditToolItemBinding.inflate(layoutInflater, binding.tools, true).root
            button.setText(tool.label)
            button.setIconResource(tool.icon)
            button.setOnClickListener { choose(tool) }
            toolButtons[tool] = button
        }
        if (model.pdf == null) open() else refresh(true)
    }

    private fun open() {
        setReady(false)
        lifecycleScope.launch {
            val pdf = tools.open(name, intent.getStringExtra(EXTRA_URL).orEmpty()) ?: return@launch finish()
            tools.work {
                model.sizes = PdfEngine.pageSizes(pdf.file)
                // A form that cannot be read should not stop the rest of the editor.
                model.fields = runCatching { PdfEditor.fields(pdf.file) }.getOrDefault(emptyList())
                model.render = PageRender(pdf.file)
            } ?: return@launch finish()
            model.pdf = pdf
            val wanted = EditTool.entries[intent.getIntExtra(EXTRA_TOOL, 0)]
            model.tool = EditTool.MOVE
            if (wanted == EditTool.FORM) model.fields.firstOrNull()?.let { model.page = it.page }
            refresh(true)
            if (wanted != EditTool.MOVE) choose(wanted)
        }
    }

    private fun setReady(ready: Boolean) {
        (toolButtons.values + binding.save).forEach { it.isEnabled = ready }
        binding.undo.isEnabled = ready && model.history.canUndo
        binding.redo.isEnabled = ready && model.history.canRedo
    }

    /** Brings every part of the screen in line with the model. */
    private fun refresh(newPage: Boolean = false) {
        if (newPage) loadPage()
        val mark = model.mark
        val tool = model.tool ?: EditTool.MOVE
        setReady(true)
        toolButtons.forEach { (each, button) -> button.isChecked = each == tool }
        if (tool != shownTool) toolButtons[tool]?.let { button ->
            shownTool = tool
            binding.toolScroll.post { button.requestRectangleOnScreen(Rect(0, 0, button.width, button.height)) }
        }
        binding.hint.setText(tool.hint)
        val count = model.sizes.size
        binding.pager.isVisible = count > 1
        binding.position.text = getString(R.string.pdf_position, model.page + 1, count)
        binding.previous.isEnabled = model.page > 0
        binding.next.isEnabled = model.page < count - 1
        binding.selection.isVisible = mark != null
        binding.change.isVisible = mark?.kind == MarkKind.TEXT
        binding.toPages.isVisible = count > 1
        binding.find.isVisible = tool == EditTool.REDACT && mark == null
        showStyle(mark?.kind ?: if (tool == EditTool.TEXT) MarkKind.TEXT else drawingKind())
        binding.page.apply {
            draws = drawingKind()
            taps = tool == EditTool.TEXT || tool == EditTool.FORM
            showFields = tool == EditTool.FORM
            color = if (draws == MarkKind.HIGHLIGHT) model.marker else model.ink
            lineSize = model.lineSize
            update(
                model.state.marks.filter { it.page == model.page }, model.fields.filter { it.page == model.page },
                model.state.fields, model.selected
            )
        }
    }

    private fun drawingKind() = if (model.tool == EditTool.SHAPE) model.shape else model.tool?.kind

    private fun loadPage() {
        val index = model.page
        val pdf = model.pdf ?: return
        val render = model.render ?: return
        loading?.cancel()
        binding.busy.isVisible = true
        binding.page.words = emptyList()
        binding.page.show(null, model.sizes[index])
        loading = lifecycleScope.launch {
            val width = (resources.displayMetrics.widthPixels * 2).coerceAtMost(2400)
            val bitmap = withContext(Dispatchers.IO) { runCatching { render.draw(index, width) }.getOrNull() }
            binding.busy.isVisible = false
            binding.page.show(bitmap, model.sizes[index])
            if (bitmap == null) return@launch toast(R.string.pdf_failed)
            binding.page.words = withContext(Dispatchers.IO) {
                runCatching { PdfEngine.shownWords(pdf.file, index) }.getOrDefault(emptyList())
            }
        }
    }

    private fun goTo(page: Int) {
        if (page !in model.sizes.indices) return
        model.page = page
        model.selected = null
        refresh(true)
    }

    private fun choose(tool: EditTool) {
        model.selected = null
        when (tool) {
            EditTool.SIGN -> showPictures(Signatures.Kind.SIGNATURE)
            EditTool.STAMP -> showPictures(Signatures.Kind.STAMP)
            EditTool.SHAPE -> chooseShape()
            EditTool.FORM -> if (model.fields.isEmpty()) toast(R.string.form_none) else model.tool = tool
            else -> model.tool = tool
        }
        refresh()
    }

    private fun chooseShape() {
        val shapes = listOf(
            MarkKind.RECTANGLE to R.string.edit_rectangle, MarkKind.OVAL to R.string.edit_oval,
            MarkKind.LINE to R.string.edit_line, MarkKind.ARROW to R.string.edit_arrow
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.edit_shape)
            .setItems(shapes.map { getString(it.second) }.toTypedArray()) { _, which ->
                model.shape = shapes[which].first
                model.tool = EditTool.SHAPE
                refresh()
            }
            .show()
    }

    // Colour and size

    private fun showStyle(kind: MarkKind?) {
        val plain = kind == null || kind == MarkKind.PICTURE || kind == MarkKind.REDACT
        binding.style.isVisible = !plain
        if (plain || kind == null) return
        val palette = if (kind == MarkKind.HIGHLIGHT) MARKER_COLORS else INK_COLORS
        val chosen = model.mark?.color ?: if (kind == MarkKind.HIGHLIGHT) model.marker else model.ink
        binding.colors.removeAllViews()
        val touch = resources.getDimensionPixelSize(R.dimen.touch_target)
        for (color in palette) {
            binding.colors.addView(View(this).apply {
                background = swatch(color, color == chosen)
                contentDescription = getString(COLOR_NAMES.getValue(color))
                isSelected = color == chosen
                setOnClickListener { recolor(kind, color) }
            }, LinearLayout.LayoutParams(touch * 5 / 6, touch))
        }
        val sized = !kind.followsText
        binding.size.visibility = if (sized) View.VISIBLE else View.INVISIBLE
        if (!sized) return
        val (from, to) = if (kind == MarkKind.TEXT) 6f to 72f else 0.5f to 14f
        val value = model.mark?.let { if (it.kind == MarkKind.TEXT) TextArt.size(it) else it.size }
            ?: if (kind == MarkKind.TEXT) model.textSize else model.lineSize
        // The value has to fit the range at every moment, also between these lines.
        binding.size.apply {
            valueFrom = 0f
            valueTo = 1000f
            this.value = value.coerceIn(from, to)
            valueFrom = from
            valueTo = to
        }
    }

    private fun swatch(color: Int, chosen: Boolean): LayerDrawable {
        val density = resources.displayMetrics.density
        val ring = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setStroke((2 * density).toInt(), if (chosen) getColor(R.color.textColor) else Color.TRANSPARENT)
        }
        val dot = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(density.toInt().coerceAtLeast(1), getColor(R.color.outline))
        }
        return LayerDrawable(arrayOf(ring, dot)).apply {
            val across = (4 * density).toInt()
            val down = (8 * density).toInt()
            setLayerInset(0, across, down, across, down)
            setLayerInset(1, across * 2, down + across, across * 2, down + across)
        }
    }

    private fun recolor(kind: MarkKind, color: Int) {
        if (kind == MarkKind.HIGHLIGHT) model.marker = color else model.ink = color
        val mark = model.mark
        if (mark != null) replace(mark.copy(color = color)) else refresh()
    }

    private fun resized(value: Float, done: Boolean) {
        val mark = model.mark
        val text = if (mark != null) mark.kind == MarkKind.TEXT else model.tool == EditTool.TEXT
        if (text) model.textSize = value else model.lineSize = value
        if (mark == null) {
            binding.page.lineSize = model.lineSize
            return
        }
        // Only the end of the drag becomes a step that can be undone.
        if (!done) return
        if (!text) return replace(mark.copy(size = value))
        val scale = value / TextArt.size(mark)
        val area = mark.area
        replace(mark.copy(area = Area(area.left, area.top, area.left + area.width * scale, area.top + area.height * scale)))
    }

    // Changes

    private fun push(marks: List<Mark>) {
        model.history.push(model.state.copy(marks = marks))
        refresh()
    }

    private fun replace(mark: Mark) = push(model.state.marks.map { if (it.id == mark.id) mark else it })

    private fun add(mark: Mark, select: Boolean) {
        if (select) {
            model.selected = mark.id
            model.tool = EditTool.MOVE
        }
        push(model.state.marks + mark)
    }

    private fun step(move: History.() -> Unit) {
        model.history.move()
        if (model.mark == null) model.selected = null
        refresh()
    }

    private fun duplicate() {
        val mark = model.mark ?: return
        add(MarkMath.move(mark, 16f, 16f, model.sizes[mark.page]).copy(id = model.newId()), true)
    }

    private fun delete() {
        val id = model.selected ?: return
        model.selected = null
        push(model.state.marks.filter { it.id != id })
    }

    /** Puts the same signature, stamp or anything else on several pages at once. */
    private fun toPages() {
        val mark = model.mark ?: return
        val others = model.sizes.indices.filter { it != mark.page }
        val chosen = mutableSetOf<Int>()
        fun copy(pages: Collection<Int>) {
            if (pages.isEmpty()) return
            val from = model.sizes[mark.page]
            push(model.state.marks + pages.sorted().map { MarkMath.onto(mark, from, model.sizes[it], it, model.newId()) })
            Utils.showToast(this, getString(R.string.edit_added_pages, pages.size))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.edit_to_pages_title)
            .setMultiChoiceItems(others.map { getString(R.string.edit_page_number, it + 1) }.toTypedArray(), null) { _, which, on ->
                if (on) chosen += others[which] else chosen -= others[which]
            }
            .setPositiveButton(R.string.done) { _, _ -> copy(chosen) }
            .setNeutralButton(R.string.edit_all_pages) { _, _ -> copy(others) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    override fun onDrawn(kind: MarkKind, area: Area, points: List<Float>) {
        val color = if (kind == MarkKind.HIGHLIGHT) model.marker else if (kind == MarkKind.REDACT) Color.BLACK else model.ink
        val mark = Mark(model.newId(), model.page, kind, area, color, model.lineSize, points)
        add(mark, select = model.tool == EditTool.SHAPE)
    }

    override fun onSelected(id: Long?) {
        model.selected = id
        refresh()
    }

    override fun onChanged(mark: Mark) = replace(mark)

    override fun onTapped(x: Float, y: Float) {
        if (model.tool == EditTool.TEXT) askText(null, x, y)
    }

    private fun askText(old: Mark?, x: Float, y: Float) {
        val (layout, input) = tools.field(R.string.edit_text_title, old?.text.orEmpty(), false)
        input.inputType = input.inputType or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        input.filters = arrayOf(InputFilter.LengthFilter(2000))
        dialogWithKeyboard(input, MaterialAlertDialogBuilder(this)
            .setTitle(R.string.edit_text)
            .setView(tools.padded(layout))
            .setPositiveButton(R.string.done) { _, _ ->
                val text = input.text.toString().trim()
                if (text.isEmpty()) return@setPositiveButton
                val page = model.sizes[model.page]
                val room = (page.width - x - 8).coerceAtLeast(page.width / 4)
                val mark = TextArt.mark(
                    old?.id ?: model.newId(), model.page, text, old?.color ?: model.ink,
                    old?.let { TextArt.size(it) } ?: model.textSize, x, y, room
                )
                if (old == null) add(mark, true) else replace(mark)
            })
    }

    private fun dialogWithKeyboard(input: View, builder: MaterialAlertDialogBuilder) {
        val dialog = builder.setNegativeButton(R.string.cancel, null).create()
        @Suppress("DEPRECATION")
        dialog.window?.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        dialog.show()
        input.requestFocus()
    }

    // Forms

    private fun setField(name: String, value: String) {
        model.history.push(model.state.copy(fields = model.state.fields + (name to value)))
        refresh()
    }

    override fun onField(field: FormField) {
        val value = model.state.fields[field.name] ?: field.value
        when (field.kind) {
            FieldKind.TICK -> {
                // Choosing one of several round buttons again keeps it; a single tick box is switched off.
                val single = model.fields.count { it.name == field.name } == 1
                setField(field.name, if (value == field.on && single) "Off" else field.on)
            }
            FieldKind.CHOICE -> MaterialAlertDialogBuilder(this)
                .setTitle(field.label)
                .setSingleChoiceItems(field.options.toTypedArray(), field.options.indexOf(value)) { dialog, which ->
                    setField(field.name, field.options[which])
                    dialog.dismiss()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            FieldKind.TEXT -> {
                val (layout, input) = tools.field(R.string.edit_text_title, value, false)
                if (field.multiline) input.inputType = input.inputType or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                if (field.maxLength > 0) input.filters = arrayOf(InputFilter.LengthFilter(field.maxLength))
                input.setSelection(input.text?.length ?: 0)
                dialogWithKeyboard(input, MaterialAlertDialogBuilder(this)
                    .setTitle(field.label)
                    .setView(tools.padded(layout))
                    .setPositiveButton(R.string.done) { _, _ -> setField(field.name, input.text.toString()) })
            }
        }
    }

    // Signatures and stamps

    private fun place(key: String, picture: Bitmap, share: Float) {
        sheet?.dismiss()
        model.pictures[key] = picture
        val page = model.sizes[model.page]
        var width = page.width * share
        var height = width * picture.height / picture.width
        val most = page.height * 0.25f
        if (height > most) {
            width *= most / height
            height = most
        }
        val (x, y) = binding.page.middle()
        val area = Area(x - width / 2, y - height / 2, x + width / 2, y + height / 2)
        add(Mark(model.newId(), model.page, MarkKind.PICTURE, area, Color.BLACK, picture = key), true)
    }

    private fun showPictures(kind: Signatures.Kind) {
        val signing = kind == Signatures.Kind.SIGNATURE
        val share = if (signing) 0.35f else 0.3f
        val space = resources.getDimensionPixelSize(R.dimen.spacing_l)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(space, space, space, space)
        }
        fun text(value: Int, style: Int) = column.addView(TextView(this).apply {
            setText(value)
            TextViewCompat.setTextAppearance(this, style)
            setPadding(0, 0, 0, space * 3 / 4)
        })
        text(if (signing) R.string.sign_title else R.string.stamp_title, R.style.TextAppearance_App_Title)

        if (!signing) {
            val chips = ChipGroup(this)
            for ((label, color) in STAMPS) chips.addView(Chip(this).apply {
                setText(label)
                setTextColor(color)
                chipBackgroundColor = ColorStateList.valueOf(Color.WHITE)
                chipStrokeColor = ColorStateList.valueOf(color)
                chipStrokeWidth = 1.5f * resources.displayMetrics.density
                setEnsureMinTouchTargetSize(true)
                setOnClickListener { place("stamp:$label", Signatures.stamp(getString(label), "", color), share) }
            })
            column.addView(chips)
        }

        val saved = signatures.list(kind)
        if (signing && saved.isEmpty()) text(R.string.sign_empty, R.style.TextAppearance_App_Body)
        for (file in saved) {
            val picture = signatures.load(file) ?: continue
            EditPictureItemBinding.inflate(layoutInflater, column, true).apply {
                image.setImageBitmap(picture)
                root.contentDescription = getString(if (signing) R.string.sign_use else R.string.edit_stamp)
                root.setOnClickListener { place(file.path, picture, share) }
                remove.setOnClickListener {
                    MaterialAlertDialogBuilder(this@PdfEditActivity)
                        .setMessage(R.string.sign_delete)
                        .setPositiveButton(R.string.delete) { _, _ ->
                            file.delete()
                            column.removeView(root)
                        }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                }
            }
        }

        fun button(label: Int, icon: Int, tonal: Boolean, action: () -> Unit) = column.addView(
            MaterialButton(
                this, null,
                if (tonal) com.google.android.material.R.attr.materialButtonOutlinedStyle
                else com.google.android.material.R.attr.materialButtonStyle
            ).apply {
                setText(label)
                setIconResource(icon)
                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                minHeight = resources.getDimensionPixelSize(R.dimen.touch_target)
                setOnClickListener { action() }
            }, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        if (signing) {
            button(R.string.sign_draw, R.drawable.ic_edit, false) { drawSignature() }
            button(R.string.sign_photo, R.drawable.ic_image_gallary, true) {
                photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        } else button(R.string.stamp_new, R.drawable.ic_edit, false) { makeStamp() }

        sheet = BottomSheetDialog(this).apply {
            setContentView(androidx.core.widget.NestedScrollView(this@PdfEditActivity).apply { addView(column) })
            behavior.skipCollapsed = true
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
            show()
        }
    }

    private fun keep(kind: Signatures.Kind, picture: Bitmap, share: Float) {
        lifecycleScope.launch {
            val file = tools.work { signatures.add(kind, picture) } ?: return@launch
            place(file.path, picture, share)
        }
    }

    private fun drawSignature() {
        val pad = SignaturePad(this)
        val space = resources.getDimensionPixelSize(R.dimen.spacing_l)
        val colors = ChipGroup(this).apply { isSingleSelection = true; isSelectionRequired = true }
        listOf(Color.BLACK, INK_COLORS[1]).forEachIndexed { index, color ->
            colors.addView(Chip(this).apply {
                id = View.generateViewId()
                isCheckable = true
                isChecked = index == 0
                setText(COLOR_NAMES.getValue(color))
                chipIcon = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
                isCheckedIconVisible = false
                setOnClickListener { pad.setInk(color) }
            })
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(space, space / 2, space, 0)
            addView(pad, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (200 * resources.displayMetrics.density).toInt()))
            addView(colors)
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.sign_draw_title)
            .setView(column)
            .setPositiveButton(R.string.done) { _, _ -> pad.picture()?.let { keep(Signatures.Kind.SIGNATURE, it, 0.35f) } }
            .setNeutralButton(R.string.sign_clear, null)
            .setNegativeButton(R.string.cancel, null)
            // A stroke that ends beside the paper must not throw the signature away.
            .setCancelable(false)
            .show()
        val done = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
        done.isEnabled = false
        pad.onChange = { done.isEnabled = !pad.isEmpty }
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener { pad.clear() }
    }

    private fun signatureFromPhoto(uri: Uri) {
        lifecycleScope.launch {
            var empty = false
            val picture = tools.work {
                openPageSource(contentResolver, uri).use { Signatures.fromPhoto(it.load(0).bitmap) }.also { empty = it == null }
                    ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            } ?: return@launch
            if (empty) toast(R.string.sign_photo_failed) else keep(Signatures.Kind.SIGNATURE, picture, 0.35f)
        }
    }

    private fun makeStamp() {
        val (layout, input) = tools.field(R.string.stamp_text, "", false)
        input.filters = arrayOf(InputFilter.LengthFilter(40))
        val dated = MaterialSwitch(this).apply { setText(R.string.stamp_date) }
        var color = INK_COLORS[2]
        val colors = LinearLayout(this)
        val touch = resources.getDimensionPixelSize(R.dimen.touch_target)
        fun showColors() {
            colors.removeAllViews()
            for (each in INK_COLORS) {
                colors.addView(View(this).apply {
                    background = swatch(each, each == color)
                    contentDescription = getString(COLOR_NAMES.getValue(each))
                    setOnClickListener { color = each; showColors() }
                }, touch, touch)
            }
        }
        showColors()
        dialogWithKeyboard(input, MaterialAlertDialogBuilder(this)
            .setTitle(R.string.stamp_new)
            .setView(tools.padded(layout, dated, colors))
            .setPositiveButton(R.string.done) { _, _ ->
                val text = input.text.toString().trim()
                val date = if (dated.isChecked) DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date()) else ""
                if (text.isNotEmpty()) keep(Signatures.Kind.STAMP, Signatures.stamp(text, date, color), 0.3f)
            })
    }

    // Private information

    /** Reads every page, scanned ones with on-phone text recognition, and suggests what to cover. */
    private fun findPrivate() {
        val pdf = model.pdf ?: return
        val render = model.render ?: return
        var job: Job? = null
        val count = model.sizes.size
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.redact_find)
            .setMessage(getString(R.string.redact_searching, 1, count))
            .setNegativeButton(R.string.cancel) { _, _ -> job?.cancel() }
            .setCancelable(false)
            .show()
        job = lifecycleScope.launch {
            val hits = mutableListOf<PrivateHit>()
            var unread = 0
            try {
                withContext(Dispatchers.IO) {
                    // The Devanagari model reads Latin and Bangla text.
                    val reader = lazy { OcrEngine(applicationContext, listOf(OcrLanguage.BANGLA)) }
                    try {
                        for (index in 0 until count) {
                            ensureActive()
                            withContext(Dispatchers.Main) { dialog.setMessage(getString(R.string.redact_searching, index + 1, count)) }
                            try {
                                val words = PdfEngine.shownWords(pdf.file, index)
                                    .ifEmpty { recognize(reader.value, render, index) }
                                hits += PrivateInfo.find(index, words)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                unread++
                            }
                        }
                    } finally {
                        if (reader.isInitialized()) reader.value.close()
                    }
                }
            } finally {
                if (!isDestroyed) dialog.dismiss()
            }
            if (unread > 0) Utils.showToast(this@PdfEditActivity, getString(R.string.redact_unread, unread))
            else if (hits.isEmpty()) toast(R.string.redact_none)
            if (hits.isNotEmpty()) offer(hits)
        }
    }

    private suspend fun recognize(reader: OcrEngine, render: PageRender, index: Int): List<Box> {
        val size = model.sizes[index]
        val bitmap = render.draw(index, minOf(1800f, 2600f * size.width / size.height).toInt()) ?: throw java.io.IOException()
        reader.prepare { }
        val x = size.width / bitmap.width
        val y = size.height / bitmap.height
        return reader.words(bitmap).map { Box(it.text, it.left * x, it.top * y, it.right * x, it.bottom * y) }
    }

    private fun offer(hits: List<PrivateHit>) {
        val chosen = hits.indices.toMutableSet()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.redact_found)
            .setMultiChoiceItems(
                hits.map { getString(R.string.redact_item, it.text, it.page + 1) }.toTypedArray(), BooleanArray(hits.size) { true }
            ) { _, which, on -> if (on) chosen += which else chosen -= which }
            .setPositiveButton(R.string.redact_mark) { _, _ ->
                push(model.state.marks + chosen.sorted().flatMap { index ->
                    hits[index].areas.map { area ->
                        // A little more than the letters, for accents and tails.
                        Mark(model.newId(), hits[index].page, MarkKind.REDACT, area.grown(area.height * 0.12f), Color.BLACK)
                    }
                })
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // Leaving

    private fun close() {
        if (!model.history.canUndo) return finish()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pdf_discard)
            .setPositiveButton(R.string.pdf_discard_yes) { _, _ -> finish() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun save() {
        val state = model.state
        if (state == EditState()) return toast(R.string.edit_nothing)
        if (state.marks.none { it.kind == MarkKind.REDACT }) return write(state, "edited")
        MaterialAlertDialogBuilder(this)
            .setIcon(R.drawable.ic_warning)
            .setTitle(R.string.redact_save_title)
            .setMessage(R.string.redact_save_message)
            .setPositiveButton(R.string.save) { _, _ -> write(state, "redacted") }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun write(state: EditState, suffix: String) {
        val pdf = model.pdf ?: return
        val pictures = model.pictures.toMap()
        lifecycleScope.launch {
            val saved = tools.work {
                val out: File = PdfFiles.temp(applicationContext)
                PdfEditor.save(pdf.file, state, { pictures[it] }, { PdfFiles.temp(applicationContext) }, out)
                PdfFiles.save(applicationContext, out, PdfFiles.newName(pdf.name, suffix))
            } ?: return@launch
            tools.saved(saved)
            finish()
        }
    }

    private fun toast(message: Int) = Utils.showToast(this, getString(message))

    companion object {
        private const val EXTRA_NAME = "name"
        private const val EXTRA_URL = "url"
        private const val EXTRA_TOOL = "tool"

        val INK_COLORS = listOf(Color.BLACK, Color.rgb(21, 78, 190), Color.rgb(200, 30, 30), Color.rgb(20, 125, 60))
        val MARKER_COLORS = listOf(Color.rgb(255, 235, 59), Color.rgb(165, 235, 140), Color.rgb(255, 170, 200), Color.rgb(150, 215, 255))
        private val COLOR_NAMES = (INK_COLORS + MARKER_COLORS).zip(
            listOf(
                R.string.color_black, R.string.color_blue, R.string.color_red, R.string.color_green,
                R.string.color_yellow, R.string.color_green, R.string.color_pink, R.string.color_sky
            )
        ).toMap()
        private val STAMPS = listOf(
            R.string.stamp_approved to INK_COLORS[3], R.string.stamp_paid to INK_COLORS[3],
            R.string.stamp_received to INK_COLORS[1], R.string.stamp_draft to INK_COLORS[1],
            R.string.stamp_confidential to INK_COLORS[2], R.string.stamp_rejected to INK_COLORS[2]
        )

        fun intent(context: Context, name: String, url: String, tool: EditTool): Intent =
            Intent(context, PdfEditActivity::class.java)
                .putExtra(EXTRA_NAME, name).putExtra(EXTRA_URL, url).putExtra(EXTRA_TOOL, tool.ordinal)
    }
}
