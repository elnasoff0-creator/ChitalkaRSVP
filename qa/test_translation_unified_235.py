#!/usr/bin/env python3
"""Source contracts for partial structural translation and the standard downloads UI."""
from pathlib import Path
r=Path(__file__).resolve().parents[1]
p=r/'app/src/main/java/ru/reader/rsvp'
read=lambda name:(p/name).read_text()
u=read('TranslationUnifiedBook.java')
w=read('TranslationDownloadWorker.java')
s=read('TranslationDownloadStore.java')
m=read('UnifiedDownloadManagerActivity.java')
d=read('DownloadActivity.java')
assert 'section").addClass("ranobe-chapter")' in u
assert '.attr("data-chapter-key","translated-"+i)' in u
assert 'loaded.chapters.size()!=ready' in u
assert 'TranslatedBookSession.write(out,markup)' in u
assert '.put("partial",ready<chapters.length())' in u
assert 'TranslationLinks.publishUnified(c,result,metadata,loaded)' in u
assert 'TranslationDownloadStore.rebuild(c,book,settings)' in w
assert 'TranslatedBookSession.build(c,book,0,false,settings' not in w
assert 'TranslationUnifiedBook.rebuild(c,book,j)' in s
assert 'TranslationDownloadStore.rebuildFromSource' in m
assert 'row.key.equals("translation:"+row.ordinal)' in m
assert 'TranslationDownloadWorker.start(app,i.source)' in m
assert 'TranslationDownloadWorker.pause(app,i.source)' in m
assert 'DownloadsRepository.TRANSLATION.equals(item.type)){startActivity(new Intent(this,TranslationDownloadActivity.class)' not in d
assert 'DownloadsRepository.TRANSLATION.equals(i.type)' in m
assert 'CoverImageLoader.show(artwork,i.cover,DownloadsRepository.EDGE.equals(i.type)||DownloadsRepository.TRANSLATION.equals(i.type))' in m
assert 'DownloadsRepository.TRANSLATION.equals(item.type)' in d
assert not (p/'TranslationDownloadActivity.java').exists()
assert 'TranslationDownloadStore.forget(getApplicationContext(),current.source,true)' in d
print('PASS: structural partial translation, chapter controls and cover integration')
