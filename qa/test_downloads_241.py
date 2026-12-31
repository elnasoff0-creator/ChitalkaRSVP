"""Pure progress model and wiring contracts (not Android rendering)."""
from pathlib import Path
import tempfile,subprocess
root=Path(__file__).resolve().parents[1]
src=root/'app/src/main/java/ru/reader/rsvp'
def read(n):return (src/(n+'.java')).read_text()
ui=read('DownloadActivity');repo=read('DownloadsRepository');manager=read('UnifiedDownloadManagerActivity')
listener=ui[ui.index('private final DownloadChangeBus.ProgressListener'):ui.index('private final Runnable pendingRunner')]
assert 'queueUpdate(event.id)' in listener and 'changed.status' not in listener and 'coveragePercent=' not in listener
assert 'schedulePending(500)' in ui and 'pendingPosted' in ui
assert 'updated.set(existing,item)' in ui and 'preserveDownloadOrder(lastAll,all)' in ui
assert 'cardMenu!=null&&!sameOrder' in ui and 'deferredRows' in ui
assert 'getChangePayload(int a,int b){return "card-update";}' in ui
assert 'if(row.item!=null&&row.item.id.equals(h.boundId))' in ui
assert 'staticSignature' not in ui and 'h.boundCover' in ui and 'item.cover.equals(h.boundCover)' in ui
assert 'h.progressBar.getProgress()!=value' in ui and 'h.progressBar.setWorking' in ui
assert 'withLatestMenuItem(item,current->' in ui and 'DownloadsRepository.loadExisting(getApplicationContext(),shown.id)' in ui
assert 'status.setMinLines(2)' in ui
assert 'DownloadsRepository.overallPercent(item)' in ui and 'DownloadsRepository.overallPercent(i)' in manager
assert 'saved.downloadedBytes=stored.bytes;' in repo and 'item.activeDetail=' in repo
assert 'saved.coveragePercent=complete?100:Math.min(99,chapterPercent);' in repo
assert 'Math.max(1,((EdgeFullBookStore.Task)row.source).total)' not in manager
assert 'if(row.percent==value||(!committed&&row.percent>=100))return;' in manager
assert 'versionCode 24100' in (root/'app/build.gradle').read_text()
with tempfile.TemporaryDirectory() as t:
 p=Path(t)/'Probe.java';p.write_text('''package ru.reader.rsvp;
 public class Probe{
 static void eq(int n,int expected){if(n!=expected)throw new AssertionError(n+" != "+expected);}
 public static void main(String[] args){
 eq(DownloadOverallProgress.percent(6,47),12);
 eq(DownloadOverallProgress.overall(false,true,12,900,1000),12);
 eq(DownloadOverallProgress.overall(false,true,12,3,4),12);
 eq(DownloadOverallProgress.overall(false,true,74,6,47),74);
 eq(DownloadOverallProgress.overall(false,false,74,6,47),12);
 eq(DownloadOverallProgress.overall(false,false,0,3,4),75);
 eq(DownloadOverallProgress.overall(false,true,100,100,100),99);
 eq(DownloadOverallProgress.overall(true,false,0,0,0),100);
 eq(DownloadOverallProgress.overall(false,false,0,1,0),0);
 eq(DownloadOverallProgress.overall(false,true,-1,0,0),0);
 eq(DownloadOverallProgress.percent(Integer.MAX_VALUE,Integer.MAX_VALUE),100);
 System.out.println("PASS: common denominator, chapter/fragment isolation, clamping, unknown and durable completion");
 }}''')
 subprocess.run(['javac','--release','17','-d',t,str(src/'DownloadOverallProgress.java'),str(p)],check=True)
 subprocess.run(['java','-cp',t,'ru.reader.rsvp.Probe'],check=True)
print('PASS: stable cards, payload binding, menu retention and fresh actions, coalescing and shared header')
