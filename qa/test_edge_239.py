"""Release regression checks. Actual journal and offline index run on JVM with a
minimal JSON API double. Other checks validate the Android wiring, not a device."""
from pathlib import Path
import tempfile, subprocess
root=Path(__file__).resolve().parents[1]
src=root/'app/src/main/java/ru/reader/rsvp'
def read(n):return (src/(n+'.java')).read_text()
s=read('EdgeStreamingService');a=read('EdgeAutoArchive');r=read('ReaderActivity');p=read('EdgePlaybackService');d=read('DownloadsRepository');c=read('EdgeChapterArchive');ui=read('DownloadActivity')
assert 'EdgeCommitJournal.record(job.folder' in s and 'DownloadChangeBus.publish("edge:"+job.bookId)' in s
assert 'EdgeAutoArchive.changed(getApplicationContext(),job.bookId' in s
assert 'readestChapterGroups(options,chapter)' in a and 'sentenceParts' not in a
assert 'retry(one,30)' in a and 'WAIT_MISSING' in a and 'committed.contains(key)' in a
assert 'recoverAtLaunch' in read('MainActivity') and 'cachedForArchive' in a
assert 'included.contains(uri))continue;' in d and 'if(item!=null){included.add(uri);all.add(item);}' in d
assert 'loadExisting(getApplicationContext(),id)' in ui and 'if(changed==null){queueUpdate(event.id);return;}' in ui
assert 'CHAPTER_SCAN_FAILED' in c and 'BOOK_SCAN_FAILED' in c
assert 'ACTION_PLAY_REQUEST' in s and 'deliverPlaybackRequest();' in s and 'EXTRA_AUTOPLAY' in s
assert 'ReaderTtsController.requestEdgePlay(this,docUri,index)' in r and 'startForegroundService(intent)' in read('ReaderTtsController')
assert 'waitingForCommand' in p and 'WAKE_MODE_NETWORK' in p
assert 'BACK requested=' in r and 'FOCUS_INTERRUPTION' in p
assert 'versionCode 24000' in (root/'app/build.gradle').read_text()
# Minimal JSON implementation only for flat journal records; malformed tails are rejected.
stubs={
'org/json/JSONObject.java':r'''package org.json; import java.util.*; public class JSONObject {
Map<String,Object> m=new LinkedHashMap<>(); public JSONObject(){} public JSONObject(String s){
 if(!s.startsWith("{")||!s.endsWith("}"))throw new IllegalArgumentException();
 for(String e:s.substring(1,s.length()-1).split(",")){String[] x=e.split(":",2);if(x.length!=2)throw new IllegalArgumentException();m.put(x[0].replace("\"",""),x[1].replace("\"",""));}
} public JSONObject put(String k,Object v){m.put(k,v);return this;} public String optString(String k,String d){return m.containsKey(k)?m.get(k).toString():d;}
public int optInt(String k,int d){try{return Integer.parseInt(optString(k,""));}catch(Exception e){return d;}}
public String toString(){StringJoiner j=new StringJoiner(",","{","}");for(var e:m.entrySet())j.add("\""+e.getKey()+"\":\""+e.getValue()+"\"");return j.toString();}}''',
'org/json/JSONArray.java':'package org.json; public class JSONArray { public JSONArray(){} public JSONArray(String s){} public int length(){return 0;} public JSONObject optJSONObject(int i){return null;} }',
'ru/reader/rsvp/ReaderDiagnosticLog.java':'package ru.reader.rsvp; class ReaderDiagnosticLog {static boolean enabled(){return false;}static void event(String a,String b){}}',
'ru/reader/rsvp/EdgeAudioManager.java':'package ru.reader.rsvp; class EdgeAudioManager {static boolean ready(java.io.File f){return f.isFile()&&f.length()>1500;}}',
'ru/reader/rsvp/Test239.java':'''package ru.reader.rsvp;import java.io.*;import java.nio.file.*;public class Test239{
public static void main(String[] args)throws Exception{File dir=Files.createTempDirectory("edge239").toFile();String a="a".repeat(64),b="b".repeat(64);
Files.write(new File(dir,a+".mp3").toPath(),new byte[2000]);EdgeCommitJournal.record(dir,0,3,a);
try(FileOutputStream out=new FileOutputStream(new File(dir,"committed_clips.log"),true)){out.write("{broken".getBytes());}
Files.write(new File(dir,b+".mp3").toPath(),new byte[3000]);EdgeCommitJournal.record(dir,3,7,b);
EdgeCommitJournal.record(dir,3,7,b);
var rows=EdgeOfflineIndex.readySegments(dir);if(rows.size()!=2)throw new AssertionError(rows.size());
var stats=EdgeOfflineIndex.stats(rows,0,7);if(!stats.complete()||stats.bytes!=5000)throw new AssertionError();
new File(dir,a+".mp3").delete();if(EdgeOfflineIndex.readySegments(dir).size()!=1)throw new AssertionError();
System.out.println("PASS: committed index survives truncated journal + duplicate and ignores removed audio");}}'''
}
with tempfile.TemporaryDirectory() as tmp:
    t=Path(tmp)
    for n,v in stubs.items():
        f=t/n;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(v)
    subprocess.run(['javac','--release','17','-d',str(t),str(src/'EdgeCommitJournal.java'),str(src/'EdgeOfflineIndex.java'),*map(str,t.rglob('*.java'))],check=True)
    subprocess.run(['java','-cp',str(t),'ru.reader.rsvp.Test239'],check=True)
print('PASS: independent archive recovery, event routing, and service-owned Play contracts')
