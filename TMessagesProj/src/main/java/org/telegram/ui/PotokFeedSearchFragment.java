package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.PotokFeedPostCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

/** Поиск по ленте: ищет по постам каналов, на которые вы подписаны, за последние 30 дней. */
public class PotokFeedSearchFragment extends BaseFragment {

    private static final int DAYS = 30;
    private static final int PAGE = 30;

    private static class Result {
        final ArrayList<MessageObject> messages = new ArrayList<>();
        TLRPC.Chat channel;
    }

    private final ArrayList<Result> results = new ArrayList<>();
    private RecyclerListView listView;
    private RecyclerListView.SelectionAdapter adapter;
    private TextView statusView;
    private String query = "";
    private int requestId;      // чтобы игнорировать устаревшие ответы
    private boolean loading;
    private boolean endReached;
    private int offsetRate;
    private int offsetId;
    private TLRPC.InputPeer offsetPeer = new TLRPC.TL_inputPeerEmpty();
    private Set<String> hiddenChannels = new HashSet<>();
    private final Runnable searchRunnable = this::startSearch;

    @Override
    public View createView(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("potok_feed_filter", Context.MODE_PRIVATE);
        hiddenChannels = new HashSet<>(prefs.getStringSet("hidden_channels", new HashSet<>()));

        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });
        ActionBarMenu menu = actionBar.createMenu();
        ActionBarMenuItem searchItem = menu.addItem(0, R.drawable.outline_header_search).setIsSearchField(true)
                .setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
                    @Override
                    public void onSearchCollapse() {
                        finishFragment();
                    }

                    @Override
                    public void onTextChanged(EditText editText) {
                        query = editText.getText().toString().trim();
                        AndroidUtilities.cancelRunOnUIThread(searchRunnable);
                        if (query.length() < 2) {
                            requestId++;
                            clearResults();
                            setStatus(LocaleController.getString(R.string.PotokSearchStart));
                            return;
                        }
                        AndroidUtilities.runOnUIThread(searchRunnable, 500);
                    }
                });
        searchItem.setSearchFieldHint(LocaleController.getString(R.string.PotokSearchHint));

        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        fragmentView = root;

        listView = new RecyclerListView(context);
        listView.setLayoutManager(new LinearLayoutManager(context));
        listView.setClipToPadding(false);
        listView.setPadding(0, dp(40), 0, dp(12));
        adapter = new RecyclerListView.SelectionAdapter() {
            @Override
            public boolean isEnabled(RecyclerView.ViewHolder holder) {
                return false;
            }

            @Override
            public int getItemCount() {
                return results.size();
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
                cell.setParentActivity(getParentActivity());
                cell.setParentFragment(PotokFeedSearchFragment.this);
                return new RecyclerListView.Holder(cell);
            }

            @Override
            public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
                Result item = results.get(position);
                ((PotokFeedPostCell) holder.itemView).setPost(item.messages, item.channel);
            }
        };
        listView.setAdapter(adapter);
        listView.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                LinearLayoutManager lm = (LinearLayoutManager) rv.getLayoutManager();
                if (lm != null && lm.findLastVisibleItemPosition() >= results.size() - 3) {
                    loadMore();
                }
            }
        });
        root.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        statusView = new TextView(context);
        statusView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        statusView.setTextSize(14);
        statusView.setGravity(Gravity.CENTER);
        statusView.setText(LocaleController.getString(R.string.PotokSearchStart));
        root.addView(statusView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 36, Gravity.TOP));

        AndroidUtilities.runOnUIThread(() -> searchItem.openSearch(true), 200);
        return root;
    }

    private void setStatus(String text) {
        statusView.setText(text);
    }

    private void clearResults() {
        results.clear();
        adapter.notifyDataSetChanged();
        offsetRate = 0;
        offsetId = 0;
        offsetPeer = new TLRPC.TL_inputPeerEmpty();
        endReached = false;
        loading = false;
    }

    private void startSearch() {
        requestId++;
        clearResults();
        setStatus(LocaleController.getString(R.string.PotokSearchLoading));
        loadMore();
    }

    private void loadMore() {
        if (loading || endReached || query.length() < 2) return;
        loading = true;
        final int myRequest = requestId;
        TLRPC.TL_messages_searchGlobal req = new TLRPC.TL_messages_searchGlobal();
        req.broadcasts_only = true; // только посты каналов из ваших чатов
        req.q = query;
        req.filter = new TLRPC.TL_inputMessagesFilterEmpty();
        req.min_date = getConnectionsManager().getCurrentTime() - DAYS * 24 * 60 * 60;
        req.offset_rate = offsetRate;
        req.offset_peer = offsetPeer;
        req.offset_id = offsetId;
        req.limit = PAGE;
        getConnectionsManager().sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (myRequest != requestId) return;
            loading = false;
            if (!(response instanceof TLRPC.messages_Messages)) {
                setStatus(LocaleController.getString(R.string.PotokSearchNone));
                return;
            }
            TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
            getMessagesController().putUsers(res.users, false);
            getMessagesController().putChats(res.chats, false);
            int before = results.size();
            TLRPC.Message last = null;
            for (TLRPC.Message m : res.messages) {
                last = m;
                if (!(m.peer_id instanceof TLRPC.TL_peerChannel) || m.peer_id.channel_id == 0) continue;
                long channelId = m.peer_id.channel_id;
                if (hiddenChannels.contains(String.valueOf(channelId))) continue;
                TLRPC.Chat channel = getMessagesController().getChat(channelId);
                if (channel == null) continue;
                Result r = new Result();
                r.channel = channel;
                r.messages.add(new MessageObject(currentAccount, m, true, true));
                results.add(r);
            }
            if (last != null) {
                offsetId = last.id;
                offsetPeer = getMessagesController().getInputPeer(last.peer_id);
            }
            if (res instanceof TLRPC.TL_messages_messagesSlice) {
                offsetRate = ((TLRPC.TL_messages_messagesSlice) res).next_rate;
            }
            if (res.messages.size() < PAGE || last == null) {
                endReached = true;
            }
            if (results.size() != before) {
                adapter.notifyItemRangeInserted(before, results.size() - before);
            }
            if (results.isEmpty()) {
                // страница могла целиком состоять из скрытых каналов: продолжаем, пока есть история
                if (!endReached) {
                    loadMore();
                } else {
                    setStatus(LocaleController.getString(R.string.PotokSearchNone));
                }
            } else {
                setStatus(LocaleController.getString(R.string.PotokSearchFound));
            }
        }));
    }

    @Override
    public void onFragmentDestroy() {
        AndroidUtilities.cancelRunOnUIThread(searchRunnable);
        requestId++;
        super.onFragmentDestroy();
    }
}
