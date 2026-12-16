package org.telegram.ui;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;

import java.util.HashSet;
import java.util.Set;

/**
 * Пароль на отдельные чаты (не путать с системным passcode всего приложения,
 * см. SharedConfig.passcodeHash/passcodeSalt — это полностью независимый
 * механизм, ничего общего с ним по хранению не имеет).
 *
 * Защита привязана к АККАУНТУ: ключ каждого защищённого чата - "аккаунт:dialogId".
 * Пароль чата на выбор: общий (один на все защищённые чаты) или отдельный для
 * конкретного чата. Хеш и соль хранятся локально на устройстве в отдельном
 * SharedPreferences-файле.
 *
 * Хеширование — та же схема, что и у системного passcode (соль 16 байт +
 * SHA-256 от соль+пароль+соль), см. SharedConfig.checkPasscode для образца.
 * Поля СВОИ, отдельные от passcodeHash/passcodeSalt.
 */
public class PotokChatLock {

    private static final String PREFS_NAME = "potok_chat_lock";
    private static final String KEY_HASH = "lockHash";
    private static final String KEY_SALT = "lockSalt";
    // Старый список (только dialogId, без аккаунта) - переносится один раз.
    private static final String KEY_LEGACY_IDS = "lockedDialogIds";
    // Новый список: элементы вида "аккаунт:dialogId".
    private static final String KEY_LOCKED_IDS = "lockedDialogIds_v2";
    private static final String KEY_MIGRATED = "accountScopeMigrated";

    private static final String KEY_OWN_HASH_PREFIX = "ownHash_";
    private static final String KEY_OWN_SALT_PREFIX = "ownSalt_";

    // Защита от подбора PIN: после FREE_ATTEMPTS неверных вводов подряд ввод
    // блокируется на растущее время. Счётчик хранится между запусками.
    private static final String KEY_FAIL_PREFIX = "failCount_";
    private static final String KEY_UNTIL_PREFIX = "lockoutUntil_";
    private static final int FREE_ATTEMPTS = 5;
    private static final long[] LOCKOUT_MS = {30000L, 60000L, 300000L, 900000L, 1800000L, 3600000L};

    private static SharedPreferences getPrefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    // Биометрия: «авто» = окно отпечатка открывается само при входе в защищённый чат
    public static boolean isBiometricAuto() {
        return getPrefs().getBoolean("biometricAuto", false);
    }

    public static void setBiometricAuto(boolean value) {
        getPrefs().edit().putBoolean("biometricAuto", value).apply();
    }

    public static boolean isBiometricAsked() {
        return getPrefs().getBoolean("biometricAsked", false);
    }

    public static void setBiometricAsked() {
        getPrefs().edit().putBoolean("biometricAsked", true).apply();
    }

    /** Есть ли на телефоне «сильная» биометрия (отпечаток, 3D-лицо) с зарегистрированными данными. */
    public static boolean isBiometricAvailable(Context context) {
        if (android.os.Build.VERSION.SDK_INT < 23) {
            return false;
        }
        try {
            androidx.biometric.BiometricManager manager = androidx.biometric.BiometricManager.from(context);
            return manager.canAuthenticate(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    == androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS;
        } catch (Throwable ignore) {
            return false;
        }
    }

    private static String key(int account, long dialogId) {
        return account + ":" + dialogId;
    }

    /**
     * Один раз переносит старый список защищённых чатов (без аккаунта) в новый.
     * Старые чаты остаются защищёнными во ВСЕХ существующих аккаунтах, чтобы
     * защита ни у кого не пропала. Отдельные пароли переносятся так же.
     */
    private static void migrateIfNeeded(SharedPreferences prefs) {
        if (prefs.getBoolean(KEY_MIGRATED, false)) {
            return;
        }
        Set<String> legacy = prefs.getStringSet(KEY_LEGACY_IDS, null);
        Set<String> scoped = new HashSet<>(prefs.getStringSet(KEY_LOCKED_IDS, new HashSet<>()));
        SharedPreferences.Editor editor = prefs.edit();
        if (legacy != null) {
            boolean anyAccount = false;
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                if (UserConfig.isValidAccount(a)) {
                    anyAccount = true;
                    copyLegacyToAccount(prefs, editor, legacy, scoped, a);
                }
            }
            if (!anyAccount) {
                copyLegacyToAccount(prefs, editor, legacy, scoped, UserConfig.selectedAccount);
            }
            for (String id : legacy) {
                editor.remove(KEY_OWN_HASH_PREFIX + id)
                        .remove(KEY_OWN_SALT_PREFIX + id)
                        .remove(KEY_FAIL_PREFIX + id)
                        .remove(KEY_UNTIL_PREFIX + id);
            }
            editor.remove(KEY_LEGACY_IDS);
        }
        editor.putStringSet(KEY_LOCKED_IDS, scoped).putBoolean(KEY_MIGRATED, true).apply();
    }

