package ru.reader.rsvp;

import android.content.SharedPreferences;

/** Cursor advances exactly one word. Pause preferences are independent of RSVP. */
final class CursorReadingPolicy {
    static final String AUTO="cursor_auto_scroll";
    static final String[] PAUSE_KEYS={"cursor_pause_punctuation","cursor_pause_long","cursor_pause_sentence","cursor_pause_paragraph"};
    private static final String[] OLD_KEYS={"pausePunctuationPercent","pauseLongPercent","pauseSentencePercent","pauseParagraphPercent"};
    private static final int[] DEFAULTS={60,50,120,150};
    static final int[] MAX={300,300,400,400};
    private CursorReadingPolicy(){}
    static void migrate(SharedPreferences p){
        SharedPreferences.Editor e=null;
        for(int i=0;i<PAUSE_KEYS.length;i++)if(!p.contains(PAUSE_KEYS[i])){
            if(e==null)e=p.edit();e.putInt(PAUSE_KEYS[i],clamp(p.getInt(OLD_KEYS[i],DEFAULTS[i]),MAX[i]));
        }
        if(e!=null)e.apply();
    }
    static int[] pauses(SharedPreferences p){migrate(p);int[] a=new int[4];for(int i=0;i<4;i++)a[i]=clamp(p.getInt(PAUSE_KEYS[i],DEFAULTS[i]),MAX[i]);return a;}
    private static int clamp(int v,int max){return Math.max(0,Math.min(max,v));}
    static long delay(int wpm,String word,boolean paragraph,int[] p){
        int extra=0;int len=word.length();
        char last=len==0?0:word.charAt(len-1);
        if(len>=12)extra+=p[1];
        if(",;:\u2014\u2013".indexOf(last)>=0)extra+=p[0];
        if(".!?\u2026\u00bb".indexOf(last)>=0)extra+=p[2];
        if(paragraph)extra+=p[3];
        return Math.max(60,Math.round(60000.0/Math.max(100,Math.min(1000,wpm))*(1+extra/100.0)));
    }
    /** Compensate small dispatch delays, never skip words or execute bursts after a stall. */
    static long nextDue(long now,long previousDue,long duration,boolean reset){
        if(reset||previousDue<=0||now-previousDue>=duration/2)return now+duration;
        return Math.max(now+Math.max(1,duration/2),previousDue+duration);
    }
}
