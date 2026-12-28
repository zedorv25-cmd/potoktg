package org.telegram.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.ChatAttachAlert;

import java.io.File;
import java.io.FileOutputStream;
import java.util.HashMap;

/**
 * Фон из картинки: быстрый выбор из галереи и локальный фон отдельного чата.
 * Локальный фон (группы, каналы, «Избранное») хранится только на этом устройстве.
 */
public class PotokChatWallpaper {

    private static String cachedKey;
    private static Drawable cachedDrawable;

    private static File file(int account, long dialogId) {
        long me = UserConfig.getInstance(account).getClientUserId();
        return new File(ApplicationLoader.getFilesDirFixed(), "potok_wp_" + me + "_" + dialogId + ".jpg");
    }

    public static boolean has(int account, long dialogId) {
        return file(account, dialogId).exists();
    }

    public static Drawable load(int account, long dialogId) {
        File f = file(account, dialogId);
        if (!f.exists()) {
            return null;
        }
        String key = f.getAbsolutePath() + ":" + f.lastModified() + ":" + f.length();
        if (key.equals(cachedKey)) {
            return cachedDrawable;
        }
        Bitmap bitmap = BitmapFactory.decodeFile(f.getAbsolutePath());
        if (bitmap == null) {
            return null;
        }
        cachedKey = key;
        cachedDrawable = new BitmapDrawable(ApplicationLoader.applicationContext.getResources(), bitmap);
        return cachedDrawable;
    }

    public static void save(int account, long dialogId, Bitmap source, float dim) {
        if (source == null) {
            return;
        }
        try {
            Bitmap bitmap = source;
            if (dim > 0) {
                bitmap = source.copy(Bitmap.Config.ARGB_8888, true);
                new Canvas(bitmap).drawColor(Color.argb((int) (255 * Math.min(1f, dim)), 0, 0, 0));
            }
            FileOutputStream stream = new FileOutputStream(file(account, dialogId));
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream);
            stream.close();
            cachedKey = null;
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    public static void clear(int account, long dialogId) {
        file(account, dialogId).delete();
        cachedKey = null;
        cachedDrawable = null;
    }

    /** Сразу открывает выбор картинки (с переключением папок). */
    public static void openGallery(BaseFragment fragment, long dialogId, Runnable onApplied) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        ChatAttachAlert alert = new ChatAttachAlert(fragment.getParentActivity(), fragment, false, false, false, fragment.getResourceProvider());
        alert.drawNavigationBar = true;
        alert.setupPhotoPicker(LocaleController.getString(R.string.PotokChangeBackground));
        alert.setDelegate(new ChatAttachAlert.ChatAttachViewDelegate() {
            @Override
            public boolean selectItemOnClicking() {
                return true;
            }

            @Override
            public void didPressedButton(int button, boolean arg, boolean notify, int scheduleDate, int scheduleRepeatPeriod, long effectId, boolean invertMedia, boolean forceDocument, long payStars) {
                HashMap<Object, Object> photos = alert.getPhotoLayout().getSelectedPhotos();
                if (photos.isEmpty()) {
                    return;
                }
                MediaController.PhotoEntry entry = (MediaController.PhotoEntry) photos.values().iterator().next();
                String path = entry.imagePath != null ? entry.imagePath : entry.path;
                if (path != null) {
                    openPreview(fragment, dialogId, path, () -> {
                        alert.dismissInternal();
                        if (onApplied != null) {
                            onApplied.run();
                        }
                    });
                    alert.dismiss();
                }
            }
        });
        alert.setMaxSelectedPhotos(1, false);
        alert.init();
        alert.getPhotoLayout().loadGalleryPhotos();
        alert.show();
    }

    /** Предпросмотр с кнопками «Для этого чата» и «Для всех чатов». */
    public static void openPreview(BaseFragment fragment, long dialogId, String path, Runnable onApplied) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        try {
            Point screen = AndroidUtilities.getRealScreenSize();
            Bitmap bitmap = ImageLoader.loadBitmap(path, null, screen.x, screen.y, true);
            if (bitmap == null) {
                toastNotLoaded(fragment.getParentActivity());
                return;
            }
            File copy = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), Utilities.random.nextInt() + ".jpg");
            FileOutputStream stream = new FileOutputStream(copy);
            bitmap.compress(Bitmap.CompressFormat.JPEG, 87, stream);
            stream.close();

            ThemePreviewActivity preview = new ThemePreviewActivity(new WallpapersListActivity.FileWallpaper("", copy, copy), bitmap) {
                @Override
                public boolean insideBottomSheet() {
                    return true;
                }
            };
            preview.potokMode = true;
            preview.setResourceProvider(fragment.getResourceProvider());
            preview.setInitialModes(false, false, .20f);
            preview.setDialogId(dialogId);
            preview.setDelegate(wallPaper -> {
                if (onApplied != null) {
                    onApplied.run();
                }
            });
            BaseFragment.BottomSheetParams params = new BaseFragment.BottomSheetParams();
            params.transitionFromLeft = true;
            params.allowNestedScroll = false;
            params.occupyNavigationBar = true;
            fragment.showAsSheet(preview, params);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    public static void toastNotLoaded(Context context) {
        Toast.makeText(context, LocaleController.getString(R.string.PotokPhotoNotLoaded), Toast.LENGTH_SHORT).show();
    }
}
