package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.PotokRecommendations;
import org.telegram.ui.ReportBottomSheet;

import java.util.ArrayList;

/** Блок «Рекомендованные»: две карточки одной высоты, листаются вбок. */
public class PotokRecommendedBlockCell extends LinearLayout {

    private static final int CARD_HEIGHT = 384;
    private static final ArrayList<java.lang.ref.WeakReference<View>> scrolls = new ArrayList<>();

    private final BaseFragment fragment;
    private final Runnable onHidden;
    private final LinearLayout cards;
    private final HorizontalScrollView scroll;
    private String boundKey = "";

    public PotokRecommendedBlockCell(Context context, BaseFragment fragment, Runnable onHidden) {
        super(context);
        this.fragment = fragment;
        this.onHidden = onHidden;
        setOrientation(VERTICAL);

        int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText);
        LinearLayout title = new LinearLayout(context);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding(dp(8), dp(4), dp(8), dp(8));
        title.addView(line(context, accent), new LayoutParams(0, dp(1), 1f));
        TextView label = new TextView(context);
        label.setText(org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.PotokRecommendedTitle));
        label.setTextSize(17);
        label.setTypeface(AndroidUtilities.bold());
        label.setTextColor(accent);
        label.setPadding(dp(10), 0, dp(10), 0);
        title.addView(label);
        title.addView(line(context, accent), new LayoutParams(0, dp(1), 1f));
        addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        scroll = new HorizontalScrollView(context) {
            private float startX, startY;

            // иначе свайп по блоку забирают лента или переключение вкладок
            @Override
            public boolean dispatchTouchEvent(MotionEvent ev) {
                if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                    startX = ev.getX();
                    startY = ev.getY();
                    getParent().requestDisallowInterceptTouchEvent(true);
                } else if (ev.getAction() == MotionEvent.ACTION_MOVE
                        && Math.abs(ev.getY() - startY) > AndroidUtilities.touchSlop
                        && Math.abs(ev.getY() - startY) > Math.abs(ev.getX() - startX)) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                return super.dispatchTouchEvent(ev);
            }
        };
        scroll.setHorizontalScrollBarEnabled(false);
        scrolls.add(new java.lang.ref.WeakReference<>(scroll));
        cards = new LinearLayout(context);
        scroll.addView(cards);
        addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
    }

    /** Попало ли касание в карточки: там боковая шторка не должна открываться. */
    public static boolean isTouched(float x, float y) {
        int[] location = new int[2];
        for (java.lang.ref.WeakReference<View> ref : scrolls) {
            View view = ref.get();
            if (view == null || !view.isShown()) continue;
            view.getLocationOnScreen(location);
            if (x >= location[0] && x <= location[0] + view.getWidth() && y >= location[1] && y <= location[1] + view.getHeight()) {
                return true;
            }
        }
        return false;
    }

    private View line(Context context, int accent) {
        View view = new View(context);
        view.setBackgroundColor(ColorUtils.setAlphaComponent(accent, 0x60));
        return view;
    }

    public void set(ArrayList<PotokRecommendations.Rec> recs) {
        StringBuilder key = new StringBuilder();
        for (PotokRecommendations.Rec rec : recs) key.append(rec.chat.id).append(',');
        if (key.toString().equals(boundKey)) return;
        boundKey = key.toString();
        cards.removeAllViews();
        scroll.scrollTo(0, 0);
        int width = AndroidUtilities.displaySize.x - dp(72);
        for (int i = 0; i < recs.size(); i++) {
            LayoutParams lp = new LayoutParams(width, dp(CARD_HEIGHT));
            lp.rightMargin = dp(8);
            cards.addView(card(recs.get(i)), lp);
        }
    }

    private View card(PotokRecommendations.Rec rec) {
        Context context = getContext();
        int account = rec.message.currentAccount;
        int textColor = Theme.getColor(Theme.key_chat_messageTextIn);
        int blue = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText);

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.getColor(Theme.key_chat_inBubble));
        bg.setCornerRadius(dp(16));
        card.setBackground(bg);
        card.setClipToOutline(true);
        card.setOnClickListener(v -> {
            Bundle args = new Bundle();
            args.putLong("chat_id", rec.chat.id);
            args.putInt("message_id", rec.message.getId());
            fragment.presentFragment(new ChatActivity(args));
        });

        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(10), 0, dp(2), 0);
        BackupImageView avatar = new BackupImageView(context);
        avatar.setRoundRadius(dp(16));
        AvatarDrawable placeholder = new AvatarDrawable();
        placeholder.setInfo(account, rec.chat);
        avatar.setForUserOrChat(rec.chat, placeholder);
        header.addView(avatar, LayoutHelper.createLinear(32, 32));
        TextView name = new TextView(context);
        name.setText(rec.chat.title);
        name.setTextSize(15);
        name.setTypeface(AndroidUtilities.bold());
        name.setTextColor(textColor);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(name, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 8, 0, 0, 0));
        ImageView menu = new ImageView(context);
        menu.setImageResource(R.drawable.ic_ab_other);
        menu.setColorFilter(Theme.getColor(Theme.key_chat_inTimeText));
        menu.setScaleType(ImageView.ScaleType.CENTER);
        menu.setOnClickListener(v -> ItemOptions.makeOptions(fragment, v)
                .add(R.drawable.msg_cancel, org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.PotokNotInterested), () -> {
                    PotokRecommendations.hide(rec.chat.id);
                    onHidden.run();
                })
                .add(R.drawable.msg_report, org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.PotokReport), () -> ReportBottomSheet.openChat(account, context, -rec.chat.id))
                .show());
        header.addView(menu, LayoutHelper.createLinear(36, 40));
        card.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));

        TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(rec.message.photoThumbs, 800);
        if (size != null) {
            BackupImageView photo = new BackupImageView(context);
            photo.getImageReceiver().setAspectFit(false);
            TLRPC.PhotoSize small = FileLoader.getClosestPhotoSizeWithSize(rec.message.photoThumbs, 50);
            photo.setImage(ImageLocation.getForObject(size, rec.message.photoThumbsObject), "400_300",
                    ImageLocation.getForObject(small, rec.message.photoThumbsObject), "50_50_b", 0, rec.message);
            card.addView(photo, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 190));
        }

        TextView text = new TextView(context);
        text.setTextSize(14);
        text.setTextColor(textColor);
        final int lines = size != null ? 3 : 12;
        text.setMaxLines(lines);
        text.setEllipsize(TextUtils.TruncateAt.END);
        String body = rec.message.messageOwner.message == null ? "" : rec.message.messageOwner.message.replaceAll("\\n{2,}", "\n").trim();
        text.setText(Emoji.replaceEmoji(body, text.getPaint().getFontMetricsInt(), false));
        card.addView(text, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f, 0, 10, 8, 10, 4));

        TextView more = new TextView(context);
        more.setText(org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.PotokMore));
        more.setTextSize(14);
        more.setTextColor(blue);
        more.setGravity(Gravity.CENTER);
        more.setIncludeFontPadding(false);
        more.setPadding(dp(14), 0, dp(14), dp(2));
        GradientDrawable moreBg = new GradientDrawable();
        moreBg.setColor(ColorUtils.setAlphaComponent(textColor, 0x14));
        moreBg.setCornerRadius(dp(12));
        more.setBackground(moreBg);
        more.setVisibility(GONE);
        card.addView(more, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 24, 0, 10, 0, 10, 4));
        // кнопка нужна только там, где текст не поместился
        text.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            android.text.Layout layout = text.getLayout();
            if (layout == null || more.getVisibility() == VISIBLE) return;
            int count = layout.getLineCount();
            boolean cut = count > text.getMaxLines() || (count > 0 && layout.getEllipsisCount(Math.min(count, text.getMaxLines()) - 1) > 0);
            if (cut) v.post(() -> more.setVisibility(VISIBLE));
        });
        final boolean[] expanded = {false};
        more.setOnClickListener(v -> {
            expanded[0] = !expanded[0];
            more.setText(expanded[0] ? org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.PotokCollapse) : org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.PotokMore));
            int from = card.getHeight();
            int to = dp(CARD_HEIGHT);
            if (expanded[0]) {
                text.setEllipsize(null);
                text.setMaxLines(Integer.MAX_VALUE);
                android.text.StaticLayout full = new android.text.StaticLayout(text.getText(), text.getPaint(), text.getWidth(),
                        android.text.Layout.Alignment.ALIGN_NORMAL, 1f, 0f, true);
                to = Math.max(to, from + full.getHeight() + dp(6) - text.getHeight());
            }
            android.animation.ValueAnimator animator = android.animation.ValueAnimator.ofInt(from, to);
            animator.addUpdateListener(a -> {
                card.getLayoutParams().height = (int) a.getAnimatedValue();
                card.requestLayout();
            });
            animator.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(android.animation.Animator animation) {
                    if (!expanded[0]) {
                        text.setMaxLines(lines);
                        text.setEllipsize(TextUtils.TruncateAt.END);
                    }
                }
            });
            animator.setDuration(Math.min(650, 300 + Math.abs(to - from) / Math.max(1, dp(2))));
            animator.setInterpolator(org.telegram.ui.Components.CubicBezierInterpolator.EASE_BOTH);
            animator.start();
        });

        TextView join = new TextView(context);
        join.setGravity(Gravity.CENTER);
        join.setTextSize(15);
        join.setTypeface(AndroidUtilities.bold());
        join.setTextColor(blue);
        GradientDrawable joinBg = new GradientDrawable();
        joinBg.setColor(ColorUtils.setAlphaComponent(blue, 0x26));
        joinBg.setCornerRadius(dp(10));
        join.setBackground(joinBg);
        TLRPC.Chat current = MessagesController.getInstance(account).getChat(rec.chat.id);
        boolean joined = current != null && !current.left && !current.kicked;
        join.setText(joined ? org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.PotokSubscribed) : org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.PotokSubscribe));
        join.setOnClickListener(v -> {
            TLRPC.Chat chat = MessagesController.getInstance(account).getChat(rec.chat.id);
            if (chat != null && !chat.left && !chat.kicked) return;
            MessagesController.getInstance(account).addUserToChat(rec.chat.id,
                    UserConfig.getInstance(account).getCurrentUser(), 0, null, fragment,
                    () -> join.setText(org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.PotokSubscribed)));
        });
        card.addView(join, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, 0, 10, 0, 10, 10));
        return card;
    }
}
