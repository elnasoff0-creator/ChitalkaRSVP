# ПРОЧиталка v1.11.211-beta — Performance & Stable UI

**База:** v1.11.210-beta-CLEAN-CI-HOTFIX. **versionCode:** 21100. Это полная версия исходного проекта, не патч и не APK. README — только актуальное описание, без накопления истории выпусков.

## 1. Журнал и диагностика

- ReaderDiagnosticLog читает режим разработчика из того же хранилища, что ChteicoStore. При новой установке режим выключен; включение и выключение применяется немедленно.
- Проверки `enabled()` вынесены к вызовам журналирования, в том числе к формированию строк, вызовам Logcat приложения, этапам EdgeStartupTrace и EdgeTtsDiagnostics. Условные диагностические часы возвращают 0 без замера в обычном режиме. Рабочие механизмы воспроизведения и статистики не заменены диагностическими.
- Очередь событий с поколениями: выключение очищает pending, отменяет таймер flush, запрещает старые пакеты записи. WRITE_LOCK не позволяет старому пакету продолжить запись после завершения выключения. Сброс диагностических трасс. Уже записанные файлы сохраняются; очистка выполняется по команде пользователя. Сохранены ротация (5 файлов по 2 МиБ), редакция чувствительных данных, экспорт и фильтры.
- ReaderLogActivity и меню уже имели проверку developerUnlocked в базовой версии; эта проверка сохранена. Расширенная диагностика доступна только при включённом разработчике; прежняя настройка детализации сохраняется.
- Новый JVM-тест проверяет отсутствие каталога при выключенном режиме, выключение/включение, отмену отложенных событий, сохранение прежних записей и экспорт.

## 2. Аудиокниги

### 2.1. AudioPlayerActivity

- Для выбранной книги начальный заголовок берётся из её данных. Фиксированный двухстрочный слот заголовка; строки общей длительности, процента и остатка занимают заранее выделенное пространство. Неиспользуемый пустой заголовок общей длительности скрыт. Время главы и описание прогресса не расширяют строку по высоте. Изображение и заглушка используют один и тот же контейнер.
- Первичная компоновка TTS определяется до установки root, а не только последующим refresh. Обычный MP3 не перестраивает интерфейс в результате смены цифр прогресса. Компоновка при переключении TTS и MP3 сохраняется функционально.
- Отложенный поиск и backfill обложки; запросы помечены ID, ключом, токеном; предыдущий Future отменяется при замене запроса/закрытии. На уровне приложения создан `AudioArtworkCache` с LRU-бюджетом 16 МиБ (по Bitmap.getByteCount), общим для аудиотеки, проигрывателя и PlaybackArtwork. Декодирование защищено от одновременного повторения. Проверка размера/mtime при наличии данных, явная инвалидизация при выборе новой обложки. Для seekable FD используются два прохода по одному дескриптору; потоковый запасной путь ограничивает размер сжатого изображения 16 МиБ, bitmap ограничивается размером до 640 px по длинной стороне. Это ограничение относится к явным аудиообложкам, не к произвольному текстовому контенту. Слишком большие изображения из non-seekable SAF могут показать заглушку, вместо неконтролируемого расхода памяти.
- События `AUDIO_UI`: `FIRST_PREDRAW`, `COVER_READY`, `COVER_RESIZE`, `DURATION_SCAN`. Pre-draw относится к этапу построения, а не измеренному времени физического появления пикселя.

### 2.2. AudioPlaybackService / MediaFactsCache

- Выделенный низкоприоритетный исполнитель для проверки длительности файлов. При новой книге, смене режима или завершении сервиса старый Future отменяется, поколение защищает от запоздалой выдачи результатов. Уже подготовленная текущая глава не ждёт проверки всех остальных.
- `MediaFactsCache`: сохраняет длительности и размеры изображений раздельными ключами SHA-256 в `media_facts_v1`, привязанными к URI, размеру и дате изменения. Не сохраняет факт при неизвестной ревизии. Ограничение 12 000 записей, пакетное сохранение. Устаревший результат не считается попаданием кэша; при ошибке проверки длительности не затирается известная длительность текущего файла.
- `LibraryRecordIndex` сохраняет индекс JSON по версии сырой строки; повторный выбор отдельной книги не требует полного создания списка объектов. Первый промах после холодного старта/изменения каталога ещё требует разбора JSON. Это не новая БД и не миграция пользовательских данных.

