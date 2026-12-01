package ru.reader.rsvp;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.HashMap;
import java.util.Map;

/** Cached catalogue index. The raw preference string is the revision; callers receive independent records. */
final class LibraryRecordIndex {
    private final String store, key;
    private String revision;
    private Map<String,String> records=new HashMap<>();
    LibraryRecordIndex(String store,String key){this.store=store;this.key=key;}
    synchronized void populate(String raw,JSONArray a){
        if(raw.equals(revision))return;
        Map<String,String> next=new HashMap<>();
        for(int i=0;i<a.length();i++){JSONObject item=a.optJSONObject(i);if(item!=null)next.put(item.optString(key),item.toString());}
        records=next;revision=raw;
    }
    synchronized JSONObject find(Context context,String id){
        if(id==null||id.isEmpty())return null;
        String raw=context.getSharedPreferences("reader",0).getString(store,"[]");
        if(!raw.equals(revision)){
            try{populate(raw,new JSONArray(raw));}catch(Exception ignored){records=new HashMap<>();revision=raw;}
        }
        String entry=records.get(id);
        try{return entry==null?null:new JSONObject(entry);}catch(Exception ignored){return null;}
    }
}
