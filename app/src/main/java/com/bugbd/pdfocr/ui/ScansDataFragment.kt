package com.bugbd.pdfocr.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.bugbd.pdfocr.MainActivity
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.adapter.QRScanAdapter
import com.bugbd.pdfocr.databinding.FragmentScansDataBinding
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.ScanHistory
import com.bugbd.pdfocr.share.CodeSheet
import com.bugbd.pdfocr.share.Codes
import com.bugbd.pdfocr.share.CreateCodeActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

/** Everything scanned: codes, which open again as a result, and documents. */
class ScansDataFragment : Fragment() {
    private var binding: FragmentScansDataBinding? = null
    private var history: List<ScanHistory> = emptyList()
    private var shown: List<ScanHistory> = emptyList()
    private val dao get() = ScannerDB.getInstance(requireContext()).scannerDao()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentScansDataBinding.inflate(inflater, container, false).also { binding = it }.root

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val views = binding ?: return
        val actions = (requireActivity() as MainActivity).actions
        val documents = DocumentActions(this)
        val open = { item: ScanHistory ->
            if (QRScanAdapter.isDocument(item)) documents.viewByName(item.title)
            else CodeSheet(requireActivity()).show(Codes.fromHistory(item.description), item.title)
            Unit
        }
        val adapter = QRScanAdapter(open) { item, anchor ->
            PopupMenu(requireContext(), anchor).apply {
                menu.add(0, 0, 0, R.string.open)
                menu.add(0, 1, 1, R.string.history_remove)
                setOnMenuItemClickListener {
                    if (it.itemId == 0) open(item) else remove(listOf(item))
                    true
                }
            }.show()
        }
        views.list.layoutManager = LinearLayoutManager(requireContext())
        views.list.adapter = adapter
        views.back.setOnClickListener { findNavController().popBackStack() }
        views.scan.setOnClickListener { actions.scanQr() }
        views.create.setOnClickListener { startActivity(Intent(requireContext(), CreateCodeActivity::class.java)) }
        views.clear.setOnClickListener { confirmClear() }
        views.filters.setOnCheckedStateChangeListener { _, _ -> render(adapter) }
        views.emptyState.message.setText(R.string.history_empty)
        views.emptyState.action.setText(R.string.tool_scan_code)
        views.emptyState.action.setIconResource(R.drawable.baseline_qr_code_scanner_24)
        views.emptyState.action.setOnClickListener { actions.scanQr() }
        dao.getAllScanHistory().observe(viewLifecycleOwner) {
            history = it.orEmpty()
            render(adapter)
        }
    }

    private fun render(adapter: QRScanAdapter) {
        val views = binding ?: return
        shown = when (views.filters.checkedChipId) {
            R.id.chipCodes -> history.filterNot(QRScanAdapter::isDocument)
            R.id.chipDocuments -> history.filter(QRScanAdapter::isDocument)
            else -> history
        }
        adapter.submitList(shown)
        views.clear.isVisible = shown.isNotEmpty()
        views.list.isVisible = shown.isNotEmpty()
        views.emptyState.root.isVisible = shown.isEmpty()
    }

    private fun remove(items: List<ScanHistory>) {
        val dao = dao
        viewLifecycleOwner.lifecycleScope.launch { items.forEach { dao.deleteScanHistory(it) } }
    }

    /** Clears only what the chosen filter shows. Documents themselves are never touched. */
    private fun confirmClear() {
        val items = shown
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.clear_history)
            .setMessage(getString(R.string.clear_history_message, items.size))
            .setPositiveButton(R.string.delete) { _, _ -> remove(items) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
