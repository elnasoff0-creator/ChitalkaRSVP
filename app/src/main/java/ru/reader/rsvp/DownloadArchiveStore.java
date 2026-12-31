package ru.reader.rsvp;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

/** Logical archive of completed dashboard rows. It NEVER moves or deletes media. */
final class DownloadArchiveStore {
    private static final String PREF="downloads_archive_v153";
    private static final String ITEMS="records";
    private static final String DISMISSED="dismissed";
    private static Set<String> cachedHidden;
    private static String cachedOwner="";

    static final class Entry {
        String id="",type="",title="",sourceTitle="",displayTitle="",cover="",description="",source="",bookUri="";
        long archivedAt;boolean ready=true;
        JSONObject json()throws Exception{
            JSONObject v=new JSONObject();v.put("id",id);v.put("type",type);v.put("title",title);
            v.put("cover",cover);v.put("sourceTitle",sourceTitle);v.put("description",description);v.put("source",source);
            v.put("bookUri",bookUri);v.put("archivedAt",archivedAt);v.put("ready",ready);return v;
        }
        static Entry from(JSONObject o){
            Entry r=new Entry();r.id=o.optString("id","");r.type=o.optString("type","");
            r.title=o.optString("title","");r.sourceTitle=o.optString("sourceTitle",r.title);r.displayTitle=r.title;r.cover=o.optString("cover","");
            r.description=o.optString("description","");r.source=o.optString("source","");
            r.bookUri=o.optString("bookUri","");r.archivedAt=o.optLong("archivedAt",0);
            r.ready=o.optBoolean("ready",true);return r;
        }
    }
    private DownloadArchiveStore(){}
    private static SharedPreferences pref(Context c){return c.getSharedPreferences(PREF,Context.MODE_PRIVATE);}
    static synchronized ArrayList<Entry> entries(Context c){
        ArrayList<Entry> out=new ArrayList<>();
        try{JSONArray a=new JSONArray(pref(c).getString(ITEMS,"[]"));
            for(int i=0;i<a.length();i++){JSONObject o=a.optJSONObject(i);if(o!=null){Entry e=Entry.from(o);if(!e.id.isEmpty()){
                    e.displayTitle=BookTitleStore.title(c,BookTitleStore.DOWNLOAD,e.id,e.title);
                    if(DownloadsRepository.WIFI.equals(e.type)){WebTransferDownloadStore.Entry w=WebTransferDownloadStore.one(c,e.id);if(w!=null){e.bookUri=w.uri;e.cover=w.cover.isEmpty()?e.cover:w.cover;if(!w.displayName.isEmpty())e.displayTitle=w.displayName;}}
                    out.add(e);
                }}}
        }catch(Exception ignored){}return out;
    }
    static synchronized Set<String> hiddenIds(Context c){
        String owner=c.getApplicationContext().getPackageName();
        if(cachedHidden!=null&&owner.equals(cachedOwner)){
            HashSet<String> result=new HashSet<>(cachedHidden);
            for(String id:new HashSet<>(result))if(id.startsWith("edge:"))result.add("edge:"+BookUriMigration.current(c,id.substring(5)));
            return result;
        }
        HashSet<String> hidden=new HashSet<>(pref(c).getStringSet(DISMISSED,java.util.Collections.emptySet()));
        for(Entry e:entries(c))hidden.add(e.id);
        for(String id:new HashSet<>(hidden))if(id.startsWith("edge:"))hidden.add("edge:"+BookUriMigration.current(c,id.substring(5)));
        cachedOwner=owner;cachedHidden=hidden;
        return new HashSet<>(hidden);
    }
    private static boolean persist(Context c,ArrayList<Entry> values,Set<String> dismissed){
        cachedHidden=null; // Archive revision changed; rebuild only on the next actual query.
        JSONArray a=new JSONArray();try{for(Entry e:values)a.put(e.json());}catch(Exception ex){return false;}
        return pref(c).edit().putString(ITEMS,a.toString())
            .putStringSet(DISMISSED,new HashSet<>(dismissed)).commit();
    }
    static synchronized boolean archive(Context c,DownloadsRepository.Item item){
        if(item==null||!(item.ready||item.paused)||item.id==null||item.id.isEmpty())return false;
        ArrayList<Entry> all=entries(c);
        for(Entry e:all)if(item.id.equals(e.id))return true;
        Entry e=new Entry();e.id=item.id;e.type=item.type;e.title=item.title;e.sourceTitle=item.sourceTitle.isEmpty()?item.title:item.sourceTitle;e.displayTitle=item.title;e.cover=item.cover;
        e.description=item.description;e.source=item.source;e.bookUri=item.bookUri;
        e.archivedAt=System.currentTimeMillis();e.ready=item.ready;all.add(e);
        Set<String> discarded=new HashSet<>(pref(c).getStringSet(DISMISSED,java.util.Collections.emptySet()));
        discarded.remove(e.id);boolean saved=persist(c,all,discarded);
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("ARCHIVE",(saved?"COMPLETE":"ERROR")+" work="+DownloadOperationCoordinator.token(e.id));}if(saved)DownloadChangeBus.publish(e.id);return saved;
    }
    static synchronized boolean restore(Context c,String id){
        ArrayList<Entry> all=entries(c);boolean exists=all.removeIf(e->id.equals(e.id));
        if(!exists)return false;
        Set<String> discarded=new HashSet<>(pref(c).getStringSet(DISMISSED,java.util.Collections.emptySet()));
        discarded.remove(id);boolean saved=persist(c,all,discarded);
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("ARCHIVE",(saved?"RESTORE_COMPLETE":"RESTORE_ERROR")+" work="+DownloadOperationCoordinator.token(id));}if(saved)DownloadChangeBus.publish(id);return saved;
    }
    /** A deliberate new playback may recreate a dismissed card, not an archived one. */
    static synchronized void reactivateEdge(Context c,String uri){
        Set<String> discarded=new HashSet<>(pref(c).getStringSet(DISMISSED,java.util.Collections.emptySet()));
        String canonical=BookUriMigration.legacy(c,uri);
        if(discarded.removeIf(id->id.startsWith("edge:")&&canonical.equals(BookUriMigration.legacy(c,id.substring(5)))))
            persist(c,entries(c),discarded);
    }
    /** A successful physical deletion removes the archive record and hides any stale scanner projection. */
    static synchronized boolean removedFiles(Context c,String id){
        ArrayList<Entry> all=entries(c);all.removeIf(e->id.equals(e.id));
        Set<String> discarded=new HashSet<>(pref(c).getStringSet(DISMISSED,java.util.Collections.emptySet()));
        discarded.add(id);boolean saved=persist(c,all,discarded);
        if(saved)DownloadChangeBus.publish(id);return saved;
    }
    /** Clear the archive index, not the files. Suppression avoids old jobs immediately reappearing. */
    static synchronized boolean clear(Context c){
        ArrayList<Entry> entries=entries(c);
        Set<String> discarded=new HashSet<>(pref(c).getStringSet(DISMISSED,java.util.Collections.emptySet()));
        for(Entry e:entries)discarded.add(e.id);
        return persist(c,new ArrayList<>(),discarded);
    }
}
