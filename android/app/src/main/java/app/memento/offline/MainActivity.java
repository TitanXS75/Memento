package app.memento.offline;

import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Window;
import android.webkit.WebView;
import androidx.appcompat.app.AppCompatDelegate;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    static final String LIGHT_BG_HEX = "#f5f3f8";
    static final String DARK_BG_HEX = "#101010";
    private static final String PREFS_NAME = "memento_system_theme";
    private static final String KEY_IS_DARK = "is_dark";
    private static final String KEY_BG_COLOR = "bg_color";

    private boolean currentIsDark = false;
    private int currentBgColor = Color.parseColor(LIGHT_BG_HEX);

    @Override
    public void onCreate(Bundle savedInstanceState) {
        loadSavedSystemTheme();
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
        registerPlugin(DeviceMediaPlugin.class);
        registerPlugin(SystemThemePlugin.class);
        super.onCreate(savedInstanceState);
        applySystemTheme(currentIsDark, currentBgColor);
        scheduleSystemThemeApply();
    }

    @Override
    public void onResume() {
        super.onResume();
        applySystemTheme(currentIsDark, currentBgColor);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            applySystemTheme(currentIsDark, currentBgColor);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applySystemTheme(currentIsDark, currentBgColor);
        scheduleSystemThemeApply();
    }

    private void scheduleSystemThemeApply() {
        Window window = getWindow();
        if (window != null && window.getDecorView() != null) {
            window.getDecorView().post(() -> applySystemTheme(currentIsDark, currentBgColor));
        }
    }

    void saveSystemTheme(boolean isDark, int bgColor) {
        currentIsDark = isDark;
        currentBgColor = bgColor;
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        prefs.edit()
            .putBoolean(KEY_IS_DARK, isDark)
            .putInt(KEY_BG_COLOR, bgColor)
            .apply();
    }

    void applySystemTheme(boolean isDark, int bgColor) {
        currentIsDark = isDark;
        currentBgColor = bgColor;
        Window window = getWindow();
        if (window != null) {
            SystemThemePlugin.applyWindowColors(window, isDark, bgColor);
        }
        if (getBridge() != null) {
            WebView webView = getBridge().getWebView();
            if (webView != null) {
                webView.setBackgroundColor(bgColor);
            }
        }
    }

    private void loadSavedSystemTheme() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        currentIsDark = prefs.getBoolean(KEY_IS_DARK, false);
        int defaultColor = Color.parseColor(currentIsDark ? DARK_BG_HEX : LIGHT_BG_HEX);
        currentBgColor = prefs.getInt(KEY_BG_COLOR, defaultColor);
    }
}