## 3. ReaderActivity

- Сохранённая позиция читается через UnifiedReadingProgress. Поиск старой позиции в JSON библиотеки перенесён в рабочий поток; сохраняются reset/word_index и миграция.
- `draw()` строит каркас, `buildReaderContent()` добавляет текст к существующему каркасу после первичной подготовки; `setContentView` не повторяется в этой штатной ветке. На этапе подготовки отображается загрузка, не утверждается, что длинная книга всегда мгновенно доступна.
- В фон перенесены закладки; сохранена фоновая подготовка текста, аннотаций и карты слов. Поколение загрузки и отмена потока при переходе между книгами/закрытии защищают UI от устаревших результатов. Повторное открытие неизменённого локального файла использует UnifiedBookSession; для SAF остаётся прежняя явная инвалидизация при импорте.
- `applyReaderAppearance()` обновляет оформление на месте; существующий адаптер принудительно обновляет видимые блоки при новой appearanceRevision, затем сохраняет первую видимую позицию и смещение. Штатное изменение цветов и типографики не вызывает stop()/draw() для открытой книги. Полное перестроение остаётся для особых переходов и отсутствующего контента; требуется визуальный тест всех вариантов оформления.
- `UnifiedBookSession.SpeechIndexes` создаётся лениво, однажды на сессию. При первом открытии обычного текста подготовка TTS начинается после построения контента в низкоприоритетном потоке; для первоначального режима TTS подготовка входит в рабочую загрузку книги. Переключение в TTS при отсутствии индексов ждёт рабочего потока; синхронный fallback при обращении к предложениям сохранён для корректной навигации. Формат постоянного кэша текста не изменён; отдельный постоянный кэш речевых индексов не добавлен.
- Сохранены единый канонический индекс слова, аннотации, контекстное выделение, режимы, существующая карта таймингов Edge и правила выбора начала предложения.

## 4. ComicReaderActivity

- Сохранён один WebView; удалена загрузка промежуточного HTML при начальной инициализации. Чтение списка глав — фоновое. Тот же список передаётся `ComicLibrary.indexCounts`, второй вызов `chapters()` в этом пути устранён. Индексация стартует после готовности текущей страницы/прерывания восстановления жестом и работает с низким приоритетом.
- Прерывание discovery/index/chapter worker при закрытии или смене главы, проверки поколения, уничтожение WebView. Учитывается выбранная ориентация, не вызывается повторно одинаковый запрос; если Android пересоздаёт Activity, старая отменяет задачи. Само пересоздание Android не отключено.
- Подготовленные `PageAsset` сохраняются при переключении «Страницы»/«Лента». Новый HTML рендерится в существующем WebView, без повторного поиска и извлечения изображений. Это намеренный консервативный вариант вместо полного изменения CSS на месте: сохраняет текущий протокол восстановления, zoom и жесты перехода глав. Относительное смещение при смене режима соответствует прежней политике (сброс внутристранничного смещения, номер страницы сохраняется).
- В постраничном режиме метаданные ближайших страниц имеют приоритет; в ленте используются известные размеры всех страниц, читаемые без полного декодирования. `MediaFactsCache` хранит ширину и высоту по ревизии. HTML использует width/height, если они известны; для неизвестных — временный aspect-ratio 2:3 с естественным размером изображения. Поэтому абсолютное отсутствие скачка для неизвестного размера не гарантируется. WebView старых версий может не поддерживать CSS aspect-ratio.
- JS positionInfo ищет видимую страницу без последовательного полного обхода; прогресс передаётся событиями прокрутки, периодический опрос заменён однократными резервными проверками. Не обновляются одинаковые значения, изменения страницы учитываются в статистике, сохранение позиции при уходе из Activity оставлено.
- `ComicLibrary` и `MangaLibStorage`: раздельные блокировки фоновых операций извлечения, проверка interrupt, очистка незавершённых файлов, повторное использование готового результата, временные страницы публикуются после успешной записи. SAF CBZ повторно использует копию только при совпадении размера и известного mtime. Полностью выборочная распаковка CBZ/CBR не реализована: архив ещё может потребовать извлечения всех страниц при первом открытии. Не менялись алгоритмы чтения и форматы CBZ/CBR; совместимость необходимо подтвердить на устройстве.
- `COMIC_UI VISUAL_READY`: измерение готовности WebView в режиме разработчика.

