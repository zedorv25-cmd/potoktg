package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.PotokFeedPostCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.PotokSavedToggle;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;

/** Вкладка «Из ленты» в Избранном: посты каналов, сохранённые из ленты, в виде тех же карточек. */
public class PotokSavedFeedFragment extends BaseFragment {

    private static class SavedItem {
        final ArrayList<MessageObject> messages = new ArrayList<>();
        TLRPC.Chat channel;
    }

    private final ArrayList<SavedItem> items = new ArrayList<>();
    private RecyclerListView listView;
    private RecyclerListView.SelectionAdapter adapter;
    private TextView emptyView;
    private boolean loading;
    private boolean endReached;
    private int lastId;
    private long currentGroup;
    private SavedItem currentItem;

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(LocaleController.getString(R.string.SavedMessages));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        fragmentView = root;

        listView = new RecyclerListView(context);
        listView.setLayoutManager(new LinearLayoutManager(context));
        listView.setClipToPadding(false);
        listView.setPadding(0, dp(52), 0, dp(12));
        adapter = new RecyclerListView.SelectionAdapter() {
            @Override
            public boolean isEnabled(RecyclerView.ViewHolder holder) {
                return false;
            }

            @Override
            public int getItemCount() {
                return items.size();
            }

            @Override
            public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
                PotokFeedPostCell cell = new PotokFeedPostCell(parent.getContext(), null);
                RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT);
                lp.leftMargin = dp(8);
                lp.rightMargin = dp(8);
                lp.topMargin = dp(6);
                lp.bottomMargin = dp(6);
                cell.setLayoutParams(lp);
                cell.setSavedMode(true);
                cell.setParentActivity(getParentActivity());
                cell.setParentFragment(PotokSavedFeedFragment.this);
                return new RecyclerListView.Holder(cell);
            }

            @Override
            public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
                SavedItem item = items.get(position);
                ((PotokFeedPostCell) holder.itemView).setPost(item.messages, item.channel);
            }
        };
        listView.setAdapter(adapter);
        listView.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                LinearLayoutManager lm = (LinearLayoutManager) rv.getLayoutManager();
                if (lm != null && lm.findLastVisibleItemPosition() >= items.size() - 3) {
                    loadMore();
                }
            }
        });
        root.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        emptyView = new TextView(context);
        emptyView.setText(LocaleController.getString(R.string.PotokSavedEmpty));
        emptyView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        emptyView.setTextSize(15);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(dp(32), 0, dp(32), 0);
        emptyView.setVisibility(View.GONE);
        root.addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));

        PotokSavedToggle toggle = new PotokSavedToggle(context, 1, index -> {
            if (index == 0) {
                Bundle args = new Bundle();
                args.putLong("user_id", getUserConfig().getClientUserId());
                presentFragment(new ChatActivity(args), true);
            }
        });
        FrameLayout.LayoutParams toggleLp = new FrameLayout.LayoutParams(dp(204), dp(34), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        toggleLp.topMargin = dp(8);
        root.addView(toggle, toggleLp);

        loadMore();
        return root;
    }

    /** Убирает карточку после «убрать из сохранённого». */
    public void removeItem(ArrayList<MessageObject> messages) {
        for (int i = 0; i < items.size(); i++) {
            SavedItem item = items.get(i);
            if (item.messages == messages || (!messages.isEmpty() && item.messages.contains(messages.get(0)))) {
                items.remove(i);
                adapter.notifyItemRemoved(i);
                break;
            }
        }
        emptyView.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void loadMore() {
        if (loading || endReached) return;
        loading = true;
        TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
        req.peer = getMessagesController().getInputPeer(getUserConfig().getClientUserId());
        req.limit = 100;
        req.offset_id = lastId;
        getConnectionsManager().sendRequest(req, (response, error) -> org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> {
            loading = false;
            if (!(response instanceof TLRPC.messages_Messages)) {
                return;
            }
            TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
            getMessagesController().putUsers(res.users, false);
            getMessagesController().putChats(res.chats, false);
            if (res.messages.isEmpty()) {
                endReached = true;
            }
            int before = items.size();
            for (TLRPC.Message m : res.messages) {
                lastId = lastId == 0 ? m.id : Math.min(lastId, m.id);
                if (m.fwd_from == null || !(m.fwd_from.from_id instanceof TLRPC.TL_peerChannel)) {
                    currentItem = null;
                    currentGroup = 0;
                    continue;
                }
                MessageObject mo = new MessageObject(currentAccount, m, true, true);
                if (m.grouped_id != 0 && currentItem != null && currentGroup == m.grouped_id) {
                    currentItem.messages.add(0, mo);
                    continue;
                }
                long channelId = m.fwd_from.from_id.channel_id;
                TLRPC.Chat channel = getMessagesController().getChat(channelId);
                if (channel == null) {
                    TLRPC.TL_channel stub = new TLRPC.TL_channel();
                    stub.id = channelId;
                    stub.title = m.fwd_from.from_name != null ? m.fwd_from.from_name : "";
                    channel = stub;
                }
                SavedItem item = new SavedItem();
                item.channel = channel;
                item.messages.add(mo);
                items.add(item);
                currentItem = item;
                currentGroup = m.grouped_id;
            }
            if (items.size() != before) {
                adapter.notifyItemRangeInserted(before, items.size() - before);
            }
            emptyView.setVisibility(items.isEmpty() && endReached ? View.VISIBLE : View.GONE);
            // пока постов из ленты мало, а история ещё есть — догружаем
            if (!endReached && items.size() < 10) {
                loadMore();
            }
        }));
    }
}
