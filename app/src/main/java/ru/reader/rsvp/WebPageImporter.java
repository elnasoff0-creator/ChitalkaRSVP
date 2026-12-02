package ru.reader.rsvp;

import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import okhttp3.*;

/** Local, inert article snapshot. Never execute remote scripts or bypass access controls. */
final class WebPageImporter {
    static final int MAX_HTML=8*1024*1024;
    private static final OkHttpClient HTTP=new OkHttpClient.Builder().connectTimeout(12,java.util.concurrent.TimeUnit.SECONDS).readTimeout(20,java.util.concurrent.TimeUnit.SECONDS).callTimeout(45,java.util.concurrent.TimeUnit.SECONDS).build();
    private static final java.util.concurrent.ConcurrentHashMap<String,Integer> pins=new java.util.concurrent.ConcurrentHashMap<>();
    static void pin(String uri){pins.merge(uri,1,Integer::sum);}
    static void unpin(String uri){pins.computeIfPresent(uri,(k,n)->n<=1?null:n-1);}
    static void cleanCache(Context c,boolean force){
        android.content.SharedPreferences prefs=c.getSharedPreferences("reader",0);
        if(!force&&!prefs.getBoolean("web_cache_auto",true))return;
        File dir=new File(c.getCacheDir(),"web_pages");File[] files=dir.listFiles(f->f.isFile()&&f.getName().endsWith(".html"));if(files==null)return;
        java.util.Arrays.sort(files,(a,b)->Long.compare(a.lastModified(),b.lastModified()));
        long total=0;for(File f:files)total+=f.length();long limit=prefs.getInt("web_cache_mb",250)*1024L*1024L,age=prefs.getInt("web_cache_days",7)*86400000L;
        for(File f:files){String uri=Uri.fromFile(f).toString();long size=f.length();
            if(!force&&System.currentTimeMillis()-f.lastModified()<age&&total<=limit)continue;
            if(pins.containsKey(uri)||(!force&&uri.equals(prefs.getString("uri",""))))continue;
            if(DownloadOperationCoordinator.writing("edge:"+uri)||DownloadOperationCoordinator.blocked("edge:"+uri)||EdgeFullBookStore.find(c,uri,"")!=null)continue;
            try{LibraryDelete.text(c,uri,title(c,uri));total-=size;{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("CACHE","WEB_EVICT bytes="+size);}}catch(Exception e){{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("CACHE","WARN WEB_EVICT_FAILED type="+e.getClass().getSimpleName());}}
        }
    }
    static boolean temporary(Context c,String uri){
        try{Uri u=Uri.parse(uri);return "file".equals(u.getScheme())&&new File(u.getPath()).getCanonicalFile().getParentFile().equals(new File(c.getCacheDir(),"web_pages").getCanonicalFile());}catch(Exception e){return false;}
    }
    static boolean available(Context c,String uri){try{return temporary(c,uri)&&new File(Uri.parse(uri).getPath()).isFile();}catch(Exception e){return false;}}
    static synchronized String saveLocal(Context c,String uri,String name)throws Exception{
        if(!temporary(c,uri))return uri;
        String url=source(c,uri);if(url.isEmpty())throw new IOException("Временная страница недоступна");
        File src=new File(Uri.parse(uri).getPath()),dir=new File(c.getFilesDir(),"web_pages");
        if(!src.isFile())throw new IOException("Кэш страницы очищен");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Не удалось создать каталог");
        File dest=new File(dir,src.getName());if(dest.exists())throw new IOException("Локальная копия уже существует");
        String next=Uri.fromFile(dest).toString();
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("WEB_SAVE","START bytes="+src.length());}
        File part=File.createTempFile("save-",".part",dir);
        try{try(InputStream in=new FileInputStream(src);FileOutputStream out=new FileOutputStream(part)){out.write(readBounded(in,MAX_HTML));out.getFD().sync();}
            if(part.length()!=src.length()||!part.renameTo(dest))throw new IOException("Не удалось сохранить копию");
        }finally{part.delete();}
        android.content.SharedPreferences prefs=c.getSharedPreferences("reader",0);
        org.json.JSONArray rows=new org.json.JSONArray(prefs.getString("library","[]"));
        org.json.JSONObject row=new org.json.JSONObject().put("uri",uri).put("title",name).put("format","HTML").put("wordCount",prefs.getInt("book_words:"+uri,0)).put("openedAt",System.currentTimeMillis());
        boolean present=false;for(int i=0;i<rows.length();i++){org.json.JSONObject x=rows.optJSONObject(i);if(x!=null&&uri.equals(x.optString("uri"))){present=true;break;}}
        if(!present)rows.put(row);if(!prefs.edit().putString("library",rows.toString()).commit())throw new IOException("Не удалось сохранить запись");
        BookUriMigration.text(c,uri,next);
        relocate(c,uri,next);
        EdgeFullBookStore.Job job=EdgeFullBookStore.find(c,next,name);
        if(job!=null){job.uri=next;EdgeFullBookStore.save(job);}
        // Rewrite the cached Edge metadata to the current readable URI.
        DownloadsRepository.storeEdgeMeta(EdgeBookStorage.bookFolder(c,next,name),next,name,prefs.getInt("book_words:"+next,0));
        ReaderBookCache.invalidate(c,Uri.parse(uri));
        File oldCover=CoverLoader.target(c,uri);if(oldCover.exists()&&!oldCover.delete()){if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("FILE","WARN WEB_COVER_DELETE_FAILED");}
        if(src.exists()&&!src.delete()){if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("FILE","WARN WEB_CACHE_DELETE_FAILED");}
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("WEB_SAVE","COMPLETE bytes="+dest.length());}return next;
    }
    static String key(String url)throws Exception{
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));StringBuilder out=new StringBuilder();for(byte b:digest)out.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return out.toString();
    }
    static String source(Context c,String uri){return c.getSharedPreferences("web_pages_v200",0).getString("source:"+uri,"");}
    static String title(Context c,String uri,String html){
        if(source(c,uri).isEmpty())return "";
        String saved=c.getSharedPreferences("web_pages_v200",0).getString("title:"+uri,"");
        if(!saved.isEmpty())return saved;
        Document doc=Jsoup.parse(html);org.jsoup.nodes.Element h=doc.selectFirst("h1");
        return h!=null&&!h.text().trim().isEmpty()?h.text().trim():doc.title().trim();
    }
    static String title(Context c,String uri){return c.getSharedPreferences("web_pages_v200",0).getString("title:"+uri,"");}
    static String resolveTitle(Context c,String uri){
        String title=title(c,uri);if(!title.isEmpty()||source(c,uri).isEmpty())return title;
        try(InputStream in=c.getContentResolver().openInputStream(Uri.parse(uri))){if(in==null)return "";
            title=title(c,uri,new String(readBounded(in,MAX_HTML),StandardCharsets.UTF_8));
            if(!title.isEmpty())c.getSharedPreferences("web_pages_v200",0).edit().putString("title:"+uri,title).commit();
        }catch(Exception ignored){}return title;
    }
    static synchronized void relocate(Context c,String oldUri,String newUri)throws IOException{
        String url=source(c,oldUri);if(url.isEmpty())return;String name=title(c,oldUri);
        if(!c.getSharedPreferences("web_pages_v200",0).edit().remove("source:"+oldUri).remove("title:"+oldUri).putString("source:"+newUri,url).putString("title:"+newUri,name).putString("location:"+url,newUri).commit())throw new IOException("Не сохранена ссылка веб-страницы");
        File old=CoverLoader.target(c,oldUri),next=CoverLoader.target(c,newUri);
        if(old.isFile())try(FileInputStream in=new FileInputStream(old);FileOutputStream out=new FileOutputStream(next)){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);}
    }
    static synchronized void delete(Context c,String uri)throws Exception{
        String url=source(c,uri);if(url.isEmpty())throw new IOException("Не найдена веб-страница");
        LibraryDelete.deleteFile(c,uri);
        if(!c.getSharedPreferences("web_pages_v200",0).edit().remove("source:"+uri).remove("title:"+uri).remove("location:"+url).commit())throw new IOException("Не удалены метаданные страницы");
    }
    static synchronized Uri open(Context c,String raw)throws Exception{
        HttpUrl url=HttpUrl.parse(raw.trim());if(url==null||!url.username().isEmpty()||!url.password().isEmpty())throw new IOException("Введите корректный HTTP(S)-адрес");
        String normalized=url.newBuilder().fragment(null).build().toString();
        File dir=new File(c.getCacheDir(),"web_pages");if(!dir.exists()&&!dir.mkdirs())throw new IOException("Не удалось создать каталог");
        String moved=c.getSharedPreferences("web_pages_v200",0).getString("location:"+normalized,"");
        if(!moved.isEmpty())try(InputStream in=c.getContentResolver().openInputStream(Uri.parse(moved))){if(in!=null)return Uri.parse(moved);}catch(Exception ignored){}
        File target=new File(dir,key(normalized)+".html");Uri uri=Uri.fromFile(target);
        File old=new File(new File(c.getFilesDir(),"web_pages"),key(normalized)+".html");
        if(old.isFile()&&old.length()>0){Uri oldUri=Uri.fromFile(old);c.getSharedPreferences("web_pages_v200",0).edit().putString("source:"+oldUri,normalized).apply();return oldUri;}
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("WEB_IMPORT","START work="+key(normalized).substring(0,12));}
        if(target.isFile()&&target.length()>0){target.setLastModified(System.currentTimeMillis());c.getSharedPreferences("web_pages_v200",0).edit().putString("source:"+uri,normalized).apply();{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("WEB_IMPORT","CACHE_HIT bytes="+target.length());}return uri;}
        String title,html,cover;
        try(Response r=HTTP.newCall(new Request.Builder().url(normalized).header("User-Agent","PROChitalka/1.11.215").build()).execute()){
            if(!r.isSuccessful())throw new IOException("HTTP "+r.code());ResponseBody body=r.body();if(body==null)throw new IOException("Нет содержимого");
            MediaType type=body.contentType();if(type!=null&&!type.subtype().contains("html"))throw new IOException("Ссылка ведёт не на HTML-страницу");
            Document doc;try(InputStream in=body.byteStream()){doc=Jsoup.parse(new ByteArrayInputStream(readBounded(in,MAX_HTML)),type==null||type.charset()==null?null:type.charset().name(),r.request().url().toString());}
            WebPageContentExtractor.Result extracted=WebPageContentExtractor.extract(doc,url.host());
            title=extracted.title;html=extracted.html;cover=extracted.cover;
        }
        File tmp=File.createTempFile("page-",".part",dir);
        try{try(FileOutputStream out=new FileOutputStream(tmp)){out.write(html.getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
            if(!tmp.renameTo(target))throw new IOException("Не удалось сохранить страницу");
        }finally{tmp.delete();}
        c.getSharedPreferences("web_pages_v200",0).edit().putString("source:"+uri,normalized).putString("title:"+uri,title).commit();
        if(!cover.isEmpty())try{try(Response response=HTTP.newCall(new Request.Builder().url(cover).build()).execute()){
            ResponseBody b=response.body();if(response.isSuccessful()&&b!=null&&b.contentType()!=null&&"image".equals(b.contentType().type())){
                byte[] bytes=readBounded(b.byteStream(),2*1024*1024);try(FileOutputStream out=new FileOutputStream(CoverLoader.target(c,uri.toString()))){out.write(bytes);}
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("WEB_COVER_LOADED","bytes="+bytes.length);}
            }
        }}catch(Exception failure){{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("COVER","WARN WEB_COVER_FAILED type="+failure.getClass().getSimpleName());}}
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("WEB_IMPORT","CACHE_CREATED bytes="+target.length());}
        return uri;
    }
    private static byte[] readBounded(InputStream in,int max)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1){if(out.size()+n>max)throw new IOException("Документ превышает допустимый размер");out.write(buffer,0,n);}return out.toByteArray();
    }
}
