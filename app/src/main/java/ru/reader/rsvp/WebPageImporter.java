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
        File dir=new File(c.getFilesDir(),"web_pages");if(!dir.exists()&&!dir.mkdirs())throw new IOException("Не удалось создать каталог");
        String moved=c.getSharedPreferences("web_pages_v200",0).getString("location:"+normalized,"");
        if(!moved.isEmpty())try(InputStream in=c.getContentResolver().openInputStream(Uri.parse(moved))){if(in!=null)return Uri.parse(moved);}catch(Exception ignored){}
        File target=new File(dir,key(normalized)+".html");Uri uri=Uri.fromFile(target);
        if(target.isFile()&&target.length()>0){c.getSharedPreferences("web_pages_v200",0).edit().putString("source:"+uri,normalized).apply();return uri;}
        String title,html,cover;
        try(Response r=HTTP.newCall(new Request.Builder().url(normalized).header("User-Agent","PROChitalka/1.11.201").build()).execute()){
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
            }
        }}catch(Exception ignored){}
        return uri;
    }
    private static byte[] readBounded(InputStream in,int max)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1){if(out.size()+n>max)throw new IOException("Документ превышает допустимый размер");out.write(buffer,0,n);}return out.toByteArray();
    }
}