## 5. Сборка, совместимость и QA

- Версия 1.11.211-beta / 21100, minSdk 24, targetSdk 35, Gradle 8.7, Java 17. Обновлены README, User-Agent импортера, версия экспорта журнала и проверки тегов GitHub Actions. Подписание через существующие секреты, схема версии карты таймингов v204 сохранена.
- Старые QA-проверки сохранены. Обновлены изолированные заглушки для gating и проверки имён версии/доступа к индексу предложения. Новый `qa/check_performance_211.py` проверяет интеграцию и компилирует реальный MediaFactsCache против минимальных Android-заглушок, проверяет повторное чтение, изменение ревизии, неизвестную ревизию и разные типы данных. `qa/test_reader_log_feature.sh` дополнен тестами обычного/разработческого режима. Результаты — в QA-REPORT и `qa/qa-results-v211.txt`.

## Границы выполненного

Это оптимизированные исходники, а не подтверждённая сборка APK. В среде нет Android SDK и Gradle, поэтому полная Android-компиляция, подпись, аппаратное профилирование, измерение выигрыша, визуальная проверка размеров и инструментальные проверки памяти не выполнены. Не заявляется полное выполнение критериев приёмки. Не добавлены отдельный постоянный кэш речевых индексов, предварительная загрузка длительностей при импорте, in-place смена CSS режима комиксов и выборочное извлечение всех типов архивов. Первый промах каталожного кэша, неизвестные размеры, некоторые синхронные fallback-операции и возможное пересоздание Activity при повороте остаются описанными ограничениями.

## 6. Полный перечень файлов, отличающихся от исходного архива

### Изменены (86)

