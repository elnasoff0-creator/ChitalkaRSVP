from pathlib import Path
r=Path(__file__).resolve().parents[1]
src=r/'app/src/main/java/ru/reader/rsvp'
read=lambda f:(src/f).read_text()
reader=read('ReaderActivity.java')
session=read('UnifiedBookSession.java')
service=read('EdgeStreamingService.java')
assert 'final boolean initialSpeech=mode==TTS&&ttsLocal' in reader
assert 'if(next==TTS&&ttsLocal&&bookSession!=null&&!bookSession.speechReady())' in reader
assert 'reader-speech-index' not in reader
assert 'SentenceIndex.lazy(book.text,ttsWordPositions())' in session
window=session.split('java.util.ArrayList<SentenceChunks.Chunk> edgeWindow(',1)[1].split('private volatile ReaderTextReanchor',1)[0]
assert 'speechSegments()' not in window and 'following>=21' in window
assert 'layout.liveMode!=0||readest.size()==chapterCount' in service
assert 'dynamic?null:' in service
assert 'session.edgeWindow(groupingOptions,layout,opening,readest)' in service
assert 'session.readestChapterGroups(options,chapter)' in read('EdgeAutoArchive.java')
restore=service.split('private boolean lazyRestore(',1)[1].split('private long readyAudioMs(',1)[0]
assert restore.count('continueAfterRestore();')==2
assert restore.count('lazyCommitPermits.get(identity)!=commitAllowed')==2
resume=service.split('private void continueAfterRestore()',1)[1].split('private boolean lazyRestore',1)[0]
assert 'player.playRequested())pump()' in resume and 'warmCurrent();if(active)pump();' in resume
assert 'waiting.request.promoteToPlay()' in service
assert 'if(liveFor(target)!=null)return;' in service
print('PASS: source contracts for lazy Readest startup, local-only full indexing, disk range cache, cache-hit/miss/timeout resume and one warm request')
