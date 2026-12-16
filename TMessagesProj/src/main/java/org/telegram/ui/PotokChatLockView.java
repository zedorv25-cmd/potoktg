package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.view.Gravity;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;
import android.widget.FrameLayout;

import java.util.Locale;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RLottieImageView;

/**
 * Полноэкранный оверлей ввода ОБЩЕГО PIN-кода для защищённого чата (см.
 * PotokChatLock). Намеренно НЕ является подклассом/обёрткой над
 * PasscodeView.java (системный экран блокировки всего приложения) — тот файл
 * тяжело завязан на глобальный лок-цикл (LaunchActivity, delegate, анимация
 * иконки при разлочке и т.п.), трогать/переиспользовать его напрямую для
 * задачи "пароль на один чат" рискованно (см. регрессию таббара в этом же
 * проекте — хрупкие места трогать только аддитивно). Здесь вместо этого —
 * независимая, простая копия визуального стиля: тёмный фон, анимация замка,
 * сетка цифр (PotokPinPadView) вместо клавиатуры.
 *
 * Использование: добавляется как child view поверх contentView в
 * ChatActivity (см. createView), изначально GONE. Показывается в onResume,
 * если чат в списке защищённых (PotokChatLock.isLocked). Скрывается только
 * при верном PIN.
 */
public class PotokChatLockView extends FrameLayout {

    public interface Delegate {
        void onUnlocked();
    }

    private final RLottieImageView imageView;
    private final PotokPinPadView pinPadView;
    private Delegate delegate;
    private long dialogId;
    private View lockoutBlocker;
    private final Runnable lockoutTick = new Runnable() {
        @Override
        public void run() {
            updateLockout();
        }
    };

