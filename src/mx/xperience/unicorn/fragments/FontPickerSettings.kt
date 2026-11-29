/*
 * SPDX-FileCopyrightText: 2026 The XPerience Project
 * SPDX-License-Identifier: Apache-2.0
 */

package mx.xperience.unicorn.fragments

import android.content.Context
import android.content.om.IOverlayManager
import android.content.om.OverlayInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Typeface
import android.os.Bundle
import android.os.RemoteException
import android.os.ServiceManager
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Typeface as ComposeTypeface
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.internal.logging.nano.MetricsProto
import com.android.settings.R
import com.android.settings.SettingsPreferenceFragment
import com.android.settingslib.spa.framework.theme.SettingsTheme
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

private const val TAG = "FontPickerSettings"
private const val OVERLAY_CATEGORY_FONT = "android.theme.customization.font"
private const val ANDROID_PACKAGE = "android"
private const val CONFIG_HEADLINE_FONT_FAMILY = "config_headlineFontFamily"
private const val CONFIG_BODY_FONT_FAMILY = "config_bodyFontFamily"
private const val DEFAULT_BODY_FONT_FAMILY = "opposans"
private const val SANS_SERIF_FAMILY = "sans-serif"

private data class FontOptionItem(
    val packageName: String?,
    val title: String,
    val familyLabel: String,
    val headlineTypeface: Typeface,
    val bodyTypeface: Typeface,
    val isDefault: Boolean = false,
)

/**
 * RainbowUnicorn system font picker backed by font RRO overlays and FontController.
 */
class FontPickerSettings : SettingsPreferenceFragment() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requireActivity().title = getString(R.string.font_styles_title)
    }

    override fun getMetricsCategory(): Int = MetricsProto.MetricsEvent.RAINBOW_UNICORN

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {}

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = ComposeView(requireContext()).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            SettingsTheme {
                FontPickerScreen(context = requireContext())
            }
        }
    }

    companion object {
        /**
         * Returns the display label of the currently enabled font overlay, or null when using the
         * system default font.
         */
        @JvmStatic
        fun getActiveFontLabel(context: Context): String? {
            val om = getOverlayManager() ?: return null
            val activePkg = getEnabledFontPackage(om, UserHandle.myUserId()) ?: return null
            return try {
                val pm = context.packageManager
                pm.getApplicationInfo(activePkg, 0).loadLabel(pm).toString()
            } catch (e: PackageManager.NameNotFoundException) {
                activePkg
            }
        }
    }
}

@Composable
private fun FontPickerScreen(context: Context) {
    val scope = rememberCoroutineScope()
    var options by remember { mutableStateOf<List<FontOptionItem>>(emptyList()) }
    var activePkg by remember { mutableStateOf<String?>(null) }
    var selectedPkg by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(true) }
    var isApplying by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val (loadedOptions, enabledPkg) = withContext(Dispatchers.IO) {
            loadFontOptions(context)
        }
        options = loadedOptions
        activePkg = enabledPkg
        selectedPkg = enabledPkg
        isLoading = false
    }

    val selectedOption = remember(options, selectedPkg) {
        options.firstOrNull { it.packageName == selectedPkg } ?: options.firstOrNull()
    }

    val filteredOptions = remember(options, searchQuery) {
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty()) {
            options
        } else {
            options.filter {
                it.title.contains(trimmed, ignoreCase = true) ||
                    it.familyLabel.contains(trimmed, ignoreCase = true)
            }
        }
    }

    fun applyOption(target: FontOptionItem) {
        if (isApplying || target.packageName == activePkg) return
        isApplying = true
        scope.launch {
            val applied = withContext(Dispatchers.IO) {
                applyFontSelection(context, target.packageName)
            }
            isApplying = false
            if (applied) {
                activePkg = target.packageName
                selectedPkg = target.packageName
                Toast.makeText(
                    context,
                    context.getString(R.string.font_apply_success, target.title),
                    Toast.LENGTH_SHORT,
                ).show()
            } else {
                Toast.makeText(context, R.string.font_apply_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (isLoading) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        if (selectedOption != null) {
            FontPreviewCard(
                option = selectedOption,
                isActive = selectedOption.packageName == activePkg,
                canReset = activePkg != null,
                isApplying = isApplying,
                onApply = { applyOption(selectedOption) },
                onReset = {
                    options.firstOrNull { it.isDefault }?.let { applyOption(it) }
                },
            )
            Spacer(modifier = Modifier.height(12.dp))
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.font_search_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.common_clear_search),
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            enabled = !isApplying,
        )

        Spacer(modifier = Modifier.height(10.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                items = filteredOptions,
                key = { it.packageName ?: "__system_default__" },
            ) { item ->
                FontOptionCard(
                    option = item,
                    isSelected = item.packageName == selectedPkg,
                    isActive = item.packageName == activePkg,
                    enabled = !isApplying,
                    onClick = { selectedPkg = item.packageName },
                )
            }
        }
    }
}

@Composable
private fun FontPreviewCard(
    option: FontOptionItem,
    isActive: Boolean,
    canReset: Boolean,
    isApplying: Boolean,
    onApply: () -> Unit,
    onReset: () -> Unit,
) {
    val headlineFamily = remember(option.headlineTypeface) {
        FontFamily(ComposeTypeface(option.headlineTypeface))
    }
    val bodyFamily = remember(option.bodyTypeface) {
        FontFamily(ComposeTypeface(option.bodyTypeface))
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = option.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontFamily = headlineFamily,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = option.familyLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (isActive) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                text = stringResource(R.string.font_active_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            Text(
                text = stringResource(R.string.font_preview_text),
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = bodyFamily,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (canReset && !option.isDefault) {
                    OutlinedButton(
                        onClick = onReset,
                        enabled = !isApplying,
                    ) {
                        Text(stringResource(R.string.font_default_title))
                    }
                }

                Button(
                    onClick = onApply,
                    enabled = !isApplying && !isActive,
                ) {
                    if (isApplying) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.apply_button_text))
                }
            }
        }
    }
}

