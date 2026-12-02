#!/usr/bin/env python3
"""Structural integration checks. Real transaction/coverage logic is tested by
qa/test_tts_mapping_204.sh; this script does not claim Android/SAF execution."""
from pathlib import Path
root=Path(__file__).resolve().parents[1]
j=root/'app/src/main/java/ru/reader/rsvp'
def source(name):return (j/(name+'.java')).read_text()
s=source('EdgeStreamingService')
req=s.split('boolean requestTimingRepair(',1)[1].split('private void prepareClip(',1)[0]
assert 'read.repairRequired()' in req
assert 'read.coverage.expected.length!=clip.end-clip.start' in req
assert 'EdgeTimingRepair.attempted(file,stamp)' in req
assert 'serial!=timingRepairSerial' in req and 'generation!=DownloadOperationCoordinator.generation(id)' in req
assert 'EdgeSpeechQueue.REPAIR' in req and 'player.repairHasHeadroom()' in req
assert 'work(timingRepairIo,uri' in req
publish=s.split('private void publishTimingRepair(',1)[1].split('private void scheduleRepairedFragment(',1)[0]
assert publish.index('player.hasAudioKey(clip.key)')<publish.index('EdgeTimingRepair.publish(')
assert 'DownloadOperationCoordinator.tryEnterExclusive(id)' in publish
assert 'EdgeTimingRepair.reserve(audio)' in publish and 'timingRepairIo.execute' in publish
assert 'DownloadOperationCoordinator.leaveExclusive(id)' in publish
assert 'scheduleRepairedFragment(clip,audio)' in publish
scan=s.split('private void scheduleDictionaryScan(',1)[1].split('private void',1)[0]
assert 'if(old.isEmpty())uninitialized++;else changedKeys++' in scan
assert 'DICTIONARY_SCAN_BATCH' in scan and 'CLIP_STALE' not in scan
assert 'TIMING_SYNTHESIS_COMPLETE' in s and 'spoken_covered=' in s
reader=source('ReaderActivity')
for phrase in ['TIMING_COVERAGE','TIMING_MISSING_WORD','TIMING_INDEX_MAP_MISMATCH','HIGHLIGHT_SEPARATOR_SKIP','missing_timing=','timed=','grouped=','ignored=','structural_start=','cachedTimingRepairChecked','precisePosition&&restoringScroll']:
    assert phrase in reader,phrase
assert 'if(sentence>=clip.start)' in reader
assert 'if(!quality.expected(relative))continue;' in reader
sa=source('EdgeChapterArchive').split('static synchronized String publishTimingRepair(',1)[1].split('/** Read the durable manifest',1)[0]
for phrase in ['merged_archive_unchanged','key.equals(row.optString("key"))','row.optInt("start",-1)!=start','row.optInt("end",-1)!=end','checksum.equals(digest(saved))','digest(side).equals(digest(saved))','if(!manifestAttempted)','audioReferenced','wordsReferenced']:
    assert phrase in sa,phrase
assert sa.index('writeManifest(ctx,chapter,index)')<sa.index('folder.findFile(oldAudio)')
assert 'EdgeTimingRepair.discard(old)' in source('EdgeFullBookService')
assert 'EdgeTimingRepair.pending(target)&&!EdgeTimingRepair.recover(target)' in source('EdgeFullBookService')
assert 'EdgeTimingRepair.discard(new File(current.mp3Folder()' in source('EdgeChapterDownloadsActivity')
assert 'versionCode 21600' in (root/'app/build.gradle').read_text()
print('PASS: guarded targeted repair, cache scan accounting, lexical diagnostics, SAF manifest commit ordering (structural checks)')
