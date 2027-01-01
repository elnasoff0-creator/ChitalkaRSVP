package ru.reader.rsvp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.KeyEvent;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.common.util.UnstableApi;
import androidx.core.app.NotificationCompat;

import java.io.File;
import java.util.ArrayList;

/**
 * Media3 native progressive MP3 streaming with complete-file disk cache fallback.
 * No custom MediaCodec, AudioTrack or intermediate PCM pipeline.
 * All binder calls are expected on Android main thread.
 */
@UnstableApi
public final class EdgePlaybackService extends Service {
    /** Called synchronously on user Play, before resuming sound from MediaSession or UI. */
    public interface ResumeSelection { void selectResumeSentence(); }
    interface SentenceNavigation { void navigate(int step); }
    private SentenceNavigation sentenceNavigation;
    void setSentenceNavigation(SentenceNavigation callback){sentenceNavigation=callback;}
    private ResumeSelection resumeSelection;
    private boolean rewindAfterUserPause;
    private Runnable pauseSelection;
    public void setPauseSelection(Runnable callback){pauseSelection=callback;}
    public void setResumeSelection(ResumeSelection callback){resumeSelection=callback;}
    public interface Listener {
        void onTrackChanged(int startWord, int endWord, String key, boolean completedPrevious);
        void onPlaybackStateChanged();
        default void onTrackFinished(int startWord,int endWord,String key) {}
        default void onTrackPlaybackError(int startWord,int endWord,String key,
                boolean cachedFile,String errorCode) {}
    }
    public static final String ACTION_TOGGLE = "ru.reader.rsvp.edge.TOGGLE";
    public static final String ACTION_STOP = "ru.reader.rsvp.edge.STOP";
    private static final String CHANNEL = "edge_player";
    private static final int NOTIFY = 1382;
    private static final class Track {
        String key;
        int start, end;
        File file;
        EdgeLiveBuffer live;
        EdgeReadestAudio.Prepared prepared;
        Track(String key, int start, int end, File file) { this.key=key;this.start=start;this.end=end;this.file=file; }
    }
    public final class LocalBinder extends Binder {
        public EdgePlaybackService getService() { return EdgePlaybackService.this; }
    }
    private final IBinder binder = new LocalBinder();
    private final ArrayList<Track> tracks = new ArrayList<>();
    private ExoPlayer player;
    private final ArrayList<Listener> listeners = new ArrayList<>();
    private PlaybackAudioFocus focus;
    private boolean pausedForTelephone=false;
    private MediaSession mediaSession;
    private android.graphics.Bitmap playbackCover;
    private String mediaTitle="Книга",mediaAuthor="",coverBookUri="";
    private String pendingBookId="";
    private void updateArtwork(String id){
        String book=id.startsWith("edge:")?id.substring(5):id;
        if(book.isEmpty()||book.equals(coverBookUri))return;
        coverBookUri=book;playbackCover=null;
        android.content.SharedPreferences reader=getSharedPreferences("reader",0);
        mediaTitle=reader.getString("book_title:"+book,"Книга");
        mediaAuthor=reader.getString("book_author:"+book,"");
        PlaybackArtwork.load(this,book,true,"",bitmap->{
            if(!book.equals(coverBookUri))return;
            playbackCover=bitmap;updateSession();updateNotification();
        });
    }
    static final String ACTION_ARM="ru.reader.rsvp.edge.ARM_FOREGROUND";
    private boolean waitingForCommand;
    private boolean requestedPlay;
    private final Runnable armTimeout=()->{if(waitingForCommand&&!requestedPlay){waitingForCommand=false;hideNotification();stopSelf();}};
    private long requestedPlayAtMs;
    private boolean autoContinue = true;
    private String activeBookId = "";
    private boolean notificationShowing;
    private String playbackError = "";
    private String armedSeekKey = "";
    private long armedSeekMs;

