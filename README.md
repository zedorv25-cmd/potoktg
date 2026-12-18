# typefeed

**typefeed is an unofficial Telegram client for Android. It is not affiliated with, endorsed by or sponsored by Telegram.**

**typefeed — неофициальный клиент Telegram для Android. Он никак не связан с компанией Telegram и не одобрен ею.**

The app is built on the open source code of [Telegram for Android](https://github.com/DrKLO/Telegram), uses the public [Telegram API](https://core.telegram.org/api) with its own `api_id`, and is published under the same license (GPL v2). Package name: `app.potok.messenger`.

## Особенности / Features

- **Лента** — посты каналов, на которые вы подписаны, в одной ленте: реакции, комментарии, пересылка.
- **Рекомендованные каналы** — посты из похожих открытых каналов, с кнопкой подписки и пунктом «Не интересно».
- **Пароль на чат** — отдельный PIN для выбранных чатов, защита от подбора, вход по биометрии (по желанию). Данные защиты хранятся только на устройстве.
- **Выбор камеры** для видеосообщений (кружков).
- **Поиск** в чате одной кнопкой на верхней панели.
- Свои значки приложения на выбор.

## Исходный код и лицензия / Source code and license

- Исходный код приложения открыт и находится в этом репозитории.
- Лицензия: **GNU GPL v2**, полный текст — в файле [`LICENSE`](LICENSE).
- Основа проекта: [Telegram for Android](https://github.com/DrKLO/Telegram) (Telegram FZ-LLC и участники проекта).
- Название «Telegram» и логотип Telegram принадлежат их владельцам и в этом проекте не используются как собственные.

## Сборка / Building

Сборка выполняется GitHub Actions (workflow `Build`): `./gradlew clean bundleAfatRelease`. Для самостоятельной сборки вам понадобятся собственные ключи и ресурсы:

1. Получите свой `api_id` и `api_hash` на [my.telegram.org](https://my.telegram.org) и укажите их в `TMessagesProj/src/main/java/org/telegram/messenger/BuildVars.java`.
2. Создайте проект Firebase для пакета `app.potok.messenger` и положите свой `google-services.json` рядом с `TMessagesProj`. Чтобы приходили push-уведомления, загрузите ключ сервисного аккаунта Firebase на странице вашего приложения на my.telegram.org.
3. Создайте свой `release.keystore` и укажите данные в `gradle.properties`.
4. Откройте проект в Android Studio (Open, не Import).

Ключи, пароли и файл `google-services.json` с настоящими значениями в репозиторий не добавляются.

## Конфиденциальность / Privacy

[Политика конфиденциальности](https://zedorv25-cmd.github.io/potoktg/privacy-policy.html) · [Удаление аккаунта и данных](https://zedorv25-cmd.github.io/potoktg/delete-account.html)

## Перевод / Localization

Переводы основаны на переводах Telegram: <https://translations.telegram.org/en/android/>.
