package org.telegram.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;

import java.util.HashMap;
import java.util.Locale;

/**
 * Наши тексты берутся по языку, выбранному в самом приложении, а не по языку телефона:
 * тексты Telegram приходят с сервера на выбранном языке, а наших там нет.
 */
public final class PotokStrings {

    private static final HashMap<String, Resources> cache = new HashMap<>();

    private PotokStrings() {
    }

    public static String get(int res) {
        try {
            return resources().getString(res);
        } catch (Throwable e) {
            return ApplicationLoader.applicationContext.getString(res);
        }
    }

    private static Resources resources() {
        Context context = ApplicationLoader.applicationContext;
        String code = languageCode();
        Resources resources = cache.get(code);
        if (resources == null) {
            Configuration configuration = new Configuration(context.getResources().getConfiguration());
            configuration.setLocale(new Locale(code));
            resources = context.createConfigurationContext(configuration).getResources();
            cache.put(code, resources);
        }
        return resources;
    }

    private static String languageCode() {
        LocaleController.LocaleInfo info = LocaleController.getInstance().getCurrentLocaleInfo();
        String code = info != null ? info.pluralLangCode : null;
        if (code == null || code.isEmpty()) {
            code = Locale.getDefault().getLanguage();
        }
        return code;
    }
}
