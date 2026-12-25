package com.bugbd.pdfocr

import android.app.ActivityOptions
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import com.bugbd.pdfocr.ui.BaseActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.viewpager2.widget.ViewPager2
import com.bugbd.pdfocr.adapter.OnboardingAdapter
import com.bugbd.pdfocr.databinding.ActivityOnboardingBinding
import com.bugbd.pdfocr.ext.setDarkLightThem
import com.bugbd.pdfocr.helper.Constants
import com.bugbd.pdfocr.local_bd.PreferenceManager
import com.bugbd.pdfocr.model.OnboardingItem
import com.bugbd.pdfocr.ui.motionAllowed
import kotlin.math.abs

class OnboardingActivity : BaseActivity() {

    private lateinit var binding: ActivityOnboardingBinding
    private lateinit var adapter: OnboardingAdapter
    private lateinit var preferenceManager: PreferenceManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
        preferenceManager = PreferenceManager(this)
        if (preferenceManager.get(Constants.firstTimeVisit,false, Boolean::class)){
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        setDarkLightThem(preferenceManager.get("them", "", String::class))
        val items = listOf(
            OnboardingItem(R.drawable.outline_document_scanner_24, R.string.onboarding_scan_title, R.string.onboarding_scan_text),
            OnboardingItem(R.drawable.ic_ocr_file, R.string.onboarding_ocr_title, R.string.onboarding_ocr_text),
            OnboardingItem(R.drawable.ic_lock, R.string.onboarding_private_title, R.string.onboarding_private_text),
        )
        adapter = OnboardingAdapter(items)
        binding.viewPager.adapter = adapter
        binding.wormDotsIndicator.attachTo(binding.viewPager)

        val motion = motionAllowed(this)
        if (motion) {
            binding.viewPager.setPageTransformer { page, position -> page.alpha = 1f - abs(position).coerceAtMost(1f) }
        }
        binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                binding.btnNext.setText(if (position == items.lastIndex) R.string.get_started else R.string.next)
            }
        })

        binding.btnNext.setOnClickListener {
            if (binding.viewPager.currentItem < items.lastIndex) {
                binding.viewPager.setCurrentItem(binding.viewPager.currentItem + 1, motion)
            } else {
                preferenceManager.set(Constants.firstTimeVisit, true)
                val intent = Intent(this, MainActivity::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val options = ActivityOptions.makeCustomAnimation(this, android.R.anim.fade_in, android.R.anim.fade_out)
                    startActivity(intent, options.toBundle())
                } else {
                    startActivity(intent)
                    @Suppress("DEPRECATION")
                    overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                }
                finish()
            }
        }
    }
}
