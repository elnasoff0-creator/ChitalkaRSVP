package ru.reader.rsvp;

import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Low priority, process-owned publication. A durable commit journal and the old
 * indexes reconstruct candidates after death; no Activity or live window is required. */
final class EdgeAutoArchive {
    private static final ScheduledExecutorService lane=Executors.newSingleThreadScheduledExecutor(r->{
        Thread t=new Thread(r,"EdgeAutoArchive");t.setPriority(Thread.MIN_PRIORITY);return t;
    });
    private static final Map<String,Pending> pending=new HashMap<>();
    private static final LinkedHashMap<String,Long> lastProbe=new LinkedHashMap<>();
    private static final Set<String> completed=new HashSet<>(), repairAttempts=new HashSet<>();
    private static boolean launchQueued;
    private static final class Pending {
        final Context context;final String uri;final File folder;String voice;
        final Set<Integer> words=new HashSet<>();
        long generation;boolean recovery;
        Pending(Context c,String u,File f,String v){context=c;uri=u;folder=f;voice=v;generation=DownloadOperationCoordinator.generation("edge:"+u);}
    }
    private static void log(String value){if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_SAVE",value);}
    static void changed(Context c,String uri,File folder,int word,String voice){enqueue(c,uri,folder,word,voice,false);}
    static void probe(Context c,String uri,File folder,int word,String voice){
        // Pump may run many times a second. Only one probe per short word window.
        String key=uri+":"+word/128;long now=android.os.SystemClock.elapsedRealtime();
        synchronized(lastProbe){
            Long last=lastProbe.get(key);if(last!=null&&now-last<15000)return;
            lastProbe.put(key,now);if(lastProbe.size()>512)lastProbe.remove(lastProbe.keySet().iterator().next());
        }
        enqueue(c,uri,folder,word,voice,false);
    }
    static void recoverBook(Context c,String uri,String title,File folder,UnifiedBookSession session,String voice){
        enqueue(c,uri,folder,-1,voice,true);
    }
    private static synchronized void enqueue(Context c,String uri,File folder,int word,String voice,boolean recovery){
        if(uri==null||uri.isEmpty()||folder==null||DownloadOperationCoordinator.blocked("edge:"+uri))return;
        Pending task=pending.get(uri);long gen=DownloadOperationCoordinator.generation("edge:"+uri);
        if(task==null||task.generation!=gen||!task.folder.equals(folder)){
            task=new Pending(c.getApplicationContext(),uri,folder,voice);pending.put(uri,task);
            final Pending submitted=task;lane.schedule(()->drain(submitted),1200,TimeUnit.MILLISECONDS);
        }
        task.voice=voice;task.recovery|=recovery;if(word>=0)task.words.add(word);
    }
    static synchronized void folderChanged(Context c){launchQueued=false;recoverAtLaunch(c);}
    static synchronized void recoverAtLaunch(Context c){
        if(launchQueued)return;launchQueued=true;Context app=c.getApplicationContext();
        lane.schedule(()->{
            try{
                File[] dirs=EdgeBookStorage.booksRoot(app).listFiles(File::isDirectory);if(dirs==null)return;
                String voice=app.getSharedPreferences("reader",0).getString("edge_voice","ru-RU-SvetlanaNeural");
                for(File dir:dirs)try{
                    File meta=new File(dir,"book.json"),folder=new File(dir,"EdgeTTS");
                    if(!meta.isFile()||meta.length()>65536||!folder.isDirectory())continue;
                    byte[] data=new byte[(int)meta.length()];
                    try(DataInputStream in=new DataInputStream(new FileInputStream(meta))){in.readFully(data);}
                    String uri=BookUriMigration.current(app,new JSONObject(new String(data,java.nio.charset.StandardCharsets.UTF_8)).optString("bookUri"));
                    File[] audio=folder.listFiles(f->f.getName().endsWith(".mp3")&&EdgeAudioManager.ready(f));
                    if(!uri.isEmpty()&&audio!=null&&audio.length>0)enqueue(app,uri,folder,-1,voice,true);
                }catch(Exception ex){log("RECOVERY_BOOK_FAILED "+ex.getClass().getSimpleName());}
            }catch(Exception e){log("RECOVERY_SCAN_FAILED "+e.getClass().getSimpleName());}
        },5,TimeUnit.SECONDS);
    }
    private static boolean valid(Pending p,int rev){
        return p.generation==DownloadOperationCoordinator.generation("edge:"+p.uri)&&!DownloadOperationCoordinator.blocked("edge:"+p.uri)&&
            rev==EdgeDictionaryStore.get(p.context).revisionNumber()&&p.folder.isDirectory();
    }
    private static void drain(Pending p){
        synchronized(EdgeAutoArchive.class){if(pending.get(p.uri)!=p)return;pending.remove(p.uri);}
        if(p.generation!=DownloadOperationCoordinator.generation("edge:"+p.uri))return;
        DownloadOperationCoordinator.task("edge:"+p.uri,()->{
            try{
                Context c=p.context;
                if(WebPageImporter.temporary(c,p.uri)||!p.folder.isDirectory())return;
                if(!EdgeFolderPicker.available(c)){log("DEFERRED_FOLDER_PERMISSION");if(EdgeFolderPicker.selected(c)!=null)retry(p,45);return;}
                UnifiedBookSession session=UnifiedBookSession.cachedForArchive(c,p.uri);
                if(session==null){log("RECOVERY_WAIT_BOOK_OPEN");return;}
                ArrayList<Integer> starts=session.ttsWordPositions();BookChapterIndex toc=session.book.chapters;
                TreeSet<Integer> chapters=new TreeSet<>();
                for(int word:p.words)chapters.add(EdgeChapterArchive.chapterFor(toc,starts,word));
                ArrayList<EdgeOfflineIndex.Segment> saved=EdgeAudioManager.segments(p.folder);
                if(p.recovery){
                    for(EdgeOfflineIndex.Segment row:saved)chapters.add(EdgeChapterArchive.chapterFor(toc,starts,row.start));
                    for(JSONObject row:EdgeCommitJournal.rows(p.folder))chapters.add(EdgeChapterArchive.chapterFor(toc,starts,row.optInt("start",0)));
                    if(chapters.isEmpty())chapters.add(EdgeChapterArchive.chapterFor(toc,starts,UnifiedReadingProgress.read(c.getSharedPreferences("reader",0),p.uri,0)));
                }
                Set<String> committed=new HashSet<>();
                for(EdgeOfflineIndex.Segment row:saved)committed.add(row.key);
                for(JSONObject row:EdgeCommitJournal.rows(p.folder))committed.add(row.optString("key"));
                EdgeSpeechTextTransform.Options options=EdgeDictionaryStore.get(c).options().withoutPauseRules();
                for(int chapter:chapters){
                    if(!valid(p,options.revision))return;
                    int from=chapter==0?0:SentenceChunks.lowerBound(starts,toc.get(chapter).startChar);
                    String token=p.uri+"|"+chapter+"|"+p.voice+"|"+options.revision+"|"+p.generation+"|"+EdgeFolderPicker.selected(c);
                    if(completed.contains(token))continue;
                    if(!publish(p,session,options,chapter,committed,token)){
                        // Retry failures even when playback has moved to another chapter.
                        // Missing unheard fragments do not trigger synthesis or polling.
                        if(retryNeeded){Pending one=new Pending(c,p.uri,p.folder,p.voice);one.generation=p.generation;one.words.add(from);retry(one,30);}
                    }
                }
            }catch(Exception e){log("RECOVERY_FAILED "+e.getClass().getSimpleName());retry(p,60);}
        }).run();
    }
    // Only the single archive lane reads/writes this flag.
    private static boolean retryNeeded;
    private static boolean publish(Pending p,UnifiedBookSession session,EdgeSpeechTextTransform.Options options,int chapter,Set<String> committed,String token)throws Exception{
        retryNeeded=false;
        Context c=p.context;BookChapterIndex toc=session.book.chapters;
        ArrayList<Integer> starts=session.ttsWordPositions();String raw=session.book.text;
        if(chapter<0||chapter>=Math.max(1,toc.size()))return false;
        EdgeArchiveLayoutIndex.Entry known=EdgeChapterArchive.layoutIndex(c,p.uri).entries().get(chapter);
        if(known!=null&&!known.readest)return false; // never change a legacy chapter's layout
        if(known!=null&&known.state==2&&EdgeChapterArchive.packedCurrent(c,p.uri,session.book.title,chapter,options.revision)){
            completed.add(token);return true;
        }
        JSONArray rows=new JSONArray();ArrayList<SentenceChunks.Chunk> parts=session.readestChapterGroups(options,chapter);
        // Verify the exact canonical plan, not the current 21-sentence window.
        for(SentenceChunks.Chunk part:parts){
            EdgeSpeechTextTransform.Result result=options.apply(part.text);
            if(result.skipSynthesis()||EdgeReadestPolicy.decorative(part.text))continue;
            String key=result.cacheKey(p.voice,"+0%");File audio=new File(p.folder,key+".mp3");
            if(!EdgeAudioManager.ready(audio)&&!committed.contains(key)){
                log("WAIT_MISSING chapter="+chapter+" word="+part.fromWord);return false;
            }
            int gap=EdgeReadestPolicy.gapAfter(raw,part.toChar,part.text,chapter+1<toc.size()&&part.toChar>=toc.get(chapter+1).startChar-1);
            rows.put(new JSONObject().put("key",key).put("start",part.fromWord).put("end",part.toWord).put("text",part.text).put("readest",true).put("rate","+0%").put("gapMs",gap).put("mapHash",result.mapHash()));
        }
        if(rows.length()==0)return false;
        for(int i=0;i<rows.length();i++){
            if(!valid(p,options.revision))return false;
            JSONObject row=rows.getJSONObject(i);File audio=new File(p.folder,row.getString("key")+".mp3");
            if(EdgeTimingRepair.publishing(audio)){retryNeeded=true;return false;}
            if(EdgeTimingRepair.pending(audio)){
                if(EdgeStreamingService.ownsBook(p.uri)||!EdgeTimingRepair.recover(audio)){retryNeeded=true;return false;}
            }
            if(!EdgeChapterArchive.packedSourceValid(audio,row.getString("text"))){
                // First recover the exact key from an earlier archive, never another voice.
                if(!audio.exists())EdgeChapterArchive.restoreClip(c,p.uri,session.book.title,p.folder,chapter,row.getString("key"),()->valid(p,options.revision));
                if(!EdgeChapterArchive.packedSourceValid(audio,row.getString("text"))){
                    log("FRAGMENT_REPAIR chapter="+chapter+" word="+row.optInt("start"));
                    retryNeeded=repair(p,options,row,audio);return false;
                }
            }
        }
        for(int i=0;i<rows.length();i++){
            if(!valid(p,options.revision))return false;
            JSONObject row=rows.getJSONObject(i);
            EdgeReadestAudio.annotate(new File(p.folder,row.getString("key")+".mp3"),row,row.optInt("gapMs",150));
        }
        if(!valid(p,options.revision))return false;
        int n=EdgeChapterArchive.publishReadestIfMissing(c,p.uri,session.book.title,p.folder,rows,toc,starts,chapter);
        if(n>0){if(completed.size()>4096)completed.clear();completed.add(token);log("CHAPTER_COMMITTED chapter="+chapter);DownloadChangeBus.publish("edge:"+p.uri);return true;}
        log("CHAPTER_COMMIT_RETRY chapter="+chapter+" reason="+EdgeChapterArchive.publicationError());retryNeeded=true;return false;
    }
    /** Only previously completed chapters are repaired, and only while no player
     * owns the file. The old pair remains until a verified replacement is staged. */
    private static boolean repair(Pending p,EdgeSpeechTextTransform.Options options,JSONObject row,File audio)throws Exception{
        if(EdgeStreamingService.ownsBook(p.uri)||EdgeSpeechQueue.interactivePlaybackActive())return true;
        EdgeSpeechTextTransform.Result speech=options.apply(row.getString("text"));
        String stamp=EdgeTimingRepair.stamp(audio,speech.mapHash()),identity=audio.getAbsolutePath()+":"+stamp;
        if(EdgeTimingRepair.staged(audio)&&EdgeTimingRepair.reserve(audio)){
            try{
                if(valid(p,options.revision)&&!EdgeStreamingService.ownsBook(p.uri)&&EdgeTimingRepair.publish(audio,stamp)){
                    EdgeAudioManager.invalidate(p.folder);DownloadChangeBus.publish("edge:"+p.uri);return true;
                }
            }finally{EdgeTimingRepair.release(audio);}
        }
        if(repairAttempts.contains(identity))return false;
        if(!EdgeGenerationGuard.claim(audio.getAbsolutePath()))return true;
        java.util.concurrent.CountDownLatch latch=new java.util.concurrent.CountDownLatch(1);
        final byte[][] bytes={null};final java.util.concurrent.atomic.AtomicReference<List<EdgeWordTimings.Boundary>> boundaries=new java.util.concurrent.atomic.AtomicReference<>(Collections.emptyList());
        EdgeTtsClient client=null;
        try{
            client=EdgeTtsClient.synthesize(speech.spoken,p.voice,"+0%",EdgeSpeechQueue.REPAIR,new EdgeTtsClient.Callback(){
                public void progress(int count,long size){}
                public void finished(byte[] data,int count,String error){finished(data,count,error,Collections.emptyList());}
                public void finished(byte[] data,int count,String error,List<EdgeWordTimings.Boundary> raw){
                    if(error==null){bytes[0]=data;boundaries.set(raw);}latch.countDown();
                }
            });
            if(!latch.await(30,TimeUnit.SECONDS)||bytes[0]==null)return true;
            if(!valid(p,options.revision)||EdgeStreamingService.ownsBook(p.uri)||EdgeSpeechQueue.interactivePlaybackActive())return true;
            if(!speech.coverage(speech.aligned(boundaries.get())).complete()){repairAttempts.add(identity);return false;}
            if(!audio.exists()){
                EdgeSpeechFiles.saveMapped(p.folder,row.getString("key"),row.getString("text"),bytes[0],boundaries.get(),speech.aligned(boundaries.get()),f->speech.storeTimings(f,boundaries.get()));
            }else{
                String prepared=EdgeTimingRepair.prepare(audio,stamp,speech,bytes[0],boundaries.get());
                if(!"staged".equals(prepared)){repairAttempts.add(identity);return false;}
            }
        }finally{if(client!=null)client.cancel();EdgeGenerationGuard.release(audio.getAbsolutePath());}
        if(audio.exists()&&EdgeTimingRepair.staged(audio)&&!EdgeStreamingService.ownsBook(p.uri)&&EdgeTimingRepair.reserve(audio)){
            try{if(valid(p,options.revision))EdgeTimingRepair.publish(audio,stamp);}finally{EdgeTimingRepair.release(audio);}
        }
        EdgeAudioManager.invalidate(p.folder);DownloadChangeBus.publish("edge:"+p.uri);
        repairAttempts.add(identity);return true;
    }
    private static void retry(Pending p,int seconds){
        lane.schedule(()->{
            if(p.generation!=DownloadOperationCoordinator.generation("edge:"+p.uri))return;
            if(p.recovery)enqueue(p.context,p.uri,p.folder,-1,p.voice,true);
            for(int word:p.words)enqueue(p.context,p.uri,p.folder,word,p.voice,false);
        },seconds,TimeUnit.SECONDS);
    }
}
