package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

/**
 * Режим инкогнито: вас не видно в сети, а собеседник не видит, что вы прочитали его сообщение
 * (отметка о прочтении не отправляется). Каналы и счётчики каналов работают как обычно.
 */
public final class PotokIncognito {

    private PotokIncognito() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("potok_incognito", Context.MODE_PRIVATE);
    }

    public static boolean isOn() {
        return prefs().getBoolean("on", false);
    }

    public static void setOn(boolean value) {
        prefs().edit().putBoolean("on", value).apply();
    }

    /** Переключает режим сразу. При самом первом включении один раз показывает короткую табличку. */
    public static void toggle(BaseFragment fragment, Runnable onChanged) {
        if (isOn()) {
            setOn(false);
            if (onChanged != null) onChanged.run();
            return;
        }
        setOn(true);
        if (onChanged != null) onChanged.run();
        if (!prefs().getBoolean("introShown", false) && fragment != null && fragment.getParentActivity() != null) {
            prefs().edit().putBoolean("introShown", true).apply();
            AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity());
            builder.setTitle(LocaleController.getString(R.string.PotokIncognitoTitle));
            builder.setMessage(LocaleController.getString(R.string.PotokIncognitoIntro));
            builder.setPositiveButton(LocaleController.getString(R.string.PotokIncognitoGotIt), null);
            fragment.showDialog(builder.create());
        }
    }

    /** Значок «шляпа и очки»: серый, а в режиме инкогнито — с фиолетово-розовым градиентом. */
    public static class IconDrawable extends Drawable {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path crown = new Path();
        private final RectF rect = new RectF();

        public IconDrawable() {
            stroke.setStyle(Paint.Style.STROKE);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float k = b.width() / 24f;
            if (isOn()) {
                Shader shader = new LinearGradient(b.left, b.top, b.right, b.bottom, 0xff8e5cff, 0xffff4fa3, Shader.TileMode.CLAMP);
                fill.setShader(shader);
                stroke.setShader(shader);
            } else {
                int color = Theme.getColor(Theme.key_actionBarDefaultIcon);
                fill.setShader(null);
                stroke.setShader(null);
                fill.setColor(color);
                stroke.setColor(color);
            }
            stroke.setStrokeWidth(1.7f * k);
            // тулья шляпы
            crown.reset();
            crown.moveTo(b.left + 7f * k, b.top + 11.2f * k);
            crown.lineTo(b.left + 7f * k, b.top + 8f * k);
            rect.set(b.left + 7f * k, b.top + 5f * k, b.left + 13f * k, b.top + 11f * k);
            crown.arcTo(rect, 180, 90, false);
            crown.lineTo(b.left + 14f * k, b.top + 5f * k);
            rect.set(b.left + 11f * k, b.top + 5f * k, b.left + 17f * k, b.top + 11f * k);
            crown.arcTo(rect, 270, 90, false);
            crown.lineTo(b.left + 17f * k, b.top + 11.2f * k);
            crown.close();
            canvas.drawPath(crown, fill);
            // поля
            rect.set(b.left + 3f * k, b.top + 10.8f * k, b.left + 21f * k, b.top + 12.6f * k);
            canvas.drawRoundRect(rect, 0.9f * k, 0.9f * k, fill);
            // очки
            canvas.drawCircle(b.left + 8.2f * k, b.top + 16.2f * k, 3f * k, stroke);
            canvas.drawCircle(b.left + 15.8f * k, b.top + 16.2f * k, 3f * k, stroke);
            rect.set(b.left + 11f * k, b.top + 15.2f * k, b.left + 13f * k, b.top + 16.2f * k);
            canvas.drawRect(rect, fill);
        }

        @Override
        public int getIntrinsicWidth() {
            return dp(24);
        }

        @Override
        public int getIntrinsicHeight() {
            return dp(24);
        }

        @Override
        public void setAlpha(int alpha) {
            fill.setAlpha(alpha);
            stroke.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            fill.setColorFilter(colorFilter);
            stroke.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
