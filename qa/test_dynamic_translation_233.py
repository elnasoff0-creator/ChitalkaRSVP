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
assert 'versionCode 23400' in (r/'app/build.gradle').read_text()
assert 'edgeWindow(' in session and 'new java.util.ArrayList<>(sentences.subList(from,end))' in session
assert 'if(end<sentences.size()&&!result.isEmpty())result.remove(result.size()-1)' in session
assert 'new File(folder,"edge-ranges-v233")' in service
assert 'session.edgeWindow(options,layout,word)' in service
assert 'final boolean dynamic=cachedGroups==null&&layout.liveMode!=0&&readest.isEmpty()' in service
assert 'if(!dynamic&&cachedGroups==null)EdgeGroupIndexCache.write(' in service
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
