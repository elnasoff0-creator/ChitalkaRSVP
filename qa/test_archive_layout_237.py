from pathlib import Path
import tempfile, subprocess
r=Path(__file__).resolve().parents[1]
src=r/'app/src/main/java/ru/reader/rsvp'
service=(src/'EdgeStreamingService.java').read_text()
archive=(src/'EdgeChapterArchive.java').read_text()
opening=service.split('long archiveStarted=',1)[1].split('final String groupSignature',1)[0]
assert 'EdgeChapterArchive.snapshot(' not in service
assert 'layoutIndex(this,requested).entries()' in opening
assert 'if(!localOpening&&loadGeneration==bookLoadGeneration)' in opening
assert 'probe.get(160,java.util.concurrent.TimeUnit.MILLISECONDS)' in opening
assert 'EdgeAudioManager.ready(new File(dir,key+".mp3"))' in opening
assert 'work(archiveScan,uri,' in service and 'main.postDelayed(()->refreshArchiveLayout(generation),1000L)' in service
assert 'main.postDelayed(()->refreshArchiveLayout(loadGeneration),12000L)' in service
refresh=archive.split('static void refreshLayout(',1)[1].split('private EdgeChapterArchive()',1)[0]
assert 'fragmentsPresent(' not in refresh and 'mergedPresent(' not in refresh
assert 'old.unchanged(' in refresh and 'store.update(number,old,next)' in refresh
pub=archive.split('static synchronized int publishReadestIfMissing(',1)[1].split('/** Read-only',1)[0]
assert 'chapterPresent(c,uri,title,number)' in pub and 'snapshot(' not in pub
lazy=archive.split('private static LazyChapter lazyChapter(',1)[1].split('private static final java.util.function.BooleanSupplier ALWAYS_RESTORE',1)[0]
assert 'chapterNumber(dir.name)!=chapterNumber' in lazy and 'members(ctx,clips.uri)' in lazy
assert 'invalidate();layoutIndex(ctx,uri).remove(chapter)' in archive
assert 'invalidate();layoutIndex(ctx,uri).clear()' in archive
stubs={
'android/net/Uri.java':'package android.net; public class Uri {String v; public Uri(String v){this.v=v;} public String toString(){return v;}}',
'android/content/SharedPreferences.java':'''package android.content; import java.util.Map; public interface SharedPreferences {Map<String,?> getAll(); String getString(String k,String d); Editor edit(); interface Editor {Editor putString(String k,String v); Editor remove(String k); Editor clear(); void apply();}}''',
'android/content/Context.java':'''package android.content; import java.util.*;
public class Context {
public static final int MODE_PRIVATE=0;
static Map<String,Pref> disk=new HashMap<>();
public SharedPreferences getSharedPreferences(String k,int m){return disk.computeIfAbsent(k,n->new Pref());}
static class Pref implements SharedPreferences {
Map<String,String> values=new HashMap<>();
public Map<String,?> getAll(){return new HashMap<>(values);}
public String getString(String k,String d){return values.getOrDefault(k,d);}
public Editor edit(){return new Editor(){Map<String,String> edits=new HashMap<>(); boolean wipe=false;
public Editor putString(String k,String v){edits.put(k,v);return this;}
public Editor remove(String k){edits.put(k,null);return this;}
public Editor clear(){wipe=true;return this;}
public void apply(){if(wipe)values.clear();for(var e:edits.entrySet())if(e.getValue()==null)values.remove(e.getKey());else values.put(e.getKey(),e.getValue());}
};}
}}
''',
'ru/reader/rsvp/EdgeWordTimings.java':'package ru.reader.rsvp; class EdgeWordTimings {static String hash(String s){return s;}}',
'ru/reader/rsvp/Test237.java':'''package ru.reader.rsvp;
import android.content.Context; import android.net.Uri;
public class Test237 {
static void check(boolean b){if(!b)throw new AssertionError();}
public static void main(String[] args){
Context c=new Context(); Uri tree=new Uri("tree-a");
EdgeArchiveLayoutIndex a=EdgeArchiveLayoutIndex.open(c,tree,"book");
var classic=new EdgeArchiveLayoutIndex.Entry(1,false,10,20,"uri");
var readest=new EdgeArchiveLayoutIndex.Entry(1,true,11,21,"uri");
a.put(1,classic); a.put(2,readest);
var reopened=EdgeArchiveLayoutIndex.open(new Context(),tree,"book");
check(reopened.entries().size()==2);
check(!EdgeArchiveLayoutIndex.readestChapters(reopened.entries(),4).contains(1));
check(EdgeArchiveLayoutIndex.readestChapters(reopened.entries(),4).containsAll(java.util.Set.of(0,2,3)));
check(classic.unchanged("uri",10,20));check(!classic.unchanged("uri",0,20));check(!classic.unchanged("uri",10,21));
check(!classic.unchanged("new-uri",10,20));
check(EdgeArchiveLayoutIndex.open(c,new Uri("tree-b"),"book").entries().isEmpty());
check(EdgeArchiveLayoutIndex.open(c,tree,"other").entries().isEmpty());
a.put(1,readest);check(!reopened.update(1,classic,null));
check(reopened.update(1,readest,classic));check(reopened.entries().get(1).state==1);
a.remove(1);check(!reopened.entries().containsKey(1));a.clear();check(reopened.entries().isEmpty());
check(EdgeArchiveLayoutIndex.Entry.decode("garbage")==null);
System.out.println("PASS: persisted layout, identity isolation, metadata change, concurrent commit, deletion");
}}
'''
}
with tempfile.TemporaryDirectory() as t:
    p=Path(t)
    for name,code in stubs.items():
        f=p/name;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(code)
    subprocess.run(['javac','--release','17','-d',str(p/'classes'),str(src/'EdgeArchiveLayoutIndex.java'),*map(str,p.rglob('*.java'))],check=True)
    subprocess.run(['java','-cp',str(p/'classes'),'ru.reader.rsvp.Test237'],check=True)
print('PASS: startup bypasses SAF snapshot, cache wins, bounded probe, background incremental manifests, targeted restore/publication')
