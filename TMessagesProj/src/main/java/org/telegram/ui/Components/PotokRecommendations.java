package org.telegram.ui.Components;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;

/** Посты из похожих каналов (штатные рекомендации Telegram) для ленты. */
public class PotokRecommendations {

    public static class Rec {
        public TLRPC.Chat chat;
        public MessageObject message;
        int order;
    }

    // Местные новости: только для номеров +998. Список меняется в docs/news.json без новой сборки.
    private static final String NEWS_URL = "https://zedorv25-cmd.github.io/potoktg/news.json";
    private static final String[] NEWS_DEFAULT = {"gazetauz", "spotuz", "podrobno", "nova24uz", "RepostUz"};
    private static final ArrayList<Rec> news = new ArrayList<>();
    private static int newsAccount = -1;
    private static long newsLoadedAt;

    /** Новостные каналы в порядке списка, без подписок и скрытых. */
    public static ArrayList<Rec> getNews(int account) {
        ArrayList<Rec> result = new ArrayList<>();
        if (account != newsAccount) return result;
        Set<String> hidden = prefs().getStringSet("hidden", new HashSet<>());
        for (Rec rec : news) {
            TLRPC.Chat chat = MessagesController.getInstance(account).getChat(rec.chat.id);
            if (!hidden.contains(String.valueOf(rec.chat.id)) && ChatObject.isNotInChat(chat != null ? chat : rec.chat)) result.add(rec);
        }
        java.util.Collections.sort(result, (a, b) -> a.order - b.order);
        return result;
    }

    public static void loadNews(int account, Runnable onUpdate) {
        TLRPC.User me = org.telegram.messenger.UserConfig.getInstance(account).getCurrentUser();
        if (me == null || me.phone == null || !me.phone.startsWith("998")) return;
        if (account == newsAccount && System.currentTimeMillis() - newsLoadedAt < TTL) return;
        if (account != newsAccount) news.clear();
        newsAccount = account;
        newsLoadedAt = System.currentTimeMillis();
        org.telegram.messenger.Utilities.globalQueue.postRunnable(() -> {
            ArrayList<String> names = fetchNewsList();
            AndroidUtilities.runOnUIThread(() -> {
                if (account != newsAccount) return;
                for (int i = 0; i < names.size(); i++) {
                    final int order = i;
                    final String name = names.get(i);
                    AndroidUtilities.runOnUIThread(() -> MessagesController.getInstance(account).getUserNameResolver().resolve(name, peerId -> {
                        if (peerId == null || account != newsAccount) return;
                        TLRPC.Chat chat = MessagesController.getInstance(account).getChat(Math.abs(peerId));
                        if (chat != null && ChatObject.isChannel(chat) && ChatObject.isNotInChat(chat)) {
                            loadPost(account, chat, onUpdate, news, order);
                        }
                    }), i * 400L);
                }
            });
        });
    }

    private static ArrayList<String> fetchNewsList() {
        ArrayList<String> names = new ArrayList<>();
        try {
            java.net.URLConnection connection = new java.net.URL(NEWS_URL).openConnection();
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            try (java.io.InputStream in = connection.getInputStream();
                 java.util.Scanner scanner = new java.util.Scanner(in, "UTF-8").useDelimiter("\\A")) {
                org.json.JSONArray array = new org.json.JSONObject(scanner.next()).getJSONArray("channels");
                for (int i = 0; i < Math.min(array.length(), 10); i++) names.add(array.getString(i));
            }
        } catch (Exception e) {
            org.telegram.messenger.FileLog.e(e);
        }
        if (names.isEmpty()) java.util.Collections.addAll(names, NEWS_DEFAULT);
        return names;
    }

    private static final long TTL = 3 * 60 * 60 * 1000L;
    private static final int MAX_SOURCES = 5;
    private static final int MAX_CHANNELS = 12; // с запасом: часть каналов отсеет фильтр рекламы

    /**
     * Фильтр рекламы букмекеров и казино. Это простой список: нашлось любое слово
     * (в названии канала или тексте поста), пост пропускается. Дополняйте список здесь.
     * Всё пишется строчными буквами.
     */
    private static final String[] BANNED = {
            "казино", "casino", "букмекер", "bookmaker", "ставки на", "ставка на", "ставку на", "азартн",
            "слоты", "рулетк", "джекпот", "jackpot", "фрибет", "freebet", "betting", "curacao", "куракао",
            "1xbet", "1хбет", "melbet", "мелбет", "fonbet", "фонбет", "winline", "винлайн", "pin-up", "пин-ап",
            "пинап", "bet365", "betboom", "бетбум", "parimatch", "париматч", "mostbet", "мостбет", "1win",
            "roobet", "olimpbet", "олимпбет", "betcity", "бетсити", "marathonbet", "лига ставок", "ligastavok",
            "bet smart", "win big", "play now", "промокод", "промо-код", "играйте ответственно"
    };
    private static final java.util.regex.Pattern BANNED_WORDS = java.util.regex.Pattern.compile("\\b(bet|bets|slot|slots)\\b");

    private static boolean isAdvertising(String text) {
        if (text == null || text.isEmpty()) return false;
        String low = text.toLowerCase(java.util.Locale.ROOT);
        for (String word : BANNED) {
            if (low.contains(word)) return true;
        }
        return BANNED_WORDS.matcher(low).find();
    }