    private int lastIndex = -1;
    private long playbackBufferingAtMs,autoTransitionAtMs,lastUnderrunLogAt;
    private int autoTransitionIndex=-1;
    private boolean autoTransitionWasPlaying;
    private String notifiedEndKey = "";
    private float playbackSpeed = 1f;
    private PlaybackSleepCountdown ttsSleepClock;
    private int sleepChapterEndWord=-1;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable chteicoAudioTick=new Runnable(){@Override public void run(){
        if(isPlaying()){
            ChteicoStore.tickAudio(EdgePlaybackService.this,activeBookId,1);
            String book=activeBookId.startsWith("edge:")?activeBookId.substring(5):activeBookId;
            android.content.SharedPreferences t=getSharedPreferences("reader",0);
            t.edit().putLong("tts_listened_seconds:"+book,t.getLong("tts_listened_seconds:"+book,0)+1).apply();
        }
        handler.postDelayed(this,1000);
    }};
    private final Runnable sleepRunnable=new Runnable(){@Override public void run(){
        if(ttsSleepClock!=null && ttsSleepClock.tick(isPlaying())){
            ReaderSleepNotice.publish(EdgePlaybackService.this,activeBookId);ttsSleepClock.setMinutes(0);pause();
        }
        handler.postDelayed(this,1000);
    }};
    private final BroadcastReceiver exclusiveSource = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (AudioModeCoordinator.STOP_EDGE.equals(i.getAction())) {
                // The old session remains prepared; another player's Play only pauses it.
                pause();
            }
        }
    };
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(i.getAction())) pause();
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_LIFECYCLE","PLAYER_CREATED");
        handler.postDelayed(chteicoAudioTick,1000);
        sleepChapterEndWord=getSharedPreferences("reader",0).getInt(PlaybackSleepCountdown.TTS_CHAPTER_KEY,-1);
        ttsSleepClock=new PlaybackSleepCountdown(this,PlaybackSleepCountdown.TTS_KEY);
        handler.postDelayed(sleepRunnable,1000);
        playbackSpeed=getSharedPreferences("reader",0).getFloat("edge_playback_speed",1f);
        playbackSpeed=Math.max(0.5f,Math.min(5f,playbackSpeed));
        player = new ExoPlayer.Builder(this)
            .setLoadControl(new DefaultLoadControl.Builder()
                .setBufferDurationsMs(450,15000,160,350).build()).build();
        player.setWakeMode(androidx.media3.common.C.WAKE_MODE_NETWORK);
        player.setPlaybackParameters(new PlaybackParameters(playbackSpeed));
        player.setAudioAttributes(new androidx.media3.common.AudioAttributes.Builder()
                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_SPEECH).build(), false);
        player.addAnalyticsListener(new androidx.media3.exoplayer.analytics.AnalyticsListener(){
            @Override public void onAudioUnderrun(EventTime time,int bufferSize,long bufferSizeMs,long elapsedSinceLastFeedMs){
                long now=android.os.SystemClock.elapsedRealtime();
                if(now-lastUnderrunLogAt>=1000L){lastUnderrunLogAt=now;
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","AUDIO_UNDERRUN buffer_bytes="+bufferSize+" buffer_ms="+bufferSizeMs+" elapsed_since_feed_ms="+elapsedSinceLastFeedMs);}}
            }
        });
        player.addListener(new Player.Listener() {
            @Override public void onMediaItemTransition(MediaItem item, int reason) {
                int index = player.getCurrentMediaItemIndex();
                if(item==null||index<0||index>=tracks.size()||!item.mediaId.equals(tracks.get(index).key))return;
                boolean completed = lastIndex >= 0 && index != lastIndex && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO;
                lastIndex = index;
                if(item!=null)notifiedEndKey="";
                if(completed){
                    autoTransitionAtMs=android.os.SystemClock.elapsedRealtime();
                    autoTransitionIndex=index;
                    autoTransitionWasPlaying=player.isPlaying();
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","auto_transition media3_is_playing="+
                        autoTransitionWasPlaying+" sample_gap_ms=unavailable");}
                    // Media3 may stay isPlaying=true across a seamless transition;
                    // no new onIsPlayingChanged(true) callback is then expected.
                    if(autoTransitionWasPlaying){
                        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","auto_transition_continuous_state=true sample_gap_ms=unavailable");}
                        autoTransitionAtMs=0;autoTransitionIndex=-1;
                    }
                }else if(reason!=Player.MEDIA_ITEM_TRANSITION_REASON_AUTO){
                    autoTransitionAtMs=0;autoTransitionIndex=-1;
                }
                if(completed)handler.post(()->prunePreparedHistory());
                if (completed && !autoContinue) {
                    requestedPlay = false;
                    player.pause();
                }
                if (index >= 0 && index < tracks.size()) {
                    Track track=tracks.get(index);
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","track start="+track.start+" end="+track.end+
                        " auto_transition="+completed);}
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","NEXT_CLIP_STARTED start="+track.start+
                        " cached="+(track.live==null));}
                    if(finishSleepAtChapterEnd(track.start)){pause();return;}
                    for (Listener listener:new ArrayList<>(listeners)) listener.onTrackChanged(track.start, track.end, track.key, completed);
                }
                notifyState();
            }
            @Override public void onPlaybackStateChanged(int state) {
                long stamp=android.os.SystemClock.elapsedRealtime();
                if(state==Player.STATE_BUFFERING && playbackBufferingAtMs==0){
                    playbackBufferingAtMs=stamp;
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","buffering_begin");}
                }else if(state==Player.STATE_READY&&playbackBufferingAtMs>0){
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","buffering_duration_ms="+(stamp-playbackBufferingAtMs));}
                    if(autoTransitionAtMs>0&&autoTransitionIndex==player.getCurrentMediaItemIndex()){
                        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","auto_transition_buffering_callback_ms="+
                            (stamp-playbackBufferingAtMs)+" sample_gap_ms=unavailable");}
                    }
                    playbackBufferingAtMs=0;
                }
                if (state == Player.STATE_ENDED) {
                    // No next MediaItem exists: notify the coordinator once so it
                    // can select the next 800-character group, without look-ahead.
                    int index=trackIndex();
                    if(autoContinue && requestedPlay && index>=0 && index<tracks.size()){
                        Track completed=tracks.get(index);
                        if(!completed.key.equals(notifiedEndKey)){
                            notifiedEndKey=completed.key;
                            for(Listener listener:new ArrayList<>(listeners))
                                listener.onTrackFinished(completed.start,completed.end,completed.key);
                        }
                    }
                    if (!autoContinue) requestedPlay = false;
                    if (notificationShowing && !requestedPlay) hideNotification();
                }
                notifyState();
            }
            @Override public void onIsPlayingChanged(boolean isPlaying) {
                if(isPlaying){
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","audio playing");}
                    if(autoTransitionAtMs>0){
                        if(autoTransitionIndex==player.getCurrentMediaItemIndex()){
                            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","auto_transition_resume_callback_ms="+
                                (android.os.SystemClock.elapsedRealtime()-autoTransitionAtMs)+
                                " sample_gap_ms=unavailable");}
                        }else{
                            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","auto_transition_callback_stale_ignored");}
                        }
                        autoTransitionAtMs=0;autoTransitionIndex=-1;
                    }
                    {if(ReaderDiagnosticLog.enabled()) EdgeTtsDiagnostics.firstSound(currentKey());}
                    {if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.firstAudio("media3_is_playing");}
                    long now=android.os.SystemClock.elapsedRealtime();
                    if(requestedPlayAtMs>0){
                        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","play_to_is_playing_callback_ms="+(now-requestedPlayAtMs));}
                        {if(ReaderDiagnosticLog.enabled()) android.util.Log.i("EdgeTtsLatency","isPlaying callback after Play="+
                            (now-requestedPlayAtMs)+"ms; track="+currentKey());}
                        requestedPlayAtMs=0;
                    }
                }
                updateSession(); updateNotification(); notifyState();
            }
            @Override public void onAudioSessionIdChanged(int audioSessionId) { AudioEqualizer.attach(EdgePlaybackService.this,audioSessionId); }
            @Override public void onPlayerError(androidx.media3.common.PlaybackException error) {
                final int index=trackIndex();
                final Track failed=index>=0&&index<tracks.size()?tracks.get(index):null;
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","decode_error="+error.getErrorCodeName()+
                    " start="+(failed==null?-1:failed.start));}
                if(failed!=null&&failed.prepared!=null){
                    handler.post(()->{if(player!=null&&index==trackIndex()&&index<tracks.size()&&tracks.get(index)==failed&&failed.prepared!=null)fallbackPrepared(index,failed);});return;
                }
                playbackError="Android не смог воспроизвести аудиофайл: "+error.getErrorCodeName();
                // A recoverable Media3 I/O error is not a user Pause. Leave the
                // requested-Play state intact while the streaming coordinator
                // replaces the bad source or reports an explicit terminal error.
                if(requestedPlay && failed!=null){
                    for(Listener listener:new ArrayList<>(listeners))
                        listener.onTrackPlaybackError(failed.start,failed.end,failed.key,
                            failed.live==null,error.getErrorCodeName());
                }else if(failed==null){
                    requestedPlay=false;
                }
                notifyState();
            }
        });
        focus = new PlaybackAudioFocus(this, telephone->{
            if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_LIFECYCLE","FOCUS_INTERRUPTION telephone="+telephone);
            if(telephone)pauseForTelephone();else pause();
        },()->{if(pausedForTelephone){pausedForTelephone=false;play();}},true);
        mediaSession = new MediaSession(this, "ChitalkaRSVP-Edge-MP3");
        mediaSession.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        mediaSession.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { play(); }
            @Override public void onPause() { pause(); }
            @Override public void onStop() { stopAudio(); }
            @Override public void onSkipToNext() { next(); }
            @Override public void onSkipToPrevious() { previous(); }
            @Override public boolean onMediaButtonEvent(Intent intent) {
                KeyEvent event = intent == null ? null : intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                if (event != null && event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    switch (event.getKeyCode()) {
                        case KeyEvent.KEYCODE_HEADSETHOOK:
                        case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: if (isPlaying()) pause(); else play(); return true;
                        case KeyEvent.KEYCODE_MEDIA_PLAY: play(); return true;
                        case KeyEvent.KEYCODE_MEDIA_PAUSE: pause(); return true;
                        case KeyEvent.KEYCODE_MEDIA_STOP: stopAudio(); return true;
                        case KeyEvent.KEYCODE_MEDIA_NEXT: next(); return true;
                        case KeyEvent.KEYCODE_MEDIA_PREVIOUS: previous(); return true;
                    }
                }
                return super.onMediaButtonEvent(intent);
            }
        }, handler);
        mediaSession.setActive(true);
        IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(noisy, filter);
        IntentFilter exclusiveFilter = new IntentFilter(AudioModeCoordinator.STOP_EDGE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(exclusiveSource,exclusiveFilter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(exclusiveSource,exclusiveFilter);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
            if (manager!=null) manager.createNotificationChannel(new NotificationChannel(CHANNEL,"Edge аудиоплеер",NotificationManager.IMPORTANCE_LOW));
        }
        updateSession();
    }
    @Override public IBinder onBind(Intent intent) { return binder; }
    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null) {
            if(ACTION_ARM.equals(intent.getAction())){
                waitingForCommand=!requestedPlay;
                updateNotification();handler.removeCallbacks(armTimeout);
                if(waitingForCommand)handler.postDelayed(armTimeout,30000L);
            }else if (ACTION_TOGGLE.equals(intent.getAction())) { if (requestedPlay||waitingForCommand) pause(); else play(); }
            else if (ACTION_STOP.equals(intent.getAction())) stopAudio();
        }
        return START_NOT_STICKY; // never restart a blank player or invent a Play request
    }
    public void addListener(Listener value) {
        if(value==null || listeners.contains(value))return;
        listeners.add(value);
        int index=trackIndex();
        if(index>=0 && index<tracks.size()) {
            Track current=tracks.get(index);
            value.onTrackChanged(current.start,current.end,current.key,false);
        }
        value.onPlaybackStateChanged();
    }
    public void removeListener(Listener value){listeners.remove(value);}
    /** Backwards-compatible registration; new callers should use addListener/removeListener. */
    public void setListener(Listener value) {listeners.clear();addListener(value);}
    public String currentBookId(){return activeBookId;}
    public void prepareBook(String id) {
        if(!java.util.Objects.equals(id,activeBookId))++previewToken;
        String requested=id==null?"":id;
        if(requestedPlay&&!requested.equals(activeBookId)){
            pendingBookId=requested; // OPEN/PREPARE never interrupts an audible Edge session.
            return;
        }
        pendingBookId="";
        if (!requested.equals(activeBookId)) {
            boolean differentBook=!activeBookId.isEmpty();
            clearQueue();activeBookId=requested;
            if(differentBook){sleepChapterEndWord=-1;
                getSharedPreferences("reader",0).edit().remove(PlaybackSleepCountdown.TTS_CHAPTER_KEY).apply();}
            updateArtwork(requested);updateSession();}
    }
    public void setAutoContinue(boolean enabled) { autoContinue=enabled; }
    public boolean isPlaying() { return player!=null && player.isPlaying(); }
    public boolean hasFiles() { return !tracks.isEmpty(); }
    public boolean hasTrack(String key){
        if(key==null)return false;
        for(Track track:tracks)if(key.equals(track.key))return true;
        return false;
    }
    /** Protect both cached and live tracks with the same audio key, including
     * identical text used at another source index. */
    /** Repair is optional: require a cached contiguous successor and at least
     * eight seconds buffered at the actual playback speed. */
    long bufferedPlaybackMs(){
        if(player==null||!requestedPlay)return 0L;
        return Math.max(0L,(long)(player.getTotalBufferedDuration()/Math.max(.5f,playbackSpeed)));
    }
    boolean repairHasHeadroom(){
        int i=trackIndex();
        if(player==null||!requestedPlay||!player.isPlaying()||i<0||i+1>=tracks.size())return false;
        Track current=tracks.get(i),next=tracks.get(i+1);
        return next.file!=null&&current.end==next.start&&
            player.getTotalBufferedDuration()>=8000L*Math.max(1f,playbackSpeed);
    }
    boolean hasAudioKey(String key){
        if(key==null||key.isEmpty())return false;
        for(Track track:tracks)if(track.key.startsWith(key+":"))return true;
        return false;
    }
    /** Recover a prepared next item after Media3 entered ENDED before it was appended. */
    public boolean resumeEndedAt(int expectedStart){
        if(!requestedPlay||player==null||player.getPlaybackState()!=Player.STATE_ENDED)return false;
        int at=trackIndex();
        if(at<0||at>=tracks.size()||expectedStart<=tracks.get(at).start)return false;
        for(int i=0;i<tracks.size();i++){
            if(tracks.get(i).start!=expectedStart || i<=at)continue;
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("PLAYER","TRANSITION_RECOVERED from_ended start="+expectedStart);}
            player.seekTo(i,0);
            player.prepare();
            player.play();
            updateSession();notifyState();
            return true;
        }
        return false;
    }
    public boolean isAtEnd() {return player!=null&&player.getPlaybackState()==Player.STATE_ENDED&&player.getMediaItemCount()>0;}
    boolean stallRecoveryAllowed(){
        return requestedPlay&&player!=null&&!pausedForTelephone&&
            player.getPlaybackSuppressionReason()==Player.PLAYBACK_SUPPRESSION_REASON_NONE;
    }
    boolean restartStalledCachedTrack(String key){
        if(!stallRecoveryAllowed()||!key.equals(currentKey())||isAtEnd()||currentTrackFile()==null)return false;
        int index=trackIndex();long position=Math.max(0,player.getCurrentPosition());
        player.seekTo(index,position);player.prepare();player.play();updateSession();notifyState();return true;
    }
    public boolean playRequested() { return requestedPlay; }
    public boolean shouldStopAfterWord(int nextWord){
        return sleepChapterEndWord>=0 && nextWord>=sleepChapterEndWord;
    }
    public boolean finishSleepAtChapterEnd(int nextWord){
        if(!shouldStopAfterWord(nextWord))return false;
        sleepChapterEndWord=-1;getSharedPreferences("reader",0).edit().remove(PlaybackSleepCountdown.TTS_CHAPTER_KEY).apply();
        ReaderSleepNotice.publish(this,activeBookId);return true;
    }
    void setSleepRemainingMillis(long ms){sleepChapterEndWord=-1;getSharedPreferences("reader",0).edit().remove(PlaybackSleepCountdown.TTS_CHAPTER_KEY).apply();if(ttsSleepClock!=null)ttsSleepClock.setRemainingMillis(ms);notifyState();}
    public int trackIndex() { return player==null?-1:player.getCurrentMediaItemIndex(); }
    public int trackCount() { return tracks.size(); }
    public int currentStartWord() {
        int i=trackIndex();return i<0||i>=tracks.size()?-1:tracks.get(i).start;
    }
    public int currentEndWord() {
        int i=trackIndex();return i<0||i>=tracks.size()?-1:tracks.get(i).end;
    }
    public String playbackError() { return playbackError; }
    public float playbackSpeed() { return playbackSpeed; }
    public void setPlaybackSpeed(float value) {
        float oldSpeed=playbackSpeed;
        playbackSpeed = Math.max(0.5f, Math.min(5f, value));
        if(player!=null&&oldSpeed!=playbackSpeed)dropFuturePrepared();
        getSharedPreferences("reader",0).edit().putFloat("edge_playback_speed",playbackSpeed).apply();
        if (player != null) player.setPlaybackParameters(new PlaybackParameters(playbackSpeed));
        updateSession();
        notifyState();
    }
    /** Local and Edge TTS use one listening-time budget; audiobook is independent. */
    public void restoreSharedSleepTimer(){
        if(ttsSleepClock!=null)ttsSleepClock.reload();
        sleepChapterEndWord=getSharedPreferences("reader",0).getInt(PlaybackSleepCountdown.TTS_CHAPTER_KEY,-1);
    }
    public void setSleepChapterEnd(int endWord){
        if(ttsSleepClock!=null)ttsSleepClock.setMinutes(0);
        sleepChapterEndWord=endWord>0?endWord:-1;
        getSharedPreferences("reader",0).edit().putInt(PlaybackSleepCountdown.TTS_CHAPTER_KEY,sleepChapterEndWord).apply();
        notifyState();
    }
    public void setSleepMinutes(int minutes){
        sleepChapterEndWord=-1;
        getSharedPreferences("reader",0).edit().remove(PlaybackSleepCountdown.TTS_CHAPTER_KEY).apply();
        if(ttsSleepClock!=null)ttsSleepClock.setMinutes(minutes);
        notifyState();
    }
    public int sleepChapterEndWord(){return sleepChapterEndWord;}
    public long sleepRemainingMs() {
        return ttsSleepClock==null?0L:ttsSleepClock.remainingMillis();
    }
    private Track currentTrack(){int i=trackIndex();return i>=0&&i<tracks.size()?tracks.get(i):null;}
    public long positionMs() {
        if(player==null)return 0;long position=Math.max(0,player.getCurrentPosition());Track t=currentTrack();
        return t==null||t.prepared==null?position:EdgeReadestPolicy.sourceTime(position,t.prepared.trimStart,t.prepared.trimEnd);
    }
    private long mediaTime(Track t,long source){return t==null||t.prepared==null?Math.max(0,source):EdgeReadestPolicy.playbackTime(source,t.prepared.trimStart);}
    long preparedDurationMs(String key){for(Track t:tracks)if(t.key.equals(key)&&t.prepared!=null)return t.prepared.playDuration;return 0;}
    public long remainingMediaMs(){if(player==null)return 0;long duration=player.getDuration();return duration<0?0:Math.max(0,duration-player.getCurrentPosition());}
    private void releasePrepared(java.util.List<Track> removed){for(Track t:removed)if(t.prepared!=null){t.prepared.delete();t.prepared=null;}}
    private void resetMedia(){java.util.ArrayList<Track> old=new java.util.ArrayList<>(tracks);tracks.clear();player.stop();player.clearMediaItems();releasePrepared(old);EdgePcmMemory.clearUnused();}
    private void removeRange(int first,int end){if(first<0||end<=first||end>tracks.size())return;java.util.ArrayList<Track> old=new java.util.ArrayList<>(tracks.subList(first,end));tracks.subList(first,end).clear();player.removeMediaItems(first,end);lastIndex=player.getCurrentMediaItemIndex();releasePrepared(old);}
    private void prunePreparedHistory(){if(player==null)return;int cut=trackIndex()-1;if(cut<=0)return;boolean derived=false;for(int i=0;i<cut;i++)derived|=tracks.get(i).prepared!=null;if(derived)removeRange(0,cut);}
    private void dropFuturePrepared(){int first=-1;for(int i=Math.max(0,trackIndex()+1);i<tracks.size();i++)if(tracks.get(i).prepared!=null){if(first<0)first=i;tracks.get(i).prepared.retainForRetime();}if(first>=0)removeRange(first,tracks.size());}
    private void fallbackPrepared(int index,Track track){
        long source=positionMs();EdgeReadestAudio.Prepared old=track.prepared;track.prepared=null;
        player.replaceMediaItem(index,new MediaItem.Builder().setMediaId(track.key).setUri(android.net.Uri.fromFile(track.file)).setMimeType("audio/mpeg").build());
        player.seekTo(index,source);old.delete();playbackError="";player.prepare();if(requestedPlay)player.play();notifyState();
    }
    public long durationMs() {
        if (player==null) return 0;
        Track t=currentTrack();if(t!=null&&t.prepared!=null)return t.prepared.rawDuration;
        long value=player.getDuration();
        return value==androidx.media3.common.C.TIME_UNSET||value<0?0:value;
    }
    public File currentTrackFile(){int i=trackIndex();return i>=0&&i<tracks.size()?tracks.get(i).file:null;}
    public String currentKey() {
        int i=trackIndex();MediaItem item=player==null?null:player.getCurrentMediaItem();
        return i<0||i>=tracks.size()||item==null||!item.mediaId.equals(tracks.get(i).key)?"":tracks.get(i).key;
    }
    public void clearQueue() {
        rewindAfterUserPause=false;requestedPlay=false;requestedPlayAtMs=0;
        playbackError="";
        armedSeekKey="";armedSeekMs=0;
        // Preserve the shared sleep deadline while changing book or voice.
        resetMedia();
        lastIndex=-1;notifiedEndKey="";
        focus.release();
        if(!waitingForCommand)hideNotification();
        updateSession();
        notifyState();
    }
    /** Seek to a different sentence. Keep an active sleep timer unchanged. */
    public void clearTracksForSelection() {
        rewindAfterUserPause=false;requestedPlay=false;requestedPlayAtMs=0;
        playbackError="";
        armedSeekKey="";armedSeekMs=0;
        resetMedia();
        lastIndex=-1;notifiedEndKey="";
        focus.release();if(!waitingForCommand)hideNotification();updateSession();notifyState();
    }
    /** Arm a user-selected sentence BEFORE inserting a MediaItem. An MP3 that
     * arrives later must never start audibly at the beginning of its group. */
    public void armSelectedPosition(String key,long ms) {
        armedSeekKey=key==null?"":key;
        armedSeekMs=Math.max(0,ms);
        applyArmedPosition();
    }
    private void applyArmedPosition() {
        if(armedSeekKey.isEmpty())return;
        for(int i=0;i<tracks.size();i++)if(tracks.get(i).key.equals(armedSeekKey)){
            player.seekTo(i,mediaTime(tracks.get(i),armedSeekMs));
            armedSeekKey="";armedSeekMs=0;
            break;
        }
    }
    /** Remove an invalid clip from the playlist without clearing other MP3 files.
     * A currently audible clip is protected against deletion; caller can retry later.
     */
    public boolean evictCachedTrack(String key) {
        if (key == null) return false;
        for (int i = 0; i < tracks.size(); i++) {
            if (!tracks.get(i).key.equals(key)) continue;
            if (i == player.getCurrentMediaItemIndex() && player.isPlaying()) return false;
            if (i == player.getCurrentMediaItemIndex()){detachFailedCurrent();return true;}
            Track removed=tracks.remove(i);
            player.removeMediaItem(i);
            if(removed.prepared!=null)removed.prepared.delete();
            lastIndex = player.getCurrentMediaItemIndex();
            playbackError = "";
            updateSession();
            notifyState();
            return true;
        }
        return true;
    }

    /** First MP3 bytes are read directly by Media3 while WebSocket is still
     * generating. Completed bytes are independently committed to disk cache.
     * The live URI has no filesystem dependency and is never persisted.
     */
    public void appendLive(String key,int start,int end,EdgeLiveBuffer stream){
        if(key==null||stream==null)return;
        for(Track t:tracks)if(t.key.equals(key))return;
        int oldCount=tracks.size();
        int insertion=0;
        while(insertion<tracks.size()&&tracks.get(insertion).start<start)insertion++;
        Track track=new Track(key,start,end,null);
        track.live=stream;
        tracks.add(insertion,track);
        MediaItem item=new MediaItem.Builder().setMediaId(key)
            .setUri("edge-live://speech/"+start).setMimeType("audio/mpeg").build();
        ProgressiveMediaSource source=new ProgressiveMediaSource.Factory(
            new EdgeLiveDataSource.Factory(stream,key)).createMediaSource(item);
        player.addMediaSource(insertion,source);
        applyArmedPosition();
        if(oldCount==0)player.prepare();
        else if(insertion==oldCount && player.getPlaybackState()==Player.STATE_ENDED && requestedPlay){
            player.seekTo(insertion,0);player.prepare();
        }
        if(requestedPlay && player.getPlaybackState()!=Player.STATE_ENDED)player.play();
        updateSession();notifyState();
    }
    private void detachFailedCurrent(){
        // Removing the current MediaItem while the next is queued would start it
        // automatically, skipping words. Empty the playlist instead, retaining
        // explicit Play intent so the same fragment can be retried by the coordinator.
        resetMedia();lastIndex=-1;notifiedEndKey="";
        armedSeekKey="";armedSeekMs=0;playbackError="";notifyState();
    }
    /** Remove an aborted live item before another selection or an explicit retry. */
    public void evictFailedLive(String key){
        if(key==null)return;
        for(int i=0;i<tracks.size();i++){
            Track t=tracks.get(i);
            if(!key.equals(t.key))continue;
            if(t.live==null)return;
            t.live.fail(new java.io.IOException("Edge stream failed"));
            if(i==player.getCurrentMediaItemIndex()){detachFailedCurrent();return;}
            Track removed=tracks.remove(i);
            player.removeMediaItem(i);
            if(removed.prepared!=null)removed.prepared.delete();
            lastIndex=player.getCurrentMediaItemIndex();
            notifyState();
            return;
        }
    }
    /** Only called with fully assembled encoded audio files.
     * Use word-order insertion so a manually redownloaded clip returns to its original
     * position rather than being appended behind later, already downloaded clips.
     */
    public void appendReady(String key,int start,int end,File file) {
        appendPrepared(key,start,end,file,null);
    }
    void appendPrepared(String key,int start,int end,File file,EdgeReadestAudio.Prepared prepared) {
        if (key==null || file==null || EdgeTimingRepair.publishing(file) || !file.isFile()){if(prepared!=null)prepared.delete();return;}
        for (Track t:tracks) if (t.key.equals(key)){if(prepared!=null)prepared.delete();return;}
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("CACHE","cache_hit playable_mp3 start="+start+" end="+end+" bytes="+file.length());}
        int oldCount = tracks.size();
        Track t=new Track(key,start,end,file);t.prepared=prepared;
        int insertion = 0;
        while (insertion < tracks.size() && tracks.get(insertion).start < start) insertion++;
        tracks.add(insertion,t);
        EdgeAudioFormat format=EdgeAudioFormat.forFilename(file.getName());
        playbackError="";
        MediaItem.Builder itemBuilder=new MediaItem.Builder().setMediaId(key)
                .setUri(prepared==null?android.net.Uri.fromFile(file):android.net.Uri.parse("edge-pcm://speech/"+start));
        if(prepared!=null){itemBuilder.setMimeType("audio/wav");
            ProgressiveMediaSource source=new ProgressiveMediaSource.Factory(new EdgePcmDataSource.Factory(prepared.wave)).createMediaSource(itemBuilder.build());
            player.addMediaSource(insertion,source);
        }else{if(format!=null)itemBuilder.setMimeType(format.mime);player.addMediaItem(insertion,itemBuilder.build());}
        // Perform user-selected seek before prepare()/play(), including when
        // the requested MP3 was downloaded only after the tap.
        applyArmedPosition();
        if (oldCount==0) {
            player.prepare();
        } else if (insertion==oldCount && player.getPlaybackState()==Player.STATE_ENDED && requestedPlay) {
            player.seekTo(oldCount,0);
            player.prepare();
        }
        if (requestedPlay && !player.isPlaying() && player.getPlaybackState()!=Player.STATE_ENDED &&
                trackIndex()>=0 && trackIndex()<tracks.size())player.play();
        updateSession();
        notifyState();
    }
    /** Explicit Play is the only user action which requests audible sound. */
    private void pauseForTelephone(){
        if(!requestedPlay)return;
        pausedForTelephone=true;requestedPlay=false;requestedPlayAtMs=0;
        player.pause();updateNotification();updateSession();notifyState();
        // Keep focus registered so the call-end monitor can restore playback.
    }
    private long previewToken=0;
    private String previewBook="";
    /** Unlike a user Pause, preview does not arm sentence rewind. */
    long pauseForPreview(){
        if(!requestedPlay||player==null)return -1;
        long token=++previewToken;previewBook=activeBookId;rewindAfterUserPause=false;
        if(ttsSleepClock!=null)ttsSleepClock.freeze();
        requestedPlay=false;requestedPlayAtMs=0;player.pause();focus.release();
        updateNotification();updateSession();notifyState();return token;
    }
    void finishPreview(long token){
        if(token!=previewToken||requestedPlay||player==null||!previewBook.equals(activeBookId))return;
        rewindAfterUserPause=false;play();
    }
    public void play() {
        ++previewToken;
        if(!requestedPlay && rewindAfterUserPause){
            rewindAfterUserPause=false;
            if(resumeSelection!=null)resumeSelection.selectResumeSentence();
        }
        // A book switch may momentarily clear the previous queue. Establish
        // foreground before requesting focus even if the screen already closed.
        if(!requestedPlay){waitingForCommand=true;updateNotification();}
        waitingForCommand=false;handler.removeCallbacks(armTimeout);
        if (!focus.acquire()) { requestedPlay=false;hideNotification();stopSelf();notifyState();if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_LIFECYCLE","FOCUS_DENIED");return; }
        if(!requestedPlay)AudioModeCoordinator.pauseLocal(this);
        if(!requestedPlay)requestedPlayAtMs=android.os.SystemClock.elapsedRealtime();
        requestedPlay=true;
        if(activeBookId!=null&&!activeBookId.isEmpty())ChteicoStore.openAudio(this,activeBookId);
        if (player.getMediaItemCount()>0) {
            if (player.getPlaybackState()==Player.STATE_ENDED) {
                // At end of available cache wait for the downloader, NEVER replay last.
                if (player.getCurrentMediaItemIndex()>=player.getMediaItemCount()-1) {
                    updateNotification(); updateSession();notifyState();return;
                }
                player.seekToNextMediaItem();
            }
            if (player.getPlaybackState()==Player.STATE_IDLE ||
                    player.getPlaybackState()==Player.STATE_ENDED) player.prepare();
            player.play();
        }
        updateNotification();
        updateSession();
        notifyState();
    }
    public void pause() {
        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_LIFECYCLE","PLAYER_PAUSE requested="+requestedPlay);
        waitingForCommand=false;handler.removeCallbacks(armTimeout);
        ++previewToken;
        pausedForTelephone=false;
        if(requestedPlay){
            if(pauseSelection!=null)pauseSelection.run();
            rewindAfterUserPause=true;
        }
        if(ttsSleepClock!=null)ttsSleepClock.freeze();
        requestedPlay=false;requestedPlayAtMs=0;
        player.pause();
        focus.release();
        updateNotification();
        updateSession();
        notifyState();
    }
    public void stopAudio() {
        waitingForCommand=false;handler.removeCallbacks(armTimeout);
        ++previewToken;
        rewindAfterUserPause=false;
        if(ttsSleepClock!=null)ttsSleepClock.freeze();
        requestedPlay=false;requestedPlayAtMs=0;
        player.pause();
        if (player.getMediaItemCount()>0) player.seekTo(0);
        focus.release();
        hideNotification();stopSelf();
        updateSession();
        notifyState();
    }
    public void seekWithin(long positionMs) {
        if (player.getMediaItemCount()>0) player.seekTo(mediaTime(currentTrack(),positionMs));
        notifyState();
    }
    public void rewind10() { seekWithin(Math.max(0,positionMs()-10000)); }
    public void forward10() { seekWithin(Math.min(durationMs()>0?durationMs():Long.MAX_VALUE,positionMs()+10000)); }
    public void next() {
        if(sentenceNavigation!=null){sentenceNavigation.navigate(1);return;}
        int idx=trackIndex();
        if(idx+1<tracks.size()) player.seekTo(idx+1,0);
        notifyState();
    }
    public void previous() {
        if(sentenceNavigation!=null){sentenceNavigation.navigate(-1);return;}
        int idx=trackIndex();
        if(idx>0) player.seekTo(idx-1,0);
        else seekWithin(0);
        notifyState();
    }
    public void seekToTrack(String key,boolean playNow) {
        for(int i=0;i<tracks.size();i++) if(tracks.get(i).key.equals(key)) {
            player.seekTo(i,0);
            if (playNow) play(); else pause();
            notifyState();
            return;
        }
    }
    private void updateSession() {
        if(mediaSession==null||player==null)return;
        int state=isPlaying()?PlaybackState.STATE_PLAYING:
            requestedPlay?PlaybackState.STATE_BUFFERING:PlaybackState.STATE_PAUSED;
        long actions=PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_PLAY_PAUSE|
                PlaybackState.ACTION_STOP|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_SKIP_TO_PREVIOUS|
                PlaybackState.ACTION_SEEK_TO;
        String book=activeBookId.startsWith("edge:")?activeBookId.substring(5):activeBookId;
        android.content.SharedPreferences p=getSharedPreferences("reader",0);
        int totalWords=p.getInt("book_words:"+book,0);
        int currentWord=p.getInt("tts_word:"+book,p.getInt("index",0));
        int rate=Math.max(100,TtsWpm.get(this));
        long duration=totalWords>0?(long)totalWords*60000L/rate:0L;
        long position=totalWords>0?(long)Math.min(totalWords,Math.max(0,currentWord))*60000L/rate:Math.max(0,positionMs());
        android.media.MediaMetadata.Builder meta=new android.media.MediaMetadata.Builder()
            .putString(android.media.MediaMetadata.METADATA_KEY_TITLE,mediaTitle)
            .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST,mediaAuthor)
            .putLong(android.media.MediaMetadata.METADATA_KEY_DURATION,duration);
        if(playbackCover!=null)meta.putBitmap(android.media.MediaMetadata.METADATA_KEY_ART,playbackCover);
        mediaSession.setMetadata(meta.build());
        mediaSession.setPlaybackState(new PlaybackState.Builder().setActions(actions)
                .setState(state,position,isPlaying()?Math.max(0.5f,playbackSpeed):0f).build());
    }
    private Notification notification() {
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,ReaderActivity.class)
                .putExtra("reading_mode_override",3)
                .putExtra("book_uri",activeBookId.startsWith("edge:")?activeBookId.substring(5):activeBookId)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        PendingIntent toggle=PendingIntent.getService(this,1,new Intent(this,EdgePlaybackService.class)
                .setAction(ACTION_TOGGLE),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.MediaStyle style=new Notification.MediaStyle().setShowActionsInCompactView(0);
        if(mediaSession!=null)style.setMediaSession(mediaSession.getSessionToken());
        Notification.Builder builder=Build.VERSION.SDK_INT>=26?
                new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        return builder.setSmallIcon(R.drawable.ic_reader).setColor(Color.rgb(50,110,85))
                .setContentTitle(mediaTitle).setContentText(mediaAuthor.isEmpty()?"Озвучка":mediaAuthor)
                .setLargeIcon(playbackCover).setContentIntent(open)
                .setOnlyAlertOnce(true).setOngoing(requestedPlay||waitingForCommand)
                .addAction(requestedPlay||waitingForCommand?R.drawable.ic_pause:R.drawable.ic_play,
                    requestedPlay||waitingForCommand?"Пауза":"Play",toggle).setStyle(style).build();
    }
    private void updateNotification() {
        if (player==null)return;
        if(requestedPlay||waitingForCommand) {
            // Keep synthesis alive after the user backgrounds the app before the
            // first MP3 file arrives. This also exposes a buffering Pause button.
            try {startForeground(NOTIFY,notification());notificationShowing=true;}
            catch(Exception e) {if(ReaderDiagnosticLog.enabled()){android.util.Log.w("Edge-Player","Foreground playback notification",e);ReaderDiagnosticLog.event("EDGE_LIFECYCLE","FOREGROUND_FAILED "+e.getClass().getSimpleName());}}
        } else if(notificationShowing) {
            ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(NOTIFY,notification());
        }
    }
    private void hideNotification() {
        if(notificationShowing) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            notificationShowing=false;
        }
    }
    private void notifyState(){for(Listener listener:new ArrayList<>(listeners))listener.onPlaybackStateChanged();}
    @Override public void onDestroy() {
        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_LIFECYCLE","PLAYER_DESTROY requested="+requestedPlay);
        handler.removeCallbacks(armTimeout);handler.removeCallbacks(chteicoAudioTick);
        try {unregisterReceiver(noisy);}catch(Exception ignored){}
        try {unregisterReceiver(exclusiveSource);}catch(Exception ignored){}
        handler.removeCallbacks(sleepRunnable);
        if(ttsSleepClock!=null)ttsSleepClock.freeze();
        focus.release();
        hideNotification();
        if(mediaSession!=null){mediaSession.setActive(false);mediaSession.release();mediaSession=null;}
        if(player!=null){player.release();player=null;}
        releasePrepared(tracks);tracks.clear();EdgePcmMemory.clearUnused();
        AudioEqualizer.release();
        super.onDestroy();
    }
}
