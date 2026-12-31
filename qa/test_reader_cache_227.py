#!/usr/bin/env python3
"""Exercise the real RBI5/RBI6 binary cache and session open path with API doubles.
Migration persistence itself is covered separately by the SQLite/translation tests.
"""
from pathlib import Path
import subprocess, tempfile
root=Path(__file__).resolve().parents[1]
src=root/'app/src/main/java/ru/reader/rsvp'
with tempfile.TemporaryDirectory() as tmp:
    p=Path(tmp)
    files={
'android/content/Context.java': '''package android.content; public class Context {final java.io.File dir;public Context(java.io.File d){dir=d;}public java.io.File getFilesDir(){return dir;}public java.io.File getCacheDir(){return dir;}public SharedPreferences getSharedPreferences(String k,int m){return new SharedPreferences();}public ContentResolver getContentResolver(){return new ContentResolver();}}''',
'android/content/SharedPreferences.java': '''package android.content;public class SharedPreferences{public String getString(String k,String d){return d;}}''',
'android/content/ContentResolver.java': '''package android.content; public class ContentResolver{public android.database.Cursor query(android.net.Uri u,String[] p,String s,String[] a,String o){return null;}}''',
'android/net/Uri.java': '''package android.net;public class Uri{final String value;Uri(String s){value=s;}public static Uri parse(String s){return new Uri(s);}public static Uri fromFile(java.io.File f){return new Uri(f.toURI().toString());}public String getPath(){return java.net.URI.create(value).getPath();}public String getScheme(){return java.net.URI.create(value).getScheme();}public String toString(){return value;}}''',
'android/database/Cursor.java': '''package android.database;public interface Cursor extends AutoCloseable{boolean moveToFirst();boolean isNull(int i);long getLong(int i);void close();}''',
'android/provider/OpenableColumns.java': '''package android.provider;public class OpenableColumns{public static final String SIZE="size";}''',
'ru/reader/rsvp/Deps.java': '''package ru.reader.rsvp;
import java.util.*;import android.content.Context;import android.net.Uri;
class WebPageImporter{static boolean temporary(Context c,String u){return false;}}
class MediaFactsCache{static String revision(Context c,Uri u){return "facts";}}
class ReaderDiagnosticLog{static boolean enabled(){return false;}static void event(String a,String b){}}
class BookLoader{static int parsed;static boolean fail;static class Book{String title,author,text;BookChapterIndex chapters;int[] legacyOffsets;Book(String t,String a,String x,BookChapterIndex ch){title=t;author=a;text=x;chapters=ch;}}
static Book load(Context c,Uri u,String previous)throws Exception{parsed++;if(fail)throw new java.io.IOException("unavailable");String raw="Alpha\\n\\n\\nBeta. Gamma nn.";ReaderTextNormalization.Result n=ReaderTextNormalization.fb2(raw);Book b=new Book("Title","Author",n.text,BookChapterIndex.empty());b.legacyOffsets=n.legacyOffsets(raw,previous);return b;}}
class ReaderTextMigration{static int calls;static ReaderTextReanchor migrate(Context c,String u,ReaderBookCache.CachedBook before,BookLoader.Book b,ReadingWordMap after){if(before==null||before.text.equals(b.text))return null;calls++;return new ReaderTextReanchor(before.map,after,before.chapters,b.chapters,b.legacyOffsets);}}
class EdgeSpeechTextTransform{static class Options{String fingerprint(){return "";}boolean fitsSpeech(String t){return true;}Options withoutPauseRules(){return this;}}}
class EdgeSpeechLayout{int first,normal;boolean legacyParagraphs;int liveMode=0;static EdgeSpeechLayout current(){return new EdgeSpeechLayout();}static EdgeSpeechLayout sentences(){EdgeSpeechLayout x=new EdgeSpeechLayout();x.liveMode=2;return x;}}
class EdgeSpeechSize{static boolean fits(String s){return true;}}
class EdgeReadestChapterPlan{static ArrayList<SentenceChunks.Chunk> mix(ArrayList<SentenceChunks.Chunk> a,ArrayList<SentenceChunks.Chunk> b,BookChapterIndex c,Set<Integer> d){return a;}}
class EdgeSpeechSegments{static ArrayList<SentenceChunks.Chunk> splitIndexed(String s,BookChapterIndex c,java.util.function.Predicate<String> fits,EdgeSpeechLayout l,ArrayList<SentenceChunks.Chunk> chunks,ArrayList<Integer> w){return chunks;}static ArrayList<SentenceChunks.Chunk> startupPrefix(String s,BookChapterIndex c,java.util.function.Predicate<String> fits,EdgeSpeechLayout l,ArrayList<SentenceChunks.Chunk> chunks,ArrayList<Integer> w,int at){return chunks;}}
''',
'ru/reader/rsvp/Cache227.java': '''package ru.reader.rsvp;
import java.io.*;import java.nio.file.*;import android.content.*;import android.net.*;
public class Cache227{static int checks;static void yes(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
public static void main(String[] args)throws Exception{File dir=new File(args[0]);Context ctx=new Context(dir);File source=new File(dir,"book.fb2");Files.writeString(source.toPath(),"original source");Uri uri=Uri.fromFile(source);String legacy="AlphannBeta. Gamma nn.";ReaderBookCache.store(ctx,uri,"Title","Author",legacy,ReadingWordMap.parse(legacy),BookChapterIndex.empty());File index=new File(dir,"reader-index").listFiles()[0];
try(RandomAccessFile r=new RandomAccessFile(index,"rw")){yes(r.readInt()==0x52424936,"RBI6 header");r.seek(0);r.writeInt(0x52424935);}
yes(ReaderBookCache.load(ctx,uri)==null,"RBI5 not treated as current");yes(ReaderBookCache.loadLegacy(ctx,uri).text.equals(legacy),"RBI5 retained");
BookLoader.fail=true;UnifiedBookSession fallback=UnifiedBookSession.open(ctx,uri);yes(fallback.book.text.equals(legacy)&&ReaderTextMigration.calls==0,"readable fallback on parser failure");yes(ReaderBookCache.loadLegacy(ctx,uri)!=null,"fallback does not overwrite legacy");BookLoader.fail=false;
UnifiedBookSession s=UnifiedBookSession.open(ctx,uri);yes(s.book.text.equals("Alpha\\n\\nBeta. Gamma nn."),"clean text from original");yes(ReaderTextMigration.calls==1&&s.translateOpeningWord(1)==2,"word migration");yes(s.book.legacyOffsets==null,"temporary map released");yes(ReaderBookCache.load(ctx,uri).text.equals(s.book.text)&&ReaderBookCache.loadLegacy(ctx,uri)==null,"RBI6 atomically replaces RBI5");
int parses=BookLoader.parsed;yes(UnifiedBookSession.open(ctx,uri)==s,"session reused");
yes(UnifiedBookSession.cachedForArchive(ctx,uri.toString())==s,"archive reuses active session");
UnifiedBookSession.invalidate(uri.toString());
UnifiedBookSession archived=UnifiedBookSession.cachedForArchive(ctx,uri.toString());
yes(archived!=null&&archived.book.text.equals(s.book.text)&&BookLoader.parsed==parses,"archive uses cached text without reparsing");
yes(UnifiedBookSession.current(uri.toString())==null,"archive does not replace active session");
Uri missing=Uri.fromFile(new File(dir,"missing.fb2"));
yes(UnifiedBookSession.cachedForArchive(ctx,missing.toString())==null&&BookLoader.parsed==parses,"archive never opens missing or uncached source");
UnifiedBookSession disk=UnifiedBookSession.open(ctx,uri);yes(disk.book.text.equals(s.book.text)&&BookLoader.parsed==parses&&ReaderTextMigration.calls==1,"cold open no remigration");
try(RandomAccessFile r=new RandomAccessFile(index,"rw")){r.writeInt(0x52424934);}yes(ReaderBookCache.loadLegacy(ctx,uri)!=null,"RBI4 remains readable");Files.writeString(source.toPath(),"modified source with new size");yes(ReaderBookCache.loadLegacy(ctx,uri)==null,"changed source rejects old index");System.out.println("PASS: "+checks+" real RBI6 cache/session checks (Android and migration side-effect doubles)");}}
'''}
    for name,value in files.items():
        f=p/name;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(value)
    actual=['ReaderBookCache','UnifiedBookSession','ReaderTextNormalization','ReaderTextReanchor','ReadingWordMap','BookChunkIndex','BookChapterIndex','TranslationProtocol','SentenceChunks','SentenceIndex','EdgeSentenceBoundary']
    subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',str(p/'classes'),*[str(f) for f in p.rglob('*.java')],*[str(src/(n+'.java')) for n in actual]],check=True)
    data=p/'data';data.mkdir();subprocess.run(['java','-cp',str(p/'classes'),'ru.reader.rsvp.Cache227',str(data)],check=True)
