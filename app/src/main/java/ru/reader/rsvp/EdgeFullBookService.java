package ru.reader.rsvp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Independent full-book producer. Does not bind to or control EdgePlaybackService. */
public final class EdgeFullBookService extends Service {
    static final String ADD="ru.reader.rsvp.edge.full.ADD";
    static final String RESUME="ru.reader.rsvp.edge.full.RESUME";
    static final String PAUSE="ru.reader.rsvp.edge.full.PAUSE";
    static final String STOP_CHAPTER="ru.reader.rsvp.edge.full.STOP_CHAPTER";
    static final String EXTRA_URI="book_uri",EXTRA_TITLE="book_title",EXTRA_VOICE="edge_voice";
    static final String EXTRA_RATE="edge_rate",EXTRA_CHARS="edge_chars",EXTRA_CHAPTER="edge_chapter";
    static final String EXTRA_FORCE="edge_force_reload";
    static final String EXTRA_CHAPTERS="edge_dictionary_chapters";
    private static final String CHANNEL="edge_full_book";
    private static final int NOTIFICATION_ID=1472;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    // Commands must remain responsive while a long-running synthesis occupies worker.
    private final ExecutorService commandLane=Executors.newSingleThreadExecutor();
    private final java.util.concurrent.atomic.AtomicInteger pendingCommands=new java.util.concurrent.atomic.AtomicInteger();
    private volatile int latestStartId;
    private volatile boolean destroyed,processing;
    private static volatile boolean serviceAlive;
    private static volatile EdgeFullBookService current;
    static void pauseForMutation(Context c,String uri)throws Exception{
        EdgeFullBookService s=current;
        if(EdgeFullBookStore.find(c,uri,"")==null&&(s==null||!uri.equals(s.synthesizingUri)))return;
        if(s!=null){s.commandLane.submit(()->s.applyCommand(new Intent().setAction(PAUSE).putExtra(EXTRA_URI,uri))).get(15,java.util.concurrent.TimeUnit.SECONDS);}
        else for(EdgeFullBookStore.Job job:EdgeFullBookStore.list(c))if(uri.equals(job.uri))EdgeFullBookStore.pauseAll(job);
    }
    static boolean isServiceAlive(){return serviceAlive;}
    // Only the coordinator writes final files and durable job progress. Four
    // independent network turns may be in flight, with a bounded result window.
    private final Object bulkLock=new Object();
    private final java.util.LinkedHashMap<String,BulkTurn> bulkTurns=new java.util.LinkedHashMap<>();
    private static final int BULK_WINDOW=4;
    private volatile boolean bulkRateLimited;
    private static final class BulkTurn {
        final Result result=new Result();final CountDownLatch done=new CountDownLatch(1);
        EdgeTtsClient client;
    }
    private void cancelBulkTurns(){
        java.util.ArrayList<BulkTurn> canceled;
        synchronized(bulkLock){canceled=new java.util.ArrayList<>(bulkTurns.values());bulkTurns.clear();}
        for(BulkTurn turn:canceled){if(turn.client!=null)turn.client.cancel();turn.result.close();turn.result.error="Подготовка остановлена";turn.done.countDown();}
    }
    private void discardBulkTurn(String key){
        BulkTurn turn;synchronized(bulkLock){turn=bulkTurns.remove(key);}
        if(turn!=null){if(turn.client!=null)turn.client.cancel();turn.result.close();turn.done.countDown();}
    }
    private volatile String synthesizingUri="";
    private volatile int synthesizingChapter=EdgeFullBookStore.PLAN;
    private int notificationCounter;
    /** Single bounded prepared-book cache: no repeated segmentation for each queued chapter. */
    private PreparedJob lastPrepared;
    private static final class PreparedJob {
        final String key;final long createdAt;
        final BookLoader.Book book;final JSONArray index;
        final ArrayList<Integer> offsets;
        final EdgeSpeechTextTransform.Options speech;
        PreparedJob(String key,long now,BookLoader.Book book,JSONArray index,
                ArrayList<Integer> offsets,EdgeSpeechTextTransform.Options speech){
            this.key=key;createdAt=now;this.book=book;this.index=index;
            this.offsets=offsets;this.speech=speech;
        }
    }
    private long contentStamp(String uri){
        try(android.database.Cursor c=getContentResolver().query(Uri.parse(uri),
                new String[]{android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                    android.provider.DocumentsContract.Document.COLUMN_SIZE},null,null,null)){
            if(c!=null&&c.moveToFirst())return c.getLong(0)*31L+c.getLong(1);
        }catch(Exception ignored){}
        return 0L;
    }
    private PreparedJob prepared(EdgeFullBookStore.Job job)throws Exception{
        EdgeSpeechTextTransform.Options speech=EdgeDictionaryStore.get(this).options().withoutPauseRules();
        long now=android.os.SystemClock.elapsedRealtime();
        String key=job.uri+"|"+job.voice+"|readest217|"+job.chars+"|"+
            speech.fingerprint()+"|"+contentStamp(job.uri);
        if(lastPrepared!=null&&key.equals(lastPrepared.key)
                &&now-lastPrepared.createdAt<120000L)return lastPrepared;
        UnifiedBookSession session=UnifiedBookSession.open(this,Uri.parse(job.uri));
        BookLoader.Book book=session.book;
        String raw=book.text==null?"":book.text;
        if(raw.trim().isEmpty())throw new Exception("В книге нет текста для озвучки");
        EdgeSpeechLayout.liveForFolder(job.mp3Folder(),"adaptive"); // preserve the existing classic plan before sentence files arrive
        ArrayList<SentenceChunks.Chunk> parts=session.edgeGroups(speech,
            EdgeSpeechLayout.sentences());
        if(parts.isEmpty())throw new Exception("Не удалось разбить текст на фрагменты");
        JSONArray index=new JSONArray();
        for(SentenceChunks.Chunk part:parts){
            EdgeSpeechTextTransform.Result converted=speech.apply(part.text);
            if(converted.skipSynthesis()||EdgeReadestPolicy.decorative(part.text))continue;
            JSONObject row=new JSONObject();row.put("start",part.fromWord).put("end",part.toWord);
            row.put("text",part.text).put("key",converted.cacheKey(job.voice,"+0%")).put("readest",true).put("rate","+0%").put("mapHash",converted.mapHash());
            int chapter=EdgeReadestChapterPlan.chapter(book.chapters,part.fromChar);
            row.put("gapMs",EdgeReadestPolicy.gapAfter(raw,part.toChar,part.text,chapter+1<book.chapters.size()&&part.toChar>=book.chapters.get(chapter+1).startChar-1));
            index.put(row);
        }
        PreparedJob ready=new PreparedJob(key,now,book,index,
            new ArrayList<>(session.ttsWordPositions()),speech);
        lastPrepared=ready;return ready;
    }

