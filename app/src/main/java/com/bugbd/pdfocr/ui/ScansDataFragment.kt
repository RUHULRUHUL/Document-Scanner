package com.bugbd.pdfocr.ui

import android.os.Bundle
import androidx.fragment.app.Fragment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.transition.TransitionManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.navigation.fragment.findNavController
import com.bugbd.pdfocr.MainActivity
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.adapter.QRScanAdapter
import com.bugbd.pdfocr.databinding.FragmentScansDataBinding
import com.bugbd.pdfocr.local_bd.PreferenceManager
import com.bugbd.pdfocr.local_bd.ScannerDB

class ScansDataFragment : Fragment() {
    private lateinit var binding: FragmentScansDataBinding
    private lateinit var preferenceManager: PreferenceManager
    private lateinit var scannerDB: ScannerDB
    private lateinit var adapter: QRScanAdapter
    
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {

        binding = FragmentScansDataBinding.inflate(layoutInflater)
        preferenceManager = PreferenceManager(requireContext())
        scannerDB = ScannerDB.getInstance(requireContext())

        setupRecyclerView()
        getScanResult()
        clickEvent()

        return binding.root
    }

    private fun setupRecyclerView() {
        adapter = QRScanAdapter(requireContext(), DocumentActions(this)::viewByName)
        binding.pdfRV.layoutManager = LinearLayoutManager(requireContext())
        binding.pdfRV.setHasFixedSize(true)
        binding.pdfRV.adapter = adapter
    }

    private fun getScanResult() {
        try {
            scannerDB.scannerDao().getAllScanHistory()
                .observe(viewLifecycleOwner) { list ->
                    TransitionManager.beginDelayedTransition(binding.root as ViewGroup)
                    if (list.isNullOrEmpty()) {
                        binding.emptyStateInclude.root.visibility = View.VISIBLE
                        binding.pdfRV.visibility = View.GONE
                    } else {
                        binding.emptyStateInclude.root.visibility = View.GONE
                        binding.pdfRV.visibility = View.VISIBLE
                        adapter.submitList(list)
                    }
                }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun clickEvent() {
        binding.icBack.setOnClickListener { findNavController().popBackStack() }
        binding.icScan.setOnClickListener {
            openCamera()
        }
        binding.emptyStateInclude.actionButton.setOnClickListener {
            openCamera()
        }

    }

    private fun openCamera() = (requireActivity() as MainActivity).actions.scanQr()
}
