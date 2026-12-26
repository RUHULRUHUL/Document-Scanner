package com.bugbd.pdfocr.ui

import android.content.Context
import android.content.res.Configuration
import com.bugbd.pdfocr.settings.AppSettings
import com.bugbd.pdfocr.settings.TextSize
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.local_bd.PreferenceManager
import com.google.android.material.color.DynamicColors

/** Accent colors. DYNAMIC follows the wallpaper and needs Android 12; the others work everywhere. */
enum class Accent(val overlay: Int, val label: Int) {
    TEAL(0, R.string.accent_teal),
    BLUE(R.style.ThemeOverlay_App_Accent_Blue, R.string.accent_blue),
    GREEN(R.style.ThemeOverlay_App_Accent_Green, R.string.accent_green),
    PURPLE(R.style.ThemeOverlay_App_Accent_Purple, R.string.accent_purple),
    ORANGE(R.style.ThemeOverlay_App_Accent_Orange, R.string.accent_orange),
    DYNAMIC(0, R.string.accent_dynamic);

    companion object {
        const val KEY = "accent"

        fun available() = entries.filter { it != DYNAMIC || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }

        fun current(preferences: PreferenceManager): Accent {
            val saved = preferences.get(KEY, TEAL.name, String::class)
            return available().firstOrNull { it.name == saved } ?: TEAL
        }
    }
}

abstract class BaseActivity : AppCompatActivity() {
    private var accent = Accent.TEAL
    private var textSize = TextSize.NORMAL

    override fun attachBaseContext(base: Context) {
        textSize = AppSettings(base).textSize
        if (textSize == TextSize.NORMAL) return super.attachBaseContext(base)
        // On top of the size chosen for the whole phone, not instead of it.
        val configuration = Configuration()
        configuration.fontScale = base.resources.configuration.fontScale * textSize.scale
        super.attachBaseContext(base.createConfigurationContext(configuration))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        accent = Accent.current(PreferenceManager(this))
        if (accent.overlay != 0) theme.applyStyle(accent.overlay, true)
        if (accent == Accent.DYNAMIC) DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        // Screens left open behind Settings pick up a new accent or text size when they come back.
        if (accent != Accent.current(PreferenceManager(this)) || textSize != AppSettings(this).textSize) recreate()
    }
}
