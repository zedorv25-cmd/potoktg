package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

/** Переключатель «Сохранённые | Из ленты» над сообщениями «Избранного». */
public class PotokSavedToggle extends FrameLayout {

    public interface Listener {
        void onSelect(int index);
    }

    private static final int HALF = 102; // dp
    private final View highlight;
    private final TextView[] labels = new TextView[2];
    private int selected;

    public PotokSavedToggle(Context context, int selected, Listener listener) {
        super(context);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xf01b2a3c);
        bg.setCornerRadius(dp(17));
        setBackground(bg);

        highlight = new View(context);
        GradientDrawable hl = new GradientDrawable();
        hl.setColor(0xff2b5278);
        hl.setCornerRadius(dp(15));
        highlight.setBackground(hl);
        addView(highlight, LayoutHelper.createFrame(HALF - 4, 30, Gravity.LEFT | Gravity.CENTER_VERTICAL, 2, 0, 0, 0));

        String[] names = {
                LocaleController.getString(R.string.PotokSavedTabSaved),
                LocaleController.getString(R.string.PotokSavedTabFeed)
        };
        for (int i = 0; i < 2; i++) {
            final int index = i;
            TextView label = new TextView(context);
            label.setText(names[i]);
            label.setTextSize(14);
            label.setTypeface(AndroidUtilities.bold());
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            label.setOnClickListener(v -> {
                if (index == this.selected) return;
                setSelected(index, true);
                if (listener != null) listener.onSelect(index);
            });
            addView(label, LayoutHelper.createFrame(HALF, LayoutHelper.MATCH_PARENT, Gravity.LEFT, i * HALF, 0, 0, 0));
            labels[i] = label;
        }
        this.selected = selected;
        apply(false);
    }

    public void setSelected(int index, boolean animated) {
        selected = index;
        apply(animated);
    }

    private void apply(boolean animated) {
        for (int i = 0; i < 2; i++) {
            labels[i].setTextColor(i == selected ? 0xffffffff : 0xff8fa3b8);
        }
        float x = selected * dp(HALF);
        if (animated) {
            highlight.animate().translationX(x).setDuration(200).start();
        } else {
            highlight.setTranslationX(x);
        }
    }
}
