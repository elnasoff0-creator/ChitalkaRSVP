package ru.reader.rsvp;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Atomic per-fragment cache; provider/languages/glossary/text enter SHA-256 identity. */
final class TranslationCache {
    private final File root;
    TranslationCache(Context c){root=new File(c.getFilesDir(),"TranslationCacheV1");}
    private File file(String key){return new File(new File(root,key.substring(0,2)),key+".txt");}
    String get(String key){File f=file(key);if(!f.isFile()||f.length()<=0||f.length()>1024*1024)return null;try(FileInputStream in=new FileInputStream(f)){return new String(BookLoader.readAll(in),StandardCharsets.UTF_8);}catch(IOException e){return null;}}
    void put(String key,String text)throws IOException{File dest=file(key);File parent=dest.getParentFile();if(!parent.isDirectory()&&!parent.mkdirs())throw new IOException("Не удалось создать кэш перевода");File temp=File.createTempFile("translation-",".pending",parent);try{try(FileOutputStream out=new FileOutputStream(temp)){out.write(text.getBytes(StandardCharsets.UTF_8));out.getFD().sync();}if(!temp.renameTo(dest)&&!dest.isFile())throw new IOException("Не удалось сохранить перевод");}finally{temp.delete();}}
    void remove(String key){file(key).delete();}
    static void clear(Context c){delete(new File(c.getFilesDir(),"TranslationCacheV1"));}
    private static void delete(File f){File[] children=f.listFiles();if(children!=null)for(File child:children)delete(child);f.delete();}
}