    public PotokChatLockView(Context context) {
        super(context);

        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xff10202f, 0xff0a1119});
        setBackground(background);
        setClickable(true);
        setFocusableInTouchMode(true);

        imageView = new RLottieImageView(context);
        imageView.setAnimation(R.raw.passcode_lock, 58, 58);
        imageView.setAutoRepeat(false);
        addView(imageView, LayoutHelper.createFrame(58, 58, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 90, 0, 0));

        pinPadView = new PotokPinPadView(context);
        pinPadView.setTitle(LocaleController.getString(R.string.PotokChatLockedTitle));
        if (PotokChatLock.isBiometricAvailable(context)) {
            pinPadView.setFingerprint(() -> showBiometricPrompt(), () -> {
                boolean auto = !PotokChatLock.isBiometricAuto();
                PotokChatLock.setBiometricAuto(auto);
                android.widget.Toast.makeText(getContext(), LocaleController.getString(auto ? R.string.PotokBiometricAutoOn : R.string.PotokBiometricAutoOff), android.widget.Toast.LENGTH_SHORT).show();
            });
        }
        pinPadView.setListener(pin -> {
            if (PotokChatLock.checkPassword(dialogId, pin)) {
                unlock();
            } else {
                PotokChatLock.registerFailure(dialogId);
                pinPadView.reset(true);
                updateLockout();
            }
        });
        addView(pinPadView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 175, 0, 0));

        // Невидимая накладка поверх сетки цифр: гасит нажатия, пока идёт пауза после неверных вводов.
        lockoutBlocker = new View(context);
        lockoutBlocker.setClickable(true);
        lockoutBlocker.setVisibility(GONE);
        addView(lockoutBlocker, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.TOP, 0, 175, 0, 0));

        // «Забыли пароль?» - добавлено после накладки, чтобы нажималось и во время паузы.
        TextView forgotView = new TextView(context);
        forgotView.setText(LocaleController.getString(R.string.PotokForgotPassword));
        forgotView.setTextColor(0xff5aa9f0);
        forgotView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        forgotView.setPadding(dp(16), dp(12), dp(16), dp(12));
        forgotView.setOnClickListener(v -> showForgotPasswordDialog());
        addView(forgotView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM, 0, 0, 0, 36));

        setVisibility(GONE);
    }

    private void unlock() {
        PotokChatLock.resetFailures(dialogId);
        pinPadView.reset(false);
        hide();
        if (delegate != null) {
            delegate.onUnlocked();
        }
    }

    private androidx.biometric.BiometricPrompt biometricPrompt;
    private boolean biometricShowing;
    private long lastBiometricStart;

    private void cancelBiometric() {
        if (biometricPrompt != null && biometricShowing) {
            try {
                biometricPrompt.cancelAuthentication();
            } catch (Throwable ignore) {
            }
        }
        biometricShowing = false;
    }

    /** Системное окно биометрии. Во время паузы после неверных PIN-кодов биометрию не даём. */
    private void showBiometricPrompt() {
        if (biometricShowing || getVisibility() != VISIBLE || PotokChatLock.getLockoutRemainingMs(dialogId) > 0) {
            return;
        }
        android.app.Activity activity = org.telegram.messenger.AndroidUtilities.findActivity(getContext());
        if (!(activity instanceof androidx.fragment.app.FragmentActivity) || !PotokChatLock.isBiometricAvailable(getContext())) {
            return;
        }
        biometricShowing = true;
        lastBiometricStart = System.currentTimeMillis();
        java.util.concurrent.Executor executor = androidx.core.content.ContextCompat.getMainExecutor(getContext());
        biometricPrompt = new androidx.biometric.BiometricPrompt((androidx.fragment.app.FragmentActivity) activity, executor, new androidx.biometric.BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(androidx.biometric.BiometricPrompt.AuthenticationResult result) {
                biometricShowing = false;
                if (getVisibility() == VISIBLE && PotokChatLock.getLockoutRemainingMs(dialogId) <= 0) {
                    unlock();
                }
            }

            @Override
            public void onAuthenticationError(int errorCode, CharSequence errString) {
                biometricShowing = false;
            }
        });
        androidx.biometric.BiometricPrompt.PromptInfo info = new androidx.biometric.BiometricPrompt.PromptInfo.Builder()
                .setTitle(LocaleController.getString(R.string.PotokBiometricTitle))
                .setSubtitle(LocaleController.getString(R.string.PotokBiometricSubtitle))
                .setNegativeButtonText(LocaleController.getString(R.string.PotokBiometricUsePassword))
                .setAllowedAuthenticators(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .build();
        try {
            biometricPrompt.authenticate(info);
        } catch (Throwable e) {
            biometricShowing = false;
        }
    }

    public void setDelegate(Delegate delegate) {
        this.delegate = delegate;
    }

    /**
     * Чат, который защищает этот оверлей (нужен, чтобы проверять общий или
     * отдельный пароль именно этого чата).
     */
    public void setDialogId(long dialogId) {
        this.dialogId = dialogId;
    }

    /**
     * Показать оверлей поверх чата. Вызывается из ChatActivity.onResume, если
     * dialogId защищён и ещё не разблокирован в рамках этого открытия.
     */
    public void show() {
        setVisibility(VISIBLE);
        setTranslationX(0);
        setAlpha(1f);
        pinPadView.reset(false);
        bringToFront();
        updateLockout();
        // сам открывает окно биометрии; пауза в 3 с защищает от зацикливания, если экран пересоздаётся
        if (PotokChatLock.isBiometricAuto() && PotokChatLock.isBiometricAvailable(getContext())
                && System.currentTimeMillis() - lastBiometricStart > 3000) {
            postDelayed(this::showBiometricPrompt, 350);
        }
    }

    public void hide() {
        cancelBiometric();
        removeCallbacks(lockoutTick);
        setVisibility(GONE);
    }

    /**
     * Если для чата идёт пауза после неверных вводов - показывает таймер и блокирует
     * ввод, иначе возвращает обычный заголовок.
     */
    private void updateLockout() {
        removeCallbacks(lockoutTick);
        long remaining = PotokChatLock.getLockoutRemainingMs(dialogId);
        if (remaining > 0) {
            cancelBiometric();
            lockoutBlocker.setVisibility(VISIBLE);
            pinPadView.setAlpha(0.4f);
            long seconds = (remaining + 999) / 1000;
            String time = String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60);
            pinPadView.setTitle(LocaleController.formatString(R.string.PotokChatLockTooManyAttempts, time));
            postDelayed(lockoutTick, 1000);
        } else {
            lockoutBlocker.setVisibility(GONE);
            pinPadView.setAlpha(1f);
            pinPadView.setTitle(LocaleController.getString(R.string.PotokChatLockedTitle));
        }
    }

    /**
     * Сброс забытого пароля: выход из аккаунта и новый вход по номеру телефона.
     * Защита чатов ЭТОГО аккаунта снимается, другие аккаунты не затрагиваются.
     */
    private void showForgotPasswordDialog() {
        final int account = UserConfig.selectedAccount;
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext());
        builder.setTitle(LocaleController.getString(R.string.PotokForgotPassword));
        builder.setMessage(LocaleController.getString(R.string.PotokForgotPasswordMessage));
        builder.setPositiveButton(LocaleController.getString(R.string.PotokForgotPasswordLogout), (dialog, which) -> {
            PotokChatLock.resetAccount(account);
            MessagesController.getInstance(account).performLogout(1);
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.create().show();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(lockoutTick);
        super.onDetachedFromWindow();
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (getVisibility() == VISIBLE && event.getKeyCode() == android.view.KeyEvent.KEYCODE_BACK) {
            // Назад с экрана блокировки не должен открывать содержимое чата -
            // обрабатываем сами, не даём событию уйти дальше в ChatActivity.
            return true;
        }
        return super.dispatchKeyEvent(event);
    }
}
