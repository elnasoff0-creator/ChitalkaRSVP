package ru.reader.rsvp;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;
final class WorkTagsStore {
    private static SharedPreferences p(Context c){return c.getSharedPreferences("work_tags_v230",0);}
    static String key(String type,String id){return type+":"+id;}
    static boolean favorite(Context c,String type,String id){return p(c).getBoolean("f:"+key(type,id),false);}
    static long later(Context c,String type,String id){return p(c).getLong("l:"+key(type,id),0L);}
    static synchronized void toggle(Context c,String type,String id,boolean fav){
        if(id==null||id.isEmpty())return;String k=key(type,id);SharedPreferences p=p(c);SharedPreferences.Editor e=p.edit();
        if(fav){if(p.getBoolean("f:"+k,false))e.remove("f:"+k);else e.putBoolean("f:"+k,true);}
        else if(p.getLong("l:"+k,0L)>0)e.remove("l:"+k);
        else {long seq=Math.max(System.currentTimeMillis(),p.getLong("sequence",0L)+1);e.putLong("sequence",seq).putLong("l:"+k,seq);}
        e.apply();
    }
    static synchronized void remove(Context c,String type,String id){String k=key(type,id);p(c).edit().remove("f:"+k).remove("l:"+k).apply();}
    static synchronized void move(Context c,String type,String from,String to){if(from.equals(to))return;String a=key(type,from),b=key(type,to);SharedPreferences p=p(c);SharedPreferences.Editor e=p.edit();if(p.getBoolean("f:"+a,false))e.putBoolean("f:"+b,true);long n=p.getLong("l:"+a,0L);if(n>0){long current=p.getLong("l:"+b,0L);e.putLong("l:"+b,current>0?Math.min(n,current):n);}e.remove("f:"+a).remove("l:"+a).apply();}
    static synchronized void reorder(Context c,List<TaggedWork> works){SharedPreferences p=p(c);SharedPreferences.Editor e=p.edit();long seq=p.getLong("sequence",0L);for(TaggedWork w:works)if(later(c,w.type,w.id)>0)e.putLong("l:"+key(w.type,w.id),++seq);e.putLong("sequence",seq).apply();}
    static int compare(Context c,String type,String a,String b){return Boolean.compare(favorite(c,type,b),favorite(c,type,a));}
}
