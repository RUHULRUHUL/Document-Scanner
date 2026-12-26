package com.bugbd.pdfocr.ui

import android.os.Build
import android.provider.Settings
import android.text.InputFilter
import android.text.format.Formatter
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import com.bugbd.pdfocr.databinding.SettingSwitchRowBinding
import com.bugbd.pdfocr.editor.Filter
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.library.LibraryStore
import com.bugbd.pdfocr.library.Lock
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.ocr.OcrLanguage
import com.bugbd.pdfocr.ocr.Translator
import com.bugbd.pdfocr.pdf.Compression
import com.bugbd.pdfocr.pdf.PaperSize
import com.bugbd.pdfocr.settings.AppSettings
import com.bugbd.pdfocr.settings.BackupState
import com.bugbd.pdfocr.settings.BackupViewModel
import com.bugbd.pdfocr.settings.ImageQuality
import com.bugbd.pdfocr.settings.TextSize
import com.bugbd.pdfocr.smart.SmartMode
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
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
    private lateinit var settings: AppSettings
    private val backups: BackupViewModel by viewModels()
    private var progress: AlertDialog? = null

    private val backupTarget = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        if (it != null) backups.backUp(it)
    }

    // Some file managers do not know a zip by its type, so any file can be chosen and is then checked.
    private val backupSource = registerForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) backups.restore(it)
    }
    @SuppressLint("SetTextI18n")
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {

        binding = FragmentSettingsBinding.inflate(layoutInflater)
        preferenceManager = PreferenceManager(requireContext())
        scannerDB = ScannerDB.getInstance(requireContext())
        settings = AppSettings(requireContext())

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

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        backups.state.observe(viewLifecycleOwner, ::showBackup)
    }

    override fun onResume() {
        super.onResume()
        // These can change outside the app, or on another tab.
        notificationRows()
        measureSpace()
        countModels()
    }

    override fun onDestroyView() {
        progress?.dismiss()
        progress = null
        super.onDestroyView()
    }

    private fun clickEvent() {
        appearanceRows()
        scannerRows()
        textAndPdfRows()
        storageRows()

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
                        measureSpace()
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
            binding.themeRow, R.drawable.ic_view, R.string.theme, themes.map { getString(it.second) },
            themes.indexOfFirst { it.first == preferenceManager.get("them", "", String::class) }.coerceAtLeast(0)
        ) {
            preferenceManager.set("them", themes[it].first)
            setDarkLightThem(themes[it].first)
        }

        val accents = Accent.available()
        choiceRow(
            binding.accentRow, R.drawable.ic_highlight, R.string.accent_color, accents.map { getString(it.label) },
            accents.indexOf(Accent.current(preferenceManager))
        ) {
            preferenceManager.set(Accent.KEY, accents[it].name)
            requireActivity().recreate()
        }

        choiceRow(
            binding.textSizeRow, R.drawable.ic_text, R.string.text_size,
            listOf(R.string.size_small, R.string.size_normal, R.string.size_large, R.string.size_largest).map(::getString),
            settings.textSize.ordinal
        ) {
            settings.textSize = TextSize.entries[it]
            requireActivity().recreate()
        }

        // "" follows the phone's language. Language names are written in their own script.
        val languages = listOf("" to getString(R.string.theme_system), "en" to "English", "bn" to "বাংলা", "ar" to "العربية")
        val current = AppCompatDelegate.getApplicationLocales()[0]?.language.orEmpty()
        choiceRow(
            binding.languageRow, R.drawable.ic_language, R.string.language, languages.map { it.second },
            languages.indexOfFirst { it.first == current }.coerceAtLeast(0)
        ) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(languages[it].first))
        }
    }

    private fun scannerRows() {
        // A collage starts from the gallery, so it is not something the Scan button can open.
        val modes = listOf(null) + SmartMode.entries.filter { it != SmartMode.COLLAGE }
        choiceRow(
            binding.scanModeRow, R.drawable.outline_document_scanner_24, R.string.scan_mode,
            modes.map { getString(it?.label ?: R.string.scan_mode_scanner) }, modes.indexOf(settings.scanMode).coerceAtLeast(0)
        ) { settings.scanMode = modes[it] }

        val filters = listOf(null) + Filter.entries.filter { it != Filter.ORIGINAL }
        choiceRow(
            binding.scanFilterRow, R.drawable.ic_tune, R.string.scan_filter,
            filters.map { getString(it?.label ?: R.string.scan_filter_as_taken) }, filters.indexOf(settings.scanFilter).coerceAtLeast(0)
        ) { settings.scanFilter = filters[it] }

        choiceRow(
            binding.qualityRow, R.drawable.ic_photo, R.string.image_quality,
            listOf(R.string.quality_small, R.string.quality_standard, R.string.quality_best).map(::getString),
            settings.imageQuality.ordinal
        ) { settings.imageQuality = ImageQuality.entries[it] }

        row(binding.nameRow, R.drawable.ic_rename_file, R.string.file_naming, example(settings.namePrefix)) { askName() }

        switchRow(
            binding.autoCaptureRow, R.drawable.baseline_camera_24, R.string.auto_capture_title,
            R.string.auto_capture_about, settings.autoCapture
        ) { settings.autoCapture = it }
        switchRow(
            binding.autoCropRow, R.drawable.ic_crop, R.string.auto_crop_title,
            R.string.auto_crop_about, settings.autoCrop
        ) { settings.autoCrop = it }
    }

    private fun example(prefix: String) =
        AppSettings.scanName(prefix.ifBlank { AppSettings.DEFAULT_PREFIX }, System.currentTimeMillis(), "pdf")

    private fun askName() {
        val input = TextInputEditText(requireContext()).apply {
            setText(settings.namePrefix)
            setSingleLine()
            filters = arrayOf(InputFilter.LengthFilter(40))
        }
        val field = TextInputLayout(requireContext()).apply {
            hint = getString(R.string.file_naming_word)
            val side = resources.getDimensionPixelSize(R.dimen.spacing_xl)
            setPadding(side, side / 2, side, 0)
            helperText = getString(R.string.file_naming_example, example(settings.namePrefix))
            addView(input)
        }
        input.doAfterTextChanged { field.helperText = getString(R.string.file_naming_example, example(it.toString().trim())) }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.file_naming)
            .setView(field)
            .setPositiveButton(R.string.save) { _, _ ->
                settings.namePrefix = input.text.toString()
                binding.nameRow.value.text = example(settings.namePrefix)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun textAndPdfRows() {
        fun chosen() = OcrLanguage.entries.filter { it in settings.ocrLanguages }.joinToString { it.label }
        row(binding.ocrRow, R.drawable.ic_ocr, R.string.ocr_languages, chosen()) {
            val picked = OcrLanguage.entries.map { it in settings.ocrLanguages }.toBooleanArray()
            val dialog = MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.ocr_languages)
                .setMultiChoiceItems(OcrLanguage.entries.map { it.label }.toTypedArray(), picked) { dialog, which, on ->
                    picked[which] = on
                    (dialog as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = picked.any { it }
                }
                .setPositiveButton(R.string.save) { _, _ ->
                    settings.ocrLanguages = OcrLanguage.entries.filterIndexed { i, _ -> picked[i] }.toSet()
                    binding.ocrRow.value.text = chosen()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = picked.any { it }
        }

        row(binding.modelsRow, R.drawable.ic_translate, R.string.models_title, "") { showModels() }

        choiceRow(
            binding.pageSizeRow, R.drawable.ic_pages, R.string.default_page_size,
            listOf(R.string.pdf_a4, R.string.pdf_letter, R.string.pdf_fit).map(::getString), settings.pageSize.ordinal
        ) { settings.pageSize = PaperSize.entries[it] }

        choiceRow(
            binding.compressionRow, R.drawable.ic_compress, R.string.default_compression,
            listOf(R.string.pdf_small, R.string.pdf_balanced, R.string.pdf_best).map(::getString), settings.compression.ordinal
        ) { settings.compression = Compression.entries[it] }
    }

    /** English is part of the translator itself, so it is never listed. */
    private suspend fun downloadedModels(): Set<String> =
        RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java).await()
            .map { it.language }.filter { it != "en" }.toSet()

    private fun countModels() {
        viewLifecycleOwner.lifecycleScope.launch {
            val count = runCatching { downloadedModels().size }.getOrNull() ?: return@launch
            binding.modelsRow.value.text = getString(R.string.models_value, count)
        }
    }

    private fun showModels() {
        viewLifecycleOwner.lifecycleScope.launch {
            val here = requireContext().resources.configuration.locales[0]
            fun name(code: String) = Locale(code).getDisplayLanguage(here)
            val downloaded = runCatching { downloadedModels() }.getOrNull()
                ?: return@launch toast(getString(R.string.models_failed))
            val codes = Translator.LANGUAGES.filter { it != "en" }
            val labels = codes.map {
                getString(if (it in downloaded) R.string.models_downloaded else R.string.models_missing, name(it))
            }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.models_title)
                .setItems(labels.toTypedArray()) { _, which ->
                    val code = codes[which]
                    if (code !in downloaded) downloadModel(code, name(code))
                    else MaterialAlertDialogBuilder(requireContext())
                        .setMessage(getString(R.string.models_remove, name(code)))
                        .setPositiveButton(R.string.remove) { _, _ -> removeModel(code) }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun downloadModel(code: String, name: String) {
        val waiting = busy(getString(R.string.models_downloading, name))
        val job = viewLifecycleOwner.lifecycleScope.launch {
            try {
                RemoteModelManager.getInstance()
                    .download(TranslateRemoteModel.Builder(code).build(), DownloadConditions.Builder().build()).await()
                countModels()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(getString(R.string.models_failed))
            } finally {
                waiting.dismiss()
            }
        }
        // Cancelling stops the waiting; Android may still finish the download.
        waiting.setOnCancelListener { job.cancel() }
    }

    private fun removeModel(code: String) {
        viewLifecycleOwner.lifecycleScope.launch {
            val removed = runCatching {
                RemoteModelManager.getInstance().deleteDownloadedModel(TranslateRemoteModel.Builder(code).build()).await()
            }
            if (removed.isFailure) toast(getString(R.string.models_failed))
            countModels()
        }
    }

    private fun notificationRows() {
        val context = requireContext()
        val manager = NotificationManagerCompat.from(context)
        val allowed = manager.areNotificationsEnabled()
        val channel = manager.getNotificationChannelCompat(Utils.channelID)
        val on = allowed && channel?.importance != NotificationManagerCompat.IMPORTANCE_NONE
        row(
            binding.newsRow, R.drawable.ic_info, R.string.notify_news,
            getString(if (on) R.string.state_on else R.string.state_off)
        ) { openNotificationSettings(Utils.channelID.takeIf { allowed }) }
        row(
            binding.permissionRow, R.drawable.ic_app_setting, R.string.notify_permission,
            getString(if (allowed) R.string.state_allowed else R.string.state_blocked)
        ) { openNotificationSettings(null) }
    }

    /** Android's own screens hold the switches, so they also work while the app is closed. */
    private fun openNotificationSettings(channel: String?) {
        val context = requireContext()
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(if (channel == null) Settings.ACTION_APP_NOTIFICATION_SETTINGS else Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, channel)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        }
        startActivity(intent)
    }

    private fun storageRows() {
        row(binding.spaceRow, R.drawable.ic_folder, R.string.space_used, "") { measureSpace() }

        row(binding.cacheRow, R.drawable.ic_eraser, R.string.clear_cache, getString(R.string.clear_cache_about)) {
            val context = requireContext().applicationContext
            viewLifecycleOwner.lifecycleScope.launch {
                withContext(Dispatchers.IO) { context.cacheDir.listFiles()?.forEach { it.deleteRecursively() } }
                toast(getString(R.string.cache_cleared))
                measureSpace()
            }
        }

        trashRow()
        row(binding.backupRow, R.drawable.ic_save, R.string.backup, getString(R.string.backup_about)) { askBackup() }
        row(binding.restoreRow, R.drawable.ic_restore, R.string.restore_backup, getString(R.string.restore_about)) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.restore_backup)
                .setMessage(R.string.restore_message)
                .setPositiveButton(R.string.restore_choose) { _, _ -> backupSource.launch(arrayOf("*/*")) }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun trashRow() {
        val periods = listOf(7, 15, 30, 90, 0)
        val labels = periods.map { if (it == 0) getString(R.string.trash_forever) else getString(R.string.trash_days, it) }
        choiceRow(
            binding.trashRow, R.drawable.ic_delete, R.string.trash_period, labels,
            periods.indexOf(settings.trashDays).coerceAtLeast(0)
        ) { picked ->
            val days = periods[picked]
            val context = requireContext().applicationContext
            viewLifecycleOwner.lifecycleScope.launch {
                val store = LibraryStore(context)
                val old = withContext(Dispatchers.IO) { store.expired(System.currentTimeMillis(), days) }
                if (old.isEmpty()) {
                    settings.trashDays = days
                    return@launch
                }
                // A shorter period would delete these without warning at the next start.
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.trash_period)
                    .setMessage(getString(R.string.trash_now, old.size))
                    .setPositiveButton(R.string.delete) { _, _ ->
                        settings.trashDays = days
                        viewLifecycleOwner.lifecycleScope.launch {
                            store.purge(days = days)
                            measureSpace()
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .setOnDismissListener { if (view != null) trashRow() }
                    .show()
            }
        }
    }

    private fun measureSpace() {
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val sizes = withContext(Dispatchers.IO) {
                fun size(file: File) = file.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
                val (trashed, kept) = scannerDB.scannerDao().allScanFiles().partition { it.deletedAt > 0 }
                fun total(documents: List<ScanFile>) =
                    documents.sumOf { DocumentStore.fileFor(context, it.fileUrl)?.length() ?: 0L }
                listOf(total(kept), size(Project.root(context)), total(trashed), size(context.cacheDir))
            }.map { Formatter.formatShortFileSize(context, it) }
            binding.spaceRow.value.text = getString(R.string.space_value, sizes[0], sizes[1], sizes[2], sizes[3])
        }
    }

    private fun askBackup() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.backup)
            .setMessage(R.string.backup_warning)
            .setPositiveButton(R.string.backup_choose) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    val dao = scannerDB.scannerDao()
                    val locked = dao.allScanFiles().any { it.locked } || dao.allFolders().any { it.locked }
                    val choose = {
                        backupTarget.launch(AppSettings.scanName("HD Scanner backup", System.currentTimeMillis(), "zip"))
                    }
                    // The file opens locked documents too, so the lock is asked first.
                    if (locked) Lock.ask(requireActivity(), choose) else choose()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showBackup(state: BackupState) {
        progress?.dismiss()
        progress = null
        when (state) {
            BackupState.Idle -> Unit
            is BackupState.Running -> progress = busy(getString(state.message)).apply { setCancelable(false) }
            is BackupState.Finished -> {
                val message = state.result?.let { getString(state.message, it.done, it.skipped) } ?: getString(state.message)
                MaterialAlertDialogBuilder(requireContext()).setMessage(message).setPositiveButton(R.string.ok, null).show()
                backups.state.value = BackupState.Idle
                measureSpace()
            }
        }
    }

    private fun busy(message: String): AlertDialog {
        val bar = LinearProgressIndicator(requireContext()).apply { isIndeterminate = true }
        val side = resources.getDimensionPixelSize(R.dimen.spacing_xl)
        val box = FrameLayout(requireContext()).apply {
            setPadding(side, side / 2, side, side)
            addView(bar)
        }
        return MaterialAlertDialogBuilder(requireContext()).setMessage(message).setView(box).show()
    }

    private fun toast(message: String) = Utils.showToast(requireContext(), message)

    private fun row(row: SettingChoiceRowBinding, icon: Int, title: Int, value: CharSequence, onClick: () -> Unit) {
        row.icon.setImageResource(icon)
        row.title.setText(title)
        row.value.text = value
        row.root.setOnClickListener { onClick() }
    }

    private fun switchRow(row: SettingSwitchRowBinding, icon: Int, title: Int, about: Int, on: Boolean, onChange: (Boolean) -> Unit) {
        row.icon.setImageResource(icon)
        row.title.setText(title)
        row.value.setText(about)
        row.toggle.isChecked = on
        // The whole row is the switch, so a screen reader hears its name and state together.
        ViewCompat.setStateDescription(row.root, getString(if (on) R.string.state_on else R.string.state_off))
        row.root.setOnClickListener {
            row.toggle.toggle()
            ViewCompat.setStateDescription(row.root, getString(if (row.toggle.isChecked) R.string.state_on else R.string.state_off))
            onChange(row.toggle.isChecked)
        }
    }

    private fun choiceRow(row: SettingChoiceRowBinding, icon: Int, title: Int, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
        var chosen = selected
        row(row, icon, title, options[chosen]) {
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
