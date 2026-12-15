package org.telegram.ui;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.R;

public class LauncherIconController {
    public static void tryFixLauncherIconIfNeeded() {
        for (LauncherIcon icon : LauncherIcon.values()) {
            if (isEnabled(icon)) {
                return;
            }
        }

        setIcon(LauncherIcon.DEFAULT);
    }

    public static boolean isEnabled(LauncherIcon icon) {
        Context ctx = ApplicationLoader.applicationContext;
        int i = ctx.getPackageManager().getComponentEnabledSetting(icon.getComponentName(ctx));
        return i == PackageManager.COMPONENT_ENABLED_STATE_ENABLED || i == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && icon == LauncherIcon.DEFAULT;
    }

    public static void setIcon(LauncherIcon icon) {
        Context ctx = ApplicationLoader.applicationContext;
        PackageManager pm = ctx.getPackageManager();
        for (LauncherIcon i : LauncherIcon.values()) {
            pm.setComponentEnabledSetting(i.getComponentName(ctx), i == icon ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED :
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        }
    }

    public enum LauncherIcon {
        DEFAULT("DefaultIcon", R.drawable.potok_icon_1_bg, R.drawable.potok_icon_1_fg, R.string.PotokIconClassic),
        VINTAGE("VintageIcon", R.drawable.potok_icon_2_bg, R.drawable.potok_icon_2_fg, R.string.PotokIconBlue),
        AQUA("AquaIcon", R.drawable.potok_icon_3_bg, R.drawable.potok_icon_3_fg, R.string.PotokIconOrange),
        PREMIUM("PremiumIcon", R.drawable.potok_icon_4_bg, R.drawable.potok_icon_4_fg, R.string.PotokIconTfWhite),
        TURBO("TurboIcon", R.drawable.potok_icon_5_bg, R.drawable.potok_icon_5_fg, R.string.PotokIconTfBlue),
        NOX("NoxIcon", R.drawable.potok_icon_6_bg, R.drawable.potok_icon_6_fg, R.string.PotokIconTfOrange),
        CYBER("CyberIcon", R.drawable.potok_icon_7_bg, R.drawable.potok_icon_7_fg, R.string.PotokIconCyber);

        public final String key;
        public final int background;
        public final int foreground;
        public final int title;
        public final boolean premium;

        private ComponentName componentName;

        public ComponentName getComponentName(Context ctx) {
            if (componentName == null) {
                componentName = new ComponentName(ctx.getPackageName(), "org.telegram.messenger." + key);
            }
            return componentName;
        }

        LauncherIcon(String key, int background, int foreground, int title) {
            this(key, background, foreground, title, false);
        }

        LauncherIcon(String key, int background, int foreground, int title, boolean premium) {
            this.key = key;
            this.background = background;
            this.foreground = foreground;
            this.title = title;
            this.premium = premium;
        }
    }
}
