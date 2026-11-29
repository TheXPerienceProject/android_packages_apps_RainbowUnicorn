package mx.xperience.unicorn.fragments;

import com.android.internal.logging.nano.MetricsProto;

import android.os.Bundle;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.content.res.Resources;
import android.hardware.fingerprint.FingerprintManager;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;
import androidx.preference.Preference.OnPreferenceChangeListener;
import androidx.preference.SwitchPreference;
import android.provider.Settings;

import com.android.internal.logging.nano.MetricsProto.MetricsEvent;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import java.util.Locale;
import android.text.TextUtils;
import android.view.View;

import java.util.List;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;

import android.content.pm.PackageManager.NameNotFoundException;
import mx.xperience.framework.preference.CustomSeekBarPreference;
import mx.xperience.framework.preference.SystemSettingMasterSwitchPreference;
import mx.xperience.framework.preference.SystemSettingListPreference;
import mx.xperience.framework.preference.SecureSettingSwitchPreference;
import mx.xperience.unicorn.utils.DeviceUtils;
import com.android.settings.search.BaseSearchIndexProvider;
import com.android.settingslib.search.SearchIndexable;
import android.provider.SearchIndexableResource;

import com.android.internal.util.xperience.XperienceUtils;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

@SearchIndexable(forTarget = SearchIndexable.ALL & ~SearchIndexable.ARC)
public class Lockscreen extends SettingsPreferenceFragment implements
        OnPreferenceChangeListener {

    private static final String LOCKSCREEN_INTERFACE_CATEGORY = "lockscreen_interface_category";
    private static final String KEY_ANIMATIONS_CATEGORY = "themes_animations_category";
    private static final String KEY_UDFPS_ANIMATION = "udfps_animation";
    private static final String KEY_UDFPS_ICON = "udfps_icons";
    private static final String UDFPS_RESOURCES_PACKAGE = "mx.xperience.udfps.animations";
    private static final String KEY_LIQUID_GLASS_CATEGORY = "liquid_glass_clock_category";
    private static final String LIQUID_GLASS_CLOCK_ID = "LiquidGlassClock";
    private static final String KEY_WEATHER_CATEGORY = "weather_category";
    private static final String KEY_WEATHER_SETTINGS = "omnijaws_weather_settings";
    private static final String OMNIJAWS_PACKAGE = "org.omnirom.omnijaws";

    private PreferenceCategory mLockScreenCategory;
    private PreferenceCategory mLiquidGlassCategory;
    private PreferenceCategory mWeatherCategory;
    private ContentObserver mClockObserver;

    private PreferenceCategory mAnimationsCategory;
    private Preference mUdfpsAnimation;
    private Preference mUdfpsIcon;

    @Override
    public void onCreate(Bundle icicle) {
        super.onCreate(icicle);
        ContentResolver resolver = getActivity().getContentResolver();

        addPreferencesFromResource(R.xml.lockscreen);
        Context ctx = getContext();
        PreferenceScreen preferenceScreen = getPreferenceScreen();


        mLockScreenCategory = (PreferenceCategory) findPreference(LOCKSCREEN_INTERFACE_CATEGORY);
        mLiquidGlassCategory = (PreferenceCategory) findPreference(KEY_LIQUID_GLASS_CATEGORY);
        mWeatherCategory = (PreferenceCategory) findPreference(KEY_WEATHER_CATEGORY);
        if (mWeatherCategory != null
                && !XperienceUtils.isPackageInstalled(ctx, OMNIJAWS_PACKAGE)) {
            preferenceScreen.removePreference(mWeatherCategory);
        }

        mAnimationsCategory = (PreferenceCategory) findPreference(KEY_ANIMATIONS_CATEGORY);
        mUdfpsAnimation = (Preference) findPreference(KEY_UDFPS_ANIMATION);
        mUdfpsIcon = (Preference) findPreference(KEY_UDFPS_ICON);

        FingerprintManager fingerprintManager = (FingerprintManager)
                getActivity().getSystemService(ctx.FINGERPRINT_SERVICE);

        if (mAnimationsCategory != null) {
            boolean isPackageInstalled = XperienceUtils.isPackageInstalled(ctx, UDFPS_RESOURCES_PACKAGE);
            boolean noHardware = (fingerprintManager == null || !fingerprintManager.isHardwareDetected());

            if (noHardware || !isPackageInstalled) {
                if (mUdfpsAnimation != null) {
                    mAnimationsCategory.removePreference(mUdfpsAnimation);
                }
                if (mUdfpsIcon != null) {
                    mAnimationsCategory.removePreference(mUdfpsIcon);
                }
            }

            // Check if the category is now empty
            if (mAnimationsCategory.getPreferenceCount() == 0) {

                preferenceScreen.removePreference(mAnimationsCategory);
            }
        }

        updateLiquidGlassState();
    }

    @Override
    public void onResume() {
        super.onResume();
        updateLiquidGlassState();
        Context ctx = getContext();
        if (ctx != null && mClockObserver == null) {
            mClockObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean selfChange, Uri uri) {
                    updateLiquidGlassState();
                }
            };
            ctx.getContentResolver().registerContentObserver(
                    Settings.Secure.getUriFor(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE),
                    false,
                    mClockObserver,
                    UserHandle.USER_CURRENT);
        }
    }

    @Override
    public void onPause() {
        Context ctx = getContext();
        if (ctx != null && mClockObserver != null) {
            ctx.getContentResolver().unregisterContentObserver(mClockObserver);
            mClockObserver = null;
        }
        super.onPause();
    }

    private void updateLiquidGlassState() {
        if (mLiquidGlassCategory == null) return;
        Context ctx = getContext();
        if (ctx == null) return;
        boolean enabled = isLiquidGlassClockActive(ctx);
        for (int i = 0; i < mLiquidGlassCategory.getPreferenceCount(); i++) {
            mLiquidGlassCategory.getPreference(i).setEnabled(enabled);
        }
        mLiquidGlassCategory.setSummary(
                enabled ? null : getString(R.string.liquid_glass_clock_required_summary));
    }

    private static boolean isLiquidGlassClockActive(Context ctx) {
        String raw = Settings.Secure.getStringForUser(
                ctx.getContentResolver(),
                Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE,
                UserHandle.USER_CURRENT);
        if (TextUtils.isEmpty(raw)) {
            return LIQUID_GLASS_CLOCK_ID.equals(resolveFallbackClockId(ctx));
        }
        try {
            String clockId = new JSONObject(raw).optString("clockId", "");
            if (TextUtils.isEmpty(clockId)) {
                return LIQUID_GLASS_CLOCK_ID.equals(resolveFallbackClockId(ctx));
            }
            return LIQUID_GLASS_CLOCK_ID.equals(clockId);
        } catch (Exception e) {
            return false;
        }
    }

    private static String resolveFallbackClockId(Context ctx) {
        try {
            Context sysUiCtx = ctx.createPackageContext(
                    "com.android.systemui", Context.CONTEXT_IGNORE_SECURITY);
            Resources res = sysUiCtx.getResources();
            int id = res.getIdentifier(
                    "lockscreen_clock_id_fallback", "string", "com.android.systemui");
            if (id != 0) {
                return res.getString(id);
            }
        } catch (Exception ignored) {
        }
        return LIQUID_GLASS_CLOCK_ID;
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object objValue) {
        final Context context = getContext();
        final ContentResolver resolver = context.getContentResolver();
        return false;
    }

    @Override
    public int getMetricsCategory() {
        return MetricsProto.MetricsEvent.RAINBOW_UNICORN;
    }

	/**
     * For Search.
     */

    public static final SearchIndexProvider SEARCH_INDEX_DATA_PROVIDER =
            new BaseSearchIndexProvider() {

              @Override
                public List<SearchIndexableResource> getXmlResourcesToIndex(Context context,
                        boolean enabled) {
                    ArrayList<SearchIndexableResource> result =
                            new ArrayList<SearchIndexableResource>();
                    SearchIndexableResource sir = new SearchIndexableResource(context);
                    sir.xmlResId = R.xml.lockscreen;
                    result.add(sir);
                    return result;
                }

                @Override
                public List<String> getNonIndexableKeys(Context context) {
                    List<String> keys = super.getNonIndexableKeys(context);

                final Resources resources = context.getResources();

                FingerprintManager fingerprintManager = (FingerprintManager)
                        context.getSystemService(Context.FINGERPRINT_SERVICE);
                boolean hasFingerprint = fingerprintManager != null
                        && fingerprintManager.isHardwareDetected();
                boolean hasUdfpsResources = XperienceUtils.isPackageInstalled(
                        context, UDFPS_RESOURCES_PACKAGE);

                if (!hasFingerprint || !hasUdfpsResources) {
                    keys.add(KEY_UDFPS_ANIMATION);
                    keys.add(KEY_UDFPS_ICON);
                }
                if (!XperienceUtils.isPackageInstalled(context, OMNIJAWS_PACKAGE)) {
                    keys.add(KEY_WEATHER_SETTINGS);
                }
                return keys;
            }
    };
}
