package ru.reader.rsvp;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** A saved chapter's synthesis layout is independent of the live developer switches. */
final class EdgeReadestChapterPlan {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("edge_readest_chapters_v217",0);}
    private static String key(Context c,String uri){return EdgeWordTimings.hash(BookUriMigration.legacy(c,uri));}
    static synchronized Set<Integer> saved(Context c,String uri){
        Set<Integer> result=new HashSet<>();for(String n:prefs(c).getStringSet(key(c,uri),Collections.emptySet()))try{result.add(Integer.parseInt(n));}catch(Exception ignored){}return result;
    }
    static synchronized void remember(Context c,String uri,int chapter){Set<String> ids=new HashSet<>(prefs(c).getStringSet(key(c,uri),Collections.emptySet()));ids.add(Integer.toString(chapter));prefs(c).edit().putStringSet(key(c,uri),ids).apply();}
    static synchronized void forget(Context c,String uri,int chapter){Set<String> ids=new HashSet<>(prefs(c).getStringSet(key(c,uri),Collections.emptySet()));ids.remove(Integer.toString(chapter));prefs(c).edit().putStringSet(key(c,uri),ids).apply();}
    static synchronized void forgetAll(Context c,String uri){prefs(c).edit().remove(key(c,uri)).apply();}
    static int chapter(BookChapterIndex toc,int charAt){int lo=0,hi=toc.size();while(lo<hi){int m=(lo+hi)>>>1;if(toc.get(m).startChar<=charAt)lo=m+1;else hi=m;}return Math.max(0,lo-1);}
    static ArrayList<SentenceChunks.Chunk> mix(ArrayList<SentenceChunks.Chunk> legacy,ArrayList<SentenceChunks.Chunk> sentence,BookChapterIndex toc,Set<Integer> chapters){
        ArrayList<SentenceChunks.Chunk> out=new ArrayList<>();
        for(SentenceChunks.Chunk x:legacy)if(!chapters.contains(chapter(toc,x.fromChar)))out.add(x);
        for(SentenceChunks.Chunk x:sentence)if(chapters.contains(chapter(toc,x.fromChar)))out.add(x);
        out.sort(java.util.Comparator.comparingInt(x->x.fromWord));return out;
    }
}