@Composable
private fun FontOptionCard(
    option: FontOptionItem,
    isSelected: Boolean,
    isActive: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val headlineFamily = remember(option.headlineTypeface) {
        FontFamily(ComposeTypeface(option.headlineTypeface))
    }
    val bodyFamily = remember(option.bodyTypeface) {
        FontFamily(ComposeTypeface(option.bodyTypeface))
    }

    val containerColor by animateColorAsState(
        targetValue = when {
            isSelected -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainer
        },
        label = "fontCardContainer",
    )

    val borderStroke = if (isSelected) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        null
    }

    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = borderStroke,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = option.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = headlineFamily,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.font_preview_sample_line),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = bodyFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (isActive) {
                Spacer(modifier = Modifier.width(12.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primary,
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = stringResource(R.string.font_active_badge),
                        modifier = Modifier
                            .padding(6.dp)
                            .size(16.dp),
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

private fun getOverlayManager(): IOverlayManager? =
    IOverlayManager.Stub.asInterface(ServiceManager.getService(Context.OVERLAY_SERVICE))

private fun getFontOverlays(om: IOverlayManager, userId: Int): List<OverlayInfo> {
    return try {
        @Suppress("UNCHECKED_CAST")
        val all = om.getOverlayInfosForTarget(ANDROID_PACKAGE, userId) as? List<OverlayInfo>
            ?: return emptyList()
        all.filter { it.category == OVERLAY_CATEGORY_FONT }
    } catch (e: RemoteException) {
        Log.e(TAG, "Failed to query font overlays", e)
        emptyList()
    }
}

private fun getEnabledFontPackage(om: IOverlayManager, userId: Int): String? =
    getFontOverlays(om, userId).firstOrNull { it.isEnabled }?.packageName

private fun loadFontOptions(context: Context): Pair<List<FontOptionItem>, String?> {
    val userId = UserHandle.myUserId()
    val om = getOverlayManager()
    val overlays = om?.let { getFontOverlays(it, userId) } ?: emptyList()
    val activePkg = overlays.firstOrNull { it.isEnabled }?.packageName

    val defaultOption = FontOptionItem(
        packageName = null,
        title = context.getString(R.string.font_default_title),
        familyLabel = DEFAULT_BODY_FONT_FAMILY,
        headlineTypeface = resolvePreviewTypeface(DEFAULT_BODY_FONT_FAMILY, isDefaultOption = true),
        bodyTypeface = resolvePreviewTypeface(DEFAULT_BODY_FONT_FAMILY, isDefaultOption = true),
        isDefault = true,
    )

    val pm = context.packageManager
    val items = ArrayList<FontOptionItem>(overlays.size + 1)
    for (info in overlays) {
        val pkg = info.packageName
        val label = try {
            pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            pkg
        }
        val overlayRes = try {
            pm.getResourcesForApplication(pkg)
        } catch (e: PackageManager.NameNotFoundException) {
            Log.w(TAG, "Missing resources for font overlay $pkg", e)
            null
        }
        val headlineFamily = overlayRes?.let { readOverlayString(it, pkg, CONFIG_HEADLINE_FONT_FAMILY) }
        val bodyFamily = overlayRes?.let { readOverlayString(it, pkg, CONFIG_BODY_FONT_FAMILY) }
            ?: headlineFamily
        val effectiveHeadline = headlineFamily ?: bodyFamily ?: SANS_SERIF_FAMILY
        val effectiveBody = bodyFamily ?: effectiveHeadline

        items.add(
            FontOptionItem(
                packageName = pkg,
                title = label,
                familyLabel = effectiveBody,
                headlineTypeface = resolvePreviewTypeface(effectiveHeadline),
                bodyTypeface = resolvePreviewTypeface(effectiveBody),
            ),
        )
    }

    items.sortBy { it.title.lowercase(Locale.getDefault()) }
    return listOf(defaultOption) + items to activePkg
}

private fun readOverlayString(res: Resources, packageName: String, key: String): String? {
    val id = res.getIdentifier(key, "string", packageName)
    if (id == 0) return null
    val value = res.getString(id).trim()
    return value.ifEmpty { null }
}

/**
 * Resolves a font family name directly from Typeface's system font map so FontController does not
 * hijack preview fonts (such as "google-sans" or "sans-serif") to the currently active overlay.
 */
private fun resolvePreviewTypeface(familyName: String?, isDefaultOption: Boolean = false): Typeface {
    if (isDefaultOption) {
        return firstAvailableSystemTypeface(DEFAULT_BODY_FONT_FAMILY, "roboto-system", "roboto-flex")
            ?: Typeface.DEFAULT
    }
    if (familyName.isNullOrBlank()) {
        return Typeface.DEFAULT
    }
    if (familyName == SANS_SERIF_FAMILY) {
        return firstAvailableSystemTypeface("roboto-system", "roboto-flex") ?: Typeface.SANS_SERIF
    }

    val direct = Typeface.getSystemDefaultTypeface(familyName)
    if (direct !== Typeface.DEFAULT) {
        return direct
    }
    return Typeface.create(familyName, Typeface.NORMAL)
}

private fun firstAvailableSystemTypeface(vararg candidates: String): Typeface? {
    for (family in candidates) {
        val tf = Typeface.getSystemDefaultTypeface(family)
        if (tf !== Typeface.DEFAULT) {
            return tf
        }
    }
    return null
}

private fun applyFontSelection(context: Context, targetPackage: String?): Boolean {
    val om = getOverlayManager() ?: return false
    val userId = UserHandle.myUserId()
    val previousPackage = getEnabledFontPackage(om, userId)

    return try {
        if (previousPackage != targetPackage) {
            if (!setFontOverlayState(om, targetPackage, userId)) {
                setFontOverlayState(om, previousPackage, userId)
                return false
            }
        }

        if (getEnabledFontPackage(om, userId) != targetPackage) {
            setFontOverlayState(om, previousPackage, userId)
            return false
        }

        if (!persistThemeFontSetting(context, targetPackage, userId)) {
            setFontOverlayState(om, previousPackage, userId)
            return false
        }
        true
    } catch (e: RuntimeException) {
        Log.e(TAG, "Failed to apply font overlay $targetPackage", e)
        setFontOverlayState(om, previousPackage, userId)
        false
    } catch (e: RemoteException) {
        Log.e(TAG, "Remote failure applying font overlay $targetPackage", e)
        setFontOverlayState(om, previousPackage, userId)
        false
    }
}

private fun setFontOverlayState(om: IOverlayManager, packageName: String?, userId: Int): Boolean {
    return try {
        if (packageName != null) {
            om.setEnabledExclusiveInCategory(packageName, userId)
        } else {
            var allDisabled = true
            for (info in getFontOverlays(om, userId)) {
                if (info.isEnabled && !om.setEnabled(info.packageName, false, userId)) {
                    allDisabled = false
                }
            }
            allDisabled
        }
    } catch (e: RemoteException) {
        Log.e(TAG, "Failed to switch font overlay state to $packageName", e)
        false
    } catch (e: SecurityException) {
        Log.e(TAG, "Security error switching font overlay state to $packageName", e)
        false
    }
}

private fun persistThemeFontSetting(context: Context, packageName: String?, userId: Int): Boolean {
    val cr = context.contentResolver
    val raw = Settings.Secure.getStringForUser(
        cr,
        Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES,
        userId,
    )
    return try {
        val json = if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
        if (packageName == null) {
            json.remove(OVERLAY_CATEGORY_FONT)
        } else {
            json.put(OVERLAY_CATEGORY_FONT, packageName)
        }
        Settings.Secure.putStringForUser(
            cr,
            Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES,
            json.toString(),
            userId,
        )
    } catch (e: JSONException) {
        Log.e(TAG, "Failed to update THEME_CUSTOMIZATION_OVERLAY_PACKAGES", e)
        false
    }
}
