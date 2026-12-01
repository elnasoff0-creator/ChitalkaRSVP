package ru.reader.rsvp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A single decoder and byte-budgeted process cache for explicit audiobook covers. */
final class AudioArtworkCache {
    interface Callback {void ready(Bitmap image);}
    private static final ExecutorService EXEC=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"audio-artwork");t.setPriority(Thread.NORM_PRIORITY-1);return t;});
    private static final class Entry {final Bitmap bitmap; final String revision; Entry(Bitmap b,String r){bitmap=b;revision=r;}}
    private static final java.util.concurrent.atomic.AtomicLong INVALIDATION=new java.util.concurrent.atomic.AtomicLong();
    private static final Object CACHE_LOCK=new Object();
    private static final LruCache<String,Entry> CACHE=new LruCache<String,Entry>(16*1024*1024){
        @Override protected int sizeOf(String key,Entry value){return value.bitmap.getByteCount();}
    };
    private static final int MAX_COMPRESSED=16*1024*1024;
    private AudioArtworkCache(){}
    static String resolve(Context context,String id,String fallback){
        String uri=context.getSharedPreferences("reader",0).getString("audio_cover:"+id,"");
        if(uri.isEmpty())uri=fallback==null?"":fallback;
        if(uri.isEmpty()&&!id.isEmpty())uri=AudiobookCoverStore.localUri(context,id);
        return uri;
    }
    static void invalidate(String uri){if(uri!=null&&!uri.isEmpty())synchronized(CACHE_LOCK){INVALIDATION.incrementAndGet();CACHE.remove(uri);}}
    /** Invoked from a background worker; synchronized to coalesce duplicate decodes. */
    static synchronized Bitmap get(Context app,String uri){
        if(uri==null||uri.isEmpty())return null;
        long generation=INVALIDATION.get();
        String revision=MediaFactsCache.revision(app,Uri.parse(uri));
        Entry cached=CACHE.get(uri);
        if(cached!=null&&!cached.bitmap.isRecycled()&&revision.equals(cached.revision))return cached.bitmap;
        if(Thread.currentThread().isInterrupted())return null;
        try{
            BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
            BitmapFactory.Options options=new BitmapFactory.Options();
            Bitmap bitmap=null;
            // File descriptor permits two header/decode passes without reopening a seekable file.
            try(android.os.ParcelFileDescriptor fd=app.getContentResolver().openFileDescriptor(Uri.parse(uri),"r")){
                if(fd!=null){BitmapFactory.decodeFileDescriptor(fd.getFileDescriptor(),null,bounds);
                    if(bounds.outWidth>0&&bounds.outHeight>0){options.inSampleSize=sample(bounds);bitmap=BitmapFactory.decodeFileDescriptor(fd.getFileDescriptor(),null,options);}}
            }catch(Exception ignored){}
            // A streaming SAF provider may not expose a seekable descriptor. Bound allocation.
            if(bitmap==null){try(InputStream in=app.getContentResolver().openInputStream(Uri.parse(uri))){
                if(in==null)return null;ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;
                while((n=in.read(buffer))!=-1){if(Thread.currentThread().isInterrupted()||out.size()+n>MAX_COMPRESSED)return null;out.write(buffer,0,n);}
                byte[] bytes=out.toByteArray();BitmapFactory.decodeByteArray(bytes,0,bytes.length,bounds);
                if(bounds.outWidth<=0||bounds.outHeight<=0)return null;
                options.inSampleSize=sample(bounds);bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
            }}
            if(bitmap!=null)synchronized(CACHE_LOCK){if(INVALIDATION.get()==generation&&!Thread.currentThread().isInterrupted())CACHE.put(uri,new Entry(bitmap,revision));}return bitmap;
        }catch(Exception ignored){return null;}
    }
    private static int sample(BitmapFactory.Options bounds){int n=1;while(bounds.outWidth/n>640||bounds.outHeight/n>640)n*=2;return n;}
    static java.util.concurrent.Future<?> request(Context context,String id,String fallback,Callback callback){
        final Context app=context.getApplicationContext();
        return EXEC.submit(()->{if(Thread.currentThread().isInterrupted())return;Bitmap image=get(app,resolve(app,id,fallback));if(!Thread.currentThread().isInterrupted())new Handler(Looper.getMainLooper()).post(()->callback.ready(image));});
    }
    static void backfill(Context context,String id,Runnable complete){
        Context app=context.getApplicationContext();EXEC.execute(()->AudiobookCoverStore.backfillOne(app,id,complete));
    }
}
