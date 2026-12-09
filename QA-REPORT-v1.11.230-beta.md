# QA v1.11.230-beta

Локальные проверки выполняются на JVM и статических исходниках. Это не результат сборки APK и не Android instrumentation.

## Результат

22 из 22 выбранных локальных команд завершились успешно. Полный вывод сохранён в `qa/qa-results-v230.txt`.

| Проверка | Результат |
|---|---|
| Реальное хранилище тегов и политика очереди, JVM-двойники | 18 утверждений |
| Интеграция и векторные ресурсы, исходники | 17 проверок |
| Синтаксис Java | 324 файла |
| Переход TTS после возвращения в foreground | Прошёл тест извлечённого Java-метода |
| Геометрия страниц | 13 144 утверждения на моделях Android |
| Контроллер позиции | 32 282 утверждения JVM |
| Интеграция навигации и долгого тапа | 18 утверждений на моделях |
| Нормализация и привязки текста | 174 981 утверждение |
| Кеш RBI6 | 13 проверок |
| Полноэкранный режим | 951 проверка |
| Полноэкранные свайпы | 117 780 проверок |
| Коллекции и изображения | по 38 проверок исходников |
| Версия, диагностический журнал, прежние UI-контракты | пройдены |

## Требует проверки на устройстве

- Полная Android-компиляция, AAPT и Gradle не выполнялись; SDK/Gradle отсутствуют.
- Возвращение из фона после нескольких глав на реальном Edge TTS, системном и резервном движках, пауза и таймер сна.
- Сохранение позиции при активном Media3, отсутствие визуальных скачков и конкурирующих событий.
- Теги, иконки в каждой теме, редактор главного экрана и drag-and-drop очереди; доступность SAF-файлов разных провайдеров.
- Карточки после последнего текста, в горизонтальной и вертикальной манге, overlay аудиоплеера на маленьком экране.
- Внешний интернет-поиск оставлен без изменений; общий локальный поиск покрывает все три типа. Финальная карточка комикса текстовая (без миниатюры).
- При отсутствии таймингов точное слово определяется после получения WordBoundary; начальная позиция клипа используется как резерв.
- Полный набор CI не запускался; выполнены именно 22 команды из приложенного лога.

## Протокол

 - bash qa/check_java_syntax.sh [exit 0]
 - python3 qa/test_230.py [exit 0]
 - python3 qa/test_tts_foreground_resume_203.py [exit 0]
 - python3 qa/test_reader_pages_221.py [exit 0]
 - bash qa/test_229.sh [exit 0]
 - python3 qa/check_v229_contracts.py [exit 0]
 - python3 qa/test_navigation_integration_229.py [exit 0]
 - python3 qa/check_v228_contracts.py [exit 0]
 - bash qa/test_227.sh [exit 0]
 - python3 qa/test_reader_cache_227.py [exit 0]
 - bash qa/test_224.sh [exit 0]
 - bash qa/test_225.sh [exit 0]
 - python3 qa/check_reader_pages_221.py [exit 0]
 - python3 qa/check_v221_contracts.py [exit 0]
 - python3 qa/check_release_version_208.py [exit 0]
 - bash qa/test_reader_log_feature.sh [exit 0]
 - python3 qa/check_v203_contracts.py [exit 0]
 - python3 qa/check_reader_inline_images_225.py [exit 0]
 - python3 qa/check_reader_collections_225.py [exit 0]
 - python3 qa/check_v190_contracts.py [exit 0]
 - python3 qa/check_v192_contracts.py [exit 0]
 - python3 qa/check_web_transfer_ui_193.py [exit 0]
