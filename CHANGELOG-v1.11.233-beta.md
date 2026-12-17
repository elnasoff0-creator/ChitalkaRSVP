# ПРОчиталка v1.11.233-beta

- Динамическая приоритетная индексация Edge TTS по диапазонам в адаптивном режиме: текущая позиция, переход, прокрутка, продолжение аудио. Индексы диапазонов кэшируются.
- Полностью переведённая книга регистрируется в библиотеке отдельно, хранится структурированным HTML с главами, связана с оригиналом и открывается через меню переводчика.
- Сохранены исторические MP3 и классический полный индекс для устаревших раскладок.
- Android Gradle APK не был собран локально: необходим запуск GitHub Actions.

## Buildfix 1

- Обновлена тестовая заглушка `EdgeSpeechLayout` в `qa/test_reader_cache_227.py`: добавлен режим `sentences()` для корректной типовой проверки `UnifiedBookSession`. Исходники Android-приложения и номер версии не менялись.

### Buildfix 2
- Archived three obsolete v1.11.232-beta root documents into `docs/v1.11.232-beta/` to satisfy clean-documentation contracts in GitHub Actions.
- No changes to application source or version identifiers.

### Buildfix 3
- Исправлена ошибка компиляции Java: локальная переменная `saved` в `EdgeStreamingService.openBook()` конфликтовала с ранее объявленной переменной снимка архива глав. Переименована в `savedRange`.
- Добавлена регрессионная проверка `qa/test_edge_openbook_shadow_233.py` в GitHub Actions. Функциональность и версия приложения не менялись.
