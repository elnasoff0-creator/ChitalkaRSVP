from pathlib import Path
r=Path(__file__).resolve().parents[1];j=r/'app/src/main/java/ru/reader/rsvp';read=lambda name:(j/(name+'.java')).read_text()
assert 'versionCode 23000' in (r/'app/build.gradle').read_text()
assert 'new File(c.getCacheDir(),"web_pages")' in read('WebPageImporter')
assert 'WebPageImporter.temporary(this,docUri))return;' in read('ReaderActivity')
assert 'Сохранить локально' in read('ReaderSheets') and 'Сохранить локально' in read('MainActivity')
assert 'WebPageImporter.saveLocal' in read('DownloadActivity')
assert 'epoch!=generation(id)' in read('DownloadOperationCoordinator')
assert 'for(ExecutorService e:new ExecutorService[]{s.dictionaryScan' not in read('EdgeStreamingService')
assert 'WebPageImporter.temporary(this,bookUri)||EdgeFolderPicker.selected' in read('EdgeStreamingService')
# The new publication method owns the service receiver and must reject temporary web books.
publication=read('EdgeStreamingService').split('private void scheduleReadestPublication(',1)[1].split('private void saveOverride(',1)[0]
assert publication.index('WebPageImporter.temporary(this,uri)')<publication.index('EdgeChapterArchive.publishReadestIfMissing(')
assert 'WebPageImporter.temporary(this,saveUri)' not in read('EdgeStreamingService')
assert 'FILE_COUNT=5' in read('ReaderDiagnosticLog')
assert 'for(int n=lines.size()-1;n>=0;n--)' in read('ReaderDiagnosticLog')
assert all(x in read('ReaderLogActivity') for x in ('Поиск по журналу','Все','Файлы','Процессы','Ошибки','ic_log_refresh','ic_log_share'))
for n in ('ic_save_local','ic_log_refresh','ic_log_share'):
 assert (r/'app/src/main/res/drawable'/f'{n}.xml').is_file()
print('PASS: v202 structural contracts; runtime not implied')
