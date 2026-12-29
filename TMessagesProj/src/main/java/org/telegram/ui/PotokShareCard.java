package org.telegram.ui;

import android.os.Bundle;
import android.text.TextUtils;
import android.widget.Toast;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * «Конверт»: копия поста канала обычным сообщением. Сверху название канала
 * (ссылка на пост), внизу цитата «Переслано из typefeed» со ссылкой на Play.
 * В typefeed у получателя эта нижняя цитата не показывается.
 */
public class PotokShareCard {

    private static final String STORE_URL = "https://play.google.com/store/apps/details?id=app.potok.messenger";
    private static final int MAX_TEXT = 4096;

    private static android.content.SharedPreferences prefs() {
        return org.telegram.messenger.ApplicationLoader.applicationContext
                .getSharedPreferences("potok_share", android.content.Context.MODE_PRIVATE);
    }

    /** Подпись включена по умолчанию; выключается в меню ленты. */
    public static boolean isEnabled() {
        return prefs().getBoolean("signature", true);
    }

    public static void setEnabled(boolean enabled) {
        prefs().edit().putBoolean("signature", enabled).apply();
    }

    /** Можно ли отправить пост копией (опросы, стикеры, платные медиа и т.п. нельзя). */
    public static boolean supports(ArrayList<MessageObject> messages) {
        if (messages == null || messages.isEmpty()) {
            return false;
        }
        for (MessageObject mo : messages) {
            TLRPC.MessageMedia media = mo.messageOwner.media;
            boolean plain = media == null || media instanceof TLRPC.TL_messageMediaEmpty || media instanceof TLRPC.TL_messageMediaWebPage;
            boolean photo = media instanceof TLRPC.TL_messageMediaPhoto && media.photo instanceof TLRPC.TL_photo;
            boolean document = media instanceof TLRPC.TL_messageMediaDocument && media.document instanceof TLRPC.TL_document
                    && !mo.isSticker() && !mo.isAnimatedSticker();
            if (!plain && !photo && !document || media != null && media.ttl_seconds != 0) {
                return false;
            }
        }
        return true;
    }

