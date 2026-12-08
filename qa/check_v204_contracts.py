from pathlib import Path
import subprocess,tempfile
root=Path(__file__).resolve().parents[1]
j=root/'app/src/main/java/ru/reader/rsvp'
def read(n): return (j/(n+'.java')).read_text()
s=read('SettingsActivity');assert s.count('header("Кэш веб-страниц")')==1
assert 'header("Кэш веб-страниц")' in s.split('void drawOnlineSettings(){',1)[1]
reader=read('ReaderActivity')
for x in ('cachedTimingRevision','requestedLength','STALE_TIMING_REJECTED','SENTENCE_FIRST_WORD','HIGHLIGHT_APPLIED','initialSpeechCatchUp','ttsPlayer.playbackSpeed()','requestedBook.equals(docUri)'): assert x in reader,x
stream=read('EdgeStreamingService')
for x in ('playlistEpoch','AUDIO_RANGE_GAP_PREVENTED','eventEpoch!=playlistEpoch','WORD_BOUNDARY_RECEIVED'): assert x in stream,x
player=read('EdgePlaybackService')
for x in ('detachFailedCurrent()','tracks.clear();player.stop();player.clearMediaItems()'): assert x in player,x
local=read('AudioPlaybackService')
for x in ('LocalSynthesis snapshot=localSnapshots.get(id)','snapshot.speech','snapshot.file'): assert x in local,x
assert 'Подробная диагностика TTS' in read('ReaderLogActivity')
assert 'diagnostic_tts_detail' in read('ReaderDiagnosticLog')
assert 'versionCode 22600' in (root/'app/build.gradle').read_text()
a=player.index('    private void detachFailedCurrent(){');b=player.index('    /** Only called with fully assembled',a)
methods=player[a:b]
reset=player[player.index('    private void releasePrepared('):player.index('    private void removeRange(')]
methods=reset+methods
code='''import java.util.*;
public class FailedQueueTest {
 static class Buffer {void fail(java.io.IOException e){}}
 static class Prepared {int deleted;void delete(){deleted++;}}
 static class EdgePcmMemory {static int clears;static void clearUnused(){clears++;}}
 static class Track {String key; Buffer live; Prepared prepared; Track(String key,boolean streaming){this.key=key;live=streaming?new Buffer():null;}}
 ArrayList<Track> tracks=new ArrayList<>();
 int lastIndex=0;String notifiedEndKey="old",armedSeekKey="",playbackError="error";long armedSeekMs=0;
 boolean requestedPlay=true;Player player=new Player();void notifyState(){}
 static class Player {int index=0,stops=0,clears=0,removes=0; int getCurrentMediaItemIndex(){return index;}
 void stop(){stops++;}void clearMediaItems(){clears++;index=-1;}void removeMediaItem(int i){removes++;}}
'''+methods+'''
 public static void main(String[] args){
   FailedQueueTest x=new FailedQueueTest();x.tracks.add(new Track("failed",true));x.tracks.add(new Track("next",false));
   Prepared p=new Prepared();x.tracks.get(1).prepared=p;
   x.evictFailedLive("failed");
   if(p.deleted!=1||EdgePcmMemory.clears!=1)throw new AssertionError("prepared PCM not released");
   if(!x.requestedPlay||!x.tracks.isEmpty()||x.player.stops!=1||x.player.clears!=1||x.player.removes!=0)throw new AssertionError("failed current advanced to next");
   x=new FailedQueueTest();x.tracks.add(new Track("current",false));x.tracks.add(new Track("ahead",true));
   x.evictFailedLive("ahead");
   if(x.tracks.size()!=1||!x.tracks.get(0).key.equals("current")||x.player.removes!=1||x.player.stops!=0)throw new AssertionError("prefetch failure interrupted current");
   System.out.println("PASS: failed-current playlist detaches; failed ahead leaves current (JVM player double)");
 }
}'''
with tempfile.TemporaryDirectory() as d:
 p=Path(d)/'FailedQueueTest.java';p.write_text(code)
 subprocess.run(['javac','--release','17',str(p)],check=True)
 subprocess.run(['java','-cp',d,'FailedQueueTest'],check=True)
print('PASS: v204 structural contracts')
