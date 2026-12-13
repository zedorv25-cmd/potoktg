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
        label.setText("РЕКОМЕНДОВАННЫЕ");
        label.setTextSize(22);
        label.setTypeface(AndroidUtilities.getTypeface("fonts/Dimkin-Bold.ttf"));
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
        cards = new LinearLayout(context);
        scroll.addView(cards);
        addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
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
            LayoutParams lp = new LayoutParams(width, dp(320));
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
                .add(R.drawable.msg_cancel, "Не интересно", () -> {
                    PotokRecommendations.hide(rec.chat.id);
                    onHidden.run();
                })
                .add(R.drawable.msg_report, "Пожаловаться", () -> ReportBottomSheet.openChat(account, context, -rec.chat.id))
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
            card.addView(photo, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 170));
        }

        TextView text = new TextView(context);
        text.setTextSize(14);
        text.setTextColor(textColor);
        text.setMaxLines(size != null ? 3 : 11);
        text.setEllipsize(TextUtils.TruncateAt.END);
        String body = rec.message.messageOwner.message == null ? "" : rec.message.messageOwner.message.replaceAll("\\n{2,}", "\n").trim();
        text.setText(Emoji.replaceEmoji(body, text.getPaint().getFontMetricsInt(), false));
        card.addView(text, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f, 0, 10, 8, 10, 4));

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
        join.setText(joined ? "Вы подписаны" : "Подписаться");
        join.setOnClickListener(v -> {
            TLRPC.Chat chat = MessagesController.getInstance(account).getChat(rec.chat.id);
            if (chat != null && !chat.left && !chat.kicked) return;
            MessagesController.getInstance(account).addUserToChat(rec.chat.id,
                    UserConfig.getInstance(account).getCurrentUser(), 0, null, fragment,
                    () -> join.setText("Вы подписаны"));
        });
        card.addView(join, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, 0, 10, 0, 10, 10));
        return card;
    }
}
