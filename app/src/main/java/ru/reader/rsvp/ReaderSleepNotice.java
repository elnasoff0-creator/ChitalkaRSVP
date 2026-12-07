package ru.reader.rsvp;

import android.content.Context;
import android.content.SharedPreferences;

/** A one-shot foreground overlay event; background TTS can publish while Reader is absent. */
final class ReaderSleepNotice {
    private static String key(String book){return "reader_sleep_expired:"+(book.startsWith("edge:")?book.substring(5):book);}
    static void publish(Context context,String book){if(book!=null&&!book.isEmpty())context.getSharedPreferences("reader",0).edit().putBoolean(key(book),true).apply();}
    static boolean consume(Context context,String book){if(book==null||book.isEmpty())return false;SharedPreferences p=context.getSharedPreferences("reader",0);String k=key(book);if(!p.getBoolean(k,false))return false;p.edit().remove(k).apply();return true;}
}
