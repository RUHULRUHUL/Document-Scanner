package com.bugbd.pdfocr

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.NavigationUI
import com.bugbd.pdfocr.databinding.ActivityMainBinding
import com.bugbd.pdfocr.editor.Project
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.bugbd.pdfocr.ext.setDarkLightThem
import com.bugbd.pdfocr.local_bd.PreferenceManager
import com.bugbd.pdfocr.ui.BaseActivity
import com.bugbd.pdfocr.ui.Category
import com.bugbd.pdfocr.ui.Online
import com.bugbd.pdfocr.pdf.PdfTools
import com.bugbd.pdfocr.share.ShareTools
import com.bugbd.pdfocr.ui.ScanActions
import com.bugbd.pdfocr.viewmodel.HomeViewModel
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest

class MainActivity : BaseActivity() {
    private val viewModel: HomeViewModel by viewModels()
    private lateinit var binding: ActivityMainBinding

    private var adLoaded = false

    /** Scanning and importing. A field, so its result launchers are registered in time. */
    val actions = ScanActions(this) { busy -> binding.busy.isVisible = busy }
    val pdfTools = PdfTools(this)
    val share = ShareTools(this, pdfTools)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { viewModel.isLoading.value }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, 0)
            insets
        }

        val navHost = supportFragmentManager.findFragmentById(R.id.homeFragmentContainer) as NavHostFragment
        NavigationUI.setupWithNavController(binding.bottomNavigation, navHost.navController)
        // A tab may come back with a screen on top of it, such as the scan history; it is still that tab.
        binding.bottomNavigation.setOnItemSelectedListener {
            NavigationUI.onNavDestinationSelected(it, navHost.navController)
            true
        }
        // Tapping the open tab again leaves a screen opened on top of it, such as the scan history.
        binding.bottomNavigation.setOnItemReselectedListener { navHost.navController.popBackStack(it.itemId, false) }
        binding.scanButton.setOnClickListener { actions.scanPdf() }
        setDarkLightThem(PreferenceManager(this).get("them", "", String::class))
        binding.adView.adListener = object : AdListener() {
            override fun onAdLoaded() {
                adLoaded = true
                showAd()
            }
        }
        loadAd()
        Online.of(this).observe(this) { online ->
            showAd()
            // An ad that could not load without internet is asked for again.
            if (online && !adLoaded) loadAd()
        }
        if (savedInstanceState == null) offerUnsavedScan()
    }

    private fun loadAd() {
        if (!binding.adView.isLoading) binding.adView.loadAd(AdRequest.Builder().build())
    }

    private fun showAd() {
        binding.adView.isVisible = adLoaded && Online.of(this).value == true
    }

    /** A scan that was closed before saving is still on disk. */
    private fun offerUnsavedScan() {
        val draft = Project.unsaved(this) ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.unsaved_scan_title)
            .setMessage(getString(R.string.page_count, draft.pages.size))
            .setPositiveButton(R.string.open) { _, _ -> actions.edit(draft) }
            .setNegativeButton(R.string.discard) { _, _ -> draft.delete() }
            .setNeutralButton(R.string.not_now, null)
            .show()
    }

    /** The round button would cover the actions shown while documents are selected. */
    fun showScanButton(show: Boolean) {
        if (show) binding.scanButton.show() else binding.scanButton.hide()
    }

    /** Switches tabs the same way a tap on the bar does. */
    fun openTab(id: Int) {
        binding.bottomNavigation.selectedItemId = id
    }

    fun openDocuments(category: Category?) {
        viewModel.filter = category
        openTab(R.id.documentsFragment)
    }
}
