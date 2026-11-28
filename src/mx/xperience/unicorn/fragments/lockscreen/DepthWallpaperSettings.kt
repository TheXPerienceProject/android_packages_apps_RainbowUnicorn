/*
 * SPDX-FileCopyrightText: 2026 The XPerience Project
 * SPDX-License-Identifier: Apache-2.0
 */

package mx.xperience.unicorn.fragments.lockscreen

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.UserHandle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.preference.Preference
import com.android.internal.logging.nano.MetricsProto
import com.android.settings.R
import com.android.settings.SettingsPreferenceFragment
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt
import mx.xperience.framework.preference.SystemSettingListPreference
import mx.xperience.framework.preference.SystemSettingSwitchPreference
import mx.xperience.unicorn.providers.DepthWallpaperProvider

/**
 * Lockscreen Depth Wallpaper settings (global for all lockscreen clocks).
 */
class DepthWallpaperSettings : SettingsPreferenceFragment(), Preference.OnPreferenceChangeListener {

    private var enabledPref: SystemSettingSwitchPreference? = null
    private var modePref: SystemSettingListPreference? = null
    private var pickSubjectPref: Preference? = null
    private var reextractPref: Preference? = null
    private var imagePickerLauncher: ActivityResultLauncher<Array<String>>? = null
    private val ioExecutor = Executors.newSingleThreadExecutor()

    override fun onCreate(icicle: Bundle?) {
        super.onCreate(icicle)
        addPreferencesFromResource(R.xml.depth_wallpaper_settings)

        enabledPref = findPreference(KEY_ENABLED)
        modePref = findPreference(KEY_MODE)
        pickSubjectPref = findPreference(KEY_PICK_SUBJECT)
        reextractPref = findPreference(KEY_REEXTRACT)

        modePref?.onPreferenceChangeListener = this

        imagePickerLauncher =
            registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
                if (uri != null) {
                    saveCustomSubjectFromUri(uri)
                }
            }

        pickSubjectPref?.setOnPreferenceClickListener {
            imagePickerLauncher?.launch(arrayOf("image/*"))
            true
        }

        reextractPref?.setOnPreferenceClickListener {
            val ctx = context ?: return@setOnPreferenceClickListener false
            Settings.System.putLongForUser(
                ctx.contentResolver,
                SETTING_UPDATED,
                System.currentTimeMillis(),
                UserHandle.USER_CURRENT,
            )
            Toast.makeText(ctx, R.string.dw_reextract_done, Toast.LENGTH_SHORT).show()
            true
        }

        updateModeDependents(readCurrentMode())
    }

    override fun onDestroy() {
        super.onDestroy()
        ioExecutor.shutdownNow()
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        if (preference === modePref) {
            val mode = (newValue as? String)?.toIntOrNull() ?: MODE_AUTO
            updateModeDependents(mode)
            context?.let { ctx ->
                Settings.System.putLongForUser(
                    ctx.contentResolver,
                    SETTING_UPDATED,
                    System.currentTimeMillis(),
                    UserHandle.USER_CURRENT,
                )
            }
            return true
        }
        return false
    }

    private fun readCurrentMode(): Int {
        val ctx = context ?: return MODE_AUTO
        return Settings.System.getIntForUser(
            ctx.contentResolver,
            KEY_MODE,
            MODE_AUTO,
            UserHandle.USER_CURRENT,
        )
    }

    private fun updateModeDependents(mode: Int) {
        val isCustom = mode == MODE_CUSTOM
        pickSubjectPref?.isVisible = isCustom
        reextractPref?.isVisible = !isCustom
        val hasCustomFile =
            context?.let {
                File(
                    File(it.filesDir, DepthWallpaperProvider.SUBDIR_NAME),
                    DepthWallpaperProvider.SUBJECT_FILE_NAME,
                ).exists()
            } == true
        if (isCustom && hasCustomFile) {
            pickSubjectPref?.setSummary(R.string.dw_subject_selected_summary)
        } else {
            pickSubjectPref?.setSummary(R.string.dw_file_header_select_summary)
        }
    }

    private fun saveCustomSubjectFromUri(uri: Uri) {
        val ctx = context?.applicationContext ?: return
        ioExecutor.execute {
            val saved = writeScaledPng(ctx, uri)
            activity?.runOnUiThread {
                if (saved) {
                    Settings.System.putIntForUser(
                        ctx.contentResolver,
                        KEY_MODE,
                        MODE_CUSTOM,
                        UserHandle.USER_CURRENT,
                    )
                    Settings.System.putIntForUser(
                        ctx.contentResolver,
                        KEY_ENABLED,
                        1,
                        UserHandle.USER_CURRENT,
                    )
                    Settings.System.putLongForUser(
                        ctx.contentResolver,
                        SETTING_UPDATED,
                        System.currentTimeMillis(),
                        UserHandle.USER_CURRENT,
                    )
                    enabledPref?.isChecked = true
                    modePref?.value = MODE_CUSTOM.toString()
                    updateModeDependents(MODE_CUSTOM)
                    Toast.makeText(ctx, R.string.dw_subject_saved_toast, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(ctx, R.string.dw_subject_error_toast, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun writeScaledPng(ctx: Context, uri: Uri): Boolean {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

            var sample = 1
            val maxRaw = max(bounds.outWidth, bounds.outHeight)
            while ((maxRaw / (sample * 2)) >= MAX_SUBJECT_DIM) {
                sample *= 2
            }

            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = ctx.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            } ?: return false

            val maxDim = max(decoded.width, decoded.height)
            val scaled = if (maxDim > MAX_SUBJECT_DIM) {
                val ratio = MAX_SUBJECT_DIM.toFloat() / maxDim.toFloat()
                val w = (decoded.width * ratio).roundToInt().coerceAtLeast(1)
                val h = (decoded.height * ratio).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, w, h, true).also { decoded.recycle() }
            } else {
                decoded
            }

            val dir = File(ctx.filesDir, DepthWallpaperProvider.SUBDIR_NAME).apply { mkdirs() }
            val outFile = File(dir, DepthWallpaperProvider.SUBJECT_FILE_NAME)
            FileOutputStream(outFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            scaled.recycle()
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun getMetricsCategory(): Int = MetricsProto.MetricsEvent.RAINBOW_UNICORN

    companion object {
        private const val KEY_ENABLED = "xpe_depth_wallpaper_enabled"
        private const val KEY_MODE = "xpe_depth_wallpaper_mode"
        private const val KEY_PICK_SUBJECT = "depth_wallpaper_pick_subject"
        private const val KEY_REEXTRACT = "depth_wallpaper_reextract"
        private const val SETTING_UPDATED = "xpe_depth_wallpaper_updated"

        private const val MODE_AUTO = 0
        private const val MODE_CUSTOM = 1
        private const val MAX_SUBJECT_DIM = 1440
    }
}
