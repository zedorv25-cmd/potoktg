package org.telegram.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;

/**
 * «Конверт»: пост канала картинкой-карточкой, под ней ссылка на оригинал и
 * кликабельное слово typefeed (страница приложения в Google Play).
 * Получателю наше приложение не нужно: это обычное фото с подписью.
 */
public class PotokShareCard {

    private static final String STORE_URL = "https://play.google.com/store/apps/details?id=app.potok.messenger";
    private static final int WIDTH = 1080;
    private static final int PAD = 48;

    public static void show(BaseFragment fragment, TLRPC.Chat channel, ArrayList<MessageObject> messages, CharSequence text, String postUrl) {
        if (fragment == null || fragment.getParentActivity() == null || channel == null || messages == null || messages.isEmpty()) {
            return;
        }
        Context context = fragment.getParentActivity();
        try {
            Bitmap media = loadMedia(messages);
            if (media == null && TextUtils.isEmpty(text)) {
                Toast.makeText(context, LocaleController.getString(R.string.PotokPhotoNotLoaded), Toast.LENGTH_SHORT).show();
                return;
            }
            Bitmap card = draw(channel, messages.get(0), media, text);
            File file = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "potok_card_" + Utilities.random.nextInt() + ".jpg");
            FileOutputStream stream = new FileOutputStream(file);
            card.compress(Bitmap.CompressFormat.JPEG, 92, stream);
            stream.close();

            String word = "typefeed";
            String caption = String.format(LocaleController.getString(R.string.PotokShareSource), postUrl)
                    + "\n" + LocaleController.getString(R.string.PotokShareSentFrom);

            LinearLayout box = new LinearLayout(context);
            box.setOrientation(LinearLayout.VERTICAL);
            ImageView image = new ImageView(context);
            image.setAdjustViewBounds(true);
            image.setImageBitmap(card);
            box.addView(image, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 20, 0, 20, 8));
            TextView captionView = new TextView(context);
            captionView.setTextSize(14);
            captionView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
            captionView.setText(caption);
            box.addView(captionView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 20, 0, 20, 0));
            ScrollView scroll = new ScrollView(context);
            scroll.addView(box);

            AlertDialog.Builder builder = new AlertDialog.Builder(context);
            builder.setTitle(LocaleController.getString(R.string.PotokShareCard));
            builder.setView(scroll);
            builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
            builder.setPositiveButton(LocaleController.getString(R.string.PotokShareSend),
                    (d, w) -> pickChat(fragment, file, caption, word));
            fragment.showDialog(builder.create());
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private static void pickChat(BaseFragment fragment, File file, String caption, String word) {
        Bundle args = new Bundle();
        args.putBoolean("onlySelect", true);
        args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_FORWARD);
        args.putInt("messagesCount", 1);
        DialogsActivity picker = new DialogsActivity(args);
        picker.setDelegate((fragment1, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
            if (dids == null || dids.isEmpty()) {
                return false;
            }
            for (int i = 0; i < dids.size(); i++) {
                ArrayList<TLRPC.MessageEntity> entities = new ArrayList<>();
                int start = caption.lastIndexOf(word);
                if (start >= 0) {
                    TLRPC.TL_messageEntityTextUrl link = new TLRPC.TL_messageEntityTextUrl();
                    link.offset = start;
                    link.length = word.length();
                    link.url = STORE_URL;
                    entities.add(link);
                }
                SendMessagesHelper.prepareSendingPhoto(fragment1.getAccountInstance(), file.getAbsolutePath(), null, null,
                        dids.get(i).dialogId, null, null, null, null, entities, null, null, 0, null, null,
                        notify, scheduleDate, 0, false, caption, null, 0, 0, 0);
            }
            fragment1.finishFragment();
            return true;
        });
        fragment.presentFragment(picker);
    }

    // Фото поста, а для видео и кружка — кадр из обложки.
    private static Bitmap loadMedia(ArrayList<MessageObject> messages) {
        for (MessageObject mo : messages) {
            if (mo.photoThumbs == null || mo.photoThumbs.isEmpty()) {
                continue;
            }
            TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(mo.photoThumbs, 1280);
            File file = mo.isPhoto()
                    ? FileLoader.getInstance(mo.currentAccount).getPathToMessage(mo.messageOwner)
                    : FileLoader.getInstance(mo.currentAccount).getPathToAttach(size, true);
            if (file != null && file.exists()) {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(file.getAbsolutePath(), options);
                options.inSampleSize = Math.max(1, options.outWidth / WIDTH);
                options.inJustDecodeBounds = false;
                Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
                if (bitmap != null) {
                    return bitmap;
                }
            }
            if (mo.strippedThumb != null && mo.strippedThumb.getBitmap() != null) {
                return mo.strippedThumb.getBitmap();
            }
        }
        return null;
    }

    private static TextPaint textPaint(int size, int color, boolean bold) {
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(size);
        paint.setColor(color);
        if (bold) {
            paint.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return paint;
    }

    private static Bitmap draw(TLRPC.Chat channel, MessageObject message, Bitmap media, CharSequence text) {
        int textWidth = WIDTH - PAD * 2;
        StaticLayout body = null;
        if (!TextUtils.isEmpty(text)) {
            String plain = text.toString().trim();
            TextPaint paint = textPaint(42, 0xff1a1d21, false);
            int maxLines = media == null ? 24 : 10;
            body = new StaticLayout(plain, paint, textWidth, Layout.Alignment.ALIGN_NORMAL, 1.15f, 0, false);
            if (body.getLineCount() > maxLines) {
                String cut = plain.substring(0, Math.max(0, body.getLineEnd(maxLines - 1) - 2)).trim() + "…";
                body = new StaticLayout(cut, paint, textWidth, Layout.Alignment.ALIGN_NORMAL, 1.15f, 0, false);
            }
        }
        int header = 176;
        int mediaHeight = 0;
        if (media != null) {
            mediaHeight = Math.min(1350, Math.round(WIDTH * (media.getHeight() / (float) media.getWidth())));
        }
        int bodyHeight = body == null ? 0 : body.getHeight() + PAD * 2;
        int footer = 120;
        Bitmap card = Bitmap.createBitmap(WIDTH, header + mediaHeight + bodyHeight + footer, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(card);
        canvas.drawColor(0xffffffff);

        // Шапка: буква канала, название и дата.
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(0xff35424a);
        canvas.drawCircle(PAD + 44, 88, 44, fill);
        String title = channel.title == null ? "" : channel.title;
        TextPaint letter = textPaint(44, 0xffffffff, true);
        letter.setTextAlign(Paint.Align.CENTER);
        if (title.length() > 0) {
            canvas.drawText(title.substring(0, title.offsetByCodePoints(0, 1)).toUpperCase(), PAD + 44, 104, letter);
        }
        TextPaint titlePaint = textPaint(42, 0xff1a1d21, true);
        CharSequence shortTitle = TextUtils.ellipsize(title, titlePaint, WIDTH - PAD * 2 - 116, TextUtils.TruncateAt.END);
        canvas.drawText(shortTitle, 0, shortTitle.length(), PAD + 116, 80, titlePaint);
        canvas.drawText(LocaleController.formatDateAudio(message.messageOwner.date, true), PAD + 116, 128, textPaint(32, 0xff777777, false));

        int y = header;
        if (media != null) {
            float scale = Math.max(WIDTH / (float) media.getWidth(), mediaHeight / (float) media.getHeight());
            int srcW = Math.round(WIDTH / scale);
            int srcH = Math.round(mediaHeight / scale);
            int left = (media.getWidth() - srcW) / 2;
            int top = (media.getHeight() - srcH) / 2;
            canvas.drawBitmap(media, new Rect(left, top, left + srcW, top + srcH), new RectF(0, y, WIDTH, y + mediaHeight), new Paint(Paint.FILTER_BITMAP_FLAG));
            y += mediaHeight;
        }
        if (body != null) {
            canvas.save();
            canvas.translate(PAD, y + PAD);
            body.draw(canvas);
            canvas.restore();
            y += bodyHeight;
        }

        fill.setColor(0xffff8a3d);
        canvas.drawRect(0, y, WIDTH, y + 5, fill);
        canvas.drawText(LocaleController.getString(R.string.PotokShareSlogan), PAD, y + 74, textPaint(32, 0xff777777, false));
        TextPaint brand = textPaint(40, 0xffe8732a, true);
        brand.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("typefeed", WIDTH - PAD, y + 76, brand);
        return card;
    }
}
