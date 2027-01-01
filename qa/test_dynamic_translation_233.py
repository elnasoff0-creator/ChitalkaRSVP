#!/usr/bin/env python3
"""v233 checks on actual source contracts and version: dynamic ranges, translated TOC.
Does not replace an Android device test or complete Gradle compilation.
"""
from pathlib import Path
r=Path(__file__).resolve().parents[1]
p=r/'app/src/main/java/ru/reader/rsvp'
read=lambda name:(p/name).read_text(encoding='utf-8')
service=read('EdgeStreamingService.java')
session=read('UnifiedBookSession.java')
translated=read('TranslatedBookSession.java')
links=read('TranslationLinks.java')
reader=read('ReaderActivity.java')
assert 'versionCode 24400' in (r/'app/build.gradle').read_text()
assert 'edgeWindow(' in session and 'index.atWordRange(next.toWord)' in session
assert 'result.remove(result.size()-1)' in session
assert 'new File(folder,"edge-ranges-v236")' in service
assert 'session.edgeWindow(options,layout,word,readest)' in service
assert 'final boolean dynamic=layout.liveMode!=0||readest.size()==chapterCount' in service
assert 'if(!dynamic&&cachedGroups==null)work(indexWriter,' in service
assert 'session.edgeGroups(groupingOptions,layout)' in service  # legacy layouts remain supported
assert 'if(rangeEnabled&&selected){rangePriorityEpoch++;rangePending.clear();}' in service
assert 'requestEdgeRange(current.end,false)' in service
assert 'void warmViewport(int word)' in service
assert 'ttsStreamer.warmViewport(viewportWord)' in reader
assert 'rangeSession=null' in service  # invalidate on opening another book
assert 'addEdgeRange(ready)' in service and 'Clip clip=newClip(part)' in service
assert 'doc.body().appendElement("section").addClass("ranobe-chapter")' in translated
assert 'loaded.chapters.size()!=expectedChapters' in translated
assert '.put("unified",!chapterOnly)' in translated
assert 'TranslationLinks.publishUnified(c,uri,metadata,loaded)' in translated
assert 'static synchronized void publishUnified' in links
assert 'e.meta.optBoolean("unified",false)' in links
assert 'Открыть переведённую книгу' in reader
print('PASS: v233 bounded Edge windows, seek/scroll/next prioritization, old layouts, translated chapters and library')
