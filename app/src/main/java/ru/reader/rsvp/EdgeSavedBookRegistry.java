package ru.reader.rsvp;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/** Last verified chapter inventory, independent of temporary synthesis storage.
 * Records are advisory when SAF cannot be read; they never authorize playback. */
final class EdgeSavedBookRegistry {
    private static SharedPreferences prefs(Context context){
        return context.getSharedPreferences("edge_saved_books_v240",0);
    }
    private static String key(Context c,String uri){return BookUriMigration.legacy(c,uri);}
    static final class Record {
        final String uri,title;
        final Map<Integer,Long> chapters=new HashMap<>();
        Record(String uri,String title){this.uri=uri;this.title=title;}
        long bytes(){long total=0;for(long bytes:chapters.values())total+=Math.max(0,bytes);return total;}
    }
    private static Record read(String uri,String raw){
        try{
            JSONObject data=new JSONObject(raw);
            Record record=new Record(uri,data.optString("title","Книга"));
            JSONObject chapters=data.getJSONObject("chapters");
            java.util.Iterator<String> keys=chapters.keys();
            while(keys.hasNext()){
                String k=keys.next();int n=Integer.parseInt(k);
                if(n>=0)record.chapters.put(n,Math.max(0,chapters.optLong(k)));
            }
            return record;
        }catch(Exception e){return null;}
    }
    private static void write(Context c,Record record){
        try{
            SharedPreferences.Editor editor=prefs(c).edit();
            if(record.chapters.isEmpty())editor.remove(record.uri);
            else{
                JSONObject chapters=new JSONObject();
                for(Map.Entry<Integer,Long> entry:record.chapters.entrySet())
                    chapters.put(String.valueOf(entry.getKey()),entry.getValue());
                editor.putString(record.uri,new JSONObject().put("title",record.title)
                    .put("chapters",chapters).toString());
            }
            if(!editor.commit()&&ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("DOWNLOADS","EDGE_REGISTRY_WRITE_FAILED");
        }catch(Exception e){if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("DOWNLOADS","EDGE_REGISTRY_WRITE_FAILED "+e.getClass().getSimpleName());}
    }
    static synchronized void remember(Context c,String uri,String title,Map<Integer,Long> chapters){
        if(uri==null||uri.isEmpty()||chapters.isEmpty())return;
        String id=key(c,uri);Record previous=read(id,prefs(c).getString(id,""));
        Record next=new Record(id,title==null||title.isEmpty()?(previous==null?"Книга":previous.title):title);
        if(previous!=null)next.chapters.putAll(previous.chapters);
        for(Map.Entry<Integer,Long> chapter:chapters.entrySet())
            next.chapters.put(chapter.getKey(),chapter.getValue()>0?chapter.getValue():next.chapters.getOrDefault(chapter.getKey(),0L));
        if(previous!=null&&next.title.equals(previous.title)&&next.chapters.equals(previous.chapters))return;
        write(c,next);
        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("DOWNLOADS","EDGE_REGISTERED chapters="+next.chapters.size());
    }
    static void committed(Context c,String uri,String title,int chapter,long bytes){
        if(chapter>=0)try{remember(c,uri,title,java.util.Collections.singletonMap(chapter,bytes));}
        catch(RuntimeException e){if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("DOWNLOADS","EDGE_REGISTRY_WRITE_FAILED "+e.getClass().getSimpleName());}
    }
    static synchronized ArrayList<Record> all(Context c){
        ArrayList<Record> result=new ArrayList<>();
        for(Map.Entry<String,?> entry:prefs(c).getAll().entrySet())if(entry.getValue() instanceof String){
            Record record=read(entry.getKey(),(String)entry.getValue());
            if(record!=null&&!record.chapters.isEmpty())result.add(record);
        }
        return result;
    }
    static synchronized boolean contains(Context c,String uri){
        String id=key(c,uri);Record record=read(id,prefs(c).getString(id,""));
        return record!=null&&!record.chapters.isEmpty();
    }
    static synchronized void removeChapter(Context c,String uri,int chapter){
        String id=key(c,uri);Record record=read(id,prefs(c).getString(id,""));
        if(record!=null&&record.chapters.remove(chapter)!=null)write(c,record);
    }
    static synchronized void removeBook(Context c,String uri){prefs(c).edit().remove(key(c,uri)).commit();}
}
