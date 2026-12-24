package app.memento.offline;

import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

@CapacitorPlugin(name = "SystemTheme")
public class SystemThemePlugin extends Plugin {

    @PluginMethod
    public void setTheme(PluginCall call) {
        String theme = call.getString("theme", "light");
        boolean isDark = "dark".equalsIgnoreCase(theme);
        String defaultBg = isDark ? MainActivity.DARK_BG_HEX : MainActivity.LIGHT_BG_HEX;
        String bgHex = call.getString("backgroundColor", defaultBg);

        int bgColor;
        try {
            bgColor = Color.parseColor((bgHex != null && !bgHex.isEmpty()) ? bgHex : defaultBg);
        } catch (IllegalArgumentException e) {
            bgColor = Color.parseColor(defaultBg);
        }

        final boolean finalIsDark = isDark;
        final int finalBgColor = bgColor;

        if (getActivity() instanceof MainActivity) {
            MainActivity activity = (MainActivity) getActivity();
            activity.saveSystemTheme(finalIsDark, finalBgColor);
            activity.runOnUiThread(() -> activity.applySystemTheme(finalIsDark, finalBgColor));
        } else if (getActivity() != null) {
            getActivity().runOnUiThread(() -> {
                Window window = getActivity().getWindow();
                if (window == null) return;
                applyWindowColors(window, finalIsDark, finalBgColor);
            });
        }

        JSObject ret = new JSObject();
        ret.put("applied", true);
        ret.put("theme", finalIsDark ? "dark" : "light");
        call.resolve(ret);
    }

    static void applyWindowColors(Window window, boolean isDark, int bgColor) {
        View decorView = window.getDecorView();
        decorView.setBackgroundColor(bgColor);

        View content = window.findViewById(android.R.id.content);
        if (content != null) {
            content.setBackgroundColor(bgColor);
            if (content instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) content;
                if (group.getChildCount() > 0 && group.getChildAt(0) != null) {
                    group.getChildAt(0).setBackgroundColor(bgColor);
                }
            }
        }

        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(bgColor));

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            window.clearFlags(
                WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                    | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION
            );
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.setStatusBarColor(bgColor);
            window.setNavigationBarColor(bgColor);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }

        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, decorView);
        if (controller != null) {
            // Light appearance = dark icons (for light backgrounds).
            // Dark mode needs light/white icons, so pass false.
            controller.setAppearanceLightStatusBars(!isDark);
            controller.setAppearanceLightNavigationBars(!isDark);
        }
    }
}
