# QA · ПРОчиталка v1.11.233-beta

## Проверено локально

- Синтаксический разбор 325 Java-файлов: PASS (не является проверкой Android API/типов).
- Кэш Edge: 7 бинарных сценариев и проверка интеграции: PASS.
- v233: проверки индексирования диапазонов, открытия перевода и структуры оглавления: PASS (проверки исходных контрактов).
- Хранилище переводов: компиляция классов с тестовыми Android/JSON-двойниками, хранение перевода как отдельной книги, миграция и ссылки: PASS.
- Проверки интеграции поиска «Книга в ухе», Ranobes.net, RanobeLIB и MangaLib: PASS.
- Прогрессивный перевод, границы предложений и режимы Edge, версии, скрипты релиза, UI-инварианты: выбранные тесты PASS.

## Не проверено

- Полная Android-компиляция и APK в среде без Android SDK/Gradle.
- Полный набор проверок GitHub Actions: длительный общий прогон прерван по тайм-ауту.
- Реальная скорость Edge TTS, реальный перевод через Google/Яндекс и прокрутка на устройстве.
- Поведение старых книг со смешанным режимом Readest: сохранён прежний совместимый алгоритм полного индекса.

## Релизные параметры

- versionName: 1.11.233-beta
- versionCode: 23300
- MP3-ключи и классическая раскладка не менялись.

## Buildfix после GitHub Actions (logs_135551728983.zip)

- Ошибка: `qa/test_reader_cache_227.py` → `javac cannot find symbol EdgeSpeechLayout.sentences()` при компиляции `UnifiedBookSession.java` с тестовыми двойниками.
- Причина: тестовый двойник `EdgeSpeechLayout` не содержал метода `sentences()`, который уже определён в рабочем классе. Код приложения не изменён.
- Исправление: метод `sentences()` добавлен в двойник в `qa/test_reader_cache_227.py` с `liveMode=2`.
- PASS: `qa/test_reader_cache_227.py` — 13 проверок; `qa/test_dynamic_translation_233.py`, `qa/test_edge_index_232.py`, `qa/test_translation_storage_214.py`, `qa/test_231_kvuhe.py`, `qa/test_other_sources_231.py`, `qa/check_java_syntax.sh`.
- Вдобавок прошли девять последовательных тестов после проблемного шага, включая `qa/typecheck_reader_migration_197.py`, `qa/test_readest_217.sh`, `qa/test_218.sh`–`qa/test_221.sh` и страницы читалки.
- Дальнейший общий прогон прерван лимитом времени на этапе `qa/check_timing_hotfix_204.py`; это не подтверждает успешность всего CI. APK не собирался.

## Buildfix 2 (logs_135554696987.zip)

- CI stopped at `qa/check_v192_contracts.py:44` because six versioned Markdown files were at project root, whereas the documentation contract requires three matching the current `versionName`.
- Moved `CHANGELOG-v1.11.232-beta.md`, `QA-REPORT-v1.11.232-beta.md`, and `TZ-PROChitalka-v1.11.232-beta.md` to `docs/v1.11.232-beta/`; only the three v1.11.233-beta documents remain at root (plus README).
- PASS: `qa/check_v192_contracts.py`, `qa/check_v190_contracts.py`, `qa/check_v188_contracts.py`, `qa/check_v186_contracts.py`, `qa/test_dynamic_translation_233.py`, `qa/test_231_kvuhe.py`, `qa/test_edge_index_232.py`.
- The complete CI battery was not finished in this environment; full Android APK compilation remains unverified.
- App versionName/versionCode and functionality are unchanged by this build fix.

## Buildfix 3 (logs_135561381414.zip)

- CI прошёл проверки перед сборкой, но остановился на `:app:compileReleaseJavaWithJavac`: `EdgeStreamingService.java:1009: variable saved is already defined in method openBook(String,int)`.
- Исправлено объявление локальной переменной кэша диапазона: `saved` → `savedRange`; чтение прежнего снимка глав не меняется.
- Добавлена регрессионная проверка идентификаторов в `openBook()`, подключена в `.github/workflows/release.yml`.
- PASS локально: `qa/test_edge_openbook_shadow_233.py`, `qa/test_dynamic_translation_233.py`, `qa/test_edge_index_232.py`, `qa/test_reader_cache_227.py`, `qa/check_v192_contracts.py`, `qa/check_java_syntax.sh`.
- Полная Android-компиляция остаётся непроверенной локально: нет SDK/Gradle. Это исправление устраняет конкретную ошибку, а не гарантирует, что javac не обнаружит другую после её устранения.
