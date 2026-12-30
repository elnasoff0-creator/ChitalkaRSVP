package ru.reader.rsvp;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import java.util.HashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;

/** Small, persistent, advisory layout index. No SAF calls, audio IO or archive
 * monitor on the playback path. A record is never proof an MP3 exists. */
final class EdgeArchiveLayoutIndex {
    static final class Entry {
        final int state; // 1=fragment manifest, 2=merged manifest
        final boolean readest;
        final long modified,size;
        final String manifest;
        Entry(int state,boolean readest,long modified,long size,String manifest){
            this.state=state;this.readest=readest;this.modified=modified;this.size=size;this.manifest=manifest;
        }
        String encode(){return state+"|"+(readest?1:0)+"|"+modified+"|"+size+"|"+manifest;}
        static Entry decode(Object raw){
            if(!(raw instanceof String))return null;
            try{
                String[] x=((String)raw).split("\\|",5);
                int mode=Integer.parseInt(x[0]);
                if(mode<1||mode>2||(!"0".equals(x[1])&&!"1".equals(x[1])))return null;
                return new Entry(mode,"1".equals(x[1]),Long.parseLong(x[2]),Long.parseLong(x[3]),x[4]);
            }catch(RuntimeException malformed){return null;}
        }
        boolean unchanged(String uri,long time,long bytes){
            // Many providers report zero/unknown timestamps; re-read these manifests.
            return time>0&&bytes>0&&modified==time&&size==bytes&&manifest.equals(uri);
        }
    }
    private final SharedPreferences prefs;
    private static final Object LOCK=new Object();
    private EdgeArchiveLayoutIndex(SharedPreferences prefs){this.prefs=prefs;}
    static EdgeArchiveLayoutIndex open(Context ctx,Uri tree,String identity){
        if(tree==null||identity==null||identity.isEmpty())return new EdgeArchiveLayoutIndex(null);
        return new EdgeArchiveLayoutIndex(ctx.getSharedPreferences(
            "edge_layout_v237_"+EdgeWordTimings.hash(tree.toString()+"\n"+identity),Context.MODE_PRIVATE));
    }
    private static String key(int chapter){return "c"+chapter;}
    Map<Integer,Entry> entries(){
        Map<Integer,Entry> out=new HashMap<>();
        if(prefs==null)return out;
        for(Map.Entry<String,?> row:prefs.getAll().entrySet())try{
            if(!row.getKey().startsWith("c"))continue;
            int n=Integer.parseInt(row.getKey().substring(1));
            Entry e=Entry.decode(row.getValue());if(n>=0&&e!=null)out.put(n,e);
        }catch(RuntimeException ignored){}
        return out;
    }
    static Set<Integer> readestChapters(Map<Integer,Entry> hints,int count){
        Set<Integer> out=new HashSet<>();
        for(int i=0;i<count;i++){
            Entry hint=hints.get(i);
            // Missing/unavailable metadata cannot force the reader to wait for SAF.
            if(hint==null||hint.readest)out.add(i);
        }
        return out;
    }
    void put(int chapter,Entry entry){
        if(prefs==null||chapter<0||entry==null)return;
        synchronized(LOCK){prefs.edit().putString(key(chapter),entry.encode()).apply();}
    }
    /** Compare/replace only one chapter. A concurrent manifest commit wins. */
    boolean update(int chapter,Entry baseline,Entry next){
        if(prefs==null||chapter<0)return false;
        synchronized(LOCK){
            String key=key(chapter),current=prefs.getString(key,null);
            String expected=baseline==null?null:baseline.encode();
            if(!java.util.Objects.equals(expected,current))return false;
            String value=next==null?null:next.encode();
            if(java.util.Objects.equals(current,value))return true;
            SharedPreferences.Editor edit=prefs.edit();
            if(value==null)edit.remove(key);else edit.putString(key,value);
            edit.apply();return true;
        }
    }
    void remove(int chapter){
        if(prefs!=null)synchronized(LOCK){prefs.edit().remove(key(chapter)).apply();}
    }
    void clear(){
        if(prefs!=null)synchronized(LOCK){prefs.edit().clear().apply();}
    }
}