    private static void copyLegacyToAccount(SharedPreferences prefs, SharedPreferences.Editor editor, Set<String> legacy, Set<String> scoped, int account) {
        for (String id : legacy) {
            String scopedKey = account + ":" + id;
            scoped.add(scopedKey);
            String ownHash = prefs.getString(KEY_OWN_HASH_PREFIX + id, "");
            String ownSalt = prefs.getString(KEY_OWN_SALT_PREFIX + id, "");
            if (ownHash.length() > 0 && ownSalt.length() > 0) {
                editor.putString(KEY_OWN_HASH_PREFIX + scopedKey, ownHash);
                editor.putString(KEY_OWN_SALT_PREFIX + scopedKey, ownSalt);
            }
        }
    }

    private static Set<String> getLockedSet(SharedPreferences prefs) {
        migrateIfNeeded(prefs);
        return new HashSet<>(prefs.getStringSet(KEY_LOCKED_IDS, new HashSet<>()));
    }

    /**
     * Есть ли вообще установленный общий пароль (независимо от того, есть ли
     * уже хоть один защищённый им чат).
     */
    public static boolean hasPassword() {
        return getPrefs().getString(KEY_HASH, "").length() > 0;
    }

    /**
     * Защищён ли чат в текущем (выбранном) аккаунте.
     */
    public static boolean isLocked(long dialogId) {
        return isLocked(UserConfig.selectedAccount, dialogId);
    }

    public static boolean isLocked(int account, long dialogId) {
        return getLockedSet(getPrefs()).contains(key(account, dialogId));
    }

    private static byte[] hash(String password, byte[] salt) throws Exception {
        byte[] passwordBytes = password.getBytes("UTF-8");
        byte[] bytes = new byte[32 + passwordBytes.length];
        System.arraycopy(salt, 0, bytes, 0, 16);
        System.arraycopy(passwordBytes, 0, bytes, 16, passwordBytes.length);
        System.arraycopy(salt, 0, bytes, passwordBytes.length + 16, 16);
        return Utilities.computeSHA256(bytes, 0, bytes.length);
    }

