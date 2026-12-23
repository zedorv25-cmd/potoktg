package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Cells.PotokFeedPostCell;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Поиск по ленте: посты каналов, на которые вы подписаны. Период и каналы выбираются, результаты — карточками или списком. */
public class PotokFeedSearchFragment extends BaseFragment {

    private static final int PAGE = 30;
    private static final int[] PERIODS = {7, 30, 90, 0}; // 0 = всё время

    private static class Result {
        final ArrayList<MessageObject> messages = new ArrayList<>();
        TLRPC.Chat channel;
    }

    private final ArrayList<Result> results = new ArrayList<>();
    private RecyclerListView feedList;
    private RecyclerListView resultsList;
    private RecyclerListView.SelectionAdapter feedAdapter;
    private RecyclerListView.SelectionAdapter resultsAdapter;
    private TextView statusView;
    private TextView channelsChip;
    private TextView barText;
    private TextView barAction;
    private View barView;
    private View navUp;
    private View navDown;
    private ImageView periodButton;

    private String query = "";
    private int periodDays = 30;
    private final Set<Long> selectedChannels = new HashSet<>();
    private boolean listMode;
    private int currentIndex;
    private int totalCount;

    private int requestId;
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

        // карточки
        feedList = new RecyclerListView(context);
        feedList.setLayoutManager(new LinearLayoutManager(context));
        feedList.setClipToPadding(false);
        feedList.setPadding(0, dp(44), 0, dp(92));
        feedAdapter = new RecyclerListView.SelectionAdapter() {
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
                PotokFeedPostCell cell = (PotokFeedPostCell) holder.itemView;
                cell.setHighlight(query);
                cell.setPost(item.messages, item.channel);
            }
        };
        feedList.setAdapter(feedAdapter);
        feedList.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                LinearLayoutManager lm = (LinearLayoutManager) rv.getLayoutManager();
                if (lm == null) return;
                int first = lm.findFirstVisibleItemPosition();
                if (first >= 0) {
                    currentIndex = first;
                    updateBar();
                }
                if (lm.findLastVisibleItemPosition() >= results.size() - 3) {
                    loadMore();
                }
            }
        });
        root.addView(feedList, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        // список результатов
        resultsList = new RecyclerListView(context);
        resultsList.setLayoutManager(new LinearLayoutManager(context));
        resultsList.setClipToPadding(false);
        resultsList.setPadding(0, dp(44), 0, dp(92));
        resultsList.setVisibility(View.GONE);
        resultsAdapter = new RecyclerListView.SelectionAdapter() {
            @Override
            public boolean isEnabled(RecyclerView.ViewHolder holder) {
                return true;
            }

            @Override
            public int getItemCount() {
                return results.size();
            }

            @Override
            public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
                return new RecyclerListView.Holder(buildRow(parent.getContext()));
            }

            @Override
            public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
                bindRow((LinearLayout) holder.itemView, results.get(position));
            }
        };
        resultsList.setAdapter(resultsAdapter);
        resultsList.setOnItemClickListener((view, position) -> showFeedAt(position));
        resultsList.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                LinearLayoutManager lm = (LinearLayoutManager) rv.getLayoutManager();
                if (lm != null && lm.findLastVisibleItemPosition() >= results.size() - 3) {
                    loadMore();
                }
            }
        });
        root.addView(resultsList, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        // верхняя строка: фильтр каналов и статус
        LinearLayout topRow = new LinearLayout(context);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        topRow.setPadding(dp(10), 0, dp(14), 0);
        channelsChip = new TextView(context);
        channelsChip.setTextSize(13);
        channelsChip.setTypeface(AndroidUtilities.bold());
        channelsChip.setTextColor(0xff8cc8ff);
        channelsChip.setPadding(dp(12), 0, dp(12), 0);
        channelsChip.setGravity(Gravity.CENTER);
        GradientDrawable chipBg = new GradientDrawable();
        chipBg.setColor(0xff1b2a3c);
        chipBg.setCornerRadius(dp(14));
        channelsChip.setBackground(chipBg);
        channelsChip.setOnClickListener(v -> showChannelsDialog(context));
        topRow.addView(channelsChip, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 28));
        statusView = new TextView(context);
        statusView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        statusView.setTextSize(13);
        statusView.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        statusView.setSingleLine(true);
        topRow.addView(statusView, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 8, 0, 0, 0));
        root.addView(topRow, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 40, Gravity.TOP));

        // нижняя полоса, как в поиске внутри канала
        FrameLayout bar = new FrameLayout(context);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(0xf01b2a3c);
        barBg.setCornerRadius(dp(26));
        bar.setBackground(barBg);
        periodButton = new ImageView(context);
        periodButton.setImageResource(R.drawable.msg_calendar2);
        periodButton.setColorFilter(0xff5aa9f0);
        periodButton.setScaleType(ImageView.ScaleType.CENTER);
        periodButton.setOnClickListener(v -> showPeriodMenu());
        bar.addView(periodButton, LayoutHelper.createFrame(48, 48, Gravity.LEFT | Gravity.CENTER_VERTICAL, 8, 0, 0, 0));
        barText = new TextView(context);
        barText.setTextColor(0xffffffff);
        barText.setTextSize(17);
        barText.setTypeface(AndroidUtilities.bold());
        bar.addView(barText, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));
        barAction = new TextView(context);
        barAction.setTextColor(0xff5aa9f0);
        barAction.setTextSize(17);
        barAction.setTypeface(AndroidUtilities.bold());
        barAction.setPadding(dp(14), dp(12), dp(18), dp(12));
        barAction.setOnClickListener(v -> setListMode(!listMode));
        bar.addView(barAction, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.RIGHT | Gravity.CENTER_VERTICAL));
        barView = bar;
        root.addView(bar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 52, Gravity.BOTTOM, 12, 0, 12, 12));
        bar.setVisibility(View.GONE);

        // кнопки вверх и вниз
        navUp = navButton(context, true);
        navDown = navButton(context, false);
        root.addView(navUp, LayoutHelper.createFrame(46, 46, Gravity.RIGHT | Gravity.BOTTOM, 0, 0, 14, 148));
        root.addView(navDown, LayoutHelper.createFrame(46, 46, Gravity.RIGHT | Gravity.BOTTOM, 0, 0, 14, 96));
        navUp.setVisibility(View.GONE);
        navDown.setVisibility(View.GONE);

        updateChip();
        setStatus(LocaleController.getString(R.string.PotokSearchStart));
        AndroidUtilities.runOnUIThread(() -> searchItem.openSearch(true), 200);
        return root;
    }

    private View navButton(Context context, boolean up) {
        FrameLayout button = new FrameLayout(context);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xf01b2a3c);
        button.setBackground(bg);
        ImageView arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.ic_ab_back);
        arrow.setColorFilter(0xffffffff);
        arrow.setRotation(up ? 90 : -90);
        button.addView(arrow, LayoutHelper.createFrame(24, 24, Gravity.CENTER));
        button.setOnClickListener(v -> {
            if (listMode || results.isEmpty()) return;
            int target = Math.max(0, Math.min(results.size() - 1, currentIndex + (up ? -1 : 1)));
            ((LinearLayoutManager) feedList.getLayoutManager()).scrollToPositionWithOffset(target, dp(44));
            if (!up && target >= results.size() - 3) loadMore();
        });
        return button;
    }

    // ---------- строка списка ----------

    private LinearLayout buildRow(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        row.setLayoutParams(new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
        BackupImageView avatar = new BackupImageView(context);
        avatar.setRoundRadius(dp(24));
        row.addView(avatar, LayoutHelper.createLinear(48, 48, 0, Gravity.TOP, 0, 0, 12, 0));
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(context);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = new TextView(context);
        name.setTextSize(16);
        name.setTypeface(AndroidUtilities.bold());
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        head.addView(name, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        TextView date = new TextView(context);
        date.setTextSize(13);
        date.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        head.addView(date, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 8, 0, 0, 0));
        column.addView(head, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        TextView snippet = new TextView(context);
        snippet.setTextSize(15);
        snippet.setMaxLines(2);
        snippet.setEllipsize(android.text.TextUtils.TruncateAt.END);
        snippet.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        column.addView(snippet, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 3, 0, 0));
        row.addView(column, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        return row;
    }

    private void bindRow(LinearLayout row, Result item) {
        BackupImageView avatar = (BackupImageView) row.getChildAt(0);
        LinearLayout column = (LinearLayout) row.getChildAt(1);
        LinearLayout head = (LinearLayout) column.getChildAt(0);
        TextView name = (TextView) head.getChildAt(0);
        TextView date = (TextView) head.getChildAt(1);
        TextView snippet = (TextView) column.getChildAt(1);
        AvatarDrawable placeholder = new AvatarDrawable();
        placeholder.setInfo(item.channel);
        avatar.setForUserOrChat(item.channel, placeholder);
        name.setText(item.channel.title);
        MessageObject message = item.messages.get(0);
        date.setText(LocaleController.stringForMessageListDate(message.messageOwner.date));
        snippet.setText(makeSnippet(message.messageOwner.message));
    }

    /** Фрагмент текста вокруг найденного слова с подсветкой. */
    private CharSequence makeSnippet(String text) {
        if (text == null) text = "";
        text = text.replace('\n', ' ');
        int idx = text.toLowerCase(Locale.ROOT).indexOf(query.toLowerCase(Locale.ROOT));
        int start = Math.max(0, idx - 30);
        String cut = (start > 0 ? "…" : "") + text.substring(start);
        SpannableString result = new SpannableString(cut);
        if (idx >= 0) {
            int s = idx - start + (start > 0 ? 1 : 0);
            result.setSpan(new BackgroundColorSpan(0x663b82c4), s, Math.min(result.length(), s + query.length()), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return result;
    }

    // ---------- режимы и состояния ----------

    private void showFeedAt(int position) {
        setListMode(false);
        ((LinearLayoutManager) feedList.getLayoutManager()).scrollToPositionWithOffset(position, dp(44));
    }

    private void setListMode(boolean value) {
        listMode = value;
        feedList.setVisibility(listMode ? View.GONE : View.VISIBLE);
        resultsList.setVisibility(listMode ? View.VISIBLE : View.GONE);
        updateBar();
    }

    private void updateBar() {
        boolean has = !results.isEmpty();
        barView.setVisibility(has ? View.VISIBLE : View.GONE);
        int visibleNav = has && !listMode ? View.VISIBLE : View.GONE;
        navUp.setVisibility(visibleNav);
        navDown.setVisibility(visibleNav);
        if (!has) return;
        int total = Math.max(totalCount, results.size());
        if (listMode) {
            barText.setText(String.format(Locale.US, LocaleController.getString(R.string.PotokSearchResultsCount), total));
            barAction.setText(LocaleController.getString(R.string.PotokSearchInFeed));
        } else {
            barText.setText(String.format(Locale.US, LocaleController.getString(R.string.PotokSearchOfTotal), currentIndex + 1, total));
            barAction.setText(LocaleController.getString(R.string.PotokSearchAsList));
        }
    }

    private String periodLabel() {
        switch (periodDays) {
            case 7:
                return LocaleController.getString(R.string.PotokSearchPeriod7);
            case 90:
                return LocaleController.getString(R.string.PotokSearchPeriod90);
            case 0:
                return LocaleController.getString(R.string.PotokSearchPeriodAll);
            default:
                return LocaleController.getString(R.string.PotokSearchPeriod30);
        }
    }

    private void updateChip() {
        String text;
        if (selectedChannels.isEmpty()) {
            text = LocaleController.getString(R.string.PotokSearchAllChannels);
        } else if (selectedChannels.size() == 1) {
            TLRPC.Chat chat = getMessagesController().getChat(selectedChannels.iterator().next());
            text = chat != null ? chat.title : LocaleController.getString(R.string.PotokSearchAllChannels);
        } else {
            text = String.format(Locale.US, LocaleController.getString(R.string.PotokSearchChannelsN), selectedChannels.size());
        }
        channelsChip.setText(text + " ▾");
    }

    private void setStatus(String text) {
        statusView.setText(text);
    }

    private void showPeriodMenu() {
        ItemOptions options = ItemOptions.makeOptions(this, periodButton);
        String[] labels = {
                LocaleController.getString(R.string.PotokSearchPeriod7),
                LocaleController.getString(R.string.PotokSearchPeriod30),
                LocaleController.getString(R.string.PotokSearchPeriod90),
                LocaleController.getString(R.string.PotokSearchPeriodAll)
        };
        for (int i = 0; i < PERIODS.length; i++) {
            final int days = PERIODS[i];
            options.add(R.drawable.msg_calendar2, (days == periodDays ? "✓ " : "") + labels[i], () -> {
                periodDays = days;
                restartIfQuery();
            });
        }
        options.show();
    }

    private void showChannelsDialog(Context context) {
        if (getParentActivity() == null) return;
        ArrayList<TLRPC.Chat> channels = new ArrayList<>();
        for (TLRPC.Dialog d : getMessagesController().getAllDialogs()) {
            if (d.id >= 0) continue;
            TLRPC.Chat chat = getMessagesController().getChat(-d.id);
            if (chat != null && ChatObject.isChannelAndNotMegaGroup(chat) && !chat.left && !hiddenChannels.contains(String.valueOf(chat.id))) {
                channels.add(chat);
            }
        }
        final Set<Long> draft = new HashSet<>(selectedChannels);
        final ArrayList<CheckBoxCell> cells = new ArrayList<>();

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        LinearLayout actions = new LinearLayout(context);
        actions.setPadding(dp(20), dp(4), dp(20), dp(4));
        TextView all = new TextView(context);
        all.setText(LocaleController.getString(R.string.PotokSearchSelectAll));
        all.setTextColor(0xff5aa9f0);
        all.setTextSize(15);
        all.setPadding(0, dp(8), dp(24), dp(8));
        TextView none = new TextView(context);
        none.setText(LocaleController.getString(R.string.PotokSearchClearAll));
        none.setTextColor(0xff5aa9f0);
        none.setTextSize(15);
        none.setPadding(0, dp(8), 0, dp(8));
        actions.addView(all);
        actions.addView(none);
        content.addView(actions);

        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        for (TLRPC.Chat chat : channels) {
            CheckBoxCell cell = new CheckBoxCell(context, 1);
            cell.setText(chat.title, "", draft.contains(chat.id), false);
            cell.setOnClickListener(v -> {
                boolean on = !cell.isChecked();
                cell.setChecked(on, true);
                if (on) draft.add(chat.id); else draft.remove(chat.id);
            });
            cells.add(cell);
            list.addView(cell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 50));
        }
        ScrollView scroll = new ScrollView(context);
        scroll.addView(list);
        content.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, Math.min(320, 50 * Math.max(channels.size(), 1))));
        all.setOnClickListener(v -> {
            draft.clear();
            for (int i = 0; i < channels.size(); i++) {
                draft.add(channels.get(i).id);
                cells.get(i).setChecked(true, true);
            }
        });
        none.setOnClickListener(v -> {
            draft.clear();
            for (CheckBoxCell cell : cells) cell.setChecked(false, true);
        });

        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(LocaleController.getString(R.string.PotokSearchChannelsTitle));
        builder.setView(content);
        builder.setPositiveButton(LocaleController.getString(R.string.PotokSearchDone), (d, w) -> {
            selectedChannels.clear();
            // выбраны все или никто — это «все каналы»
            if (draft.size() != channels.size()) {
                selectedChannels.addAll(draft);
            }
            updateChip();
            restartIfQuery();
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void restartIfQuery() {
        if (query.length() >= 2) {
            AndroidUtilities.cancelRunOnUIThread(searchRunnable);
            startSearch();
        }
    }

    // ---------- поиск ----------

    private void clearResults() {
        results.clear();
        feedAdapter.notifyDataSetChanged();
        resultsAdapter.notifyDataSetChanged();
        offsetRate = 0;
        offsetId = 0;
        offsetPeer = new TLRPC.TL_inputPeerEmpty();
        endReached = false;
        loading = false;
        totalCount = 0;
        currentIndex = 0;
        setListMode(false);
        updateBar();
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
        final int minDate = periodDays > 0 ? getConnectionsManager().getCurrentTime() - periodDays * 24 * 60 * 60 : 0;
        org.telegram.tgnet.TLObject request;
        if (selectedChannels.size() == 1) {
            // один канал: точное число результатов
            TLRPC.TL_messages_search req = new TLRPC.TL_messages_search();
            req.peer = getMessagesController().getInputPeer(-selectedChannels.iterator().next());
            req.q = query;
            req.filter = new TLRPC.TL_inputMessagesFilterEmpty();
            req.min_date = minDate;
            req.offset_id = offsetId;
            req.limit = PAGE;
            request = req;
        } else {
            TLRPC.TL_messages_searchGlobal req = new TLRPC.TL_messages_searchGlobal();
            req.broadcasts_only = true; // только посты каналов из ваших чатов
            req.q = query;
            req.filter = new TLRPC.TL_inputMessagesFilterEmpty();
            req.min_date = minDate;
            req.offset_rate = offsetRate;
            req.offset_peer = offsetPeer;
            req.offset_id = offsetId;
            req.limit = PAGE;
            request = req;
        }
        getConnectionsManager().sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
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
                if (selectedChannels.size() > 1 && !selectedChannels.contains(channelId)) continue;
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
            offsetRate = res.next_rate;
            if (res.count > 0) totalCount = res.count;
            if (res.messages.size() < PAGE || last == null) {
                endReached = true;
            }
            if (results.size() != before) {
                feedAdapter.notifyItemRangeInserted(before, results.size() - before);
                resultsAdapter.notifyItemRangeInserted(before, results.size() - before);
            }
            if (results.isEmpty()) {
                if (!endReached) {
                    loadMore(); // страница могла целиком состоять из скрытых каналов
                } else {
                    setStatus(LocaleController.getString(R.string.PotokSearchNone));
                }
            } else {
                setStatus(String.format(Locale.US, LocaleController.getString(R.string.PotokSearchPeriodLabel), periodLabel()));
            }
            updateBar();
        }));
    }

    @Override
    public void onFragmentDestroy() {
        AndroidUtilities.cancelRunOnUIThread(searchRunnable);
        requestId++;
        super.onFragmentDestroy();
    }
}