    @Override public void onCreate(){super.onCreate();
        serviceAlive=true;current=this;
        commandLane.execute(()->EdgeFullBookStore.recoverInterrupted(this));
        EdgeSpeechQueue.restoreCooldown(getSharedPreferences("reader",0)
                .getLong("edge_v2_retry_after_epoch_ms",0));
        if(Build.VERSION.SDK_INT>=26){NotificationManager nm=getSystemService(NotificationManager.class);
            if(nm!=null)nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Edge TTS: вся книга",NotificationManager.IMPORTANCE_LOW));}
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null)return START_NOT_STICKY;
        latestStartId=startId;
        final Intent request=new Intent(intent);
        pendingCommands.incrementAndGet();
        if(!processing && (ADD.equals(request.getAction())||RESUME.equals(request.getAction()))) {
            // ForegroundService must be acknowledged before slower SAF/JSON work.
            try{startForeground(NOTIFICATION_ID,notification("Подготовка очереди",0,0));}
            catch(Exception error){{if(ReaderDiagnosticLog.enabled()) Log.w("EdgeFullBook","Foreground rejected",error);}}
        }
        commandLane.execute(()->{
            try{
                applyCommand(request);
            }catch(Exception error){{if(ReaderDiagnosticLog.enabled()) Log.e("EdgeFullBook","Не удалось выполнить команду",error);}}
            finally{
                pendingCommands.decrementAndGet();
                scheduleDrain();
            }
        });
        return START_REDELIVER_INTENT;
    }
    private void applyCommand(Intent intent){
        if(intent!=null){
            String action=intent.getAction(),uri=intent.getStringExtra(EXTRA_URI);
            if(ADD.equals(action)&&uri!=null&&!uri.isEmpty()){
                if(DownloadOperationCoordinator.blocked("edge:"+uri))return;
                String title=intent.getStringExtra(EXTRA_TITLE),voice=intent.getStringExtra(EXTRA_VOICE),rate=intent.getStringExtra(EXTRA_RATE);
                int chars=EdgeSegmentSettings.clamp(intent.getIntExtra(EXTRA_CHARS,EdgeSegmentSettings.DEFAULT));
                EdgeFullBookStore.Job created=EdgeFullBookStore.create(this,uri,title==null?"Книга":title,
                    voice==null?"ru-RU-SvetlanaNeural":voice,rate==null?"+0%":rate,chars);
                int[] selected=intent.getIntArrayExtra(EXTRA_CHAPTERS);
                if(selected!=null){for(int number:selected)if(number>=0)EdgeFullBookStore.chooseChapter(created,number,false);}
                else EdgeFullBookStore.chooseChapter(created,intent.getIntExtra(EXTRA_CHAPTER,-1),
                    intent.getBooleanExtra(EXTRA_FORCE,false));
                // Multiple chapter taps append independent durable tasks.
                // Never interrupt another chapter simply because it shares a book URI.
            }else if(STOP_CHAPTER.equals(action)&&uri!=null){
                int selected=intent.getIntExtra(EXTRA_CHAPTER,EdgeFullBookStore.PLAN);
                EdgeFullBookStore.stopChapter(this,uri,"",selected);
                if(uri.equals(synthesizingUri)&&selected==synthesizingChapter){
                    cancelBulkTurns();
                }
            }else if((RESUME.equals(action)||PAUSE.equals(action))&&uri!=null){
                for(EdgeFullBookStore.Job job:EdgeFullBookStore.list(this))if(uri.equals(job.uri)){
                    if(RESUME.equals(action)&&DownloadOperationCoordinator.blocked("edge:"+uri))return;
                    if(PAUSE.equals(action))EdgeFullBookStore.pauseAll(job);
                    else EdgeFullBookStore.resumeAll(job);
                    if(PAUSE.equals(action)&&uri.equals(synthesizingUri)){
                        cancelBulkTurns();
                    }
                    break;
                }
            }
        }
    }
    private synchronized void scheduleDrain(){
        if(!destroyed&&!processing){processing=true;worker.execute(this::drain);}
    }
    private Notification notification(String name,int done,int total){
        Intent click=new Intent(this,DownloadActivity.class);
        PendingIntent pi=PendingIntent.getActivity(this,52,click,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder b=new NotificationCompat.Builder(this,CHANNEL)
            .setSmallIcon(R.drawable.ic_reader).setContentTitle("Edge TTS · подготовка всей книги")
            .setContentText(name+" · "+done+(total>0?" из "+total:""))
            .setContentIntent(pi).setOnlyAlertOnce(true).setOngoing(true);
        if(total>0)b.setProgress(total,Math.min(done,total),false);else b.setProgress(0,0,true);
        return b.build();
    }
    private void notifyProgress(String title,int done,int total){
        if(++notificationCounter%2!=0&&done!=total)return;
        NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if(nm!=null)nm.notify(NOTIFICATION_ID,notification(title,done,total));
    }
    private void drain(){
        try{
            // One chapter coordinator at a time; each chapter can use four network turns.
            while(!destroyed){
                EdgeFullBookStore.Job next=EdgeFullBookStore.next(this);
                if(next==null)break;
                if(!DownloadOperationCoordinator.enter("edge:"+next.uri))break;
                try{EdgeFullBookStore.Job currentJob=EdgeFullBookStore.find(this,next.uri,next.title);
                    EdgeFullBookStore.Task selected=currentJob==null?null:EdgeFullBookStore.task(currentJob,next.chapter);
                    if(selected!=null&&EdgeFullBookStore.QUEUED.equals(selected.status)&&!DownloadOperationCoordinator.blocked("edge:"+next.uri))runJob(next);
                }
                finally{DownloadOperationCoordinator.leave("edge:"+next.uri);}
            }
        }finally{
            synchronized(this){processing=false;}
            boolean awaiting=false;
            for(EdgeFullBookStore.Job job:EdgeFullBookStore.list(this)){
                if(EdgeFullBookStore.QUEUED.equals(job.status)){awaiting=true;break;}
            }
            if(awaiting&&!destroyed){scheduleDrain();}
            else if(pendingCommands.get()==0&&!processing){
                // stopSelfResult protects a command accepted during drain shutdown.
                int stopId=latestStartId;
                if(stopSelfResult(stopId))stopForeground(STOP_FOREGROUND_REMOVE);
            }
        }
    }
    private void runJob(EdgeFullBookStore.Job job){
        job.mp3Dir=new File(EdgeBookStorage.bookFolder(this,job.uri,job.title),"EdgeTTS");job.mp3Dir.mkdirs();
        if(job.chapter==EdgeFullBookStore.PLAN){
            try{
                BookLoader.Book book=prepared(job).book;
                EdgeChapterArchive.invalidate(); // avoid using a stale 9-second SAF snapshot
                EdgeChapterArchive.ChapterSnapshot snapshot=EdgeChapterArchive.snapshot(this,job.uri,job.title);
                EdgeFullBookStore.planMissing(job,book.chapters,snapshot,
                    EdgeDictionaryStore.get(this).revisionNumber());
            }catch(Exception error){
                EdgeFullBookStore.progress(job,0,0,"Не удалось открыть оглавление: "+error.getMessage());
                EdgeFullBookStore.status(job,EdgeFullBookStore.FAILED);
            }
            return;
        }
        if(!EdgeFolderPicker.available(this)){
            EdgeFullBookStore.status(job,EdgeFullBookStore.FAILED);
            EdgeFullBookStore.progress(job,0,0,"Сначала выберите папку Edge TTS");
            return;
        }
        EdgeFullBookStore.status(job,EdgeFullBookStore.RUNNING);
        bulkRateLimited=false;
        try{
            PreparedJob prepared=prepared(job);
            BookLoader.Book book=prepared.book;
            String raw=book.text==null?"":book.text;
            JSONArray index=prepared.index;
            final EdgeSpeechTextTransform.Options speechOptions=prepared.speech;
            EdgeFullBookStore.writeQueue(job,index);
            DownloadsRepository.storeEdgeMeta(EdgeBookStorage.bookFolder(this,job.uri,job.title),
                job.uri,job.title,prepared.offsets.size());
            int count=index.length();
            BookChapterIndex.Chapter only=job.chapter>=0 && job.chapter<book.chapters.size()
                ?book.chapters.get(job.chapter):null;
            ArrayList<Integer> wordOffsets=prepared.offsets;
            if(job.chapter>=0&&only==null)throw new Exception("Выбранная глава недоступна");
            int eligible=0;
            for(int k=0;k<count;k++){
                JSONObject row=index.getJSONObject(k);
                if(only!=null&&EdgeChapterArchive.chapterFor(book.chapters,wordOffsets,row.optInt("start",0))!=job.chapter)continue;
                eligible++;
            }
            if(!job.forceReload&&eligible>0&&EdgeChapterArchive.acceptUnchangedPacked(this,job.uri,job.title,index,
                    book.chapters,wordOffsets,job.chapter,speechOptions.revision)){
                EdgeFullBookStore.progress(job,eligible,eligible,null);EdgeFullBookStore.status(job,EdgeFullBookStore.DONE);
                DownloadChangeBus.progress(this,"edge:"+job.uri,"edge:"+job.chapter,100,100,true);return;
            }
            // Restoring every existing chapter for each individual job is expensive.
            // Read SAF only if a clip needed for THIS chapter is actually absent.
            if(!job.forceReload){
                boolean missingCache=false;
                for(int k=0;k<index.length();k++){
                    JSONObject row=index.getJSONObject(k);
                    if(only!=null&&EdgeChapterArchive.chapterFor(book.chapters,wordOffsets,row.optInt("start",0))!=job.chapter)continue;
                    File candidate=new File(job.mp3Folder(),row.getString("key")+".mp3");
                    if(EdgeTimingRepair.pending(candidate)&&!EdgeTimingRepair.recover(candidate))
                        throw new Exception("Timing repair transaction could not be recovered");
                    if(!readyClip(candidate)){missingCache=true;break;}
                }
                if(missingCache)EdgeChapterArchive.restoreChapter(this,job.uri,job.title,
                    job.mp3Folder(),job.chapter);
            }
            if(job.forceReload){
                // Explicit destructive regeneration must not run while a reader
                // may still have the old MP3 in its playlist.
                while(EdgeSpeechQueue.interactivePlaybackActive()&&!destroyed){
                    if(!EdgeFullBookStore.running(job))return;
                    Thread.sleep(500L);
                }
                if(destroyed||!EdgeFullBookStore.running(job))return;
                for(int k=0;k<index.length();k++){
                    JSONObject row=index.getJSONObject(k);
                    if(only!=null&&EdgeChapterArchive.chapterFor(book.chapters,wordOffsets,row.optInt("start",0))!=job.chapter)continue;
                    File old=new File(job.mp3Folder(),row.getString("key")+".mp3");
                    EdgeTimingRepair.discard(old);
                    if(old.isFile())old.delete();
                    File wordFile=new File(old.getAbsolutePath()+".words.json");
                    if(wordFile.isFile())wordFile.delete();
                }
                EdgeFullBookStore.clearForce(job);
            }
            synthesizingUri=job.uri;synthesizingChapter=job.chapter;
            File[] abandoned=job.mp3Folder().listFiles((dir,name)->name.startsWith("edge_bulk_")&&name.endsWith(".part"));
            if(abandoned!=null)for(File part:abandoned)part.delete();
            int completed=readyInRange(job,index,book.chapters,wordOffsets,job.chapter);
            EdgeFullBookStore.progress(job,completed,eligible,null);
            for(int i=0;i<count&&!destroyed;){
                if(!EdgeFullBookStore.running(job))return;
                // If the user edits pronunciation during a full-book download,
                // do not publish a chapter built from the previous dictionary.
                if(EdgeDictionaryStore.get(this).revisionNumber()!=speechOptions.revision){
                    lastPrepared=null;
                    EdgeFullBookStore.status(job,EdgeFullBookStore.QUEUED);
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("REFRESH_CANCELLED","download chapter dictionary revision changed");}
                    return;
                }
                JSONObject o=index.getJSONObject(i);String key=o.getString("key");
                if(only!=null&&EdgeChapterArchive.chapterFor(book.chapters,wordOffsets,o.optInt("start",0))!=job.chapter){
                    i++;continue; // never synthesize unselected chapters
                }
                File target=new File(job.mp3Folder(),key+".mp3");
                if(EdgeTimingRepair.pending(target)&&!EdgeTimingRepair.recover(target))
                    throw new Exception("Timing repair transaction could not be recovered");
                if(readyClip(target)){discardBulkTurn(key);i++;continue;}
                if(!EdgeGenerationGuard.claim(target.getAbsolutePath())){
                    Thread.sleep(500);continue;
                }
                try{
                    if(readyClip(target)){discardBulkTurn(key);i++;continue;}
                    // Rebuild incomplete local pairs rather than passing a valid MP3
                    // without its WordBoundary sidecar to the SAF publisher.
                    if(target.exists()&&!readyClip(target)){
                        File timings=new File(target.getAbsolutePath()+".words.json");
                        if(!timings.isFile()||timings.length()==0){
                            while(EdgeSpeechQueue.interactivePlaybackActive()&&!destroyed){
                                if(!EdgeFullBookStore.running(job))return;
                                Thread.sleep(500L);
                            }
                            if(destroyed||!EdgeFullBookStore.running(job))return;
                            if(!readyClip(target)&&target.exists()&&!target.delete())throw new Exception("Не удалось заменить MP3 без разметки");
                        }
                    }
                    boolean saved=false;
                    String problem="Неизвестная ошибка синтеза";
                    for(int attempt=0;attempt<4&&!destroyed;attempt++){
                        if(!EdgeFullBookStore.running(job))return;
                        if(!bulkRateLimited&&EdgeSpeechQueue.remainingMs()>0){
                            // Short scheduler cooldown is not a failed chapter.
                            if(!EdgeFullBookStore.statusWhileRunning(job,EdgeFullBookStore.WAITING))return;
                            Thread.sleep(Math.min(500L,EdgeSpeechQueue.remainingMs()));
                            if(!EdgeFullBookStore.running(job))return;
                            if(!EdgeFullBookStore.statusWhileRunning(job,EdgeFullBookStore.RUNNING))return;
                            attempt--;continue;
                        }
                        fillBulkWindow(i,index,job,book.chapters,wordOffsets,speechOptions);
                        try(Result result=synthesize(key,o.getString("text"),job,speechOptions)){
                        if(!EdgeFullBookStore.running(job))return;
                        if(EdgeDictionaryStore.get(this).revisionNumber()!=speechOptions.revision){
                            lastPrepared=null;
                            EdgeFullBookStore.status(job,EdgeFullBookStore.QUEUED);
                            return;
                        }
                        if(result.file!=null&&result.error==null){
                            try{
                                File tmp=result.file;
                                EdgeSpeechFiles.publishStaged(tmp,target,file->result.transformation.storeTimings(file,result.boundaries));
                                saved=readyClip(target);
                                if(saved){
                                    EdgeAudioManager.invalidate(job.mp3Folder());
                                }else problem="Не удалось сохранить разметку WordBoundary";
                                tmp.delete();
                            }catch(Exception e){problem=e.getMessage();}
                        }else problem=result.error==null?"Сервис вернул не MP3":result.error;
                        }
                        if(bulkRateLimited){saved=false;problem="HTTP 429";}
                        if(saved)break;
                        if(problem!=null&&problem.contains("прерван ради активного чтения")){
                            // ReaderActivity preempted us; do not drop this chapter.
                            if(!EdgeFullBookStore.statusWhileRunning(job,EdgeFullBookStore.WAITING))return;
                            while(!EdgeSpeechQueue.bulkMayRun()&&!destroyed){
                                if(!EdgeFullBookStore.running(job))return;
                                Thread.sleep(500);
                            }
                            if(!EdgeFullBookStore.running(job))return;
                            if(!EdgeFullBookStore.statusWhileRunning(job,EdgeFullBookStore.RUNNING))return;
                            attempt--;continue;
                        }
                        if(problem!=null&&problem.contains("HTTP 429")){
                            getSharedPreferences("reader",0).edit().putLong(
                                "edge_v2_retry_after_epoch_ms",
                                System.currentTimeMillis()+EdgeSpeechQueue.remainingMs()).apply();
                            // Do not keep retrying a service that explicitly
                            // asked us to reduce the request rate.
                            {if(ReaderDiagnosticLog.enabled()) Log.w("EdgeFullBook","HTTP 429; Retry-After="+
                                EdgeSpeechQueue.remainingMs()+"ms");}
                            EdgeFullBookStore.progress(job,readyInRange(job,index,book.chapters,wordOffsets,job.chapter),eligible,
                                "HTTP 429 · повторите после паузы");
                            EdgeFullBookStore.pauseAll(job); // avoid hammering 429 across queued chapters
                            return;
                        }
                        Thread.sleep(500L); // fixed local retry gap; 429 never auto-retries
                    }
                    if(!saved){
                        EdgeFullBookStore.progress(job,readyInRange(job,index,book.chapters,wordOffsets,job.chapter),eligible,
                            "Фрагмент "+(i+1)+": "+problem);
                        EdgeFullBookStore.status(job,EdgeFullBookStore.FAILED);
                        return;
                    }
                }finally{EdgeGenerationGuard.release(target.getAbsolutePath());}
                i++;
                // Progress is persisted by this coordinator only; do not rescan
                // every file in the chapter after every successful download.
                completed=Math.min(eligible,completed+1);
                EdgeFullBookStore.progress(job,completed,eligible,null);
                if(job.chapter>=0)DownloadChangeBus.progress(this,"edge:"+job.uri,
                    "edge:"+job.chapter,completed,eligible,false);
                notifyProgress(job.title,completed,eligible);
            }
            // Completed Edge chapters now use one packed MP3 and one timing manifest.
            if(!EdgeFullBookStore.running(job))return;
            if(EdgeDictionaryStore.get(this).revisionNumber()!=speechOptions.revision){
                lastPrepared=null;EdgeFullBookStore.status(job,EdgeFullBookStore.QUEUED);return;
            }
            // Decode in the bulk worker, not UI. Retain the original MP3 and
            // persist bounds in the chapter manifest; failed analysis is safe fallback.
            for(int k=0;k<index.length();k++){
                if(destroyed||!EdgeFullBookStore.running(job))return;
                JSONObject row=index.getJSONObject(k);
                if(only!=null&&EdgeChapterArchive.chapterFor(book.chapters,wordOffsets,row.optInt("start",0))!=job.chapter)continue;
                EdgeReadestAudio.annotate(new File(job.mp3Folder(),row.getString("key")+".mp3"),row,row.optInt("gapMs",150));
            }
            EdgeFullBookStore.writeQueue(job,index);
            EdgeFullBookStore.status(job,EdgeFullBookStore.SAVING);
            int exported=EdgeChapterArchive.publishFragmentsOne(this,job.uri,job.title,job.mp3Folder(),
                index,book.chapters,wordOffsets,job.chapter);
            {if(ReaderDiagnosticLog.enabled()) Log.i("EdgeFullBook","Committed SAF chapters: "+exported);}
            if(exported>0&&job.chapter>=0)DownloadChangeBus.progress(this,"edge:"+job.uri,
                "edge:"+job.chapter,100,100,true);
            if(exported==0){
                String reason=EdgeChapterArchive.publicationError();
                throw new Exception("Не удалось сохранить главу Edge TTS: "+
                    (reason.isEmpty()?"нет готовых фрагментов выбранной главы":reason));
            }
            // Keep the pre-existing in-app chapter dashboard functional while
            // all of its source files live in disposable internal cache.
            EdgeChapterLayout.publish(job,index,book.chapters,wordOffsets);
            if(EdgeFullBookStore.running(job)){
                completed=readyInRange(job,index,book.chapters,wordOffsets,job.chapter);
                EdgeFullBookStore.progress(job,completed,eligible,null);
                // Ignored segments have no MP3 by design; count only actual
                // eligible queue entries when determining completion.
                int ready=0;
                for(int k=0;k<index.length();k++){
                    JSONObject row=index.getJSONObject(k);
                    if(only!=null&&EdgeChapterArchive.chapterFor(book.chapters,wordOffsets,row.optInt("start",0))!=job.chapter)continue;
                    if(readyClip(new File(job.mp3Folder(),row.getString("key")+".mp3")))ready++;
                }
                EdgeFullBookStore.status(job,ready==eligible?EdgeFullBookStore.DONE:EdgeFullBookStore.FAILED);
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(Exception e){
            if(EdgeFullBookStore.running(job)){
                EdgeFullBookStore.Job refreshed=EdgeFullBookStore.find(this,job.uri,job.title);
                EdgeFullBookStore.Task current=EdgeFullBookStore.task(refreshed,job.chapter);
                EdgeFullBookStore.progress(job,current==null?0:current.done,
                    current==null?0:current.total,"Ошибка: "+e.getMessage());
                EdgeFullBookStore.status(job,EdgeFullBookStore.FAILED);
            }
            {if(ReaderDiagnosticLog.enabled()) Log.w("EdgeFullBook","Cannot prepare book",e);}
        }finally{cancelBulkTurns();synthesizingUri="";synthesizingChapter=EdgeFullBookStore.PLAN;}
    }
    /** A published Edge fragment needs both audio and WordBoundary sidecar. */
    private static boolean readyClip(File file){
        File timings=new File(file.getAbsolutePath()+".words.json");
        return !EdgeTimingRepair.pending(file)&&EdgeFullBookStore.ready(file)&&timings.isFile()&&timings.length()>0;
    }
    private static int readyInRange(EdgeFullBookStore.Job job,JSONArray index,
                                   BookChapterIndex chapters,ArrayList<Integer> offsets,int chapter){
        int count=0;
        for(int k=0;k<index.length();k++){
            JSONObject row=index.optJSONObject(k);if(row==null)continue;
            if(chapter>=0&&EdgeChapterArchive.chapterFor(chapters,offsets,row.optInt("start",0))!=chapter)continue;
            String key=row.optString("key","");
            if(key.matches("[a-f0-9]{64}")&&readyClip(
                new File(job.mp3Folder(),key+".mp3")))count++;
        }
        return count;
    }
    private static final class Result implements AutoCloseable{
        volatile File file;volatile String error;EdgeBulkSpool spool;
        EdgeSpeechTextTransform.Result transformation;
        volatile java.util.List<EdgeWordTimings.Boundary> boundaries=java.util.Collections.emptyList();
        @Override public void close(){if(spool!=null)spool.close();}
    }
    private BulkTurn startBulkTurn(String key,String text,EdgeFullBookStore.Job job,
                                   EdgeSpeechTextTransform.Options speechOptions){
        synchronized(bulkLock){
            BulkTurn existing=bulkTurns.get(key);if(existing!=null)return existing;
            if(destroyed||bulkRateLimited||!EdgeFullBookStore.running(job)||bulkTurns.size()>=BULK_WINDOW)return null;
            BulkTurn turn=new BulkTurn();Result result=turn.result;
            result.transformation=speechOptions.apply(text);
            bulkTurns.put(key,turn);
            if(result.transformation.skipSynthesis()){
                result.error="Пустой фрагмент";turn.done.countDown();return turn;
            }
            try{result.spool=new EdgeBulkSpool(job.mp3Folder());}
            catch(java.io.IOException error){result.error=error.getMessage();turn.done.countDown();return turn;}
            turn.client=EdgeTtsClient.synthesize(result.transformation.spoken,job.voice,"+0%",
                EdgeSpeechQueue.BULK,new EdgeTtsClient.Callback(){
                    @Override public boolean wantsLiveMetadata(){return false;}
                    @Override public boolean retainsAudioInMemory(){return false;}
                    @Override public void progress(int chunks,long bytes){}
                    @Override public void audio(byte[] packet,int start,int length){
                        try{result.spool.append(packet,start,length);}
                        catch(java.io.IOException error){throw new java.io.UncheckedIOException(error);}
                    }
                    @Override public void finished(byte[] mp3,int chunks,String error){
                        try{if(error==null)result.file=result.spool.finish();else result.error=error;}
                        catch(java.io.IOException failure){result.error=failure.getMessage();}
                        finally{
                            if(result.error!=null)result.close();
                            if(error!=null&&error.contains("HTTP 429")){
                                boolean stop;
                                synchronized(bulkLock){stop=bulkTurns.get(key)==turn;if(stop)bulkRateLimited=true;}
                                if(stop)cancelBulkTurns();
                            }
                            turn.done.countDown();
                        }
                    }
                    @Override public void finished(byte[] mp3,int chunks,String error,
                            java.util.List<EdgeWordTimings.Boundary> boundaries){
                        result.boundaries=boundaries;finished(mp3,chunks,error);
                    }
                });
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("BULK","WINDOW pending="+bulkTurns.size());}
            return turn;
        }
    }
    private void fillBulkWindow(int first,JSONArray index,EdgeFullBookStore.Job job,
            BookChapterIndex chapters,ArrayList<Integer> offsets,EdgeSpeechTextTransform.Options speechOptions)throws Exception{
        if(!EdgeFullBookStore.running(job))return;
        for(int k=first;k<index.length()&&!destroyed;k++){
            synchronized(bulkLock){if(bulkTurns.size()>=BULK_WINDOW)break;}
            JSONObject row=index.getJSONObject(k);
            if(job.chapter>=0&&EdgeChapterArchive.chapterFor(chapters,offsets,row.optInt("start",0))!=job.chapter)continue;
            String key=row.getString("key");File target=new File(job.mp3Folder(),key+".mp3");
            if(readyClip(target)){discardBulkTurn(key);continue;}
            if(k!=first&&(EdgeTimingRepair.pending(target)||EdgeTimingRepair.publishing(target)))continue;
            startBulkTurn(key,row.getString("text"),job,speechOptions);
        }
    }
    private Result synthesize(String key,String text,EdgeFullBookStore.Job job,
                              EdgeSpeechTextTransform.Options speechOptions) throws InterruptedException {
        BulkTurn turn=startBulkTurn(key,text,job,speechOptions);
        if(turn==null){Result failed=new Result();failed.error=bulkRateLimited?"HTTP 429":"Подготовка остановлена";return failed;}
        boolean wasWaiting=false,finished=false;
        int activeSeconds=0;
        while(activeSeconds<600&&!destroyed){
            if(turn.done.await(1,TimeUnit.SECONDS)){finished=true;break;}
            if(bulkRateLimited){cancelBulkTurns();break;}
            if(!EdgeFullBookStore.running(job)||EdgeDictionaryStore.get(this).revisionNumber()!=speechOptions.revision){
                cancelBulkTurns();turn.result.error="Подготовка остановлена";break;
            }
            boolean waiting=!EdgeSpeechQueue.bulkMayRun()||EdgeSpeechQueue.remainingMs()>0;
            if(!waiting)activeSeconds++;
            if(waiting!=wasWaiting){
                if(!EdgeFullBookStore.statusWhileRunning(job,waiting?EdgeFullBookStore.WAITING:EdgeFullBookStore.RUNNING)){cancelBulkTurns();break;}
                wasWaiting=waiting;
            }
        }
        if(!finished&&turn.result.error==null){
            if(turn.client!=null)turn.client.cancel();turn.result.close();turn.result.error="Тайм-аут синтеза Edge TTS";
        }
        synchronized(bulkLock){bulkTurns.remove(key,turn);}
        if(wasWaiting)EdgeFullBookStore.statusWhileRunning(job,EdgeFullBookStore.RUNNING);
        if(bulkRateLimited){turn.result.close();turn.result.error="HTTP 429";}
        return turn.result;
    }
    @Override public void onTimeout(int startId,int fgsType){
        for(EdgeFullBookStore.Job job:EdgeFullBookStore.list(this))
            if(EdgeFullBookStore.RUNNING.equals(job.status)||EdgeFullBookStore.QUEUED.equals(job.status))
                EdgeFullBookStore.pauseAll(job);
        cancelBulkTurns();
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    @Override public void onDestroy(){destroyed=true;
        for(EdgeFullBookStore.Job job:EdgeFullBookStore.list(this))
            if(EdgeFullBookStore.RUNNING.equals(job.status)||EdgeFullBookStore.WAITING.equals(job.status)||
                EdgeFullBookStore.SAVING.equals(job.status))EdgeFullBookStore.pauseRunning(job);
        serviceAlive=false;if(current==this)current=null;
        cancelBulkTurns();worker.shutdownNow();commandLane.shutdownNow();super.onDestroy();}
}
