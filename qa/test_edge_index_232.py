#!/usr/bin/env python3
"""Compile and exercise the real binary Edge grouping cache with a minimal AtomicFile double."""
from pathlib import Path
import subprocess, tempfile
r=Path(__file__).resolve().parents[1]
src=r/'app/src/main/java/ru/reader/rsvp'
with tempfile.TemporaryDirectory() as td:
 p=Path(td)
 files={
 'android/util/AtomicFile.java':'''package android.util;import java.io.*;
 public class AtomicFile{final File file;public AtomicFile(File f){file=f;}
 public FileInputStream openRead()throws IOException{return new FileInputStream(file);}
 public FileOutputStream startWrite()throws IOException{return new FileOutputStream(file);}
 public void finishWrite(FileOutputStream s)throws IOException{s.close();}
 public void failWrite(FileOutputStream s){try{s.close();}catch(Exception ignored){}}
 }''',
 'ru/reader/rsvp/Stubs.java':'''package ru.reader.rsvp;import java.util.*;
 class UnifiedBookSession{String revision="rev";String contentHash(){return "hash";}}
 class EdgeSpeechTextTransform{static class Options{String fingerprint(){return "dictionary-revision";}}}
 class EdgeSpeechLayout{int first=1,normal=300,liveMode=1;boolean legacyParagraphs=false;}
 class SentenceChunks{static class Chunk{final int fromChar,toChar,fromWord,toWord;final String text;
 Chunk(int a,int b,int c,int d,String s){fromChar=a;toChar=b;fromWord=c;toWord=d;text=s;}}}
 ''',
 'ru/reader/rsvp/Test232.java':'''package ru.reader.rsvp;import java.util.*;import java.io.*;
 public class Test232{static void ok(boolean b,String m){if(!b)throw new AssertionError(m);}
 public static void main(String[] args)throws Exception{
 File dir=new File(args[0]);String text="One two. Three four.";
 String key=EdgeGroupIndexCache.signature(new UnifiedBookSession(),new EdgeSpeechTextTransform.Options(),new EdgeSpeechLayout(),Set.of(1,2),1);
 ArrayList<SentenceChunks.Chunk> input=new ArrayList<>();
 input.add(new SentenceChunks.Chunk(0,8,0,2,text.substring(0,8)));
 input.add(new SentenceChunks.Chunk(9,20,2,4,text.substring(9,20)));
 ok(EdgeGroupIndexCache.read(dir,key,text,4)==null,"miss on new book");
 ok(EdgeGroupIndexCache.write(dir,key,text,input),"atomic write");
 ArrayList<SentenceChunks.Chunk> result=EdgeGroupIndexCache.read(dir,key,text,4);
 ok(result!=null&&result.size()==2&&result.get(1).text.equals("Three four."),"restored exact source text");
 ok(EdgeGroupIndexCache.read(dir,key+"changed",text,4)==null,"dictionary invalidation");
 ok(EdgeGroupIndexCache.read(dir,key,text+"!",4)==null,"changed book length");
 ok(EdgeGroupIndexCache.read(dir,key,text,3)==null,"word bounds verification");
 try(RandomAccessFile corrupted=new RandomAccessFile(new File(dir,"edge-groups-index-v232.bin"),"rw")){corrupted.setLength(8);}
 ok(EdgeGroupIndexCache.read(dir,key,text,4)==null,"truncated index must rebuild");
 System.out.println("PASS: 7 Edge disk-index cache behaviors");}}
 '''}
 for name,value in files.items():
  f=p/name;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(value)
 subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',str(p/'classes'),
                 *map(str,p.rglob('*.java')),str(src/'EdgeGroupIndexCache.java')],check=True)
 d=p/'store';d.mkdir()
 subprocess.run(['java','-cp',str(p/'classes'),'ru.reader.rsvp.Test232',str(d)],check=True)
activity=(src/'AudioPlayerActivity.java').read_text()
assert 'root.setPadding(dp(12),dp(6),dp(12),dp(10));' in activity
assert 'SafeSystemBars.matchBackground(this,BACKGROUND)' in activity
service=(src/'EdgeStreamingService.java').read_text()
assert 'session.startupEdgeGroups(' in service and 'EdgeGroupIndexCache.read(' in service
assert 'EdgeGroupIndexCache.write(' in service and 'INDEX_CACHE_HIT' in service
assert 'Edge TTS: подготовка текста' in service
print('PASS: startup, player insets and status integration checks')
