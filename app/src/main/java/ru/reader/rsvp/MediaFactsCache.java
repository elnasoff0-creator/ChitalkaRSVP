package ru.reader.rsvp;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Persistent, disposable metadata keyed by source identity and size/mtime. No book contents. */
final class MediaFactsCache implements AutoCloseable {
    private static final int LIMIT=12000;
    private final SharedPreferences prefs;
    private final SharedPreferences.Editor changes;
    private boolean dirty;
    MediaFactsCache(Context context){prefs=context.getSharedPreferences("media_facts_v1",0);changes=prefs.edit();}
    static String revision(Context context,Uri uri){
        if(uri==null)return "";
        try{
            if("file".equalsIgnoreCase(uri.getScheme())){File file=new File(uri.getPath());return file.isFile()&&file.lastModified()>0?file.length()+":"+file.lastModified():"";}
            if(!"content".equalsIgnoreCase(uri.getScheme()))return "";
            try(Cursor c=context.getContentResolver().query(uri,new String[]{DocumentsContract.Document.COLUMN_SIZE,DocumentsContract.Document.COLUMN_LAST_MODIFIED},null,null,null)){
                if(c!=null&&c.moveToFirst()&&!c.isNull(0)&&!c.isNull(1)&&c.getLong(0)>=0&&c.getLong(1)>0)return c.getLong(0)+":"+c.getLong(1);
            }
        }catch(Exception ignored){}
        return "";
    }
    private static String key(String type,String uri){
        try{byte[] bytes=MessageDigest.getInstance("SHA-256").digest(uri.getBytes(StandardCharsets.UTF_8));StringBuilder out=new StringBuilder(type+":");for(byte b:bytes){int n=b&255;out.append(Character.forDigit(n>>>4,16)).append(Character.forDigit(n&15,16));}return out.toString();}
        catch(Exception e){return type+":"+uri;}
    }
    long[] get(String type,String uri,String revision){
        if(revision.isEmpty())return null;
        String raw=prefs.getString(key(type,uri),"");String prefix=revision+"|";
        if(!raw.startsWith(prefix))return null;
        try{String[] fields=raw.substring(prefix.length()).split("\\|");return new long[]{Long.parseLong(fields[0]),Long.parseLong(fields[1])};}catch(Exception ignored){return null;}
    }
    void put(String type,String uri,String revision,long first,long second){
        if(revision.isEmpty()||first<=0||second<0)return;
        changes.putString(key(type,uri),revision+"|"+first+"|"+second);dirty=true;
    }
    @Override public void close(){if(!dirty)return;changes.apply();
        synchronized(MediaFactsCache.class){java.util.Map<String,?> all=prefs.getAll();if(all.size()>LIMIT){SharedPreferences.Editor trim=prefs.edit();int excess=all.size()-LIMIT;for(String key:all.keySet()){if(excess--<=0)break;trim.remove(key);}trim.apply();}}
    }
}
