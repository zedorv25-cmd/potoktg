package org.telegram.ui.Components;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.Reactions.ReactionsEffectOverlay;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble;

import java.util.ArrayList;
import java.util.Collections;

/** Один ряд реакций поста в ленте: по убыванию числа, не влезающие не показываются. */
public class PotokReactionsRow extends ViewGroup {

    private final Theme.ResourcesProvider resourcesProvider;
    private MessageObject message;
    private BaseFragment fragment;
    private Runnable openPost;
    private boolean sending;

    public PotokReactionsRow(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
    }

    public void set(MessageObject messageObject, BaseFragment baseFragment, Runnable onPaid) {
        message = messageObject;
        fragment = baseFragment;
        openPost = onPaid;
        sending = false;
        removeAllViews();
        TLRPC.TL_messageReactions reactions = message.messageOwner.reactions;
        if (reactions != null && reactions.results != null) {
            ArrayList<TLRPC.ReactionCount> sorted = new ArrayList<>(reactions.results);
            Collections.sort(sorted, (a, b) -> Integer.compare(b.count, a.count));
            for (TLRPC.ReactionCount count : sorted) {
                if (count.count > 0) {
                    addView(new Pill(getContext(), count));
                }
            }
        }
        setVisibility(getChildCount() > 0 ? VISIBLE : GONE);
    }

    /** Реакция из меню поста. */
    public void react(String emoticon) {
        TLRPC.TL_reactionEmoji reaction = new TLRPC.TL_reactionEmoji();
        reaction.emoticon = emoticon;
        react(reaction);
    }

    /** Обычная или особая (custom emoji) реакция. */
    public void react(TLRPC.Reaction reaction) {
        if (message == null || sending) return;
        for (int i = 0; i < getChildCount(); i++) {
            Pill pill = (Pill) getChildAt(i);
            if (same(pill.count.reaction, reaction)) {
                toggle(pill);
                return;
            }
        }
        if (message.messageOwner.reactions == null) {
            message.messageOwner.reactions = new TLRPC.TL_messageReactions();
        }
        TLRPC.TL_reactionCount count = new TLRPC.TL_reactionCount();
        count.reaction = reaction;
        message.messageOwner.reactions.results.add(count);
        Pill pill = new Pill(getContext(), count);
        addView(pill);
        setVisibility(VISIBLE);
        post(() -> toggle(pill));
    }

    public static boolean same(TLRPC.Reaction a, TLRPC.Reaction b) {
        if (a instanceof TLRPC.TL_reactionEmoji && b instanceof TLRPC.TL_reactionEmoji) {
            return ((TLRPC.TL_reactionEmoji) a).emoticon.equals(((TLRPC.TL_reactionEmoji) b).emoticon);
        }
        if (a instanceof TLRPC.TL_reactionCustomEmoji && b instanceof TLRPC.TL_reactionCustomEmoji) {
            return ((TLRPC.TL_reactionCustomEmoji) a).document_id == ((TLRPC.TL_reactionCustomEmoji) b).document_id;
        }
        return false;
    }

