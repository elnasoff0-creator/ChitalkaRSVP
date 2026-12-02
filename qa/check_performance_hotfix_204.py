#!/usr/bin/env python3
"""Structural contracts for the performance patch; runtime JVM checks live in
reader log, Edge priority, coordinator and timing tests. Android not simulated here."""
from pathlib import Path
j=Path('app/src/main/java/ru/reader/rsvp')
def source(n):return (j/(n+'.java')).read_text()
r=source('ReaderActivity')
refresh=r.split('private void refreshTtsPosition(){',1)[1].split('boolean active=ttsCurrentlyPlaying();',1)[0]
assert 'if(clip.file!=null)' in refresh and 'if(clip.ready())' not in refresh
assert 'now+750L' in refresh and 'timingLoadingKey.isEmpty()' in refresh
assert refresh.index('timingReader.execute(')<refresh.index('sidecar.length()')
assert 'serial!=timingProbeSerial' in refresh and 'requestedBook.equals(docUri)' in refresh
assert 'if(result==null)return;' in refresh and 'if(changed||requestedLength!=previousLength||requestedModified!=previousModified)' in refresh
assert 'SLOW_UI_TICK' in r and 'late_ms=' in r
s=source('EdgeStreamingService')
current=s.split('public Clip currentClip(){',1)[1].split('public String voice()',1)[0]
assert 'byStart.get(player.currentStartWord())' in current and 'for(Clip c:archive)' not in current
pub=s.split('private void publishTimingRepair(',1)[1].split('private void scheduleRepairedFragment(',1)[0]
assert pub.index('EdgeTimingRepair.reserve(audio)')<pub.index('timingRepairIo.execute(')<pub.index('DownloadOperationCoordinator.tryEnterExclusive(id)')<pub.index('EdgeTimingRepair.publish(')
assert 'if(exclusive)DownloadOperationCoordinator.leaveExclusive(id)' in pub and 'EdgeTimingRepair.release(audio)' in pub
assert 'player.hasAudioKey(clip.key)' in pub and 'nextRepairPublishProbe' in pub
assert 'EdgeTimingRepair.publishing(file)' in s and 'EdgeTimingRepair.publishing(file)' in source('EdgePlaybackService')
assert 'DEFERRED_LOW_BUFFER' in s and 'EdgeSpeechQueue.REPAIR' in s
assert 'player.getTotalBufferedDuration()>=8000L' in source('EdgePlaybackService')
assert 'Thread.sleep(interactiveListening?250L:90L)' in s
index=s.split('private void persistNow(){',1)[1].split('@Override public void onDestroy()',1)[0]
assert index.index('work(indexWriter,bookUri')<index.index('new JSONArray()')<index.index('row.file.isFile()')
assert 'progressTimings(clip,source)' in s
log=source('ReaderDiagnosticLog')
assert 'BATCH_SIZE=128' in log and 'FLUSH_MS=200L' in log
assert log.count('afterPending(()->{')==3
assert 'LOCAL INLINE GEOMETRY & ANCHORED MENUS' in log
print('PASS: background batched logging and timing probes, indexed lookup, exclusive repair publication, audio-first gating, background index serialization (structural)')
