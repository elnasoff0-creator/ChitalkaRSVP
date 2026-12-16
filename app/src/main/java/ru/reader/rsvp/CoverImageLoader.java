package ru.reader.rsvp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shared asynchronous cover loader for website audiobook covers and local EPUB/FB2. */
final class CoverImageLoader {
    private static final ExecutorService EXEC=Executors.newFixedThreadPool(3);
    private static final android.os.Handler UI=new android.os.Handler(android.os.Looper.getMainLooper());
    private static final class Artwork {
        final Bitmap bitmap; final String fingerprint;
        Artwork(Bitmap bitmap,String fingerprint){this.bitmap=bitmap;this.fingerprint=fingerprint;}
    }
    private static final LruCache<String,Artwork> MEMORY=new LruCache<String,Artwork>(18*1024){
        @Override protected int sizeOf(String k,Artwork b){return Math.max(1,b.bitmap.getByteCount()/1024);}
    };
    private CoverImageLoader(){}
    static void invalidateLocal(String uri){
        if(uri!=null&&!uri.isEmpty())MEMORY.remove("web:"+uri);
    }
    static void invalidateBook(Context c,String uri){String identity="book:"+TranslationLinks.canonical(c,uri);MEMORY.remove(identity);new File(new File(c.getCacheDir(),"download_covers"),key(identity)+".img").delete();}
    private static Bitmap scaled(byte[] data){
        BitmapFactory.Options check=new BitmapFactory.Options();check.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(data,0,data.length,check);
        if(check.outWidth<=0||check.outHeight<=0)return null;
        BitmapFactory.Options opt=new BitmapFactory.Options();
        int sample=1;while(check.outWidth/sample>500||check.outHeight/sample>700)sample*=2;
        opt.inSampleSize=sample;return BitmapFactory.decodeByteArray(data,0,data.length,opt);
    }
    private static String key(String value){try{
        byte[] sum=MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        StringBuilder b=new StringBuilder();for(int i=0;i<12;i++)b.append(String.format(Locale.ROOT,"%02x",sum[i]&255));return b.toString();
    }catch(Exception ignored){return Integer.toHexString(value.hashCode());}}
    private static void display(ImageView target,Artwork artwork,java.util.function.Consumer<String> ready){
        target.setImageBitmap(artwork.bitmap);target.setVisibility(android.view.View.VISIBLE);
        if(ready!=null)ready.accept(artwork.fingerprint);
    }
    static void show(ImageView target,String url,boolean textBook){show(target,url,textBook,null);}
    /** Optional callback delivers the original bytes' identity only after a successful decode. */
    static void show(ImageView target,String url,boolean textBook,java.util.function.Consumer<String> ready){
        if(url==null||url.isEmpty()){
            if(ready!=null)ready.accept("");
            target.setTag(null);target.setImageDrawable(null);
            target.setVisibility(android.view.View.INVISIBLE);return;
        }
        String identity=(textBook?"book:":"web:")+(textBook?TranslationLinks.canonical(target.getContext(),url):url);
        // RecyclerView may rebind the same image every refresh; keep it without flicker.
        if(ready==null&&identity.equals(target.getTag())&&target.getDrawable()!=null)return;
        target.setTag(null);target.setImageDrawable(null);
        target.setVisibility(android.view.View.INVISIBLE);
        target.setTag(identity);
        Artwork cached=MEMORY.get(identity);
        if(cached!=null){display(target,cached,ready);return;}
        Context app=target.getContext().getApplicationContext();
        EXEC.execute(()->{
            try{
                File folder=new File(app.getCacheDir(),"download_covers");folder.mkdirs();
                File file=new File(folder,key(identity)+".img");byte[] bytes=null;
                if(file.isFile()&&file.length()>30&&file.length()<4*1024*1024){try(InputStream in=new FileInputStream(file)){bytes=BookLoader.readAll(in);}}
                if(bytes==null){
                    if(textBook){
                        String local=url;
                        String format="";
                        if(url.startsWith("wifi-cover:")){
                            int end=url.indexOf(':',11);if(end<0)return;
                            format=url.substring(11,end);local=url.substring(end+1);
                        }
                        if(format.equals("image")){
                            try(InputStream in=app.getContentResolver().openInputStream(Uri.parse(local))){if(in!=null){java.io.ByteArrayOutputStream data=new java.io.ByteArrayOutputStream();byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(data.size()+n>16*1024*1024)return;data.write(buf,0,n);}bytes=data.toByteArray();}}
                        }else if(format.equals("pdf")||format.equals("cbz")||format.equals("cbr")||format.equals("folder")){
                            ComicLibrary.Comic comic=ComicLibrary.find(app,local);
                            if(comic!=null){Bitmap bmp=ComicCovers.cover(app,comic);if(bmp!=null){java.io.ByteArrayOutputStream data=new java.io.ByteArrayOutputStream();bmp.compress(Bitmap.CompressFormat.JPEG,85,data);bytes=data.toByteArray();}}
                        }else if(format.isEmpty()||format.matches("epub|fb2|html|htm")){
                            if(format.isEmpty())bytes=CoverLoader.get(app,local);
                            else try(android.os.ParcelFileDescriptor fd=app.getContentResolver().openFileDescriptor(Uri.parse(local),"r")){
                                if(fd!=null&&fd.getStatSize()>0&&fd.getStatSize()<=32L*1024*1024)bytes=CoverLoader.get(app,local);
                            }
                        }
                        if(bytes==null||bytes.length==0){
                            android.media.MediaMetadataRetriever mm=new android.media.MediaMetadataRetriever();
                            try{mm.setDataSource(app,Uri.parse(local));bytes=mm.getEmbeddedPicture();}catch(Exception ignored){}finally{try{mm.release();}catch(Exception ignored){}}
                        }
                    }else{
                        URI u=new URI(url);
                        if("file".equalsIgnoreCase(u.getScheme())){
                            File local=new File(u);
                            if(!local.isFile()||local.length()>4*1024*1024L||local.length()<30)return;
                            try(InputStream in=new FileInputStream(local)){bytes=BookLoader.readAll(in);}
                        }else if("content".equalsIgnoreCase(u.getScheme())){
                            try(InputStream in=app.getContentResolver().openInputStream(Uri.parse(url))){
                                if(in==null)return;
                                java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
                                while((n=in.read(buf))!=-1){if(out.size()+n>4*1024*1024)return;out.write(buf,0,n);}
                                bytes=out.toByteArray();
                            }
                        }else{
                        if(!"https".equalsIgnoreCase(u.getScheme())||u.getUserInfo()!=null||u.getHost()==null)return;
                        HttpURLConnection c=(HttpURLConnection)u.toURL().openConnection();
                        c.setConnectTimeout(9000);c.setReadTimeout(11000);c.setInstanceFollowRedirects(true);
                        c.setRequestProperty("User-Agent","Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36");
                        String host=u.getHost().toLowerCase(java.util.Locale.ROOT);
                        if(host.equals("knigavuhe.org")||host.endsWith(".knigavuhe.org"))
                            c.setRequestProperty("Referer","https://knigavuhe.org/");
                        if(host.endsWith(".cdnlibs.org")||host.equals("cover.lib.social")||host.equals("ranobelib.me")||host.endsWith(".ranobelib.me"))
                            c.setRequestProperty("Referer","https://ranobelib.me/");
                        try{if(c.getResponseCode()!=200||c.getContentLengthLong()>4*1024*1024)return;
                            if(host.equals("cover.lib.social")||host.endsWith(".cdnlibs.org")){
                                String finalUrl=c.getURL().toString();
                                if(RanobeLibApi.coverUrl(finalUrl).isEmpty())return;
                            }
                            String mime=c.getContentType();if(mime==null||!mime.startsWith("image/"))return;
                            try(InputStream in=c.getInputStream()){
                                java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
                                while((n=in.read(buf))>=0){if(out.size()+n>4*1024*1024)return;out.write(buf,0,n);}bytes=out.toByteArray();
                            }
                        }finally{c.disconnect();}
                        }
                    }
                    // Local cover.jpg remains the source of truth: don't duplicate it into transient cache.
                    if(bytes!=null&&!url.startsWith("file:")&&(!textBook||!CoverLoader.target(app,url).isFile())&&bytes.length>50&&bytes.length<4*1024*1024){try(FileOutputStream out=new FileOutputStream(file)){out.write(bytes);}catch(Exception ignored){}}
                }
                if(bytes==null){failure(target,identity,ready);return;}Bitmap image=scaled(bytes);if(image==null){if(file.isFile())file.delete();failure(target,identity,ready);return;}
                Artwork artwork=new Artwork(image,ReaderCoverIdentity.of(bytes));
                MEMORY.put(identity,artwork);
                UI.post(()->{if(identity.equals(target.getTag()))display(target,artwork,ready);});
            }catch(Exception|OutOfMemoryError ignored){failure(target,identity,ready);}
        });
    }
    private static void failure(ImageView target,String identity,java.util.function.Consumer<String> ready){
        if(ready!=null)UI.post(()->{if(identity.equals(target.getTag()))ready.accept("");});
    }
    static void useReaderFallback(ImageView target,String uri,File source,java.util.function.Consumer<String> ready){
        Context app=target.getContext().getApplicationContext();String identity="book:"+TranslationLinks.canonical(app,uri);
        EXEC.execute(()->{try{
            Artwork existing=MEMORY.get(identity);
            if(existing!=null){UI.post(()->{if(identity.equals(target.getTag()))display(target,existing,ready);});return;}
            if(source.length()<=0||source.length()>15*1024*1024){failure(target,identity,ready);return;}
            byte[] bytes;try(InputStream in=new FileInputStream(source)){bytes=BookLoader.readAll(in);}
            Bitmap bitmap=scaled(bytes);if(bitmap==null){failure(target,identity,ready);return;}
            // Store the original bytes in the existing cover cache, not a second reader-only cache.
            File file=CoverLoader.target(app,uri);
            BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
            if(file.isFile())BitmapFactory.decodeFile(file.getPath(),bounds);
            if(!file.isFile()||bounds.outWidth<=0||bounds.outHeight<=0){
                File temp=File.createTempFile("cover-",".pending",file.getParentFile());
                try{try(FileOutputStream out=new FileOutputStream(temp)){out.write(bytes);}temp.renameTo(file);}finally{temp.delete();}
            }
            Artwork artwork=new Artwork(bitmap,ReaderCoverIdentity.of(bytes));MEMORY.put(identity,artwork);
            UI.post(()->{if(identity.equals(target.getTag()))display(target,artwork,ready);});
        }catch(Exception|OutOfMemoryError ignored){failure(target,identity,ready);}});
    }
}
