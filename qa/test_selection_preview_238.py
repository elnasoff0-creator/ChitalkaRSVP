"""Compile the actual preview controller against small UI/API doubles.
The fake synth returns data only on explicit completion; no real network/audio."""
from pathlib import Path
import tempfile,subprocess
root=Path(__file__).resolve().parents[1]
src=root/'app/src/main/java/ru/reader/rsvp'
stubs={
'android/content/Context.java':'''package android.content; public class Context {public final java.io.File dir;public Context(java.io.File d){dir=d;}public java.io.File getCacheDir(){return dir;}public Pref getSharedPreferences(String k,int m){return new Pref();}public static class Pref{public String getString(String k,String d){return d;}}}''',
'android/os/Looper.java':'package android.os; public class Looper {public static Looper getMainLooper(){return new Looper();}}',
'android/os/Handler.java':'package android.os; public class Handler {public Handler(Looper l){} public boolean post(Runnable r){r.run();return true;}}',
'android/widget/Toast.java':'package android.widget; public class Toast {public static final int LENGTH_SHORT=0;public static Toast makeText(android.content.Context c,String s,int d){return new Toast();}public void show(){}}',
'android/media/MediaPlayer.java':'''package android.media; public class MediaPlayer {
public static volatile MediaPlayer current; Runnable completion; public MediaPlayer(){current=this;}
public interface Ready{void run(MediaPlayer p);} public interface Error{boolean run(MediaPlayer p,int a,int b);}
Ready ready;public void setDataSource(String s){} public void setOnPreparedListener(Ready r){ready=r;}
public void setOnCompletionListener(Ready r){completion=()->r.run(this);}public void setOnErrorListener(Error e){}
public void prepareAsync(){ready.run(this);}public void start(){}public void release(){}
public static class Params{public Params setSpeed(float f){return this;}}public Params getPlaybackParams(){return new Params();}
public void setPlaybackParams(Params p){}public void complete(){completion.run();}}''',
'ru/reader/rsvp/EdgeDictionaryStore.java':'package ru.reader.rsvp; class EdgeDictionaryStore {static EdgeDictionaryStore get(android.content.Context c){return new EdgeDictionaryStore();} EdgeSpeechTextTransform.Options options(){return new EdgeSpeechTextTransform.Options();}}',
'ru/reader/rsvp/EdgeSpeechTextTransform.java':'''package ru.reader.rsvp; class EdgeSpeechTextTransform {
static boolean nonSpeech(String s){return s.trim().isEmpty();} static class Options {Result apply(String s){return new Result(s);}}
static class Result {String spoken; int[] from,to; Result(String s){spoken=s;from=new int[s.length()];to=new int[s.length()];for(int i=0;i<s.length();i++){from[i]=i;to[i]=i+1;}}}}
''',
'ru/reader/rsvp/EdgeSpeechSegments.java':'package ru.reader.rsvp; class EdgeSpeechSegments {interface Fits{boolean test(String s);}static java.util.ArrayList<SentenceChunks.Chunk> split(String s,BookChapterIndex b,Fits f,EdgeSpeechLayout l){java.util.ArrayList<SentenceChunks.Chunk> r=new java.util.ArrayList<>();if(!s.isEmpty())r.add(new SentenceChunks.Chunk(s));return r;}}',
'ru/reader/rsvp/SentenceChunks.java':'package ru.reader.rsvp; class SentenceChunks {static class Chunk {String text;Chunk(String s){text=s;}}}',
'ru/reader/rsvp/BookChapterIndex.java':'package ru.reader.rsvp; class BookChapterIndex {static BookChapterIndex empty(){return new BookChapterIndex();}}',
'ru/reader/rsvp/EdgeSpeechLayout.java':'package ru.reader.rsvp; class EdgeSpeechLayout {static EdgeSpeechLayout sentences(){return new EdgeSpeechLayout();}}',
'ru/reader/rsvp/EdgeSpeechSize.java':'package ru.reader.rsvp; class EdgeSpeechSize {static boolean fits(String s){return true;}}',
'ru/reader/rsvp/EdgeSpeechQueue.java':'package ru.reader.rsvp; class EdgeSpeechQueue {static int PLAY=0;}',
'ru/reader/rsvp/TtsWpm.java':'package ru.reader.rsvp; class TtsWpm {static float rate(android.content.Context c){return 1f;}}',
'ru/reader/rsvp/EdgeTtsClient.java':'''package ru.reader.rsvp; class EdgeTtsClient {
interface Callback{void progress(int n,long s);void finished(byte[] a,int n,String e);}
static volatile EdgeTtsClient last;Callback cb;String text;boolean canceled;
static EdgeTtsClient synthesize(String s,String v,String r,int p,Callback c){EdgeTtsClient x=new EdgeTtsClient();x.text=s;x.cb=c;last=x;return x;}
void cancel(){canceled=true;}void deliver(){cb.finished(new byte[]{1,2,3},1,null);}}
''',
'ru/reader/rsvp/TestPreview238.java':'''package ru.reader.rsvp; import java.io.*;import java.nio.file.*;import java.util.concurrent.atomic.AtomicInteger;
public class TestPreview238{
static void check(boolean b){if(!b)throw new AssertionError();}
static EdgeTtsClient await(EdgeTtsClient old)throws Exception{for(int i=0;i<200;i++){EdgeTtsClient c=EdgeTtsClient.last;if(c!=null&&c!=old)return c;Thread.sleep(5);}throw new AssertionError("no request");}
public static void main(String[] args)throws Exception{
 File dir=Files.createTempDirectory("preview-test").toFile();AtomicInteger done=new AtomicInteger();
 ReaderSpeechPreview p=new ReaderSpeechPreview(new android.content.Context(dir));
 p.start("hello world",6,11,done::incrementAndGet);EdgeTtsClient a=await(null);check(a.text.equals("world"));
 p.stop();check(a.canceled&&!p.active()&&done.get()==1);a.deliver();check(dir.list().length==0);
 p.start("hello world",0,5,done::incrementAndGet);EdgeTtsClient b=await(a);check(b.text.equals("hello"));
 b.deliver();check(dir.list().length==1&&p.active());
 android.media.MediaPlayer.current.complete();check(!p.active()&&done.get()==2&&dir.list().length==0);
 System.out.println("PASS: actual preview controller compiles; exact selection, stop, late callback, completion, temporary file cleanup");
}}
'''
}
with tempfile.TemporaryDirectory() as t:
    p=Path(t)
    for name,code in stubs.items():
        f=p/name;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(code)
    subprocess.run(['javac','--release','17','-d',str(p/'classes'),str(src/'ReaderSpeechPreview.java'),*map(str,p.rglob('*.java'))],check=True)
    subprocess.run(['java','-cp',str(p/'classes'),'ru.reader.rsvp.TestPreview238'],check=True)
