package ru.reader.rsvp;

import android.content.Context;
import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/** Durable translation download jobs. A chapter has a stable ordinal and its own translated book URI. */
final class TranslationDownloadStore {
    static final String RUNNING="running", PAUSED="paused", FAILED="failed", COMPLETE="complete", QUEUED="queued";
    private static File root(Context c){File f=new File(c.getFilesDir(),"TranslationDownloadsV234");if(!f.isDirectory())f.mkdirs();return f;}
    static String id(String source){try{byte[] hash=MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8));StringBuilder s=new StringBuilder();for(byte b:hash)s.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return s.toString();}catch(Exception e){throw new IllegalArgumentException(e);}}
    private static File file(Context c,String source){return new File(root(c),id(source)+".json");}
    private static JSONObject read(File file){try{if(!file.isFile()||file.length()>4*1024*1024)return null;byte[] b=new byte[(int)file.length()];try(FileInputStream in=new FileInputStream(file)){int off=0,n;while(off<b.length&&(n=in.read(b,off,b.length-off))>0)off+=n;if(off!=b.length)return null;}return new JSONObject(new String(b,StandardCharsets.UTF_8));}catch(Exception e){return null;}}
    private static void write(File f,JSONObject value)throws Exception{File tmp=new File(f.getParentFile(),f.getName()+".part");try(FileOutputStream out=new FileOutputStream(tmp)){out.write(value.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();}if(!tmp.renameTo(f))throw new java.io.IOException("Не удалось записать задание перевода");}
    static synchronized JSONObject get(Context c,String source){JSONObject j=read(file(c,source));return j!=null&&source.equals(j.optString("source"))?j:null;}
    static synchronized List<JSONObject> all(Context c){ArrayList<JSONObject> list=new ArrayList<>();File[] files=root(c).listFiles((dir,name)->name.endsWith(".json"));if(files!=null)for(File f:files){JSONObject j=read(f);if(j!=null&&!j.optString("source").isEmpty())list.add(j);}return list;}
    private static JSONArray chapters(UnifiedBookSession book){JSONArray a=new JSONArray();BookChapterIndex index=book.book.chapters;for(int i=0;i<Math.max(1,index.size());i++){BookChapterIndex.Chapter chapter=index.size()>0?index.get(i):null;JSONObject item=new JSONObject();try{item.put("title",chapter==null?book.book.title:chapter.title).put("start",chapter==null?0:chapter.startChar).put("end",chapter==null?book.book.text.length():chapter.endChar).put("status",QUEUED).put("uri","").put("error","");}catch(Exception ignored){}a.put(item);}return a;}
    static synchronized JSONObject ensure(Context c,UnifiedBookSession book,TranslationSettings settings){try{JSONObject old=get(c,book.uri);String hash=book.contentHash();if(old!=null&&hash.equals(old.optString("hash"))&&settings.provider.equals(old.optString("provider"))&&settings.target.equals(old.optString("target"))&&settings.source.equals(old.optString("language"))&&TranslationProtocol.hash(settings.glossary).equals(old.optString("glossaryHash")))return old;
        JSONObject j=new JSONObject().put("source",book.uri).put("hash",hash).put("title",book.book.title).put("author",book.book.author==null?"":book.book.author).put("provider",settings.provider).put("language",settings.source).put("target",settings.target).put("glossary",settings.glossary).put("glossaryHash",TranslationProtocol.hash(settings.glossary)).put("status",QUEUED).put("chapters",chapters(book)).put("bookUri","").put("updated",System.currentTimeMillis());write(file(c,book.uri),j);return j;
    }catch(Exception e){return null;}}
    static synchronized boolean update(Context c,String source,JSONObject value){try{value.put("updated",System.currentTimeMillis());write(file(c,source),value);DownloadChangeBus.publish("translation:"+id(source));return true;}catch(Exception e){return false;}}
    static synchronized void status(Context c,String source,String status,String error){JSONObject j=get(c,source);if(j==null)return;try{j.put("status",status).put("error",error==null?"":error);update(c,source,j);}catch(Exception ignored){}}
    static synchronized void failed(Context c,String source,String message){status(c,source,FAILED,message);}
    static synchronized void completedChapter(Context c,UnifiedBookSession book,TranslationSettings settings,int character,String uri){ensure(c,book,settings);JSONObject j=get(c,book.uri);if(j==null)return;JSONArray arr=j.optJSONArray("chapters");if(arr==null)return;for(int i=0;i<arr.length();i++){JSONObject chapter=arr.optJSONObject(i);if(chapter!=null&&character>=chapter.optInt("start")&&character<chapter.optInt("end")){try{chapter.put("uri",uri).put("status",COMPLETE).put("error","");update(c,book.uri,j);}catch(Exception ignored){}break;}}}
    /** Reconcile the stable unified book after each completed/deleted chapter. */
    static synchronized String rebuild(Context c,UnifiedBookSession book,TranslationSettings settings)throws Exception{
        JSONObject j=get(c,book.uri);if(j==null)return "";
        String uri=TranslationUnifiedBook.rebuild(c,book,j);
        if(!uri.isEmpty()){
            j.put("bookUri",uri);
            update(c,book.uri,j);
        }else{
            String old=j.optString("bookUri");
            if(!old.isEmpty()){
                removeFromLibrary(c,old);
                File map=TranslatedBookSession.meta(c,old);
                if(map!=null){new File(map.getParentFile(),"book.html").delete();map.delete();map.getParentFile().delete();}
            }
            j.put("bookUri","");update(c,book.uri,j);
        }
        return uri;
    }
    static synchronized void rebuildFromSource(Context c,String source)throws Exception{
        JSONObject j=get(c,source);if(j==null)return;
        UnifiedBookSession book=UnifiedBookSession.open(c,Uri.parse(source));
        rebuild(c,book,settings(c,j));
    }
    static synchronized void complete(Context c,UnifiedBookSession book,TranslationSettings settings,String uri){JSONObject j=ensure(c,book,settings);if(j==null)return;try{j.put("bookUri",uri).put("status",COMPLETE).put("error","");update(c,book.uri,j);}catch(Exception ignored){}}
    static synchronized int done(JSONObject j){int count=0;JSONArray a=j.optJSONArray("chapters");if(a!=null)for(int i=0;i<a.length();i++){JSONObject row=a.optJSONObject(i);if(row!=null&&COMPLETE.equals(row.optString("status"))&&!row.optString("uri").isEmpty())count++;}return count;}
    static synchronized void progress(Context c,String source,int index,int done,int total){
        if(done!=total&&done!=1&&done%10!=0)return;
        JSONObject j=get(c,source);if(j==null)return;JSONArray rows=j.optJSONArray("chapters");
        if(rows==null||index<0||index>=rows.length())return;
        JSONObject row=rows.optJSONObject(index);if(row==null)return;
        try{row.put("blockDone",done).put("blockTotal",total);update(c,source,j);}catch(Exception ignored){}
    }
    static synchronized void resetChapter(Context c,String source,int index,boolean removeFile){JSONObject j=get(c,source);if(j==null)return;JSONArray a=j.optJSONArray("chapters");if(a==null||index<0||index>=a.length())return;JSONObject row=a.optJSONObject(index);if(row==null)return;try{if(removeFile){String uri=row.optString("uri");File meta=TranslatedBookSession.meta(c,uri);if(meta!=null){File folder=meta.getParentFile();new File(folder,"book.html").delete();meta.delete();folder.delete();}}row.put("status",QUEUED).put("uri","").put("error","").put("refresh",true).put("blockDone",0).put("blockTotal",0);j.put("status",PAUSED);update(c,source,j);}catch(Exception ignored){}}
    static synchronized void forget(Context c,String source,boolean files){JSONObject j=get(c,source);if(files&&j!=null){JSONArray a=j.optJSONArray("chapters");if(a!=null)for(int i=0;i<a.length();i++){JSONObject row=a.optJSONObject(i);if(row==null)continue;File m=TranslatedBookSession.meta(c,row.optString("uri"));if(m!=null){new File(m.getParentFile(),"book.html").delete();m.delete();m.getParentFile().delete();}}File m=TranslatedBookSession.meta(c,j.optString("bookUri"));if(m!=null){new File(m.getParentFile(),"book.html").delete();m.delete();m.getParentFile().delete();}}file(c,source).delete();DownloadChangeBus.publish("translation:"+id(source));}
    private static void removeFromLibrary(Context c,String uri){if(uri==null||uri.isEmpty())return;try{android.content.SharedPreferences prefs=c.getSharedPreferences("reader",0);JSONArray old=new JSONArray(prefs.getString("library","[]"));JSONArray next=new JSONArray();for(int i=0;i<old.length();i++){JSONObject row=old.optJSONObject(i);if(row!=null&&!uri.equals(row.optString("uri")))next.put(row);}prefs.edit().putString("library",next.toString()).apply();}catch(Exception ignored){}}
    static TranslationSettings settings(Context c,JSONObject j){TranslationSettings current=TranslationSettings.read(c);return new TranslationSettings(j.optString("provider",current.provider),j.optString("language",current.source),j.optString("target",current.target),j.optString("glossary",current.glossary),current.allowed,current.wifi);}
}
