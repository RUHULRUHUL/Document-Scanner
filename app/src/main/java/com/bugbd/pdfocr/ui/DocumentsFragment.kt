package com.bugbd.pdfocr.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.bugbd.pdfocr.MainActivity
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.adapter.PdfAdapter
import com.bugbd.pdfocr.databinding.FragmentDocumentsBinding
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.viewmodel.HomeViewModel
import kotlinx.coroutines.launch

/** Every document, filtered by kind. */
class DocumentsFragment : Fragment() {
    private var binding: FragmentDocumentsBinding? = null
    private val viewModel: HomeViewModel by activityViewModels()
    private var library: Library? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentDocumentsBinding.inflate(inflater, container, false).also { binding = it }.root

    override fun onDestroyView() {
        binding = null
        library = null
        super.onDestroyView()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val views = binding ?: return
        views.appbar.tvTitle.setText(R.string.documents)
        val documentActions = DocumentActions(this)
        val adapter = PdfAdapter(requireContext(), documentActions::show)
        views.documentsRV.adapter = adapter
        views.emptyState.action.setOnClickListener { (requireActivity() as MainActivity).actions.scanPdf() }

        val chips = mapOf(
            views.chipAll.id to null,
            views.chipPdf.id to Category.PDF,
            views.chipImages.id to Category.IMAGE,
            views.chipText.id to Category.TEXT,
        )
        fun render() {
            val current = library ?: return
            val shown = current.documents.filter { viewModel.filter == null || Category.of(it.fileName) == viewModel.filter }
            adapter.updateItems(shown)
            views.loading.isVisible = false
            views.emptyState.root.isVisible = shown.isEmpty()
            views.notice.isVisible = current.unreadable > 0
            views.notice.text = getString(R.string.unreadable_documents, current.unreadable)
        }
        views.filters.check(chips.entries.first { it.value == viewModel.filter }.key)
        views.filters.setOnCheckedStateChangeListener { _, checked ->
            viewModel.filter = chips[checked.firstOrNull()]
            render()
        }

        ScannerDB.getInstance(requireContext()).scannerDao().getScanFileList().observe(viewLifecycleOwner) { all ->
            viewLifecycleOwner.lifecycleScope.launch {
                library = Library.read(context ?: return@launch, all)
                render()
            }
        }
    }
}