- `.github/workflows/release.yml`
- `README.md`
- `app/build.gradle`
- `app/src/main/java/ru/reader/rsvp/AudioLibrary.java`
- `app/src/main/java/ru/reader/rsvp/AudioPlaybackService.java`
- `app/src/main/java/ru/reader/rsvp/AudioPlayerActivity.java`
- `app/src/main/java/ru/reader/rsvp/AudioSafDuplicates.java`
- `app/src/main/java/ru/reader/rsvp/AudiobookCoverStore.java`
- `app/src/main/java/ru/reader/rsvp/ChteicoActivity.java`
- `app/src/main/java/ru/reader/rsvp/ChteicoStore.java`
- `app/src/main/java/ru/reader/rsvp/ComicLibrary.java`
- `app/src/main/java/ru/reader/rsvp/ComicReaderActivity.java`
- `app/src/main/java/ru/reader/rsvp/DirectLinkDownloadService.java`
- `app/src/main/java/ru/reader/rsvp/DownloadActivity.java`
- `app/src/main/java/ru/reader/rsvp/DownloadArchiveDelete.java`
- `app/src/main/java/ru/reader/rsvp/DownloadArchiveStore.java`
- `app/src/main/java/ru/reader/rsvp/DownloadFolderPicker.java`
- `app/src/main/java/ru/reader/rsvp/DownloadOperationCoordinator.java`
- `app/src/main/java/ru/reader/rsvp/DownloadProgressStore.java`
- `app/src/main/java/ru/reader/rsvp/DownloadWorker.java`
- `app/src/main/java/ru/reader/rsvp/EdgeCacheCommitter.java`
- `app/src/main/java/ru/reader/rsvp/EdgeChapterArchive.java`
- `app/src/main/java/ru/reader/rsvp/EdgeChapterDownloadsActivity.java`
- `app/src/main/java/ru/reader/rsvp/EdgeChapterLayout.java`
- `app/src/main/java/ru/reader/rsvp/EdgeDictionaryStore.java`
- `app/src/main/java/ru/reader/rsvp/EdgeFullBookService.java`
- `app/src/main/java/ru/reader/rsvp/EdgeLiveDataSource.java`
- `app/src/main/java/ru/reader/rsvp/EdgePlaybackService.java`
- `app/src/main/java/ru/reader/rsvp/EdgeServerClock.java`
- `app/src/main/java/ru/reader/rsvp/EdgeSpeechEngine.java`
- `app/src/main/java/ru/reader/rsvp/EdgeSpeechQueue.java`
- `app/src/main/java/ru/reader/rsvp/EdgeStartupTrace.java`
- `app/src/main/java/ru/reader/rsvp/EdgeStreamCache.java`
- `app/src/main/java/ru/reader/rsvp/EdgeStreamingService.java`
- `app/src/main/java/ru/reader/rsvp/EdgeTtsDiagnostics.java`
- `app/src/main/java/ru/reader/rsvp/EdgeWebSocketPool.java`
- `app/src/main/java/ru/reader/rsvp/HtmlFolderLibrary.java`
- `app/src/main/java/ru/reader/rsvp/LibraryDelete.java`
- `app/src/main/java/ru/reader/rsvp/MainActivity.java`
- `app/src/main/java/ru/reader/rsvp/MangaDownloadCover.java`
- `app/src/main/java/ru/reader/rsvp/MangaLibDownloadWorker.java`
- `app/src/main/java/ru/reader/rsvp/MangaLibStorage.java`
- `app/src/main/java/ru/reader/rsvp/PlaybackArtwork.java`
- `app/src/main/java/ru/reader/rsvp/RanobeLibBookActivity.java`
- `app/src/main/java/ru/reader/rsvp/RanobeLibDownloadWorker.java`
- `app/src/main/java/ru/reader/rsvp/RanobeLibStorage.java`
- `app/src/main/java/ru/reader/rsvp/RanobesDownloadWorker.java`
- `app/src/main/java/ru/reader/rsvp/RanobesStorage.java`
- `app/src/main/java/ru/reader/rsvp/ReaderActivity.java`
- `app/src/main/java/ru/reader/rsvp/ReaderBookCache.java`
- `app/src/main/java/ru/reader/rsvp/ReaderDiagnosticLog.java`
- `app/src/main/java/ru/reader/rsvp/ReaderLogActivity.java`
- `app/src/main/java/ru/reader/rsvp/ReaderTtsController.java`
- `app/src/main/java/ru/reader/rsvp/ReaderTtsScrollController.java`
- `app/src/main/java/ru/reader/rsvp/SafeDownloadTransfer.java`
- `app/src/main/java/ru/reader/rsvp/UnifiedBookSession.java`
- `app/src/main/java/ru/reader/rsvp/UnifiedDownloadManagerActivity.java`
- `app/src/main/java/ru/reader/rsvp/WebPageImporter.java`
- `app/src/main/java/ru/reader/rsvp/WebTransferServer.java`
- `qa/check_performance_hotfix_204.py`
- `qa/check_release_version_208.py`
- `qa/check_restore_settings_191.py`
- `qa/check_timing_hotfix_204.py`
- `qa/check_v190_contracts.py`
- `qa/check_v192_contracts.py`
- `qa/check_v199_contracts.py`
- `qa/check_v202_contracts.py`
- `qa/check_v203_contracts.py`
- `qa/check_v204_contracts.py`
- `qa/check_web_transfer_ui_193.py`
- `qa/test_chteico_lifecycle_196.py`
- `qa/test_download_operation_201.sh`
- `qa/test_edge_clock_sync.sh`
- `qa/test_edge_priority.sh`
- `qa/test_edge_reuse_pool.sh`
- `qa/test_edge_sentence_replay_187.sh`
- `qa/test_edge_speech_engine.sh`
- `qa/test_edge_startup_188.sh`
- `qa/test_edge_startup_singleflight.sh`
- `qa/test_edge_timing_and_diagnostics.sh`
- `qa/test_reader_log_feature.sh`
- `qa/test_tts_foreground_resume_203.py`
- `qa/test_tts_scroll_controller_190.sh`
- `qa/test_v172_archive_typecheck.py`
- `qa/typecheck_dictionary_store_190.sh`
- `qa/typecheck_web_transfer_server_192.sh`

### Добавлены (8)

- `CHANGELOG-v1.11.211-beta.md`
- `QA-REPORT-v1.11.211-beta.md`
- `TZ-PROChitalka-v1.11.211-beta.md`
- `app/src/main/java/ru/reader/rsvp/AudioArtworkCache.java`
- `app/src/main/java/ru/reader/rsvp/LibraryRecordIndex.java`
- `app/src/main/java/ru/reader/rsvp/MediaFactsCache.java`
- `qa/check_performance_211.py`
- `qa/qa-results-v211.txt`

### Заменены версионные документы (3)

- `CHANGELOG-v1.11.210-beta.md`
- `QA-REPORT-v1.11.210-beta.md`
- `TZ-PROChitalka-v1.11.210-beta.md`

