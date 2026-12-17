package ru.reader.rsvp;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** The generated files are variants, never new catalogue identities. Old v213 maps remain valid. */
final class TranslationLinks {
    static final class Entry {
        final String uri,source,hash,title,provider,target,sourceLanguage,glossaryHash; final JSONObject meta; final int from,to;
        Entry(String u,JSONObject m)throws Exception{uri=u;meta=m;source=m.getString("source");hash=m.getString("sourceHash");provider=m.optString("provider","google");target=m.optString("target","ru");sourceLanguage=m.optString("sourceLanguage","auto");glossaryHash=m.optString("glossaryHash","");title=m.optString("title","");JSONArray rows=m.getJSONArray("ranges");from=rows.getJSONArray(0).getInt(0);to=rows.getJSONArray(rows.length()-1).getInt(1);if(source.equals(uri)||to<=from)throw new IllegalArgumentException();}
        boolean covers(int position){return position>=from&&position<to;}
        boolean matches(TranslationSettings s){return provider.equals(s.provider)&&target.equals(s.target)&&(glossaryHash.isEmpty()||glossaryHash.equals(TranslationProtocol.hash(s.glossary)))&&(sourceLanguage.equals("auto")||sourceLanguage.equals(s.source));}
        String label(){return (provider.equals("yandex")?"Яндекс Онлайн":"Google Онлайн")+" · "+target;}
        String translatedTitle(int position,String fallback){JSONArray labels=meta.optJSONArray("labels");String result=fallback;if(labels!=null)for(int i=0;i<labels.length();i++){JSONArray r=labels.optJSONArray(i);if(r!=null&&r.optInt(0,Integer.MAX_VALUE)<=position)result=r.optString(2,fallback);}return result;}
    }
    private static final java.util.LinkedHashMap<String,Cached> CACHE=new java.util.LinkedHashMap<>(16,.75f,true);
    private static final class Cached{final long size,time;final Entry entry;Cached(File f,Entry e){size=f.length();time=f.lastModified();entry=e;}}
    static Entry entry(Context c,String uri){if(uri==null||!uri.startsWith("file:"))return null;try{File map=TranslatedBookSession.meta(c,uri);if(map==null||!new File(map.getParentFile(),"book.html").isFile())return null;synchronized(CACHE){Cached old=CACHE.get(uri);if(old!=null&&old.size==map.length()&&old.time==map.lastModified())return old.entry;}Entry e=new Entry(uri,TranslatedBookSession.read(map));if(map.length()<2*1024*1024)synchronized(CACHE){CACHE.put(uri,new Cached(map,e));while(CACHE.size()>12)CACHE.remove(CACHE.keySet().iterator().next());}return e;}catch(Exception e){return null;}}
    static void reanchorRbi6(Context c,String uri,String oldHash,String newHash,ReaderTextReanchor map)throws Exception{
        if(!map.exact()||oldHash.equals(newHash))return;
        // Mini-cards live in a text-hash-scoped preference. Keep the old copy as backup.
        SharedPreferences inline=c.getSharedPreferences("inline_translations_v214",0);
        String oldKey=InlineTranslationStore.key(uri,oldHash),newKey=InlineTranslationStore.key(uri,newHash);
        if(inline.contains(oldKey)&&!inline.contains(newKey)){
            JSONArray rows=new JSONArray(inline.getString(oldKey,"[]")),updated=new JSONArray();
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.getJSONObject(i);int from=map.character(row.getInt("from")),to=map.character(row.getInt("to"));
                if(to>from)updated.put(row.put("from",from).put("to",to).put("anchor",to));
            }
            if(!inline.edit().putString(newKey,updated.toString()).commit())throw new java.io.IOException("Could not migrate inline translations");
        }
        // Stored companion translations are not retranslated. Re-anchor source ranges only.
        for(Entry entry:list(c,uri,oldHash)){
            JSONObject meta=new JSONObject(entry.meta.toString());JSONArray old=meta.getJSONArray("ranges"),ranges=new JSONArray();
            for(int i=0;i<old.length();i++){JSONArray r=old.getJSONArray(i);ranges.put(new JSONArray().put(map.character(r.getInt(0))).put(map.character(r.getInt(1))).put(r.getInt(2)).put(r.getInt(3)));}
            if(ranges.length()==0||ranges.getJSONArray(ranges.length()-1).getInt(1)<=ranges.getJSONArray(0).getInt(0))continue;
            JSONArray labels=meta.optJSONArray("labels");if(labels!=null)for(int i=0;i<labels.length();i++){JSONArray label=labels.optJSONArray(i);if(label!=null&&label.length()>0)label.put(0,map.character(label.getInt(0)));}
            meta.put("ranges",ranges).put("start",map.character(meta.optInt("start",entry.from))).put("end",map.character(meta.optInt("end",entry.to))).put("sourceHash",newHash);
            File file=TranslatedBookSession.meta(c,entry.uri);if(file!=null)TranslatedBookSession.write(file,meta.toString());
            synchronized(CACHE){CACHE.remove(entry.uri);}
        }
        SharedPreferences jobs=c.getSharedPreferences("translation_jobs_v214",0);
        String marker="rbi6:"+uri+":"+oldHash;
        if(jobs.contains(uri)&&!jobs.getBoolean(marker,false)){
            JSONObject job=new JSONObject(jobs.getString(uri,"{}"));job.put("character",map.character(job.optInt("character",0)));
            if(!jobs.edit().putString(uri,job.toString()).putBoolean(marker,true).commit())throw new java.io.IOException("Could not migrate pending translation");
        }
    }
    static String canonical(Context c,String uri){Entry e=entry(c,uri);return e==null?uri:e.source;}
    static boolean sourceAvailable(Context c,String source){try{Uri u=Uri.parse(source);if("file".equals(u.getScheme()))return u.getPath()!=null&&new File(u.getPath()).isFile();if("content".equals(u.getScheme())){try(android.os.ParcelFileDescriptor fd=c.getContentResolver().openFileDescriptor(u,"r")){return fd!=null;}}}catch(Exception ignored){}return false;}
    static List<Entry> list(Context c,String source,String hash){ArrayList<Entry> result=new ArrayList<>();File[] dirs=TranslatedBookSession.root(c).listFiles();if(dirs!=null)for(File dir:dirs){if(Thread.currentThread().isInterrupted())break;Entry e=entry(c,Uri.fromFile(new File(dir,"book.html")).toString());if(e!=null&&e.source.equals(source)&&e.hash.equals(hash))result.add(e);}return result;}
    static Entry choose(List<Entry> entries,int character,TranslationSettings s){Entry best=null;for(Entry e:entries)if(e.covers(character)&&(best==null||e.matches(s)&&!best.matches(s)||e.matches(s)==best.matches(s)&&e.to-e.from>best.to-best.from))best=e;return best;}
    static String preview(Context c,Entry e,int character){try{BookLoader.Book b=BookLoader.load(c,Uri.parse(e.uri));int at=TranslatedBookSession.map(e.meta.getJSONArray("ranges"),character,false);return snippet(b.text,at);}catch(Exception ignored){return "";}}
    static String snippet(String text,int at){int start=Math.max(0,Math.min(text.length(),at));int end=Math.min(text.length(),start+180);if(end<text.length()&&end>start&&Character.isHighSurrogate(text.charAt(end-1)))end--;return text.substring(start,end).replaceAll("\\s+"," ").trim();}
    /** Full translations are independent library entries, not only a redirect
     * on the original book. Chapter-only translations keep the old link UX. */
    static synchronized void publishUnified(Context c,String translatedUri,JSONObject metadata,
            BookLoader.Book translated)throws Exception{
        if(!metadata.optBoolean("unified",false)&&
            (metadata.optInt("start",-1)!=0||metadata.optInt("end",-1)<=0))return;
        if(translated.chapters.size()==0)throw new java.io.IOException("Перевод не содержит оглавления");
        SharedPreferences p=c.getSharedPreferences("reader",0);
        JSONArray old=new JSONArray(p.getString("library","[]"));
        JSONArray next=new JSONArray();boolean exists=false;
        for(int i=0;i<old.length();i++){
            JSONObject row=old.optJSONObject(i);if(row==null)continue;
            if(translatedUri.equals(row.optString("uri"))){
                row.put("title",translated.title).put("author",translated.author)
                    .put("format","HTML · перевод").put("wordCount",ReadingWordMap.parse(translated.text).size());
                exists=true;
            }
            next.put(row);
        }
        if(!exists)next.put(new JSONObject().put("uri",translatedUri)
            .put("title",translated.title).put("author",translated.author)
            .put("format","HTML · перевод")
            .put("wordCount",ReadingWordMap.parse(translated.text).size())
            .put("openedAt",System.currentTimeMillis()));
        if(!p.edit().putString("library",next.toString())
            .putBoolean("translation_available:"+metadata.optString("source"),true).commit())
            throw new java.io.IOException("Не удалось добавить перевод в библиотеку");
    }
    static void markAvailable(Context c,String source){c.getSharedPreferences("reader",0).edit().putBoolean("translation_available:"+source,true).apply();}
    static boolean hasTranslation(Context c,String source){return c.getSharedPreferences("reader",0).getBoolean("translation_available:"+source,false);}
    static void remember(Context c,String source,String variant){SharedPreferences.Editor editor=c.getSharedPreferences("reader",0).edit().putString("translation_last:"+source,variant);if(!source.equals(variant))editor.putBoolean("translation_available:"+source,true);editor.apply();}
    static String resume(Context c,String source){String variant=c.getSharedPreferences("reader",0).getString("translation_last:"+source,source);if(variant.equals(source))return source;Entry e=entry(c,variant);return e!=null&&source.equals(e.source)?variant:source;}
    static void pending(Context c,String uri,int character,boolean whole,TranslationSettings s){markAvailable(c,uri);try{JSONObject o=new JSONObject().put("character",character).put("whole",whole).put("provider",s.provider).put("source",s.source).put("target",s.target).put("glossary",s.glossary);c.getSharedPreferences("translation_jobs_v214",0).edit().putString(uri,o.toString()).apply();}catch(Exception ignored){}}
    static JSONObject pending(Context c,String uri){try{return new JSONObject(c.getSharedPreferences("translation_jobs_v214",0).getString(uri,""));}catch(Exception e){return null;}}
    static void clearPending(Context c,String uri){c.getSharedPreferences("translation_jobs_v214",0).edit().remove(uri).apply();}
    static TranslationSettings pendingSettings(Context c,JSONObject o){TranslationSettings live=TranslationSettings.read(c);return o==null?live:new TranslationSettings(o.optString("provider",live.provider),o.optString("source",live.source),o.optString("target",live.target),o.optString("glossary",live.glossary),live.allowed,live.wifi);}
    static synchronized void recordVariant(Context c,Entry e,String chapter){
        SharedPreferences p=c.getSharedPreferences("reader",0);try{JSONArray old=new JSONArray(p.getString("library","[]"));JSONArray next=new JSONArray();JSONObject original=null;for(int i=0;i<old.length();i++){JSONObject o=old.optJSONObject(i);if(o==null)continue;if(e.source.equals(o.optString("uri")))original=o;else next.put(o);}
            if(original==null)original=new JSONObject().put("uri",e.source).put("title",p.getString("book_title:"+e.source,e.meta.optString("sourceTitle","Книга"))).put("author",p.getString("book_author:"+e.source,e.meta.optString("sourceAuthor",""))).put("wordCount",p.getInt("book_words:"+e.source,0));
            original.put("openedAt",System.currentTimeMillis()).put("chapter",chapter);next.put(original);p.edit().putString("library",next.toString()).putString("translation_last:"+e.source,e.uri).putBoolean("translation_available:"+e.source,true).apply();
        }catch(Exception ignored){}
    }
    /** Retain an orphan translation if source cannot be proved available. Only records are removed. */
    static synchronized void migrateLibrary(Context c){
        SharedPreferences p=c.getSharedPreferences("reader",0);
        try{String originalLibrary=p.getString("library","[]");JSONArray old=new JSONArray(originalLibrary);java.util.LinkedHashMap<String,JSONObject> records=new java.util.LinkedHashMap<>();for(int i=0;i<old.length();i++){JSONObject o=old.optJSONObject(i);if(o!=null)records.put(o.optString("uri"),o);}
            boolean changed=false;for(int i=0;i<old.length();i++){JSONObject variant=old.optJSONObject(i);if(variant==null)continue;String u=variant.optString("uri");Entry e=entry(c,u);if(e==null||!sourceAvailable(c,e.source)||e.meta.optBoolean("unified",false))continue;
                JSONObject original=records.get(e.source);if(original==null){original=new JSONObject().put("uri",e.source).put("title",p.getString("book_title:"+e.source,e.meta.optString("sourceTitle","Книга"))).put("author",p.getString("book_author:"+e.source,e.meta.optString("sourceAuthor",""))).put("wordCount",p.getInt("book_words:"+e.source,0));records.put(e.source,original);}
                if(variant.optLong("openedAt")>=original.optLong("openedAt")){original.put("openedAt",variant.optLong("openedAt"));original.put("chapter",variant.optString("chapter"));remember(c,e.source,u);}
                records.remove(u);markAvailable(c,e.source);changed=true;
            }if(changed){JSONArray next=new JSONArray();for(JSONObject o:records.values())next.put(o);SharedPreferences.Editor editor=p.edit();if(!p.contains("translation_library_backup_v214"))editor.putString("translation_library_backup_v214",originalLibrary);editor.putString("library",next.toString()).apply();}
        }catch(Exception ignored){}
    }
}
