package org.telegram.ui;

import android.app.Activity;

import com.google.android.play.core.appupdate.AppUpdateManager;
import com.google.android.play.core.appupdate.AppUpdateManagerFactory;
import com.google.android.play.core.appupdate.AppUpdateOptions;
import com.google.android.play.core.install.InstallStateUpdatedListener;
import com.google.android.play.core.install.model.AppUpdateType;
import com.google.android.play.core.install.model.InstallStatus;
import com.google.android.play.core.install.model.UpdateAvailability;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;

/** Гибкое обновление из Google Play: карточку рисует сам Play. Вне Play ничего не происходит. */
public class PotokAppUpdate {

    private static final int REQUEST_CODE = 7391;
    private static AppUpdateManager manager;
    private static InstallStateUpdatedListener listener;
    private static boolean offered;
    private static AlertDialog restartDialog;

    public static void onResume(Activity activity) {
        try {
            if (manager == null) {
                manager = AppUpdateManagerFactory.create(activity.getApplicationContext());
            }
            manager.getAppUpdateInfo().addOnSuccessListener(info -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (info.installStatus() == InstallStatus.DOWNLOADED) {
                    askRestart(activity);
                } else if (!offered && info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE
                        && info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)) {
                    // предлагаем один раз за запуск, чтобы не надоедать после отказа
                    offered = true;
                    if (listener != null) manager.unregisterListener(listener);
                    listener = state -> {
                        if (state.installStatus() == InstallStatus.DOWNLOADED) askRestart(activity);
                    };
                    manager.registerListener(listener);
                    try {
                        manager.startUpdateFlowForResult(info, activity,
                                AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build(), REQUEST_CODE);
                    } catch (Exception e) {
                        FileLog.e(e);
                    }
                }
            });
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void askRestart(Activity activity) {
        if (activity.isFinishing() || activity.isDestroyed() || restartDialog != null) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setTitle(LocaleController.getString(R.string.PotokUpdateReady));
        builder.setMessage(LocaleController.getString(R.string.PotokUpdateReadyText));
        builder.setPositiveButton(LocaleController.getString(R.string.PotokUpdateRestart), (d, w) -> manager.completeUpdate());
        builder.setNegativeButton(LocaleController.getString(R.string.PotokUpdateLater), null);
        restartDialog = builder.create();
        restartDialog.setOnDismissListener(d -> restartDialog = null);
        restartDialog.show();
    }
}
