package ru.reader.rsvp;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/** Retrieve measured durations on demand. Disk access and decoder work never
 * run in the playback callback. Cache identity includes path, size and mtime. */
final class EdgeDurationCache {
    private static final LinkedHashMap<String,Long> values=new LinkedHashMap<String,Long>(128,.75f,true){@Override protected boolean removeEldestEntry(java.util.Map.Entry<String,Long> e){return size()>512;}};
    private static final HashSet<String> pending=new HashSet<>();
    private static final ExecutorService IO=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"edge-duration");t.setPriority(Thread.MIN_PRIORITY);return t;});
    static synchronized long get(Context c,File file){if(file==null)return -1;String rev=file.length()+":"+file.lastModified();String id=file.getAbsolutePath();String key=id+"|"+rev;Long value=values.get(key);if(value!=null)return value;
        if(pending.size()>=48||!pending.add(key))return -1;Context app=c.getApplicationContext();IO.execute(()->{long duration=-1;try(MediaFactsCache cache=new MediaFactsCache(app)){
            long[] previous=cache.get("edge-duration",id,rev);if(previous!=null)duration=previous[0];else{MediaMetadataRetriever r=new MediaMetadataRetriever();try{r.setDataSource(id);String raw=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);if(raw!=null)duration=Long.parseLong(raw);}finally{try{r.release();}catch(Exception ignored){}}if(duration>0&&rev.equals(file.length()+":"+file.lastModified()))cache.put("edge-duration",id,rev,duration,0);}
        }catch(Exception ignored){}finally{synchronized(EdgeDurationCache.class){values.put(key,duration);pending.remove(key);}}});return -1;
    }
}
