package org.telegram.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Toast;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.nl.languageid.LanguageIdentification;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.TranslateRemoteModel;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Перевод прямо на телефоне (ML Kit): текст никуда не отправляется, качаются только языковые пакеты. */
public final class PotokTranslator {

    public interface Callback {
        void onResult(String text, String from, String to);
    }

    private PotokTranslator() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("potok_translate", Context.MODE_PRIVATE);
    }

    private static String appLanguage() {
        LocaleController.LocaleInfo info = LocaleController.getInstance().getCurrentLocaleInfo();
        String code = info != null ? info.pluralLangCode : null;
        return code == null || code.isEmpty() ? Locale.getDefault().getLanguage() : code;
    }

    public static String target() {
        String saved = prefs().getString("target", null);
        if (saved != null) return saved;
        String app = TranslateLanguage.fromLanguageTag(appLanguage());
        return app != null ? app : TranslateLanguage.ENGLISH;
    }

    public static void setTarget(String code) {
        prefs().edit().putString("target", code).apply();
    }

    public static String name(String code) {
        Locale in = new Locale(appLanguage());
        String name = new Locale(code).getDisplayLanguage(in);
        return name.isEmpty() ? code : name;
    }

    public static Task<Set<String>> downloaded() {
        return RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel.class).continueWith(task -> {
            Set<String> codes = new HashSet<>();
            if (task.isSuccessful()) {
                for (TranslateRemoteModel model : task.getResult()) codes.add(model.getLanguage());
            }
            codes.add(TranslateLanguage.ENGLISH); // встроен
            return codes;
        });
    }

    public static Task<Void> download(String code) {
        return RemoteModelManager.getInstance().download(new TranslateRemoteModel.Builder(code).build(), new DownloadConditions.Builder().build());
    }

    public static Task<Void> delete(String code) {
        return RemoteModelManager.getInstance().deleteDownloadedModel(new TranslateRemoteModel.Builder(code).build());
    }

    private static void toast(int res) {
        Toast.makeText(ApplicationLoader.applicationContext, LocaleController.getString(res), Toast.LENGTH_SHORT).show();
    }

    public static void translate(Context context, String text, Callback callback) {
        LanguageIdentification.getClient().identifyLanguage(text)
            .addOnSuccessListener(tag -> {
                String from = "und".equals(tag) ? null : TranslateLanguage.fromLanguageTag(tag);
                String to = target();
                if (from == null) {
                    toast(R.string.PotokTranslateUnsupported);
                } else if (from.equals(to)) {
                    toast(R.string.PotokTranslateSameLanguage);
                } else {
                    ensureModels(context, text, from, to, callback);
                }
            })
            .addOnFailureListener(e -> fail(e));
    }

    private static void fail(Exception e) {
        FileLog.e(e);
        toast(R.string.PotokTranslateFailed);
    }

    private static void ensureModels(Context context, String text, String from, String to, Callback callback) {
        downloaded().addOnSuccessListener(have -> {
            ArrayList<String> missing = new ArrayList<>();
            if (!have.contains(from)) missing.add(from);
            if (!have.contains(to)) missing.add(to);
            if (missing.isEmpty()) {
                run(text, from, to, callback);
                return;
            }
            StringBuilder names = new StringBuilder();
            for (String code : missing) {
                if (names.length() > 0) names.append(", ");
                names.append(name(code));
            }
            AlertDialog.Builder builder = new AlertDialog.Builder(context);
            builder.setTitle(LocaleController.getString(R.string.PotokTranslateDownloadTitle));
            builder.setMessage(String.format(LocaleController.getString(R.string.PotokTranslateDownloadText), names, missing.size() * 30));
            builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
            builder.setPositiveButton(LocaleController.getString(R.string.PotokDownload), (d, w) -> {
                toast(R.string.PotokTranslateDownloading);
                List<Task<Void>> tasks = new ArrayList<>();
                for (String code : missing) tasks.add(download(code));
                Tasks.whenAll(tasks)
                    .addOnSuccessListener(x -> run(text, from, to, callback))
                    .addOnFailureListener(e -> fail(e));
            });
            builder.show();
        });
    }

    // по абзацам, чтобы не терялись переносы строк
    private static void run(String text, String from, String to, Callback callback) {
        Translator translator = Translation.getClient(new TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build());
        String[] lines = text.split("\n", -1);
        List<Task<String>> tasks = new ArrayList<>();
        for (String line : lines) {
            tasks.add(line.trim().isEmpty() ? Tasks.forResult(line) : translator.translate(line));
        }
        Tasks.whenAll(tasks).addOnCompleteListener(done -> {
            if (done.isSuccessful()) {
                StringBuilder result = new StringBuilder();
                for (int i = 0; i < tasks.size(); i++) {
                    if (i > 0) result.append('\n');
                    result.append(tasks.get(i).getResult());
                }
                callback.onResult(result.toString(), from, to);
            } else {
                fail(done.getException());
            }
            translator.close();
        });
    }
}
