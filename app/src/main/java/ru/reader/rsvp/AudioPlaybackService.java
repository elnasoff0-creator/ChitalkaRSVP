package ru.reader.rsvp;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.view.KeyEvent;
import android.net.Uri;
import android.os.*;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.content.pm.ServiceInfo;
import java.util.*;
import java.io.File;

/** Background playback for local audio and system TTS. Never stores private files in a public directory. */
public class AudioPlaybackService extends Service implements TextToSpeech.OnInitListener {
    public static final String CHANNEL="reader_audio", ACTION_STATE="ru.reader.rsvp.AUDIO_STATE";
    public static final String LOAD="load", PLAY="play", PAUSE="pause", SEEK="seek", NEXT="next", PREV="prev", STOP="stop", SPEED="speed", SLEEP="sleep", RENAME="rename", SEEK_RELATIVE="seek_relative", TTS="tts", VOICE="voice", CHAPTER="chapter", ENGINE="engine";
    public static AudioPlaybackService instance;
    private MediaPlayer player;
    private TextToSpeech tts;
    private boolean fallbackSession, fallbackDefaultAttempted;
    private String fallbackEngineInUse="";
    private boolean edgeRecoveryConfirmed;
    private boolean edgeRecoveryInFlight;
    private int edgeRecoveryGeneration;
    private long lastEdgeRecoveryAttempt;
    private long fallbackInitStartedAt;
    private boolean fallbackFirstAudioLogged;
    private void fallbackAudioStarted(){
        if(!fallbackSession||fallbackFirstAudioLogged)return;
        fallbackFirstAudioLogged=true;
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_SWITCH","TTS_FALLBACK_AUDIO_STARTED");}
    }
    private EdgeTtsClient edgeRecoveryClient;
    private Runnable edgeRecoveryTimeout;
    private static final long EDGE_RECOVERY_INTERVAL_MS=60000L;
    private static final long EDGE_RECOVERY_TIMEOUT_MS=12000L;

    /** Only the active fallback stream probes Edge; one low-priority trial at a time. */
    private void maybeProbeEdgeRecovery(){
        if(!fallbackSession||!ttsMode||paused||edgeRecoveryConfirmed||edgeRecoveryInFlight||
                !getSharedPreferences("reader",0).getBoolean("edge_backup_tts_enabled",false))return;
        long now=android.os.SystemClock.elapsedRealtime();
        if(now-lastEdgeRecoveryAttempt<EDGE_RECOVERY_INTERVAL_MS)return;
        if(EdgeSpeechQueue.remainingMs()>0)return;
        lastEdgeRecoveryAttempt=now;
        edgeRecoveryInFlight=true;
        final int generation=++edgeRecoveryGeneration;
        edgeRecoveryTimeout=()->{
            if(generation!=edgeRecoveryGeneration)return;
            if(edgeRecoveryClient!=null)edgeRecoveryClient.cancel();
            edgeRecoveryClient=null;edgeRecoveryInFlight=false;
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE","fallback_probe_timeout");}
        };
        handler.postDelayed(edgeRecoveryTimeout,EDGE_RECOVERY_TIMEOUT_MS);
        android.content.SharedPreferences pref=getSharedPreferences("reader",0);
        edgeRecoveryClient=EdgeTtsClient.synthesize("Проверка связи.",
            pref.getString("edge_voice","ru-RU-SvetlanaNeural"),
            pref.getString("edge_rate","+0%"),EdgeSpeechQueue.BULK,
            new EdgeTtsClient.Callback(){
                @Override public void progress(int chunks,long bytes){}
                @Override public void finished(byte[] mp3,int chunks,String error){
                    handler.post(()->{
                        if(generation!=edgeRecoveryGeneration)return;
                        if(edgeRecoveryTimeout!=null)handler.removeCallbacks(edgeRecoveryTimeout);
                        edgeRecoveryTimeout=null;edgeRecoveryClient=null;edgeRecoveryInFlight=false;
                        if(fallbackSession&&active&&ttsMode&&!paused&&error==null&&
                                mp3!=null&&mp3.length>1500){
                            edgeRecoveryConfirmed=true;
                            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE","fallback_probe_success");}
                        }
                    });
                }
            });
    }
    private void cancelEdgeRecovery(){
        ++edgeRecoveryGeneration;
        if(edgeRecoveryTimeout!=null){handler.removeCallbacks(edgeRecoveryTimeout);edgeRecoveryTimeout=null;}
        if(edgeRecoveryClient!=null){edgeRecoveryClient.cancel();edgeRecoveryClient=null;}
        edgeRecoveryInFlight=false;edgeRecoveryConfirmed=false;
    }
    /** Called strictly between two complete chunks, never during a spoken sentence. */
    private boolean returnToEdgeAtBoundary(){
        if(!fallbackSession||!edgeRecoveryConfirmed||paused||!ttsMode||
                currentBook==null||currentBook.isEmpty()||ttsPosition>=chunks.size())return false;
        String uri=currentBook;
        int next=chunkWordPositions.get(Math.min(ttsPosition,chunkWordPositions.size()-1));
        cancelEdgeRecovery();
        fallbackSession=false;
        stopServicePlayback();
        try{
            startService(new Intent(this,EdgeStreamingService.class)
                .setAction(EdgeStreamingService.ACTION_RESUME_FROM_BACKUP)
                .putExtra(EdgeStreamingService.EXTRA_URI,uri)
                .putExtra(EdgeStreamingService.EXTRA_ANCHOR,next));
            return true;
        }catch(Exception e){
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE","fallback_restore_failed");}
            // Preserve a consistent stopped state; the next user Play can retry.
            return true;
        }
    }
    private MediaPlayer ttsAudio;
    private int localGeneration=0,localPlayingIndex=-1;
    private int ttsBookLoadGeneration;
    private final java.util.concurrent.ConcurrentHashMap<Integer,java.util.List<int[]>> localWordFrames=new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<Integer,Integer> localSampleRates=new java.util.concurrent.ConcurrentHashMap<>();
    private long pendingLocalSeek=0;
    private int requestedLocalChar=-1;
    private final HashSet<Integer> localPending=new HashSet<>();
    private static final class LocalSynthesis {
        final EdgeSpeechTextTransform.Result speech; final File file;
        LocalSynthesis(EdgeSpeechTextTransform.Result speech,File file){this.speech=speech;this.file=file;}
    }
    private final java.util.concurrent.ConcurrentHashMap<String,LocalSynthesis> localSnapshots=new java.util.concurrent.ConcurrentHashMap<>();
    private File localAudibleFile;
    private void releaseLocalAudio(){
        if(ttsAudio!=null){try{ttsAudio.stop();ttsAudio.reset();ttsAudio.release();}catch(Exception ignored){}ttsAudio=null;}
        localPlayingIndex=-1;localAudibleFile=null;
    }
    private void resetLocalSession(){localGeneration++;localPending.clear();localSnapshots.clear();localWordFrames.clear();localSampleRates.clear();releaseLocalAudio();}
    private EdgeSpeechTextTransform.Result localSpeech(int index){
        return EdgeDictionaryStore.get(this).options().apply(chunks.get(index));
    }
    private java.io.File localFile(int index){return localFile(localSpeech(index));}
    private java.io.File localFile(EdgeSpeechTextTransform.Result speech){
        String engine=fallbackSession ? fallbackEngineInUse
            : getSharedPreferences("reader",0).getString("tts_engine","");
        String voice=fallbackSession ? "" : getSharedPreferences("reader",0).getString("tts_voice","");
        return LocalTtsCache.file(this,currentBook,engine,voice,speech.original.equals(speech.spoken)?speech.spoken:
            speech.spoken+"\u0000"+speech.original+"\u0000"+speech.mapHash());
    }
    private void synthesizeLocal(int index){
        if(tts==null||!ttsReady||index<0||index>=chunks.size()||localPending.contains(index))return;
        EdgeSpeechTextTransform.Result speech=localSpeech(index);
        String spoken=speech.spoken;
        if(spoken.trim().isEmpty())return;
        java.io.File f=localFile(speech);
        if(f.isFile()&&f.length()>256)return;
        localPending.add(index);
        java.io.File pending=new java.io.File(f.getAbsolutePath()+".part");
        if(pending.exists())pending.delete();
        int generation=localGeneration;
        // Keep synthesis neutral. WPM is applied by MediaPlayer when reading a file.
        tts.setSpeechRate(1f);tts.setPitch(pitch);
        String utterance="local_"+generation+"_"+index;
        localSnapshots.put(utterance,new LocalSynthesis(speech,f));
        int status=tts.synthesizeToFile(spoken,new Bundle(),pending,utterance);
        if(status!=TextToSpeech.SUCCESS){localSnapshots.remove(utterance);localPending.remove(index);if(index==ttsPosition)fallbackLocalSpeech(index);}
    }
    private void prepareLocalAhead(){
        int ahead=1; // single internal next-sentence preparation
        for(int i=ttsPosition+1;i<Math.min(chunks.size(),ttsPosition+ahead+1);i++)synthesizeLocal(i);
    }
    private void playLocalFile(int index){
        if(!ttsMode||paused||index!=ttsPosition)return;
        java.io.File f=localFile(index);
        if(localPending.contains(index))return; // Do not read a partially synthesized file.
        if(!f.isFile()||f.length()<256){synthesizeLocal(index);return;}
        releaseLocalAudio();localPlayingIndex=index;localAudibleFile=f;final int generation=localGeneration;
        try{
            MediaPlayer sound=new MediaPlayer();ttsAudio=sound;
            sound.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            sound.setDataSource(f.getAbsolutePath());
            sound.setOnPreparedListener(mp->{if(mp!=ttsAudio||localGeneration!=generation||paused)return;
                final Runnable begin=()->{
                    if(mp!=ttsAudio||localGeneration!=generation||paused)return;
                    try{
                        mp.start();
                        fallbackAudioStarted();
                        mp.setPlaybackParams(mp.getPlaybackParams().setSpeed(Math.min(5f,TtsWpm.rate(this))));
                    }catch(Exception e){fallbackLocalSpeech(index);}
                    notifyState();
                };
                long seek=pendingLocalSeek;pendingLocalSeek=0;
                int absolute=requestedLocalChar;
                if(absolute>=0){
                    int relative=Math.max(0,absolute-ttsChunkCharPositions.get(index));
                    if(relative>0){
                        java.util.List<LocalTtsWordTimings.Mark> marks=localTimingMarks(index);
                        boolean hasMark=false;
                        for(LocalTtsWordTimings.Mark mark:marks){
                            if(relative>=mark.start&&relative<mark.end){
                                seek=mark.atMs;hasMark=true;break;
                            }
                        }
                        if(!hasMark){
                            // No verified word timestamps: synthesize only the selected
                            // sentence remainder rather than replaying the entire chunk.
                            fallbackLocalSpeech(index);return;
                        }
                    }
                }
                if(seek>0){
                    mp.setOnSeekCompleteListener(prepared->{if(prepared==ttsAudio){requestedLocalChar=-1;begin.run();}});
                    try{mp.seekTo((int)Math.min(Math.max(0,mp.getDuration()-1),seek));}
                    catch(Exception ignored){requestedLocalChar=-1;begin.run();}
                }else {requestedLocalChar=-1;begin.run();}
            });
            sound.setOnCompletionListener(mp->{if(localGeneration!=generation||!ttsMode||paused)return;
                releaseLocalAudio();ttsPosition++;saveProgress();if(ttsPosition<chunks.size())speakChunk();else{paused=true;audioFocus.release();notifyState();}});
            sound.setOnErrorListener((mp,what,extra)->{fallbackLocalSpeech(index);return true;});
            sound.prepareAsync();prepareLocalAhead();
        }catch(Exception e){fallbackLocalSpeech(index);}
    }
    private void fallbackLocalSpeech(int index){
        releaseLocalAudio();if(tts!=null&&!paused&&ttsMode){
            tts.setSpeechRate(TtsWpm.rate(this));
            String remaining=chunks.get(index);
            if(requestedLocalChar>=0){
                int skip=Math.max(0,requestedLocalChar-ttsChunkCharPositions.get(index));
                if(skip<remaining.length())remaining=remaining.substring(skip);
            }
            remaining=EdgeDictionaryStore.get(this).options().apply(remaining).spoken;
            if(remaining.trim().isEmpty()){
                requestedLocalChar=-1;ttsPosition++;
                if(ttsPosition<chunks.size())speakChunk();else{paused=true;notifyState();}
                return;
            }
            tts.speak(remaining,TextToSpeech.QUEUE_FLUSH,new Bundle(),"fallback_"+localGeneration+"_"+index);
        }
    }