    public static void share(BaseFragment fragment, TLRPC.Chat channel, ArrayList<MessageObject> messages, String postUrl) {
        if (fragment == null || channel == null || postUrl == null || !supports(messages)) {
            return;
        }
        ArrayList<MessageObject> posts = new ArrayList<>(messages);
        posts.sort((a, b) -> Integer.compare(a.getId(), b.getId()));
        Bundle args = new Bundle();
        args.putBoolean("onlySelect", true);
        args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_FORWARD);
        args.putInt("messagesCount", 1);
        DialogsActivity picker = new DialogsActivity(args);
        picker.setDelegate((fragment1, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
            if (dids == null || dids.isEmpty()) {
                return false;
            }
            for (int i = 0; i < dids.size(); i++) {
                if (!send(fragment1, channel, posts, postUrl, dids.get(i).dialogId, notify, scheduleDate)) {
                    Toast.makeText(fragment1.getParentActivity(), LocaleController.getString(R.string.PotokShareTooLong), Toast.LENGTH_LONG).show();
                    break;
                }
            }
            fragment1.finishFragment();
            return true;
        });
        fragment.presentFragment(picker);
        // Мелкая строка под заголовком: человек знает, что к посту добавится подпись.
        if (picker.getActionBar() != null) {
            picker.getActionBar().setSubtitle(LocaleController.getString(R.string.PotokShareSubtitle));
        }
    }

    private static class Text {
        final StringBuilder text = new StringBuilder();
        final ArrayList<TLRPC.MessageEntity> entities = new ArrayList<>();

        void add(TLRPC.MessageEntity entity, int offset, int length) {
            entity.offset = offset;
            entity.length = length;
            entities.add(entity);
        }

        void title(String title, String url) {
            text.append(title);
            TLRPC.TL_messageEntityTextUrl link = new TLRPC.TL_messageEntityTextUrl();
            link.url = url;
            add(link, 0, title.length());
            add(new TLRPC.TL_messageEntityBold(), 0, title.length());
        }

        void body(String body, ArrayList<TLRPC.MessageEntity> source, boolean premium) {
            if (TextUtils.isEmpty(body)) {
                return;
            }
            text.append('\n');
            int shift = text.length();
            text.append(body);
            for (TLRPC.MessageEntity e : source) {
                TLRPC.MessageEntity copy = copyOf(e, premium);
                if (copy != null) {
                    add(copy, e.offset + shift, e.length);
                }
            }
        }

        void footer() {
            // Полное название пишется здесь, ссылкой служат именно эти слова.
            String name = "typefeed messenger";
            String footer = LocaleController.getString(R.string.PotokShareSentFrom).replace("typefeed", name);
            text.append("\n\n");
            int start = text.length();
            text.append(footer);
            add(new TLRPC.TL_messageEntityBlockquote(), start, footer.length());
            int word = footer.indexOf(name);
            if (word >= 0) {
                TLRPC.TL_messageEntityTextUrl link = new TLRPC.TL_messageEntityTextUrl();
                link.url = STORE_URL;
                add(link, start + word, name.length());
            }
        }
    }

    private static TLRPC.MessageEntity copyOf(TLRPC.MessageEntity e, boolean premium) {
        if (e instanceof TLRPC.TL_messageEntityBold) return new TLRPC.TL_messageEntityBold();
        if (e instanceof TLRPC.TL_messageEntityItalic) return new TLRPC.TL_messageEntityItalic();
        if (e instanceof TLRPC.TL_messageEntityUnderline) return new TLRPC.TL_messageEntityUnderline();
        if (e instanceof TLRPC.TL_messageEntityStrike) return new TLRPC.TL_messageEntityStrike();
        if (e instanceof TLRPC.TL_messageEntitySpoiler) return new TLRPC.TL_messageEntitySpoiler();
        if (e instanceof TLRPC.TL_messageEntityCode) return new TLRPC.TL_messageEntityCode();
        if (e instanceof TLRPC.TL_messageEntityBlockquote) return new TLRPC.TL_messageEntityBlockquote();
        if (e instanceof TLRPC.TL_messageEntityPre) {
            TLRPC.TL_messageEntityPre pre = new TLRPC.TL_messageEntityPre();
            pre.language = e.language;
            return pre;
        }
        if (e instanceof TLRPC.TL_messageEntityTextUrl) {
            TLRPC.TL_messageEntityTextUrl link = new TLRPC.TL_messageEntityTextUrl();
            link.url = e.url;
            return link;
        }
        if (premium && e instanceof TLRPC.TL_messageEntityCustomEmoji) {
            TLRPC.TL_messageEntityCustomEmoji emoji = new TLRPC.TL_messageEntityCustomEmoji();
            emoji.document_id = ((TLRPC.TL_messageEntityCustomEmoji) e).document_id;
            emoji.document = ((TLRPC.TL_messageEntityCustomEmoji) e).document;
            return emoji;
        }
        return null;
    }

    private static boolean send(BaseFragment fragment, TLRPC.Chat channel, ArrayList<MessageObject> posts, String postUrl,
                                long dialogId, boolean notify, int scheduleDate) {
        SendMessagesHelper helper = fragment.getSendMessagesHelper();
        boolean premium = fragment.getUserConfig().isPremium();
        String title = channel.title == null ? "" : channel.title;

        String body = "";
        ArrayList<TLRPC.MessageEntity> bodyEntities = new ArrayList<>();
        ArrayList<MessageObject> media = new ArrayList<>();
        for (MessageObject mo : posts) {
            if (body.isEmpty() && !TextUtils.isEmpty(mo.messageOwner.message)) {
                body = mo.messageOwner.message;
                bodyEntities = mo.messageOwner.entities;
            }
            if (mo.messageOwner.media instanceof TLRPC.TL_messageMediaPhoto || mo.messageOwner.media instanceof TLRPC.TL_messageMediaDocument) {
                media.add(mo);
            }
        }

        Text full = new Text();
        full.title(title, postUrl);
        full.body(body, bodyEntities, premium);
        full.footer();

        // Подпись под медиа короче обычного сообщения; у кружка подписи нет вовсе.
        boolean round = !media.isEmpty() && media.get(0).isRoundVideo();
        int captionLimit = MessagesController.getInstance(fragment.getCurrentAccount()).getCaptionMaxLengthLimit();
        boolean asCaption = !media.isEmpty() && !round && full.text.length() <= captionLimit;

        Text message = null;
        Text caption = null;
        if (asCaption) {
            caption = full;
        } else if (media.isEmpty()) {
            message = full;
        } else {
            if (!round) {
                caption = new Text();
                caption.title(title, postUrl);
            }
            message = new Text();
            if (round) {
                message.title(title, postUrl);
                message.body(body, bodyEntities, premium);
            } else {
                message.text.append(body);
                for (TLRPC.MessageEntity e : bodyEntities) {
                    TLRPC.MessageEntity copy = copyOf(e, premium);
                    if (copy != null) {
                        message.add(copy, e.offset, e.length);
                    }
                }
            }
            message.footer();
        }
        if (message != null && message.text.length() > MAX_TEXT) {
            return false;
        }

        long groupId = media.size() > 1 ? Utilities.random.nextLong() : 0;
        for (int i = 0; i < media.size(); i++) {
            MessageObject mo = media.get(i);
            HashMap<String, String> params = null;
            if (groupId != 0) {
                params = new HashMap<>();
                params.put("groupId", "" + groupId);
                if (i == media.size() - 1) {
                    params.put("final", "1");
                }
            }
            String text = i == 0 && caption != null ? caption.text.toString() : "";
            ArrayList<TLRPC.MessageEntity> entities = i == 0 && caption != null ? caption.entities : new ArrayList<>();
            if (mo.messageOwner.media instanceof TLRPC.TL_messageMediaPhoto) {
                helper.sendMessage(SendMessagesHelper.SendMessageParams.of((TLRPC.TL_photo) mo.messageOwner.media.photo, null, dialogId,
                        null, null, text, entities, null, params, notify, scheduleDate, 0, 0, mo, false));
            } else {
                helper.sendMessage(SendMessagesHelper.SendMessageParams.of((TLRPC.TL_document) mo.messageOwner.media.document, null,
                        mo.messageOwner.attachPath, dialogId, null, null, text, entities, null, params, notify, scheduleDate, 0, 0, mo, null, false));
            }
        }
        if (message != null) {
            helper.sendMessage(SendMessagesHelper.SendMessageParams.of(message.text.toString(), dialogId, null, null, null, false,
                    message.entities, null, null, notify, scheduleDate, 0, null, false));
        }
        return true;
    }

    /**
     * Текст для показа в typefeed: у полученного конверта нижняя цитата отрезается.
     * Само сообщение не меняется.
     */
    public static String visibleText(TLRPC.Message message) {
        if (message == null || message.out || message.message == null || message.entities == null) {
            return message == null ? null : message.message;
        }
        String text = message.message;
        for (TLRPC.MessageEntity e : message.entities) {
            if (e.offset < 0 || e.offset + e.length > text.length() || text.indexOf('\n', e.offset) >= 0) {
                continue;
            }
            int cut = -1;
            if (e instanceof TLRPC.TL_messageEntityUrl && STORE_URL.equals(text.substring(e.offset))) {
                // Подпись с открытой ссылкой: отделена от поста пустой строкой.
                cut = text.lastIndexOf("\n\n", e.offset);
            } else if (e instanceof TLRPC.TL_messageEntityTextUrl && STORE_URL.equals(e.url)) {
                // Обычная подпись: ссылка спрятана за названием приложения.
                cut = text.lastIndexOf('\n', e.offset);
            }
            if (cut >= 0) {
                while (cut > 0 && text.charAt(cut - 1) == '\n') {
                    cut--;
                }
                return text.substring(0, cut);
            }
        }
        return text;
    }
}
