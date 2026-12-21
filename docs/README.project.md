# LostFilm.TV для Android TV

[Описание, установка и актуальные скриншоты](../README.md) · [История версий](../CHANGELOG.md)

## Сборка и тесты

Используйте JDK 17, Android SDK Platform 37.1 и Gradle Wrapper из репозитория. Минимальная версия Android для запуска — 10 (API 29).

```bash
./gradlew :app:testDebugUnitTest :app:lint
./gradlew :app:assembleDebug
# Для этой проверки подключите тестовое устройство или эмулятор
./gradlew :app:connectedDebugAndroidTest
```

Debug APK появится в `app/build/outputs/apk/debug/`. Для обновления установленной релизной версии используйте подписанный APK из [GitHub Releases](https://github.com/Outside-code/new_lostfilmatv/releases).

## Технологии

| | |
|---|---|
| **Язык** | Kotlin |
| **UI** | Jetpack Compose (TV / Leanback) |
| **Навигация** | Jetpack Navigation Compose |
| **Сеть** | OkHttp |
| **HTML-парсинг** | Jsoup |
| **База данных** | Room (SQLite) |
| **Фоновые задачи** | WorkManager |
| **Авторизация** | EncryptedSharedPreferences (AES-256-GCM) |
| **Изображения** | Coil |
| **Сериализация** | kotlinx.serialization |

## Навигация по исходникам

Основной код находится в [app/src/main/java/com/kraat/lostfilmnewtv](../app/src/main/java/com/kraat/lostfilmnewtv).

- `navigation/AppNavGraph.kt` связывает каталог, поиск, расписание и историю с гидом по сериям.
- `ui/guide` отвечает за выбор сезона и эпизода. `ui/schedule` и `ui/history` показывают списки по дням.
- `data/repository` объединяет локальные данные и ответы LostFilm. В [assets/guides](../app/src/main/assets/guides) лежат только публичные сведения о сериях.
- `playback/season` готовит поток для выбранного эпизода и обрабатывает возврат из плеера. `playback/history` хранит историю и позицию воспроизведения.
- `app/src/test` содержит локальные тесты, `app/src/androidTest` — тесты для Android.

При входе с телефона локальную страницу открывает телевизор. Для работы текущего приложения разворачивать отдельный сервер авторизации не нужно.

## Лицензия

[MIT](../LICENSE)
