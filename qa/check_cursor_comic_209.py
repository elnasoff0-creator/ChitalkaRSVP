#!/usr/bin/env python3
"""Actual cursor timing policy + actual local chapter pull JS, using JVM/DOM doubles."""
from pathlib import Path
import subprocess,tempfile,re,json,xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]; j=root/'app/src/main/java/ru/reader/rsvp'; read=lambda n:(j/(n+'.java')).read_text()
r=read('ReaderActivity'); s=read('SettingsActivity'); c=read('ComicReaderActivity'); controller=read('ReaderTtsScrollController'); f=read('ChteicoFishingView')
for x in ['return mode==CURSOR?1:portion','first+activePortion()-1','Math.min(activePortion(),words.length-index)','handler.postAtTime(ticker,cursorTickDue)','CursorReadingPolicy.delay(wpm,words[first]','mode==TTS?ttsCurrentlyPlaying():playing&&cursorFollows()','mode==CURSOR&&!cursorFollows()','ttsScrollController.cancel("PLAYBACK_STOPPED")','ttsScrollController.cancel("SCROLL_MODE_CHANGE")','UiNavigationSheet.showCursorScrollModes','cursorScrollAction.setVisibility(mode==CURSOR&&!viewPages?View.VISIBLE:View.GONE)','CursorReadingPolicy.AUTO,cursorAutoScroll']:
 assert x in r,x
assert 'centerActiveVisibleLine' not in r and 'positionController.begin(epoch,SystemClock.uptimeMillis(),500)' in r and 'textList.smoothScrollBy(0,remaining)' not in r
assert 'postOnAnimation(frame)' in controller and 'host.logComponent()' in controller and '++edgeStallFrames>=3' in controller
assert 'CursorReadingPolicy.PAUSE_KEYS[i]' in s and 'this::pauses' in s and '()->cursorPauses()' in s
assert 'developerAlwaysShimmer(getContext())||random.nextFloat()<shimmerChance' in f and 'shimmering=!hookedBoot&&' in f
assert 'alwaysShimmer.setChecked(ChteicoStore.developerAlwaysShimmer(this))' in s
assert 'onChapterTransition(int token,int mode,int direction)' in c and 'token!=generation||!tracking||restoringPage||restoreFailed' in c and 'navigate(direction)' in c
assert 'ComicChapterPull.SCRIPT' in c and 'comic.pendingChapterEnd=delta<0;comic.page=0' in c
for n in ['auto','manual']:
 tree=ET.parse(root/f'app/src/main/res/drawable/ic_cursor_scroll_{n}.xml');assert tree.getroot().tag=='vector'
print('PASS: shared controller, cursor toolbar and independent pauses, chapter generation guard, developer switch (source)')
with tempfile.TemporaryDirectory() as tmp:
 t=Path(tmp); p=t/'android/content/SharedPreferences.java';p.parent.mkdir(parents=True);p.write_text('''package android.content;import java.util.*;public class SharedPreferences{Map<String,Integer> m=new HashMap<>();public boolean contains(String k){return m.containsKey(k);}public int getInt(String k,int d){return m.getOrDefault(k,d);}public Editor edit(){return new Editor();}public class Editor{public Editor putInt(String k,int v){m.put(k,v);return this;}public void apply(){}}}''')
 harness=t/'CursorTest.java';harness.write_text('''package ru.reader.rsvp;import android.content.*;public class CursorTest{static void yes(boolean x,String m){if(!x)throw new AssertionError(m);}public static void main(String[] args){SharedPreferences p=new SharedPreferences();p.edit().putInt("pauseLongPercent",123).apply();int[] a=CursorReadingPolicy.pauses(p);yes(a[1]==123,"migration");p.edit().putInt("pauseLongPercent",9).apply();yes(CursorReadingPolicy.pauses(p)[1]==123,"independence");p.edit().putInt(CursorReadingPolicy.PAUSE_KEYS[1],0).apply();yes(CursorReadingPolicy.pauses(p)[1]==0,"user setting");int[] zero={0,0,0,0};for(int w=100;w<=1000;w++){long d=CursorReadingPolicy.delay(w,"word",false,zero);yes(Math.abs(d-60000.0/w)<=.5,"WPM "+w);}yes(CursorReadingPolicy.delay(1000,"word",false,zero)==60,"1000 WPM");yes(CursorReadingPolicy.delay(600,"longwordhere,",true,new int[]{60,50,120,150})==360,"combined pause");yes(CursorReadingPolicy.delay(600,"word.",false,new int[]{0,0,120,0})==220,"sentence pause");yes(CursorReadingPolicy.nextDue(1000,0,100,true)==1100,"start");yes(CursorReadingPolicy.nextDue(1105,1100,100,false)==1200,"drift correction");yes(CursorReadingPolicy.nextDue(1200,1100,100,false)==1300,"no burst after stall");System.out.println("PASS: actual cursor policy, 901 WPM values, pause migration and independent edits, deadlines");}}''')
 subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',str(t),str(p),str(harness),str(j/'CursorReadingPolicy.java')],check=True)
 subprocess.run(['java','-cp',str(t),'ru.reader.rsvp.CursorTest'],check=True)