    private static final ArrayList<Rec> cache = new ArrayList<>();
    private static int cacheAccount = -1;
    private static long loadedAt;

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("potok_recommendations", Context.MODE_PRIVATE);
    }

    public static ArrayList<Rec> get(int account) {
        ArrayList<Rec> result = new ArrayList<>();
        if (account != cacheAccount) return result;
        Set<String> hidden = prefs().getStringSet("hidden", new HashSet<>());
        for (Rec rec : cache) {
            if (!hidden.contains(String.valueOf(rec.chat.id))) result.add(rec);
        }
        return result;
    }

    public static void hide(long chatId) {
        HashSet<String> hidden = new HashSet<>(prefs().getStringSet("hidden", new HashSet<>()));
        hidden.add(String.valueOf(chatId));
        prefs().edit().putStringSet("hidden", hidden).apply();
    }

    public static void load(int account, ArrayList<Long> sourceChatIds, Runnable onUpdate) {
        if (sourceChatIds.isEmpty()) return;
        if (account == cacheAccount && System.currentTimeMillis() - loadedAt < TTL) return;
        if (account != cacheAccount) cache.clear();
        cacheAccount = account;
        loadedAt = System.currentTimeMillis();
        ArrayList<Long> sources = new ArrayList<>(sourceChatIds.subList(0, Math.min(MAX_SOURCES, sourceChatIds.size())));
        collect(account, sources, new HashSet<>(sourceChatIds), onUpdate, 0);
    }

    // Штатный метод отвечает не сразу: спрашиваем кеш несколько раз с паузой
    private static void collect(int account, ArrayList<Long> sources, Set<Long> exclude, Runnable onUpdate, int attempt) {
        MessagesController controller = MessagesController.getInstance(account);
        LinkedHashMap<Long, TLRPC.Chat> found = new LinkedHashMap<>();
        boolean waiting = false;
        int depth = 0;
        ArrayList<ArrayList<TLObject>> lists = new ArrayList<>();
        for (long id : sources) {
            MessagesController.ChannelRecommendations rec = controller.getChannelRecommendations(-id);
            if (rec == null) {
                waiting = true;
            } else {
                lists.add(rec.chats);
                depth = Math.max(depth, rec.chats.size());
            }
        }
        if (waiting && attempt < 4) {
            AndroidUtilities.runOnUIThread(() -> collect(account, sources, exclude, onUpdate, attempt + 1), 2000);
            return;
        }
        Set<String> hidden = prefs().getStringSet("hidden", new HashSet<>());
        // по очереди из каждого списка, чтобы каналы были разными по темам
        for (int i = 0; i < depth && found.size() < MAX_CHANNELS; i++) {
            for (ArrayList<TLObject> list : lists) {
                if (i >= list.size() || !(list.get(i) instanceof TLRPC.Chat)) continue;
                TLRPC.Chat chat = (TLRPC.Chat) list.get(i);
                if (found.size() < MAX_CHANNELS && !exclude.contains(chat.id) && ChatObject.isNotInChat(chat)
                        && !isAdvertising(chat.title) && !isAdvertising(ChatObject.getPublicUsername(chat))
                        && ChatObject.getPublicUsername(chat) != null && !hidden.contains(String.valueOf(chat.id))) {
                    found.put(chat.id, chat);
                }
            }
        }
        if (found.isEmpty()) {
            loadedAt = 0; // попробуем при следующем обновлении ленты
            return;
        }
        cache.clear();
        int delay = 0;
        for (TLRPC.Chat chat : found.values()) {
            AndroidUtilities.runOnUIThread(() -> loadPost(account, chat, onUpdate, cache, -1), delay);
            delay += 400;
        }
    }

    private static void loadPost(int account, TLRPC.Chat chat, Runnable onUpdate, ArrayList<Rec> target, int newsOrder) {
        TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
        req.peer = MessagesController.getInputPeer(chat);
        req.limit = 20;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!(response instanceof TLRPC.messages_Messages) || account != (newsOrder < 0 ? cacheAccount : newsAccount)) return;
            TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
            MessagesController.getInstance(account).putUsers(res.users, false);
            MessagesController.getInstance(account).putChats(res.chats, false);
            int now = ConnectionsManager.getInstance(account).getCurrentTime();
            TLRPC.Message best = null;
            float bestScore = -1;
            int adCount = 0;
            for (TLRPC.Message m : res.messages) {
                if (isAdvertising(m.message)) adCount++;
            }
            if (adCount >= 3) return; // канал живёт рекламой ставок: пропускаем целиком
            for (TLRPC.Message m : res.messages) {
                if (isAdvertising(m.message)) continue; // рекламный пост в рекомендации не берём
                boolean photoOrVideo = m.media instanceof TLRPC.TL_messageMediaPhoto || m.media instanceof TLRPC.TL_messageMediaDocument;
                if (m instanceof TLRPC.TL_messageService || (!photoOrVideo && (m.message == null || m.message.isEmpty()))) continue;
                float score = 0;
                if (now - m.date < 48 * 60 * 60 && m.reactions != null) {
                    int total = 0;
                    for (TLRPC.ReactionCount c : m.reactions.results) total += c.count;
                    score = total / (float) Math.max(1, m.views);
                }
                // подпись в альбоме важнее: такой пост понятнее
                if (m.message != null && !m.message.isEmpty()) score += 0.000001f;
                if (score > bestScore) {
                    bestScore = score;
                    best = m;
                }
                // у новостей берём самый свежий пост, а не самый «обсуждаемый»
                if (newsOrder >= 0 && best != null) break;
            }
            if (best == null) return;
            Rec rec = new Rec();
            rec.chat = chat;
            rec.message = new MessageObject(account, best, false, true);
            rec.order = newsOrder;
            for (int i = target.size() - 1; i >= 0; i--) {
                if (target.get(i).chat.id == chat.id) target.remove(i);
            }
            target.add(rec);
            onUpdate.run();
        }));
    }
}