    private void refresh() {
        for (int i = 0; i < getChildCount(); i++) {
            ((Pill) getChildAt(i)).update();
        }
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int height = AndroidUtilities.dp(28);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), height);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int x = 0;
        boolean full = false;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            int w = child.getMeasuredWidth();
            full = full || x + w > r - l;
            if (full) {
                child.layout(0, 0, 0, 0);
            } else {
                child.layout(x, 0, x + w, b - t);
                x += w + AndroidUtilities.dp(4);
            }
        }
    }

    private void toggle(Pill pill) {
        TLRPC.ReactionCount tapped = pill.count;
        if (tapped.reaction instanceof TLRPC.TL_reactionPaid) {
            openPost.run();
            return;
        }
        if (sending || message == null || fragment == null) {
            return;
        }
        final MessageObject target = message;
        final int account = target.currentAccount;
        final TLRPC.TL_messageReactions reactions = target.messageOwner.reactions;

        ArrayList<TLRPC.ReactionCount> mine = new ArrayList<>();
        for (TLRPC.ReactionCount c : reactions.results) {
            if (c.chosen && c != tapped && !(c.reaction instanceof TLRPC.TL_reactionPaid)) {
                mine.add(c);
            }
        }
        Collections.sort(mine, (a, b) -> Integer.compare(a.chosen_order, b.chosen_order));

        final ArrayList<TLRPC.ReactionCount> changed = new ArrayList<>();
        final ArrayList<Boolean> oldChosen = new ArrayList<>();
        final ArrayList<Integer> oldCount = new ArrayList<>();
        final boolean adding = !tapped.chosen;
        if (adding) {
            int max = Math.max(1, MessagesController.getInstance(account).getMaxUserReactionsCount());
            while (mine.size() >= max) {
                TLRPC.ReactionCount old = mine.remove(0);
                changed.add(old);
                oldChosen.add(old.chosen);
                oldCount.add(old.count);
                old.chosen = false;
                old.count--;
            }
        }
        changed.add(tapped);
        oldChosen.add(tapped.chosen);
        oldCount.add(tapped.count);
        tapped.chosen = adding;
        tapped.count += adding ? 1 : -1;
        if (adding) {
            tapped.chosen_order = mine.isEmpty() ? 0 : mine.get(mine.size() - 1).chosen_order + 1;
            mine.add(tapped);
        }
        refresh();

        TLRPC.TL_messages_sendReaction req = new TLRPC.TL_messages_sendReaction();
        req.peer = MessagesController.getInstance(account).getInputPeer(target.getDialogId());
        req.msg_id = target.getId();
        for (TLRPC.ReactionCount c : mine) {
            req.reaction.add(c.reaction);
            req.flags |= 1;
        }

        if (adding) {
            performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
            ReactionsEffectOverlay.show(fragment, null, pill.icon, null,
                    pill.icon.getLeft(), pill.icon.getTop(),
                    ReactionsLayoutInBubble.VisibleReaction.fromTL(tapped.reaction),
                    account, ReactionsEffectOverlay.SHORT_ANIMATION);
            ReactionsEffectOverlay.startAnimation();
        }

        sending = true;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (response != null) {
                MessagesController.getInstance(account).processUpdates((TLRPC.Updates) response, false);
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (error != null) {
                    // сервер уже в этом состоянии (пост в ленте устарел): отметку оставляем, числа не трогаем
                    boolean same = error.text != null && error.text.contains("MESSAGE_NOT_MODIFIED");
                    for (int i = 0; i < changed.size(); i++) {
                        if (!same) changed.get(i).chosen = oldChosen.get(i);
                        changed.get(i).count = oldCount.get(i);
                    }
                }
                if (message == target) {
                    sending = false;
                    refresh();
                }
            });
        });
    }

    private class Pill extends LinearLayout {
        final TLRPC.ReactionCount count;
        final Icon icon;
        private final AnimatedTextView number;
        private int shown = -1;

        Pill(Context context, TLRPC.ReactionCount count) {
            super(context);
            this.count = count;
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8), 0);
            icon = new Icon(context, count.reaction);
            addView(icon, LayoutHelper.createLinear(20, 20, 0, Gravity.CENTER_VERTICAL, 0, 0, 6, 0));
            number = new AnimatedTextView(context, false, true, true);
            number.setTextSize(AndroidUtilities.dp(13));
            number.setTypeface(AndroidUtilities.bold());
            number.setGravity(Gravity.CENTER_HORIZONTAL);
            // Ширина задаётся один раз и с запасом на +1: если менять её на ходу, анимация цифр сбивается
            android.graphics.Paint paint = new android.graphics.Paint();
            paint.setTextSize(AndroidUtilities.dp(13));
            paint.setTypeface(AndroidUtilities.bold());
            float width = Math.max(paint.measureText(format(count.count)), paint.measureText(format(count.chosen ? count.count : count.count + 1)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) Math.ceil(width) + AndroidUtilities.dp(1), AndroidUtilities.dp(22));
            lp.gravity = Gravity.CENTER_VERTICAL;
            addView(number, lp);
            setOnClickListener(v -> toggle(this));
            update();
        }

        private String format(int value) {
            return LocaleController.formatShortNumber(Math.max(0, value), null);
        }

        void update() {
            if (shown != count.count) {
                // при росте старая цифра уходит вверх, новая поднимается снизу
                number.setText(format(count.count), shown >= 0, count.count < shown);
                shown = count.count;
            }
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(AndroidUtilities.dp(14));
            int accent = Theme.getColor(Theme.key_chat_inReactionButtonBackground, resourcesProvider);
            bg.setColor(count.chosen ? accent : ColorUtils.setAlphaComponent(accent, 0x1F));
            number.setTextColor(Theme.getColor(count.chosen ? Theme.key_chat_inBubble : Theme.key_chat_inReactionButtonText, resourcesProvider));
            setBackground(bg);
        }
    }

    private static class Icon extends View implements org.telegram.messenger.NotificationCenter.NotificationCenterDelegate {
        private Drawable emoji;
        private AnimatedEmojiDrawable custom;

        Icon(Context context, TLRPC.Reaction reaction) {
            super(context);
            if (reaction instanceof TLRPC.TL_reactionCustomEmoji) {
                custom = AnimatedEmojiDrawable.make(UserConfig.selectedAccount, AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES, ((TLRPC.TL_reactionCustomEmoji) reaction).document_id);
            } else if (reaction instanceof TLRPC.TL_reactionEmoji) {
                emoji = Emoji.getEmojiBigDrawable(((TLRPC.TL_reactionEmoji) reaction).emoticon);
            } else {
                emoji = Emoji.getEmojiBigDrawable("\u2B50");
            }
            // иначе смайлик рисуется крупнее своей области и обрезается
            if (emoji instanceof Emoji.EmojiDrawable) {
                ((Emoji.EmojiDrawable) emoji).fullSize = false;
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            org.telegram.messenger.NotificationCenter.getGlobalInstance().addObserver(this, org.telegram.messenger.NotificationCenter.emojiLoaded);
            if (custom != null) custom.addView(this);
        }

        // картинки смайликов догружаются с задержкой: перерисовываем, когда они готовы
        @Override
        public void didReceivedNotification(int id, int account, Object... args) {
            if (id == org.telegram.messenger.NotificationCenter.emojiLoaded) {
                invalidate();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            org.telegram.messenger.NotificationCenter.getGlobalInstance().removeObserver(this, org.telegram.messenger.NotificationCenter.emojiLoaded);
            if (custom != null) custom.removeView(this);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            Drawable d = custom != null ? custom : emoji;
            if (d != null) {
                d.setBounds(0, 0, getWidth(), getHeight());
                d.draw(canvas);
            }
        }
    }
}
