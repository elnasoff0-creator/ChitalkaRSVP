from pathlib import Path
import tempfile,subprocess
root=Path(__file__).resolve().parents[1]
src=root/'app/src/main/java/ru/reader/rsvp'
def read(n):return (src/(n+'.java')).read_text()
with tempfile.TemporaryDirectory() as t:
 p=Path(t)/'StallTest.java';p.write_text('''package ru.reader.rsvp;
 public class StallTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  EdgePlaybackStallGuard g=new EdgePlaybackStallGuard();
  check(!g.observe("book|1","a",0,100,false,0));
  check(!g.observe("book|1","a",0,100,false,12499));
  check(g.observe("book|1","a",0,100,false,12500));
  check(!g.observe("book|1","a",0,100,false,50000));
  check(!g.observe("book|1","b",0,100,false,60000));
  check(!g.observe("book|1","b",0,100,false,80000));
  check(!g.observe("book|1","b",2500,100,true,82500));
  check(!g.observe("book|1","b",5000,100,true,85000));
  check(g.observe("book|1","b",5000,100,false,97500));
  g.suspend();check(!g.observe("book|1","b",5000,100,false,130000));
  check(!g.observe("book|1","b",5000,100,false,150000));
  check(!g.observe("book|2","b",0,0,false,160000));
  check(!g.observe("book|2","b",0,100,false,172000));
  check(!g.observe("book|2","b",0,100,false,184499));
  check(g.observe("book|2","b",0,100,false,184500));
 }
}''')
 subprocess.run(['javac','--release','17','-d',t,str(src/'EdgePlaybackStallGuard.java'),str(p)],check=True)
 subprocess.run(['java','-cp',t,'ru.reader.rsvp.StallTest'],check=True)
r=read('DownloadsRepository');a=read('EdgeChapterArchive');u=read('DownloadActivity');b=read('EdgeSavedFilesBrowser');tabs=read('BrowserTabs');s=read('EdgeStreamingService');play=read('EdgePlaybackService')
assert 'if(!local)return null' in r and 'hasActualEdgeAudio(audio)' in r and 'edgePending(full.status)' in r
assert 'all.add(0,live)' not in u and 'updated.remove(existing)' in u
assert 'confirmedEmptyRegistry(ctx,records,result)' in a and 'archiveHasAudio(ctx,folder.uri)' in a and 'EDGE_EMPTY_HIDDEN' in a
assert 'cursor.getExtras().getBoolean("loading",false)' in a
assert 'pathPanel.setVisibility(View.GONE)' in b and 'this::togglePath' in b
assert b.index('bookRow.addView(pathToggle')<b.index('bookRow.addView(book,')
assert b.index('root.addView(bookRow')<b.index('root.addView(pathPanel,pathParams)')<b.index('root.addView(tabs')
assert 'pathPanel.setBackground(panel(false))' in b and 'content.addView(pathPanel)' not in b
assert 'View.MeasureSpec.makeMeasureSpec(viewport[0],View.MeasureSpec.EXACTLY)' in tabs
assert 'recoverStalledPlayback();' in s and 'EdgeSpeechQueue.remainingMs()>0' in s and 'setAnchor(word,true,true)' in s
assert 'if(!recovery){selectionSerial++' in s and 'PLAYER","STALL_WATCHDOG' in s
assert 'requestedPlay&&player!=null&&!pausedForTelephone' in play
print('PASS: bounded watchdog, stream progress, pause, manual selection; download existence and file-browser wiring')
