"""Registry behavior on JVM; source wiring checks for Android UI and diagnostics."""
from pathlib import Path
import tempfile,subprocess
root=Path(__file__).resolve().parents[1]
src=root/'app/src/main/java/ru/reader/rsvp'
def read(n):return (src/(n+'.java')).read_text()
archive=read('EdgeChapterArchive');repo=read('DownloadsRepository');ui=read('DownloadActivity')
assert 'String identity=hash(BookUriMigration.legacy(ctx,uri));' in archive
assert 'identity.equals(index.optString("bookId"))' in archive
assert 'EdgeSavedBookRegistry.committed(ctx,uri,title,chapter' in archive
assert 'EdgeSavedBookRegistry.remember(c,uri,title,verified)' in archive
assert 'EDGE_REGISTRY_FALLBACK' in archive and 'stored.verified' in repo
assert 'chapterPercent' in repo and 'edgeChapterTotal(ctx,stored.uri)' in repo
assert ui.count('rows.clear();rows.addAll(next)')==1
assert 'oldIds.get(a).equals(newIds.get(b))' in ui
assert 'epoch!=filterGeneration' in ui and 'list.isComputingLayout()' in ui
assert 'Math.abs(dy)>slop&&Math.abs(dy)>=Math.abs(dx)' in ui
assert 'candidateId.equals(rowId(rows.get(position)))' in ui
assert 'stableRowIds.get(id)' in ui and 'updated.remove(existing)' in ui and 'confirmedEmptyRegistry' in archive
assert 'SCREEN_BACK' in ui and 'SCREEN_PAUSE' in ui
assert 'setDefaultUncaughtExceptionHandler' in read('ReaderDiagnosticLog')
assert 'prior.uncaughtException(thread,error)' in read('ReaderDiagnosticLog')
assert 'reactivateEdge' in read('DownloadArchiveStore')
assert 'versionCode 24400' in (root/'app/build.gradle').read_text()
STUBS={
'android/content/SharedPreferences.java':'''package android.content; import java.util.Map; public interface SharedPreferences{
 String getString(String k,String d);Map<String,?> getAll();Editor edit();interface Editor{Editor putString(String k,String v);Editor remove(String k);boolean commit();}}''',
'android/content/Context.java':'''package android.content; import java.util.*; public class Context{
 private final Map<String,Map<String,String>> all=new HashMap<>();
 public SharedPreferences getSharedPreferences(String name,int mode){Map<String,String> m=all.computeIfAbsent(name,k->new HashMap<>());
 return new SharedPreferences(){public String getString(String k,String d){return m.getOrDefault(k,d);}
 public Map<String,?> getAll(){return new HashMap<>(m);}public Editor edit(){return new Editor(){Map<String,String> staged=new HashMap<>();
 public Editor putString(String k,String v){staged.put(k,v);return this;}public Editor remove(String k){staged.put(k,null);return this;}
 public boolean commit(){staged.forEach((k,v)->{if(v==null)m.remove(k);else m.put(k,v);});return true;}};}};}}''',
'org/json/JSONObject.java':'''package org.json; import java.util.*; public class JSONObject{
 private static Map<String,Map<String,Object>> records=new HashMap<>();private static int count;private final Map<String,Object> data=new HashMap<>();
 public JSONObject(){}public JSONObject(String s){if(!records.containsKey(s))throw new IllegalArgumentException();data.putAll(records.get(s));}
 public JSONObject put(String k,Object v){data.put(k,v);return this;}public JSONObject getJSONObject(String k){return (JSONObject)data.get(k);}
 public Iterator<String> keys(){return data.keySet().iterator();}public long optLong(String k){return ((Number)data.get(k)).longValue();}
 public String optString(String k,String d){return (String)data.getOrDefault(k,d);}
 public String toString(){String id="json"+(++count);records.put(id,new HashMap<>(data));return id;}}''',
'ru/reader/rsvp/BookUriMigration.java':'''package ru.reader.rsvp;import android.content.Context;class BookUriMigration{
 static String legacy(Context c,String u){return u.equals("new-uri")?"old-uri":u;}}''',
'ru/reader/rsvp/ReaderDiagnosticLog.java':'''package ru.reader.rsvp;class ReaderDiagnosticLog{static boolean enabled(){return false;}static void event(String a,String b){}}''',
'ru/reader/rsvp/TestRegistry.java':'''package ru.reader.rsvp;import android.content.Context;import java.util.Map;
class TestRegistry{
 static void yes(boolean value){if(!value)throw new AssertionError();}
 public static void main(String[] args){Context c=new Context();
 EdgeSavedBookRegistry.committed(c,"old-uri","Book",34,1000);
 EdgeSavedBookRegistry.committed(c,"new-uri","Book renamed",35,2000);
 EdgeSavedBookRegistry.committed(c,"new-uri","Book renamed",35,3000);
 EdgeSavedBookRegistry.remember(c,"new-uri","Book renamed",Map.of(34,0L,36,4000L));
 var records=EdgeSavedBookRegistry.all(c);yes(records.size()==1);
 var r=records.get(0);yes(r.uri.equals("old-uri")&&r.title.equals("Book renamed")&&r.chapters.size()==3&&r.bytes()==8000);
 yes(EdgeSavedBookRegistry.contains(c,"new-uri"));
 EdgeSavedBookRegistry.removeChapter(c,"new-uri",34);yes(EdgeSavedBookRegistry.all(c).get(0).chapters.size()==2);
 EdgeSavedBookRegistry.removeBook(c,"new-uri");yes(EdgeSavedBookRegistry.all(c).isEmpty());
 EdgeSavedBookRegistry.committed(c,"new-uri","Book",1,100);yes(EdgeSavedBookRegistry.contains(c,"old-uri"));
 EdgeSavedBookRegistry.removeChapter(c,"old-uri",1);yes(!EdgeSavedBookRegistry.contains(c,"new-uri"));
 System.out.println("PASS: durable chapter registration, migrated identity, duplicate replacement, preserved bytes, explicit removal");}}'''
}
with tempfile.TemporaryDirectory() as t:
 p=Path(t)
 for name,code in STUBS.items():
  f=p/name;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(code)
 subprocess.run(['javac','--release','17','-d',t,str(src/'EdgeSavedBookRegistry.java'),*map(str,p.rglob('*.java'))],check=True)
 subprocess.run(['java','-cp',t,'ru.reader.rsvp.TestRegistry'],check=True)
print('PASS: archive lookup, unavailable SAF projection, single diff pipeline, touch direction, crash diagnostics')
