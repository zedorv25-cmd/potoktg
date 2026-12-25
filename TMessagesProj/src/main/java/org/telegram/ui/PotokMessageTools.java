package org.telegram.ui;

import android.content.Context;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.TranslateAlert2;

/** Перевод через Telegram и пункты меню сообщения, общие для ленты и чатов. */
public final class PotokMessageTools {

    public interface Result {
        /** text == null, если перевести не удалось; ai — перевёл ИИ-редактор Telegram. */
        void done(TLRPC.TL_textWithEntities text, boolean ai);
    }

    private static long aiPausedUntil;

    private PotokMessageTools() {
    }

    private static String language(String code) {
        if (code == null) return "en";
        code = code.split("_")[0];
        return "nb".equals(code) ? "no" : code;
    }

    /** Только ИИ-перевод. Возвращает номер запроса (0, если ИИ сейчас на паузе), result всегда в главном потоке. */
    public static int translateAi(int account, TLRPC.TL_textWithEntities text, String to, Result result) {
        if (System.currentTimeMillis() < aiPausedUntil) {
            AndroidUtilities.runOnUIThread(() -> result.done(null, true));
            return 0;
        }
        TLRPC.TL_messages_composeMessageWithAI req = new TLRPC.TL_messages_composeMessageWithAI();
        req.text = text;
        req.translate_to_lang = language(to);
        req.flags |= 2;
        return ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (response instanceof TLRPC.TL_composedMessageWithAI) {
                result.done(((TLRPC.TL_composedMessageWithAI) response).result_text, true);
                return;
            }
            if (error != null && "AICOMPOSE_FLOOD_PREMIUM".equals(error.text)) {
                aiPausedUntil = System.currentTimeMillis() + 60 * 60 * 1000;
                Toast.makeText(ApplicationLoader.applicationContext, LocaleController.getString(R.string.PotokAiLimit), Toast.LENGTH_LONG).show();
            }
            result.done(null, true);
        }));
    }

    /** ИИ, а если не вышло — обычный перевод Telegram. */
    public static void translate(int account, String source, Result result) {
        TLRPC.TL_textWithEntities text = new TLRPC.TL_textWithEntities();
        text.text = source;
        String to = TranslateAlert2.getToLanguage();
        translateAi(account, text, to, (translated, ai) -> {
            if (translated != null) {
                result.done(translated, true);
                return;
            }
            TLRPC.TL_messages_translateText req = new TLRPC.TL_messages_translateText();
            req.flags |= 2;
            req.text.add(text);
            req.to_lang = language(to);
            ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                if (response instanceof TLRPC.TL_messages_translateResult && !((TLRPC.TL_messages_translateResult) response).result.isEmpty()) {
                    result.done(((TLRPC.TL_messages_translateResult) response).result.get(0), false);
                } else {
                    Toast.makeText(ApplicationLoader.applicationContext, LocaleController.getString(R.string.PotokTranslateFailed), Toast.LENGTH_SHORT).show();
                    result.done(null, false);
                }
            }));
        });
    }

    public static void showCopyFragment(Context context, CharSequence text) {
        TextView view = new TextView(context);
        view.setText(text.toString());
        view.setTextSize(16);
        view.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        view.setTextIsSelectable(true);
        view.setPadding(AndroidUtilities.dp(22), AndroidUtilities.dp(4), AndroidUtilities.dp(22), AndroidUtilities.dp(4));
        ScrollView scroll = new ScrollView(context);
        scroll.addView(view);
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle(LocaleController.getString(R.string.PotokCopyFragment));
        builder.setView(scroll);
        builder.setPositiveButton(LocaleController.getString(R.string.Close), null);
        builder.show();
    }

    public static void showProperties(Context context, MessageObject object) {
        TLRPC.Message m = object.messageOwner;
        java.text.DateFormat format = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT);
        StringBuilder text = new StringBuilder();
        line(text, R.string.PotokPropDate, format.format(new java.util.Date(m.date * 1000L)));
        if (m.edit_date != 0) line(text, R.string.PotokPropEdited, format.format(new java.util.Date(m.edit_date * 1000L)));
        if (m.views > 0) line(text, R.string.PotokPropViews, String.valueOf(m.views));
        if (m.forwards > 0) line(text, R.string.PotokPropForwards, String.valueOf(m.forwards));
        if (m.replies != null && m.replies.replies > 0) line(text, R.string.PotokPropComments, String.valueOf(m.replies.replies));
        text.append("ID: ").append(m.id);
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle(LocaleController.getString(R.string.PotokProperties));
        builder.setMessage(text.toString());
        builder.setPositiveButton(LocaleController.getString(R.string.Close), null);
        builder.show();
    }

    private static void line(StringBuilder text, int title, String value) {
        text.append(LocaleController.getString(title)).append(": ").append(value).append('\n');
    }
}
