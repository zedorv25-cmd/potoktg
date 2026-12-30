package org.telegram.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.PorterDuff;
import android.view.Gravity;
import android.widget.GridLayout;
import android.widget.ImageView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

/** Значки папок в верхней полосе. Выбор хранится только на этом устройстве. */
public class PotokFolderIcons {

    private static final int[] ICONS = {
            R.drawable.potok_folder_1, R.drawable.potok_folder_2, R.drawable.potok_folder_3, R.drawable.potok_folder_4,
            R.drawable.potok_folder_5, R.drawable.potok_folder_6, R.drawable.potok_folder_7, R.drawable.potok_folder_8
    };

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("potok_folder_icons", Context.MODE_PRIVATE);
    }

    private static String key(int account, int filterId) {
        return UserConfig.getInstance(account).getClientUserId() + "_" + filterId;
    }

    public static int getIcon(int account, int filterId) {
        int index = prefs().getInt(key(account, filterId), 0);
        return ICONS[index >= 0 && index < ICONS.length ? index : 0];
    }

    public static void showPicker(BaseFragment fragment, int filterId) {
        Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        int account = fragment.getCurrentAccount();
        GridLayout grid = new GridLayout(context);
        grid.setColumnCount(4);
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle(LocaleController.getString(R.string.PotokFolderIcon));
        builder.setView(grid);
        AlertDialog dialog = builder.create();
        for (int i = 0; i < ICONS.length; i++) {
            final int index = i;
            ImageView image = new ImageView(context);
            image.setScaleType(ImageView.ScaleType.CENTER);
            image.setImageResource(ICONS[i]);
            image.setColorFilter(Theme.getColor(Theme.key_dialogTextBlack), PorterDuff.Mode.SRC_IN);
            image.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector)));
            image.setOnClickListener(v -> {
                prefs().edit().putInt(key(account, filterId), index).apply();
                ActionBarMenuItem item = fragment.getActionBar().createMenu().getItem(9801);
                if (item != null) {
                    item.setIcon(ICONS[index]);
                }
                NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogFiltersUpdated);
                dialog.dismiss();
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = AndroidUtilities.dp(64);
            lp.height = AndroidUtilities.dp(64);
            lp.setGravity(Gravity.CENTER);
            grid.addView(image, lp);
        }
        grid.setPadding(AndroidUtilities.dp(12), 0, AndroidUtilities.dp(12), 0);
        fragment.showDialog(dialog);
    }
}
