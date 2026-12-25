package com.bugbd.pdfocr.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.bugbd.pdfocr.MainActivity
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.databinding.FragmentToolsBinding
import com.bugbd.pdfocr.pdf.PdfAction
import com.bugbd.pdfocr.share.CreateCodeActivity
import com.bugbd.pdfocr.smart.SmartMode

/** Every tool that works today, grouped and searchable. Unfinished ones are not listed. */
class ToolsFragment : Fragment() {
    private class Tool(val group: Int, val icon: Int, val label: Int, val open: () -> Unit)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentToolsBinding.inflate(inflater, container, false).also(::setUp).root

    private fun setUp(views: FragmentToolsBinding) {
        val main = requireActivity() as MainActivity
        val actions = main.actions
        views.appbar.tvTitle.setText(R.string.tools)
        val smart = SmartMode.entries.map { Tool(R.string.group_smart, it.icon, it.label) { actions.smartScan(it) } }
        val basics = listOf(
            Tool(R.string.group_scan, R.drawable.outline_document_scanner_24, R.string.tool_scan_pdf, actions::scanPdf),
            Tool(R.string.group_scan, R.drawable.baseline_camera_24, R.string.tool_capture_image, actions::captureImage),
            Tool(R.string.group_convert, R.drawable.ic_ocr, R.string.tool_text_from_file, actions::readText),
            Tool(R.string.group_organize, R.drawable.ic_import, R.string.tool_import) { actions.importFiles() },
            Tool(R.string.group_organize, R.drawable.ic_documents, R.string.documents) { main.openDocuments(null) },
            Tool(R.string.group_organize, R.drawable.ic_printer_svg, R.string.option_print) { main.share.choosePrint() },
            Tool(R.string.group_codes, R.drawable.baseline_qr_code_scanner_24, R.string.tool_scan_code, actions::scanQr),
            Tool(R.string.group_codes, R.drawable.baseline_qr_code_2_24, R.string.tool_create_code) {
                startActivity(Intent(requireContext(), CreateCodeActivity::class.java))
            },
            Tool(R.string.group_codes, R.drawable.baseline_history_24, R.string.scans_data) {
                findNavController().navigate(R.id.scansDataFragment)
            },
        )

        val pdf = PdfAction.entries.map { Tool(it.group, it.icon, it.label) { main.pdfTools.start(it) } }
        // Grouping keeps the order of first appearance, so the Convert tools stay together.
        val tools = basics.filter { it.group == R.string.group_scan } + smart + pdf +
            basics.filter { it.group != R.string.group_scan }

        fun show(query: String) {
            views.groups.removeAllViews()
            val found = tools.filter { getString(it.label).contains(query.trim(), ignoreCase = true) }
            found.groupBy { it.group }.forEach { (group, items) ->
                views.groups.addView(TextView(requireContext()).apply {
                    setText(group)
                    TextViewCompat.setTextAppearance(this, R.style.TextAppearance_App_Section)
                    val space = resources.getDimensionPixelSize(R.dimen.spacing_s)
                    setPadding(space, space * 2, space, space / 2)
                    androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
                })
                views.groups.addView(GridLayout(requireContext()).apply {
                    columnCount = COLUMNS
                    items.forEach { addCard(it.icon, getString(it.label), it.open) }
                    // Keeps the cards of a short last row the same width as the others.
                    repeat((COLUMNS - items.size % COLUMNS) % COLUMNS) {
                        addView(View(context), GridLayout.LayoutParams().apply {
                            width = 0
                            columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                        })
                    }
                }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            views.noResults.isVisible = found.isEmpty()
        }
        views.search.doAfterTextChanged { show(it?.toString().orEmpty()) }
        show("")
    }

    private companion object {
        const val COLUMNS = 3
    }
}
