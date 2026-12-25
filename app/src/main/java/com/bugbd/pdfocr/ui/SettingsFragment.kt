package com.bugbd.pdfocr.ui

import android.annotation.SuppressLint
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.bugbd.pdfocr.databinding.SettingChoiceRowBinding
import com.bugbd.pdfocr.helper.DocumentStore
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.fragment.app.Fragment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.editor.Project
import com.bugbd.pdfocr.databinding.FragmentSettingsBinding
import com.bugbd.pdfocr.ext.setDarkLightThem
import com.bugbd.pdfocr.local_bd.PreferenceManager
import com.bugbd.pdfocr.local_bd.ScannerDB
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsFragment : Fragment() {
    private lateinit var binding: FragmentSettingsBinding
    private lateinit var preferenceManager: PreferenceManager
    private lateinit var scannerDB: ScannerDB
    @SuppressLint("SetTextI18n")
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {

        binding = FragmentSettingsBinding.inflate(layoutInflater)
        preferenceManager = PreferenceManager(requireContext())
        scannerDB = ScannerDB.getInstance(requireContext())

        if (isAdded){
            try {
                binding.appbar.tvTitle.text = requireContext().getString(R.string.settings)
                val context = requireContext()
                val packageManager = context.packageManager
                val packageInfo = packageManager.getPackageInfo(context.packageName, 0)
                val appName = packageManager.getApplicationLabel(context.applicationInfo).toString()
                val versionName = packageInfo.versionName
                binding.appNameText.text = appName
                binding.appVersionText.text = getString(R.string.version, versionName)
            }catch (e: Exception){
                e.printStackTrace()
            }
        }

        clickEvent()

        return binding.root
    }

    private fun clickEvent() {
        appearanceRows()

        // ✅ Privacy Policy
        binding.privacyPolicy.setOnClickListener {
            val intent = Intent(Intent.ACTION_VIEW, "https://sites.google.com/view/pdf-ocr".toUri())
            startActivity(intent)
        }

        // ✅ Share App
        binding.shareApp.setOnClickListener {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, getString(R.string.app_name))
                putExtra(
                    Intent.EXTRA_TEXT,
                    getString(R.string.share_app_text, "https://play.google.com/store/apps/details?id=${requireContext().packageName}")
                )
            }
            startActivity(Intent.createChooser(shareIntent, getString(R.string.share_app)))
        }

        // ✅ Rate & Review
        binding.rateApp.setOnClickListener {
            val uri = Uri.parse("market://details?id=${requireContext().packageName}")
            val goToMarket = Intent(Intent.ACTION_VIEW, uri)
            try {
                startActivity(goToMarket)
            } catch (e: ActivityNotFoundException) {
                startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://play.google.com/store/apps/details?id=${requireContext().packageName}")
                    )
                )
            }
        }

        binding.deleteLayout.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.clear_data)
                .setMessage(R.string.clear_data_message)
                .setPositiveButton(R.string.delete) { _, _ ->
                    val context = requireContext().applicationContext
                    viewLifecycleOwner.lifecycleScope.launch {
                        withContext(Dispatchers.IO) {
                            scannerDB.clearAllTables()
                            DocumentStore.folder(context).deleteRecursively()
                            Project.root(context).deleteRecursively()
                        }
                        Toast.makeText(context, R.string.data_cleared, Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun appearanceRows() {
        val themes = listOf("" to R.string.theme_system, "light" to R.string.theme_light, "dark" to R.string.theme_dark)
        choiceRow(
            binding.themeRow, R.string.theme, themes.map { getString(it.second) },
            themes.indexOfFirst { it.first == preferenceManager.get("them", "", String::class) }.coerceAtLeast(0)
        ) {
            preferenceManager.set("them", themes[it].first)
            setDarkLightThem(themes[it].first)
        }

        val accents = Accent.available()
        choiceRow(
            binding.accentRow, R.string.accent_color, accents.map { getString(it.label) },
            accents.indexOf(Accent.current(preferenceManager))
        ) {
            preferenceManager.set(Accent.KEY, accents[it].name)
            requireActivity().recreate()
        }

        // "" follows the phone's language. Language names are written in their own script.
        val languages = listOf("" to getString(R.string.theme_system), "en" to "English", "bn" to "বাংলা", "ar" to "العربية")
        val current = AppCompatDelegate.getApplicationLocales()[0]?.language.orEmpty()
        choiceRow(
            binding.languageRow, R.string.language, languages.map { it.second },
            languages.indexOfFirst { it.first == current }.coerceAtLeast(0)
        ) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(languages[it].first))
        }
    }

    private fun choiceRow(row: SettingChoiceRowBinding, title: Int, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
        var chosen = selected
        row.title.setText(title)
        row.value.text = options[chosen]
        row.root.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(title)
                .setSingleChoiceItems(options.toTypedArray(), chosen) { dialog, which ->
                    dialog.dismiss()
                    if (which != chosen) {
                        chosen = which
                        row.value.text = options[which]
                        onPick(which)
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }
}
