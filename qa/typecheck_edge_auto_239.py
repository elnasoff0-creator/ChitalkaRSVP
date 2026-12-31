from pathlib import Path
import tempfile,subprocess
root=Path(__file__).resolve().parents[1];src=root/'app/src/main/java/ru/reader/rsvp'
stubs={
'android/content/Context.java':'package android.content; public class Context {public Context getApplicationContext(){return this;} public SharedPreferences getSharedPreferences(String a,int b){return null;}}',
'android/content/SharedPreferences.java':'package android.content; public interface SharedPreferences {String getString(String a,String b);}',
'android/net/Uri.java':'package android.net; public class Uri {}',
'android/os/SystemClock.java':'package android.os; public class SystemClock {public static long elapsedRealtime(){return 0;}}',
'org/json/JSONObject.java':'package org.json; public class JSONObject {public JSONObject(){}public JSONObject(String s){}public String optString(String k){return "";}public int optInt(String k){return 0;}public int optInt(String k,int d){return d;}public String getString(String k){return "";}public JSONObject put(String k,Object v){return this;}}',
'org/json/JSONArray.java':'package org.json; public class JSONArray {public int length(){return 0;}public JSONObject getJSONObject(int n){return null;}public JSONArray put(Object o){return this;}}',
'ru/reader/rsvp/ArchiveStubs.java':'''package ru.reader.rsvp;
import java.io.*;import java.util.*;import android.content.*;import org.json.*;import java.util.function.*;
class ReaderDiagnosticLog{static boolean enabled(){return false;}static void event(String a,String b){}}
class DownloadOperationCoordinator{static long generation(String s){return 0;}static boolean blocked(String s){return false;}static Runnable task(String s,Runnable r){return r;}}
class EdgeBookStorage{static File booksRoot(Context c){return null;}}
class BookUriMigration{static String current(Context c,String u){return u;}}
class EdgeAudioManager{static boolean ready(File f){return false;}static ArrayList<EdgeOfflineIndex.Segment> segments(File f){return null;}static void invalidate(File f){}}
class EdgeOfflineIndex{static class Segment{int start;String key;}}
class EdgeCommitJournal{static ArrayList<JSONObject> rows(File f){return null;}}
class WebPageImporter{static boolean temporary(Context c,String u){return false;}}
class EdgeFolderPicker{static boolean available(Context c){return false;}static android.net.Uri selected(Context c){return null;}}
class UnifiedBookSession{static UnifiedBookSession cachedForArchive(Context c,String u){return null;} ArrayList<Integer> ttsWordPositions(){return null;}Book book;static class Book{String title,text;BookChapterIndex chapters;} ArrayList<SentenceChunks.Chunk> readestChapterGroups(EdgeSpeechTextTransform.Options o,int n){return null;}}
class BookChapterIndex{int size(){return 0;} Chapter get(int n){return null;}static class Chapter{int startChar;}}
class SentenceChunks{static int lowerBound(ArrayList<Integer> a,int b){return 0;}static class Chunk{int fromWord,toWord,toChar;String text;}}
class EdgeChapterArchive{static int chapterFor(BookChapterIndex t,ArrayList<Integer> s,int w){return 0;}static EdgeArchiveLayoutIndex layoutIndex(Context c,String uri){return null;}static boolean packedCurrent(Context c,String u,String t,int n,int r){return false;}static boolean packedSourceValid(File f,String t){return false;}static boolean restoreClip(Context c,String u,String t,File f,int n,String k,BooleanSupplier b){return false;}static int publishReadestIfMissing(Context c,String u,String t,File f,JSONArray a,BookChapterIndex b,ArrayList<Integer> s,int n){return 0;}static String publicationError(){return "";}}
class EdgeArchiveLayoutIndex{Map<Integer,Entry> entries(){return null;}static class Entry{boolean readest;int state;}}
class UnifiedReadingProgress{static int read(SharedPreferences p,String u,int i){return i;}}
class EdgeDictionaryStore{static EdgeDictionaryStore get(Context c){return null;}int revisionNumber(){return 0;}EdgeSpeechTextTransform.Options options(){return null;}}
class EdgeSpeechTextTransform{static class Options{int revision;Options withoutPauseRules(){return this;}Result apply(String s){return null;}}static class Result{String spoken;boolean skipSynthesis(){return false;}String cacheKey(String v,String r){return "";}String mapHash(){return "";}List<EdgeWordTimings.Word> aligned(List<EdgeWordTimings.Boundary> b){return null;}EdgeWordTimings.Coverage coverage(List<EdgeWordTimings.Word> w){return null;}void storeTimings(File f,List<EdgeWordTimings.Boundary> b){}}}
class EdgeWordTimings{static class Boundary{}static class Word{}static class Coverage{boolean complete(){return false;}}}
class EdgeReadestPolicy{static boolean decorative(String t){return false;}static int gapAfter(String raw,int to,String text,boolean end){return 0;}}
class EdgeTimingRepair{static boolean pending(File f){return false;}static boolean recover(File f){return false;}static boolean publishing(File f){return false;}static String stamp(File f,String m){return "";}static String prepare(File f,String t,EdgeSpeechTextTransform.Result s,byte[] b,List<EdgeWordTimings.Boundary> w){return "";}static boolean staged(File f){return false;}static boolean reserve(File f){return false;}static boolean publish(File f,String s){return false;}static void release(File f){}}
class EdgeReadestAudio{static void annotate(File f,JSONObject r,int gap){}}
class DownloadChangeBus{static void publish(String id){}}
class EdgeStreamingService{static boolean ownsBook(String u){return false;}}
class EdgeSpeechQueue{static final int REPAIR=3;static boolean interactivePlaybackActive(){return false;}}
class EdgeGenerationGuard{static boolean claim(String p){return false;}static void release(String p){}}
class EdgeTtsClient{interface Callback{void progress(int a,long b);void finished(byte[] a,int b,String c);default void finished(byte[] a,int b,String c,List<EdgeWordTimings.Boundary> d){finished(a,b,c);}}
static EdgeTtsClient synthesize(String t,String v,String r,int p,Callback c){return null;}void cancel(){}}
class EdgeSpeechFiles{static File saveMapped(File f,String k,String t,byte[] d,List<EdgeWordTimings.Boundary> b,List<EdgeWordTimings.Word> w,Consumer<File> c){return null;}}
'''
}
with tempfile.TemporaryDirectory() as tmp:
 t=Path(tmp)
 for n,data in stubs.items():
  f=t/n;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(data)
 subprocess.run(['javac','--release','17','-d',str(t),str(src/'EdgeAutoArchive.java'),*map(str,t.rglob('*.java'))],check=True)
print('PASS: EdgeAutoArchive actual Java semantic compilation against project API doubles')
