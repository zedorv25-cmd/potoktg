package org.telegram.ui;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;

/**
 * Помнит, какие посты каналов уже сохранены в Избранное (по последним сообщениям Избранного),
 * чтобы закладка в ленте показывала верное состояние, а повторное нажатие убирало сохранение.
 */
public final class PotokSavedIndex {

    private static final HashSet<String> keys = new HashSet<>();
    private static final HashMap<Integer, Integer> state = new HashMap<>(); // аккаунт -> 1 грузится, 2 готово
    private static final ArrayList<Runnable> waiting = new ArrayList<>();
    private static final int PAGES = 3;

    private PotokSavedIndex() {
    }

    private static String key(long channelId, int postId) {
        return channelId + ":" + postId;
    }

    public static boolean has(long channelId, int postId) {
        return keys.contains(key(channelId, postId));
    }

    public static void add(long channelId, int postId) {
        keys.add(key(channelId, postId));
    }

    public static void remove(long channelId, int postId) {
        keys.remove(key(channelId, postId));
    }

    /** Один раз за запуск читает последние сохранённые сообщения и запоминает посты каналов среди них. */
    public static void ensureLoaded(int account, Runnable done) {
        Integer st = state.get(account);
        if (st != null && st == 2) {
            return;
        }
        waiting.add(done);
        if (st != null) {
            return;
        }
        state.put(account, 1);
        loadPage(account, 0, 0);
    }

    private static void loadPage(int account, int offsetId, int page) {
        TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
        req.peer = MessagesController.getInstance(account).getInputPeer(UserConfig.getInstance(account).getClientUserId());
        req.limit = 100;
        req.offset_id = offsetId;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            int last = 0;
            boolean more = false;
            if (response instanceof TLRPC.messages_Messages) {
                TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
                for (TLRPC.Message m : res.messages) {
                    last = last == 0 ? m.id : Math.min(last, m.id);
                    if (m.fwd_from != null && m.fwd_from.from_id instanceof TLRPC.TL_peerChannel && m.fwd_from.channel_post != 0) {
                        add(m.fwd_from.from_id.channel_id, m.fwd_from.channel_post);
                    }
                }
                more = res.messages.size() >= 100;
            }
            if (more && page + 1 < PAGES) {
                loadPage(account, last, page + 1);
                return;
            }
            state.put(account, 2);
            ArrayList<Runnable> copy = new ArrayList<>(waiting);
            waiting.clear();
            for (Runnable r : copy) {
                r.run();
            }
        }));
    }

    /** Находит в последних сообщениях Избранного копии этих постов и удаляет их. */
    public static void deleteCopies(int account, long channelId, Set<Integer> postIds, Runnable after) {
        final long self = UserConfig.getInstance(account).getClientUserId();
        TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
        req.peer = MessagesController.getInstance(account).getInputPeer(self);
        req.limit = 100;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (response instanceof TLRPC.messages_Messages) {
                ArrayList<Integer> ids = new ArrayList<>();
                for (TLRPC.Message m : ((TLRPC.messages_Messages) response).messages) {
                    if (m.fwd_from != null && m.fwd_from.from_id instanceof TLRPC.TL_peerChannel
                            && m.fwd_from.from_id.channel_id == channelId && postIds.contains(m.fwd_from.channel_post)) {
                        ids.add(m.id);
                    }
                }
                if (!ids.isEmpty()) {
                    MessagesController.getInstance(account).deleteMessages(ids, null, null, self, 0, false, 0);
                }
            }
            if (after != null) {
                after.run();
            }
        }));
    }
}
