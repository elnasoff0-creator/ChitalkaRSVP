#!/usr/bin/env python3
"""Exercise the actual foreground-catch-up branch with a JVM viewport stub.
This is not an Android lifecycle or rendering test.
"""
from pathlib import Path
import subprocess, tempfile
root=Path(__file__).resolve().parents[1]
s=(root/'app/src/main/java/ru/reader/rsvp/ReaderActivity.java').read_text()
helpers=s.split('    private boolean awaitingTtsResumeFollow(){',1)[1].split('    private void refreshTtsPosition(){',1)[0]
helpers='    private boolean awaitingTtsResumeFollow(){'+helpers
refresh=s.split('    private void refreshTtsPosition(){',1)[1].split('    /** Keep the overlay icon',1)[0]
branch='        if(confirmed&&actual>=0&&actual<words.length){'+refresh.split('        if(confirmed&&actual>=0&&actual<words.length){',1)[1].split('        if(mode==TTS&&!ttsCurrentlyPlaying()',1)[0]
assert 'if(mode!=TTS||readerWasPaused)return;' in s.split('private void queueTtsUi(',1)[1].split('private void scheduleTtsUi',1)[0]
assert 'if(mode!=TTS||readerWasPaused||words.length==0)return;' in refresh
assert 'return (mode==TTS||mode==CURSOR)&&!readerWasPaused' in s and '(mode==TTS?ttsCurrentlyPlaying():playing&&cursorFollows())' in s
pause=s.split('protected void onPause(){',1)[1].split('protected void onDestroy()',1)[0]
assert pause.index('readerWasPaused=true;')<pause.index('cancelTtsUi();')
resume=s.split('protected void onResume(){',1)[1].split('protected void onPause()',1)[0]
assert resume.index('resumeTtsFollowEpoch=viewportNavigationEpoch;')>resume.index('readPreferences();')
assert resume.index('resumeTtsFollowEpoch=viewportNavigationEpoch;')<resume.index('scheduleTtsUi();')
assert 'positionReaderAtWord(index,epoch,0,false,false)' in helpers
assert 'smoothScroll' not in helpers
assert 'resumeTtsFollowEpoch=-1L;' in s.split('if(state==RecyclerView.SCROLL_STATE_DRAGGING){',1)[1].split('if(state==RecyclerView.SCROLL_STATE_IDLE)',1)[0]
code='''
public class ResumeTest {
 static final int TTS=3;
 int mode=TTS,index=10,selectionFrom=-1;
 long viewportNavigationEpoch=7,resumeTtsFollowEpoch=-1L;
 boolean readerWasPaused,followSuspended,userScrolling,selectionDragging,restoringScroll,visible=true;
 String[] words=new String[3000];
 Object layoutManager=new Object(),chunks=new Object();
 Viewport textList=new Viewport(); Controller ttsScrollController=new Controller();
 int jumps,normal,jumpedWord=-1; boolean smooth;
 static class Viewport {void stopScroll(){}}
 static class Controller {void cancel(String reason){}}
 static class ReaderDiagnosticLog {static boolean enabled(){return true;} static long generation(){return 1L;} static long diagnosticTime(){return System.nanoTime()/1000000L;}static void event(String a,String b){}}
 void positionReaderAtWord(int word,long epoch,int attempt,boolean reveal,boolean smoothFinish){
   if(epoch!=viewportNavigationEpoch)throw new AssertionError("stale jump");
   jumps++; jumpedWord=word; smooth=smoothFinish; visible=true; restoringScroll=false;
 }
 void refreshHighlight(int old){} void updateProgress(){} void updateChapterTitle(){} void saveLight(boolean force){}
 boolean isActiveWordVisible(){return visible;}
 void ensureWordVisible(boolean explicit){normal++;}
 void arm(){resumeTtsFollowEpoch=viewportNavigationEpoch;}
'''+helpers+'''\n void tick(boolean confirmed,int actual,boolean precisePosition){\n'''+branch+'''}
 static void yes(boolean condition,String name){if(!condition)throw new AssertionError(name);}
 public static void main(String[] args){
   ResumeTest a=new ResumeTest();a.arm();a.tick(true,1900,true);
   yes(a.jumps==1&&a.jumpedWord==1900&&!a.smooth&&a.normal==0,"direct catch-up, not frame-by-frame");
   a.tick(true,1901,true);yes(a.jumps==1&&a.normal==1,"ordinary follow resumes");
   a=new ResumeTest();a.arm();a.tick(false,-1,false);a.tick(true,-1,false);
   yes(a.jumps==0&&a.resumeTtsFollowEpoch>=0,"await confirmed audio");
   a.tick(true,10,false);yes(a.jumps==0&&a.resumeTtsFollowEpoch>=0,"same-word timing fallback does not consume");
   a.tick(true,100,false);a.tick(true,230,true);yes(a.jumps==2&&a.jumpedWord==230&&a.resumeTtsFollowEpoch<0,"align fallback then actual timing");
   a=new ResumeTest();a.arm();a.tick(true,10,true);yes(a.jumps==0&&a.resumeTtsFollowEpoch<0,"no jump when already visible and unchanged");
   a=new ResumeTest();a.arm();a.followSuspended=true;a.tick(true,150,true);yes(a.jumps==0&&a.normal==0,"manual browsing wins");
   a=new ResumeTest();a.arm();a.selectionFrom=1;a.tick(true,150,true);yes(a.jumps==0&&a.normal==0,"selection wins");
   a=new ResumeTest();a.arm();a.viewportNavigationEpoch++;a.tick(true,150,true);yes(a.jumps==0,"stale epoch cannot jump");
   a=new ResumeTest();a.arm();a.visible=false;a.tick(true,10,true);yes(a.jumps==1&&a.jumpedWord==10,"same word offscreen");
   a=new ResumeTest();a.arm();a.restoringScroll=true;a.tick(true,10,true);yes(a.jumps==1&&a.resumeTtsFollowEpoch<0,"pending old layout replaced by confirmed direct jump");
   System.out.println("PASS: foreground direct jump, confirmed timing, normal follow, manual selection, stale epoch and unchanged position (extracted Java branch, viewport stub)");
 }
}
'''
with tempfile.TemporaryDirectory() as t:
 p=Path(t)/'ResumeTest.java';p.write_text(code)
 subprocess.run(['javac','-encoding','UTF-8',str(p)],check=True)
 subprocess.run(['java','-cp',t,'ResumeTest'],check=True)
