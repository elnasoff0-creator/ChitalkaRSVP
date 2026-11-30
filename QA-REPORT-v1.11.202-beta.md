# QA v1.11.202-beta

Исходники подготовлены на базе v1.11.201-beta. Полный протокол локальных команд: `qa/qa-results-v202.txt`.

Проверки разделяются на синтаксический разбор Java 17, статические проверки связей ресурсов и кода, изолированные JVM-тесты и Android-интеграцию. Последняя не выполнена: нет Android SDK, Gradle и настоящего jsoup. APK не собирался. Визуальный UI также не проверен на устройстве.

Особое внимание: реальное удаление файлов и SAF, остановка Edge во время сетевого ожидания, архивация временного HTML, миграция заметок, обработка аварийного закрытия, кэш в условиях нехватки места. Сохранять резервную копию пользовательских данных и сначала тестировать на отдельном произведении. При ошибке или таймауте операции не следует считать карточку/файлы удалёнными.

## Итог локальных проверок

- 21 из 21 уникальных команд завершились успешно при последнем запуске. Всего 29 запусков, включая повторные. Четыре первоначальных сбоя статических проверок связаны с прежними ожиданиями номера версии, маршрута открытия журнала и отсутствием ещё не оформленных документов; после обновления проверок и документов повторные запуски успешны. Исходный протокол сохранён полностью.
- Проверен синтаксис 247 Java-файлов (не полная компиляция).
- JVM: барьер записей, отмена устаревших задач, порядок/ротация/экспорт/редактирование секретных данных журнала.
- Web Transfer: изолированная проверка типов с заглушками Android; форматы, границы, безопасность путей.
- Регрессии: Edge startup, размер речевых блоков, WebSocket, 429, медиаимпорт, сохранение позиции, Чтейцо, веб-панель, XML-ресурсы.
- Последние исправления RanobeLIB/Ranobes прошли повторный синтаксический и структурный контроль; SAF-операции на Android не проверены.

### Команды (последний результат)

- `bash qa/check_java_syntax.sh` — PASS.
- `python3 qa/check_v202_contracts.py` — PASS.
- `bash qa/test_download_operation_201.sh` — PASS.
- `bash qa/test_reader_log_feature.sh` — PASS.
- `python3 qa/check_drawable_duplicates_200.py` — PASS.
- `python3 qa/check_v201_contracts.py` — PASS.
- `python3 qa/check_v199_contracts.py` — PASS.
- `bash qa/typecheck_web_transfer_server_192.sh` — PASS.
- `python3 qa/check_web_transfer_ui_193.py` — PASS.
- `python3 qa/check_v190_contracts.py` — PASS.
- `bash qa/test_edge_startup_188.sh` — PASS.
- `bash qa/test_edge_fits_198.sh` — PASS.
- `bash qa/test_web_transfer_192.sh` — PASS.
- `bash qa/test_universal_media_200.sh` — PASS.
- `bash qa/test_reader_and_comic_restore_191.sh` — PASS.
- `python3 qa/test_chteico_lifecycle_196.py` — PASS.
- `python3 qa/test_web_dashboard_196.py` — PASS.
- `bash qa/test_edge_reuse_pool.sh` — PASS.
- `bash qa/test_edge_429_silent.sh` — PASS.
- `python3 qa/test_edge_idle_expiry_compilation.py` — PASS.
- `python3 qa/check_v188_contracts.py` — PASS.

## Дополнительная проверка CI hotfix

Из журнала GitHub Actions: `ReaderActivityMethodCheck` завершился с AssertionError для `getApplicationContext`, `finish`, `isDestroyed`. Это неполный список наследуемых методов в структурной проверке, а не диагностика Android javac.

Локальные результаты после исправления (JDK 21, исходный уровень Java 17 в структурной проверке):

- `bash qa/check_reader_methods.sh` — PASS.
- Негативная проверка: вызов искусственного неизвестного `qaUnknownHandler202()` в отдельной временной копии ReaderActivity — ожидаемый AssertionError, PASS.
- `python3 qa/check_v202_contracts.py` — PASS.
- `python3 qa/check_v186_contracts.py` — PASS.
- `bash qa/check_java_syntax.sh` — PASS, 247 Java-файлов (синтаксис).

Весь набор регрессий повторно не запускался. Полная Android-компиляция и тесты на устройстве не выполнялись; GitHub Actions должен пройти следующие этапы. Прежние ограничения реализации v202 сохраняются.

## Java compilation hotfix — дополнительная проверка

GitHub Actions дошёл до `:app:compileReleaseJavaWithJavac`, но компилятор отклонил передачу `this` из анонимного `Callback` как `Context` в строке 1625 `EdgeStreamingService.java`. В исходнике исправлен только receiver на `EdgeStreamingService.this`.

Локальные проверки после исправления (JDK 21):

- Изолированная модель Service/Context/Callback с двумя вложенными lambda, javac `--release 17`: исправленное выражение из исходника компилируется; прежнее `this` отклоняется с несовместимыми типами. Использованы заглушки, не Android SDK.
- `bash qa/check_java_syntax.sh` — PASS (247 Java-файлов, только синтаксис).
- `python3 qa/check_v202_contracts.py` — PASS, добавлена проверка исправленного вызова.
- `bash qa/check_reader_methods.sh` — PASS.
- `bash qa/test_edge_startup_188.sh` — PASS.
- `bash qa/test_edge_fits_198.sh` — PASS.
- `bash qa/test_download_operation_201.sh` — PASS (заглушки провайдеров).
- `python3 qa/check_v201_contracts.py` — PASS.
- `python3 qa/check_drawable_duplicates_200.py` — PASS.
- `bash qa/test_edge_reuse_pool.sh` — PASS.
- `bash qa/test_reader_log_feature.sh` — PASS.

Полный регрессионный набор не перезапускался. Android SDK и Gradle отсутствуют в локальной среде: `assembleRelease` и работа на устройстве ещё не подтверждены. Предыдущие ограничения релиза сохраняются.
