#!/usr/bin/env python3
"""Source regression contracts for background translation downloads. Android runtime requires device QA."""
from pathlib import Path
r=Path(__file__).resolve().parents[1]
p=r/'app/src/main/java/ru/reader/rsvp'
read=lambda file:(p/file).read_text(encoding='utf-8')
translated=read('TranslatedBookSession.java')
assert 'int expectedChapters=chapterOnly?1:Math.max(1,book.book.chapters.size());' in translated
assert 'loaded.chapters.size()==(chapterOnly?1:Math.max(1,book.book.chapters.size()))' in translated
live=read('ReaderLiveTranslation.java')
assert 'TranslationDownloadStore.completedChapter' in live
assert 'TranslationDownloadWorker.start(app,source)' in live
assert 'Перевод продолжается в Загрузках' in live
store=read('TranslationDownloadStore.java');worker=read('TranslationDownloadWorker.java')
assert 'new File(c.getFilesDir(),"TranslationDownloadsV234")' in store
assert 'getJSONArray("chapters")' in worker
assert 'TranslationDownloadStore.completedChapter' in worker
assert 'ExistingWorkPolicy.REPLACE' in worker
assert 'cancelUniqueWork' in worker
assert 'TranslationManager.invalidate' in worker
assert 'removeFromLibrary(c,oldBook)' in store
assert 'if(!isStopped())TranslationDownloadStore.complete' in worker
ui=read('TranslationDownloadActivity.java')
for phrase in ['Продолжить','Пауза','Пересобрать','Удалить задание','Удалить задание и переводы','Повторить','Открыть']:
    assert phrase in ui,phrase
assert 'DownloadsRepository.TRANSLATION.equals(item.type)' in read('DownloadActivity.java')
assert 'if(filter==8&&!DownloadsRepository.TRANSLATION.equals(item.type))continue;' in read('DownloadActivity.java')
assert 'static final String TRANSLATION="translation"' in read('DownloadsRepository.java')
assert 'TranslationDownloadStore.all(ctx)' in read('DownloadsRepository.java')
assert 'TranslationDownloadActivity' in (r/'app/src/main/AndroidManifest.xml').read_text()
assert 'versionCode 23400' in (r/'app/build.gradle').read_text()
print('PASS: v234 translated chapter TOC, durable queue, retry/delete/invalidation, Downloads filters and routing')
