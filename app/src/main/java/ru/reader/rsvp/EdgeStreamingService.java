package ru.reader.rsvp;

import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;


import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Bounded Quickify-inspired prefetch scheduler with live Media3 streaming.
 * Up to six nearby candidates are cache-checked; the shared priority queue
 * leases at most four reusable WebSockets with at most two speculative jobs.
 */
public final class EdgeStreamingService extends Service {
    public interface Observer {void onChanged();}
    public static final String ACTION_BEGIN="ru.reader.rsvp.edge.download.BEGIN";
    public static final String EXTRA_FORCE_EDGE="force_edge_user_choice";
    public static final String ACTION_PREFETCH="ru.reader.rsvp.edge.download.PREFETCH";
    public static final String ACTION_RESUME_FROM_BACKUP="ru.reader.rsvp.edge.RESUME_BACKUP";
    public static final String EXTRA_URI="book_uri";
    public static final String EXTRA_ANCHOR="anchor_word";
    private static volatile EdgeStreamingService current;
    static boolean ownsBook(String uri){EdgeStreamingService s=current;return s!=null&&uri.equals(s.bookUri);}
    static boolean pendingPlay(String uri){EdgeStreamingService s=current;return s!=null&&uri.equals(s.requestedPlayBook);}
    static final String EXTRA_AUTOPLAY="edge_auto_play";
    static final String ACTION_PLAY_REQUEST="ru.reader.rsvp.edge.PLAY_REQUEST";
    static final String ACTION_PAUSE_REQUEST="ru.reader.rsvp.edge.PAUSE_REQUEST";
    private volatile String requestedPlayBook="";
    private void requestPlayback(String uri,int word){
        if(uri==null||uri.isEmpty())return;
        requestedPlayBook=uri;active=true;idlePrefetchRequested=false;main.removeCallbacks(idleExpiry);
        DownloadArchiveStore.reactivateEdge(this,uri);
        DownloadsRepository.showEdge(this,uri);
        openBook(uri,word);
        deliverPlaybackRequest();
    }
    private void deliverPlaybackRequest(){
        if(player==null||requestedPlayBook.isEmpty())return;
        String requested=requestedPlayBook;
        if(!requested.equals(bookUri)&&!requested.equals(pendingBookUri))return;
        if(requested.equals(pendingBookUri))activatePreparedBook();
        if(!requested.equals(bookUri))return;
        requestedPlayBook="";player.prepareBook("edge:"+requested);
        player.play();ensurePlaySelection();
        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_LIFECYCLE","PLAY_REQUEST_DELIVERED");
    }
    static void quiesce(String uri)throws Exception{
        EdgeStreamingService s=current;if(s==null)return;
        java.util.concurrent.FutureTask<Boolean> task=new java.util.concurrent.FutureTask<>(()->{
            if(!uri.equals(s.bookUri))return false;
            s.setActive(false);s.main.removeCallbacks(s.saveIndex);
            ++s.bookLoadGeneration;s.dictionaryGeneration.incrementAndGet();
            for(java.util.concurrent.atomic.AtomicBoolean permit:s.lazyCommitPermits.values())permit.set(false);
            s.lazyCommitPermits.clear();s.lazyPending.clear();s.liveJobs.clear();
            s.bookReady=false;s.loadingBook=false;s.pendingBookUri="";s.bookUri="";s.directory=null;
            if(s.player!=null)s.player.clearQueue();return true;
        });
        s.main.post(task);
        task.get(10,java.util.concurrent.TimeUnit.SECONDS);
        // File writers use the per-work generation barrier; unrelated executors need not drain.
    }
    private void work(java.util.concurrent.ExecutorService lane,String uri,Runnable task){
        lane.execute(DownloadOperationCoordinator.task("edge:"+uri,task));
    }
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    // Urgent seeks cannot wait behind optional background indexing jobs.
    private final ExecutorService rangeUrgentIo=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"EdgeRangeSeek");t.setPriority(Thread.NORM_PRIORITY);return t;
    });
    private final ExecutorService rangeBackgroundIo=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"EdgeRangeBackground");t.setPriority(Thread.MIN_PRIORITY);return t;
    });
    // Speech-only, bounded verification never blocks Media3, the active synthesis lane or disk IO.
    private final ExecutorService dictionaryScan=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"EdgeDictionaryRefresh");t.setPriority(Thread.MIN_PRIORITY);return t;
    });
    private final java.util.concurrent.atomic.AtomicInteger dictionaryGeneration=new java.util.concurrent.atomic.AtomicInteger();
    private boolean previousChaptersPending;
    private volatile boolean interactiveListening;
    private final BroadcastReceiver dictionaryReceiver=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(EdgeDictionaryStore.ACTION_CHANGED.equals(intent.getAction())){
                main.post(()->refreshSettings());
            }
        }
    };
    // SAF chapter publication must never hold the active speech/cache IO queue.
    private final ExecutorService clipRestore=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"EdgeClipRestore");t.setPriority(Thread.NORM_PRIORITY);return t;
    });
    private final ExecutorService chapterWriter=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"EdgeChapterPublisher");t.setPriority(Thread.MIN_PRIORITY);return t;
    });
    // Metadata-only SAF work is isolated from synthesis, restoration and publication.
    private final ExecutorService archiveProbe=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"EdgeArchiveProbe");t.setPriority(Thread.NORM_PRIORITY);return t;
    });
    private final ExecutorService archiveScan=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"EdgeArchiveLayoutScan");t.setPriority(Thread.MIN_PRIORITY);return t;
    });
    private long archiveScanGeneration=-1;
    private void refreshArchiveLayout(long generation){
        if(destroyed||generation!=bookLoadGeneration||!bookReady||archiveScanGeneration==generation)return;
        archiveScanGeneration=generation;
        final String uri=bookUri,name=title;
        work(archiveScan,uri,()->{
            EdgeChapterArchive.refreshLayout(this,uri,name,
                ()->generation==bookLoadGeneration&&!Thread.currentThread().isInterrupted());
            main.post(()->{if(!destroyed&&generation==bookLoadGeneration){
                migrateNextChapter(generation,new java.util.HashSet<>());
                scheduleArchivedDictionaryUpdate();
            }});
        });
    }
    /** Convert one old chapter at a time, only while Edge playback is idle.
     * Live playback always retains priority; stop when the book changes.
     */
    private void migrateNextChapter(long generation,java.util.Set<Integer> attempted){
        if(destroyed||generation!=bookLoadGeneration||!bookReady)return;
        if(interactiveListening||player!=null&&player.playRequested()){
            main.postDelayed(()->migrateNextChapter(generation,attempted),10000L);return;
        }
        final String uri=bookUri,name=title;final File local=directory;
        final BookChapterIndex toc=chapters;final ArrayList<Integer> starts=publicationOffsets;
        java.util.Map<Integer,EdgeArchiveLayoutIndex.Entry> hints=EdgeChapterArchive.layoutIndex(this,uri).entries();
        int candidate=-1;
        for(int number:new java.util.TreeSet<>(hints.keySet()))
            if(hints.get(number).state==1&&!attempted.contains(number)){candidate=number;break;}
        if(candidate<0)return;
        final int number=candidate;
        work(chapterWriter,uri,()->{
            boolean migrated=EdgeChapterArchive.migratePackedChapter(this,uri,name,local,toc,starts,number,
                ()->generation==bookLoadGeneration&&!interactiveListening&&!Thread.currentThread().isInterrupted());
            main.post(()->{
                if(destroyed||generation!=bookLoadGeneration)return;
                if(migrated||!interactiveListening)attempted.add(number);
                main.postDelayed(()->migrateNextChapter(generation,attempted),1500L);
            });
        });
    }
    private int archivedDictionaryGeneration=-1;
    /** Queue only already-saved Readest chapters that have an outdated dictionary.
     * Existing durable bulk jobs restore matching keys and synthesize only misses.
     */
    private void scheduleArchivedDictionaryUpdate(){
        if(destroyed||!bookReady||directory==null||EdgeFolderPicker.selected(this)==null)return;
        final int revision=EdgeDictionaryStore.get(this).revisionNumber();
        final int generation=dictionaryGeneration.get();
        if(archivedDictionaryGeneration==generation)return;
        archivedDictionaryGeneration=generation;
        final long bookGeneration=bookLoadGeneration;
        final String uri=bookUri,name=title,voiceName=voice();
        final int chapter=EdgeChapterArchive.chapterFor(chapters,offsets,anchorWord);
        work(archiveScan,uri,()->{
            java.util.Map<Integer,Integer> revisions=EdgeChapterArchive.savedReadestRevisions(this,uri,name,
                ()->bookGeneration==bookLoadGeneration&&generation==dictionaryGeneration.get());
            java.util.ArrayList<Integer> changed=new java.util.ArrayList<>();
            for(java.util.Map.Entry<Integer,Integer> entry:revisions.entrySet())if(entry.getValue()!=revision)changed.add(entry.getKey());
            changed.sort((a,b)->Integer.compare(a==chapter?-1:a<chapter?Integer.MAX_VALUE/2+a:a,
                b==chapter?-1:b<chapter?Integer.MAX_VALUE/2+b:b));
            main.post(()->{
                if(destroyed||generation!=dictionaryGeneration.get()||bookGeneration!=bookLoadGeneration||changed.isEmpty())return;
                try{
                    int[] requested=new int[changed.size()];for(int i=0;i<requested.length;i++)requested[i]=changed.get(i);
                    Intent intent=new Intent(this,EdgeFullBookService.class).setAction(EdgeFullBookService.ADD)
                        .putExtra(EdgeFullBookService.EXTRA_URI,uri).putExtra(EdgeFullBookService.EXTRA_TITLE,name)
                        .putExtra(EdgeFullBookService.EXTRA_VOICE,voiceName).putExtra(EdgeFullBookService.EXTRA_RATE,"+0%")
                        .putExtra(EdgeFullBookService.EXTRA_CHAPTERS,requested);
                    if(android.os.Build.VERSION.SDK_INT>=26)startForegroundService(intent);else startService(intent);
                }catch(Exception e){if(ReaderDiagnosticLog.enabled())Log.w("EdgeChapterArchive","Dictionary update deferred",e);}
            });
        });
    }
    // MP3 decode must never hold the queue responsible for producing playable files.
    private final ExecutorService tailAnalysis=Executors.newSingleThreadExecutor(r->{
        Thread thread=new Thread(r,"EdgeCoverage");
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });
    private final Runnable saveIndex=this::persistNow;
    private final ArrayList<Integer> offsets=new ArrayList<>();
    private final ArrayList<SentenceChunks.Chunk> sentenceParts=new ArrayList<>();
    private SentenceIndex sentenceIndex=SentenceIndex.fromText("");
    private final TtsSentenceHistory sentenceHistory=new TtsSentenceHistory();
    private int cachedSavedPercent=0;
    private boolean calculatingCoverage=false;
    private long lastCoverageCheck=0;
    private final ArrayList<Clip> archive=new ArrayList<>();
    // The complete, sentence-indexed catalogue is independent of which MP3 has been cached.
    private final Map<Integer,Clip> byStart=new HashMap<>();
    /** Only the currently needed speech fragments carry expensive offset maps. */
    private final LinkedHashMap<Clip,EdgeSpeechTextTransform.Result> preparedSpeech=
        new LinkedHashMap<Clip,EdgeSpeechTextTransform.Result>(20,0.75f,true){
            @Override protected boolean removeEldestEntry(Map.Entry<Clip,EdgeSpeechTextTransform.Result> e){
                return size()>20;
            }
        };
    private EdgeSpeechTextTransform.Options speechOptions;
    private String speechRevision="";
    private long restoreStartedAt=0L;
    private long trackReadyLoggedAt=-1L;
    private static final long IDLE_REUSE_MS=120000L;
    private String lastTransitionWaitKey="";
    private long lastTransitionWaitAtMs;
    private long lastTransitionStallLoggedAtMs;
    private void invalidateSpeech(){
        speechOptions=null;speechRevision="";preparedSpeech.clear();
    }
    private String revision(){
        if(speechOptions==null){
            speechOptions=EdgeDictionaryStore.get(this).options();
            speechRevision=speechOptions.fingerprint()+"|"+voice()+"|"+rate();
        }
        return speechRevision;
    }
    private final ExecutorService indexWriter=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"EdgeIndexWriter");t.setPriority(Thread.MIN_PRIORITY);return t;
    });
    private final ExecutorService timingRepairIo=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"EdgeTimingRepair");t.setPriority(Thread.MIN_PRIORITY);return t;
    });
    private EdgeTtsClient timingRepairRequest;
    private volatile long timingRepairSerial;
    private boolean timingRepairBusy,timingCommitQueued;
    private String timingRepairIdentity="",lastDeferredRepairKey="";
    private long lastDeferredRepairAt;
    private final java.util.LinkedHashSet<String> timingRepairAttempts=new java.util.LinkedHashSet<>();
    private void cancelTimingRepair(){
        ++timingRepairSerial;timingRepairBusy=false;
        if(timingRepairRequest!=null){timingRepairAttempts.remove(timingRepairIdentity);timingRepairRequest.cancel();timingRepairRequest=null;}
        timingRepairIdentity="";
    }
    private void publishTimingRepair(Clip clip){
        if(timingCommitQueued||directory==null||player==null||clip.key.isEmpty()||player.hasAudioKey(clip.key))return;
        long now=SystemClock.elapsedRealtime();
        if(now<clip.nextRepairPublishProbe)return;
        clip.nextRepairPublishProbe=now+1500L;
        File audio=new File(directory,clip.key+".mp3");
        if(EdgeTimingRepair.publishing(audio)||(!EdgeTimingRepair.pending(audio)&&!EdgeTimingRepair.staged(audio)))return;
        // Recover an interrupted pair even when the audio buffer is low; ordinary
        // optional repair commits yield until playback has spare capacity.
        if(!EdgeTimingRepair.pending(audio)&&player.playRequested()&&!player.repairHasHeadroom())return;
        final String uri=bookUri,id="edge:"+uri,key=clip.key;
        final long generation=DownloadOperationCoordinator.generation(id);
        final EdgeSpeechTextTransform.Options options=speechOptions;
        if(options==null||!EdgeTimingRepair.reserve(audio))return;
        timingCommitQueued=true;
        // Reservation is established on the player thread before dispatch. No
        // new track can attach this pair until the worker has released it.
        timingRepairIo.execute(()->{
            boolean committed=false,exclusive=false;
            try{
                if(generation!=DownloadOperationCoordinator.generation(id)||!DownloadOperationCoordinator.tryEnterExclusive(id))return;
                exclusive=true;
                if(generation!=DownloadOperationCoordinator.generation(id))return;
                if(EdgeTimingRepair.pending(audio)&&!EdgeTimingRepair.recover(audio))return;
                EdgeSpeechTextTransform.Result speech=optionsFor(clip,options).apply(clip.text);
                committed=EdgeTimingRepair.publish(audio,EdgeTimingRepair.stamp(audio,speech.mapHash()));
                if(committed)EdgeAudioManager.invalidate(audio.getParentFile());
            }catch(Exception e){{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_REPAIR","COMMIT_FAILED start="+clip.start);}}
            finally{
                final boolean published=committed;
                EdgeTimingRepair.release(audio);if(exclusive)DownloadOperationCoordinator.leaveExclusive(id);
                main.post(()->{
                    timingCommitQueued=false;
                    if(destroyed||!uri.equals(bookUri)||generation!=DownloadOperationCoordinator.generation(id))return;
                    if(published&&key.equals(clip.key)){
                        clip.file=audio;clip.bytes=audio.length();
                        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_REPAIR","COMMITTED start="+clip.start);}
                        scheduleRepairedFragment(clip,audio);scheduleReadestPublication(clip,true);
                    }
                    if(active)pump();else if(idlePrefetchRequested)warmCurrent();
                });
            }
        });
    }
    private void scheduleRepairedFragment(Clip clip,File audio){
        final String uri=bookUri,bookTitle=title,key=clip.key;
        final int start=clip.start,end=clip.end;
        if(WebPageImporter.temporary(this,uri))return;
        final int chapter=EdgeChapterArchive.chapterFor(chapters,offsets,start);
        if(chapter<0)return;
        work(chapterWriter,uri,()->{
            String result=EdgeChapterArchive.publishTimingRepair(getApplicationContext(),uri,bookTitle,chapter,key,start,end,audio);
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_REPAIR","SAF_RESULT start="+start+" outcome="+result);}
        });
    }
    /** Repair only the clip actually inspected by the reader. A known-bad
     * provider result is attempted once per cache fingerprint, not per UI tick.
     * Never delete or replace audio which Media3 may still be reading. */
    boolean requestTimingRepair(Clip clip,File file,EdgeSpeechTextTransform.Result speech,EdgeWordTimings.TimingRead read){
        if(clip==null||file==null||speech==null||!read.repairRequired()||
                read.coverage.expected.length!=clip.end-clip.start||destroyed||!bookReady||
                timingRepairBusy||timingCommitQueued||!active||player==null||!player.playRequested()||directory==null||
                !file.equals(clip.file)||!file.isFile()||EdgeTimingRepair.pending(file)||
                !speech.cacheKey(voice(),rateFor(clip)).equals(clip.key)||!EdgeSpeechQueue.allowPrefetch()||
                !(clip.key+":"+clip.start).equals(player.currentKey()))return false;
        if(!player.repairHasHeadroom()){
            long now=SystemClock.elapsedRealtime();String deferred=clip.key+":"+clip.start;
            if(!deferred.equals(lastDeferredRepairKey)||now-lastDeferredRepairAt>=5000L){
                lastDeferredRepairKey=deferred;lastDeferredRepairAt=now;
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_REPAIR","DEFERRED_LOW_BUFFER start="+clip.start+" phase=request");}
            }
            return false;
        }
        final String uri=bookUri,id="edge:"+uri,key=clip.key;
        final long generation=DownloadOperationCoordinator.generation(id);
        if(DownloadOperationCoordinator.blocked(id))return false;
        final String stamp=EdgeTimingRepair.stamp(file,speech.mapHash());
        final String identity=file.getAbsolutePath()+":"+stamp;
        if(EdgeTimingRepair.attempted(file,stamp)||!timingRepairAttempts.add(identity))return true;
        // Bound memory independently of the size of the book.
        if(timingRepairAttempts.size()>512)timingRepairAttempts.remove(timingRepairAttempts.iterator().next());
        final long serial=++timingRepairSerial;
        timingRepairBusy=true;timingRepairIdentity=identity;
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_REPAIR","REQUEST start="+clip.start+" missing="+read.coverage.missing+" status="+read.status);}
        timingRepairRequest=EdgeTtsClient.synthesize(speech.spoken,voice(),rateFor(clip),EdgeSpeechQueue.REPAIR,new EdgeTtsClient.Callback(){
            @Override public void progress(int count,long bytes){}
            @Override public void finished(byte[] data,int count,String error){finished(data,count,error,Collections.emptyList());}
            @Override public void finished(byte[] data,int count,String error,List<EdgeWordTimings.Boundary> raw){
                main.post(()->{
                    if(serial!=timingRepairSerial||destroyed||!uri.equals(bookUri)||generation!=DownloadOperationCoordinator.generation(id))return;
                    timingRepairRequest=null;
                    if(error!=null){timingRepairBusy=false;{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_REPAIR","NETWORK_FAILED start="+clip.start);}return;}
                    work(timingRepairIo,uri,()->{
                        String result="cancelled";
                        try{
                            if(serial==timingRepairSerial&&generation==DownloadOperationCoordinator.generation(id))
                                result=EdgeTimingRepair.prepare(file,stamp,speech,data,raw);
                        }catch(Exception e){result="stage_failed";}
                        final String outcome=result;
                        main.post(()->{
                            if(serial!=timingRepairSerial||destroyed||!uri.equals(bookUri)||generation!=DownloadOperationCoordinator.generation(id))return;
                            timingRepairBusy=false;
                            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_REPAIR","RESULT start="+clip.start+" outcome="+outcome+" raw="+raw.size());}
                            if("staged".equals(outcome)&&key.equals(clip.key)){
                                publishTimingRepair(clip);
                                if(EdgeTimingRepair.staged(file)){if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_REPAIR","DEFERRED_ACTIVE_TRACK start="+clip.start);}
                            }
                        });
                    });
                });
            }
        });
        return true;
    }
    private void prepareClip(Clip clip){
        if(clip==null)return;
        String revision=revision();
        if(revision.equals(clip.revision)){
            publishTimingRepair(clip);
            // A whole-book download may commit audio after this fragment was
            // prepared. Probe only on demand, and not on every 180-ms UI tick.
            long now=SystemClock.elapsedRealtime();
            if(!clip.ignored && directory!=null && !clip.key.isEmpty() &&
                    !clip.ready() && now-clip.lastDiskProbe>1200L){
                clip.lastDiskProbe=now;
                File file=new File(directory,clip.key+".mp3");
                if(EdgeAudioManager.ready(file)){
                    clip.file=file;clip.bytes=file.length();firstTrackReady(clip,"cache");
                }
            }
            return;
        }
        long started=SystemClock.elapsedRealtime();
        EdgeSpeechTextTransform.Result speech=optionsFor(clip,speechOptions).apply(clip.text);
        String newKey=speech.cacheKey(voice(),rateFor(clip));
        if(!newKey.equals(clip.key)){
            clip.file=null;clip.bytes=0;clip.failures=0;
            clip.awaitingUserRetry=false;clip.retryAt=0;
        }
        clip.key=newKey;
        clip.lastDiskProbe=SystemClock.elapsedRealtime();
        clip.revision=revision;
        clip.ignored=speech.skipSynthesis()||(clip.readest&&EdgeReadestPolicy.decorative(clip.text));
        preparedSpeech.put(clip,speech);
        publishTimingRepair(clip);
        if(!clip.ignored && directory!=null && !clip.ready()){
            File audio=new File(directory,newKey+".mp3");
            if(EdgeAudioManager.ready(audio)){
                clip.file=audio;clip.bytes=audio.length();pendingStarts.remove(clip.start);
                firstTrackReady(clip,"cache");
            }
        }
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("READER_STARTUP","clip_prepare_ms="+
            (SystemClock.elapsedRealtime()-started)+" start="+clip.start);}
        {if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.stage("CLIP_PREPARED","duration_ms="+
            (SystemClock.elapsedRealtime()-started)+" cached="+clip.ready());}
    }
    private EdgeSpeechTextTransform.Result speechFor(Clip clip){
        prepareClip(clip);
        EdgeSpeechTextTransform.Result speech=preparedSpeech.get(clip);
        if(speech==null){speech=optionsFor(clip,speechOptions).apply(clip.text);preparedSpeech.put(clip,speech);}
        return speech;
    }
    private void firstTrackReady(Clip clip,String source){
        if(clip==null||trackReadyLoggedAt>=0||!active && !idlePrefetchRequested)return;
        if(clip.start!=anchorWord && !(clip.start<=anchorWord && clip.end>anchorWord))return;
        trackReadyLoggedAt=SystemClock.elapsedRealtime();
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("READER_STARTUP","first_track_ready source="+source+
            " start="+clip.start+" since_restore_ms="+
            (restoreStartedAt<=0?0:trackReadyLoggedAt-restoreStartedAt));}
        {if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.stage("TRACK_READY","source="+source);}
        final long generation=bookLoadGeneration;
        main.postDelayed(()->refreshArchiveLayout(generation),1000L);
    }
    /** Playing clip and a bounded, cache-first window of nearby candidates. */
    private final LinkedHashMap<String,LiveJob> liveJobs=new LinkedHashMap<>();
    private int prefetchForStart=-1,prefetchIssued;
    private long nextBufferLogAt;

    private static final class LiveJob {
        final Clip clip;
        final File folder;
        final String fileId,bookId;
        EdgeSpeechTextTransform.Result speech;
        volatile boolean networkDone,networkFailed;
        volatile boolean firstAudioNotified;
        boolean attached;
        EdgeTtsClient request;
        EdgeLiveBuffer buffer;
        volatile List<EdgeWordTimings.Word> timings=Collections.emptyList();
        volatile boolean promoted;
        int lastMappedMarks;
        EdgeSpeechTextTransform.Result.LiveAlignment alignment;
        LiveJob(Clip clip,File folder,String bookId){
            this.clip=clip;this.folder=folder;this.bookId=bookId;
            fileId=new File(folder,clip.key+".mp3").getAbsolutePath();
        }
    }

    // Previous foreground download requests are not resumed during listening.
    private final LinkedHashSet<Integer> pendingStarts=new LinkedHashSet<>();
    private int priorityStart=-1;
    private int selectedSeekWord=-1;
    // A selected sentence may start *inside* a cached multi-sentence MP3.
    // Preserve its word anchor across Media3's asynchronous track callback,
    // which otherwise resets anchorWord to the older clip's first word.
    private int replayStartWord=-1;
    private String replayTrackKey="";
    // Explicit UI/MediaSession sentence selections are distinct from progress
    // callbacks. ReaderActivity can follow them without accepting older tracks.
    private long selectionSerial=0L;
    private int lastSelectedWord=-1;
    public long selectionSerial(){return selectionSerial;}
    public int lastSelectedWord(){return lastSelectedWord;}
    // A tap may arrive before the asynchronous chapter index finishes loading.
    private int deferredSelectedWord=-1;
    private final ArrayList<Clip> selectedOverrides=new ArrayList<>();

    private final ArrayList<Observer> observers=new ArrayList<>();
    private volatile String bookUri="";private String title="",bookText="",error="";
    private String pendingBookUri="";private int pendingBookWord=0;
    // Set before failing a live buffer so Media3's generic I/O error cannot
    // accidentally surface the same HTTP 429 as a user-visible Toast.
    private volatile boolean lastHttp429;
    private boolean backupTtsActivated;
    private boolean resumeAfterBackupPending;
    private void startBackupTtsForFailedClip(Clip failed, boolean deterministicFailure){
        if(backupTtsActivated||!active||failed==null||player==null||!player.playRequested())return;
        android.content.SharedPreferences pref=getSharedPreferences("reader",0);
        if(!pref.getBoolean("edge_backup_tts_enabled",false)||bookUri==null||bookUri.isEmpty())return;
        int playingStart=player.currentStartWord();
        if(playingStart>=0&&playingStart!=failed.start)return;
        // On the first stream Media3 may not yet have a current track.
        if(playingStart<0&&(anchorWord<failed.start||anchorWord>=failed.end))return;
        if(failed.failures<2&&!deterministicFailure){
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE","fallback_deferred retries="+failed.failures);}
            return;
        }
        backupTtsActivated=true;
        final int word=Math.max(0,failed.start);
        String fallbackEngine=pref.getString("edge_backup_tts_engine","");
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE","FALLBACK_ACTIVATED start="+word);}
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_SWITCH","TTS_FALLBACK_ACTIVATED after_edge_failure=true");}
        {if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.cancelled("edge_failure_fallback");}
        // Pause Edge before handing off the same sentence to Android TTS.
        player.pause();
        try{
            startService(new Intent(this,AudioPlaybackService.class)
                .setAction(AudioPlaybackService.TTS).putExtra("bookUri",bookUri)
                .putExtra("word_index",word).putExtra("auto_on_selection",true)
                .putExtra("fallback_engine_override",fallbackEngine));
        }catch(Exception ex){
            backupTtsActivated=false;
            error="Не удалось запустить резервный TTS";
            changed();
        }
    }

    private BookChapterIndex chapters=BookChapterIndex.empty();
    // Only requested clips are ever recovered from SAF. One attempt per key/revision.
    private final java.util.HashSet<String> lazyAttempted=new java.util.HashSet<>();
    private final java.util.HashSet<String> lazyPending=new java.util.HashSet<>();
    private final java.util.HashSet<String> lazyForeground=new java.util.HashSet<>();
    private final java.util.HashMap<String,java.util.concurrent.atomic.AtomicBoolean>
        lazyCommitPermits=new java.util.HashMap<>();
    private File directory;
    private boolean bookReady,active,destroyed,playerBound,idlePrefetchRequested;
    private boolean loadingBook,partialGroups;
    private volatile long bookLoadGeneration;
    // Range-index jobs are independent of MP3 synthesis and never retain an Activity.
    private UnifiedBookSession rangeSession;
    private EdgeSpeechTextTransform.Options rangeOptions;
    private EdgeSpeechLayout rangeLayout;
    private String rangeSignature="";
    private final java.util.HashSet<Integer> rangePending=new java.util.HashSet<>();
    private volatile int rangePriorityEpoch;
    private boolean rangeEnabled;


    private void requestEdgeRange(int target,boolean urgent){
        if(!rangeEnabled||rangeSession==null||directory==null||destroyed||!bookReady)return;
        int word=Math.max(0,Math.min(offsets.size()-1,target));
        if(baseClipAt(word)!=null)return;
        final int sentence=word; // queue identity; natural boundary is resolved on the worker
        if(sentence<0||rangePending.contains(sentence)||(!urgent&&rangePending.size()>=4))return;
        rangePending.add(sentence);
        final long generation=bookLoadGeneration;
        final int epoch=rangePriorityEpoch;
        final String uri=bookUri,signature=rangeSignature;
        final File folder=directory;
        final UnifiedBookSession session=rangeSession;
        final EdgeSpeechTextTransform.Options options=rangeOptions;
        final EdgeSpeechLayout layout=rangeLayout;
        final java.util.Set<Integer> readest=readestChapters;
        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_STARTUP",
            "INDEX_RANGE_REQUESTED word="+word+" priority="+(urgent?"seek":"background"));
        work(urgent?rangeUrgentIo:rangeBackgroundIo,uri,()->{
            try{
                if(!urgent)Thread.sleep(150);
                if(generation!=bookLoadGeneration||epoch!=rangePriorityEpoch)return;
                long start=SystemClock.elapsedRealtime();
                int boundary=session.sentenceIndex().beginning(word);
                File cache=new File(new File(new File(folder,"edge-ranges-v236"),signature),"s"+boundary);
                ArrayList<SentenceChunks.Chunk> parts=EdgeGroupIndexCache.read(cache,signature,
                    session.book.text,session.words.size());
                boolean reused=parts!=null;
                if(parts==null)parts=session.edgeWindow(options,layout,word,readest);
                final ArrayList<SentenceChunks.Chunk> ready=parts;
                final boolean cacheHit=reused;
                main.post(()->{
                    if(destroyed||generation!=bookLoadGeneration||!uri.equals(bookUri)||
                        !rangeEnabled||epoch!=rangePriorityEpoch)return;
                    rangePending.remove(sentence);
                    addEdgeRange(ready);
                    if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_STARTUP",
                        "INDEX_RANGE_READY word="+word+" groups="+ready.size()+
                        " cached="+cacheHit+" duration_ms="+(SystemClock.elapsedRealtime()-start));
                    if(deferredSelectedWord>=0 && baseClipAt(deferredSelectedWord)!=null){
                        int pending=deferredSelectedWord;deferredSelectedWord=-1;setAnchor(pending,true);
                    }
                    warmCurrent();pump();changed();
                });
                if(!cacheHit&&!ready.isEmpty())work(indexWriter,uri,()->{
                    if(cache.isDirectory()||cache.mkdirs())EdgeGroupIndexCache.write(cache,signature,session.book.text,ready);
                });
            }catch(InterruptedException stopped){Thread.currentThread().interrupt();}
            catch(Exception failure){main.post(()->{
                if(generation==bookLoadGeneration&&epoch==rangePriorityEpoch&&uri.equals(bookUri)){
                    rangePending.remove(sentence);
                    error="Ошибка индексации текущего фрагмента: "+failure.getMessage();changed();
                }
            });}
        });
    }
    private void addEdgeRange(ArrayList<SentenceChunks.Chunk> parts){
        if(parts==null||parts.isEmpty())return;
        int added=0;
        for(SentenceChunks.Chunk part:parts){
            boolean intersects=false;
            for(SentenceChunks.Chunk prior:sentenceParts){
                if(prior.fromWord<part.toWord&&part.fromWord<prior.toWord){intersects=true;break;}
            }
            if(intersects)continue;
            sentenceParts.add(part);
            Clip clip=newClip(part);archive.add(clip);byStart.put(clip.start,clip);added++;
        }
        if(added>0){
            java.util.Comparator<SentenceChunks.Chunk> byWord=
                java.util.Comparator.comparingInt(part->part.fromWord);
            sentenceParts.sort(byWord);
            archive.sort(java.util.Comparator.comparingInt(clip->clip.start));
        }
    }

    private int anchorWord;
    private EdgePlaybackService player;
    // Initialized after active/player: Java rejects field reads of later declarations
    // inside a field-initializer lambda (illegal forward reference).
    private final Runnable idleExpiry=()->{
        if(!active && requestedPlayBook.isEmpty() && (player==null||!player.playRequested()))stopSelf();
    };
    private final EdgePlaybackStallGuard stallGuard=new EdgePlaybackStallGuard();
    private void recoverStalledPlayback(){
        if(destroyed||!active||!bookReady||player==null||!player.stallRecoveryAllowed()||
            backupTtsActivated||EdgeSpeechQueue.remainingMs()>0||DownloadOperationCoordinator.blocked("edge:"+bookUri)){
            stallGuard.suspend();return;
        }
        Clip clip=clipAt(anchorWord);
        if(clip==null||clip.ignored||lazyPending.contains(bookUri+"|"+clip.key)||
            clip.lastDiskProbe==Long.MAX_VALUE||clip.retryAt>SystemClock.elapsedRealtime()||
            error.contains("Предложение превышает")){
            stallGuard.suspend();return;
        }
        String key=clip.key+":"+clip.start;
        boolean matching=key.equals(player.currentKey());
        LiveJob live=liveFor(clip);
        // A completed stream is being committed by the disk executor. Do not cancel its publication.
        if(live!=null&&live.networkDone){stallGuard.suspend();return;}
        long bytes=live==null||live.buffer==null?0:live.buffer.available();
        boolean playing=matching&&player.isPlaying();
        // An ENDED track with a ready successor is handled by the existing transition recovery.
        if(!stallGuard.observe(bookUri+"|"+selectionSerial,key,matching?player.positionMs():-1,
                bytes,playing,SystemClock.elapsedRealtime()))return;
        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("PLAYER","STALL_WATCHDOG start="+clip.start+
            " position_ms="+(matching?player.positionMs():-1)+" bytes="+bytes+
            " waiting_retry="+clip.awaitingUserRetry+" live="+(live!=null));
        if(matching&&clip.ready()&&player.restartStalledCachedTrack(key)){
            if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("PLAYER","STALL_RECOVERY cached_seek");
            return;
        }
        if(live==null&&!clip.ready()&&!matching){
            clip.awaitingUserRetry=false;clip.retryAt=0;error="";
            if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("PLAYER","STALL_RECOVERY retry_current");
            pump();return;
        }
        if(live!=null&&!live.networkDone){
            // Preserve the currently spoken sentence rather than advancing to the next one.
            int word=matching?currentSpeechWord():anchorWord;
            liveJobs.remove(live.fileId,live);
            if(live.buffer!=null)live.buffer.fail(new java.io.IOException("Stalled Edge stream"));
            if(live.request!=null)live.request.cancel();
            if(matching)player.evictFailedLive(key);
            if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("PLAYER","STALL_RECOVERY replay_sentence="+word);
            setAnchor(word,true,true);
            return;
        }
        // Cache commit may have failed after the stream completed. Never skip this sentence.
        if(live==null&&!clip.ready()&&clip.awaitingUserRetry){
            int word=matching?currentSpeechWord():anchorWord;
            if(matching)player.evictFailedLive(key);
            setAnchor(word,true,true);
        }
    }
    private final Runnable refreshReady=new Runnable(){@Override public void run(){
        if(destroyed)return;
        if(bookReady&&directory!=null&&active){
            recoverEndedTransition();
            recoverStalledPlayback();
            if(player!=null&&!player.playRequested())warmCurrent();
            pump();
        }else stallGuard.suspend();
        if(active&&bookReady&&player!=null&&player.isPlaying()&&offsets.size()>0){
            int word=currentSpeechWord();
            UnifiedReadingProgress.save(EdgeStreamingService.this,bookUri,word,offsets.size(),currentSharedChapter(word),true);
        }
        main.postDelayed(this,2500);
    }};
    private final BroadcastReceiver switchReceiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            // Switching to local TTS stops sound, not previously requested downloads.
            if(AudioModeCoordinator.STOP_EDGE.equals(i.getAction()))changed();
        }
    };

    private int experimentSignature=-1;
    private java.util.Set<Integer> readestChapters=Collections.emptySet(),trimChapters=Collections.emptySet();
    private final ExecutorService readestPrep=Executors.newSingleThreadExecutor();
    private int pcmPending;
    private int requestedExperiment(){return EdgeReadestPolicy.playbackMode(getSharedPreferences("reader",0).getBoolean(EdgeReadestPolicy.TRIM,false));}
    private EdgeSpeechTextTransform.Options optionsFor(Clip clip,EdgeSpeechTextTransform.Options options){return clip.readest?options.withoutPauseRules():options;}
    private String rateFor(Clip c){return c.readest?"+0%":rate();}
    private Clip newClip(SentenceChunks.Chunk part){Clip c=new Clip(part.fromWord,part.toWord,part.text,"");int chapter=EdgeReadestChapterPlan.chapter(chapters,part.fromChar);c.readest=readestChapters.contains(chapter);c.trim=trimChapters.contains(chapter);c.gap=EdgeReadestPolicy.gapAfter(bookText,part.toChar,part.text,chapter+1<chapters.size()&&part.toChar>=chapters.get(chapter+1).startChar-1);return c;}
    private int gapFor(Clip c){return c.gap;}
    private void releaseClip(Clip c){if(c.prepared!=null){c.prepared.delete();c.prepared=null;}}
    private void clearSelectedOverrides(){for(Clip c:selectedOverrides)releaseClip(c);selectedOverrides.clear();}
    private void removeSelectedOverrides(java.util.function.Predicate<Clip> predicate){selectedOverrides.removeIf(c->{if(!predicate.test(c))return false;releaseClip(c);return true;});}
    private void releaseClipPreparation(){for(Clip c:archive)if(c.prepared!=null){c.prepared.delete();c.prepared=null;}for(Clip c:selectedOverrides)if(c.prepared!=null){c.prepared.delete();c.prepared=null;}}
    public static final class Clip {
        public final int start,end;
        public final String text;
        public String key;
        String revision="";
        boolean ignored;
        int gap=150;boolean readest,trim,prepPending;String prepFailed="",prepIdentity="";EdgeReadestAudio.Prepared prepared;
        public File file;
        public long bytes;
        long lastDiskProbe=0L,nextRepairPublishProbe=0L;
        public int chunks,failures;
        public long retryAt;
        public boolean played;
        public boolean awaitingUserRetry;
        Clip(int start,int end,String text,String key){this.start=start;this.end=end;this.text=text;this.key=key;}
        public boolean ready(){return file!=null&&file.isFile()&&file.length()>1500&&!EdgeTimingRepair.publishing(file)&&!EdgeTimingRepair.pending(file);}
        Clip copy(){Clip c=new Clip(start,end,text,key);c.revision=revision;c.ignored=ignored;c.readest=readest;c.trim=trim;c.gap=gap;c.file=file;c.bytes=bytes;c.chunks=chunks;c.played=played;c.failures=failures;c.awaitingUserRetry=awaitingUserRetry;return c;}
    }
    public final class LocalBinder extends Binder { public EdgeStreamingService getService(){return EdgeStreamingService.this;} }
    private final IBinder binder=new LocalBinder();
    private long playlistEpoch;
    private final EdgePlaybackService.Listener listener=new EdgePlaybackService.Listener(){
        @Override public void onTrackChanged(int start,int end,String key,boolean completedPrevious){
            final long eventEpoch=playlistEpoch;
            main.post(()->{if(eventEpoch!=playlistEpoch||!bookReady||player==null||!key.equals(player.currentKey())){{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL","STALE_CALLBACK_REJECTED start="+start);}return;}
                // A delayed transition from the old playlist must not undo a tap.
                if(selectedSeekWord>=0 && clipAt(selectedSeekWord)!=null &&
                        start!=clipAt(selectedSeekWord).start)return;
                if(completedPrevious){
                    Clip previous=clipAt(anchorWord);
                    if(previous!=null&&start!=previous.start&&!canAdvanceAcrossIgnored(previous.end,start)){
                        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","AUDIO_RANGE_GAP_PREVENTED expected="+previous.end+" actual="+start);}
                        playlistEpoch++;anchorWord=previous.end;
                        player.clearTracksForSelection();player.play();pump();return;
                    }
                    if(previous!=null&&previous.start!=start)previous.played=true;
                    for(Clip c:archive)if(c.end==start)c.played=true;
                }
                removeSelectedOverrides(c->start>=c.end);
                if(key.equals(replayTrackKey) && replayStartWord>=start && replayStartWord<end){
                    anchorWord=replayStartWord; // The clip's earlier sentences are not the selection.
                }else{
                    replayStartWord=-1;replayTrackKey="";
                    anchorWord=start;
                }
                UnifiedReadingProgress.save(EdgeStreamingService.this,bookUri,anchorWord,offsets.size(),
                    currentSharedChapter(anchorWord),true);
                persist();pump();
            });
        }
        /** A playlist without an attached next item reaches STATE_ENDED.
         * An idempotent coordinator handles both callback and lost-callback recovery. */
        @Override public void onTrackFinished(int start,int end,String key){
            final long eventEpoch=playlistEpoch;
            main.post(()->{if(eventEpoch==playlistEpoch)advanceAfterTrack(start,end,key,"media3");});
        }
        @Override public void onTrackPlaybackError(int start,int end,String key,
                boolean cachedFile,String errorCode){
            final long eventEpoch=playlistEpoch;
            main.post(()->{if(eventEpoch==playlistEpoch&&player!=null&&key.equals(player.currentKey()))recoverFailedTrack(start,end,key,cachedFile,errorCode);});
        }
        @Override public void onPlaybackStateChanged(){main.post(()->{
            interactiveListening=active && player!=null && player.playRequested();
            EdgeSpeechQueue.setInteractivePlayback(interactiveListening);
        // Fail closed during preparation or seek; pump reopens the bulk lane
        // only after checking the contiguous ready-audio window.
        if(!interactiveListening||player==null||!player.isPlaying())EdgeSpeechQueue.setReaderHeadroom(false);
            if(bookReady){
                pump();
                // Past chapters cannot consume CPU while interactive listening is active.
                if(previousChaptersPending && (player==null||!player.playRequested()))
                    scheduleDictionaryScan(true);
            }
        });}
    };
    /** Move the cursor only once, after the matching audible track has ended.
     * Duplicate notifications and user seeks must not skip entire sentences. */
    private void advanceAfterTrack(int start,int end,String key,String source){
        if(destroyed||!active||!bookReady||player==null||!player.playRequested()||
                start<0||end<=start)return;
        if(anchorWord>=end){
            // The first callback has already advanced the cursor; re-pump only.
            if(player.isAtEnd())pump();
            return;
        }
        if(anchorWord<start)return; // A manual selection superseded the event.
        // A late completion from an older playlist/voice may have identical word
        // bounds. Only the exact current media key is authorised to advance.
        if(!key.equals(player.currentKey()))return;
        Clip finished=clipAt(start);
        if(finished!=null&&finished.end==end)finished.played=true;
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","CLIP_FINISHED start="+start+" end="+end+
            " source="+source);}
        {if(ReaderDiagnosticLog.enabled()) EdgeTtsDiagnostics.trackEnded(key);}
        removeSelectedOverrides(c->end>=c.end);
        selectedSeekWord=-1;replayStartWord=-1;replayTrackKey="";
        anchorWord=end;
        lastTransitionWaitKey="";
        persist();
        if(player.finishSleepAtChapterEnd(end)||end>=offsets.size()){
            player.pause();changed();return;
        }
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","NEXT_CLIP_SELECTED word="+end);}
        pump();
    }
    /** Media3 can finish before the next cached/live source is attached. The
     * normal callback is immediate; this low-frequency safety net only covers
     * an actual ENDED state with Play still requested. */
    private void recoverEndedTransition(){
        if(!active||!bookReady||player==null||!player.playRequested()||!player.isAtEnd())return;
        int start=player.currentStartWord(),end=player.currentEndWord();
        if(start<0||end<=start)return;
        long now=SystemClock.elapsedRealtime();
        if(now-lastTransitionStallLoggedAtMs>=8000L){
            lastTransitionStallLoggedAtMs=now;
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","TRANSITION_STALLED at_end="+end);}
        }
        if(anchorWord<end)advanceAfterTrack(start,end,player.currentKey(),"watchdog");
        else if(anchorWord==end)pump();
    }
    /** Recover one corrupt cached file, or wait for the active WebSocket's own
     * completion callback to retry a failed streaming source. */
    private void recoverFailedTrack(int start,int end,String key,boolean cachedFile,String errorCode){
        if(destroyed||!active||!bookReady||player==null||!player.playRequested())return;
        Clip clip=clipAt(start);
        if(clip==null||clip.end!=end||anchorWord<start||anchorWord>=end)return;
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","TRANSITION_STALLED playback_error="+errorCode+
            " start="+start+" cached="+cachedFile);}
        if(!cachedFile){
            // A decoder or loader failure can happen independently from the
            // WebSocket callback. EdgeSpeechEngine.cancel() does not call
            // Callback.finished(), so explicitly release the job here.
            LiveJob live=liveFor(clip);
            if(live!=null){
                // The network completion owns retry/cooldown when it already failed.
                if(live.networkFailed)return;
                liveJobs.remove(live.fileId,live);
                if(live.buffer!=null)live.buffer.fail(new java.io.IOException("Edge playback source failed"));
                if(live.request!=null)live.request.cancel();
            }
            playlistEpoch++;player.evictFailedLive(key);
            clip.failures++;
            if(clip.failures>1){
                clip.awaitingUserRetry=true;
                error="Edge TTS: ошибка декодирования или ожидания MP3";
                startBackupTtsForFailedClip(clip,true);
                if(!backupTtsActivated)player.pause();
                changed();
            }else{
                clip.awaitingUserRetry=false;
                clip.retryAt=SystemClock.elapsedRealtime()+750L;
                main.postDelayed(()->{
                    if(destroyed||!active||player==null||!player.playRequested()||
                        anchorWord<start||anchorWord>=end)return;
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","TRANSITION_RECOVERED retry_stream="+start);}
                    pump();
                },800L);
            }
            return;
        }
        if(clip.failures>=1){
            clip.awaitingUserRetry=true;
            error="Edge TTS: повреждённый MP3 не удалось восстановить";
            startBackupTtsForFailedClip(clip,true);
            if(!backupTtsActivated)player.pause();
            changed();return;
        }
        clip.failures++;
        if(!player.evictCachedTrack(key))return;
        final File failedFile=clip.file;
        clip.file=null;clip.bytes=0;
        // Block a disk probe from re-attaching this corrupt MP3 while the
        // background executor is still deleting/quarantining it.
        clip.awaitingUserRetry=true;
        clip.lastDiskProbe=Long.MAX_VALUE;
        work(io,bookUri,()->{
            if(failedFile!=null){
                failedFile.delete();
                EdgeTimingRepair.discard(failedFile);
                EdgeWordTimings.sidecar(failedFile).delete();
            }
            main.post(()->{
                if(destroyed||!bookReady||anchorWord<start||anchorWord>=end)return;
                clip.lastDiskProbe=SystemClock.elapsedRealtime();
                clip.awaitingUserRetry=false;
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","TRANSITION_RECOVERED resynthesize="+start);}
                pump();
            });
        });
    }
    private final ServiceConnection playbackConnection=new ServiceConnection(){
        @Override public void onServiceConnected(ComponentName n,IBinder b){
            player=((EdgePlaybackService.LocalBinder)b).getService();
            player.addListener(listener);
            player.setResumeSelection(EdgeStreamingService.this::selectSentenceOnResume);
            player.setPauseSelection(EdgeStreamingService.this::capturePausedSentence);
            player.setSentenceNavigation(EdgeStreamingService.this::navigateSentence);
            if(!bookUri.isEmpty())player.prepareBook("edge:"+bookUri);
            deliverPlaybackRequest();
            if(resumeAfterBackupPending && active){
                resumeAfterBackupPending=false;
                player.play();
            }
            // Service and player can bind in either order. Warm exactly one clip,
            // only when TTS is active and the user has not pressed Play.
            warmCurrent();
            pump();
        }
        @Override public void onServiceDisconnected(ComponentName n){player=null;}
    };
    @Override public void onCreate(){super.onCreate();current=this;
        EdgeSettings.migrate(getSharedPreferences("reader",0));
        io.execute(()->EdgeReadestAudio.cleanupLegacy(getApplicationContext()));
        // v2 keeps only explicit Retry-After deadlines. Discard legacy synthetic
        // 30-minute exponential blocking from pre-v1.11.92 versions.
        EdgeSpeechQueue.restoreCooldown(getSharedPreferences("reader",0)
                .getLong("edge_v2_retry_after_epoch_ms",0));
        main.postDelayed(refreshReady,2500);
        playerBound=bindService(new Intent(this,EdgePlaybackService.class),playbackConnection,BIND_AUTO_CREATE);
        IntentFilter filter=new IntentFilter(AudioModeCoordinator.STOP_EDGE);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(switchReceiver,filter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(switchReceiver,filter);
        IntentFilter dictionaryFilter=new IntentFilter(EdgeDictionaryStore.ACTION_CHANGED);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(dictionaryReceiver,dictionaryFilter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(dictionaryReceiver,dictionaryFilter);
    }
    @Override public IBinder onBind(Intent i){return binder;}
    @Override public boolean onUnbind(Intent intent){
        // A mode switch unbinds ReaderActivity, but should not destroy the
        // prepared book index. The idle lease is capped to avoid memory leaks.
        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_LIFECYCLE","STREAM_UI_UNBOUND active="+active+" requested="+(player!=null&&player.playRequested()));
        if(!active&&requestedPlayBook.isEmpty())main.postDelayed(idleExpiry,IDLE_REUSE_MS);
        return super.onUnbind(intent);
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent!=null&&ACTION_PLAY_REQUEST.equals(intent.getAction())){
            requestPlayback(intent.getStringExtra(EXTRA_URI),intent.getIntExtra(EXTRA_ANCHOR,0));
        }else if(intent!=null&&ACTION_PAUSE_REQUEST.equals(intent.getAction())){
            String uri=intent.getStringExtra(EXTRA_URI);
            if(uri!=null&&uri.equals(requestedPlayBook))requestedPlayBook="";
            if(player!=null&&uri!=null&&("edge:"+uri).equals(player.currentBookId()))player.pause();
            if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_LIFECYCLE","USER_PAUSE_COMMAND");
        }else if(intent!=null && ACTION_RESUME_FROM_BACKUP.equals(intent.getAction())){
            // Local TTS has finished its current chunk. Return to Edge only at a
            // sentence boundary, preserving the exact next-word selection.
            String uri=intent.getStringExtra(EXTRA_URI);
            if(uri!=null&&!uri.isEmpty()){
                int next=Math.max(0,intent.getIntExtra(EXTRA_ANCHOR,0));
                main.removeCallbacks(idleExpiry);
                active=true;backupTtsActivated=false;
                // Queue the explicit playback request until the bound Media3 service exists.
                resumeAfterBackupPending=player==null;
                openBook(uri,next);
                if(player!=null)player.prepareBook("edge:"+uri);
                setAnchor(next,true);
                if(player!=null)player.play();
                pump();
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE","fallback_restored word="+next);}
            }
        }else if(intent!=null && ACTION_BEGIN.equals(intent.getAction())){
            resumeAfterBackupPending=false;
            main.removeCallbacks(idleExpiry);
            if(!active){trackReadyLoggedAt=-1L;restoreStartedAt=SystemClock.elapsedRealtime();}
            idlePrefetchRequested=false;
            String uri=intent.getStringExtra(EXTRA_URI);
            if(uri!=null&&!uri.isEmpty())openBook(uri,intent.getIntExtra(EXTRA_ANCHOR,0));
            active=true;
            backupTtsActivated=false;
            if(intent.getBooleanExtra(EXTRA_FORCE_EDGE,false)){
                // Ignore late callbacks from the previous failed Edge attempt.
                cancelLiveExcept(null);liveJobs.clear();
                error="";lastHttp429=false;
                int selected=Math.max(0,intent.getIntExtra(EXTRA_ANCHOR,anchorWord));
                Clip current=bookReady?clipAt(selected):null;
                if(current!=null){current.failures=0;current.retryAt=0;
                    current.awaitingUserRetry=false;}
                // A reselected Edge mode must not replay the dead Media3 track.
                // setAnchor clears the previous queue and selects a full sentence.
                setAnchor(selected,true);
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_SWITCH","TTS_EDGE_ACTIVATED forced=true cooldown_ms="+
                    EdgeSpeechQueue.remainingMs());}
            }else {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_SWITCH","TTS_EDGE_ACTIVATED forced=false");}
            if(uri!=null&&!uri.isEmpty())DownloadsRepository.showEdge(this,uri);
            if(intent.getBooleanExtra(EXTRA_AUTOPLAY,false))requestPlayback(uri,intent.getIntExtra(EXTRA_ANCHOR,0));
            pump();
        }else if(intent!=null && ACTION_PREFETCH.equals(intent.getAction()) && !active){
            String uri=intent.getStringExtra(EXTRA_URI);
            if(uri!=null&&!uri.isEmpty()&&
                getSharedPreferences("reader",0).getBoolean("edge_warm_reader",true)){
                idlePrefetchRequested=true;
                openBook(uri,intent.getIntExtra(EXTRA_ANCHOR,0));
                warmCurrent();
            }
        }
        return START_NOT_STICKY;
    }
    private void changed(){for(Observer o:new ArrayList<>(observers))o.onChanged();}
    public void addObserver(Observer o){if(o!=null&&!observers.contains(o))observers.add(o);if(o!=null)o.onChanged();}
    public void removeObserver(Observer o){observers.remove(o);}
    public boolean isReady(){return bookReady;}
    public boolean isActive(){return active;}
    public String error(){return error;}
    public boolean lastRateLimit(){return lastHttp429;}
    public String playbackStatus(){
        if(player!=null&&player.isPlaying())return "";
        if(lastHttp429){long wait=EdgeSpeechQueue.remainingMs();
            if(wait>0)return "Edge TTS: ожидание ("+((wait+999)/1000)+" с)";
            return player!=null&&player.playRequested()?"Edge TTS: повтор запроса":"Edge TTS: нажмите Play для повтора";
        }
        if(!error.isEmpty())return "Edge TTS: нажмите Play для повтора";
        if(player!=null&&player.playRequested()&&!player.isPlaying())
            return bookReady?"Edge TTS: подготовка аудио":"Edge TTS: подготовка текста";
        return "";
    }
    public String bookUri(){return bookUri;}
    public String title(){return title==null||title.trim().isEmpty()?"Книга":title.trim();}
    public int anchor(){
        if(selectedSeekWord>=0)return selectedSeekWord;
        return player!=null&&player.currentStartWord()>=0?player.currentStartWord():anchorWord;
    }
    public int words(){return offsets.size();}
    public String fullText(){return bookText;}
    public BookChapterIndex chapterIndex(){return chapters;}
    public int charForWord(int word){return offsets.isEmpty()?0:offsets.get(Math.max(0,Math.min(word,offsets.size()-1)));}
    public int wordForChar(int at){return Math.max(0,Math.min(offsets.size()-1,SentenceChunks.lowerBound(offsets,at)));}
    /** Word-based coverage from files physically stored on disk. Never count temporary downloads. */
    public int savedPercent(){
        if(offsets.isEmpty()||directory==null)return 0;
        if(!calculatingCoverage && android.os.SystemClock.uptimeMillis()-lastCoverageCheck>5000){
            calculatingCoverage=true;
            final String uri=bookUri;
            final File folder=directory;
            final int total=offsets.size();
            // Disk coverage is independent of the active voice's dictionary rules.
            // Never run the full-book speech transformer on the listener thread.
            tailAnalysis.execute(()->{
                EdgeOfflineIndex.Stats stats=EdgeAudioManager.coverage(folder,0,total);
                final int percent=stats.percent();
                main.post(()->{
                    calculatingCoverage=false;
                    if(uri.equals(bookUri)){
                        cachedSavedPercent=percent;
                        lastCoverageCheck=android.os.SystemClock.uptimeMillis();
                        changed();
                    }
                });
            });
        }
        return cachedSavedPercent;
    }
    public int currentOrdinal(){int n=0;for(Clip c:archive)if(c.start<=anchor())n++;return n;}
    public int countReady(){int n=0;for(Clip c:archive)if(c.ready())n++;return n;}
    public int generatingStart(){
        for(LiveJob j:liveJobs.values())if(!j.networkDone)return j.clip.start;
        return -1;
    }
    public boolean isRedownloading(int start){
        for(LiveJob j:liveJobs.values())if(j.clip.start==start&&!j.networkDone)return true;
        return false;
    }
    public int progressChunks(){return 0;}
    public long progressBytes(){return 0;}
    public File folder(){return directory;}
    public ArrayList<Clip> snapshot(){ArrayList<Clip> list=new ArrayList<>();for(Clip c:archive)list.add(c.copy());return list;}
    public Clip currentClip(){
        String playing=player==null?"":player.currentKey();
        for(Clip override:selectedOverrides)
            if((override.key+":"+override.start).equals(playing))return override.copy();
        if(!playing.isEmpty()){
            Clip c=byStart.get(player.currentStartWord());
            if(c!=null&&(c.key+":"+c.start).equals(playing))return c.copy();
        }
        // Never report an unrelated previously played MP3 as the selected sentence.
        Clip candidate=clipAt(anchorWord);
        return candidate==null?null:candidate.copy();
    }
    public String voice(){return getSharedPreferences("reader",0).getString("edge_voice","ru-RU-SvetlanaNeural");}
    private String sessionSynthesisRate="+0%";
    private int liveGroupingMode=0;
    public String rate(){return sessionSynthesisRate;}
    public void choose(String voice,String rate){
        SharedPreferences.Editor edit=getSharedPreferences("reader",0).edit();
        if(voice!=null)edit.putString("edge_voice",voice);
        // New live synthesis uses a fixed rate; legacy saved job rate is kept.
        edit.apply();cancelLiveExcept(null);liveJobs.clear();
        clearSelectedOverrides();selectedSeekWord=-1;replayStartWord=-1;replayTrackKey="";
        if(player!=null)player.clearQueue();
        // Keep the lightweight index. Only requested fragments acquire new voice keys.
        invalidateSpeech();
        priorityStart=-1;
        pump();
    }
    public void openBook(String uri,int initialWord){
        if(uri==null||uri.isEmpty()||DownloadOperationCoordinator.blocked("edge:"+uri))return;
        if(player!=null&&player.playRequested()&&!bookUri.isEmpty()&&!uri.equals(bookUri)){
            // The current book keeps playing while another reader is opened.
            pendingBookUri=uri;pendingBookWord=Math.max(0,initialWord);return;
        }
        if(uri.equals(bookUri)&&bookReady&&!loadingBook&&experimentSignature!=requestedExperiment()&&(player==null||!player.playRequested())){bookReady=false;if(player!=null)player.clearTracksForSelection();}
        if(uri.equals(bookUri)&&(bookReady||loadingBook)){
            pendingBookUri="";
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("READER_STARTUP","edge_book_reuse ready="+bookReady);}
            {if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.stage("BOOK_REUSED","ready="+bookReady);}
            // Do not overwrite an explicit selection with a stale activity bind.
            if(deferredSelectedWord<0 && selectedSeekWord<0 &&
                    (player==null||player.currentStartWord()<0))anchorWord=Math.max(0,initialWord);
            pump();return;
        }
        // Flush the previous book's pending index before switching its directory.
        main.removeCallbacks(saveIndex);persistNow();
        releaseClipPreparation();playlistEpoch++;cancelLiveExcept(null);liveJobs.clear();bookUri=uri;bookReady=false;anchorWord=Math.max(0,initialWord);
        rangeEnabled=false;rangeSession=null;rangeOptions=null;rangeLayout=null;rangePending.clear();rangePriorityEpoch++;
        loadingBook=true;partialGroups=false;lastHttp429=false;final long loadGeneration=++bookLoadGeneration;
        dictionaryGeneration.incrementAndGet();previousChaptersPending=false;
        invalidateSpeech();trackReadyLoggedAt=-1L;restoreStartedAt=SystemClock.elapsedRealtime();
        cachedSavedPercent=0;lastCoverageCheck=0;
        archive.clear();byStart.clear();pendingStarts.clear();priorityStart=-1;
        lazyAttempted.clear();lazyPending.clear();lazyForeground.clear();
        for(java.util.concurrent.atomic.AtomicBoolean token:lazyCommitPermits.values())
            token.set(false);
        lazyCommitPermits.clear();
        lastTransitionWaitKey="";lastTransitionWaitAtMs=0L;
        lastTransitionStallLoggedAtMs=0L;
        clearSelectedOverrides();selectedSeekWord=-1;deferredSelectedWord=-1;
        replayStartWord=-1;replayTrackKey="";
        prefetchForStart=-1;prefetchIssued=0;
        offsets.clear();sentenceParts.clear();sentenceIndex=SentenceIndex.fromText("");sentenceHistory.bind(sentenceIndex);bookText="";chapters=BookChapterIndex.empty();directory=null;error="";
        if(player!=null)player.prepareBook("edge:"+uri);
        changed();
        final String requested=uri;final int experiment=requestedExperiment();
        work(io,requested,()->{
            try{
                long indexingStart=SystemClock.elapsedRealtime();
                boolean reusedBook=UnifiedBookSession.current(requested)!=null;
                UnifiedBookSession session=UnifiedBookSession.open(this,Uri.parse(requested));
                long sessionOpenMs=SystemClock.elapsedRealtime()-indexingStart;
                {if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.stage("BOOK_OPENED","duration_ms="+sessionOpenMs+
                    " reused="+reusedBook);}
                BookLoader.Book book=session.book;
                String raw=book.text==null?"":book.text;
                String name=book.title==null?"Книга":book.title;
                BookChapterIndex parsedChapters=book.chapters;
                long positionsStarted=SystemClock.elapsedRealtime();
                ArrayList<Integer> positions=session.ttsWordPositions();
                if(ReaderDiagnosticLog.enabled()){
                    String metric="duration_ms="+(SystemClock.elapsedRealtime()-positionsStarted);
                    EdgeStartupTrace.stage("WORD_OFFSETS_READY",metric);
                    ReaderDiagnosticLog.event("EDGE_STARTUP","WORD_OFFSETS_READY "+metric);
                }
                // Persist grouping targets once per book: changing network latency
                // cannot invalidate previously saved audio. Books with legacy MP3
                // files keep historical 800/800 groups wherever sentences permit.
                File bookDir=EdgeBookStorage.bookFolder(this,requested,name);
                File dir=new File(bookDir,"EdgeTTS");dir.mkdirs();
                String strategy=ChteicoStore.developerUnlocked(this)?getSharedPreferences("reader",0).getString("edge_strategy_v213","adaptive"):"adaptive";
                EdgeSpeechLayout layout=EdgeSpeechLayout.liveForFolder(dir,strategy);
                EdgeFullBookStore.Job oldJob=EdgeFullBookStore.find(this,requested,name);
                final String legacyRate=oldJob!=null?oldJob.rate:getSharedPreferences("reader",0).getString("edge_rate","+0%");
                final String fixedRate=layout.liveMode==0&&new File(dir,"edge-block-layout-v182.txt").isFile()&&legacyRate!=null&&legacyRate.matches("[+-][0-9]{1,3}%")?legacyRate:"+0%";
                long groupingStart=SystemClock.elapsedRealtime();
                EdgeSpeechTextTransform.Options groupingOptions=EdgeDictionaryStore.get(this).options();
                // New speech is sentence-based. Keep the historical grouping for valid classic archives.
                long archiveStarted=SystemClock.elapsedRealtime();
                // Local metadata only. An unknown legacy chapter gets a bounded
                // manifest probe ONLY if the current sentence is not already cached.
                final int opening=session.translateOpeningWord(Math.max(0,initialWord));
                int chapterCount=Math.max(1,parsedChapters.size());
                final int openingChapter=EdgeChapterArchive.chapterFor(parsedChapters,positions,opening);
                java.util.Map<Integer,EdgeArchiveLayoutIndex.Entry> saved=EdgeChapterArchive.layoutIndex(this,requested).entries();
                boolean localOpening=false;
                if(!saved.containsKey(openingChapter)&&EdgeFolderPicker.selected(this)!=null){
                    SentenceChunks.Chunk part=SentenceChunks.forWord(
                        session.edgeWindow(groupingOptions.withoutPauseRules(),EdgeSpeechLayout.sentences(),opening),opening);
                    if(part!=null){
                        String key=groupingOptions.withoutPauseRules().apply(part.text).cacheKey(voice(),"+0%");
                        localOpening=EdgeAudioManager.ready(new File(dir,key+".mp3"));
                    }
                    if(!localOpening&&loadGeneration==bookLoadGeneration){
                        java.util.concurrent.Future<EdgeArchiveLayoutIndex.Entry> probe=archiveProbe.submit(()->
                            loadGeneration==bookLoadGeneration?EdgeChapterArchive.probeLayout(this,requested,name,openingChapter):null);
                        try{
                            EdgeArchiveLayoutIndex.Entry hint=probe.get(160,java.util.concurrent.TimeUnit.MILLISECONDS);
                            if(hint!=null)saved.put(openingChapter,hint);
                        }catch(java.util.concurrent.TimeoutException timeout){
                            // The probe may finish in background; don't mutate the active grouping.
                        }catch(InterruptedException interrupted){Thread.currentThread().interrupt();return;}
                        catch(java.util.concurrent.ExecutionException ignored){}
                    }
                }
                if(ReaderDiagnosticLog.enabled()){
                    String metric="duration_ms="+(SystemClock.elapsedRealtime()-archiveStarted)+" cached_chapters="+saved.size()+" local_opening="+localOpening;
                    EdgeStartupTrace.stage("ARCHIVE_LAYOUT_READY",metric);
                    ReaderDiagnosticLog.event("EDGE_STARTUP","ARCHIVE_LAYOUT_READY "+metric);
                }
                final java.util.Set<Integer> readest=EdgeArchiveLayoutIndex.readestChapters(saved,chapterCount),trim=new java.util.HashSet<>();
                if(experiment==2)trim.addAll(readest);
                final String groupSignature=EdgeGroupIndexCache.signature(session,groupingOptions,layout,readest,experiment);
                // New books normally use Readest sentence layout. A full
                // legacy block plan is necessary ONLY when classic saved groups
                // can cross local windows; their old MP3 identities must survive.
                final boolean dynamic=layout.liveMode!=0||readest.size()==chapterCount;
                ArrayList<SentenceChunks.Chunk> cachedGroups=dynamic?null:
                    EdgeGroupIndexCache.read(dir,groupSignature,raw,positions.size());
                {if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.stage(cachedGroups==null?"INDEX_CACHE_MISS":"INDEX_CACHE_HIT",
                    "groups="+(cachedGroups==null?0:cachedGroups.size()));}
                ArrayList<SentenceChunks.Chunk> prefix=new ArrayList<>();
                if(dynamic){
                    int openingSentence=session.sentenceIndex().beginning(opening);
                    File range=new File(new File(new File(dir,"edge-ranges-v236"),groupSignature),
                        "s"+openingSentence);
                    ArrayList<SentenceChunks.Chunk> savedRange=EdgeGroupIndexCache.read(
                        range,groupSignature,raw,positions.size());
                    if(savedRange!=null){
                        prefix=savedRange;
                        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_STARTUP",
                            "INDEX_RANGE_CACHE_HIT word="+opening+" groups="+prefix.size());
                    }else{
                        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_STARTUP",
                            "INDEX_RANGE_CACHE_MISS word="+opening);
                        prefix=session.edgeWindow(groupingOptions,layout,opening,readest);
                        final ArrayList<SentenceChunks.Chunk> writeRange=prefix;
                        if(!writeRange.isEmpty())work(indexWriter,requested,()->{
                            if(range.isDirectory()||range.mkdirs())EdgeGroupIndexCache.write(range,groupSignature,raw,writeRange);
                        });
                    }
                }
                final boolean early=dynamic&&!prefix.isEmpty();
                ArrayList<SentenceChunks.Chunk> firstParts=cachedGroups!=null?cachedGroups:dynamic?prefix:
                    readest.isEmpty()?session.edgeGroups(groupingOptions,layout):
                    EdgeReadestChapterPlan.mix(session.edgeGroups(groupingOptions,layout),
                        session.edgeGroups(groupingOptions.withoutPauseRules(),EdgeSpeechLayout.sentences()),parsedChapters,readest);
                if(!dynamic&&cachedGroups==null)work(indexWriter,requested,()->EdgeGroupIndexCache.write(dir,groupSignature,raw,firstParts));
                {if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.stage(early?"FIRST_GROUPS_READY":cachedGroups!=null?"INDEX_REUSED":"GROUP_INDEXED","duration_ms="+
                    (SystemClock.elapsedRealtime()-groupingStart)+" groups="+firstParts.size());}
                // Individual saved clips are recovered on demand, without full SAF restore.
                work(indexWriter,requested,()->{
                    DownloadsRepository.storeEdgeMeta(bookDir,requested,name,positions.size());
                    DownloadChangeBus.publish("edge:"+requested);
                });
                main.post(()->{
                    if(destroyed||loadGeneration!=bookLoadGeneration||!requested.equals(bookUri))return;
                    rangeEnabled=dynamic;rangeSession=dynamic?session:null;
                    rangeOptions=dynamic?groupingOptions:null;rangeLayout=dynamic?layout:null;
                    rangeSignature=dynamic?groupSignature:"";
                    loadingBook=false;partialGroups=dynamic;experimentSignature=experiment;readestChapters=readest;trimChapters=trim;liveGroupingMode=layout.liveMode;sessionSynthesisRate=fixedRate;invalidateSpeech();
                    bookText=raw;title=name;chapters=parsedChapters;publicationOffsets=new ArrayList<>(positions);offsets.addAll(positions);sentenceParts.addAll(firstParts);sentenceIndex=session.sentenceIndex();sentenceHistory.bind(sentenceIndex);directory=dir;
                    if(anchorWord==Math.max(0,initialWord))anchorWord=session.translateOpeningWord(anchorWord);
                    session.finishOpeningMigration();
                    bookReady=!offsets.isEmpty();restore();
                    {if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.stage("BOOK_READY","words="+offsets.size());}
                    // Recovery is pure disk I/O. It must never delay the first frame.
                    work(io,bookUri,()->{
                      for(File pending:EdgeStreamCache.recover(dir)){
                        File meta=new File(pending.getParentFile(),pending.getName().replace(".ready",".json"));
                        EdgeCacheCommitter.submit(this,requested,pending,meta,dir,
                            (key,file,problem)->main.post(()->{
                                if(problem==null&&requested.equals(bookUri)){
                                    for(Clip c:archive)if(c.key.equals(key)){
                                        c.file=file;c.bytes=file.length();break;
                                    }
                                    persist();pump();
                                }
                            }));
                      }
                    });
                    if(!bookReady)error="Книга не содержит текста";
                    else {
                        // Startup restoration is not a tap: do not clear an active
                        // prefetch or request 500-char priority pieces automatically.
                        if(deferredSelectedWord>=0){
                            int selected=deferredSelectedWord;
                            deferredSelectedWord=-1;
                            setAnchor(selected,true);
                        }else restoreStartPosition();
                        persist();
                    }
                    warmCurrent();
                    pump();
                    EdgeAutoArchive.recoverBook(this,requested,name,dir,session,voice());
                    // No first-audio dependency; fallback for a paused or stalled session.
                    main.postDelayed(()->refreshArchiveLayout(loadGeneration),12000L);
                });
                // Do not schedule a complete-book index on this worker. Subsequent
                // windows are requested only around playback/scroll/seek.
            }catch(Exception ex){main.post(()->{if(loadGeneration==bookLoadGeneration&&requested.equals(bookUri)){
                loadingBook=false;partialGroups=false;bookReady=false;
                error="Ошибка чтения книги: "+ex.getMessage();
                if(player!=null&&player.playRequested())player.pause();
                changed();
                if(idlePrefetchRequested&&!active){idlePrefetchRequested=false;stopSelf();}
            }});}
        });
    }
    /** Restore an arbitrary word without calling the manual-seek path.
     * A cached group with WordBoundary can seek locally. Otherwise synthesize
     * full sentences from the selected position, never a cut-off sentence.
     * On Play the same warm buffer is reused instead of a second handshake.
     */
    private ArrayList<SentenceChunks.Chunk> priorityPiecesForSession(int from,int end){
        Clip base=baseClipAt(from);if(base!=null&&base.readest){ArrayList<SentenceChunks.Chunk> exact=new ArrayList<>();SentenceChunks.Chunk group=SentenceChunks.forWord(sentenceParts,from);if(group!=null)exact.add(group);return exact;}
        if(liveGroupingMode==0)return EdgeSpeechSegments.priorityPieces(bookText,sentenceIndex,from,end,source->speechOptions.fitsSpeech(source));
        return EdgeSpeechSegments.livePriorityPieces(bookText,sentenceIndex,from,end,source->speechOptions.fitsSpeech(source));
    }
    private void restoreStartPosition(){
        if(!sentenceIndex.isEmpty())anchorWord=sentenceIndex.beginning(anchorWord);
        clearSelectedOverrides();
        selectedSeekWord=-1;
        Clip base=baseClipAt(anchorWord);
        if(base==null)return;
        if(anchorWord<=base.start&&(base.ready()||liveGroupingMode==0))return;
        int relative=charForWord(anchorWord)-charForWord(base.start);
        if(base.ready() && EdgeSentenceSeek.at(relative,base.text,
                speechFor(base).readTimings(base.file).words)>=0){
            selectedSeekWord=anchorWord;
            return;
        }
        SentenceChunks.Chunk group=SentenceChunks.forWord(sentenceParts,anchorWord);
        if(group==null)return;
        revision();
        for(SentenceChunks.Chunk piece:priorityPiecesForSession(anchorWord,group.toWord)){
            selectedOverrides.add(newClip(piece));
        }
        // When WordBoundary is unavailable before streaming begins, play the
        // full selected sentence rather than synthesizing an amputated fragment.
        selectedSeekWord=anchorWord;
    }

    /** One silent, low-priority current-block request. Never synthesize
     * an already cached file and never run a speculative queue of chapters.
     * A subsequent Play can attach to the very same buffered live MP3.
     */
    private void warmCurrent(){
        // Warmup writes only private files, independent of SAF permission.
        if(!bookReady||directory==null)return;
        if(!idlePrefetchRequested && !(active && player!=null&&!player.playRequested()))return;
        if(active&&player!=null&&player.playRequested())return;
        Clip target=nextPlayable(anchorWord); // no warmup WebSocket for punctuation
        // Never retry a failed warmup automatically. Only an explicit Play
        // or a manual selection can permit another synthesis attempt.
        if(target!=null && lazyRestore(target))return;
        if(target==null||target.ready()||target.awaitingUserRetry||
                target.retryAt>SystemClock.elapsedRealtime()||
                EdgeSpeechQueue.remainingMs()>0||!EdgeSpeechQueue.allowPrefetch()){
            if(idlePrefetchRequested&&!active){idlePrefetchRequested=false;stopSelf();}
            return;
        }
        if(liveFor(target)!=null)return;
        startLive(target,true);
    }
    /** Dictionary edits must not turn a playing chapter into a manual seek. */
    public void refreshSelectedClip(int word){
        refreshSettings();
        // When paused, keep the existing reading position; only warm the corrected clip.
        if(player==null || !player.playRequested())warmCurrent();
    }
    public void refreshSettings(){
        if(bookReady&&!loadingBook&&experimentSignature!=requestedExperiment()&&(player==null||!player.playRequested())){String uri=bookUri;int at=Math.max(0,player==null?anchorWord:currentSpeechWord());bookReady=false;if(player!=null)player.clearTracksForSelection();openBook(uri,at);return;}
        EdgeSpeechTextTransform.Options updated=EdgeDictionaryStore.get(this).options();
        String requested=updated.fingerprint()+"|"+voice()+"|"+rate();
        if(speechOptions==null){speechOptions=updated;speechRevision=requested;pump();return;}
        if(requested.equals(speechRevision)){pump();return;}
        // Compute the audible clip first, rather than waiting for an all-book scan.
        int spoken=bookReady&&player!=null?currentSpeechWord():anchorWord;
        Clip current=bookReady?clipAt(Math.max(0,spoken)):null;
        String oldKey=current==null?"":current.key;
        speechOptions=updated;speechRevision=requested;
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL","TTS_DICTIONARY_REVISION revision="+updated.revision);}
        preparedSpeech.clear();
        if(current!=null)prepareClip(current);
        boolean affected=current!=null&&!oldKey.equals(current.key);
        dictionaryGeneration.incrementAndGet();
        cancelTimingRepair();
        if(affected){
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("CLIP_STALE","current start="+current.start);}
            boolean resume=player!=null&&player.playRequested();
            // Stop obsolete audio before it can play another frame. Old WebSockets and
            // completed cache files cannot be reused with a different speech key.
            cancelLiveExcept(null);
            liveJobs.clear();
            clearSelectedOverrides();selectedSeekWord=-1;
            playlistEpoch++;if(player!=null)player.clearTracksForSelection();
            anchorWord=Math.max(0,spoken);
            if(bookReady){
                setAnchor(anchorWord,true);
                if(resume&&player!=null){player.play();{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYBACK_SWITCHED","word="+anchorWord);}}
            }
        }else{
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("CLIP_REUSED","current word="+spoken);}
            // Keep currently playing MP3, but cancel any queued candidate that is no
            // longer valid when the bounded nearby refresh recalculates its key.
        }
        if(bookReady){scheduleDictionaryScan(false);scheduleArchivedDictionaryUpdate();}
        pump();
    }
    private static final class SpeechCheck {
        final Clip clip;final String key;final File file;final boolean skip;final long bytes;
        SpeechCheck(Clip clip,String key,File file,boolean skip){
            this.clip=clip;this.key=key;this.file=file;this.skip=skip;this.bytes=file==null?0:file.length();
        }
    }
    /** Work off the main thread in bounded batches; no full-cache rescans per UI tick.
     * Order: current/next five, current chapter from its beginning, later chapters,
     * and earlier chapters only when playback is idle.
     */
    private void scheduleDictionaryScan(boolean previousOnly){
        if(!bookReady||directory==null||archive.isEmpty())return;
        if(previousOnly && player!=null&&player.playRequested())return;
        final int generation=dictionaryGeneration.get();
        final String uri=bookUri, revision=speechRevision;
        final File folder=directory;
        final EdgeSpeechTextTransform.Options options=speechOptions;
        final String voiceName=voice(),rateName=rate();
        final int at=Math.max(0,player!=null?currentSpeechWord():anchorWord);
        final int chapterStart,chapterEnd;
        BookChapterIndex.Chapter chapter=chapters.atChar(charForWord(at));
        if(chapter==null){chapterStart=0;chapterEnd=bookText.length();}
        else{chapterStart=chapter.startChar;chapterEnd=chapter.endChar;}
        java.util.LinkedHashSet<Clip> ordered=new java.util.LinkedHashSet<>();
        if(previousOnly){
            previousChaptersPending=false;
            for(Clip clip:archive)if(charForWord(clip.start)<chapterStart)ordered.add(clip);
        }else{
            Clip current=clipAt(at);
            if(current!=null){
                ordered.add(current);
                int following=current.end;
                for(int n=0;n<5&&following<offsets.size();n++){
                    Clip next=clipAt(following);if(next==null||next.end<=following)break;
                    ordered.add(next);following=next.end;
                }
            }
            for(Clip clip:archive){
                int start=charForWord(clip.start);
                if(start>=chapterStart&&start<chapterEnd)ordered.add(clip);
            }
            for(Clip clip:archive)if(charForWord(clip.start)>=chapterEnd)ordered.add(clip);
            previousChaptersPending=chapterStart>0;
        }
        final ArrayList<Clip> target=new ArrayList<>(ordered);
        final java.util.HashSet<Clip> urgent=new java.util.HashSet<>();
        if(!previousOnly)for(int i=0;i<Math.min(6,target.size());i++)urgent.add(target.get(i));
        dictionaryScan.execute(()->{
            for(int begin=0;begin<target.size();begin+=20){
                if(generation!=dictionaryGeneration.get()||Thread.currentThread().isInterrupted())return;
                if(previousOnly&&interactiveListening){
                    main.post(()->{if(generation==dictionaryGeneration.get())previousChaptersPending=true;});
                    return;
                }
                ArrayList<SpeechCheck> checks=new ArrayList<>();
                for(int k=begin;k<Math.min(target.size(),begin+20);k++){
                    Clip clip=target.get(k);
                    EdgeSpeechTextTransform.Result result=optionsFor(clip,options).apply(clip.text);
                    String key=result.cacheKey(voiceName,clip.readest?"+0%":rateName);
                    boolean skip=result.skipSynthesis()||(clip.readest&&EdgeReadestPolicy.decorative(clip.text));
                    File file=skip?null:new File(folder,key+".mp3");
                    if(file!=null&&!EdgeAudioManager.ready(file))file=null;
                    checks.add(new SpeechCheck(clip,key,file,skip));
                }
                main.post(()->{
                    if(destroyed||generation!=dictionaryGeneration.get()||
                        !uri.equals(bookUri)||!revision.equals(speechRevision))return;
                    if(previousOnly&&interactiveListening){previousChaptersPending=true;return;}
                    boolean refreshNearby=false;
                    int changedKeys=0,uninitialized=0,reused=0,cacheFound=0;
                    for(SpeechCheck check:checks){
                        Clip clip=check.clip;
                        // An active override can supersede a structural chunk; never
                        // disturb it from a background result.
                        String old=clip.key;
                        if(!old.equals(check.key)){
                            if(old.isEmpty())uninitialized++;else changedKeys++;
                            if(urgent.contains(clip))refreshNearby=true;
                            if(player!=null&&!old.isEmpty() &&
                                !(player.currentKey().equals(old+":"+clip.start)))
                                player.evictCachedTrack(old+":"+clip.start);
                            clip.failures=0;clip.awaitingUserRetry=false;clip.retryAt=0;
                        }else reused++;
                        if(check.file!=null)cacheFound++;
                        clip.key=check.key;clip.revision=revision;clip.ignored=check.skip;
                        clip.file=check.file;clip.bytes=check.bytes;
                        preparedSpeech.remove(clip);
                    }
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE","DICTIONARY_SCAN_BATCH checked="+checks.size()+" changed="+changedKeys+" uninitialized="+uninitialized+" reused="+reused+" cache_found="+cacheFound);}
                    if(active&&refreshNearby)pump();
                });
                // Let interactive synthesis and frame decoding win CPU scheduling.
                if(!previousOnly)try{Thread.sleep(interactiveListening?250L:90L);}catch(InterruptedException stop){
                    Thread.currentThread().interrupt();return;
                }
            }
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE","dictionary_scan_finished previous="+previousOnly+
                " candidates="+target.size());}
            main.post(()->{
                if(generation!=dictionaryGeneration.get()||!uri.equals(bookUri))return;
                persist();changed();
                if(!previousOnly&&previousChaptersPending&&!interactiveListening)
                    scheduleDictionaryScan(true);
            });
        });
    }
    public void ensurePlaySelection(){
        if(!bookReady&&!loadingBook&&!bookUri.isEmpty()){openBook(bookUri,anchorWord);return;}
        if(bookReady){Clip current=clipAt(anchorWord);
            if(current!=null&&player!=null&&player.playRequested()){
                // An explicit Play lets the user retry a previously failed stream.
                if(!current.ready() && liveFor(current)==null &&
                        (current.retryAt>0 ||
                        (player.playbackError()!=null&&!player.playbackError().isEmpty()))){
                    // Media3 may have rejected an old failed live DataSource. Rebuild
                    // only on an explicit user Play, never in a retry loop.
                    cancelLiveExcept(null);
                    liveJobs.clear();
                    player.clearTracksForSelection();
                    player.play();
                }
                current.awaitingUserRetry=false;
                if(EdgeSpeechQueue.remainingMs()==0){
                    current.retryAt=0;
                    current.failures=0;
                    error="";
                }else{
                    // Do not display HTTP 429 as a user-visible error.
                    // EdgeSpeechQueue still blocks the actual request until cooldown ends.
                    error="";
                }
                pump();
            }
        }
    }
    public void setActive(boolean enabled){
        if(enabled&&!active){trackReadyLoggedAt=-1L;restoreStartedAt=SystemClock.elapsedRealtime();}
        active=enabled;
        main.removeCallbacks(idleExpiry);
        if(enabled){warmCurrent();pump();return;}
        EdgeSpeechQueue.setInteractivePlayback(false);
        // Leaving the TTS listener cancels network synthesis. Completed cache
        // commits are independent and continue on their own worker.
        cancelLiveExcept(null);
        idlePrefetchRequested=false;
        changed();main.postDelayed(idleExpiry,IDLE_REUSE_MS);
    }
    private void cancelLiveExcept(Clip selected){
        if(selected==null)cancelTimingRepair();
        for(LiveJob job:new ArrayList<>(liveJobs.values())){
            if(job.networkDone)continue; // complete cache must be committed
            if(selected!=null && job.clip==selected)continue;
            liveJobs.remove(job.fileId);
            {if(ReaderDiagnosticLog.enabled()) EdgeTtsDiagnostics.abandon(job.clip.key+":"+job.clip.start);}
            if(job.buffer!=null)job.buffer.fail(new java.io.IOException("Navigation canceled Edge stream"));
            if(job.request!=null)job.request.cancel();
            // No partial MP3 is ever stored by the new engine.
        }
    }
    private File progressTimingFile;
    private String progressTimingKey="",progressTimingRevision="";
    private long progressTimingLength=-1,progressTimingModified=-1;
    private List<EdgeWordTimings.Word> progressTimingWords=Collections.emptyList();
    private List<EdgeWordTimings.Word> progressTimings(Clip clip,File source){
        File side=EdgeWordTimings.sidecar(source);
        long length=side.length(),modified=side.lastModified();
        String key=clip.key+":"+clip.start;
        if(!source.equals(progressTimingFile)||!key.equals(progressTimingKey)||!speechRevision.equals(progressTimingRevision)||length!=progressTimingLength||modified!=progressTimingModified){
            progressTimingWords=speechFor(clip).readTimings(source).words;
            progressTimingFile=source;progressTimingKey=key;progressTimingRevision=speechRevision;
            progressTimingLength=length;progressTimingModified=modified;
        }
        return progressTimingWords;
    }
    /** Actual spoken word, including cached/live WordBoundary in the middle of an MP3 group. */
    private int currentSpeechWord(){
        int current=player!=null&&player.currentStartWord()>=0?player.currentStartWord():anchorWord;
        Clip clip=clipAt(Math.max(0,current));
        if(clip!=null&&player!=null){
            File source=player.currentTrackFile();
            java.util.List<EdgeWordTimings.Word> timing=source!=null&&source.isFile()
                ?progressTimings(clip,source):liveWords(clip);
            long ms=player.positionMs();int mark=EdgeWordTimings.at(timing,ms);
            if(mark<0)for(int j=timing.size()-1;j>=0;j--)
                if(timing.get(j).startMs<=ms){mark=j;break;}
            if(mark>=0&&mark<timing.size()){
                int sourceChar=charForWord(current)+timing.get(mark).from;
                current=wordForChar(sourceChar);
            }
            // During the short MP3 pre-roll the extractor can still report a
            // preceding word in the same saved group. Never report that word
            // as the start of an explicitly replayed sentence.
            if(player.currentKey().equals(replayTrackKey)&&replayStartWord>=0)
                current=Math.max(current,replayStartWord);
        }
        if(!sentenceIndex.isEmpty())sentenceHistory.observe(current);
        return current;
    }
    /** Playback's pause boundary records the sentence seen in WordBoundary/highlighting. */
    private void capturePausedSentence(){
        if(bookReady&&!sentenceIndex.isEmpty())sentenceHistory.capturePause(currentSpeechWord());
    }
    /** Resume from the saved complete current/previous sentence, not an MP3 chunk. */
    private void selectSentenceOnResume(){
        if(!bookReady||player==null||sentenceIndex.isEmpty())return;
        int spoken=currentSpeechWord();
        int target=TtsResumeChoice.previous(this)
            ?sentenceHistory.previousOnResume(spoken)
            :sentenceHistory.currentOnResume(spoken);
        sentenceHistory.manuallySelect(target);
        setAnchor(target,true);
    }
    /** Previous/next commands from UI, MediaSession, headset and notification. */
    private void navigateSentence(int direction){
        if(!bookReady||sentenceIndex.isEmpty())return;
        int position=currentSpeechWord();
        int target=direction<0?sentenceIndex.previous(position):sentenceIndex.next(position);
        sentenceHistory.manuallySelect(target);
        setAnchor(target,true);
    }
    /** Called only on explicit PLAY in the newly opened reader. */
    public void activatePreparedBook(){
        if(pendingBookUri.isEmpty())return;
        String uri=pendingBookUri;int word=pendingBookWord;pendingBookUri="";
        if(player!=null&&player.playRequested())player.pause();
        openBook(uri,word);
        if(player!=null)player.prepareBook("edge:"+uri);
    }
    public boolean hasPendingBook(){return !pendingBookUri.isEmpty();}
    void resetWebOpening(String uri){
        if(uri.equals(pendingBookUri)){pendingBookWord=0;return;}
        if(!uri.equals(bookUri))return;
        if(player!=null&&("edge:"+uri).equals(player.currentBookId())&&player.currentStartWord()>=0){
            player.pause();setAnchor(0,true);
        }else if(deferredSelectedWord>=0||selectedSeekWord>=0){setAnchor(0,true);}
        else setAnchor(0,false);
    }
    /** A viewport hint is not a seek and must never move playback. */
    public void warmViewport(int word){
        if(rangeEnabled&&bookReady&&word>=0)requestEdgeRange(word,false);
    }
    public void setAnchor(int word,boolean selected){setAnchor(word,selected,false);}
    private void setAnchor(int word,boolean selected,boolean recovery){
        // An explicit replay always starts at the first word of its sentence.
        // The original tap can land anywhere inside the sentence.
        if(selected && bookReady && !sentenceIndex.isEmpty())
            word=sentenceIndex.beginning(Math.max(0,word));
        if(selected){playlistEpoch++;if(!recovery){selectionSerial++;lastSelectedWord=Math.max(0,word);}}
        if(!pendingBookUri.isEmpty()){
            pendingBookWord=Math.max(0,word);return;
        }
        if(!bookReady){
            anchorWord=Math.max(0,word);
            if(selected)deferredSelectedWord=anchorWord;
            return;
        }
        int requested=Math.max(0,Math.min(offsets.size()-1,word));
        if(rangeEnabled&&selected){rangePriorityEpoch++;rangePending.clear();}
        if(rangeEnabled&&baseClipAt(requested)==null)requestEdgeRange(requested,selected);
        if(selected&&!recovery){sentenceHistory.manuallySelect(requested);
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("NAVIGATION","PLAY_TARGET selected_word="+requested+" source=manual");}}
        if(!selected){
            if(player!=null&&player.playRequested()&&("edge:"+bookUri).equals(player.currentBookId())&&player.currentStartWord()>=0){pump();return;}
            anchorWord=requested;persist();pump();return;}
        Clip base=baseClipAt(requested);
        if(base==null){
            if(partialGroups){
                deferredSelectedWord=requested;anchorWord=requested;
                clearSelectedOverrides();selectedSeekWord=-1;
                cancelLiveExcept(null);liveJobs.clear();
                if(player!=null){boolean resume=player.playRequested();
                    player.clearTracksForSelection();if(resume)player.play();}
                changed();
            }
            return;
        }
        deferredSelectedWord=-1;
        // Manual seek invalidates the speculative window; defer new jobs until
        // the selected stream has produced playable audio.
        prefetchForStart=-1;prefetchIssued=0;
        // Reset the playlist first, before any new file can begin playing.
        boolean resumeSelectedPlay=player!=null&&player.playRequested();
        if(player!=null){
            player.clearTracksForSelection();
            if(resumeSelectedPlay)player.play();
        }
        clearSelectedOverrides();
        replayStartWord=-1;replayTrackKey="";
        selectedSeekWord=requested;
        Clip target=base;
        int relative=charForWord(requested)-charForWord(base.start);
        long position=base.ready()?
            EdgeSentenceSeek.at(relative,base.text,speechFor(base).readTimings(base.file).words):-1L;
        boolean exactLive=requested==base.start&&liveFor(base)!=null;
        if(position<0&&!exactLive){
            // Full sentences only, with a low-latency soft byte/character target.
            // Nothing starts at the middle of the tapped sentence.
            SentenceChunks.Chunk grouped=SentenceChunks.forWord(sentenceParts,requested);
            if(grouped!=null){
                revision(); // Compile a consistent dictionary snapshot once.
                for(SentenceChunks.Chunk piece:priorityPiecesForSession(requested,grouped.toWord)){
                    Clip clip=newClip(piece);
                    selectedOverrides.add(clip);
                }
                if(!selectedOverrides.isEmpty())target=selectedOverrides.get(0);
            }
        }
        // Keep an already-running synthesis only if it produces the exact
        // selected audio; otherwise cancel it to avoid old audio and traffic.
        cancelLiveExcept(target);
        // A manual tap does not cancel the server's 429 cooldown.
        target.retryAt=0;target.failures=0;target.awaitingUserRetry=false;
        anchorWord=requested;
        pendingStarts.clear();priorityStart=-1;
        persist();pump();
    }
    /** The normal v158 Edge group, without temporary priority overrides. */
    private Clip baseClipAt(int word){
        if(word<0||word>=offsets.size()||sentenceParts.isEmpty())return null;
        SentenceChunks.Chunk part=SentenceChunks.forWord(sentenceParts,word);
        if(part==null||word<part.fromWord||word>=part.toWord)return null;
        Clip clip=byStart.get(part.fromWord);
        prepareClip(clip);
        return clip;
    }
    /** Manual priority pieces cover the remainder of the selected normal group. */
    private Clip clipAt(int word){
        for(Clip override:selectedOverrides)if(word>=override.start&&word<override.end){
            prepareClip(override);
            return override;
        }
        return baseClipAt(word);
    }
    /** The on-demand engine streams encoded MP3 to Media3 immediately; the final
     * validated MP3 is committed to the existing persistent cache separately.
     */
    private boolean shouldIgnore(Clip clip){
        if(clip==null)return false;
        prepareClip(clip);
        return clip.ignored;
    }
    /** Find the first spoken clip without crossing an unprepared spoken clip.
     * Preserve the original ranges/keys of previously saved MP3 files. */
    private Clip nextPlayable(int word){
        int at=word;
        while(at<offsets.size()){
            Clip clip=clipAt(at);if(clip==null||clip.end<=at)return null;
            if(!shouldIgnore(clip))return clip;
            at=clip.end;
        }
        return null;
    }
    private boolean canAdvanceAcrossIgnored(int from,int to){
        if(from==to)return true;if(from>to)return false;
        int at=from;while(at<to){Clip c=clipAt(at);if(c==null||c.start>at||c.end<=at||c.end>to||!shouldIgnore(c))return false;at=c.end;}
        return at==to;
    }
    /** A punctuation-only clip consumes a text range but no audio item. Do not
     * clear a valid Media3 queue: a cached next sentence must start immediately. */
    private Clip skipIgnored(Clip current){
        if(current==null||!shouldIgnore(current))return current;
        int next=anchorWord;
        while(current!=null&&shouldIgnore(current)&&current.end>next){
            if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE","SKIP_NON_SPEECH start="+current.start+" end="+current.end);
            next=current.end;if(next>=offsets.size())break;current=clipAt(next);
        }
        if(next==anchorWord)return current;
        final int nextAnchor=next;selectedSeekWord=-1;removeSelectedOverrides(c->c.end<=nextAnchor);
        anchorWord=nextAnchor;prefetchForStart=-1;prefetchIssued=0;lastTransitionWaitKey="";
        if(player!=null&&player.playRequested()&&(player.finishSleepAtChapterEnd(next)||next>=offsets.size())){player.pause();persist();changed();return null;}
        persist();changed();return next>=offsets.size()?null:current;
    }
    private void pump(){
        interactiveListening=active && player!=null && player.playRequested();
        EdgeSpeechQueue.setInteractivePlayback(interactiveListening);
        // Fail closed during preparation or seek; pump reopens the bulk lane
        // only after checking the contiguous ready-audio window.
        if(!interactiveListening||player==null||!player.isPlaying())EdgeSpeechQueue.setReaderHeadroom(false);
        if(timingRepairRequest!=null&&(player==null||!player.repairHasHeadroom())){
            cancelTimingRepair();{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_REPAIR","DEFERRED_LOW_BUFFER");}
        }
        if(!bookReady||directory==null||destroyed||!active){EdgeSpeechQueue.setReaderHeadroom(false);return;}
        if(rangeEnabled&&baseClipAt(anchorWord)==null)requestEdgeRange(anchorWord,true);
        Clip current=skipIgnored(clipAt(anchorWord));
        if(current==null){EdgeSpeechQueue.setReaderHeadroom(false);if(partialGroups)changed();return;}
        if(ReaderDiagnosticLog.enabled()&&player!=null && player.playRequested() && player.isAtEnd() &&
                !current.ready() && liveFor(current)==null){
            String waitingKey=current.key+":"+current.start;
            if(!waitingKey.equals(lastTransitionWaitKey)){
                lastTransitionWaitKey=waitingKey;
                lastTransitionWaitAtMs=SystemClock.elapsedRealtime();
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","NEXT_CLIP_WAITING start="+current.start);}
            }
        }
        if(lazyRestore(current)){EdgeSpeechQueue.setReaderHeadroom(false);changed();return;}
        if(rangeEnabled&&current.end<offsets.size()&&baseClipAt(current.end)==null)
            requestEdgeRange(current.end,false);
        Clip ahead=nextPlayable(current.end);
        if(player!=null){
            player.setAutoContinue(true);
            LiveJob waiting=liveFor(current);
            if(waiting!=null && player.playRequested() && waiting.request!=null){
                waiting.promoted=true;waiting.request.promoteToPlay();
            }
            if(waiting!=null && waiting.buffer!=null && !waiting.attached && player.playRequested()){
                waiting.attached=true;
                player.appendLive(current.key+":"+current.start,current.start,current.end,waiting.buffer);
            }
            if(current.ready()){
                {if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.stage("CACHE_READY","cached=true");}
                firstTrackReady(current,"cache");
                scheduleReadestPublication(current,false);
                // Position is armed *before* appendReady can call Media3.play().
                if(selectedSeekWord>=0){
                    int relative=charForWord(selectedSeekWord)-charForWord(current.start);
                    long ms=EdgeSentenceSeek.at(relative,current.text,speechFor(current).readTimings(current.file).words);
                    // No matching boundary in a multi-sentence cached group:
                    // never replay that group's beginning or its second word.
                    // setAnchor() should already have selected an exact-sentence
                    // override. Refuse an unsafe seek if metadata changed meanwhile.
                    if(ms<0 && current.start!=selectedSeekWord){
                        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("NAVIGATION","SEEK_REFUSED missing_first_word start="+
                            current.start+" requested="+selectedSeekWord);}
                        error="Не удалось найти точное начало предложения для повтора";
                        changed();return;
                    }
                    if(ms<0)ms=0; // An isolated sentence must start at 0.
                    {if(ReaderDiagnosticLog.enabled()) Log.i("EdgeSentenceSeek","word="+selectedSeekWord+
                        " clip="+current.start+" startMs="+ms+
                        (selectedOverrides.contains(current)?" exact-fragment":" WordBoundary"));}
                    replayStartWord=selectedSeekWord;
                    replayTrackKey=current.key+":"+current.start;
                    player.armSelectedPosition(replayTrackKey,ms);
                    selectedSeekWord=-1;
                }
                addTrack(current);
            }
            // Attach the following cached/live source as soon as first bytes
            // exist, even if the currently playing MP3 is still a live source.
            // Never skip an unprepared current clip to append a later one.
            if(player.hasTrack(current.key+":"+current.start) && ahead!=null
                    &&(current.ready()||(waiting!=null&&waiting.networkDone&&!waiting.networkFailed))){
                if(ahead.ready()){
                    addTrack(ahead);
                    Clip previous=ahead;
                    for(int prepared=1;prepared<4;prepared++){
                        if(!player.hasTrack(previous.key+":"+previous.start)||readyAudioMs(current)>=30000L)break;
                        Clip next=nextPlayable(previous.end);if(next==null||!canAdvanceAcrossIgnored(previous.end,next.start)||!next.ready())break;
                        addTrack(next);previous=next;
                    }
                }else{
                    LiveJob preloaded=liveFor(ahead);
                    if(preloaded!=null&&preloaded.buffer!=null&&!preloaded.attached&&
                            preloaded.buffer.available()>0){
                        preloaded.attached=true;
                        player.appendLive(ahead.key+":"+ahead.start,ahead.start,
                            ahead.end,preloaded.buffer);
                    }
                }
            }
            if(player.playRequested())player.resumeEndedAt(current.start);
            if(ReaderDiagnosticLog.enabled()&&player.hasTrack(current.key+":"+current.start)){
                if(!lastTransitionWaitKey.isEmpty() &&
                        lastTransitionWaitKey.equals(current.key+":"+current.start)){
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","NEXT_CLIP_READY start="+current.start+
                        " waited_ms="+(SystemClock.elapsedRealtime()-lastTransitionWaitAtMs));}
                    lastTransitionWaitKey="";
                }
            }
        }
        if(player==null||!player.playRequested()){changed();return;}
        if(EdgeSpeechQueue.remainingMs()>0){EdgeSpeechQueue.setReaderHeadroom(false);changed();return;}
        if(!current.ready()&&liveFor(current)==null&&
                !current.awaitingUserRetry && current.retryAt<=SystemClock.elapsedRealtime())startLive(current);
        // Do not flood the endpoint before the first playable frames exist.
        LiveJob currentJob=liveFor(current);
        boolean startedAudio=current.ready()||(currentJob!=null&&currentJob.buffer!=null&&
                currentJob.buffer.available()>0);
        if(startedAudio&&EdgeSpeechQueue.allowPrefetch())prefetchWindow(current);
        long readyMs=readyAudioMs(current);
        EdgeSpeechQueue.reportReaderBuffer(player.bufferedPlaybackMs(),readyMs);
        EdgeSpeechQueue.setReaderHeadroom(player.isPlaying()&&readyMs>=20000L&&player.bufferedPlaybackMs()>=1500L);
        changed();
    }
    /** Returns true while the currently requested clip is being restored from SAF.
     * A failed/absent clip is attempted only once and then falls back to synthesis.
     * No SAF operation runs on the main thread or blocks bookReady.
     */
    private void continueAfterRestore(){
        if(destroyed)return;
        // An active, paused reader is NOT the same thing as active playback.
        // On cache miss / timeout continue the same one-clip warmup.
        if(active&&player!=null&&player.playRequested())pump();
        else {
            if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_STARTUP","WARMUP_AFTER_SAF");
            warmCurrent();if(active)pump();
        }
    }
    private boolean offlineForRestore(){
        try{
            android.net.ConnectivityManager cm=(android.net.ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
            if(cm==null)return false;
            android.net.NetworkCapabilities caps=cm.getNetworkCapabilities(cm.getActiveNetwork());
            return caps==null||!caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
        }catch(Exception ignored){return false;}
    }
    private boolean lazyRestore(Clip clip){
        if(clip==null||directory==null||clip.ready()||clip.ignored)return false;
        prepareClip(clip);
        if(!clip.key.isEmpty()&&(EdgeTimingRepair.publishing(new File(directory,clip.key+".mp3"))||EdgeTimingRepair.pending(new File(directory,clip.key+".mp3"))))return true;
        if(clip.ready()||clip.key==null||clip.key.isEmpty())return false;
        String identity=bookUri+"|"+clip.key;
        final boolean foreground=active&&player!=null&&player.playRequested()&&
            clip==clipAt(anchorWord);
        final boolean offline=offlineForRestore();
        if(lazyPending.contains(identity)){
            if(offline)return true;
            if(!EdgeFirstAudioPolicy.bypassPendingRestore(
                    foreground,lazyForeground.contains(identity)))return true;
            // A paused warmup might already be waiting 9 seconds for SAF.
            // User Play cancels that restore immediately instead of inheriting it.
            java.util.concurrent.atomic.AtomicBoolean old=lazyCommitPermits.remove(identity);
            if(old!=null)old.set(false);
            lazyPending.remove(identity);lazyForeground.remove(identity);
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE_STARTUP","SAF_RESTORE_BYPASS pending_warmup=true");}
            {if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.stage("SAF_RESTORE_BYPASS","previous_warmup=true");}
            return false;
        }
        if(!lazyAttempted.add(identity))return false;
        if(WebPageImporter.temporary(this,bookUri)||EdgeFolderPicker.selected(this)==null)return false;
        final long waitMs=offline?30000L:EdgeFirstAudioPolicy.restoreWaitMs(foreground);
        final java.util.concurrent.atomic.AtomicBoolean commitAllowed=
            new java.util.concurrent.atomic.AtomicBoolean(true);
        final long restoreCallAt=SystemClock.elapsedRealtime();
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE_STARTUP","SAF_RESTORE_START foreground="+foreground+
            " grace_ms="+waitMs);}
        if(foreground){if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.stage("SAF_RESTORE_CHECK","grace_ms="+waitMs);}
        int chapterNumber=0;
        int character=charForWord(clip.start);
        if(chapters!=null)for(int i=0;i<chapters.size();i++){
            if(chapters.get(i).startChar<=character)chapterNumber=i;else break;
        }
        final int chapter=chapterNumber;
        final String requested=bookUri,requestedKey=clip.key,requestedTitle=title;
        final File folder=directory;
        lazyPending.add(identity);
        if(foreground)lazyForeground.add(identity);
        lazyCommitPermits.put(identity,commitAllowed);
        final Runnable restoreDeadline=()->{
            if(destroyed||!requested.equals(bookUri)||directory!=folder)return;
            if(lazyCommitPermits.get(identity)!=commitAllowed||!lazyPending.remove(identity))return;
            lazyForeground.remove(identity);
            // A timed-out worker is forbidden from publishing over a new live MP3.
            commitAllowed.set(false);
            lazyCommitPermits.remove(identity);
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE_STARTUP","SAF_RESTORE_TIMEOUT elapsed_ms="+
                (SystemClock.elapsedRealtime()-restoreCallAt)+" foreground="+foreground+" start="+clip.start);}
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","TRANSITION_STALLED saf_restore_timeout start="+clip.start);}
            // The attempted key remains recorded; a second SAF read is not
            // started while the first provider call is still pending.
            continueAfterRestore();
        };
        main.postDelayed(restoreDeadline,waitMs);
        work(clipRestore,requested,()->{
            boolean restored=commitAllowed.get()&&EdgeChapterArchive.restoreClip(
                this,requested,requestedTitle,folder,chapter,requestedKey,
                commitAllowed::get);
            main.post(()->{
                main.removeCallbacks(restoreDeadline);
                if(lazyCommitPermits.get(identity)!=commitAllowed)return;
                boolean stillPending=lazyPending.remove(identity);
                lazyForeground.remove(identity);
                lazyCommitPermits.remove(identity);
                if(!stillPending||!commitAllowed.get())return;
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE_STARTUP","SAF_RESTORE_RESULT hit="+restored+
                    " elapsed_ms="+(SystemClock.elapsedRealtime()-restoreCallAt));}
                if(destroyed||!requested.equals(bookUri)||directory!=folder||
                    !requestedKey.equals(clip.key))return;
                if(restored){
                    File file=new File(folder,requestedKey+".mp3");
                    if(EdgeAudioManager.ready(file)){
                        clip.file=file;clip.bytes=file.length();
                        for(Clip candidate:archive)if(requestedKey.equals(candidate.key)){
                            candidate.file=file;candidate.bytes=file.length();
                        }
                        firstTrackReady(clip,"saf-lazy");
                        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","TRANSITION_RECOVERED saf_restored start="+clip.start);}
                    }
                }
                continueAfterRestore();
            });
        });
        return true;
    }
    /** Conservative playable-time estimate from contiguous complete MP3s (48 kbps)
     * and actual decoder buffer. The two values are not added: they overlap. */
    private long readyAudioMs(Clip current){
        if(current==null||player==null||!player.playRequested()||!player.isPlaying()||
                !player.currentKey().equals(current.key+":"+current.start))return 0L;
        long decoder=player.bufferedPlaybackMs();
        long audio=0L;
        if(current.ready()){
            long duration=player.durationMs();
            if(duration<=0)duration=EdgeDurationCache.get(this,current.file);
            if(duration<=0)duration=current.bytes/6L;
            audio=current.trim?player.remainingMediaMs():Math.max(0L,duration-player.positionMs());
            int at=current.end;
            for(int i=0;i<EdgePrefetchPlanner.LIVE_CANDIDATES&&at<offsets.size()&&audio<225000L;i++){
                Clip next=byStart.get(at);
                if(next==null||next.end<=at||next.key.isEmpty()||!next.revision.equals(speechRevision))break;
                if(next.ignored){at=next.end;continue;}
                if(!next.ready()||(next.trim&&!player.hasTrack(next.key+":"+next.start)))break;
                long measured=player.preparedDurationMs(next.key+":"+next.start);if(measured<=0)measured=EdgeDurationCache.get(this,next.file);
                audio+=Math.max(0L,measured>0?measured:next.bytes/6L);at=next.end;
            }
        }
        return Math.max(decoder,(long)(audio/Math.max(.5f,player.playbackSpeed())));
    }
    /** Quickify-inspired finite window: candidate selection and network concurrency
     * are separate. Cache, existing jobs, and failed requests are checked first. */
    private void prefetchWindow(Clip current){
        if(current==null||directory==null||player==null||!player.playRequested())return;
        if(prefetchForStart!=current.start){prefetchForStart=current.start;prefetchIssued=0;}
        long headroom=readyAudioMs(current);
        int budget=EdgePrefetchPlanner.budget(current.text.length(),false);
        if(headroom<15000L)budget=Math.max(budget,Math.round(2400*player.playbackSpeed()));
        else if(headroom<20000L)budget=Math.max(budget,Math.round(1800*player.playbackSpeed()));
        if(SystemClock.elapsedRealtime()>=nextBufferLogAt){
            nextBufferLogAt=SystemClock.elapsedRealtime()+5000L;
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","AUDIO_BUFFER_HEALTH buffered_ms="+player.bufferedPlaybackMs()+" ready_estimate_ms="+headroom+" active_ws="+EdgeSpeechQueue.activeCountForTest());}
        }
        if(headroom>=30000L)return;
        ArrayList<Clip> candidates=new ArrayList<>();
        ArrayList<Integer> lengths=new ArrayList<>();
        int position=current.end;
        for(int i=0;i<EdgePrefetchPlanner.LIVE_CANDIDATES&&position<offsets.size();i++){
            Clip candidate=clipAt(position);
            if(candidate==null||candidate.end<=position)break;
            if(!shouldIgnore(candidate)){
                candidates.add(candidate);lengths.add(candidate.text.length());
            }
            position=candidate.end;
        }
        int pending=0;
        for(LiveJob j:liveJobs.values())if(!j.networkDone&&j.clip!=current)pending++;
        for(int index:EdgePrefetchPlanner.selectLive(lengths,budget,headroom<20000L?24:12)){
            if(pending>=EdgeSpeechQueue.MAX_PREFETCH)break;
            Clip candidate=candidates.get(index);
            if(lazyRestore(candidate))continue;
            if(candidate.ready()||liveFor(candidate)!=null||candidate.awaitingUserRetry||candidate.failures>0||
                    candidate.retryAt>SystemClock.elapsedRealtime())continue;
            // Cache key is scoped by spoken text, voice, rate and pronunciation.
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PREFETCH","schedule chars="+candidate.text.length()+" pending_before="+pending);}
            startLive(candidate,false,true);
            pending++;prefetchIssued++;
        }
    }
    private void addTrack(Clip clip){
        if(player==null||clip==null||!clip.ready())return;
        String key=clip.key+":"+clip.start;if(player.hasTrack(key))return;
        if(!clip.trim){player.appendReady(key,clip.start,clip.end,clip.file);return;}
        final File raw=clip.file;final float speed=player.playbackSpeed();final int gap=gapFor(clip);
        final String identity=raw.getAbsolutePath()+":"+raw.lastModified()+":"+raw.length()+":"+gap+":"+speed;
        if(clip.prepared!=null){EdgeReadestAudio.Prepared p=clip.prepared;clip.prepared=null;if(identity.equals(clip.prepIdentity)){player.appendPrepared(key,clip.start,clip.end,raw,p);return;}p.delete();}
        if(identity.equals(clip.prepFailed)){player.appendReady(key,clip.start,clip.end,raw);return;}
        if(clip.prepPending||pcmPending>=4)return;
        clip.prepPending=true;pcmPending++;final long generation=bookLoadGeneration,epoch=playlistEpoch;
        readestPrep.execute(()->{EdgeReadestAudio.Prepared p=EdgeReadestAudio.prepare(this,raw,gap,speed);main.post(()->{
            pcmPending--;clip.prepPending=false;
            if(destroyed||generation!=bookLoadGeneration||epoch!=playlistEpoch||player==null||!raw.equals(clip.file)||player.playbackSpeed()!=speed){if(p!=null){if(!destroyed&&generation==bookLoadGeneration&&epoch==playlistEpoch&&player!=null&&raw.equals(clip.file))p.retainForRetime();p.delete();}if(!destroyed)pump();return;}
            if(p==null)clip.prepFailed=identity;else{clip.prepared=p;clip.prepIdentity=identity;}pump();
        });});
    }
    private LiveJob liveFor(Clip clip){
        if(clip==null||directory==null)return null;
        return liveJobs.get(new File(directory,clip.key+".mp3").getAbsolutePath());
    }
    /** MP3 frames stream immediately; speculative segments keep their own
     * buffers so the reader can attach when the playback cursor catches up. */
    private void startLive(Clip clip){startLive(clip,false,false);}
    private void startLive(Clip clip,boolean warmup){startLive(clip,warmup,false);}
    private void startLive(Clip clip,boolean warmup,boolean ahead){
        if(clip==null||clip.ready()||directory==null||liveFor(clip)!=null||shouldIgnore(clip))return;
        if(EdgeTimingRepair.publishing(new File(directory,clip.key+".mp3"))||EdgeTimingRepair.pending(new File(directory,clip.key+".mp3")))return;
        if(lazyRestore(clip))return;
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("CACHE","cache_miss schedule start="+clip.start+" end="+clip.end+
            " warmup="+warmup+" ahead="+ahead);}
        if(!warmup&&!ahead){if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.stage("NETWORK_REQUEST","chars="+clip.text.length());}
        lastHttp429=false; // a new explicit synthesis may report other real errors
        final LiveJob job=new LiveJob(clip,directory,bookUri);
        final String savedBookTitle=title;final int savedBookWords=offsets.size();
        job.speech=speechFor(clip);
        if(!job.speech.cacheKey(voice(),rateFor(clip)).equals(clip.key))return;
        final boolean foreground=!warmup&&!ahead&&(clip==clipAt(anchorWord));
        if(!clip.trim&&(foreground||warmup||ahead)){
            job.buffer=new EdgeLiveBuffer();
        }
        if(foreground && player!=null && job.buffer!=null){
            job.attached=true;
            // Bind Media3 to streaming bytes BEFORE starting network synthesis.
            // The first MP3 frame can begin decoding without waiting for turn.end.
            // Priority clips start at a real sentence boundary. WordBoundary may
            // later refine the requested word position for a cached MP3.
            if(selectedSeekWord==clip.start && selectedOverrides.contains(clip)){
                replayStartWord=selectedSeekWord;
                replayTrackKey=clip.key+":"+clip.start;
                selectedSeekWord=-1;
            }
            player.appendLive(clip.key+":"+clip.start,clip.start,clip.end,job.buffer);
        }
        liveJobs.put(job.fileId,job);
        final String diagnosticKey=clip.key+":"+clip.start;
        final String voiceNameAtRequest=voice(),rateAtRequest=rateFor(clip);
        {if(ReaderDiagnosticLog.enabled()) EdgeTtsDiagnostics.requested(diagnosticKey,clip.text.length(),warmup);}
        error="";changed();
        job.request=EdgeTtsClient.synthesize(job.speech.spoken,voiceNameAtRequest,rateAtRequest,
            foreground?EdgeSpeechQueue.PLAY:EdgeSpeechQueue.PREFETCH,
            new EdgeTtsClient.Callback(){
                @Override public void progress(int count,long bytes){}
                @Override public void connected(){
                    {if(ReaderDiagnosticLog.enabled()) EdgeTtsDiagnostics.connected(diagnosticKey);}
                    if(foreground){if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.stage("WS_CONNECTED","");}
                }
                @Override public void audio(byte[] packet,int start,int length){
                    {if(ReaderDiagnosticLog.enabled()) EdgeTtsDiagnostics.firstMp3(diagnosticKey,length);}
                    if(foreground){if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.stage("FIRST_MP3_PACKET","bytes="+length);}
                    if(job.buffer!=null)try{job.buffer.append(packet,start,length);}
                    catch(java.io.IOException e){{if(ReaderDiagnosticLog.enabled()) Log.w("EdgeSpeech","Live buffer rejected MP3",e);}}
                    if(!job.firstAudioNotified){
                        job.firstAudioNotified=true;
                        main.post(()->{if(job.bookId.equals(bookUri)&&active){
                            if(job.buffer!=null)firstTrackReady(clip,"stream");pump();
                        }});
                    }
                }
                @Override public void metadata(List<EdgeWordTimings.Boundary> marks){
                    // Only current audio needs per-word partial mapping. Speculative
                    // jobs batch snapshots; final mapping remains authoritative.
                    if(!foreground&&!job.promoted&&job.lastMappedMarks>0&&marks.size()-job.lastMappedMarks<16)return;
                    if(job.alignment==null)job.alignment=job.speech.liveAlignment();
                    job.timings=job.alignment.update(marks);job.lastMappedMarks=marks.size();
                    if(ReaderDiagnosticLog.detailedTts()&&(marks.size()==1||marks.size()%16==0)){if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL","WORD_BOUNDARY_RECEIVED start="+clip.start+" raw="+marks.size()+" mapped="+job.timings.size());}
                    main.post(()->{if(job.bookId.equals(bookUri)&&liveJobs.get(job.fileId)==job)changed();});
                }
                @Override public void finished(byte[] mp3,int parts,String problem){
                    finished(mp3,parts,problem,Collections.emptyList());
                }
                @Override public void finished(byte[] mp3,int parts,String problem,
                        List<EdgeWordTimings.Boundary> metadata){
                    if(problem==null)job.timings=job.speech.aligned(metadata);
                    job.networkFailed=problem!=null;
                    job.networkDone=true;
                    if(problem==null&&ReaderDiagnosticLog.detailedTts()){
                        List<EdgeWordTimings.Word> spokenAligned=EdgeWordTimings.align(job.speech.spoken,metadata);
                        List<EdgeWordTimings.Word> aligned=job.timings;
                        EdgeWordTimings.Coverage coverage=job.speech.coverage(aligned),spokenQuality=job.speech.spokenCoverage(spokenAligned);
                        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL","TIMING_SYNTHESIS_COMPLETE start="+clip.start+" raw="+metadata.size()+" aligned="+spokenAligned.size()+" mapped="+aligned.size()+" spoken_expected="+spokenQuality.spokenCount+" spoken_covered="+spokenQuality.coveredCount+" expected="+coverage.spokenCount+" covered="+coverage.coveredCount+" missing="+coverage.missing);}
                    }
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE","request callback "+(problem==null?"ok":
                        problem.contains("HTTP 429")?"http429":"error")+" frames="+parts+
                        " start="+clip.start);}
                    {if(ReaderDiagnosticLog.enabled()) EdgeTtsDiagnostics.finished(diagnosticKey,problem,
                        job.timings==null?0:job.timings.size());}
                    if(problem!=null){
                        if(foreground){if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.stage("NETWORK_ERROR","category="+
                            (problem.contains("HTTP 429")?"http429":
                                problem.contains("Предложение превышает")?"ssml_limit":"transport"));}
                        if(problem.contains("HTTP 429"))lastHttp429=true;
                        if(job.buffer!=null)job.buffer.fail(new java.io.IOException(problem));
                        main.post(()->{
                            if(!liveJobs.remove(job.fileId,job))return;
                            if(player!=null && job.buffer!=null){
                                if(diagnosticKey.equals(player.currentKey())){playlistEpoch++;
                                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","AUDIO_RANGE_GAP_PREVENTED start="+clip.start+" end="+clip.end);}}
                                player.evictFailedLive(diagnosticKey);
                            }
                            if(!job.bookId.equals(bookUri)||!clip.key.equals(job.speech.cacheKey(voice(),rateFor(clip))))return;
                            if(problem.contains("прерван ради активного чтения")){
                                clip.retryAt=SystemClock.elapsedRealtime()+500L;
                                clip.awaitingUserRetry=false;
                                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PREFETCH","PREEMPTED start="+clip.start);}
                                main.postDelayed(()->{if(!destroyed&&active&&job.bookId.equals(bookUri))pump();},500L);
                                return;
                            }
                            clip.failures++;
                            clip.awaitingUserRetry=!problem.contains("прерван ради активного чтения");
                            if(problem.contains("HTTP 429")){
                                getSharedPreferences("reader",0).edit().putLong(
                                    "edge_v2_retry_after_epoch_ms",
                                    System.currentTimeMillis()+EdgeSpeechQueue.remainingMs()).apply();
                                // One failed request is not an indefinite block. The
                                // queue honors an actual Retry-After, if supplied.
                                clip.retryAt=SystemClock.elapsedRealtime()+
                                    Math.max(1,EdgeSpeechQueue.remainingMs());
                            }else{
                                // No background retry loop: new tap/Play can retry now.
                                clip.retryAt=0;
                            }
                            // HTTP 429 remains diagnostic-only (Logcat), not a UI popup.
                            if(problem.contains("HTTP 429")){
                                {if(ReaderDiagnosticLog.enabled()) Log.w("EdgeSpeech", "Edge TTS HTTP 429; remaining cooldown="+
                                    EdgeSpeechQueue.remainingMs()+"ms");}
                                error="";
                            }else error="Edge TTS: "+problem;
                            persist();changed();
                            // A transient first-packet timeout is not proof Edge is offline.
                            // Retry only the active foreground fragment once, never prefetch.
                            boolean hardLimitExceeded=problem.contains("Предложение превышает допустимый размер");
                            boolean limited=problem.contains("HTTP 429");
                            if(clip!=clipAt(anchorWord)&&!hardLimitExceeded){
                                clip.awaitingUserRetry=false;
                                // Let the first foreground selection retry, not speculative work.
                                clip.retryAt=Math.max(clip.retryAt,SystemClock.elapsedRealtime()+500L);
                            }
                            long retryDelay=limited?Math.max(1000L,EdgeSpeechQueue.remainingMs()):900L;
                            // Do not wait indefinitely in a buffering state for long server limits.
                            boolean retryNow=!hardLimitExceeded&&clip.failures==1&&active&&player!=null&&
                                player.playRequested()&&(!limited||retryDelay<=30000L)&&
                                !problem.contains("прерван ради активного чтения")&&
                                (anchorWord>=clip.start&&anchorWord<clip.end);
                            if(retryNow){
                                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE","EDGE_RETRY_SCHEDULED attempt=2 delay_ms="+retryDelay);}
                                final long retryEpoch=playlistEpoch;
                                main.postDelayed(()->{
                                    if(retryEpoch!=playlistEpoch||destroyed||!active||player==null||!player.playRequested()||
                                        !bookUri.equals(job.bookId)||clip.ready()||
                                        clip!=clipAt(anchorWord)||anchorWord<clip.start||anchorWord>=clip.end)return;
                                    clip.awaitingUserRetry=false;clip.retryAt=0;
                                    pump();
                                },retryDelay);
                            }else if(!problem.contains("прерван ради активного чтения")&&
                                    active&&player!=null&&player.playRequested()&&clip==clipAt(anchorWord)){
                                startBackupTtsForFailedClip(clip,hardLimitExceeded);
                                if(!backupTtsActivated)player.pause();
                            }
                            if(idlePrefetchRequested&&!active){idlePrefetchRequested=false;stopSelf();}
                        });
                        return;
                    }
                    if(DownloadOperationCoordinator.blocked("edge:"+job.bookId))return;
                    if(job.buffer!=null)job.buffer.complete();
                    work(io,job.bookId,()->{
                        if(DownloadOperationCoordinator.blocked("edge:"+job.bookId))return;
                        File saved=null;String failed=null;
                        try{saved=EdgeSpeechFiles.saveMapped(job.folder,
                            job.speech.cacheKey(voiceNameAtRequest,rateAtRequest),clip.text,
                            mp3,metadata,job.timings,file->job.speech.storeTimings(file,metadata));
                            if(saved!=null){
                                EdgeCommitJournal.record(job.folder,clip.start,clip.end,job.speech.cacheKey(voiceNameAtRequest,rateAtRequest));
                                if(!new File(job.folder.getParentFile(),"book.json").isFile())
                                    DownloadsRepository.storeEdgeMeta(job.folder.getParentFile(),job.bookId,savedBookTitle,savedBookWords);
                                EdgeAudioManager.invalidate(job.folder);
                                DownloadChangeBus.publish("edge:"+job.bookId);
                                EdgeAutoArchive.changed(getApplicationContext(),job.bookId,job.folder,clip.start,voiceNameAtRequest);
                            }}
                        catch(Exception e){failed=e.getMessage();}
                        final File ready=saved;final String cacheError=failed;
                        main.post(()->{
                            if(!liveJobs.remove(job.fileId,job))return;
                            // Never attach a late completion of a canceled, previous
                            // dictionary generation to a newly prepared clip.
                            if(!job.bookId.equals(bookUri) ||
                                !clip.key.equals(job.speech.cacheKey(voiceNameAtRequest,rateAtRequest)))return;
                            if(cacheError==null && ready!=null){
                                getSharedPreferences("reader",0).edit().remove(
                                    "edge_v2_retry_after_epoch_ms").apply();
                                clip.file=ready;clip.bytes=ready.length();clip.chunks=parts;
                                // Every newly completed fragment can finish a chapter.
                                // Publication runs off the UI thread; the reader continues
                                // using its temporary per-clip audio without a source jump.
                                // The durable commit already scheduled publication on the independent lane.
                                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("CACHE","saved mp3 bytes="+clip.bytes+
                                    " start="+clip.start+" end="+clip.end);}
                                SentenceChunks.Chunk basePart=SentenceChunks.forWord(sentenceParts,clip.start);
                                if(basePart!=null&&(clip.start!=basePart.fromWord||clip.end!=basePart.toWord))
                                    saveOverride(clip);
                                clip.failures=0;clip.retryAt=0;clip.awaitingUserRetry=false;
                            }else{
                                clip.failures++;clip.retryAt=0;clip.awaitingUserRetry=true;
                                error="Ошибка сохранения MP3: "+cacheError;
                            }
                            persist();pump();
                            if(idlePrefetchRequested&&!active){idlePrefetchRequested=false;stopSelf();}
                        });
                    });
                }
            });
    }
    private ArrayList<Integer> publicationOffsets=new ArrayList<>();
    /** Publication is independent of the current lazy window and Activity lifetime. */
    private void scheduleReadestPublication(Clip trigger,boolean committed){
        if(trigger==null||!trigger.readest||directory==null||destroyed||bookUri.isEmpty())return;
        if(committed)EdgeAutoArchive.changed(getApplicationContext(),bookUri,directory,trigger.start,voice());
        else EdgeAutoArchive.probe(getApplicationContext(),bookUri,directory,trigger.start,voice());
    }
    /** A selected sentence can have its own cache key. Preserve its coverage
     * even after the base sentence catalogue is regenerated for another voice.
     */
    private void saveOverride(Clip part){
        if(directory==null||part==null||!part.ready())return;
        final File folder=directory;final int start=part.start,end=part.end;
        final String key=part.key;
        work(io,bookUri,()->{
            try{
                File index=new File(folder,"selected_clips.json");
                JSONArray rows=new JSONArray();
                if(index.isFile()&&index.length()<4*1024*1024){
                    byte[] content=new byte[(int)index.length()];int pos=0;
                    try(java.io.FileInputStream in=new java.io.FileInputStream(index)){
                        int n;while(pos<content.length&&(n=in.read(content,pos,content.length-pos))>0)pos+=n;
                    }
                    rows=new JSONArray(new String(content,0,pos,StandardCharsets.UTF_8));
                }
                for(int i=0;i<rows.length();i++){
                    JSONObject old=rows.optJSONObject(i);
                    if(old!=null&&start==old.optInt("start",-1)&&end==old.optInt("end",-1)
                        &&key.equals(old.optString("key")))return;
                }
                rows.put(new JSONObject().put("start",start).put("end",end).put("key",key));
                android.util.AtomicFile atomic=new android.util.AtomicFile(index);
                java.io.FileOutputStream out=null;
                try{out=atomic.startWrite();out.write(rows.toString().getBytes(StandardCharsets.UTF_8));atomic.finishWrite(out);}
                catch(Exception e){if(out!=null)atomic.failWrite(out);throw e;}
            }catch(Exception ex){{if(ReaderDiagnosticLog.enabled()) Log.w("EdgeSpeech","Cannot index selected MP3",ex);}}
        });
    }
    /** Word timings become available with the committed MP3 sidecar. */
    EdgeSpeechTextTransform.Result timingSpeech(Clip c){
        // Use the immutable synthesis snapshot for a live clip.
        LiveJob job=liveFor(c);if(job!=null)return job.speech;
        Clip actual=byStart.get(c.start);
        if(actual!=null&&actual.key.equals(c.key)&&actual.text.equals(c.text)){
            EdgeSpeechTextTransform.Result prepared=preparedSpeech.get(actual);
            if(prepared!=null)return prepared;
        }
        return speechOptions==null?null:optionsFor(c,speechOptions).apply(c.text);
    }
    public List<EdgeWordTimings.Word> liveWords(Clip c){
        LiveJob j=liveFor(c);
        return j==null?Collections.emptyList():j.timings;
    }

    // During ordinary listening no legacy download()/retry() or notification exists.
    // EdgeFullBookService owns explicit whole-book background preparation.
    public boolean deleteClipAudio(int start){
        for(Clip c:archive)if(c.start==start){
            prepareClip(c);
            if(player!=null && player.isPlaying() && (c.key+":"+c.start).equals(player.currentKey())){error="Сначала приостановите воспроизведение текущего MP3";changed();return false;}
            LiveJob live=liveFor(c);
            if(live!=null){liveJobs.remove(live.fileId);
                if(live.request!=null)live.request.cancel();}
            if(player!=null)player.evictCachedTrack(c.key+":"+c.start);
            cancelTimingRepair();
            c.file=null;c.bytes=0;c.chunks=0;c.played=false;c.failures=0;c.retryAt=0;
            File item=new File(directory,c.key+".mp3");work(io,bookUri,()->{EdgeTimingRepair.discard(item);item.delete();EdgeWordTimings.sidecar(item).delete();main.post(()->{persist();pump();});});
            error="";changed();return true;
        }return false;
    }
    public boolean redownloadClip(int start){
        for(Clip c:archive)if(c.start==start){
            prepareClip(c);
            if(player!=null && player.isPlaying() && (c.key+":"+c.start).equals(player.currentKey())){error="Сначала приостановите воспроизведение текущего MP3";changed();return false;}
            LiveJob live=liveFor(c);
            if(live!=null){liveJobs.remove(live.fileId);
                if(live.request!=null)live.request.cancel();}
            if(player!=null)player.evictCachedTrack(c.key+":"+c.start);
            cancelTimingRepair();
            c.file=null;c.bytes=0;c.chunks=0;c.played=false;c.failures=0;c.retryAt=0;
            File item=new File(directory,c.key+".mp3");work(io,bookUri,()->{EdgeTimingRepair.discard(item);item.delete();EdgeWordTimings.sidecar(item).delete();main.post(()->{persist();setActive(true);pump();});});
            changed();return true;
        }return false;
    }
    public void clearAudio(Runnable done){
        // An explicit deletion must stop all ongoing writers first.
        active=false;
        EdgeSpeechQueue.setInteractivePlayback(false);
        cancelLiveExcept(null);
        for(LiveJob job:new ArrayList<>(liveJobs.values())){
            if(job.request!=null)job.request.cancel();
        }
        liveJobs.clear();
        if(player!=null)player.clearQueue();
        archive.clear();byStart.clear();pendingStarts.clear();priorityStart=-1;
        invalidateSpeech();
        clearSelectedOverrides();selectedSeekWord=-1;File folder=directory;
        work(io,bookUri,()->{if(folder!=null){File[] children=folder.listFiles();if(children!=null)for(File f:children)f.delete();}
            main.post(()->{restore();persist();changed();if(done!=null)done.run();});});
    }
    /** Restore only the ordered STRUCTURAL catalogue on the main thread.
     * No dictionary, MP3 stat, or JSON manifest operations are allowed here.
     * Each Clip is prepared lazily by clipAt() immediately before use.
     */
    private void restore(){
        long started=SystemClock.elapsedRealtime();
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("READER_STARTUP","edge_restore_start segments="+sentenceParts.size());}
        archive.clear();byStart.clear();pendingStarts.clear();priorityStart=-1;
        clearSelectedOverrides();selectedSeekWord=-1;
        for(SentenceChunks.Chunk part:sentenceParts){
            Clip clip=newClip(part);
            archive.add(clip);byStart.put(clip.start,clip);
        }
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("READER_STARTUP","edge_restore_end_ms="+
            (SystemClock.elapsedRealtime()-started)+" segments="+archive.size());}
    }
    private String currentSharedChapter(int at){
        if(chapters==null||chapters.size()==0)return "";
        BookChapterIndex.Chapter chapter=chapters.atChar(charForWord(at));
        return chapter==null?"":chapter.title;
    }
    private void persist(){
        if(directory==null||destroyed)return;
        // Debounce user seeks, download progress and track transitions. The entire
        // sentence index can be large; don't serialize it on every tap.
        main.removeCallbacks(saveIndex);
        main.postDelayed(saveIndex,250);
    }
    private static final class ClipIndexRow {
        final int start,end;final String key;final File file;final boolean queued,live,played;
        ClipIndexRow(Clip c,boolean queued,boolean live){this.start=c.start;this.end=c.end;this.key=c.key;this.file=c.file;this.queued=queued;this.live=live;this.played=c.played;}
    }
    private void persistNow(){
        if(directory==null)return;
        if(player!=null&&player.playRequested()&&bookReady){
            int word=currentSpeechWord();
            UnifiedReadingProgress.save(this,bookUri,word,offsets.size(),currentSharedChapter(word),true);
        }
        // Snapshot only immutable row fields on the main thread. The index may
        // contain thousands of files; never stat or serialize them in a frame.
        final ArrayList<ClipIndexRow> snapshot=new ArrayList<>();
        for(Clip c:archive)if(!c.key.isEmpty())snapshot.add(new ClipIndexRow(c,pendingStarts.contains(c.start),liveFor(c)!=null));
        final File folder=directory;final String owner=bookUri;
        work(indexWriter,owner,()->{
            // Preserve previously downloaded MP3 index rows for unopened
            // fragments. Lazy restore must not erase older cache coverage.
            android.util.AtomicFile atomic=new android.util.AtomicFile(new File(folder,"sentences.json"));
            java.io.FileOutputStream output=null;
            try{
                JSONArray merged=new JSONArray();
                for(ClipIndexRow row:snapshot){
                    boolean ready=row.file!=null&&row.file.isFile()&&row.file.length()>1500&&!EdgeTimingRepair.pending(row.file)&&!EdgeTimingRepair.publishing(row.file);
                    merged.put(new JSONObject().put("start",row.start).put("end",row.end).put("key",row.key)
                        .put("ready",ready).put("queued",row.queued).put("status",ready?"saved":row.live?"downloading":"missing").put("played",row.played));
                }
                java.util.HashSet<String> seen=new java.util.HashSet<>();
                for(int i=0;i<merged.length();i++){
                    JSONObject row=merged.optJSONObject(i);
                    if(row!=null)seen.add(row.optInt("start")+":"+row.optInt("end")+":"+row.optString("key"));
                }
                File original=new File(folder,"sentences.json");
                if(original.isFile()&&original.length()>2&&original.length()<24*1024*1024L){
                    byte[] buffer=new byte[(int)original.length()];int at=0;
                    try(java.io.FileInputStream input=new java.io.FileInputStream(original)){
                        int n;while(at<buffer.length&&(n=input.read(buffer,at,buffer.length-at))>0)at+=n;
                    }
                    JSONArray previous=new JSONArray(new String(buffer,0,at,StandardCharsets.UTF_8));
                    for(int i=0;i<previous.length();i++){
                        JSONObject row=previous.optJSONObject(i);
                        if(row==null)continue;
                        String key=row.optString("key","");
                        String identity=row.optInt("start")+":"+row.optInt("end")+":"+key;
                        if(key.matches("[a-fA-F0-9]{64}")&&seen.add(identity))merged.put(row);
                    }
                }
                output=atomic.startWrite();
                output.write(merged.toString().getBytes(StandardCharsets.UTF_8));
                atomic.finishWrite(output);
                EdgeAudioManager.invalidate(folder);
                DownloadChangeBus.publish("edge:"+owner);
            }catch(Exception ex){if(output!=null)atomic.failWrite(output);{if(ReaderDiagnosticLog.enabled()) Log.w("EdgeSentences","Cannot persist index",ex);}}
        });
    }
    @Override public void onDestroy(){
        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_LIFECYCLE","STREAM_DESTROY requested="+(player!=null&&player.playRequested()));
        if(current==this)current=null;        if(player!=null){player.setResumeSelection(null);player.setSentenceNavigation(null);player.setPauseSelection(null);}
        main.removeCallbacks(idleExpiry);
        main.removeCallbacks(saveIndex);
        persistNow(); // Last selected sentence / interrupted work survives process shutdown.
        destroyed=true;releaseClipPreparation();readestPrep.shutdownNow();dictionaryGeneration.incrementAndGet();dictionaryScan.shutdownNow();
        clipRestore.shutdown();chapterWriter.shutdown();archiveProbe.shutdownNow();archiveScan.shutdownNow();main.removeCallbacks(refreshReady);
        EdgeSpeechQueue.setInteractivePlayback(false);
        cancelLiveExcept(null);
        liveJobs.clear();
        if(player!=null)player.removeListener(listener);
        try{unregisterReceiver(switchReceiver);}catch(Exception ignored){}
        try{unregisterReceiver(dictionaryReceiver);}catch(Exception ignored){}
        if(playerBound)unbindService(playbackConnection);
        io.shutdown();indexWriter.shutdown();timingRepairIo.shutdown();tailAnalysis.shutdown();super.onDestroy();
    }
}
