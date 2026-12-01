#!/usr/bin/env python3
"""v211 source integration and isolated Java metadata-cache behaviour."""
from pathlib import Path
import subprocess, tempfile
root=Path(__file__).resolve().parents[1]
src=root/'app/src/main/java/ru/reader/rsvp'
def source(name): return (src/(name+'.java')).read_text()
log=source('ReaderDiagnosticLog'); player=source('AudioPlayerActivity'); service=source('AudioPlaybackService'); reader=source('ReaderActivity'); comic=source('ComicReaderActivity'); session=source('UnifiedBookSession'); art=source('AudioArtworkCache'); library=source('ComicLibrary'); manga=source('MangaLibStorage')
assert 'if(!enabled)return;' in log and 'batchEpoch==epoch' in log and 'pending.clear()' in log
assert 'getBoolean("developer_unlocked",false)' in log
assert 'title.setLines(2)' in player and 'overallTime.setLines(2)' in player and 'FIRST_PREDRAW' in player
assert 'AudioArtworkCache.request' in player and 'cancelAudioCover()' in player and '16*1024*1024' in art
assert 'MediaFactsCache' in service and 'durationGeneration' in service and 'durationTask.cancel(true)' in service
assert 'reader-open' in reader and 'preparedBookmarks=ReaderBookmarks.list' in reader
assert 'shellAwaitingBook&&sceneRoot!=null)buildReaderContent()' in reader
assert 'private void applyReaderAppearance()' in reader and 'chunkAdapter.notifyDataSetChanged()' in reader
assert 'private volatile SpeechIndexes speech' in session and 'if(speech==null)speech=new SpeechIndexes' in session
assert 'MediaFactsCache' in comic and 'reusePreparedAssets' in comic and 'chapterWorker.interrupt()' in comic
assert 'indexCounts(getApplicationContext(),snapshot,discovered)' in comic
assert 'checkInterrupted()' in library and 'READ_ARCHIVE_LOCK.lockInterruptibly()' in manga
print('PASS: v211 diagnostic gating, audio geometry/cache/cancellation, reader shell and lazy TTS, comic reuse and archive cancellation (source contracts)')
files={
'android/content/SharedPreferences.java':'''package android.content; import java.util.*; public class SharedPreferences { final Map<String,String> m=new HashMap<>(); public String getString(String k,String d){return m.getOrDefault(k,d);} public Map<String,?> getAll(){return new HashMap<>(m);} public Editor edit(){return new Editor();} public class Editor {final Map<String,String> updates=new HashMap<>();public Editor putString(String k,String v){updates.put(k,v);return this;}public Editor remove(String k){updates.put(k,null);return this;}public void apply(){updates.forEach((k,v)->{if(v==null)m.remove(k);else m.put(k,v);});}}}''',
'android/content/Context.java':'''package android.content; public class Context { final SharedPreferences p=new SharedPreferences(); public SharedPreferences getSharedPreferences(String k,int mode){return p;} public ContentResolver getContentResolver(){return new ContentResolver();}}''',
'android/content/ContentResolver.java':'''package android.content; public class ContentResolver {public android.database.Cursor query(android.net.Uri u,String[] p,String a,String[] b,String s){return null;}}''',
'android/database/Cursor.java':'''package android.database; public interface Cursor extends AutoCloseable {boolean moveToFirst();boolean isNull(int n);long getLong(int n);void close();}''',
'android/provider/DocumentsContract.java':'''package android.provider; public class DocumentsContract { public static class Document {public static final String COLUMN_SIZE="_size",COLUMN_LAST_MODIFIED="last_modified";}}''',
'android/net/Uri.java':'''package android.net; public class Uri {final java.net.URI u;Uri(java.net.URI v){u=v;} public static Uri fromFile(java.io.File f){return new Uri(f.toURI());}public String getScheme(){return u.getScheme();}public String getPath(){return u.getPath();}public String toString(){return u.toString();}}''',
'ru/reader/rsvp/TestFacts211.java':'''package ru.reader.rsvp; import android.content.*; import android.net.*; import java.io.*;import java.nio.file.*;public class TestFacts211 {static void yes(boolean b){if(!b)throw new AssertionError();}public static void main(String[] args)throws Exception{Context c=new Context();File f=File.createTempFile("facts211",".tmp");try{Files.write(f.toPath(),new byte[]{1,2,3});Uri u=Uri.fromFile(f);String r=MediaFactsCache.revision(c,u);yes(!r.isEmpty());try(MediaFactsCache m=new MediaFactsCache(c)){yes(m.get("duration",u.toString(),r)==null);m.put("duration",u.toString(),r,3600,0);m.put("image",u.toString(),r,640,960);m.put("duration","invalid","",12,0);}try(MediaFactsCache m=new MediaFactsCache(c)){yes(m.get("duration",u.toString(),r)[0]==3600);yes(m.get("image",u.toString(),r)[1]==960);yes(m.get("duration","invalid","")==null);Files.write(f.toPath(),new byte[]{1,2,3,4});String changed=MediaFactsCache.revision(c,u);yes(!changed.equals(r));yes(m.get("duration",u.toString(),changed)==null);m.put("duration",u.toString(),changed,7200,0);}try(MediaFactsCache m=new MediaFactsCache(c)){yes(m.get("duration",u.toString(),MediaFactsCache.revision(c,u))[0]==7200);}}finally{f.delete();}System.out.println("PASS: actual MediaFactsCache persists independent facts, rejects unknown and changed revisions, refreshes values");}}'''
}
with tempfile.TemporaryDirectory() as td:
 p=Path(td)
 for name,body in files.items():
  f=p/name;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(body)
 subprocess.run(['javac','-encoding','UTF-8','-d',str(p),*[str(p/n) for n in files],str(src/'MediaFactsCache.java')],check=True)
 subprocess.run(['java','-cp',str(p),'ru.reader.rsvp.TestFacts211'],check=True)
