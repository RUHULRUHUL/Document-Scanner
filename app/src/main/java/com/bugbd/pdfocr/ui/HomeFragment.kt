package com.bugbd.pdfocr.ui

import android.os.Bundle
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.asFlow
import androidx.lifecycle.lifecycleScope
import com.bugbd.pdfocr.MainActivity
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.adapter.PdfAdapter
import com.bugbd.pdfocr.databinding.FragmentHomeBinding
import com.bugbd.pdfocr.helper.Constants
import com.bugbd.pdfocr.library.LibraryRules
import com.bugbd.pdfocr.local_bd.PreferenceManager
import com.bugbd.pdfocr.local_bd.ScannerDB
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Calendar

/** Dashboard: quick actions, categories, storage used and the latest documents. */
class HomeFragment : Fragment() {
    private var binding: FragmentHomeBinding? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentHomeBinding.inflate(inflater, container, false).also { binding = it }.root

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val views = binding ?: return
        val main = requireActivity() as MainActivity
        val actions = main.actions

        views.appbar.tvTitle.setText(R.string.app_name)
        views.tvGreeting.setText(
            when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
                in 0..11 -> R.string.good_morning
                in 12..15 -> R.string.good_afternoon
                in 16..20 -> R.string.good_evening
                else -> R.string.good_night
            }
        )
        views.quickActions.apply {
            addCard(R.drawable.outline_create_new_folder_24, getString(R.string.tool_import)) { actions.importFiles() }
            addCard(R.drawable.ic_ocr_file, getString(R.string.tool_ocr), actions::readText)
            addCard(R.drawable.baseline_qr_code_2_24, getString(R.string.tool_qr_scan), actions::scanQr)
        }
        views.scanCard.setOnClickListener { actions.scanPdf() }
        views.seeAll.setOnClickListener { main.openDocuments(null) }
        views.emptyState.action.setOnClickListener { actions.scanPdf() }

        val documentActions = DocumentActions(this)
        val recent = PdfAdapter(requireContext(), documentActions::show)
        views.recentRV.adapter = recent

        val dao = ScannerDB.getInstance(requireContext()).scannerDao()
        viewLifecycleOwner.lifecycleScope.launch {
            dao.getScanFileList().asFlow().collectLatest { all ->
                val context = context ?: return@collectLatest
                val library = Library.read(context, all)
                views.loading.isVisible = false
                views.emptyState.root.isVisible = library.listed.isEmpty()
                views.seeAll.isVisible = library.listed.isNotEmpty()
                val folders = dao.allFolders()
                // Locked documents are not previewed on the front page.
                recent.updateItems(library.listed.filterNot { LibraryRules.locked(it, folders) }.take(RECENT))
                views.tvStorage.text = getString(
                    R.string.storage_used, library.listed.size, Formatter.formatShortFileSize(context, library.bytes)
                )
                views.categories.removeAllViews()
                Category.entries.forEach { category ->
                    val count = library.listed.count { Category.of(it.fileName) == category }
                    views.categories.addCard(category.icon, getString(R.string.category_count, getString(category.label), count)) {
                        main.openDocuments(category)
                    }
                }
            }
        }

        // The very first visit goes straight to the scanner, as before.
        val preferences = PreferenceManager(requireContext())
        if (preferences.get(Constants.isFirstTimeAutoCameraOpen, true, Boolean::class)) {
            preferences.set(Constants.isFirstTimeAutoCameraOpen, false)
            actions.scanPdf()
        }
    }

    private companion object {
        const val RECENT = 5
    }
}
