package com.bugbd.pdfocr

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.NavigationUI
import com.bugbd.pdfocr.databinding.ActivityMainBinding
import com.bugbd.pdfocr.ext.setDarkLightThem
import com.bugbd.pdfocr.local_bd.PreferenceManager
import com.bugbd.pdfocr.ui.BaseActivity
import com.bugbd.pdfocr.viewmodel.HomeViewModel
import com.google.android.gms.ads.AdRequest

class MainActivity : BaseActivity() {
    private val viewModel: HomeViewModel by viewModels()
    private lateinit var binding: ActivityMainBinding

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
        setDarkLightThem(PreferenceManager(this).get("them", "", String::class))
        binding.adView.loadAd(AdRequest.Builder().build())
    }
}
