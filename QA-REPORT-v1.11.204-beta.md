# QA ПРОЧиталка v1.11.204-beta

20 локальных команд завершились с кодом 0. Полный протокол: `qa/qa-results-v204.txt`.

## Выполненные проверки

- PASS: `bash qa/test_tts_mapping_204.sh`
- PASS: `python3 qa/check_v204_contracts.py`
- PASS: `bash qa/check_reader_methods.sh`
- PASS: `python3 qa/check_v203_contracts.py`
- PASS: `python3 qa/test_tts_foreground_resume_203.py`
- PASS: `bash qa/test_reader_log_feature.sh`
- PASS: `bash qa/test_edge_timing_and_diagnostics.sh`
- PASS: `bash qa/test_edge_sentence_seek.sh`
- PASS: `bash qa/test_word_boundary_refresh_186.sh`
- PASS: `bash qa/check_edge_serial_playback.sh`
- PASS: `bash qa/check_java_syntax.sh`
- PASS: `python3 qa/check_v186_contracts.py`
- PASS: `python3 qa/check_v202_contracts.py`
- PASS: `bash qa/test_edge_fits_198.sh`
- PASS: `bash qa/test_edge_speech_files.sh`
- PASS: `bash qa/test_edge_429_silent.sh`
- PASS: `bash qa/test_edge_transitions_183.sh`
- PASS: `bash qa/test_tts_dictionary_csv_190.sh`
- PASS: `python3 qa/test_chteico_lifecycle_196.py`
- PASS: `python3 qa/test_comic_first_frame_203.py`

## Границы проверки

- 247 Java-файлов: синтаксический разбор, не Android typecheck. JVM-тесты и имитации плеера/DOM не заменяют реальный Android.
- Проверка составных замен, повторяющихся слов, ударений, контекстных и regex-правил, пересопоставления новых sidecar без изменения MP3. Старые sidecar без метаданных доступны, но автоматически не исправляются.
- Очередь: тест извлечённых методов с имитацией плеера проверяет очистку при сбое текущего и сохранение текущего при сбое будущего фрагмента. Реальный Media3, SAF, фактическое рисование подсветки и начисление статистики не проверены.
- Для замены нескольких исходных слов одним подсветка пока якорится на первом исходном индексе; диапазон сохраняется в карте. Не гарантируется корректность переставляющих слова regex-замен.
- Android SDK и Gradle отсутствуют; assembleRelease, полный CI и проверка на устройстве не выполнены.
- После сборки включить «Подробная диагностика TTS», воспроизвести несколько предложений, изменить правило словаря, повторить участок и экспортировать журнал.
