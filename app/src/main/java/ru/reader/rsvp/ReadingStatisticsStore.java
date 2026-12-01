package ru.reader.rsvp;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.*;

/** A single read/write view of the existing lifetime and daily statistics. No parallel database. */
final class ReadingStatisticsStore {
    private static final String[] EXTRA={"pages","words","finished_books","finished_audio","finished_comics"};
    private ReadingStatisticsStore(){}
    static String date(long at){return new SimpleDateFormat("yyyyMMdd",Locale.ROOT).format(new Date(at));}
    static void initialize(Context c){synchronized(ChteicoStore.class){SharedPreferences p=ChteicoStore.prefs(c);if(!p.contains("daily_extended_since"))p.edit().putLong("daily_extended_since",System.currentTimeMillis()).apply();}}
    static void add(SharedPreferences p,SharedPreferences.Editor editor,String metric,long amount,long at){
        if(amount<=0)return;String k="daily_"+metric+"_"+date(at);editor.putLong(k,p.getLong(k,0)+amount);
        if(!p.contains("daily_extended_since")&&!metric.equals("read")&&!metric.equals("audio"))editor.putLong("daily_extended_since",at);
    }
    static void time(SharedPreferences p,SharedPreferences.Editor editor,String metric,int seconds,long end){
        if(seconds<=0)return;long start=end-seconds*1000L;Calendar midnight=Calendar.getInstance();midnight.setTimeInMillis(end);midnight.set(Calendar.HOUR_OF_DAY,0);midnight.set(Calendar.MINUTE,0);midnight.set(Calendar.SECOND,0);midnight.set(Calendar.MILLISECOND,0);long boundary=midnight.getTimeInMillis();
        if(start<boundary){int previous=(int)Math.min(seconds,(boundary-start)/1000L);add(p,editor,metric,previous,boundary-1);add(p,editor,metric,seconds-previous,end);}else add(p,editor,metric,seconds,end);
        if(!p.contains("daily_stats_since"))editor.putLong("daily_stats_since",start);
    }
    static final class Day {
        final String label,full;final boolean known,extraKnown;final long read,audio,pages,words,finishedBooks,finishedAudio,finishedComics;
        Day(Calendar day,Map<String,?> p){long ms=day.getTimeInMillis();String d=date(ms);label=new SimpleDateFormat("dd.MM",Locale.ROOT).format(day.getTime());full=new SimpleDateFormat("d MMMM yyyy",new Locale("ru")).format(day.getTime());
            known=known(p,"daily_stats_since",d);extraKnown=known(p,"daily_extended_since",d);
            read=value(p,"daily_read_"+d);audio=value(p,"daily_audio_"+d);pages=value(p,"daily_pages_"+d);words=value(p,"daily_words_"+d);finishedBooks=value(p,"daily_finished_books_"+d);finishedAudio=value(p,"daily_finished_audio_"+d);finishedComics=value(p,"daily_finished_comics_"+d);
        }
        JSONObject json()throws Exception{return new JSONObject().put("label",label).put("known",known).put("extendedKnown",extraKnown).put("read",read).put("audio",audio).put("pages",pages).put("words",words).put("finishedBooks",finishedBooks).put("finishedAudio",finishedAudio).put("finishedComics",finishedComics);}
    }
    private static boolean known(Map<String,?> p,String key,String day){long since=value(p,key);return since>0&&day.compareTo(date(since))>=0;}
    static long value(Map<String,?> map,String key){Object n=map.get(key);return n instanceof Number?((Number)n).longValue():0;}
    static final class Snapshot {
        final Day[] days=new Day[7];final Map<String,?> totals;
        Snapshot(Map<String,?> totals,int weeksAgo){this.totals=totals;Calendar cal=Calendar.getInstance();cal.add(Calendar.DAY_OF_YEAR,-6-7*Math.max(0,weeksAgo));for(int i=0;i<7;i++,cal.add(Calendar.DAY_OF_YEAR,1))days[i]=new Day(cal,totals);}
        long total(String key){return value(totals,key);}
        JSONArray jsonDays()throws Exception{JSONArray result=new JSONArray();for(Day day:days)result.put(day.json());return result;}
    }
    static Snapshot snapshot(Context c,int weeksAgo){synchronized(ChteicoStore.class){return new Snapshot(ChteicoStore.prefs(c).getAll(),weeksAgo);}}
}