    private PlaybackAudioFocus audioFocus;
    private Intent preparedSwitch; // OPEN while another source is playing: defer changing its session.
    private SentenceIndex sentenceIndex=SentenceIndex.fromText("");
    private final TtsSentenceHistory sentenceHistory=new TtsSentenceHistory();
    private boolean pausedForTelephone=false;
    private MediaSession mediaSession;
    private android.graphics.Bitmap playbackCover;
    private String coverIdentity="",mediaAuthor="";
    private void requestCover(String identity,boolean isText,String firstAudio){
        if(identity==null||identity.isEmpty())return;
        String key=(isText?"text:":"audio:")+identity;
        if(key.equals(coverIdentity))return;
        coverIdentity=key;playbackCover=null;
        PlaybackArtwork.load(this,identity,isText,firstAudio,bitmap->{
            if(!key.equals(coverIdentity))return;
            playbackCover=bitmap;updateMediaSession();
            if(active)postNotification();
        });
    }
    private boolean interruptedByExternalAudio;
    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction()) && active && !paused)
                pausePlayback();
        }
    };
    private boolean ttsReady=false, ttsStartRequested=false, active=false, paused=true, ttsMode=false;
    private float speed=1.0f, pitch=1.0f;
    private int segment=0, ttsPosition=0, duration=0;
    private final ArrayList<Long> chapterDurations=new ArrayList<>();
    private volatile long durationGeneration=0;
    private final java.util.concurrent.ExecutorService durationWorker=java.util.concurrent.Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"audiobook-duration-scan");t.setPriority(Thread.MIN_PRIORITY);return t;});
    private java.util.concurrent.Future<?> durationTask;
    private void cancelDurationScan(){durationGeneration++;if(durationTask!=null)durationTask.cancel(true);durationTask=null;}
    private long[] durationPrefix=new long[]{0};
    private long cachedTotalDuration=0;
    private boolean allDurationsReady=false;
    private void rebuildDurationPrefix(){
        durationPrefix=new long[chapterDurations.size()+1];allDurationsReady=!chapterDurations.isEmpty();
        for(int n=0;n<chapterDurations.size();n++){
            Long ms=chapterDurations.get(n);
            if(ms==null||ms<=0)allDurationsReady=false;
            durationPrefix[n+1]=durationPrefix[n]+Math.max(0,ms==null?0:ms);
        }
        cachedTotalDuration=allDurationsReady?durationPrefix[chapterDurations.size()]:0;
    }
    private final ArrayList<Integer> chunkWordPositions=new ArrayList<>();
    private final ArrayList<Integer> ttsChunkCharPositions=new ArrayList<>();
    private int ttsWordCount=0;
    private BookChapterIndex sharedTtsChapters=BookChapterIndex.empty();
    private PlaybackSleepCountdown ttsSleepClock,audiobookSleepClock;
    private boolean sleepAtChapterEnd=false;
    private int sleepChaptersRemaining=1;
    private int ttsSleepEndWord=-1;
    private double pendingChapterFraction=0;
    // Keep the intended offset while MediaPlayer is preparing/seeking, so a background
    // shutdown can never overwrite saved progress with its temporary 00:00 position.
    private int preparedPosition=0;
    private boolean playerReady=false, seekPending=false, rewindOnNextPlay=false, ttsRewindOnNextPlay=false;
    private boolean playAfterSeek=false, playWhenPrepared=false;
    private boolean userPausedWhilePreparing=false;
    private long pendingRelativeWhilePreparing=0;
    private long lastSavedPosition=0;

    private ArrayList<String> playlist=new ArrayList<>(), chunks=new ArrayList<>(), chapterNames=new ArrayList<>();
    private String title="Аудиокнига", currentBook="", bookId="";
    private Handler handler=new Handler(Looper.getMainLooper());
    /** External download cleanup must not unlink a file held by the active player. */
    boolean isAudioPlaying(){return audiblePlayback();}
    private boolean audiblePlayback(){
        if(!active||paused)return false;
        if(ttsMode)return (ttsAudio!=null&&ttsAudio.isPlaying())
            ||(ttsAudio==null&&tts!=null&&tts.isSpeaking());
        try{return player!=null&&player.isPlaying();}catch(Exception ignored){return false;}
    }
    private final Runnable tick=new Runnable(){@Override public void run(){
        if(active){
            boolean audible=audiblePlayback();
            if(!ttsMode&&audible){saveProgress();ChteicoStore.tickAudio(AudioPlaybackService.this,bookId,1);}
            if(ttsMode&&audible){
                UnifiedReadingProgress.save(AudioPlaybackService.this,currentBook,
                    currentSpokenTtsWord(),ttsWordCount,currentSpokenChapter(),true);
                ChteicoStore.tickAudio(AudioPlaybackService.this,currentBook,1);
                android.content.SharedPreferences t=getSharedPreferences("reader",0);
                t.edit().putLong("tts_listened_seconds:"+currentBook,
                    t.getLong("tts_listened_seconds:"+currentBook,0)+1).apply();
            }
            PlaybackSleepCountdown countdown=ttsMode?ttsSleepClock:audiobookSleepClock;
            if(countdown!=null&&countdown.tick(audible)){if(ttsMode)ReaderSleepNotice.publish(AudioPlaybackService.this,currentBook);pausePlayback();countdown.setMinutes(0);}
            // Broadcast current state only on actual playback events; the view may
            // query the countdown while active instead of rebuilding notifications.
        }
        handler.postDelayed(this,1000);
    }};
    @Override public void onCreate(){super.onCreate();instance=this;android.app.NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Аудиокниги",NotificationManager.IMPORTANCE_LOW));audioFocus=new PlaybackAudioFocus(this, telephone -> {
            if(active&&!paused){
                if(telephone)pauseForTelephone();
                else{interruptedByExternalAudio=true;pausePlayback();}
            }
        },()->{
            if(pausedForTelephone){pausedForTelephone=false;interruptedByExternalAudio=false;resume();}
        },true);
        setupMediaSession();
        IntentFilter noisyFilter=new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(noisyReceiver,noisyFilter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(noisyReceiver,noisyFilter);
        ttsSleepClock=new PlaybackSleepCountdown(this,PlaybackSleepCountdown.TTS_KEY);
        audiobookSleepClock=new PlaybackSleepCountdown(this,PlaybackSleepCountdown.AUDIOBOOK_KEY);
        sleepAtChapterEnd=getSharedPreferences("reader",0).getBoolean("audio_sleep_at_chapter_end",false);
        sleepChaptersRemaining=getSharedPreferences("reader",0).getInt("audio_sleep_chapter_count",1);

        String preferred=getSharedPreferences("reader",0).getString("tts_engine","");
        tts=preferred.isEmpty()?new TextToSpeech(this,this):new TextToSpeech(this,this,preferred);
        handler.post(tick);}
    @Override public int onStartCommand(Intent intent,int flags,int startId){if(intent==null)return START_STICKY;String action=intent.getAction();if(action==null)return START_STICKY;switch(action){
        case LOAD: {
          String requestedId=intent.getStringExtra("bookId");
          if(requestedId==null)requestedId="";
          if(active&&!intent.getBooleanExtra("autoplay",false)){
              if(!ttsMode&&requestedId.equals(bookId))break; // Existing player is already audible.
              preparedSwitch=new Intent(intent);break;
          }
          mutationStopped=false;preparedSwitch=null;interruptedByExternalAudio=false;if(active)saveProgress(); if(tts!=null&&ttsMode)tts.stop();resetLocalSession(); String[] uris=intent.getStringArrayExtra("uris");playlist.clear();if(uris!=null)for(String u:uris)if(u!=null)playlist.add(u);title=intent.getStringExtra("title");if(title==null)title="Аудиокнига";
          bookId=intent.getStringExtra("bookId");if(bookId==null)bookId=playlistKey();
          mediaAuthor="";requestCover(bookId,false,playlist.isEmpty()?"":playlist.get(0));ChteicoStore.openAudio(this,bookId);getSharedPreferences("reader",0).edit().putString("audio_last_book",bookId).apply();
          chapterNames.clear();String[] names=intent.getStringArrayExtra("chapters");if(names!=null)chapterNames.addAll(Arrays.asList(names));
          ttsMode=false;active=true;loadChapterDurations();speed=getSharedPreferences("reader",0).getFloat("audio_speed",1f);
          segment=Math.max(0,Math.min(Math.max(0,playlist.size()-1),getSharedPreferences("reader",0).getInt("audio_segment:"+bookId,0)));
          int resume=getSharedPreferences("reader",0).getInt("audio_pos:"+bookId,0);
          rewindOnNextPlay=false;playWhenPrepared=false;playAfterSeek=false;
          userPausedWhilePreparing=false;pendingRelativeWhilePreparing=0;
          prepareAudio(resume,intent.getBooleanExtra("autoplay",false));break;}
        case TTS: {
          String requestedBook=intent.getStringExtra("bookUri");
          if(intent.getBooleanExtra("reset_web_opening",false)&&active&&ttsMode&&requestedBook!=null&&requestedBook.equals(currentBook)){
              if(!paused)pausePlayback();ttsPosition=0;requestedLocalChar=-1;ttsRewindOnNextPlay=false;pendingLocalSeek=0;
              resetLocalSession();saveProgress();notifyState();break;
          }
          if(active&&!intent.getBooleanExtra("auto_on_selection",false)){
              if(ttsMode&&requestedBook!=null&&requestedBook.equals(currentBook))break;
              preparedSwitch=new Intent(intent);break;
          }
          preparedSwitch=null;
          String overrideEngine=intent.getStringExtra("fallback_engine_override");
          cancelEdgeRecovery();
          if(overrideEngine!=null&&!getSharedPreferences("reader",0)
                  .getBoolean("edge_backup_tts_enabled",false)){
              {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE","FALLBACK_DISABLED engine=android");}
              break;
          }
          fallbackSession=overrideEngine!=null;
          fallbackFirstAudioLogged=false;
          fallbackEngineInUse=overrideEngine==null?"":overrideEngine;
          fallbackDefaultAttempted=overrideEngine==null||overrideEngine.isEmpty();
          lastEdgeRecoveryAttempt=android.os.SystemClock.elapsedRealtime()-EDGE_RECOVERY_INTERVAL_MS;
          if(overrideEngine!=null){
              fallbackInitStartedAt=android.os.SystemClock.elapsedRealtime();
              {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_SWITCH","FALLBACK_INIT_STARTED");}
              if(tts!=null){try{tts.stop();tts.shutdown();}catch(Exception ignored){}}
              ttsReady=false;
              tts=overrideEngine.isEmpty()?new TextToSpeech(this,this):
                  new TextToSpeech(this,this,overrideEngine);
          }
          if(ttsSleepClock!=null)ttsSleepClock.reload();
          ttsSleepEndWord=getSharedPreferences("reader",0).getInt(PlaybackSleepCountdown.TTS_CHAPTER_KEY,-1);
          mutationStopped=false;interruptedByExternalAudio=false;if(active)saveProgress(); if(tts!=null)tts.stop();resetLocalSession(); title="Загрузка книги…";currentBook=intent.getStringExtra("bookUri");ChteicoStore.openAudio(this,currentBook);final String source=currentBook;
          cancelDurationScan();ttsMode=true;active=true;paused=true;ttsStartRequested=false;ttsRewindOnNextPlay=false;releasePlayer();
          getSharedPreferences("reader",0).edit().putString("last_media_kind","text").apply();
          final int bookLoadGeneration=++ttsBookLoadGeneration;
          new Thread(()->{try{UnifiedBookSession session=UnifiedBookSession.open(this,Uri.parse(source));
          BookLoader.Book book=session.book;handler.post(()->{
              if(!active||!ttsMode||bookLoadGeneration!=ttsBookLoadGeneration||
                      !source.equals(currentBook))return;
              mediaAuthor=book.author==null?"":book.author;
              requestCover(source,true,"");
              title=book.title==null||book.title.trim().isEmpty()?"Книга":book.title.trim();
              makeChunks(session);int requestedWord=intent.getIntExtra("word_index",-1); int fallback=getSharedPreferences("reader",0).getInt("tts_pos:"+source,0); ttsPosition=requestedWord>=0?chunkForWord(session.translateOpeningWord(requestedWord)):Math.max(0,Math.min(chunks.size()-1,fallback));session.finishOpeningMigration();ttsStartRequested=ttsStartRequested||intent.getBooleanExtra("auto_on_selection",false);
              paused=true;
              if(ttsStartRequested)startTts();
              notifyState();});}catch(Exception ignored){handler.post(()->{
                  if(active&&bookLoadGeneration==ttsBookLoadGeneration){paused=true;notifyState();}
              });}}).start();break;}
        case PLAY: {
          if(preparedSwitch!=null){
              String requested=intent.getStringExtra("bookId");
              String requestedUri=intent.getStringExtra("bookUri");
              String targetId=preparedSwitch.getStringExtra("bookId");
              String targetUri=preparedSwitch.getStringExtra("bookUri");
              if((requested!=null&&requested.equals(targetId))||
                 (requestedUri!=null&&requestedUri.equals(targetUri))){
                  Intent next=preparedSwitch;preparedSwitch=null;
                  if(TTS.equals(next.getAction()))next.putExtra("auto_on_selection",true);
                  else next.putExtra("autoplay",true);
                  onStartCommand(next,flags,startId);break;
              }
          }
          if(ttsMode&&chunks.isEmpty()){ttsStartRequested=true;break;}
          resume();break;
        }
        case PAUSE: pausePlayback();break;
        case STOP:
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_SWITCH","TTS_BACKUP_STOPPED backup="+fallbackSession+
                " was_active="+active);}
            stopServicePlayback();break;
        case NEXT: jump(1);break;case PREV:jump(-1);break;
        case SEEK:seekTo(intent.getIntExtra("position",0));break;
        case "tts_select_word": {
            if(ttsMode){
                int target=Math.max(0,intent.getIntExtra("word_index",0));
                // No seek to an arbitrary word: navigate to the start of its sentence.
                boolean auto=getSharedPreferences("reader",0).getBoolean("tts_tap_autoplay",false);
                if(!paused)pausePlayback();
                int selected=sentenceIndex.beginning(target);
                ttsPosition=chunkForWord(selected);
                SentenceChunks.Chunk sentence=sentenceIndex.atWordRange(selected);
                requestedLocalChar=sentence==null?-1:sentence.fromChar;
                sentenceHistory.manuallySelect(selected);
                ttsRewindOnNextPlay=false;pendingLocalSeek=0;
                resetLocalSession();
                saveProgress();notifyState();
                if(auto)resume();
            }
            break;
        }
        case SEEK_RELATIVE:seekRelative(intent.getIntExtra("delta_ms",0),!paused);break;
        case SPEED: speed=Math.max(.5f,Math.min(3f,intent.getFloatExtra("speed",1)));if(!paused)applySpeed();saveProgress();notifyState();break;
        case "tts_wpm": {
            if(ttsAudio!=null&&!paused){try{ttsAudio.setPlaybackParams(ttsAudio.getPlaybackParams().setSpeed(Math.min(5f,TtsWpm.rate(this))));}catch(Exception ignored){}}
            else if(tts!=null&&ttsMode)tts.setSpeechRate(TtsWpm.rate(this));notifyState();break;
        }
        case RENAME: {String id=intent.getStringExtra("bookId"),newTitle=intent.getStringExtra("title");
            if(!ttsMode && id!=null && id.equals(bookId) && newTitle!=null && !newTitle.trim().isEmpty())title=newTitle.trim();break;}
        case SLEEP: {int minutes=intent.getIntExtra("minutes",0);
            if(ttsMode){
                if(ttsSleepClock!=null)ttsSleepClock.setMinutes(minutes);
                ttsSleepEndWord=minutes<0?intent.getIntExtra("end_word",-1):-1;
                getSharedPreferences("reader",0).edit().putInt(PlaybackSleepCountdown.TTS_CHAPTER_KEY,ttsSleepEndWord).apply();
            }else{
                if(audiobookSleepClock!=null)audiobookSleepClock.setMinutes(minutes);
                sleepAtChapterEnd=minutes<0;
                sleepChaptersRemaining=minutes<0?Math.abs(minutes):1;
                getSharedPreferences("reader",0).edit()
                    .putBoolean("audio_sleep_at_chapter_end",sleepAtChapterEnd)
                    .putInt("audio_sleep_chapter_count",sleepChaptersRemaining).apply();
            }
            notifyState();break;}
        case ENGINE: {boolean wasPlaying=active&&ttsMode&&!paused;
            if(tts!=null){tts.stop();tts.shutdown();}
            resetLocalSession();if(ttsMode)paused=true;
            ttsReady=false;ttsStartRequested=wasPlaying;
            String selected=getSharedPreferences("reader",0).getString("tts_engine","");
            tts=selected.isEmpty()?new TextToSpeech(this,this):new TextToSpeech(this,this,selected);break;}
        case VOICE: {float p=intent.getFloatExtra("pitch",1f);pitch=Math.max(.6f,Math.min(1.5f,p));if(tts!=null)tts.setPitch(pitch);break;}
        case CHAPTER: {int target=intent.getIntExtra("chapter",0);if(!ttsMode&&target>=0&&target<playlist.size()){boolean shouldPlay=!paused;segment=target;pendingChapterFraction=Math.max(0,Math.min(1,intent.getDoubleExtra("fraction",0)));prepareAudio(0,shouldPlay);}break;}
    }notifyState();return START_STICKY;}
    // Probe audio durations off the main thread so a large library never freezes the UI.
    private void loadChapterDurations(){
        cancelDurationScan();
        final ArrayList<String> copy=new ArrayList<>(playlist);
        final String currentId=bookId;
        final long generation=durationGeneration;
        chapterDurations.clear();
        for(int k=0;k<copy.size();k++)chapterDurations.add(0L);
        rebuildDurationPrefix();
        durationTask=durationWorker.submit(()->{
            ArrayList<Long> result=new ArrayList<>();
            final long started=ReaderDiagnosticLog.diagnosticTime();int hits=0;
            try(MediaFactsCache cache=new MediaFactsCache(getApplicationContext())){
                for(String path:copy){
                    if(Thread.currentThread().isInterrupted()||generation!=durationGeneration)return;
                    Uri source=Uri.parse(path);String revision=MediaFactsCache.revision(getApplicationContext(),source);
                    long[] cached=cache.get("duration",path,revision);long ms=0;
                    if(cached!=null&&cached[0]>0){ms=cached[0];if(ReaderDiagnosticLog.enabled())hits++;}
                    else{
                        android.media.MediaMetadataRetriever mmr=new android.media.MediaMetadataRetriever();
                        try{mmr.setDataSource(getApplicationContext(),source);String value=mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION);if(value!=null)ms=Math.max(0,Long.parseLong(value));}
                        catch(Exception ignored){}finally{try{mmr.release();}catch(Exception ignored){}}
                        if(ms>0)cache.put("duration",path,revision,ms,0);
                    }
                    result.add(ms);
                }
            }
            if(ReaderDiagnosticLog.enabled()){if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("AUDIO_UI","DURATION_SCAN ms="+(android.os.SystemClock.elapsedRealtime()-started)+" cache_hits="+hits+" tracks="+result.size());}
            handler.post(()->{
                if(generation!=durationGeneration||!currentId.equals(bookId)||ttsMode)return;
                // The live player may already know a valid duration; never overwrite it with a failed probe.
                for(int i=0;i<result.size()&&i<chapterDurations.size();i++)if(result.get(i)<=0&&chapterDurations.get(i)>0)result.set(i,chapterDurations.get(i));
                chapterDurations.clear();chapterDurations.addAll(result);
                rebuildDurationPrefix();notifyState();
            });
        });
    }
    public long getTotalDuration(){return cachedTotalDuration;}
    public long getChapterSleepRemainingMillis(int chapterCount){
        if(ttsMode||playlist.isEmpty())return -1;
        long sum=Math.max(0,getDuration()-getPosition());
        for(int n=segment+1;n<Math.min(playlist.size(),segment+Math.max(1,chapterCount));n++){
            long length=n<chapterDurations.size()?chapterDurations.get(n):0;
            if(length<=0)return -1;sum+=length;
        }
        return sum;
    }
    public long getTotalPosition(){
        int at=Math.max(0,Math.min(segment,durationPrefix.length-1));
        return Math.max(0,getPosition())+durationPrefix[at];
    }
    public void seekTotal(long target){
        if(ttsMode)return;
        long total=getTotalDuration();if(total<=0)return;
        long remaining=Math.max(0,Math.min(total-1,target));
        for(int k=0;k<chapterDurations.size();k++){
            long len=chapterDurations.get(k);
            if(remaining<len||k==chapterDurations.size()-1){
                if(k==segment)seekTo((int)Math.min(Integer.MAX_VALUE,remaining));
                else{boolean autoplay=!paused;segment=k;prepareAudio((int)Math.min(Integer.MAX_VALUE,remaining),autoplay);}
                return;
            }remaining-=len;
        }
    }
    private String playlistKey(){return playlist.isEmpty()?"":playlist.get(0);}
    private void prepareAudio(int offset,boolean autoplay){prepareAudioTarget(offset,false,autoplay);}
    /** Prepare one chapter and resolve a signed offset into adjacent chapters if needed. */
    private void prepareAudioTarget(long requestedOffset,boolean fromChapterEnd,boolean autoplay){
        releasePlayer();playerReady=false;seekPending=false;paused=true;duration=0;
        preparedPosition=(int)Math.max(0,Math.min(Integer.MAX_VALUE,fromChapterEnd?0:requestedOffset));
        notifyState();if(playlist.isEmpty())return;
        final int preparedChapter=segment;
        try{
            Uri uri=Uri.parse(playlist.get(segment));player=new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            player.setDataSource(this,uri);
            player.setOnPreparedListener(mp->{
                if(mp!=player||preparedChapter!=segment)return;
                duration=mp.getDuration();
                if(segment>=0&&segment<chapterDurations.size()&&duration>0){
                    chapterDurations.set(segment,(long)duration);rebuildDurationPrefix();
                }
                long desired=fromChapterEnd?duration+requestedOffset:requestedOffset;
                if(pendingRelativeWhilePreparing!=0){desired+=pendingRelativeWhilePreparing;pendingRelativeWhilePreparing=0;}
                if(pendingChapterFraction>0){desired=(long)(pendingChapterFraction*duration);pendingChapterFraction=0;}
                int direction=AudioSeekBounds.step(segment,playlist.size(),duration,desired);
                if(direction<0){segment--;prepareAudioTarget(desired,true,autoplay);return;}
                if(direction>0){segment++;prepareAudioTarget(AudioSeekBounds.remaining(desired,duration,direction),false,autoplay);return;}
                int target=AudioSeekBounds.clamped(desired,duration);
                preparedPosition=target;playerReady=true;
                AudioEqualizer.attach(this,mp.getAudioSessionId());
                // Don't let a pending seek be recorded as position zero.
                seekPending=target>0;
                saveProgress();
                Runnable startAfterSeek=()->{
                    if(mp!=player||preparedChapter!=segment)return;
                    seekPending=false;
                    preparedPosition=target;
                    if((autoplay||playWhenPrepared||playAfterSeek)&&!userPausedWhilePreparing
                            &&!interruptedByExternalAudio&&audioFocus.acquire()){
                        AudioModeCoordinator.stopEdge(this);
                        try{mp.start();paused=false;applySpeed();}catch(Exception ignored){paused=true;}
                    }else paused=true;
                    playWhenPrepared=false;playAfterSeek=false;userPausedWhilePreparing=false;
                    saveProgress();notifyState();
                };
                if(target>0){
                    seekPending=true;
                    mp.setOnSeekCompleteListener(done->startAfterSeek.run());
                    mp.seekTo(target);
                }else startAfterSeek.run();
            });
            player.setOnCompletionListener(mp->{if(mp!=player)return;
                ChteicoStore.awardAudioChapter(this,bookId,segment);
                if(segment==playlist.size()-1)getSharedPreferences("reader",0).edit().putBoolean("audio_finished_v230:"+bookId,true).apply();
                if(sleepAtChapterEnd&&--sleepChaptersRemaining<=0){sleepAtChapterEnd=false;
                    getSharedPreferences("reader",0).edit().putBoolean("audio_sleep_at_chapter_end",false)
                        .putInt("audio_sleep_chapter_count",1).apply();
                    pausePlayback();return;}
                if(sleepAtChapterEnd)getSharedPreferences("reader",0).edit()
                    .putInt("audio_sleep_chapter_count",sleepChaptersRemaining).apply();
            if(segment+1<playlist.size()){
                segment++;rewindOnNextPlay=false;prepareAudio(0,true);
            }else {if(getSharedPreferences("reader",0).getBoolean("audio_repeat_all",false)){
                segment=0;prepareAudio(0,true);return;
            }getSharedPreferences("reader",0).edit().putBoolean("audio_finished_v230:"+bookId,true).apply();if(ChteicoStore.completeAudio(this,bookId))ChteicoNotifications.milestone(this,"Аудиокнига завершена!","Чтейцо радуется вашему достижению.");pausePlayback();}});
            player.prepareAsync();
        }catch(Exception e){paused=true;saveProgress();notifyState();}
    }
    /** Relative timeline seeking automatically continues through chapter boundaries. */
    private void seekRelative(int deltaMs,boolean autoplay){
        if(ttsMode){seekTo(ttsPosition+(deltaMs>=0?1:-1));return;}
        if(playlist.isEmpty())return;
        if(!playerReady){
            pendingRelativeWhilePreparing+=deltaMs;
            if(autoplay)playWhenPrepared=true;
            return;
        }
        long wanted=(long)getPosition()+deltaMs;
        int direction=AudioSeekBounds.step(segment,playlist.size(),duration,wanted);
        if(direction<0){segment--;prepareAudioTarget(wanted,true,autoplay);return;}
        if(direction>0){segment++;prepareAudioTarget(AudioSeekBounds.remaining(wanted,duration,direction),false,autoplay);return;}
        playAfterSeek=autoplay&&paused;
        seekTo(AudioSeekBounds.clamped(wanted,duration));
        if(playAfterSeek&&!seekPending){playAfterSeek=false;startPlayerNow();}
    }
    private void startPlayerNow(){
        if(player==null||!playerReady||seekPending)return;
        if(!audioFocus.acquire()){paused=true;notifyState();return;}
        AudioModeCoordinator.stopEdge(this);
        try{player.start();paused=false;applySpeed();}catch(Exception ignored){paused=true;}
        notifyState();
    }
    private void releasePlayer(){playerReady=false;seekPending=false;if(player!=null){try{player.reset();player.release();}catch(Exception ignored){}player=null;}}
    private void applySpeed(){if(player!=null&&!paused)try{player.setPlaybackParams(player.getPlaybackParams().setSpeed(speed));}catch(Exception ignored){}}
    private long auditionToken;
    private String auditionBook="";
    long pauseForPreview(){
        if(paused||!ttsMode)return -1;
        pausePlayback();ttsRewindOnNextPlay=false;
        auditionBook=currentBook;return ++auditionToken;
    }
    void finishPreview(long token){
        if(token!=auditionToken||!paused||!ttsMode||!auditionBook.equals(currentBook))return;
        ttsRewindOnNextPlay=false;resume();
    }
    private void resume(){
        ++auditionToken;
        interruptedByExternalAudio=false;
        if(ttsMode){
            // All play sources (Activity, notification, lock screen and headset)
            // enter through resume(), so a paused sentence rewinds exactly once.
            boolean rewind=ttsRewindOnNextPlay;
            ttsRewindOnNextPlay=false;
            if(rewind&&!chunks.isEmpty()){
                // Restore the paused complete sentence, independently of MP3 chunk boundaries.
                int spoken=currentSpokenTtsWord();
                int target=TtsResumeChoice.previous(this)
                    ?sentenceHistory.previousOnResume(spoken)
                    :sentenceHistory.currentOnResume(spoken);
                ttsPosition=chunkForWord(target);
                pendingLocalSeek=0;
                SentenceChunks.Chunk sentence=sentenceIndex.atWordRange(target);
                requestedLocalChar=sentence==null?-1:sentence.fromChar;
                sentenceHistory.manuallySelect(target);
                resetLocalSession();saveProgress();startTts();return;
            }
            if(ttsAudio!=null&&localPlayingIndex==ttsPosition){
                if(audioFocus.acquire()){AudioModeCoordinator.stopEdge(this);try{ttsAudio.start();paused=false;}catch(Exception e){releaseLocalAudio();startTts();}notifyState();}
            }else startTts();return;
        }
        if(rewindOnNextPlay){
            rewindOnNextPlay=false;
            int seconds=AudioPlaybackPrefs.pauseRewindSeconds(this);
            if(seconds>0){seekRelative(-seconds*1000,true);return;}
        }
        if(!playerReady){playWhenPrepared=true;userPausedWhilePreparing=false;return;}
        if(seekPending){playAfterSeek=true;userPausedWhilePreparing=false;return;}
        startPlayerNow();
    }
    /** Phone focus loss must not abandon focus: we need to detect call completion. */
    private void pauseForTelephone(){
        if(paused)return;
        pausedForTelephone=true;
        if(fallbackSession)cancelEdgeRecovery();
        if(ttsMode){sentenceHistory.capturePause(currentSpokenTtsWord());ttsRewindOnNextPlay=true;ttsStartRequested=false;
            if(ttsAudio!=null){try{ttsAudio.pause();}catch(Exception ignored){}}
            else if(tts!=null)tts.stop();
        }else if(player!=null){try{if(player.isPlaying())player.pause();}catch(Exception ignored){}}
        paused=true;saveProgress();notifyState();
    }
    /** Used only on another real Play; no stopSelf and no queue destruction. */
    void pauseForAnotherSource(){if(!paused)pausePlayback();}
    private void pausePlayback(){
        ++auditionToken;
        pausedForTelephone=false;
        if(fallbackSession)cancelEdgeRecovery();
        PlaybackSleepCountdown clock=ttsMode?ttsSleepClock:audiobookSleepClock;
        if(clock!=null)clock.freeze();
        userPausedWhilePreparing=!playerReady;
        playWhenPrepared=false;playAfterSeek=false;
        boolean wasPlaying=!paused;
        if(ttsMode){
            if(wasPlaying){sentenceHistory.capturePause(currentSpokenTtsWord());ttsRewindOnNextPlay=true;}
            ttsStartRequested=false;
            if(ttsAudio!=null){try{ttsAudio.pause();}catch(Exception ignored){} }
            else if(tts!=null){tts.stop();localGeneration++;localPending.clear();localSnapshots.clear();localWordFrames.clear();localSampleRates.clear();}paused=true;
        }
        else if(player!=null){try{if(player.isPlaying())player.pause();}catch(Exception ignored){}paused=true;
            if(wasPlaying)rewindOnNextPlay=true;
        }
        saveProgress();audioFocus.release();notifyState();
    }
    private boolean mutationStopped;
    static void stopForMutation(String id,String uri)throws Exception{
        AudioPlaybackService s=instance;if(s==null)return;
        java.util.concurrent.FutureTask<Boolean> task=new java.util.concurrent.FutureTask<>(()->{
            if(instance==s&&((!id.isEmpty()&&id.equals(s.getBookId()))||(!uri.isEmpty()&&uri.equals(s.getTtsBookUri())))){s.stopServicePlayback();s.mutationStopped=true;return true;}return false;
        });
        new android.os.Handler(android.os.Looper.getMainLooper()).post(task);task.get(10,java.util.concurrent.TimeUnit.SECONDS);
    }
    private void stopServicePlayback(){
        cancelDurationScan();
        ++ttsBookLoadGeneration;
        ttsStartRequested=false;
        fallbackInitStartedAt=0;
        cancelEdgeRecovery();preparedSwitch=null;pausedForTelephone=false;
        PlaybackSleepCountdown clock=ttsMode?ttsSleepClock:audiobookSleepClock;
        if(clock!=null)clock.freeze();if(ttsMode){if(tts!=null)tts.stop();resetLocalSession();}else if(player!=null){try{if(player.isPlaying())player.pause();}catch(Exception ignored){}}paused=true;saveProgress();audioFocus.release();releasePlayer();active=false;fallbackSession=false;Intent i=new Intent(ACTION_STATE);i.setPackage(getPackageName());sendBroadcast(i);stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
    private int audioProgressPercent(){
        if(ttsMode||playlist.isEmpty()||bookId==null||bookId.isEmpty())return 0;
        long total=getTotalDuration();
        if(total>0){
            long position=Math.max(0,getTotalPosition());
            int percent=(int)Math.max(0,Math.min(100,position*100/Math.max(1,total)));
            if(segment>=playlist.size()-1&&duration>0&&getPosition()>=Math.max(0,duration-700))percent=100;
            return percent;
        }
        if(duration>0){
            float chapters=Math.max(1,playlist.size());
            float partial=Math.max(0f,Math.min(1f,getPosition()/(float)Math.max(1,duration)));
            return Math.max(0,Math.min(100,Math.round((segment+partial)*100f/chapters)));
        }
        return Math.max(0,Math.min(100,segment*100/Math.max(1,playlist.size())));
    }
    private void seekTo(int pos){
        if(ttsMode){ttsRewindOnNextPlay=false;ttsPosition=Math.max(0,Math.min(chunks.size()-1,pos));resetLocalSession();if(!paused)startTts();}
        else if(player!=null){
            int wanted=Math.max(0,Math.min(duration,pos));preparedPosition=wanted;
            if(playerReady){
                seekPending=true;
                MediaPlayer thisPlayer=player;
                thisPlayer.setOnSeekCompleteListener(mp->{if(player!=mp)return;seekPending=false;preparedPosition=mp.getCurrentPosition();
                    boolean shouldStart=playAfterSeek;playAfterSeek=false;
                    if(shouldStart)startPlayerNow();
                    saveProgress();notifyState();});
                try{thisPlayer.seekTo(wanted);}catch(Exception ignored){seekPending=false;}
            }
        }
        saveProgress();notifyState();
    }
    private void jump(int change){if(ttsMode){
        int word=currentSpokenTtsWord();
        int nextWord=change<0?sentenceIndex.previous(word):sentenceIndex.next(word);
        sentenceHistory.manuallySelect(nextWord);
        ttsPosition=chunkForWord(nextWord);
        SentenceChunks.Chunk sentence=sentenceIndex.atWordRange(nextWord);
        requestedLocalChar=sentence==null?-1:sentence.fromChar;
        ttsRewindOnNextPlay=false;pendingLocalSeek=0;resetLocalSession();
        if(!paused)startTts();saveProgress();notifyState();return;}if(change>0){if(segment+1<playlist.size()){segment++;prepareAudio(0,!paused);}else seekTo(getPosition()+30000);}else {if(getPosition()>15000)seekTo(getPosition()-15000);else if(segment>0){segment--;prepareAudio(0,!paused);}else seekTo(0);}}
    private int chunkForWord(int wordIndex){
        if(chunkWordPositions.isEmpty())return 0;
        int at=java.util.Collections.binarySearch(chunkWordPositions,Math.max(0,wordIndex));
        return Math.max(0,Math.min(chunkWordPositions.size()-1,at>=0?at:-at-2));
    }
    private void makeChunks(UnifiedBookSession session){
        chunks.clear();chunkWordPositions.clear();ttsChunkCharPositions.clear();
        java.util.ArrayList<SentenceChunks.Chunk> parts=session.speechSegments();
        sentenceIndex=session.sentenceIndex();
        sentenceHistory.bind(sentenceIndex);
        ttsWordCount=session.ttsWordPositions().size();
        sharedTtsChapters=session.book.chapters==null?BookChapterIndex.empty():session.book.chapters;
        for(SentenceChunks.Chunk part:parts){
            chunks.add(part.text);
            chunkWordPositions.add(part.fromWord);
            ttsChunkCharPositions.add(part.fromChar);
        }
        if(chunks.isEmpty()) {chunks.add(" ");chunkWordPositions.add(0);ttsChunkCharPositions.add(0);}
    }
    private void saveTtsReadingPosition(android.content.SharedPreferences.Editor e){
        if(currentBook==null||currentBook.isEmpty())return;
        int at=currentSpokenTtsWord();
        e.putInt("tts_word:"+currentBook,at);
        UnifiedReadingProgress.save(this,currentBook,at,ttsWordCount,currentSpokenChapter(),false);
        try {
            android.content.SharedPreferences prefs=getSharedPreferences("reader",0);
            org.json.JSONArray arr=new org.json.JSONArray(prefs.getString("library","[]"));
            for(int i=0;i<arr.length();i++){
                org.json.JSONObject item=arr.optJSONObject(i);
                if(item!=null && currentBook.equals(item.optString("uri"))){
                    item.put("index",at);
                    item.put("wordCount",ttsWordCount);
                    item.put("progress",ttsWordCount<=0?0:Math.min(100,(int)((long)(at+1)*100/ttsWordCount)));
                    item.put("openedAt",System.currentTimeMillis());
                    e.putString("library",arr.toString());
                    break;
                }
            }
            if(currentBook.equals(prefs.getString("uri","")))e.putInt("index",at);
        }catch(Exception ignored){}
    }
    private void startTts(){
        if(!ttsReady||tts==null||chunks.isEmpty()){ttsStartRequested=true;return;}
        if(interruptedByExternalAudio)return;
        if(!audioFocus.acquire()){paused=true;notifyState();return;}
        AudioModeCoordinator.stopEdge(this);
        ttsStartRequested=false;tts.stop();localGeneration++;localPending.clear();localSnapshots.clear();localWordFrames.clear();localSampleRates.clear();releaseLocalAudio();paused=false;
        speakChunk();notifyState();
    }
    private void speakChunk(){
        if(ttsMode&&ttsSleepEndWord>=0&&getTtsAnchorWord()>=ttsSleepEndWord){
            ReaderSleepNotice.publish(this,currentBook);ttsSleepEndWord=-1;
            getSharedPreferences("reader",0).edit().putInt(PlaybackSleepCountdown.TTS_CHAPTER_KEY,-1).apply();
            pausePlayback();return;
        }
        if(paused||tts==null||ttsPosition>=chunks.size()){paused=true;notifyState();return;}
        if(returnToEdgeAtBoundary())return;
        if(fallbackSession)maybeProbeEdgeRecovery();
        // Fully ignored chunks are skipped without sending empty speech to Android.
        while(ttsPosition<chunks.size()&&localSpeech(ttsPosition).spoken.trim().isEmpty())ttsPosition++;
        if(ttsPosition>=chunks.size()){paused=true;notifyState();return;}
        sentenceHistory.observe(getTtsAnchorWord());
        playLocalFile(ttsPosition);saveProgress();
    }
    @Override public void onInit(int status){
        if(fallbackSession && fallbackInitStartedAt>0){
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_SWITCH","FALLBACK_INIT_MS="+
                (android.os.SystemClock.elapsedRealtime()-fallbackInitStartedAt)+
                " success="+(status==TextToSpeech.SUCCESS));}
            fallbackInitStartedAt=0;
        }
        if(status!=TextToSpeech.SUCCESS&&fallbackSession&&!fallbackDefaultAttempted){
            fallbackDefaultAttempted=true;
            fallbackEngineInUse="";
            // A configured secondary engine can disappear after package removal.
            // Try the system default once; never enter an initialization loop.
            if(tts!=null)try{tts.shutdown();}catch(Exception ignored){}
            tts=new TextToSpeech(this,this);return;
        }
        ttsReady=status==TextToSpeech.SUCCESS;
        if(!ttsReady&&fallbackSession){
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE","fallback_tts_unavailable");}
            paused=true;ttsStartRequested=false;notifyState();
        }
        if(ttsReady){
        tts.setLanguage(new Locale("ru"));
        String name=getSharedPreferences("reader",0).getString("tts_voice","");
        if(!name.isEmpty()&&tts.getVoices()!=null)for(android.speech.tts.Voice v:tts.getVoices()){
            if(name.equals(v.getName())&&!v.isNetworkConnectionRequired()){tts.setVoice(v);break;}
        }
        tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener(){
            @Override public void onStart(String u){
                if(u!=null&&u.startsWith("fallback_"))handler.post(()->fallbackAudioStarted());
            }
            @Override public void onBeginSynthesis(String id,int sampleRate,int audioFormat,int channelCount){
                if(!id.startsWith("local_"))return;
                try{String[] p=id.split("_");int g=Integer.parseInt(p[1]),idx=Integer.parseInt(p[2]);
                    if(g==localGeneration)localSampleRates.put(idx,sampleRate);
                }catch(Exception ignored){}
            }
            @Override public void onRangeStart(String id,int start,int end,int frame){
                if(!id.startsWith("local_"))return;
                try{String[] p=id.split("_");int g=Integer.parseInt(p[1]),idx=Integer.parseInt(p[2]);
                    if(g!=localGeneration||end<=start)return;
                    LocalSynthesis snapshot=localSnapshots.get(id);if(snapshot==null)return;
                    EdgeSpeechTextTransform.Result transformed=snapshot.speech;
                    if(start<0||end>transformed.from.length||end<=start)return;
                    int mappedStart=Integer.MAX_VALUE,mappedEnd=-1;
                    for(int i=start;i<end;i++){mappedStart=Math.min(mappedStart,transformed.from[i]);mappedEnd=Math.max(mappedEnd,transformed.to[i]);}
                    if(mappedStart<0||mappedEnd<=mappedStart||mappedEnd>transformed.original.length())return;
                    localWordFrames.computeIfAbsent(idx,k->java.util.Collections.synchronizedList(new java.util.ArrayList<>()))
                        .add(new int[]{mappedStart,mappedEnd,frame});
                }catch(Exception ignored){}
            }
            @Override public void onDone(String u){handler.post(()->{
                if(u.startsWith("local_")){
                    String[] parts=u.split("_");if(parts.length!=3)return;
                    try{int g=Integer.parseInt(parts[1]),i=Integer.parseInt(parts[2]);
                        if(g!=localGeneration)return;
                        LocalSynthesis snapshot=localSnapshots.remove(u);if(snapshot==null)return;
                        java.io.File target=snapshot.file;
                        java.io.File pending=new java.io.File(target.getAbsolutePath()+".part");
                        if(pending.isFile()&&pending.length()>256){
                            if(target.exists())target.delete();
                            if(!pending.renameTo(target)){localPending.remove(i);if(i==ttsPosition)fallbackLocalSpeech(i);return;}
                            java.util.List<int[]> frames=localWordFrames.remove(i);
                            int rate=localSampleRates.containsKey(i)?localSampleRates.remove(i):0;
                            LocalTtsWordTimings.write(target,rate,frames);
                            getSharedPreferences("reader",0).edit()
                                .putBoolean("tts_word_checked:"+getSharedPreferences("reader",0).getString("tts_engine","")+":"+getSharedPreferences("reader",0).getString("tts_voice",""),true)
                                .putBoolean("tts_word_boundary:"+getSharedPreferences("reader",0).getString("tts_engine","")+":"+getSharedPreferences("reader",0).getString("tts_voice",""),frames!=null&&frames.size()>1&&rate>0).apply();
                        }
                        localPending.remove(i);
                        if(ttsMode&&!paused&&i==ttsPosition&&ttsAudio==null){
                            if(target.equals(localFile(i))&&target.isFile()&&target.length()>256)playLocalFile(i);
                            else if(!target.equals(localFile(i)))synthesizeLocal(i);
                            else fallbackLocalSpeech(i);
                        }
                    }catch(Exception ignored){}
                    return;
                }
                if(!paused&&ttsMode&&u.startsWith("fallback_")){
                    requestedLocalChar=-1;
                    ttsPosition++;if(ttsPosition<chunks.size())speakChunk();else{paused=true;audioFocus.release();notifyState();}
                }
            });}
            @Override public void onError(String u){handler.post(()->{
                if(u.startsWith("local_")){try{String[] parts=u.split("_");int g=Integer.parseInt(parts[1]),i=Integer.parseInt(parts[2]);
                    if(g!=localGeneration)return;
                    LocalSynthesis snapshot=localSnapshots.remove(u);if(snapshot==null)return;
                    java.io.File partial=new java.io.File(snapshot.file.getAbsolutePath()+".part");if(partial.exists())partial.delete();
                    localPending.remove(i);if(i==ttsPosition&&!paused)fallbackLocalSpeech(i);
                }catch(Exception ignored){}return;}
                paused=true;notifyState();
            });}
        });
        if(active&&ttsMode&&ttsStartRequested)startTts();
    }}

    private int cachedLocalTimingPosition=-1;
    private File cachedLocalTimingFile;
    private long cachedLocalTimingLength=-1L,cachedLocalTimingModified=-1L;
    private java.util.List<LocalTtsWordTimings.Mark> cachedLocalTimingMarks=java.util.Collections.emptyList();
    private java.util.List<LocalTtsWordTimings.Mark> localTimingMarks(int chunkPosition){
        File audio=chunkPosition==localPlayingIndex&&localAudibleFile!=null?localAudibleFile:localFile(chunkPosition);
        File sidecar=LocalTtsWordTimings.sidecar(audio);
        long length=sidecar.isFile()?sidecar.length():0L;
        long modified=sidecar.isFile()?sidecar.lastModified():0L;
        if(!audio.equals(cachedLocalTimingFile)||chunkPosition!=cachedLocalTimingPosition||length!=cachedLocalTimingLength||modified!=cachedLocalTimingModified){
            cachedLocalTimingFile=audio;cachedLocalTimingPosition=chunkPosition;cachedLocalTimingLength=length;cachedLocalTimingModified=modified;
            cachedLocalTimingMarks=LocalTtsWordTimings.read(audio);
        }
        return cachedLocalTimingMarks;
    }
    public boolean sleepAtChapterEnd(){return sleepAtChapterEnd;}
    public int sleepChaptersRemaining(){return sleepChaptersRemaining;}
    void setReaderSleepRemainingMillis(long ms){if(!ttsMode)return;ttsSleepEndWord=-1;getSharedPreferences("reader",0).edit().remove(PlaybackSleepCountdown.TTS_CHAPTER_KEY).apply();if(ttsSleepClock!=null)ttsSleepClock.setRemainingMillis(ms);notifyState();}
    public int ttsSleepEndWord(){return ttsSleepEndWord;}
    /** Absolute source-text range. A voice without reliable callback metadata highlights the chunk. */
    public int[] currentTtsWordRange(){
        if(!ttsMode||ttsPosition<0||ttsPosition>=chunks.size())return new int[]{0,0};
        int base=ttsChunkCharPositions.get(ttsPosition);
        String chunk=chunks.get(ttsPosition);
        if(ttsAudio!=null){
            java.util.List<LocalTtsWordTimings.Mark> marks=localTimingMarks(ttsPosition);
            if(marks.size()>1){
                try{LocalTtsWordTimings.Mark mark=LocalTtsWordTimings.at(marks,ttsAudio.getCurrentPosition());
                    if(mark!=null&&mark.end<=chunk.length())return new int[]{base+mark.start,base+mark.end};
                }catch(Exception ignored){}
            }
        }
        // While fallback speech has no WordBoundary, keep the selected sentence
        // position rather than reporting the transport chunk's earlier start.
        if(requestedLocalChar>=base&&requestedLocalChar<base+chunk.length())
            return new int[]{requestedLocalChar,Math.min(base+chunk.length(),requestedLocalChar+1)};
        return new int[]{base,base+chunk.length()};
    }
    private String currentSpokenChapter(){
        if(sharedTtsChapters==null||sharedTtsChapters.size()==0)return "";
        BookChapterIndex.Chapter chapter=sharedTtsChapters.atChar(currentTtsWordRange()[0]);
        return chapter==null?"":chapter.title;
    }
    private int currentSpokenTtsWord(){
        int[] range=currentTtsWordRange();
        return !sentenceIndex.isEmpty()?sentenceIndex.wordAtChar(range[0]):getTtsAnchorWord();
    }
    public int getTtsAnchorWord(){return chunkWordPositions.isEmpty()?0:chunkWordPositions.get(Math.max(0,Math.min(ttsPosition,chunkWordPositions.size()-1)));}
    public int getTtsTotalWords(){return ttsWordCount;}
    public int getPosition(){
        if(ttsMode)return ttsPosition;
        if(player==null||!playerReady||seekPending)return preparedPosition;
        try{return player.getCurrentPosition();}catch(Exception e){return preparedPosition;}
    }
    public int getDuration(){return ttsMode?chunks.size():duration;}
    public boolean isWaitingForAudio(){
        if(!active)return false;
        if(ttsMode)return ttsStartRequested||(!paused && !localPending.isEmpty());
        return playWhenPrepared || playAfterSeek || (!paused && (!playerReady || seekPending));
    }
    public boolean isBackupEdgeSession(){return fallbackSession&&ttsMode&&active;}
    public String activeBackupEnginePackage(){
        if(!isBackupEdgeSession())return "";
        if(!fallbackEngineInUse.isEmpty())return fallbackEngineInUse;
        return android.provider.Settings.Secure.getString(getContentResolver(),"tts_default_synth");
    }
    public boolean isPaused(){return paused;} public boolean isTtsMode(){return ttsMode;} public float getSpeed(){return speed;} public long getSleepRemainingMillis(){PlaybackSleepCountdown clock=ttsMode?ttsSleepClock:audiobookSleepClock;return clock==null?0:clock.remainingMillis();}public String getTitle(){return title;}public String getTtsBookUri(){return ttsMode?currentBook:"";}public int getSegment(){return segment;} public int getChapterCount(){return playlist.size();} public String getChapterName(int n){return n>=0&&n<chapterNames.size()?chapterNames.get(n):"Глава "+(n+1);} public String getBookId(){return bookId;} public String getCurrentText(){return ttsMode&&ttsPosition>=0&&ttsPosition<chunks.size()?chunks.get(ttsPosition):"";}
    private void saveProgress(){if(mutationStopped)return;android.content.SharedPreferences.Editor e=getSharedPreferences("reader",0).edit();if(ttsMode){e.putInt("tts_pos:"+currentBook,ttsPosition);saveTtsReadingPosition(e);}else{e.putInt("audio_pos:"+bookId,getPosition()).putInt("audio_segment:"+bookId,segment).putString("audio_current_title",title).putInt("audio_progress:"+bookId,audioProgressPercent()).putFloat("audio_speed",speed);}e.putBoolean("audio_tts",ttsMode).apply();}
    private void notifyState(){updateMediaSession();Intent i=new Intent(ACTION_STATE);i.setPackage(getPackageName());sendBroadcast(i);if(active)postNotification();}
    private void postNotification(){Intent open=ttsMode?new Intent(this,ReaderActivity.class).putExtra("book_uri",currentBook).putExtra("reading_mode_override",3).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP):new Intent(this,AudioPlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);PendingIntent view=PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);PendingIntent toggle=PendingIntent.getService(this,1,new Intent(this,AudioPlaybackService.class).setAction(paused?PLAY:PAUSE),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);PendingIntent prev=PendingIntent.getService(this,2,new Intent(this,AudioPlaybackService.class).setAction(PREV),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);PendingIntent next=PendingIntent.getService(this,3,new Intent(this,AudioPlaybackService.class).setAction(NEXT),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);PendingIntent close=PendingIntent.getService(this,4,new Intent(this,AudioPlaybackService.class).setAction(STOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.MediaStyle mediaStyle=new Notification.MediaStyle().setShowActionsInCompactView(0,1,2);
        if(mediaSession!=null)mediaStyle.setMediaSession(mediaSession.getSessionToken());
        Notification.Builder builder=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);Notification notification=builder.setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(title).setLargeIcon(playbackCover).setContentText(ttsMode?"Озвучивание книги":"Аудиокнига").setContentIntent(view).setDeleteIntent(close).setOnlyAlertOnce(true).setOngoing(false).addAction(android.R.drawable.ic_media_previous,"Назад",prev).addAction(paused?android.R.drawable.ic_media_play:android.R.drawable.ic_media_pause,paused?"Играть":"Пауза",toggle).addAction(android.R.drawable.ic_media_next,"Вперёд",next).addAction(android.R.drawable.ic_menu_close_clear_cancel,"Закрыть",close).setStyle(mediaStyle).build();try{if(Build.VERSION.SDK_INT>=29)startForeground(41,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);else startForeground(41,notification);}catch(Exception ignored){}
    }
    private void setupMediaSession() {
        mediaSession = new MediaSession(this, "ChitalkaRSVP-audio");
        mediaSession.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        mediaSession.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resume(); }
            @Override public void onPause() { pausePlayback(); }
            @Override public void onStop() { stopServicePlayback(); }
            @Override public void onSkipToNext() { jump(1); }
            @Override public void onSkipToPrevious() { jump(-1); }
            @Override public boolean onMediaButtonEvent(Intent intent) {
                KeyEvent e=intent==null?null:intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                if (e!=null && e.getAction()==KeyEvent.ACTION_DOWN && e.getRepeatCount()==0) {
                    switch (e.getKeyCode()) {
                        case KeyEvent.KEYCODE_HEADSETHOOK:
                        case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                            if(paused)onPlay();else onPause();return true;
                        case KeyEvent.KEYCODE_MEDIA_PLAY:onPlay();return true;
                        case KeyEvent.KEYCODE_MEDIA_PAUSE:onPause();return true;
                        case KeyEvent.KEYCODE_MEDIA_STOP:onStop();return true;
                        case KeyEvent.KEYCODE_MEDIA_NEXT:onSkipToNext();return true;
                        case KeyEvent.KEYCODE_MEDIA_PREVIOUS:onSkipToPrevious();return true;
                    }
                }
                return super.onMediaButtonEvent(intent);
            }
        }, handler);
        mediaSession.setActive(true);
        updateMediaSession();
    }
    private void updateMediaSession() {
        if(mediaSession==null) return;
        long actions=PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE
                |PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_STOP
                |PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_SKIP_TO_PREVIOUS;
        int state = !active?PlaybackState.STATE_STOPPED:
                isWaitingForAudio()?PlaybackState.STATE_BUFFERING:
                paused?PlaybackState.STATE_PAUSED:PlaybackState.STATE_PLAYING;
        long total=ttsMode?(long)ttsWordCount*60000L/Math.max(100,TtsWpm.get(this))
            :Math.max(0,getDuration());
        long position=ttsMode?(long)getTtsAnchorWord()*60000L/Math.max(100,TtsWpm.get(this))
            :Math.max(0,getPosition());
        android.media.MediaMetadata.Builder metadata=new android.media.MediaMetadata.Builder()
            .putString(android.media.MediaMetadata.METADATA_KEY_TITLE,title)
            .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST,mediaAuthor)
            .putLong(android.media.MediaMetadata.METADATA_KEY_DURATION,total);
        if(playbackCover!=null)metadata.putBitmap(android.media.MediaMetadata.METADATA_KEY_ART,playbackCover);
        mediaSession.setMetadata(metadata.build());
        mediaSession.setPlaybackState(new PlaybackState.Builder().setActions(actions)
                .setState(state,position,paused?0f:(ttsMode?TtsWpm.rate(this):speed)).build());
    }
    @Override public android.os.IBinder onBind(Intent i){return null;}
    @Override public void onDestroy(){
        cancelDurationScan();durationWorker.shutdownNow();
        if(ttsSleepClock!=null)ttsSleepClock.freeze();
        if(audiobookSleepClock!=null)audiobookSleepClock.freeze();cancelEdgeRecovery();active=false;handler.removeCallbacks(tick);try{unregisterReceiver(noisyReceiver);}catch(Exception ignored){}audioFocus.release();if(mediaSession!=null){mediaSession.setActive(false);mediaSession.release();mediaSession=null;}saveProgress();releasePlayer();releaseLocalAudio();if(tts!=null){tts.stop();tts.shutdown();}AudioEqualizer.release();instance=null;super.onDestroy();}
}