    private static boolean verify(String storedHash, String storedSaltString, String password) {
        if (password == null || storedHash.length() == 0 || storedSaltString.length() == 0) {
            return false;
        }
        try {
            byte[] salt = android.util.Base64.decode(storedSaltString, android.util.Base64.DEFAULT);
            String hash = Utilities.bytesToHex(hash(password, salt));
            return storedHash.equals(hash);
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    /**
     * Проверка общего пароля.
     */
    public static boolean checkPassword(String password) {
        SharedPreferences prefs = getPrefs();
        return verify(prefs.getString(KEY_HASH, ""), prefs.getString(KEY_SALT, ""), password);
    }

    /**
     * Есть ли у этого чата (в текущем аккаунте) собственный пароль.
     */
    public static boolean hasOwnPassword(long dialogId) {
        return getPrefs().getString(KEY_OWN_HASH_PREFIX + key(UserConfig.selectedAccount, dialogId), "").length() > 0;
    }

    /**
     * Проверка пароля для чата текущего аккаунта: если у чата есть собственный
     * пароль, сверяем с ним, иначе с общим.
     */
    public static boolean checkPassword(long dialogId, String password) {
        SharedPreferences prefs = getPrefs();
        String k = key(UserConfig.selectedAccount, dialogId);
        String ownHash = prefs.getString(KEY_OWN_HASH_PREFIX + k, "");
        if (ownHash.length() == 0) {
            return checkPassword(password);
        }
        return verify(ownHash, prefs.getString(KEY_OWN_SALT_PREFIX + k, ""), password);
    }

    /**
     * Задаёт отдельный пароль только для этого чата (общий пароль не трогает).
     */
    public static void setOwnPassword(int account, long dialogId, String password) {
        if (password == null || password.length() == 0) {
            return;
        }
        try {
            byte[] salt = new byte[16];
            Utilities.random.nextBytes(salt);
            String hash = Utilities.bytesToHex(hash(password, salt));
            String k = key(account, dialogId);
            getPrefs().edit()
                    .putString(KEY_OWN_HASH_PREFIX + k, hash)
                    .putString(KEY_OWN_SALT_PREFIX + k, android.util.Base64.encodeToString(salt, android.util.Base64.DEFAULT))
                    .apply();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void removeOwnPassword(int account, long dialogId) {
        String k = key(account, dialogId);
        getPrefs().edit()
                .remove(KEY_OWN_HASH_PREFIX + k)
                .remove(KEY_OWN_SALT_PREFIX + k)
                .apply();
    }

    /**
     * Сколько ещё миллисекунд ввод PIN для этого чата заблокирован (0 - не заблокирован).
     */
    public static long getLockoutRemainingMs(long dialogId) {
        long until = getPrefs().getLong(KEY_UNTIL_PREFIX + key(UserConfig.selectedAccount, dialogId), 0L);
        long remaining = until - System.currentTimeMillis();
        if (remaining <= 0) {
            return 0;
        }
        return Math.min(remaining, LOCKOUT_MS[LOCKOUT_MS.length - 1]);
    }

    /**
     * Фиксирует неверный ввод. Начиная с пятого подряд включается пауза
     * (30 сек, 1 мин, 5 мин, 15 мин, 30 мин, 1 час). Возвращает оставшуюся паузу в мс.
     */
    public static long registerFailure(long dialogId) {
        SharedPreferences prefs = getPrefs();
        String k = key(UserConfig.selectedAccount, dialogId);
        int count = prefs.getInt(KEY_FAIL_PREFIX + k, 0) + 1;
        long until = 0L;
        if (count >= FREE_ATTEMPTS) {
            int index = Math.min(count - FREE_ATTEMPTS, LOCKOUT_MS.length - 1);
            until = System.currentTimeMillis() + LOCKOUT_MS[index];
        }
        prefs.edit()
                .putInt(KEY_FAIL_PREFIX + k, count)
                .putLong(KEY_UNTIL_PREFIX + k, until)
                .apply();
        return getLockoutRemainingMs(dialogId);
    }

    public static void resetFailures(long dialogId) {
        resetFailures(UserConfig.selectedAccount, dialogId);
    }

    private static void resetFailures(int account, long dialogId) {
        String k = key(account, dialogId);
        getPrefs().edit()
                .remove(KEY_FAIL_PREFIX + k)
                .remove(KEY_UNTIL_PREFIX + k)
                .apply();
    }

    /**
     * Устанавливает (или переустанавливает) общий пароль. Не трогает список
     * уже защищённых чатов — только сам пароль.
     */
    public static void setPassword(String password) {
        if (password == null || password.length() == 0) {
            return;
        }
        try {
            byte[] salt = new byte[16];
            Utilities.random.nextBytes(salt);
            String hash = Utilities.bytesToHex(hash(password, salt));
            getPrefs().edit()
                    .putString(KEY_HASH, hash)
                    .putString(KEY_SALT, android.util.Base64.encodeToString(salt, android.util.Base64.DEFAULT))
                    .apply();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /**
     * Ставит защиту на конкретный чат аккаунта (пароль должен быть уже установлен
     * отдельным вызовом setPassword или setOwnPassword). Заодно выключает
     * превью сообщений этого чата в уведомлениях через уже существующий
     * нативный механизм Telegram (content_preview_<dialogId> в
     * getNotificationsSettings, см. NotificationsController.java) — отдельно
     * этот механизм трогать не нужно.
     */
    public static void lockDialog(int currentAccount, long dialogId) {
        SharedPreferences prefs = getPrefs();
        Set<String> ids = getLockedSet(prefs);
        ids.add(key(currentAccount, dialogId));
        prefs.edit().putStringSet(KEY_LOCKED_IDS, ids).apply();
        try {
            MessagesController.getNotificationsSettings(currentAccount)
                    .edit()
                    .putBoolean("content_preview_" + dialogId, false)
                    .apply();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /**
     * Снимает защиту с чата и возвращает превью уведомлений к обычному
     * поведению (true — как у остальных, незащищённых чатов).
     */
    public static void unlockDialog(int currentAccount, long dialogId) {
        SharedPreferences prefs = getPrefs();
        Set<String> ids = getLockedSet(prefs);
        ids.remove(key(currentAccount, dialogId));
        prefs.edit().putStringSet(KEY_LOCKED_IDS, ids).apply();
        removeOwnPassword(currentAccount, dialogId);
        resetFailures(currentAccount, dialogId);
        try {
            MessagesController.getNotificationsSettings(currentAccount)
                    .edit()
                    .putBoolean("content_preview_" + dialogId, true)
                    .apply();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /**
     * Сброс защиты у ВСЕХ чатов одного аккаунта (сценарий "Забыли пароль?"):
     * чаты других аккаунтов не затрагиваются. Если после этого не осталось ни
     * одного чата на общем пароле, сам общий пароль тоже стирается.
     */
    public static void resetAccount(int account) {
        SharedPreferences prefs = getPrefs();
        String prefix = account + ":";
        for (String entry : getLockedSet(prefs)) {
            if (entry.startsWith(prefix)) {
                try {
                    unlockDialog(account, Long.parseLong(entry.substring(prefix.length())));
                } catch (NumberFormatException e) {
                    FileLog.e(e);
                }
            }
        }
        clearSharedPasswordIfUnused();
    }

    private static void clearSharedPasswordIfUnused() {
        SharedPreferences prefs = getPrefs();
        for (String entry : getLockedSet(prefs)) {
            if (prefs.getString(KEY_OWN_HASH_PREFIX + entry, "").length() == 0) {
                return;
            }
        }
        prefs.edit().remove(KEY_HASH).remove(KEY_SALT).apply();
    }
}
