package ru.reader.rsvp;

import android.app.*;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.text.style.*;
import android.view.*;
import android.widget.*;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.*;

/** Four modes, one ReaderActivity and a single global word index. */
public class ReaderActivity extends NavigationActivity {
    private static final int NORMAL=0,RSVP=1,CURSOR=2,TTS=3,NO_COLOR=0;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private LinearLayout root,speedPanel,controls,toolbar,toolbarStack,toolbarWpm,modeRow,readingFrame;
    private View toolbarSpacer;
    private TextView toolbarBookName,toolbarChapterName;
    private final ReaderImageGallery imageGallery=new ReaderImageGallery(this);
    private final ReaderInlineImageView.Loader illustrationLoader=new ReaderInlineImageView.Loader();
    private ReaderBookImages.Result inlineImages;
    private final Map<Integer,List<ReaderBookImages.Image>> imagesBeforeChunk=new HashMap<>(),imagesAfterChunk=new HashMap<>();
    private String lastAppliedFont="";
    private FrameLayout bottomBar;
    private LinearLayout contentsAction;
    private ImageButton contentsIcon;
    private LinearLayout bookHeader;
    private ImageView bookCover;
    private String bookCoverFingerprint="";
    private boolean coverLoadFinished,coverFallbackPending;
    private ReaderBookImages.Placement headerCoverPlacement;
    private boolean rsvpChromeShown=true;
    private BookChapterIndex chapters=BookChapterIndex.empty();
    private BookChapterIndex actualChapters=BookChapterIndex.empty();
    private UnifiedBookSession bookSession;
    private final SentenceIndex emptySentences=SentenceIndex.fromText("");
    private SentenceIndex sentences(){return bookSession==null?emptySentences:bookSession.sentenceIndex();}
    private View openingOverlay;
    private boolean shellAwaitingBook;
    private int appearanceRevision;
    private int modeRequestSerial;
    private int pendingTtsWord=-1;
    private boolean resetWebSpeechOnBind=false;
    private String cachedTimingKey="",lastTtsError="";
    private int lastLoggedHighlight=-1;
    private int cachedTimingRevision=Integer.MIN_VALUE;
    private long highlightDurationMs=-1L;
    private boolean initialSpeechCatchUp;
    private java.util.List<EdgeWordTimings.Word> cachedTimingWords=java.util.Collections.emptyList();
    private String timingLoadingKey="",lastMissingTimingKey="";
    private EdgeWordTimings.TimingRead cachedTimingAssessment;
    private EdgeSpeechTextTransform.Result cachedTimingSpeech;
    private boolean cachedTimingRepairChecked;
    private long lastTimingRepairProbe;
    private long cachedTimingSidecarLength=-1L,cachedTimingSidecarModified=-1L;
    private long nextTimingProbeAt, timingProbeSerial,lastSlowTtsTick;
    private java.io.File cachedTimingFile,probeTimingFile;
    private String probeTimingKey="";
    private int probeTimingRevision=Integer.MIN_VALUE;
    private final java.util.concurrent.ExecutorService timingReader=java.util.concurrent.Executors.newSingleThreadExecutor();
    private boolean toolbarExpanded=true;
    private boolean hidePlayOnScroll,hideSleepOnScroll,scrollControlsHidden;
    private FrameLayout sceneRoot,floatingPlayButton,rsvpPlayFrame;
    private TextView bookTitle;
    private ImageView floatingPlayIcon;
    private FrameLayout rsvpPane;
    private CountdownRingView countdownRing;
    private boolean waitingForStart=false;
    private boolean delayRsvpEnabled=false,delayCursorEnabled=false;
    private int delayRsvpSeconds=2,delayCursorSeconds=2;
    private float normalRsvpCenterOnScreen=-1f;
    private ReaderPageList textList;
    private ImageButton toolbarViewAction;
    private boolean viewPages,preferredPages,pageAnimation=true;
    private boolean preferredFullscreen,fullscreenPagesActive,fullscreenPanelsShown;
    private int pageEffect=ReaderPageMath.REVEAL;
    private LinearLayoutManager layoutManager;
    private ChunkAdapter chunkAdapter;
    private ReaderTtsScrollController ttsScrollController;
    private ImageButton cursorScrollAction;
    private boolean cursorAutoScroll=true;
    private int[] cursorPauses={60,50,120,150};
    private long cursorTickDue=0L;
    private int activePortion(){return mode==CURSOR?1:portion;}
    private void scheduleReadingTick(boolean reset){
        long delay=delayForPortion(index,Math.min(activePortion(),words.length-index));
        if(mode==CURSOR){cursorTickDue=CursorReadingPolicy.nextDue(SystemClock.uptimeMillis(),cursorTickDue,delay,reset);handler.postAtTime(ticker,cursorTickDue);}
        else handler.postDelayed(ticker,delay);
    }
    private TextView wordView,progressView,speedView;
    private ImageView playIcon,selectWordButton,modeIcon;
    private ImageButton toolbarModeAction,toolbarEngineAction,toolbarVoiceAction,toolbarThemeAction;
    private FrameLayout toolbarEngineContainer;
    private ImageView toolbarEngineBadge;
    private boolean rsvpScrollWords=false;
    private boolean resumeEdgeAfterFolderPick=false;
    private boolean ttsLocal=true,ttsBoundPlayer=false,ttsBoundStream=false,ttsPendingPlay=false;
    private EdgePlaybackService ttsPlayer;
    private EdgeStreamingService ttsStreamer;
    // A manual scroll suspends follow until one of the three explicit return actions.
    private boolean followSuspended=false,readerWasPaused=false;
    // One foreground catch-up, bound to the current viewport navigation epoch.
    // Do not turn a background gap into hundreds of smooth-scroll frames.
    private long resumeTtsFollowEpoch=-1L;
    private boolean foregroundSpeechSync=false;
    private TaggedWork nextTextWork; private long nextTextRequest;
    private int lineSpacingPercent=50;
    private TextView ttsFloatingCaption;
    private boolean lastRenderedTtsPlayState=false;
    private boolean playStateRendered=false;
    private String lastCaptionText="";
    private TextView toolbarSleepValue;
    private View toolbarSleepAction;
    private PlaybackSleepCountdown readerSleepClock;
    private View sleepNotice,liveLoading;
    private final Runnable readerSleepTick=new Runnable(){@Override public void run(){
        if(readerWasPaused||isDestroyed()||isFinishing())return;
        syncReaderSleep();updateSleepTimerBadge();
        if(ReaderSleepNotice.consume(ReaderActivity.this,docUri))showSleepNotice();
        handler.postDelayed(this,1000L);
    }};
    private void startReaderSleepUi(){if(readerSleepClock==null)readerSleepClock=new PlaybackSleepCountdown(this,PlaybackSleepCountdown.READER_KEY);handler.removeCallbacks(readerSleepTick);handler.post(readerSleepTick);}
    private void syncReaderSleep(){
        if(readerSleepClock==null||mode==TTS)return;
        boolean reading=!readerWasPaused&&!translationOpening&&(liveTranslation==null||!liveTranslation.waitingForFirstText())&&words.length>0&&(mode==NORMAL||playing&&!waitingForStart);
        if(readerSleepClock.tick(reading)){if(mode!=NORMAL){stop();saveLight(true);}ReaderSleepNotice.publish(this,docUri);}
    }
    private void showSleepNotice(){
        if(sceneRoot==null)return;if(sleepNotice!=null&&sleepNotice.getParent() instanceof ViewGroup)((ViewGroup)sleepNotice.getParent()).removeView(sleepNotice);
        LinearLayout notice=column();notice.setGravity(Gravity.CENTER);notice.setPadding(dp(20),dp(18),dp(20),dp(18));notice.setBackground(shape(buttonBg(),16));notice.setElevation(dp(14));notice.setClickable(true);
        ImageView symbol=new ImageView(this);symbol.setImageResource(R.drawable.ic_sleep_timer);symbol.setColorFilter(contrast(buttonBg()));notice.addView(symbol,new LinearLayout.LayoutParams(dp(34),dp(34)));
        TextView heading=text("Время чтения закончилось",19);heading.setTextColor(contrast(buttonBg()));heading.setGravity(Gravity.CENTER);notice.addView(heading);
        if(mode!=NORMAL){TextView detail=text(mode==TTS?"Озвучивание остановлено":mode==CURSOR?"Курсор остановлен":"Скорочтение остановлено",14);detail.setTextColor(contrast(buttonBg()));detail.setGravity(Gravity.CENTER);notice.addView(detail);}
        TextView close=text("Закрыть",16);close.setTextColor(contrast(buttonBg()));close.setGravity(Gravity.CENTER);close.setPadding(dp(8),dp(12),dp(8),0);notice.addView(close,new LinearLayout.LayoutParams(-1,-2));
        close.setOnClickListener(v->{if(notice.getParent() instanceof ViewGroup)((ViewGroup)notice.getParent()).removeView(notice);sleepNotice=null;});
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER);lp.leftMargin=dp(24);lp.rightMargin=dp(24);sceneRoot.addView(notice,lp);sleepNotice=notice;
    }
    private void applyEffectivePages(){
        viewPages=ReaderPageMath.effectivePages(preferredPages,mode);
        if(textList!=null){textList.appearance(bg,pageEffect);textList.configure(viewPages,pageAnimation);}
    }
    private boolean cursorFollows(){return viewPages||cursorAutoScroll;}

    private long launchStartedAt=0L;
    private long initialDrawElapsed=0L;
    private long edgePlayerBindStartedAt=0L,edgeStreamBindStartedAt=0L;
    private boolean ttsTickQueued=false;
    private long ttsTickDueAt=0L;
    private boolean localStateReceiverRegistered=false;
    private final BroadcastReceiver localStateReceiver=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            // A backup session can stop while Edge remains the preferred mode.
            // This must update the actual-engine badge, even when ttsLocal is false.
            if(mode==TTS)scheduleTtsUi();
        }
    };
    private long navigationEpoch=0L;
    // Any explicit navigation/selection invalidates posted auto-follow scrolls.
    private long viewportNavigationEpoch=0L;
    private final ReaderPositionController positionController=new ReaderPositionController();
    private boolean initialPositionPending;
    private long initialPositionDeadline;
    private final ReaderSpeechPositionGuard speechPosition=new ReaderSpeechPositionGuard();
    private long observedStreamSelectionSerial=-1L;
    private long lastIgnoredEpoch=-1L;

    private final EdgeStreamingService.Observer ttsStreamObserver=()->{if(ReaderActivity.this.mode==TTS)scheduleTtsUi();};
    private final EdgePlaybackService.Listener ttsPlayerListener=new EdgePlaybackService.Listener(){
        @Override public void onTrackChanged(int start,int end,String key,boolean completed){if(mode==TTS)scheduleTtsUi();}
        @Override public void onPlaybackStateChanged(){if(mode==TTS)scheduleTtsUi();}
    };
    private final ServiceConnection ttsPlayerConnection=new ServiceConnection(){
        @Override public void onServiceConnected(ComponentName name,IBinder binder){
            if(mode!=TTS||ttsLocal)return;
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("READER_STARTUP","edge_player_bind_ms="+(SystemClock.elapsedRealtime()-launchStartedAt)
                +" bind_wait_ms="+Math.max(0,SystemClock.elapsedRealtime()-edgePlayerBindStartedAt));}
            ttsPlayer=((EdgePlaybackService.LocalBinder)binder).getService();
            ttsPlayer.prepareBook("edge:"+docUri);ttsPlayer.restoreSharedSleepTimer();
            ttsPlayer.setAutoContinue(true);ttsPlayer.setPlaybackSpeed(Math.min(5f,TtsWpm.rate(ReaderActivity.this)));
            ttsPlayer.addListener(ttsPlayerListener);
            if(initialSpeechCatchUp&&ttsPlayer.currentStartWord()>=0&&("edge:"+docUri).equals(ttsPlayer.currentBookId()))
                resumeTtsFollowEpoch=viewportNavigationEpoch;
            if(ttsPendingPlay&&ttsStreamer!=null){
                ttsPendingPlay=false;ttsStreamer.activatePreparedBook();
                ttsPlayer.play();ttsStreamer.ensurePlaySelection();
            }
            refreshTtsPosition();
        }
        @Override public void onServiceDisconnected(ComponentName name){ttsPlayer=null;}
    };
    private final ServiceConnection ttsStreamConnection=new ServiceConnection(){
        @Override public void onServiceConnected(ComponentName name,IBinder binder){
            if(mode!=TTS||ttsLocal)return;
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("READER_STARTUP","edge_stream_bind_ms="+(SystemClock.elapsedRealtime()-launchStartedAt)
                +" bind_wait_ms="+Math.max(0,SystemClock.elapsedRealtime()-edgeStreamBindStartedAt));}
            ttsStreamer=((EdgeStreamingService.LocalBinder)binder).getService();
            ttsStreamer.openBook(docUri,index);ttsStreamer.addObserver(ttsStreamObserver);
            // Binding and entering TTS are not manual sentence jumps.
            if(resetWebSpeechOnBind){resetWebSpeechOnBind=false;ttsStreamer.resetWebOpening(docUri);}
            else if(pendingTtsWord>=0)ttsStreamer.setAnchor(pendingTtsWord,true);
            else if(!ttsStreamer.hasPendingBook()&&ttsPlayer!=null&&ttsPlayer.playRequested()&&("edge:"+docUri).equals(ttsPlayer.currentBookId())){
                resumeTtsFollowEpoch=viewportNavigationEpoch;
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_SCROLL","FOREGROUND_CATCH_UP_ARMED recreated=true word="+index);}
            }else ttsStreamer.setAnchor(index,false);
            ttsStreamer.setActive(true);
            observedStreamSelectionSerial=ttsStreamer.selectionSerial();
            if(ttsPendingPlay&&ttsPlayer!=null){
                ttsPendingPlay=false;ttsStreamer.activatePreparedBook();
                ttsPlayer.play();ttsStreamer.ensurePlaySelection();
            }
        }
        @Override public void onServiceDisconnected(ComponentName name){ttsStreamer=null;}
    };
    private FocusLinesView focusLines;
    private ReadingWordMap map=ReadingWordMap.parse("");
    // Annotation data is loaded once with the book and never re-parses its HTML.
    private java.util.List<ReaderAnnotationsStore.Annotation> annotations=java.util.Collections.emptyList();
    private ReaderAnnotationsStore annotationStore;
    private java.util.List<ReaderBookmarks.Item> bookmarkItems=java.util.Collections.emptyList();
    private ReaderSelectionController selectionHandles;
    private boolean selectionDragging,selectionMenuAfterScroll;
    private PopupWindow selectionPopup;
    private int selectionFrom=-1,selectionTo=-1; // inclusive word indexes
    private int selectedCharFrom=-1,selectedCharTo=-1; // exact UTF-16 book-wide range
    // Selection is entirely owned by the reader. No platform selection spans or ActionMode.
    private long annotationPaintVersion=1L;
    private long focusedNoteId;

    private BookChunkIndex chunks;
    private String body="",title="",author="",docUri="";
    private String[] words=new String[0];
    private int viewportWord=-1; // Browsing position; NEVER a playback/reading seek.
    private boolean manualViewportMovement=false;
    private int index=0,wpm=350,portion=1,size=34,bg=0xfff3e7d5,fg=0xff30221e,font=0,mode=RSVP;
    private int focusColor=0xffed3030,lineColor=0xff915439,linePosition=50;
    private int cursorBackground=0xff96583f,cursorText=NO_COLOR,cursorScale=100;
    private RsvpAppearance rsvpAppearance;
    private int panelAtDraw;
    private int normalSelectText=0xff915439,normalSelectScale=110,buttonColor=NO_COLOR,accentButtonColor=NO_COLOR;
    private int sentenceHighlightColor=0xffedca43,sentenceHighlightOpacity=50;
    private int ttsWordHighlightColor=0xffffda00,ttsWordHighlightOpacity=100;
    private boolean ttsWordHighlightEnabled=true;
    private int pausePunctuationPercent=60,pauseLongPercent=50,pauseSentencePercent=120,pauseParagraphPercent=150;
    private boolean focusPoint=true,focusLinesEnabled=true,playing=false,selecting=false,selectedWordActive=false;
    private boolean userScrolling=false,restoringScroll=false;
    // The full-screen page preference is independent of temporary control visibility.
    private boolean normalChromeVisible=false;
    private final Runnable ttsUiTick=new Runnable(){@Override public void run(){
        long scheduledAt=ttsTickDueAt;
        ttsTickQueued=false;ttsTickDueAt=0L;
        if(mode!=TTS||readerWasPaused)return;
        long lateMs=scheduledAt>0L?Math.max(0L,SystemClock.uptimeMillis()-scheduledAt):0L;
        long refreshStarted=ReaderDiagnosticLog.detailedTts()?SystemClock.elapsedRealtime():0L;
        refreshTtsPosition();
        long refreshElapsed=refreshStarted>0?SystemClock.elapsedRealtime()-refreshStarted:0L;
        if(ReaderDiagnosticLog.detailedTts()&&(refreshElapsed>=24L||lateMs>=32L)&&refreshStarted-lastSlowTtsTick>=1000L){
            lastSlowTtsTick=refreshStarted;{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL","SLOW_UI_TICK elapsed_ms="+refreshElapsed+" late_ms="+lateMs);}
        }
        long next=ttsCurrentlyPlaying()?wordBoundaryRefreshDelay():(sleepTimerActive()?15000L:-1L);
        if(next>0)queueTtsUi(next);
    }};
    /** Poll near the next WordBoundary rather than skipping short words on a 180ms timer.
     * Never change the audio clock or its position: visual refresh is read-only. */
    private long wordBoundaryRefreshDelay(){
        if(ttsLocal||backupTtsForThisBook()||ttsPlayer==null||ttsStreamer==null)return 20L;
        EdgeStreamingService.Clip clip=ttsStreamer.currentClip();
        if(clip==null)return 95L;
        java.util.List<EdgeWordTimings.Word> wordsForClip=
            (clip.key+":"+clip.start).equals(cachedTimingKey)&&!cachedTimingWords.isEmpty()
            ?cachedTimingWords:ttsStreamer.liveWords(clip);
        long at=ttsPlayer.positionMs();
        int low=0,high=wordsForClip.size();
        while(low<high){int mid=(low+high)>>>1;
            if(wordsForClip.get(mid).startMs<=at)low=mid+1;else high=mid;
        }
        long next=low<wordsForClip.size()?wordsForClip.get(low).startMs:-1L;
        return WordBoundaryRefresh.nextDelayMs(at,next,ttsPlayer.playbackSpeed());
    }
    private void queueTtsUi(long delay){
        if(mode!=TTS||readerWasPaused)return;
        long due=SystemClock.uptimeMillis()+delay;
        if(ttsTickQueued){
            // A Play, track-change or manual navigation must pre-empt a pending
            // 15-second pause/badge refresh. Never let an old timer starve UI.
            if(ttsTickDueAt<=due)return;
            handler.removeCallbacks(ttsUiTick);
        }
        ttsTickQueued=true;ttsTickDueAt=due;handler.postDelayed(ttsUiTick,delay);
    }
    private void scheduleTtsUi(){queueTtsUi(0L);}
    private void cancelTtsUi(){handler.removeCallbacks(ttsUiTick);ttsTickQueued=false;ttsTickDueAt=0L;}
    private int swipeStartIndex=0,lastHighlightedChunk=-1;
    private float swipeStartY;
    private int scrollWordAccumulator=0;
    private long lastLightSave=0;
    private long chteicoLastInteraction=0;
    private long chteicoReadingSeconds=0;
    private int chteicoInitialIndex=0,chteicoLastWordIndex=0;
    private int chteicoPendingWords=0;
    private long chteicoLastNormalCredit=0;
    private int fishingChapter=-1,fishingChapterSeconds=0,fishingChapterStartWord=-1;
    private int fishingTtsChapter=-1,fishingTtsStartWord=-1;
    private long fishingTtsTime=0,fishingTtsAccumulatedMs=0;


    private boolean chteicoResumed=false;
    private final Runnable chteicoReadTick=new Runnable(){@Override public void run(){
        if(!chteicoResumed||liveTranslation!=null||translationOpening)return;
        long now=SystemClock.elapsedRealtime();
        if(words.length>0 && !docUri.isEmpty() && (playing && !waitingForStart || now-chteicoLastInteraction<65000)){
            if(mode!=TTS)ChteicoStore.tickReading(ReaderActivity.this,mode,10);
            flushChteicoWords();
            chteicoLastWordIndex=index;
            chteicoReadingSeconds+=10;
            int visibleWord=mode==NORMAL&&viewportWord>=0?viewportWord:index;
            int readingChapter=chapterForWord(visibleWord);
            if(readingChapter>=0){
                if(fishingChapter<0){fishingChapter=readingChapter;fishingChapterStartWord=visibleWord;}
                else if(readingChapter!=fishingChapter){
                    if(fishingChapterSeconds>=30 && Math.abs(visibleWord-fishingChapterStartWord)>=25){
                        if(mode==TTS)ChteicoStore.awardAudioChapter(ReaderActivity.this,docUri,fishingChapter);
                        else ChteicoStore.awardReadChapter(ReaderActivity.this,docUri,fishingChapter);
                    }
                    fishingChapter=readingChapter;fishingChapterSeconds=0;fishingChapterStartWord=visibleWord;
                }else fishingChapterSeconds+=10;
            }
        }
        handler.postDelayed(this,10000);
    }};
    private final Runnable beginDelayedReading=new Runnable(){@Override public void run(){
        if(!playing||!waitingForStart)return;
        waitingForStart=false;removeCountdownRing();syncReaderSleep();
        handler.removeCallbacks(ticker);
        scheduleReadingTick(true);
    }};
    private final Runnable ticker=new Runnable(){@Override public void run(){
        if(!playing||words.length==0)return;
        int count=Math.min(activePortion(),words.length-index);
        if(mode==RSVP||mode==CURSOR)chteicoPendingWords+=Math.max(0,count);
        if(index+count>=words.length){
            if(ChteicoStore.completeBook(ReaderActivity.this,docUri))ChteicoNotifications.milestone(ReaderActivity.this,"Книга завершена!","Чтейцо радуется вашему достижению.");
            stop();save();return;
        }
        int previous=index;
        index+=count;
        if(mode==RSVP)updateWord();
        refreshHighlight(previous); // The paused RSVP word must never lose its highlight.
        if(mode==CURSOR&&!followSuspended)ensureWordVisible(false);
        updateProgress();saveLight(false);
        scheduleReadingTick(false);
    }};

    @Override public void onCreate(Bundle state){super.onCreate(state);
        launchStartedAt=ReaderDiagnosticLog.diagnosticTime();
        prefs=getSharedPreferences("reader",MODE_PRIVATE);readPreferences();
        if(state!=null){getIntent().putExtra("reset",false);getIntent().removeExtra("word_index");
            restoreLiveAt=state.getInt("live_translation_at",-1);restoreLiveMode=state.getInt("live_translation_mode",NORMAL);restoreLiveWhole=state.getBoolean("live_translation_whole",false);
            String restored=state.getString("reader_document","");if(!restored.isEmpty())getIntent().putExtra("book_uri",restored);
        }
        docUri=getIntent().getStringExtra("book_uri");
        if(docUri==null||docUri.isEmpty())docUri=prefs.getString("uri","");
        index=WebPageImporter.source(this,docUri).isEmpty()?prefs.getInt("index",0):0;
        index=UnifiedReadingProgress.read(prefs,docUri,prefs.getInt("position:"+docUri,index));
        // The speech cursor is restored only after any explicit mode override.
        if(getIntent().getBooleanExtra("reset",false))index=0;
        int requestedMode=getIntent().getIntExtra("reading_mode_override",-1);
        if(requestedMode>=0&&requestedMode<=TTS){mode=requestedMode;
            prefs.edit().putInt("reading_mode",requestedMode).apply();}
        // All reading engines restore one canonical book position.
        if(mode==TTS&&!getIntent().getBooleanExtra("reset",false))
            index=UnifiedReadingProgress.read(prefs,docUri,index);
        if(getIntent().hasExtra("tts_mode_local")){
            ttsLocal=getIntent().getBooleanExtra("tts_mode_local",ttsLocal);
            prefs.edit().putBoolean("tts_last_local",ttsLocal).apply();
        }
        if(!getIntent().getBooleanExtra("reset",false)&&getIntent().hasExtra("word_index"))
            index=Math.max(0,getIntent().getIntExtra("word_index",index));
        // A manually browsed viewport is only meaningful while this Activity is alive.
        // After reopening the book, the canonical saved reading/TTS word wins.
        viewportWord=-1;followSuspended=false;
        if(!docUri.isEmpty())prefs.edit().remove("viewport:"+docUri).apply();
        applyEffectivePages();
        long drawStarted=ReaderDiagnosticLog.diagnosticTime();
        if(!docUri.isEmpty())title=BookTitleStore.title(this,BookTitleStore.TEXT,docUri,prefs.getString("book_title:"+docUri,""));
        draw();
        initialDrawElapsed=ReaderDiagnosticLog.enabled()?SystemClock.elapsedRealtime()-drawStarted:0L;
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("READER_STARTUP","create_ms="+(SystemClock.elapsedRealtime()-launchStartedAt)+" first_ui_ms="+initialDrawElapsed);}
        if(!docUri.isEmpty())load(Uri.parse(docUri),getIntent().getBooleanExtra("reset",false));
    }
    private void readPreferences(){
        preferredFullscreen=prefs.getBoolean(ReaderFullscreen.ENABLED,false);
        hidePlayOnScroll=prefs.getBoolean(ReaderScrollControls.HIDE_PLAY,false);
        hideSleepOnScroll=prefs.getBoolean(ReaderScrollControls.HIDE_SLEEP,false);
        preferredPages=prefs.getBoolean(ReaderPageMath.MODE,false);pageAnimation=prefs.getBoolean(ReaderPageMath.ANIMATE,true);pageEffect=ReaderPageMath.effect(prefs.getInt(ReaderPageMath.EFFECT,ReaderPageMath.REVEAL));
        wpm=prefs.getInt("wpm",350);portion=ReadingWordMap.portion(prefs.getInt("rsvp_portion",1));
        lineSpacingPercent=ReaderTypography.clampSpacing(prefs.getInt("reading_line_spacing_percent",50));
        size=prefs.getInt("size",34);bg=prefs.getInt("bg",0xfff3e7d5);fg=prefs.getInt("fg",0xff30221e);font=prefs.getInt("font",0);
        mode=prefs.getInt("reading_mode",prefs.getBoolean("rsvp",true)?RSVP:NORMAL);mode=Math.max(0,Math.min(3,mode));viewPages=ReaderPageMath.effectivePages(preferredPages,mode);
        rsvpScrollWords=prefs.getBoolean("rsvp_scroll_words",false);
        ttsLocal=prefs.getBoolean("tts_last_local",true);
        focusPoint=prefs.getBoolean("rsvp_focus_point",true);focusLinesEnabled=prefs.getBoolean("rsvp_focus_lines",true);
        focusColor=prefs.getInt("rsvp_focus_color",0xffed3030);lineColor=prefs.getInt("rsvp_line_color",0xff915439);
        linePosition=Math.max(0,Math.min(100,prefs.getInt("rsvp_line_position",50)));
        cursorAutoScroll=prefs.getBoolean(CursorReadingPolicy.AUTO,true);cursorPauses=CursorReadingPolicy.pauses(prefs);
        cursorBackground=prefs.getInt("cursor_background",0xff96583f);cursorText=prefs.getInt("cursor_text",NO_COLOR);
        cursorScale=Math.max(100,Math.min(180,prefs.getInt("cursor_scale",100)));
        sentenceHighlightColor=prefs.getInt("sentence_highlight_color",0xffedca43);
        sentenceHighlightOpacity=Math.max(0,Math.min(100,prefs.getInt("sentence_highlight_opacity",50)));
        ttsWordHighlightColor=prefs.getInt("tts_word_highlight_color",0xffffda00);
        ttsWordHighlightOpacity=Math.max(0,Math.min(100,prefs.getInt("tts_word_highlight_opacity",100)));
        ttsWordHighlightEnabled=prefs.getBoolean("tts_word_highlight_enabled",true);
        rsvpAppearance=new RsvpAppearance(prefs);
        normalSelectText=prefs.getInt("normal_select_text",0xff915439);
        normalSelectScale=Math.max(100,Math.min(180,prefs.getInt("normal_select_scale",110)));
        buttonColor=prefs.getInt("button_color",NO_COLOR);accentButtonColor=prefs.getInt("button_accent_color",NO_COLOR);

        delayRsvpEnabled=prefs.getBoolean("reading_start_delay_rsvp_enabled",false);
        delayCursorEnabled=prefs.getBoolean("reading_start_delay_cursor_enabled",false);
        delayRsvpSeconds=Math.max(1,Math.min(10,prefs.getInt("reading_start_delay_rsvp_seconds",2)));
        delayCursorSeconds=Math.max(1,Math.min(10,prefs.getInt("reading_start_delay_cursor_seconds",2)));
        pausePunctuationPercent=Math.max(0,Math.min(300,prefs.getInt("pausePunctuationPercent",60)));
        pauseLongPercent=Math.max(0,Math.min(300,prefs.getInt("pauseLongPercent",50)));
        pauseSentencePercent=Math.max(0,Math.min(400,prefs.getInt("pauseSentencePercent",120)));
        pauseParagraphPercent=Math.max(0,Math.min(400,prefs.getInt("pauseParagraphPercent",150)));
    }
    private int dp(int value){return (int)(getResources().getDisplayMetrics().density*value+.5f);}
    private Typeface type(){return ReaderFontLibrary.selected(this,prefs);}
    private int panelColor(){return prefs.getInt("panel_color",ReadingThemeCycle.isDark(bg)?0xff303238:0xfffff9f0);}
    private int buttonBg(){return buttonColor==NO_COLOR?panelColor():buttonColor;}
    private int accent(){return ReaderButtonColors.accent(this,0xffa26949);}
    private int contrast(int value){return Color.red(value)*0.299+Color.green(value)*0.587+Color.blue(value)*0.114<140?Color.WHITE:0xff30221e;}
    private GradientDrawable shape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private TextView text(String s,int sp){TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(fg);return t;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(1);return l;}
    private void add(LinearLayout parent,View child){parent.addView(child,new LinearLayout.LayoutParams(-1,-2));}
    private ImageButton icon(int id,View.OnClickListener click){
        ImageButton b=new ImageButton(this);b.setImageResource(id);b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setPadding(dp(10),dp(10),dp(10),dp(10));b.setBackground(shape(buttonBg(),12));
        b.setColorFilter(contrast(buttonBg()));b.setOnClickListener(click);return b;
    }
    private void cycleReadingTheme(){
        ReadingThemeCycle.next(prefs);
        bg=prefs.getInt("bg",bg);fg=prefs.getInt("fg",fg);
        applyReaderAppearance();
        saveLight(true);
    }
    private void applyReaderAppearance(){
        if(translationOpening)return;
        if(textList!=null)textList.appearance(bg,pageEffect);
        if(root==null||readingFrame==null||words.length==0){if(!shellAwaitingBook)draw();return;}
        appearanceRevision++;annotationPaintVersion++;
        accentAtDraw=UiColorScheme.accent(this);panelAtDraw=panelColor();lastAppliedFont=ReaderFontLibrary.appearanceKey(this,prefs);
        int first=layoutManager==null?-1:layoutManager.findFirstVisibleItemPosition();
        View firstView=layoutManager==null||first<0?null:layoutManager.findViewByPosition(first);int offset=firstView==null?0:firstView.getTop();
        int pageWord=-1;
        if(viewPages&&first>0&&liveTranslation==null&&textList!=null&&textList.getVisibility()==View.VISIBLE){
            pageWord=followSuspended||mode==NORMAL?visiblePageWord():index;
        }
        root.setBackgroundColor(bg);readingFrame.setBackgroundColor(bg);
        int opaque=bg|0xff000000;
        toolbarStack.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{opaque,(bg&0x00ffffff)|0xb0000000,bg&0x00ffffff}));
        for(int i=0;i<toolbar.getChildCount();i++){View v=toolbar.getChildAt(i);
            if(v instanceof ImageButton&&v!=toolbarThemeAction){v.setBackground(shape(buttonBg(),12));((ImageButton)v).setColorFilter(contrast(buttonBg()));}}
        updateReaderViewIcon();
        toolbarThemeAction.setBackground(shape(buttonBg(),12));toolbarThemeAction.setImageDrawable(ReadingThemeCycle.drawable(this,prefs));toolbarThemeAction.clearColorFilter();
        toolbarThemeAction.setContentDescription("Тема чтения: "+ReadingThemeCycle.name(prefs)+". Нажмите для следующей темы");
        toolbarBookName.setBackground(shape(buttonBg(),10));toolbarBookName.setTextColor(contrast(buttonBg()));
        if(toolbarSleepAction instanceof FrameLayout){FrameLayout box=(FrameLayout)toolbarSleepAction;box.setBackground(shape(buttonBg(),12));
            for(int i=0;i<box.getChildCount();i++){View v=box.getChildAt(i);if(v instanceof ImageView)((ImageView)v).setColorFilter(contrast(buttonBg()));else if(v instanceof TextView)((TextView)v).setTextColor(contrast(buttonBg()));}}
        if(toolbarWpm!=null)for(int i=0;i<toolbarWpm.getChildCount();i++){View v=toolbarWpm.getChildAt(i);if(v instanceof ImageView)((ImageView)v).setColorFilter(contrast(buttonBg()));else if(v instanceof TextView)((TextView)v).setTextColor(contrast(buttonBg()));}
        if(bookHeader!=null)for(int i=0;i<bookHeader.getChildCount();i++)if(bookHeader.getChildAt(i) instanceof TextView)((TextView)bookHeader.getChildAt(i)).setTextColor(fg);
        if(rsvpPlayFrame!=null)rsvpPlayFrame.setBackground(shape(accent(),12));if(playIcon!=null)playIcon.setColorFilter(contrast(accent()));
        if(wordView!=null){wordView.setTextColor(fg);wordView.setTextSize(size);wordView.setTypeface(ReaderFontLibrary.rsvp(this,prefs));}
        if(liveTranslation!=null){liveTranslation.appearanceChanged();liveChrome(liveTranslation);SafeSystemBars.matchBackground(this,bg);return;}
        if(textList!=null)textList.resetPages();
        if(chunkAdapter!=null){chunkAdapter.notifyDataSetChanged();if(first>=0&&layoutManager!=null)layoutManager.scrollToPositionWithOffset(first,readerOffset(offset));}
        if(pageWord>=0){final int target=pageWord;final long epoch=++viewportNavigationEpoch;
            if(ttsScrollController!=null)ttsScrollController.cancel("PAGE_REFLOW");restoringScroll=true;
            final long token=positionController.begin(epoch,SystemClock.uptimeMillis(),500);
            textList.postOnAnimation(()->alignPosition(target,epoch,token,0,Integer.MIN_VALUE,false,viewPages));}
        updateModeUI();updatePlayButton();if(selectionHandles!=null)selectionHandles.invalidate();SafeSystemBars.matchBackground(this,bg);
    }
    private int modeDrawable(){return mode==NORMAL?R.drawable.ic_book:mode==RSVP?R.drawable.ic_mode_speedreading:mode==CURSOR?R.drawable.ic_mode_cursor:R.drawable.ic_microphone;}

    private int accentAtDraw=Integer.MIN_VALUE;
    private void draw(){
        // A new reader scene starts with accessible controls, including when returning from translation.
        scrollControlsHidden=false;userScrolling=false;
        // Invalidate pending layout/scroll callbacks from the previous RecyclerView.
        if(textList!=null)textList.resetPages();applyEffectivePages();sleepNotice=null;liveLoading=null;
        viewportNavigationEpoch++;
        initialPositionPending=false;positionController.cancel();
        restoringScroll=false;
        if(ttsScrollController!=null){ttsScrollController.dispose();ttsScrollController=null;}
        dismissSelectionMenu();selectionHandles=null;selectionFrom=-1;selectionTo=-1;
        selectedCharFrom=selectedCharTo=-1;
        selectionDragging=false;selectionMenuAfterScroll=false;
        accentAtDraw=UiColorScheme.accent(this);panelAtDraw=panelColor();
        lastAppliedFont=ReaderFontLibrary.appearanceKey(this,prefs);
        stop();
        fullscreenPagesActive=false;fullscreenPanelsShown=false;
        sceneRoot=new FrameLayout(this);
        root=column();root.setPadding(0,0,0,0);root.setBackgroundColor(bg);
        sceneRoot.addView(root,new FrameLayout.LayoutParams(-1,-1));
        setContentView(sceneRoot);
        // Reset old insets when draw() replaces the scene; prevent cumulative padding.
        View androidContent=findViewById(android.R.id.content);
        if(androidContent!=null)androidContent.setPadding(0,0,0,0);
        SafeSystemBars.install(this);
        applySystemBars(false);
        toolbarStack=column();
        int opaque=bg|0xff000000;
        android.graphics.drawable.GradientDrawable toolbarFade=new android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{opaque,(bg&0x00ffffff)|0xb0000000,(bg&0x00ffffff)});
        toolbarStack.setBackground(toolbarFade);
        toolbarStack.setPadding(dp(5),0,dp(5),dp(5));
        FrameLayout.LayoutParams toolbarOverlay=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);
        toolbarOverlay.setMargins(dp(8),0,dp(8),0);sceneRoot.addView(toolbarStack,toolbarOverlay);
        toolbar=new LinearLayout(this);toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbarStack.addView(toolbar,new LinearLayout.LayoutParams(-1,dp(44)));
        toolbar.addView(icon(R.drawable.ic_menu_lines,v->UniversalDrawer.show(this)),new LinearLayout.LayoutParams(dp(44),dp(44)));
        toolbarModeAction=icon(modeDrawable(),v->modeDialog());
        toolbarModeAction.setContentDescription("Режим чтения: Чтение, Скорочтение, Курсор, Озвучка");
        LinearLayout.LayoutParams toolbarModeLp=new LinearLayout.LayoutParams(dp(44),dp(44));
        toolbarModeLp.leftMargin=dp(5);toolbar.addView(toolbarModeAction,1,toolbarModeLp);
        toolbarViewAction=icon(viewPages?R.drawable.ic_comic_mode_pages:R.drawable.ic_comic_mode_feed,v->chooseReaderView());
        LinearLayout.LayoutParams viewModeLp=new LinearLayout.LayoutParams(dp(44),dp(44));viewModeLp.leftMargin=dp(5);
        toolbar.addView(toolbarViewAction,2,viewModeLp);updateReaderViewIcon();
        cursorScrollAction=icon(cursorAutoScroll?R.drawable.ic_cursor_scroll_auto:R.drawable.ic_cursor_scroll_manual,v->chooseCursorScroll());
        LinearLayout.LayoutParams cursorScrollLp=new LinearLayout.LayoutParams(dp(44),dp(44));cursorScrollLp.leftMargin=dp(5);
        toolbar.addView(cursorScrollAction,3,cursorScrollLp);updateCursorScrollAction();
        toolbarModeAction.setBackground(shape(accent(),12));toolbarModeAction.setColorFilter(contrast(accent()));
        // Colored XML VectorDrawable next to the navigation actions; never tint.
        toolbarThemeAction=icon(ReadingThemeCycle.icon(prefs),v->cycleReadingTheme());
        toolbarThemeAction.setImageDrawable(ReadingThemeCycle.drawable(this,prefs));
        toolbarThemeAction.clearColorFilter();
        toolbarThemeAction.setContentDescription("Тема чтения: " + ReadingThemeCycle.name(prefs) + ". Нажмите для следующей темы");
        LinearLayout.LayoutParams themeLp=new LinearLayout.LayoutParams(dp(44),dp(44));
        themeLp.leftMargin=dp(5);
        toolbar.addView(toolbarThemeAction,themeLp);
        toolbarBookName=text("",12);
        toolbarBookName.setSingleLine(true);toolbarBookName.setEllipsize(TextUtils.TruncateAt.END);
        toolbarBookName.setPadding(dp(9),dp(2),dp(9),dp(2));
        toolbarBookName.setGravity(Gravity.CENTER_VERTICAL);
        toolbarBookName.setBackground(shape(buttonBg(),10));
        toolbarBookName.setTextColor(contrast(buttonBg()));
        toolbarBookName.setOnClickListener(v->showToc());
        toolbarBookName.setContentDescription("Оглавление книги");
        // The title and chapter share one line BELOW the row of toolbar actions.
        // Keep a flexible spacer in the button row for stable right alignment.
        View titleSpacer=new View(this);
        toolbar.addView(titleSpacer,new LinearLayout.LayoutParams(0,dp(44),1));
        toolbarSpacer=titleSpacer;
        LinearLayout.LayoutParams titleLp=new LinearLayout.LayoutParams(-1,-2);
        titleLp.topMargin=dp(2);
        toolbarStack.addView(toolbarBookName,titleLp);
        LinearLayout.LayoutParams bookmarkLp=new LinearLayout.LayoutParams(dp(44),dp(44));bookmarkLp.leftMargin=dp(5);
        // Bookmarks moved to overflow menu.
        toolbarEngineAction=icon(ttsLocal?R.drawable.ic_android_tts:R.drawable.ic_edge_tts,v->chooseTtsEngine());
        toolbarEngineAction.setContentDescription("Метод озвучивания");
        toolbarEngineAction.setBackground(shape(accent(),12));
        toolbarEngineAction.setColorFilter(contrast(accent()));
        toolbarEngineContainer=new FrameLayout(this);
        LinearLayout.LayoutParams engineLp=new LinearLayout.LayoutParams(dp(44),dp(44));engineLp.leftMargin=dp(5);
        toolbar.addView(toolbarEngineContainer,engineLp);
        toolbarEngineContainer.addView(toolbarEngineAction,new FrameLayout.LayoutParams(-1,-1));
        toolbarEngineBadge=new ImageView(this);
        toolbarEngineBadge.setScaleType(ImageView.ScaleType.FIT_CENTER);
        // Draw only the source icon's own pixels. No extra white/tinted plate.
        toolbarEngineBadge.setBackground(null);
        toolbarEngineBadge.setPadding(0,0,0,0);
        FrameLayout.LayoutParams badgeLp=new FrameLayout.LayoutParams(dp(18),dp(18),Gravity.RIGHT|Gravity.BOTTOM);
        badgeLp.rightMargin=dp(1);badgeLp.bottomMargin=dp(1);
        toolbarEngineContainer.addView(toolbarEngineBadge,badgeLp);
        toolbarEngineBadge.setClickable(false);
        toolbarEngineBadge.setVisibility(View.GONE);
        toolbarVoiceAction=icon(R.drawable.ic_tts_engine,v->chooseTtsVoice());
        toolbarVoiceAction.setContentDescription("Голос озвучивания");
        LinearLayout.LayoutParams voiceLp=new LinearLayout.LayoutParams(dp(44),dp(44));voiceLp.leftMargin=dp(5);
        // Voice selection lives in the overflow menu; retain its handler for compatibility.
        FrameLayout sleepBadge=new FrameLayout(this);
        sleepBadge.setBackground(shape(buttonBg(),12));
        ImageView sleepIcon=new ImageView(this);sleepIcon.setImageResource(R.drawable.ic_sleep_timer);
        sleepIcon.setColorFilter(contrast(buttonBg()));
        sleepBadge.addView(sleepIcon);
        toolbarSleepValue=text("",11);toolbarSleepValue.setGravity(Gravity.CENTER);
        toolbarSleepValue.setSingleLine(true);toolbarSleepValue.setTextColor(contrast(buttonBg()));
        FrameLayout.LayoutParams sleepCounterLp=new FrameLayout.LayoutParams(-1,dp(16),Gravity.BOTTOM);
        sleepBadge.addView(toolbarSleepValue,sleepCounterLp);
        toolbarSleepValue.setVisibility(View.GONE);
        SleepTimerBadge.layout(sleepBadge,sleepIcon,toolbarSleepValue,false,22);
        sleepBadge.setOnClickListener(v->chooseReaderSleep());sleepBadge.setContentDescription("Таймер сна");
        toolbarSleepAction=sleepBadge;
        LinearLayout.LayoutParams sleepLp=new LinearLayout.LayoutParams(dp(44),dp(44));sleepLp.leftMargin=dp(5);
        // The timer is attached to the bottom bar after the content has loaded.
        LinearLayout speedGauge=new LinearLayout(this);speedGauge.setGravity(Gravity.CENTER);speedGauge.setOrientation(LinearLayout.VERTICAL);
        speedGauge.setBackground(shape(buttonBg(),12));speedGauge.setPadding(dp(3),dp(2),dp(3),dp(2));
        ImageView speedNeedle=new ImageView(this);speedNeedle.setImageResource(R.drawable.ic_audio_speed);
        speedNeedle.setColorFilter(contrast(buttonBg()));
        speedGauge.addView(speedNeedle,new LinearLayout.LayoutParams(dp(20),dp(20)));
        speedView=text(String.valueOf(wpm),13);speedView.setTextColor(contrast(buttonBg()));
        speedView.setGravity(Gravity.CENTER);speedView.setPadding(0,0,0,0);
        speedGauge.addView(speedView);
        speedGauge.setContentDescription("Скорость чтения в словах в минуту");
        speedGauge.setOnClickListener(v->{
            if(mode==TTS){TtsWpm.dialog(this,()->{
                if(speedView!=null)speedView.setText(String.valueOf(TtsWpm.get(this)));
                if(ttsLocal)startService(new Intent(this,AudioPlaybackService.class).setAction("tts_wpm"));
                else if(ttsPlayer!=null)ttsPlayer.setPlaybackSpeed(Math.min(5f,TtsWpm.rate(this)));
                updateProgress();
            });}else TtsWpm.dialogForReader(this,wpm,value->{
                wpm=value;if(speedView!=null)speedView.setText(String.valueOf(wpm));saveLight(true);
                if(playing&&!waitingForStart){handler.removeCallbacks(ticker);scheduleReadingTick(true);}
            });
        });
        toolbarWpm=speedGauge;
        LinearLayout.LayoutParams gaugeLp=new LinearLayout.LayoutParams(dp(44),dp(44));gaugeLp.leftMargin=dp(5);
        // The numeric WPM control belongs to the lower floating overlay, not the packed toolbar.
        LinearLayout.LayoutParams settingsLp=new LinearLayout.LayoutParams(dp(44),dp(44));settingsLp.leftMargin=dp(5);
        ImageButton overflowMenu=icon(R.drawable.ic_more_vertical,v->{
            if(liveTranslation!=null){liveMenu(v);return;}if(translationOpening)return;
            if(bookSession!=null&&!docUri.isEmpty())prepareBookImages(bookSession);
            int noteCount=0;for(ReaderAnnotationsStore.Annotation item:annotations)if(item.note!=null&&!item.note.trim().isEmpty())noteCount++;
            int quoteCount=-2;try(ReaderQuotesStore store=new ReaderQuotesStore(this)){quoteCount=store.countForBook(bookAnnotationId());}catch(Exception ignored){}
            ReaderSheets.overflow(this,v,mode==TTS,WebPageImporter.temporary(this,docUri),viewPages&&!(mode==RSVP&&playing),fullscreenPagesActive,noteCount,bookmarkItems.size(),quoteCount,imageGallery::count,action->{
                switch(action){
                    case FULLSCREEN:togglePageFullscreen();break;
                    case SEARCH:showBookSearch();break;
                    case NOTES:showNotes();break;
                    case BOOKMARKS:showBookmarks();break;
                    case QUOTES:showQuotes();break;
                    case IMAGES:imageGallery.show();break;
                    case VOICE:chooseTtsVoice();break;
                    case TRANSLATE:showTranslationMenu();break;
                    case DOWNLOAD:
                        if(!docUri.isEmpty()){
                            DownloadsRepository.showEdge(this,docUri);
                            startActivity(new Intent(this,UnifiedDownloadManagerActivity.class)
                                .putExtra(UnifiedDownloadManagerActivity.EXTRA_ID,"edge:"+docUri)
                                .putExtra(UnifiedDownloadManagerActivity.EXTRA_TITLE,title)
                                .putExtra(UnifiedDownloadManagerActivity.EXTRA_COVER,docUri)
                                .putExtra(UnifiedDownloadManagerActivity.EXTRA_TYPE,DownloadsRepository.EDGE));
                        }break;
                    case DICTIONARY:openEdgeDictionary();break;
                    case SAVE:saveWebLocal(false);break;
                }
            });
        });
        // Toolbar overflow follows the same configured ordinary button surface as the
        // other Reader toolbar controls. List-item ellipses remain frameless.
        overflowMenu.setContentDescription("Дополнительные действия");
        toolbar.addView(overflowMenu,settingsLp);
        // The bookmark list is available via a dedicated toolbar/book menu action.
        // A long press on the book title does not alter the active reading position.
        toolbarChapterName=null; // Chapter appended after a middle dot inside the toolbar.
        if(words.length==0&&!docUri.isEmpty()){
            shellAwaitingBook=true;toolbarBookName.setText(title.isEmpty()?"Загрузка книги…":title);
            FrameLayout overlay=new FrameLayout(this);overlay.setClickable(true);
            LinearLayout statusBox=column();statusBox.setGravity(Gravity.CENTER);
            ScreenLoadingIndicator ring=new ScreenLoadingIndicator(this,accent());statusBox.addView(ring,new LinearLayout.LayoutParams(dp(48),dp(48)));
            TextView status=text("Загрузка книги…",16);status.setGravity(Gravity.CENTER);statusBox.addView(status);
            overlay.addView(statusBox,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));sceneRoot.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
            openingOverlay=overlay;return;
        }
        if(words.length==0){applySystemBars(false);
            TextView intro=text("EPUB · FB2 · HTML\n\nОткройте книгу, чтобы начать чтение.",20);
            intro.setPadding(dp(24),dp(24),dp(24),dp(24));add(root,intro);
            Button pick=new Button(this);pick.setText("Открыть книгу");pick.setOnClickListener(v->pick());add(root,pick);return;
        }
        buildReaderContent();
    }
    private void buildReaderContent(){
        if(openingOverlay!=null){sceneRoot.removeView(openingOverlay);openingOverlay=null;}
        shellAwaitingBook=false;
        // A synchronous memory-cache callback must never mutate the old scene.
        textList=null;layoutManager=null;chunkAdapter=null;
        // Book cover and metadata are only displayed at the beginning of the book.
        bookHeader=column();bookHeader.setPadding(dp(7),dp(10),dp(7),dp(8));
        bookCover=null;bookCoverFingerprint="";coverLoadFinished=false;coverFallbackPending=false;headerCoverPlacement=null;
        ImageView cover=new ImageView(this);cover.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams coverLp=new LinearLayout.LayoutParams(-1,
            Math.min(dp(580),Math.round(getResources().getDisplayMetrics().widthPixels*1.44f)));
        String webSource=WebPageImporter.source(this,docUri);
        boolean webPage=!webSource.isEmpty();
        if(!webPage||CoverLoader.target(this,docUri).isFile()){
            if(webPage){coverLp.height=LinearLayout.LayoutParams.WRAP_CONTENT;cover.setAdjustViewBounds(true);
                cover.setScaleType(ImageView.ScaleType.FIT_CENTER);bookHeader.setPadding(0,0,0,dp(8));
                if(ReaderDiagnosticLog.enabled())cover.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,orr,ob)->{if(r-l>0&&b-t>0&&(r-l!=orr-ol||b-t!=ob-ot))
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("WEB_COVER_LAYOUT","width="+(r-l)+" height="+(b-t));}});}
            bookHeader.addView(cover,coverLp);bookCover=cover;
            final String coverUri=docUri;
            CoverImageLoader.show(cover,docUri,true,fingerprint->{
                if(bookCover!=cover||!coverUri.equals(docUri)||isDestroyed()||isFinishing())return;
                bookCoverFingerprint=fingerprint;coverLoadFinished=true;
                if(fingerprint.isEmpty())cover.setVisibility(View.GONE);
                ReaderBookImages.Result pending=bookSession==null?null:imageGallery.ready(Uri.parse(docUri),bookSession.revision);
                if(pending!=null&&pending!=inlineImages)applyBookImages(docUri,bookSession.revision,pending);
                else if(pending!=null){ReaderBookImages.Placement before=headerCoverPlacement;syncBookHeaderCover();if(before!=headerCoverPlacement){indexBookImages();if(chunkAdapter!=null)chunkAdapter.notifyDataSetChanged();}}
            });
        }
        if(bookCover==null)coverLoadFinished=true;
        bookTitle=text(title,23);bookTitle.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        bookTitle.setPadding(dp(webPage?12:5),dp(9),webPage?dp(12):0,0);add(bookHeader,bookTitle);
        String description=author+(author.isEmpty()?"":" · ")+words.length+" слов";
        if(webPage){long seconds=Math.round(words.length*60.0/Math.max(1,wpm));String host=Uri.parse(webSource).getHost();
            description=(host==null?"Веб-страница":host)+" · "+(seconds/60)+" мин "+(seconds%60)+" сек · "+words.length+" слов";}
        TextView meta=text(description,13);
        meta.setPadding(dp(webPage?12:5),dp(2),webPage?dp(12):0,dp(5));add(bookHeader,meta);
        // Keep the header in the view tree even when opening a book at a saved
        // middle position. If the reader scrolls back to the beginning,
        // the cover and metadata must become visible again without recreating UI.
        // The cover and metadata are adapter item 0, so they scroll with the book text.
        bookHeader.setVisibility(View.VISIBLE);
        if(toolbarBookName!=null)toolbarBookName.setText(title);
        updateChapterTitle();
        modeRow=new LinearLayout(this);modeRow.setGravity(Gravity.CENTER_VERTICAL);
        progressView=text("",12);progressView.setGravity(Gravity.CENTER_VERTICAL);
        selectWordButton=new ImageView(this);selectWordButton.setImageResource(R.drawable.ic_select_word);
        selectWordButton.setPadding(dp(11),dp(11),dp(11),dp(11));selectWordButton.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        selectWordButton.setContentDescription("Выбор слова");
        selectWordButton.setOnClickListener(v->{selecting=!selecting;normalChromeVisible=true;
            // Enabling selection is NOT an implicit tap on an old word.
            selectedWordActive=false;updateSelectWordButton();refreshHighlight(index);applyFullscreenUi();});
        LinearLayout.LayoutParams selectionLp=new LinearLayout.LayoutParams(dp(44),dp(44));selectionLp.leftMargin=dp(5);
        toolbar.addView(selectWordButton,Math.max(1,toolbar.getChildCount()-2),selectionLp);
        modeIcon=null;
        readingFrame=column();readingFrame.setBackgroundColor(bg);
        readingFrame.setPadding(0,0,0,0);
        LinearLayout.LayoutParams frameLp=new LinearLayout.LayoutParams(-1,0,1);root.addView(readingFrame,frameLp);
        rsvpPane=new FrameLayout(this);wordView=new ReaderHighlightTextView(this);wordView.setTextSize(size);wordView.setTextColor(fg);wordView.setGravity(Gravity.CENTER);
        rsvpPane.addView(wordView,new FrameLayout.LayoutParams(-1,-1));
        focusLines=new FocusLinesView(this);focusLines.setClickable(false);
        rsvpPane.addView(focusLines,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout.LayoutParams rsvpLp=new LinearLayout.LayoutParams(-1,dp(192));rsvpLp.bottomMargin=dp(8);readingFrame.addView(rsvpPane,rsvpLp);
        rsvpPane.setOnTouchListener(new View.OnTouchListener(){
            float x,y;boolean single;
            public boolean onTouch(View v,MotionEvent e){
                if(mode!=RSVP||!playing)return false;
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:x=e.getX();y=e.getY();single=true;break;
                    case MotionEvent.ACTION_POINTER_DOWN:case MotionEvent.ACTION_CANCEL:single=false;break;
                    case MotionEvent.ACTION_UP:
                        if(single){int swipe=ReaderFullscreen.verticalSwipe(e.getX()-x,e.getY()-y,Math.max(dp(48),ViewConfiguration.get(ReaderActivity.this).getScaledTouchSlop()));
                            if(swipe!=ReaderFullscreen.NO_SWIPE)setRsvpPanels(swipe==ReaderFullscreen.SHOW_PANELS,true);}
                        single=false;break;
                }return true;
            }
        });
        layoutManager=new LinearLayoutManager(this);
        textList=new ReaderPageList(this,new ReaderPageList.Host(){
            public boolean mayTurn(){return mode!=TTS&&!translationOpening&&!selectionDragging&&selectionFrom<0&&!(mode==RSVP&&playing);}
            public void beforeManualTurn(){beginPageBrowse();}
            public void afterManualTurn(boolean moved){finishPageBrowse(moved);}
            public boolean onPageTap(float x,float y){return toggleFullscreenAt(x,y);}
            public boolean pageVerticalControls(){return fullscreenSwipeAllowed();}
            public void onPageVerticalSwipe(boolean show){if(fullscreenSwipeAllowed())setFullscreenPanels(show,true);}
        });textList.setLayoutManager(layoutManager);applyEffectivePages();
        textList.setItemAnimator(null);textList.setHasFixedSize(false);
        textList.setBackgroundColor(Color.TRANSPARENT);
        chunkAdapter=new ChunkAdapter();textList.setAdapter(chunkAdapter);
        final ReaderPageList positionList=textList;
        positionList.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            ViewTreeObserver observer;
            final ViewTreeObserver.OnPreDrawListener gate=()->positionList!=textList
                ||!positionController.blocksDraw(viewportNavigationEpoch,SystemClock.uptimeMillis());
            public void onViewAttachedToWindow(View v){observer=v.getViewTreeObserver();observer.addOnPreDrawListener(gate);}
            public void onViewDetachedFromWindow(View v){if(observer!=null&&observer.isAlive())observer.removeOnPreDrawListener(gate);observer=null;}
        });
        readingFrame.addView(textList,new LinearLayout.LayoutParams(-1,0,1));
        ttsScrollController=new ReaderTtsScrollController(textList,layoutManager,
            new ReaderTtsScrollController.Host(){
                @Override public ReaderTtsScrollController.WordLocation locateWord(int word){
                    return ttsWordLocation(word);
                }
                @Override public long navigationEpoch(){return viewportNavigationEpoch;}
                @Override public String logComponent(){return mode==CURSOR?"CURSOR_SCROLL":"TTS_SCROLL";}
                @Override public boolean mayFollow(boolean explicitReturn){
                    return (mode==TTS||mode==CURSOR)&&!readerWasPaused&&textList!=null&&textList.getVisibility()==View.VISIBLE
                        &&layoutManager!=null&&chunks!=null&&words.length>0
                        &&!followSuspended&&!userScrolling&&!selectionDragging&&selectionFrom<0
                        &&(!restoringScroll||explicitReturn)
                        &&(explicitReturn||(mode==TTS?ttsCurrentlyPlaying():playing&&cursorFollows()));
                }
                @Override public boolean jumpToWordLine(int word,int targetY){
                    final long epoch=viewportNavigationEpoch;
                    positionReaderAtWord(word,epoch,0,false,false);
                    return true;
                }
                @Override public void jumpToAdapterPosition(int position,int offsetPx){
                    if(layoutManager!=null&&textList!=null&&position>=0
                        &&position<layoutManager.getItemCount())
                        layoutManager.scrollToPositionWithOffset(position,readerOffset(Math.max(dp(80),offsetPx)));
                }
            },dp(88),dp(96),dp(5),dp(1),dp(22));
        // Reader-only top caption, not a SYSTEM_ALERT_WINDOW. It does not
        // intercept gestures outside its own clickable surface.
        ttsFloatingCaption=new TextView(this);
        ttsFloatingCaption.setTextSize(16);
        ttsFloatingCaption.setTextColor(contrast(buttonBg()));
        ttsFloatingCaption.setBackground(shape(buttonBg(),16));
        ttsFloatingCaption.setPadding(dp(13),dp(10),dp(13),dp(10));
        ttsFloatingCaption.setMaxLines(Integer.MAX_VALUE);
        ttsFloatingCaption.setMaxHeight(dp(188));
        ttsFloatingCaption.setEllipsize(null);
        ttsFloatingCaption.setSingleLine(false);
        ttsFloatingCaption.setElevation(dp(12));
        ttsFloatingCaption.setGravity(Gravity.CENTER_VERTICAL);
        ttsFloatingCaption.setVisibility(View.GONE);
        ttsFloatingCaption.setOnClickListener(v->returnToActiveWord());
        FrameLayout.LayoutParams captionLp=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);
        captionLp.setMargins(dp(8),dp(44),dp(8),0);
        sceneRoot.addView(ttsFloatingCaption,captionLp);
        textList.addOnScrollListener(new RecyclerView.OnScrollListener(){
            @Override public void onScrollStateChanged(RecyclerView rv,int state){
                if(textList!=null&&textList.previewing())return;
                if(mode==RSVP&&playing)return;
                if(liveTranslation!=null||translationOpening){
                    if(state==RecyclerView.SCROLL_STATE_DRAGGING)userScrolling=true;
                    if(state==RecyclerView.SCROLL_STATE_IDLE){userScrolling=false;if(liveTranslation!=null){liveTranslation.persistPosition();liveChrome(liveTranslation);}}
                    return;
                }
                if(state==RecyclerView.SCROLL_STATE_DRAGGING){
                    viewportNavigationEpoch++;
                    resumeTtsFollowEpoch=-1L;
                    restoringScroll=false;initialPositionPending=false;positionController.cancel();
                    rv.setAlpha(1f);
                    if(ttsScrollController!=null)ttsScrollController.cancel("MANUAL_SCROLL");
                    if(mode==TTS){if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_SCROLL",
                        "MANUAL_SCROLL epoch="+viewportNavigationEpoch);}
                    if(selectionFrom>=0&&!selectionDragging){selectionMenuAfterScroll=true;dismissSelectionMenu();}
                    chteicoTouch();userScrolling=true;manualViewportMovement=true;followSuspended=true;
                    if(mode==TTS)updateFloatingCaption();
                    if(mode==RSVP){stop();scrollWordAccumulator=0;}
                    // Manual browsing suspends visual following, never the active cursor clock.
                }
                if(state==RecyclerView.SCROLL_STATE_IDLE){
                    userScrolling=false;
                    if(manualViewportMovement){manualViewportMovement=false;int before=viewportWord>=0?viewportWord:index;rememberVisibleViewport();
                        long now=SystemClock.elapsedRealtime();int delta=viewportWord-before;
                        if(mode==NORMAL&&chteicoLastNormalCredit>0&&now-chteicoLastNormalCredit>=2000&&delta>0&&delta<=250){
                            int plausible=(int)Math.min(250,(now-chteicoLastNormalCredit)*10/1000);if(delta<=plausible)chteicoPendingWords+=delta;
                        }
                        chteicoLastNormalCredit=now;
                    }
                    if(mode==RSVP){scrollWordAccumulator=0;setRsvpContextVisible(!playing);}
                    saveLight(true);
                    if(mode==TTS&&ttsStreamer!=null&&viewportWord>=0)
                        ttsStreamer.warmViewport(viewportWord);
                    if(selectionMenuAfterScroll&&!selectionDragging&&selectionFrom>=0){
                        selectionMenuAfterScroll=false;
                        rv.post(()->{if(!selectionDragging&&selectionFrom>=0)showSelectionMenu();});
                    }
                }
            }
            @Override public void onScrolled(RecyclerView rv,int dx,int dy){
                if(textList!=null&&textList.previewing())return;
                if(mode==RSVP&&playing)return;
                if(liveTranslation!=null||translationOpening){
                    if(liveTranslation!=null&&ReaderScrollControls.manualMovement(userScrolling,restoringScroll,dy,dp(1)))setScrollControlsHidden(dy>0);
                    return;
                }
                if(selectionHandles!=null)selectionHandles.invalidate();
                if(dy!=0&&selectionPopup!=null&&!selectionDragging){
                    selectionMenuAfterScroll=true;dismissSelectionMenu();
                }
                if(userScrolling&&dy!=0)chteicoTouch();
                if(!fullscreenPagesActive&&ReaderScrollControls.manualMovement(userScrolling,restoringScroll,dy,dp(1))){
                    setToolbarExpanded(dy<0);
                    if(contentsAction!=null)contentsAction.setVisibility(dy<0?View.VISIBLE:View.INVISIBLE);
                    if(toolbarWpm!=null)toolbarWpm.setVisibility(dy<0&&mode!=NORMAL?View.VISIBLE:View.INVISIBLE);

                }
                // A dragged/flung viewport can lose the sentence after the finger is lifted.
                // Check every scroll movement, not only the initial DRAGGING event.
                if(followSuspended&&mode==TTS)updateFloatingCaption();
                // Scrolling the book is viewport navigation in every mode.
                // Even with the optional RSVP scroll control enabled, a chapter
                // preview must not silently seek the active reading cursor.
                // Selecting a new word requires a tap on that word.
            }
        });
        bottomBar=new FrameLayout(this);bottomBar.setBackgroundColor(Color.TRANSPARENT);
        FrameLayout.LayoutParams bottomLp=new FrameLayout.LayoutParams(-1,dp(74),Gravity.BOTTOM);
        bottomLp.setMargins(dp(8),0,dp(8),dp(8));sceneRoot.addView(bottomBar,bottomLp);
        LinearLayout left=new LinearLayout(this);left.setGravity(Gravity.CENTER_VERTICAL);
        left.setBackground(shape(buttonBg(),13));contentsAction=left;
        left.setOnClickListener(v->showToc());
        FrameLayout.LayoutParams leftLp=new FrameLayout.LayoutParams(Math.max(dp(105),
            (getResources().getDisplayMetrics().widthPixels/2)-dp(74)),dp(54),Gravity.LEFT|Gravity.CENTER_VERTICAL);
        bottomBar.addView(left,leftLp);
        contentsIcon=icon(R.drawable.ic_list_audio,v->showToc());contentsIcon.setContentDescription("Оглавление и прогресс");
        contentsIcon.setBackground(shape(accent(),12));contentsIcon.setColorFilter(contrast(accent()));
        left.addView(contentsIcon,new LinearLayout.LayoutParams(dp(42),dp(44)));
        progressView=text("",10);progressView.setTextColor(contrast(buttonBg()));
        progressView.setGravity(Gravity.CENTER);progressView.setMaxLines(2);
        left.addView(progressView,new LinearLayout.LayoutParams(0,dp(52),1));
        controls=new LinearLayout(this);controls.setGravity(Gravity.CENTER);
        bottomBar.addView(controls,new FrameLayout.LayoutParams(dp(70),dp(70),Gravity.CENTER));
        rsvpPlayFrame=new FrameLayout(this);rsvpPlayFrame.setBackground(shape(accent(),12));
        playIcon=new ImageView(this);playIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);playIcon.setColorFilter(contrast(accent()));
        rsvpPlayFrame.addView(playIcon,new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));
        rsvpPlayFrame.setOnClickListener(v->togglePlayback());
        rsvpPlayFrame.setOnLongClickListener(v->{jumpToPlaybackPosition();return true;});
        controls.addView(rsvpPlayFrame,new LinearLayout.LayoutParams(dp(44),dp(44)));
        floatingPlayButton=null;floatingPlayIcon=null;
        // A shared floating WPM button on the right; Play/Pause stays geometrically centered.
        FrameLayout.LayoutParams lowerWpm=new FrameLayout.LayoutParams(dp(44),dp(44),Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        lowerWpm.rightMargin=dp(51);bottomBar.addView(toolbarWpm,lowerWpm);
        if(toolbarSleepAction.getParent() instanceof ViewGroup)((ViewGroup)toolbarSleepAction.getParent()).removeView(toolbarSleepAction);
        FrameLayout.LayoutParams timerLp=new FrameLayout.LayoutParams(dp(44),dp(44),Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        timerLp.rightMargin=dp(2);bottomBar.addView(toolbarSleepAction,timerLp);
        bottomBar.addOnLayoutChangeListener((v,l,t,rr,b,ol,ot,orr,ob)->layoutBottomTimer());layoutBottomTimer();
        toolbarWpm.setBackground(shape(buttonBg(),12));
        for(int i=0;i<toolbarWpm.getChildCount();i++){View child=toolbarWpm.getChildAt(i);
            if(child instanceof ImageView)((ImageView)child).setColorFilter(contrast(buttonBg()));
            if(child instanceof TextView)((TextView)child).setTextColor(contrast(buttonBg()));}
        // Selection handles live in the reader scene, never in a system overlay.
        selectionHandles=new ReaderSelectionController(this,new ReaderSelectionController.Host(){
            public float[][] handlePositions(){return selectionPositions();}
            public boolean dragHandle(boolean start,float x,float y){return moveSelectionHandle(start,x,y);}
            public boolean autoScrollForHandle(boolean start,float x,float y){return autoScrollSelection(start,x,y);}
            public void startedHandleDrag(){
                selectionDragging=true;selectionMenuAfterScroll=false;dismissSelectionMenu();
                if(ttsScrollController!=null)ttsScrollController.cancel("SELECTION_HANDLE_DRAG");
                if(textList!=null)textList.stopScroll();
            }
            public void finishedHandleDrag(boolean canceled){
                selectionDragging=false;
                if(!canceled&&sceneRoot!=null)sceneRoot.post(()->{if(selectionFrom>=0)showSelectionMenu();});
            }
            public int handleColor(){return UiColorScheme.accent(ReaderActivity.this);}
            public View magnifiedContent(){return textList;}
            public int magnifierBackground(){return bg;}
        });
        sceneRoot.addView(selectionHandles,new FrameLayout.LayoutParams(-1,-1));
        speedPanel=null;
        updateModeUI();updatePlayButton();
        // Initial restore is not a TTS animation: never show the cover while a
        // distant saved sentence is being restored, and never require Play.
        final long initialEpoch=viewportNavigationEpoch;
        final ReaderPageList initialList=textList;
        initialPositionPending=true;initialPositionDeadline=SystemClock.uptimeMillis()+900;
        restoringScroll=true;
        final long startup=positionController.begin(initialEpoch,SystemClock.uptimeMillis(),1400);
        initialList.post(()->finishInitialPosition(initialList,initialEpoch,startup));
    }
    private void finishInitialPosition(ReaderPageList list,long epoch,long token){
        if(list!=textList||epoch!=viewportNavigationEpoch||!positionController.owns(epoch,token)||isFinishing()||isDestroyed())return;
        ReaderBookImages.Result ready=bookSession==null?null:imageGallery.ready(Uri.parse(docUri),bookSession.revision);
        if(coverLoadFinished&&ready!=null&&ready!=inlineImages&&!list.isComputingLayout())applyBookImages(docUri,bookSession.revision,ready);
        if(SystemClock.uptimeMillis()<initialPositionDeadline&&(!coverLoadFinished||coverFallbackPending||imageGallery.count()==-1||(ready!=null&&ready!=inlineImages))){
            list.postDelayed(()->finishInitialPosition(list,epoch,token),24);return;
        }
        initialPositionPending=false;
        int target=viewportWord>=0?viewportWord:index;
        if(target<=0){layoutManager.scrollToPositionWithOffset(0,0);
            list.postOnAnimation(()->finishPosition(epoch,token));return;}
        int anchor=viewportWord>=0?readerTop():Integer.MIN_VALUE;
        alignPosition(target,epoch,token,0,anchor,false,viewPages||viewportWord>=0);
    }
    private int wordAt(ChunkAdapter.Holder holder,float x,float y){
        int row=holder.getBindingAdapterPosition()-1;
        if(row<0||chunks==null||row>=chunks.size()||holder.value==null)return -1;
        android.text.Layout layout=holder.value.getLayout();if(layout==null)return -1;
        int line=ReaderInlineFrame.lineForY(holder.value,layout,(int)y-holder.value.getTotalPaddingTop());
        int offset=layout.getOffsetForHorizontal(line,Math.max(0,x-holder.value.getTotalPaddingLeft()));
        return map.atCharacter(chunks.get(row).startChar+offset);
    }
    private void beginTextSelection(int word){
        if(words.length==0)return;
        int at=map.clamp(word);
        applySelectionChars(map.starts[at],map.ends[at]);focusedNoteId=0;
        if(textList!=null)textList.stopScroll();viewportNavigationEpoch++;
        initialPositionPending=false;positionController.cancel();restoringScroll=false;
        if(ttsScrollController!=null)ttsScrollController.cancel("SELECTION");
        if(mode==CURSOR&&playing)stop();
        updateVisibleAnnotations();
        if(selectionHandles!=null)selectionHandles.invalidate();
        selectionMenuAfterScroll=false;showSelectionMenu();
    }
    /** The book-wide character interval is the only authoritative selection range.
     * Word indexes exist solely as an adapter for legacy bookmarks and annotations. */
    private void applySelectionChars(int start,int end){
        if(start>0&&start<body.length()&&Character.isLowSurrogate(body.charAt(start))
                &&Character.isHighSurrogate(body.charAt(start-1)))start--;
        if(end>0&&end<body.length()&&Character.isLowSurrogate(body.charAt(end))
                &&Character.isHighSurrogate(body.charAt(end-1)))end++;
        ReaderSelectionRange range=ReaderSelectionRange.of(start,end,body.length());
        if(!range.valid())return;
        if(selectedCharFrom==range.start&&selectedCharTo==range.end)return;
        selectedCharFrom=range.start;selectedCharTo=range.end;
        selectionFrom=map.atCharacter(range.start);
        selectionTo=map.atCharacter(range.end-1);
    }
    private void dismissSelectionMenu(){
        if(selectionPopup!=null){try{selectionPopup.dismiss();}catch(Exception ignored){}selectionPopup=null;}
    }
    private void clearSelection(){
        dismissSelectionMenu();selectionFrom=selectionTo=-1;focusedNoteId=0;
        selectedCharFrom=selectedCharTo=-1;
        selectionMenuAfterScroll=false;selectionDragging=false;
        updateVisibleAnnotations();if(selectionHandles!=null)selectionHandles.invalidate();
    }
    /** Only annotation/selection changes invalidate the persistent decoration layer.
     * WordBoundary ticks update only the moving word highlight. */
    private void updateVisibleAnnotations(){
        if(liveTranslation!=null||translationOpening)return;
        annotationPaintVersion++;
        if(textList==null||chunkAdapter==null||chunks==null)return;
        for(int i=0;i<textList.getChildCount();i++){
            RecyclerView.ViewHolder h=textList.getChildViewHolder(textList.getChildAt(i));
            if(h instanceof ChunkAdapter.Holder){int row=h.getBindingAdapterPosition()-1;
                if(row>=0&&row<chunks.size())((ChunkAdapter.Holder)h).highlight(row);}
        }
    }
    private void renderAnnotations(ChunkAdapter.Holder holder,BookChunkIndex.Chunk chunk){
        int opacity=Math.max(0,Math.min(100,prefs.getInt("annotation_opacity",38)));
        int first=chunk.startChar,last=chunk.endChar;
        java.util.ArrayList<Integer> noteEnds=new java.util.ArrayList<>();
        java.util.ArrayList<Integer> bookmarkStarts=new java.util.ArrayList<>();
        for(ReaderAnnotationsStore.Annotation annotation:annotations){
            if(annotation.fromWord>=annotation.toWord||annotation.fromWord>=map.size())continue;
            int a=annotation.fromChar>=0?annotation.fromChar:map.starts[map.clamp(annotation.fromWord)];
            int b=annotation.toChar>a?annotation.toChar:map.ends[map.clamp(annotation.toWord-1)];
            if(a>=last||b<=first)continue;
            int start=Math.max(a,first)-first,end=Math.min(b,last)-first;
            if(annotation.color!=0){int color=ColorValue.opacity(annotation.color,opacity);
                holder.span(new ReaderBackgroundSpan(color),start,end);}
            if(!annotation.note.isEmpty()){
                holder.span(new UnderlineSpan(),start,end);
                // First line of the annotated fragment. End offsets previously shifted
                // the gutter icon downward to the LAST line of a multi-line quote.
                if(a>=first&&a<last)noteEnds.add(a-first);
            }
        }
        for(ReaderBookmarks.Item mark:bookmarkItems){
            if(mark.word<0||mark.word>=map.size())continue;
            int anchor=map.starts[mark.word];
            if(anchor>=first&&anchor<last)bookmarkStarts.add(anchor-first);
        }
        if(holder.value instanceof ReaderMarginMarksTextView){
            int[] notes=new int[noteEnds.size()],marks=new int[bookmarkStarts.size()];
            for(int i=0;i<notes.length;i++)notes[i]=noteEnds.get(i);
            for(int i=0;i<marks.length;i++)marks[i]=bookmarkStarts.get(i);
            ((ReaderMarginMarksTextView)holder.value).setIndicators(notes,marks,UiColorScheme.accent(this));
        }
        if(selectionFrom>=0&&selectionTo>=selectionFrom&&selectionTo<map.size()){
            int a=selectedStartChar(),b=selectedEndChar();
            if(a<last&&b>first)holder.span(new ReaderBackgroundSpan((UiColorScheme.accent(this)&0x00ffffff)|0x66000000),
                Math.max(a,first)-first,Math.min(b,last)-first);
        }
    }
    /** Translate an absolute UTF-16 offset to the on-screen caret of a visible row.
     * The end caret belongs to the preceding chunk if it lies on a row boundary. */
    private float[] positionForCharacter(int absolute,boolean beginning){
        if(chunks==null||textList==null||sceneRoot==null||map.size()==0)return null;
        int lookup=beginning?absolute:Math.max(0,absolute-1);
        int row=chunks.chunkForCharacter(lookup);
        RecyclerView.ViewHolder raw=textList.findViewHolderForAdapterPosition(row+1);
        if(!(raw instanceof ChunkAdapter.Holder))return null;
        TextView view=((ChunkAdapter.Holder)raw).value;
        if(view==null||view.getLayout()==null||view.length()==0)return null;
        int offset=Math.max(0,Math.min(view.length(),absolute-chunks.get(row).startChar));
        android.text.Layout layout=view.getLayout();
        int line=layout.getLineForOffset(Math.max(0,Math.min(view.length()-1,beginning?offset:offset-1)));
        int[] where=new int[2],rootWhere=new int[2];
        view.getLocationOnScreen(where);sceneRoot.getLocationOnScreen(rootWhere);
        float x=where[0]-rootWhere[0]+view.getTotalPaddingLeft()+layout.getPrimaryHorizontal(offset);
        float y=where[1]-rootWhere[1]+view.getTotalPaddingTop()
            +ReaderInlineFrame.inkBottom(view,layout,line);
        int[] listOnScreen=new int[2];textList.getLocationOnScreen(listOnScreen);
        int absoluteY=(int)(y+rootWhere[1]);
        if(absoluteY<listOnScreen[1]+dp(1)||absoluteY>listOnScreen[1]+textList.getHeight()-dp(1))return null;
        return new float[]{x,y};
    }
    private float[][] selectionPositions(){
        if(selectionFrom<0||selectionTo<selectionFrom)return null;
        int a=selectedStartChar(),b=selectedEndChar();
        return new float[][]{positionForCharacter(a,true),positionForCharacter(b,false)};
    }
    /** Hit test a caret, not a word: punctuation and partial words stay selectable. */
    private int characterAt(ChunkAdapter.Holder holder,float x,float y){
        int row=holder.getBindingAdapterPosition()-1;
        if(row<0||chunks==null||row>=chunks.size()||holder.value==null)return -1;
        android.text.Layout layout=holder.value.getLayout();if(layout==null)return -1;
        int line=ReaderInlineFrame.lineForY(holder.value,layout,(int)y-holder.value.getTotalPaddingTop());
        int offset=layout.getOffsetForHorizontal(line,Math.max(0,x-holder.value.getTotalPaddingLeft()));
        return Math.max(chunks.get(row).startChar,
            Math.min(chunks.get(row).endChar,chunks.get(row).startChar+offset));
    }
    /** Moves the dragged endpoint across RecyclerView chunks; swap start/end roles at crossings. */
    private boolean moveSelectionHandle(boolean start,float sceneX,float sceneY){
        if(selectionFrom<0||sceneRoot==null||textList==null)return start;
        int[] rootPosition=new int[2],listPosition=new int[2];
        sceneRoot.getLocationOnScreen(rootPosition);textList.getLocationOnScreen(listPosition);
        float x=sceneX+rootPosition[0]-listPosition[0],y=sceneY+rootPosition[1]-listPosition[1];
        if(textList.getHeight()<=0)return start;
        float clampedY=Math.max(dp(2),Math.min(textList.getHeight()-dp(2),y));
        View child=textList.findChildViewUnder(Math.max(dp(1),Math.min(textList.getWidth()-dp(2),x)),clampedY);
        if(child==null)return start;
        RecyclerView.ViewHolder raw=textList.getChildViewHolder(child);
        if(!(raw instanceof ChunkAdapter.Holder))return start;
        ChunkAdapter.Holder holder=(ChunkAdapter.Holder)raw;
        TextView line=holder.value;if(line==null)return start;
        int[] absolute=new int[2];line.getLocationOnScreen(absolute);
        int at=characterAt(holder,sceneX+rootPosition[0]-absolute[0],
            clampedY+listPosition[1]-absolute[1]);
        if(at<0)return start;
        ReaderSelectionRange current=ReaderSelectionRange.of(selectedStartChar(),selectedEndChar(),body.length());
        ReaderSelectionRange.Move moved=current.drag(start,at,body.length());
        if(!moved.range.valid())return start;
        applySelectionChars(moved.range.start,moved.range.end);
        start=moved.movingStart;
        dismissSelectionMenu();updateVisibleAnnotations();
        if(selectionHandles!=null)selectionHandles.invalidate();
        return start;
    }
    /** Called once per animation frame only while the user is holding a selection handle. */
    private boolean autoScrollSelection(boolean start,float sceneX,float sceneY){
        if(!selectionDragging||sceneRoot==null||textList==null)return false;
        int[] rootPos=new int[2],listPos=new int[2];sceneRoot.getLocationOnScreen(rootPos);
        textList.getLocationOnScreen(listPos);
        float y=sceneY+rootPos[1]-listPos[1];
        int edge=dp(62),height=textList.getHeight();if(height<=edge*2)return false;
        int delta=0;
        if(y<edge){delta=-Math.max(dp(2),Math.min(dp(24),Math.round((edge-y)/5f)));}
        else if(y>height-edge){delta=Math.max(dp(2),Math.min(dp(24),Math.round((y-(height-edge))/5f)));}
        if(delta==0||!textList.canScrollVertically(delta>0?1:-1))return false;
        textList.scrollBy(0,delta);
        return true;
    }
    private ReaderSpeechPreview speechPreview;
    private void speakSelection(){
        if(speechPreview!=null&&speechPreview.active()){speechPreview.stop();return;}
        String selected=selectedText();if(selected.trim().isEmpty())return;
        if(speechPreview==null)speechPreview=new ReaderSpeechPreview(this);
        final EdgePlaybackService playback=ttsPlayer;
        final long token=playback!=null?playback.pauseForPreview():-1;
        final AudioPlaybackService local=AudioPlaybackService.instance;
        final long localToken=token<0&&local!=null&&local.isTtsMode()&&docUri.equals(local.getTtsBookUri())?local.pauseForPreview():-1;
        int from=selectedStartChar(),to=selectedEndChar(),contextStart=from,contextEnd=to;
        SentenceChunks.Chunk first=sentences().atWordRange(selectionFrom),last=sentences().atWordRange(selectionTo);
        if(first!=null)contextStart=Math.min(from,first.fromChar);
        if(last!=null)contextEnd=Math.max(to,last.toChar);
        contextStart=Math.max(0,contextStart);contextEnd=Math.min(body.length(),contextEnd);
        speechPreview.start(body.substring(contextStart,contextEnd),from-contextStart,to-contextStart,()->{
            if(playback!=null&&token>=0)playback.finishPreview(token);
            if(local!=null&&localToken>=0&&AudioPlaybackService.instance==local)local.finishPreview(localToken);
        });
    }
    private void showSelectionMenu(){
        dismissSelectionMenu();if(selectionFrom<0||sceneRoot==null)return;
        LinearLayout actions=new LinearLayout(this);actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(dp(3),dp(3),dp(3),dp(3));
        actions.setBackground(shape(panelColor(),13));actions.setElevation(dp(9));
        final int[] icons=SelectionMenuStore.ICONS;
        final String[] names=SelectionMenuStore.NAMES;
        final Runnable[] callbacks={this::pickSelectionColor,this::copySelectedText,this::editSelectedNote,
            this::dictionarySelected,this::bookmarkSelection,this::saveSelectionQuote,this::translateSelection,this::speakSelection};
        int visible=0;
        for(SelectionMenuStore.Item item:SelectionMenuStore.load(this)){
            if(!item.enabled)continue;int i=item.id;
            final Runnable action=callbacks[i];LinearLayout tile=new LinearLayout(this);
            tile.setOrientation(LinearLayout.HORIZONTAL);tile.setGravity(Gravity.CENTER);
            tile.setBackground(shape(UiColorScheme.blend(panelColor(),fg,.045f),11));
            ImageView image=new ImageView(this);image.setImageResource(icons[i]);image.setColorFilter(contrast(panelColor()));
            tile.addView(image,new LinearLayout.LayoutParams(dp(22),dp(22)));
            tile.setContentDescription(names[i]);
            if(Build.VERSION.SDK_INT>=26)tile.setTooltipText(names[i]);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(49),dp(49));
            if(visible++>0)lp.leftMargin=dp(3);actions.addView(tile,lp);
            tile.setOnClickListener(v->{dismissSelectionMenu();action.run();});
        }
        if(visible==0)return;
        int width=Math.min(getResources().getDisplayMetrics().widthPixels-dp(16),dp(Math.min(320,visible*52+3))),height=dp(55);
        HorizontalScrollView actionScroll=new HorizontalScrollView(this);
        actionScroll.setHorizontalScrollBarEnabled(false);
        actionScroll.addView(actions,new HorizontalScrollView.LayoutParams(-2,-1));
        selectionPopup=new PopupWindow(actionScroll,width,height,false);
        selectionPopup.setBackgroundDrawable(shape(panelColor(),13));selectionPopup.setOutsideTouchable(true);
        selectionPopup.setElevation(dp(10));
        float[][] positions=selectionPositions();
        float[] begin=positions==null?null:(positions[0]!=null?positions[0]:positions[1]);
        if(begin==null){selectionPopup=null;return;}
        int[] screen=new int[2];sceneRoot.getLocationOnScreen(screen);
        int x=(int)(screen[0]+begin[0]-width/2);
        x=Math.max(0,Math.min(getResources().getDisplayMetrics().widthPixels-width,x));
        int y=(int)(screen[1]+begin[1]-height-dp(16));
        if(y<dp(20))y=(int)(screen[1]+begin[1]+dp(32));
        selectionPopup.showAtLocation(sceneRoot,Gravity.NO_GRAVITY,x,y);
    }
    private Thread translationWorker;
    private ReaderLiveTranslation liveTranslation;
    private int restoreLiveAt=-1,restoreLiveMode=NORMAL;
    private boolean restoreLiveWhole,translationOpening;
    private final java.util.concurrent.ExecutorService inlineExecutor=java.util.concurrent.Executors.newSingleThreadExecutor();
    private final Map<String,java.util.concurrent.atomic.AtomicBoolean> inlineTasks=new HashMap<>();
    private List<InlineTranslationStore.Item> inlineItems=new ArrayList<>();
    private List<TranslationChapterCards.Card> translationCards=new ArrayList<>();
    private final Map<Integer,List<TranslationChapterCards.Card>> cardsByChunk=new HashMap<>();
    private final Map<Integer,List<InlineTranslationStore.Item>> inlineByChunk=new HashMap<>();
    private void indexTranslationCards(){cardsByChunk.clear();inlineByChunk.clear();indexBookImages();if(chunks==null)return;for(TranslationChapterCards.Card card:translationCards)cardsByChunk.computeIfAbsent(chunks.chunkForWord(firstWordAtOrAfter(card.anchor)),k->new ArrayList<>()).add(card);for(InlineTranslationStore.Item item:inlineItems)inlineByChunk.computeIfAbsent(chunks.chunkForCharacter(InlineLineGeometry.anchor(item.to,body.length())),k->new ArrayList<>()).add(item);}

    /** Index the occurrence, not the unique file. The same picture can appear in several chapters. */
    private void indexBookImages(){
        imagesBeforeChunk.clear();imagesAfterChunk.clear();if(inlineImages==null||chunks==null||chunks.size()==0||map.size()==0)return;
        for(ReaderBookImages.Placement placement:inlineImages.placements){
            if(placement==headerCoverPlacement)continue;
            int word=ReaderIllustrationLayout.wordAfter(map.starts,placement.offset);
            if(word>=map.size())imagesAfterChunk.computeIfAbsent(chunks.size()-1,k->new ArrayList<>()).add(placement.image);
            else imagesBeforeChunk.computeIfAbsent(chunks.chunkForWord(word),k->new ArrayList<>()).add(placement.image);
        }
    }
    /** Keep metadata below the cached cover. Only suppress a confirmed leading duplicate. */
    private void syncBookHeaderCover(){
        headerCoverPlacement=null;
        if(bookCover==null||inlineImages==null||!coverLoadFinished||bookSession==null)return;
        ReaderBookImages.Placement candidate=inlineImages.resolveInitialCover(this,docUri,bookSession.revision,bookCoverFingerprint);
        if(candidate==null)return;
        if(bookCover.getDrawable()!=null||coverFallbackPending){headerCoverPlacement=candidate;return;}
        // Never replace a successful cached or user-selected cover. A missing cover is resolved once.
        if(!candidate.image.svg&&!coverFallbackPending){
            coverFallbackPending=true;headerCoverPlacement=candidate;bookCover.setVisibility(View.INVISIBLE);
            final ImageView target=bookCover;final ReaderBookImages.Result source=inlineImages;
            final String uri=docUri,revision=bookSession.revision;
            CoverImageLoader.useReaderFallback(target,uri,candidate.image.file,fingerprint->{
                if(bookCover!=target||inlineImages!=source||bookSession==null||!uri.equals(docUri)||!revision.equals(bookSession.revision)||isFinishing()||isDestroyed())return;
                coverFallbackPending=false;
                if(fingerprint.isEmpty()){target.setVisibility(View.GONE);headerCoverPlacement=null;indexBookImages();if(chunkAdapter!=null)chunkAdapter.notifyDataSetChanged();return;}
                bookCoverFingerprint=fingerprint;
                ReaderBookImages.Placement before=headerCoverPlacement;
                headerCoverPlacement=source.resolveInitialCover(this,uri,revision,fingerprint);
                if(before!=headerCoverPlacement){indexBookImages();if(chunkAdapter!=null)chunkAdapter.notifyDataSetChanged();}
            });
        }
    }
    private void prepareBookImages(UnifiedBookSession session){
        imageGallery.prepare(Uri.parse(session.uri),session.revision,session.book.text,result->applyBookImages(session.uri,session.revision,result));
    }
    private void applyBookImages(String uri,String revision,ReaderBookImages.Result result){
        if(isDestroyed()||isFinishing()||bookSession==null||!uri.equals(docUri)||!revision.equals(bookSession.revision)||inlineImages==result||imageGallery.ready(Uri.parse(uri),revision)!=result)return;
        if(translationOpening||liveTranslation!=null)return; // The original book restores the same index on return.
        if(bookCover!=null&&!coverLoadFinished)return; // Wait for the cached header before inserting illustrations.
        if(result.placements.isEmpty()){
            inlineImages=result;syncBookHeaderCover();
            if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("IMAGES","inline=0 verified="+result.anchored+" gallery="+result.images.size());
            return;
        }
        if(textList==null||layoutManager==null||chunkAdapter==null){inlineImages=result;syncBookHeaderCover();chunks=translationChunks(bookSession,inlineItems,translationCards,result);indexTranslationCards();return;}
        if(textList.getAdapter()!=chunkAdapter)return;
        if(initialPositionPending&&positionController.blocksDraw(viewportNavigationEpoch,SystemClock.uptimeMillis())&&!textList.isComputingLayout()){
            inlineImages=result;syncBookHeaderCover();chunks=translationChunks(bookSession,inlineItems,translationCards,result);indexTranslationCards();lastHighlightedChunk=-1;chunkAdapter.notifyDataSetChanged();return;
        }
        if(textList.isComputingLayout()||textList.touchActive()||userScrolling||selectionDragging||selectionFrom>=0||restoringScroll){
            handler.postDelayed(()->applyBookImages(uri,revision,result),250);return;
        }
        int row=layoutManager.findFirstVisibleItemPosition();View first=row<0?null:layoutManager.findViewByPosition(row);
        int top=first==null?textList.getPaddingTop():first.getTop();
        int word=visiblePageWord();if(word<0)word=map.clamp(viewportWord>=0?viewportWord:index);
        int[] visibleLine=wordLineBounds(word);
        int anchorY=visibleLine==null?readerTop():visibleLine[0];
        textList.resetPages();if(ttsScrollController!=null)ttsScrollController.cancel("INLINE_IMAGES");
        final long epoch=++viewportNavigationEpoch;
        inlineImages=result;syncBookHeaderCover();chunks=translationChunks(bookSession,inlineItems,translationCards,result);indexTranslationCards();lastHighlightedChunk=-1;chunkAdapter.notifyDataSetChanged();
        if(row==0){
            long token=positionController.begin(epoch,SystemClock.uptimeMillis(),500);restoringScroll=true;
            layoutManager.scrollToPositionWithOffset(0,readerOffset(top));
            final ReaderPageList list=textList;
            list.postOnAnimation(()->{if(list==textList)finishPosition(epoch,token);});
        }
        else if(textList.getVisibility()==View.VISIBLE){
            final int target=word,screenY=anchorY;restoringScroll=true;
            // Old holders still contain the previous chunk index until the next layout.
            long token=positionController.begin(epoch,SystemClock.uptimeMillis(),500);
            layoutManager.scrollToPositionWithOffset(chunks.chunkForWord(target)+1,readerOffset(screenY));
            textList.postOnAnimation(()->alignPosition(target,epoch,token,0,screenY,false,true));
        }
        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("IMAGES","inline="+result.placements.size()+" gallery="+result.images.size());
    }
    private void addIllustrations(LinearLayout container,List<ReaderBookImages.Image> pictures){
        if(pictures==null)return;for(ReaderBookImages.Image image:pictures){ReaderInlineImageView view=new ReaderInlineImageView(this,image,illustrationLoader,()->textList==null?getResources().getDisplayMetrics().heightPixels:textList.illustrationHeight(),()->imageGallery.openImage(image));
            container.addView(view,new LinearLayout.LayoutParams(-1,-2));}
    }

    private String inlineKey="";
    private void cancelInlineTasks(){for(java.util.concurrent.atomic.AtomicBoolean task:inlineTasks.values())task.set(true);inlineTasks.clear();}
    private void showTranslationMenu(){
        if(liveTranslation!=null){liveMenu(null);return;}
        if(translationOpening||bookSession==null)return;
        if(TranslatedBookSession.isTranslation(this,docUri)){
            UiNavigationSheet.showActionSheet(this,"Перевод",new String[]{"Открыть оригинал","Настройки переводчика"},new int[]{R.drawable.ic_book,R.drawable.ic_settings},w->{if(w==0)openOriginalTranslation();else startActivity(new Intent(this,TranslationSettingsActivity.class));});return;
        }
        UiNavigationSheet.showActionSheet(this,"Перевод",new String[]{"Перевести текущую главу","Перевести произведение","Продолжить сохранённый перевод","Настройки переводчика"},new int[]{R.drawable.ic_translate,R.drawable.ic_book,R.drawable.ic_play,R.drawable.ic_settings},w->{if(w==3)startActivity(new Intent(this,TranslationSettingsActivity.class));else if(w==2)openProgressive(map.starts[map.clamp(index)],false,true);else translateBook(w==0);});
    }
    private boolean translationAvailable(){if(translationOpening||liveTranslation!=null)return false;if(translationWorker!=null&&translationWorker.isAlive()){Toast.makeText(this,"Переход уже выполняется",Toast.LENGTH_SHORT).show();return false;}return true;}
    private void translateSelection(){String original=selectedText();if(original.trim().isEmpty()||inlineKey.isEmpty())return;int from=selectedStartChar(),to=selectedEndChar();TranslationSettings settings=TranslationSettings.read(this);String id=InlineTranslationStore.id(from,to,settings,original);
        for(InlineTranslationStore.Item item:inlineItems)if(item.id.equals(id)){clearSelection();if(!item.complete&&!inlineTasks.containsKey(id))startInline(item);return;}
        InlineTranslationStore.Item item=new InlineTranslationStore.Item(id,from,to,to,settings.provider,settings.target,settings.source,settings.glossary,"",false,"");inlineItems.add(item);InlineTranslationStore.save(this,inlineKey,inlineItems);clearSelection();indexTranslationCards();startInline(item);
    }
    private void startInline(InlineTranslationStore.Item item){if(item.complete||inlineTasks.containsKey(item.id)||item.to>body.length())return;final String original=body.substring(item.from,item.to),key=inlineKey;TranslationSettings live=TranslationSettings.read(this);final TranslationSettings settings=new TranslationSettings(item.provider,item.source,item.target,item.glossary,live.allowed,live.wifi);final java.util.concurrent.atomic.AtomicBoolean token=new java.util.concurrent.atomic.AtomicBoolean();inlineTasks.put(item.id,token);item.error="";updateInline(item);final android.content.Context app=getApplicationContext();
        inlineExecutor.execute(()->{try{String result=TranslationManager.translate(app,settings,original,true,token::get,part->runOnUiThread(()->{if(inlineLive(key,item,token)){item.value=part;updateInline(item);}}));runOnUiThread(()->{if(inlineLive(key,item,token)){item.value=result;item.complete=true;inlineTasks.remove(item.id);updateInline(item);}});}catch(Exception e){runOnUiThread(()->{if(inlineLive(key,item,token)){item.error=e.getMessage()==null?"Перевод недоступен":e.getMessage();inlineTasks.remove(item.id);updateInline(item);}});}});
    }
    private boolean inlineLive(String key,InlineTranslationStore.Item item,java.util.concurrent.atomic.AtomicBoolean token){return !isDestroyed()&&!isFinishing()&&!token.get()&&key.equals(inlineKey)&&inlineItems.contains(item)&&inlineTasks.get(item.id)==token;}
    private void updateInline(InlineTranslationStore.Item item){InlineTranslationStore.save(this,inlineKey,inlineItems);if(chunks!=null&&chunkAdapter!=null&&liveTranslation==null){int row=chunks.chunkForCharacter(InlineLineGeometry.anchor(item.to,body.length()))+1;preserveInlineViewport(row);chunkAdapter.notifyItemChanged(row);}}
    /** Keep a visible source line at the same screen Y when a preceding card changes. */
    private void preserveInlineViewport(int changedRow){
        if(textList==null||layoutManager==null||textList.getAdapter()!=chunkAdapter||restoringScroll||userScrolling||selectionDragging||playing||mode==TTS||layoutManager.findFirstVisibleItemPosition()!=changedRow)return;
        RecyclerView.ViewHolder raw=textList.findViewHolderForAdapterPosition(changedRow);if(!(raw instanceof ChunkAdapter.Holder))return;
        TextView value=((ChunkAdapter.Holder)raw).value;if(value==null||value.getLayout()==null)return;
        android.text.Layout old=value.getLayout();android.graphics.Rect rect=new android.graphics.Rect(0,0,value.getWidth(),value.getHeight());textList.offsetDescendantRectToMyCoords(value,rect);
        int line=ReaderInlineFrame.lineForY(value,old,dp(100)-rect.top-value.getTotalPaddingTop());
        int offset=old.getLineStart(line),y=rect.top+value.getTotalPaddingTop()+old.getLineBaseline(line)+ReaderInlineFrame.shift(value,line);final long epoch=viewportNavigationEpoch;final RecyclerView view=textList;
        view.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){public boolean onPreDraw(){
            if(view.getViewTreeObserver().isAlive())view.getViewTreeObserver().removeOnPreDrawListener(this);
            if(view!=textList||epoch!=viewportNavigationEpoch||restoringScroll||userScrolling||view.getAdapter()!=chunkAdapter)return true;
            RecyclerView.ViewHolder now=view.findViewHolderForAdapterPosition(changedRow);if(!(now instanceof ChunkAdapter.Holder))return true;
            TextView next=((ChunkAdapter.Holder)now).value;if(next==null||next.getLayout()==null)return true;
            android.graphics.Rect r=new android.graphics.Rect(0,0,next.getWidth(),next.getHeight());view.offsetDescendantRectToMyCoords(next,r);
            int nextLine=next.getLayout().getLineForOffset(Math.min(next.length(),offset));
            int yy=r.top+next.getTotalPaddingTop()+next.getLayout().getLineBaseline(nextLine)+ReaderInlineFrame.shift(next,nextLine);
            if(yy!=y)view.scrollBy(0,yy-y);return true;
        }});
    }
    private void removeInline(InlineTranslationStore.Item item){
        java.util.concurrent.atomic.AtomicBoolean task=inlineTasks.remove(item.id);if(task!=null)task.set(true);
        inlineItems.remove(item);indexTranslationCards();InlineTranslationStore.save(this,inlineKey,inlineItems);
        int row=chunks.chunkForCharacter(InlineLineGeometry.anchor(item.to,body.length()))+1;
        RecyclerView.ViewHolder holder=textList.findViewHolderForAdapterPosition(row);
        if(holder instanceof ChunkAdapter.Holder&&((ChunkAdapter.Holder)holder).inlineFrame!=null&&!playing&&mode!=TTS&&((ChunkAdapter.Holder)holder).inlineFrame.collapse(item.id))return;
        updateInline(item);
    }
    private void inlineMenu(View anchor,InlineTranslationStore.Item item){PalettePopupMenu menu=new PalettePopupMenu(this,anchor).downloadIcons();if(!item.value.isEmpty())menu.getMenu().add("Копировать").setOnMenuItemClickListener(i->{android.content.ClipboardManager cb=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);if(cb!=null)cb.setPrimaryClip(ClipData.newPlainText("Перевод",item.value));return true;});if(!item.complete&&!inlineTasks.containsKey(item.id))menu.getMenu().add("Продолжить перевод").setOnMenuItemClickListener(i->{startInline(item);return true;});menu.getMenu().add("Удалить").setOnMenuItemClickListener(i->{removeInline(item);return true;});menu.show();}
    private int firstWordAtOrAfter(int at){int pos=java.util.Arrays.binarySearch(map.starts,at);return map.clamp(pos>=0?pos:-pos-1);}
    private void reindexTranslationRows(){if(bookSession==null||chunkAdapter==null||layoutManager==null)return;if(textList!=null)textList.resetPages();int row=layoutManager.findFirstVisibleItemPosition(),word=row>0&&chunks!=null?chunks.get(row-1).startWord:-1;View first=layoutManager.findViewByPosition(row);int top=first==null?0:first.getTop();chunks=translationChunks(bookSession,inlineItems,translationCards,inlineImages);indexTranslationCards();chunkAdapter.notifyDataSetChanged();if(row>=0)layoutManager.scrollToPositionWithOffset(word<0?0:chunks.chunkForWord(word)+1,readerOffset(top));}
    private static BookChunkIndex translationChunks(UnifiedBookSession session,List<InlineTranslationStore.Item> items,List<TranslationChapterCards.Card> cards){return translationChunks(session,items,cards,null);}
    private static BookChunkIndex translationChunks(UnifiedBookSession session,List<InlineTranslationStore.Item> items,List<TranslationChapterCards.Card> cards,ReaderBookImages.Result images){
        if(items.isEmpty()&&cards.isEmpty()&&(images==null||images.placements.isEmpty()))return session.blocks;
        TreeSet<Integer> forced=new TreeSet<>(),imageChars=new TreeSet<>();for(TranslationChapterCards.Card card:cards)forced.add(card.anchor);
        if(images!=null)for(ReaderBookImages.Placement placement:images.placements){int word=ReaderIllustrationLayout.wordAfter(session.words.starts,placement.offset);imageChars.add(placement.offset);if(word>0&&word<session.words.size())forced.add(session.words.starts[word]);}
        return new BookChunkIndex(session.book.text,session.words,560,forced,imageChars);
    }
    private void translateBook(boolean chapterOnly){if(bookSession==null||map.size()==0||!translationAvailable())return;final int at=map.starts[map.clamp(index)];final TranslationSettings settings=TranslationSettings.read(this);
        new SwipeDialogs.Builder(this).setTitle(chapterOnly?"Перевод главы":"Перевод произведения").setMessage("Движок: "+settings.label()+". Новые фрагменты отправляются онлайн; исходник не изменяется. Уже переведённые фрагменты сохраняются при выходе.").setNegativeButton("Отмена",null).setPositiveButton("Перевести",(d,w)->openProgressive(at,!chapterOnly,false)).show();
    }
    private void pauseForTranslation(){save();stop();AudioPlaybackService local=AudioPlaybackService.instance;if(local!=null&&local.isTtsMode()&&docUri.equals(local.getTtsBookUri()))AudioModeCoordinator.pauseLocal(this);AudioModeCoordinator.stopEdge(this);}
    private void openProgressive(int at,boolean whole,boolean resume){
        if(bookSession==null||map.size()==0||liveTranslation!=null||translationOpening)return;
        int priorMode=mode;pauseForTranslation();clearSelection();cancelInlineTasks();modeRequestSerial++;viewportNavigationEpoch++;
        if(mode==TTS)releaseTts();mode=NORMAL;playing=false;followSuspended=true;userScrolling=false;restoringScroll=false;
        setScrollControlsHidden(false);
        handler.removeCallbacks(chteicoReadTick);chteicoResumed=false;cancelTtsUi();
        updateModeUI();
        liveTranslation=new ReaderLiveTranslation(this,bookSession,at,whole,priorMode,resume);
        liveTranslation.attach(textList,layoutManager);liveChrome(liveTranslation);liveTranslation.start();
    }
    boolean mayAutoOpenLive(ReaderLiveTranslation live){return isLiveTranslation(live)&&!readerWasPaused;}
    boolean isLiveTranslation(ReaderLiveTranslation live){return liveTranslation==live&&!isDestroyed()&&!isFinishing();}
    void liveMessage(String value){Toast.makeText(this,value,Toast.LENGTH_LONG).show();}
    void liveTypography(TextView value){value.setTextSize(ReaderTypography.textSize(size));value.setTextColor(fg);value.setTypeface(type());ReaderTypography.apply(value,size,lineSpacingPercent);value.setPadding(dp(24),0,dp(25),Math.max(dp(4),value.getLineHeight()/2));}
    View liveChapterCard(TranslationChapterCards.Card card,Runnable action){return chapterTranslationCard(card,action);}
    void liveChrome(ReaderLiveTranslation live){
        if(!isLiveTranslation(live))return;
        if(toolbarBookName!=null){toolbarBookName.setText("Перевод · "+live.settings.label()+" · "+live.title());toolbarBookName.setOnClickListener(v->showTranslationMenu());}
        if(progressView!=null)progressView.setText(live.status());
        if(liveLoading==null&&sceneRoot!=null){ScreenLoadingIndicator ring=new ScreenLoadingIndicator(this,accent());ring.setBackground(shape(buttonBg(),14));sceneRoot.addView(ring,new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.CENTER));liveLoading=ring;}
        if(liveLoading instanceof ScreenLoadingIndicator)((ScreenLoadingIndicator)liveLoading).show(live.waitingForFirstText());
        if(selectWordButton!=null)selectWordButton.setVisibility(View.GONE);
        if(rsvpPane!=null)rsvpPane.setVisibility(View.GONE);
        applyScrollControlsVisibility();
        if(toolbarWpm!=null)toolbarWpm.setVisibility(View.GONE);
        if(ttsFloatingCaption!=null)ttsFloatingCaption.setVisibility(View.GONE);
        if(contentsAction!=null){contentsAction.setVisibility(View.VISIBLE);contentsAction.setOnClickListener(v->showTranslationMenu());}
        if(textList!=null)textList.setVisibility(View.VISIBLE);
    }
    private void liveMenu(){liveMenu(null);}
    private void liveMenu(View anchor){ReaderLiveTranslation live=liveTranslation;if(live==null)return;
        java.util.ArrayList<String> labels=new java.util.ArrayList<>();java.util.ArrayList<Runnable> actions=new java.util.ArrayList<>();java.util.ArrayList<Integer> icons=new java.util.ArrayList<>();
        labels.add("Читать оригинал");actions.add(live::back);icons.add(R.drawable.ic_book);
        if(live.ready()){
            labels.add(live.complete()&&live.whole?"Открыть переведённую книгу":"Открыть готовую главу");
            actions.add(()->live.openReady(live.readingMode));icons.add(R.drawable.ic_book);
        }
        if(live.failed()){labels.add("Продолжить перевод");actions.add(live::start);icons.add(R.drawable.ic_translate);}
        labels.add("Настройки переводчика");actions.add(()->startActivity(new Intent(this,TranslationSettingsActivity.class)));icons.add(R.drawable.ic_settings);
        if(viewPages){labels.add(fullscreenPagesActive?"Выйти из полноэкранного режима":"Полноэкранный режим");actions.add(this::togglePageFullscreen);icons.add(fullscreenPagesActive?R.drawable.ic_reader_fullscreen_exit:R.drawable.ic_reader_fullscreen);}
        labels.add("Настройки чтения");actions.add(this::settings);icons.add(R.drawable.ic_book);
        int[] symbols=new int[icons.size()];for(int i=0;i<symbols.length;i++)symbols[i]=icons.get(i);
        if(anchor==null)UiNavigationSheet.showActionSheet(this,"Перевод · "+live.settings.label(),labels.toArray(new String[0]),symbols,w->actions.get(w).run());
        else UiNavigationSheet.showActions(this,anchor,"Перевод · "+live.settings.label(),labels.toArray(new String[0]),symbols,w->actions.get(w).run());
    }
    void leaveLiveTranslation(ReaderLiveTranslation live,int at){if(!isLiveTranslation(live))return;
        live.persistPosition();live.stop();liveTranslation=null;
        index=map.atCharacter(at);viewportWord=-1;followSuspended=false;mode=live.readingMode;userScrolling=false;
        getIntent().putExtra("word_index",index);translationOpening=true;applyFullscreenUi();load(Uri.parse(docUri),false);
        // Same Activity; refresh linked chapter cards from the immutable source.
    }
    void finishLiveTranslation(ReaderLiveTranslation live,TranslatedBookSession.Result result,int requestedMode){
        if(!isLiveTranslation(live))return;
        live.persistPosition();live.stop();liveTranslation=null;translationOpening=true;applyFullscreenUi();
        mode=requestedMode;index=result.word;viewportWord=-1;followSuspended=false;userScrolling=false;
        getIntent().putExtra("book_uri",result.uri).putExtra("word_index",result.word);
        TranslationLinks.remember(this,live.source,result.uri);
        load(Uri.parse(result.uri),false);
    }
    private void openOriginalTranslation(){if(!translationAvailable()||map.size()==0)return;final String current=docUri;final int at=map.starts[map.clamp(index)];translationWorker=new Thread(()->{try{TranslatedBookSession.Result r=TranslatedBookSession.original(getApplicationContext(),current,at);runOnUiThread(()->{if(!isDestroyed()&&!isFinishing()&&docUri.equals(current))openTranslatedResult(r);});}catch(Exception e){runOnUiThread(()->{if(!isDestroyed())Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();});}},"translation-original");translationWorker.start();}
    private void openTranslationCard(TranslationChapterCards.Card card){if(!translationAvailable())return;int selected=map.size()==0?card.start:map.starts[map.clamp(index)];final int at=selected>=card.start&&selected<card.end?selected:card.start;if(card.pending){openProgressive(at,false,true);return;}final String current=docUri;translationWorker=new Thread(()->{try{TranslatedBookSession.Result r;if(card.original)r=TranslatedBookSession.original(getApplicationContext(),current,at);else{TranslationLinks.Entry e=TranslationLinks.entry(getApplicationContext(),card.destination);if(e==null)throw new java.io.IOException("Перевод недоступен");UnifiedBookSession translated=UnifiedBookSession.open(getApplicationContext(),Uri.parse(card.destination));int word=translated.words.atCharacter(TranslatedBookSession.map(e.meta.getJSONArray("ranges"),at,false));r=new TranslatedBookSession.Result(card.destination,word);}runOnUiThread(()->{if(!isDestroyed()&&!isFinishing()&&docUri.equals(current))openTranslatedResult(r);});}catch(Exception e){runOnUiThread(()->{if(!isDestroyed())Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();});}},"translation-link");translationWorker.start();}
    private void openTranslatedResult(TranslatedBookSession.Result r){pauseForTranslation();startActivity(new Intent(this,ReaderActivity.class).putExtra("book_uri",r.uri).putExtra("word_index",r.word).putExtra("reading_mode_override",mode));finish();}
    private View chapterTranslationCard(TranslationChapterCards.Card item){return chapterTranslationCard(item,()->openTranslationCard(item));}
    private View chapterTranslationCard(TranslationChapterCards.Card item,Runnable action){LinearLayout block=column();block.setPadding(dp(24),dp(4),dp(25),dp(6));if(!item.heading.isEmpty()){TextView heading=text(item.heading,19);heading.setTypeface(type(),Typeface.BOLD);block.addView(heading);}
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(8),dp(7),dp(8),dp(7));GradientDrawable shape=new GradientDrawable();shape.setColor(UiColorScheme.neutral(this));shape.setCornerRadius(dp(12));shape.setStroke(dp(1),UiColorScheme.blend(bg,fg,.17f));row.setBackground(shape);ImageView image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);row.addView(image,new LinearLayout.LayoutParams(dp(46),dp(68)));CoverImageLoader.show(image,item.cover,true);LinearLayout info=column();info.setPadding(dp(9),0,dp(6),0);row.addView(info,new LinearLayout.LayoutParams(0,-2,1));TextView label=text(item.label,12);label.setTextColor(UiColorScheme.muted(this));info.addView(label);TextView title=text(item.title,15);title.setTypeface(type(),Typeface.BOLD);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);info.addView(title);TextView preview=text(item.preview,12);preview.setMaxLines(2);preview.setEllipsize(TextUtils.TruncateAt.END);info.addView(preview);TextView arrow=text("›",24);row.addView(arrow);row.setOnClickListener(v->action.run());block.addView(row,new LinearLayout.LayoutParams(-1,-2));return block;}
    private View inlineCard(InlineTranslationStore.Item item){
        LinearLayout outer=column();outer.setPadding(dp(24),dp(4),dp(25),dp(4));
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable surface=shape(UiColorScheme.neutral(this),8);card.setBackground(surface);card.setClipToOutline(true);
        View bar=new View(this);bar.setBackgroundColor(UiColorScheme.accent(this));card.addView(bar,new LinearLayout.LayoutParams(dp(3),-1));
        LinearLayout inside=column();inside.setPadding(dp(10),dp(6),dp(10),dp(6));card.addView(inside,new LinearLayout.LayoutParams(0,-2,1));
        TextView label=text("Перевод · "+item.label(),12);label.setTextColor(UiColorScheme.muted(this));label.setIncludeFontPadding(false);
        inside.addView(label,new LinearLayout.LayoutParams(-1,-2));
        TextView content=text(item.value.isEmpty()?"Перевод блока…":item.value,Math.max(10,Math.round(ReaderTypography.textSize(size)*.8f)));
        content.setTypeface(type());content.setIncludeFontPadding(false);content.setLineSpacing(dp(2),1.05f);content.setTextIsSelectable(false);content.setLongClickable(false);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(3);inside.addView(content,cp);
        if(!item.complete){String status=inlineTasks.containsKey(item.id)?"Перевод выполняется…":item.error.isEmpty()?"Продолжить перевод":item.error+" · Повторить";TextView retry=text(status,12);retry.setTextColor(UiColorScheme.muted(this));retry.setOnClickListener(v->startInline(item));inside.addView(retry);}
        card.setClickable(true);card.setOnLongClickListener(v->{inlineMenu(v,item);return true;});
        card.setTag(ReaderPageList.INLINE_GESTURE);card.setOnTouchListener(new InlineTranslationGesture(card,()->inlineMenu(card,item)));
        outer.addView(card,new LinearLayout.LayoutParams(-1,-2));return outer;
    }
    private int selectedStartChar(){
        if(selectionFrom<0||selectionFrom>=map.size())return -1;
        return selectedCharFrom>=0?Math.min(body.length(),selectedCharFrom):map.starts[selectionFrom];
    }
    private int selectedEndChar(){
        if(selectionTo<selectionFrom||selectionTo>=map.size())return -1;
        return selectedCharTo>=0?Math.min(body.length(),selectedCharTo):map.ends[selectionTo];
    }
    private String selectedText(){
        int start=selectedStartChar(),end=selectedEndChar();
        if(start<0||end<=start||end>body.length())return "";
        return body.substring(start,end);
    }
    private String selectedContext(){
        if(selectionFrom<0||selectionFrom>=map.size())return "";
        SentenceChunks.Chunk sentence=sentences().atWordRange(selectionFrom);
        if(sentence==null)return "";
        int from=Math.max(0,Math.min(body.length(),sentence.fromChar));
        int to=Math.max(from,Math.min(body.length(),sentence.toChar));
        return body.substring(from,Math.min(to,from+240));
    }
    private String bookAnnotationId(){return BookUriMigration.legacy(this,docUri);}
    private ReaderAnnotationsStore.Annotation annotationForRange(){
        if(focusedNoteId>0)for(ReaderAnnotationsStore.Annotation item:annotations)
            if(item.id==focusedNoteId)return item;
        for(ReaderAnnotationsStore.Annotation item:annotations){
            if(item.fromWord!=selectionFrom||item.toWord!=selectionTo+1)continue;
            if(item.fromChar<0||item.toChar<=item.fromChar)return item; // legacy word-only mark
            if(item.fromChar==selectedStartChar()&&item.toChar==selectedEndChar())return item;
        }
        return null;
    }
    private void openAnnotationById(long id){
        for(ReaderAnnotationsStore.Annotation annotation:annotations)if(annotation.id==id){
            // Browsing an existing note is NOT a text-selection gesture.
            clearSelection();
            editExistingNote(annotation);
            return;
        }
        Toast.makeText(this,"Заметка не найдена",Toast.LENGTH_SHORT).show();
    }
    private void editExistingNote(ReaderAnnotationsStore.Annotation annotation){
        LinearLayout layout=column();layout.setPadding(dp(18),dp(8),dp(18),0);
        TextView quote=text(annotation.excerpt,13);quote.setMaxLines(4);
        quote.setPadding(dp(4),dp(7),dp(4),dp(7));add(layout,quote);
        EditText editor=new EditText(this);editor.setMinLines(3);editor.setMaxLines(8);
        editor.setTextColor(fg);editor.setHint("Текст заметки");editor.setText(annotation.note);add(layout,editor);
        AlertDialog dialog=new SwipeDialogs.Builder(this).setTitle("Заметка к тексту")
            .setView(layout).setNegativeButton("Отмена",null)
            .setPositiveButton("Сохранить",(d,w)->{
                ReaderAnnotationsStore.Annotation revised=new ReaderAnnotationsStore.Annotation(
                    annotation.id,annotation.book,annotation.fromWord,annotation.toWord,
                    annotation.fromChar,annotation.toChar,annotation.excerpt,annotation.context,annotation.color,editor.getText().toString());
                try{
                    if(annotationStore==null)annotationStore=new ReaderAnnotationsStore(this);
                    annotationStore.save(revised);annotations=annotationStore.load(bookAnnotationId());
                    updateVisibleAnnotations();
                }catch(Exception error){Toast.makeText(this,"Не удалось сохранить: "+error.getMessage(),Toast.LENGTH_LONG).show();}
            }).setNeutralButton("Удалить",(d,w)->{
                try{
                    if(annotationStore==null)annotationStore=new ReaderAnnotationsStore(this);
                    annotationStore.delete(annotation.id,annotation.book);
                    annotations=annotationStore.load(bookAnnotationId());updateVisibleAnnotations();
                }catch(Exception error){Toast.makeText(this,"Не удалось удалить: "+error.getMessage(),Toast.LENGTH_LONG).show();}
            }).create();
        dialog.setOnDismissListener(d->{
            // No selection handles may survive dismissal of the note editor.
            if(selectionFrom>=0)clearSelection();
        });
        dialog.show();
        if(dialog.getWindow()!=null)dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }
    private void saveSelectionAnnotation(int color,String note){
        if(selectionFrom<0)return;
        ReaderAnnotationsStore.Annotation existing=annotationForRange();
        ReaderAnnotationsStore.Annotation item=new ReaderAnnotationsStore.Annotation(existing==null?0:existing.id,
            bookAnnotationId(),selectionFrom,selectionTo+1,selectedStartChar(),selectedEndChar(),
            selectedText(),selectedContext(),color,note);
        try{
            if(annotationStore==null)annotationStore=new ReaderAnnotationsStore(this);
            annotationStore.save(item);annotations=annotationStore.load(bookAnnotationId());
            clearSelection();
        }catch(Exception error){Toast.makeText(this,"Не удалось сохранить: "+error.getMessage(),Toast.LENGTH_LONG).show();}
    }
    private void pickSelectionColor(){
        if(selectionFrom<0)return;
        final int[] defaults={0xffe8d46b,0xff8ccba4,0xff8ab4ec,0xffe3a6c8};
        LinearLayout items=column();items.setPadding(dp(14),dp(4),dp(14),dp(8));
        ScrollView paletteScroll=new ScrollView(this);paletteScroll.addView(items,new ScrollView.LayoutParams(-1,-2));
        AlertDialog dialog=new SwipeDialogs.Builder(this).setTitle("Выделить цветом").setView(paletteScroll).setNegativeButton("Отмена",null).create();
        for(int i=0;i<4;i++){
            final int color=prefs.getInt("annotation_color_"+i,defaults[i]);
            LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(dp(48));row.setPadding(dp(8),dp(6),dp(8),dp(6));
            View swatch=new View(this);android.graphics.drawable.GradientDrawable fill=new android.graphics.drawable.GradientDrawable();fill.setColor(color);fill.setCornerRadius(dp(20));fill.setStroke(dp(1),contrast(bg));swatch.setBackground(fill);row.addView(swatch,new LinearLayout.LayoutParams(dp(26),dp(26)));
            TextView label=text("Цвет "+(i+1)+" · "+ColorValue.hex(color),15);label.setTextColor(contrast(bg));label.setPadding(dp(12),0,0,0);row.addView(label,new LinearLayout.LayoutParams(0,-2,1));items.addView(row,new LinearLayout.LayoutParams(-1,-2));
            row.setOnClickListener(v->{dialog.dismiss();ReaderAnnotationsStore.Annotation old=annotationForRange();saveSelectionAnnotation(color,old==null?"":old.note);});
        }
        TextView remove=text("Удалить выделение",15);remove.setPadding(dp(8),dp(12),dp(8),dp(12));remove.setTextColor(contrast(bg));items.addView(remove);
        remove.setOnClickListener(v->{dialog.dismiss();ReaderAnnotationsStore.Annotation old=annotationForRange();
            if(old!=null){if(old.note.isEmpty()){
                if(annotationStore==null)annotationStore=new ReaderAnnotationsStore(this);
                annotationStore.delete(old.id,bookAnnotationId());annotations=annotationStore.load(bookAnnotationId());clearSelection();
            }else saveSelectionAnnotation(0x00000000,old.note);}});
        dialog.show();
    }
    private void copySelectedText(){
        String selection=selectedText();if(selection.isEmpty())return;
        ((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(
            android.content.ClipData.newPlainText("Цитата",selection));
        Toast.makeText(this,"Скопировано",Toast.LENGTH_SHORT).show();clearSelection();
    }
    private void editSelectedNote(){
        if(selectionFrom<0)return;
        ReaderAnnotationsStore.Annotation old=annotationForRange();
        LinearLayout layout=column();layout.setPadding(dp(18),dp(8),dp(18),0);
        TextView quote=text(selectedText(),13);quote.setMaxLines(4);quote.setPadding(dp(4),dp(7),dp(4),dp(7));add(layout,quote);
        EditText editor=new EditText(this);editor.setMinLines(3);editor.setMaxLines(8);
        editor.setTextColor(fg);editor.setHint("Текст заметки");editor.setText(old==null?"":old.note);add(layout,editor);
        AlertDialog.Builder build=new SwipeDialogs.Builder(this).setTitle("Заметка к тексту").setView(layout)
            .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,w)->
                saveSelectionAnnotation(old==null?prefs.getInt("annotation_color_0",0xffe8d46b):old.color,
                    editor.getText().toString()));
        if(old!=null)build.setNeutralButton("Удалить",(d,w)->{
            if(annotationStore==null)annotationStore=new ReaderAnnotationsStore(this);
            annotationStore.delete(old.id,bookAnnotationId());annotations=annotationStore.load(bookAnnotationId());clearSelection();});
        AlertDialog dialog=build.create();
        dialog.setOnDismissListener(d->{if(selectionFrom>=0)clearSelection();});
        dialog.show();
        if(dialog.getWindow()!=null)dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }
    private void dictionarySelected(){
        String chosen=selectedText();if(chosen.trim().isEmpty())return;
        EdgeDictionaryRuleDialog.show(this,null,EdgeDictionaryStore.REPLACE,chosen,selectedContext(),chosen,false,this::clearSelection);
    }
    /** Only the note anchors on the tapped visual line; no full-book re-layout. */
    private java.util.ArrayList<ReaderAnnotationsStore.Annotation> notesAtLine(
        ChunkAdapter.Holder holder,float localY){
        java.util.ArrayList<ReaderAnnotationsStore.Annotation> found=new java.util.ArrayList<>();
        if(holder.value==null||holder.value.getLayout()==null||map.size()==0)return found;
        int row=holder.getBindingAdapterPosition()-1;
        if(row<0||chunks==null||row>=chunks.size())return found;
        BookChunkIndex.Chunk chunk=chunks.get(row);
        android.text.Layout layout=holder.value.getLayout();
        int tapped=ReaderInlineFrame.lineForY(holder.value,layout,(int)localY-holder.value.getTotalPaddingTop());
        for(ReaderAnnotationsStore.Annotation note:annotations){
            if(note.note==null||note.note.isEmpty()||note.toWord<=0)continue;
            int absolute=map.ends[map.clamp(note.toWord-1)];
            if(absolute<=chunk.startChar||absolute>chunk.endChar)continue;
            int offset=Math.max(0,Math.min(holder.value.length()-1,absolute-chunk.startChar-1));
            if(layout.getLineForOffset(offset)==tapped)found.add(note);
        }
        return found;
    }
    private java.util.ArrayList<ReaderBookmarks.Item> bookmarksAtLine(ChunkAdapter.Holder holder,float localY){
        java.util.ArrayList<ReaderBookmarks.Item> found=new java.util.ArrayList<>();
        if(holder.value==null||holder.value.getLayout()==null||map.size()==0)return found;
        int row=holder.getBindingAdapterPosition()-1;
        if(row<0||chunks==null||row>=chunks.size())return found;
        BookChunkIndex.Chunk chunk=chunks.get(row);android.text.Layout layout=holder.value.getLayout();
        int line=ReaderInlineFrame.lineForY(holder.value,layout,(int)localY-holder.value.getTotalPaddingTop());
        for(ReaderBookmarks.Item mark:bookmarkItems){
            if(mark.word<0||mark.word>=map.size())continue;
            int anchor=map.starts[mark.word];
            if(anchor<chunk.startChar||anchor>=chunk.endChar)continue;
            int offset=Math.max(0,Math.min(holder.value.length()-1,anchor-chunk.startChar));
            if(layout.getLineForOffset(offset)==line)found.add(mark);
        }
        return found;
    }
    private void showBookmarkChoices(java.util.List<ReaderBookmarks.Item> marks){
        if(marks.isEmpty())return;
        ReaderBookmarks.Item chosen=marks.get(0);
        String excerpt=chosen.excerpt==null||chosen.excerpt.isEmpty()?"Закладка":chosen.excerpt;
        new SwipeDialogs.Builder(this).setTitle(chosen.title==null||chosen.title.trim().isEmpty()?"Закладка":chosen.title).setMessage(excerpt)
            .setPositiveButton("Перейти",(dialog,which)->browseToWord(chosen.word))
            .setNeutralButton("Удалить",(dialog,which)->{
                ArrayList<ReaderBookmarks.Item> all=ReaderBookmarks.list(this,docUri);
                all.removeIf(b->b.word==chosen.word);ReaderBookmarks.store(this,docUri,all);
                bookmarkItems=ReaderBookmarks.list(this,docUri);updateVisibleAnnotations();
            }).setNegativeButton("Отмена",null).show();
    }
    private void showNoteChoices(java.util.List<ReaderAnnotationsStore.Annotation> candidates,View anchor,float localY){
        if(candidates.isEmpty())return;
        if(candidates.size()==1){openAnnotationById(candidates.get(0).id);return;}
        LinearLayout box=column();box.setPadding(dp(9),dp(8),dp(9),dp(9));
        box.setBackground(shape(panelColor(),16));
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(top,new LinearLayout.LayoutParams(-1,dp(30)));
        TextView heading=text("Заметки ("+candidates.size()+")",14);heading.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        top.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        TextView close=text("×",22);close.setPadding(dp(10),0,dp(10),0);top.addView(close);
        HorizontalScrollView scroll=new HorizontalScrollView(this);scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout items=new LinearLayout(this);items.setOrientation(LinearLayout.HORIZONTAL);
        scroll.addView(items);box.addView(scroll,new LinearLayout.LayoutParams(-1,dp(88)));
        final PopupWindow[] popup=new PopupWindow[1];
        close.setOnClickListener(v->{if(popup[0]!=null)popup[0].dismiss();});
        for(ReaderAnnotationsStore.Annotation note:candidates){
            LinearLayout tile=column();tile.setPadding(dp(10),dp(7),dp(10),dp(7));
            int shade=note.color!=0?UiColorScheme.blend(panelColor(),note.color,.18f):UiColorScheme.blend(panelColor(),fg,.07f);
            tile.setBackground(shape(shade,12));
            ImageView icon=new ImageView(this);icon.setImageResource(R.drawable.ic_reader_selection_note);
            icon.setColorFilter(accent());tile.addView(icon,new LinearLayout.LayoutParams(dp(19),dp(19)));
            TextView text=text(note.note,12);text.setTextColor(contrast(shade));text.setMaxLines(3);
            text.setEllipsize(TextUtils.TruncateAt.END);tile.addView(text);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(145),dp(82));lp.rightMargin=dp(6);items.addView(tile,lp);
            tile.setOnClickListener(v->{if(popup[0]!=null)popup[0].dismiss();openAnnotationById(note.id);});
        }
        int screenWidth=getResources().getDisplayMetrics().widthPixels;
        int width=Math.min(screenWidth-dp(24),dp(390));
        PopupWindow window=new PopupWindow(box,width,dp(137),true);popup[0]=window;
        window.setBackgroundDrawable(shape(panelColor(),16));window.setOutsideTouchable(true);
        window.setElevation(dp(11));
        int[] location=new int[2];anchor.getLocationOnScreen(location);
        int x=Math.max(dp(8),screenWidth-width-dp(10));
        int y=(int)(location[1]+localY)+dp(24);
        int screenHeight=getResources().getDisplayMetrics().heightPixels;
        if(y+dp(150)>screenHeight-dp(16))y=(int)(location[1]+localY)-dp(153);
        window.showAtLocation(sceneRoot,Gravity.NO_GRAVITY,x,Math.max(dp(25),y));
    }
    private boolean handleTextTap(ChunkAdapter.Holder holder,float tapX,float tapY,boolean shortTap){
        if(selectionFrom>=0){clearSelection();return true;}
        if(tapX<=dp(26)){
            java.util.ArrayList<ReaderAnnotationsStore.Annotation> onLine=notesAtLine(holder,tapY);
            java.util.ArrayList<ReaderBookmarks.Item> marks=bookmarksAtLine(holder,tapY);
            if(!onLine.isEmpty()&&!marks.isEmpty()){
                new SwipeDialogs.Builder(this).setTitle("Отметки в строке")
                    .setItems(new String[]{"Заметки ("+onLine.size()+")","Закладка"},(dialog,which)->{
                        if(which==0)showNoteChoices(onLine,holder.value,tapY);
                        else showBookmarkChoices(marks);
                    }).setNegativeButton("Отмена",null).show();
                return true;
            }
            if(!onLine.isEmpty()){showNoteChoices(onLine,holder.value,tapY);return true;}
            if(!marks.isEmpty()){showBookmarkChoices(marks);return true;}
        }
        boolean selectingWord=(mode==CURSOR)||(mode==NORMAL&&selecting)||(mode==RSVP&&!playing)||(mode==TTS);
        int tapped=wordAt(holder,tapX,tapY);
        boolean fullscreenTap=false;
        if(shortTap&&fullscreenPagesActive&&textList!=null){
            Rect bounds=new Rect(0,0,holder.value.getWidth(),holder.value.getHeight());
            textList.offsetDescendantRectToMyCoords(holder.value,bounds);
            fullscreenTap=fullscreenTapZone(bounds.left+tapX,bounds.top+tapY);
        }
        if(tapped>=0&&(mode==NORMAL&&!selecting||fullscreenTap)){
            java.util.ArrayList<ReaderAnnotationsStore.Annotation> onWord=new java.util.ArrayList<>();
            for(ReaderAnnotationsStore.Annotation note:annotations)
                if(!note.note.isEmpty()&&note.contains(tapped))onWord.add(note);
            if(!onWord.isEmpty()){showNoteChoices(onWord,holder.value,tapY);return true;}
        }
        if(fullscreenTap){setFullscreenPanels(!fullscreenPanelsShown,true);return true;}
        if(tapped<0||!selectingWord)return true;
        int old=index;selectedWordActive=true;
        abandonViewportPreview();
        if(mode==TTS)selectTtsWord(tapped);else index=tapped;
        if(mode==CURSOR){
            if(ttsScrollController!=null)ttsScrollController.cancel("WORD_SELECTED");
            if(playing&&!waitingForStart){handler.removeCallbacks(ticker);scheduleReadingTick(true);}
        }
        refreshHighlight(old);updateProgress();
        if(viewPages&&!isActiveWordVisible())positionReaderAtWord(index,viewportNavigationEpoch,0,false,false);
        saveLight(true);
        return true;
    }
    private void resolveNextTextWork(){
        if(docUri==null||docUri.isEmpty()||words.length==0)return;final String uri=docUri;final long ticket=++nextTextRequest;
        new Thread(()->{TaggedWork result=NextWorkResolver.next(getApplicationContext(),"text",TranslationLinks.canonical(this,uri));runOnUiThread(()->{
            if(ticket!=nextTextRequest||!uri.equals(docUri)||isDestroyed()||isFinishing())return;
            if(nextTextWork==null&&result==null||nextTextWork!=null&&result!=null&&nextTextWork.id.equals(result.id)&&nextTextWork.title.equals(result.title)&&nextTextWork.progress==result.progress)return;
            nextTextWork=result;if(chunkAdapter!=null&&chunks!=null&&chunks.size()>0)chunkAdapter.notifyItemChanged(chunks.size());
        });},"next-text-work").start();
    }
    private class ChunkAdapter extends RecyclerView.Adapter<ChunkAdapter.Holder> {
        class Holder extends RecyclerView.ViewHolder {
            final TextView value;
            final LinearLayout before,after;
            final ReaderInlineFrame inlineFrame;
            Spannable content;
            int boundChunk=-1;
            final ArrayList<Object> annotationSpans=new ArrayList<>();
            final ArrayList<Object> playbackSpans=new ArrayList<>();
            private long renderedAnnotations=-1L;
            private boolean decoratingAnnotations;
            private int renderedWord=-1,renderedMode=-1,renderedPortion=-1,renderedAppearance=-1;
            private boolean renderedSelected;
            private android.animation.ValueAnimator wordFade;
            private void stopWordFade(){
                if(wordFade!=null){wordFade.cancel();wordFade=null;}
            }
            private void clearSpans(ArrayList<Object> entries){
                for(Object span:entries)content.removeSpan(span);
                entries.clear();
            }
            Holder(LinearLayout wrapper,TextView t,LinearLayout before,ReaderInlineFrame inlineFrame,LinearLayout after){super(wrapper);value=t;this.before=before;this.inlineFrame=inlineFrame;this.after=after;}
            Holder(FrameLayout frame){super(frame);value=null;before=null;after=null;inlineFrame=null;}
            void highlight(int chunkId){
                if(content==null||value==null)return;
                BookChunkIndex.Chunk c=chunks.get(chunkId);
                if(renderedAnnotations!=annotationPaintVersion){
                    clearSpans(annotationSpans);
                    decoratingAnnotations=true;
                    renderAnnotations(this,c);
                    decoratingAnnotations=false;
                    renderedAnnotations=annotationPaintVersion;value.invalidate();
                }
                if(renderedWord==index&&renderedMode==mode&&renderedPortion==activePortion()
                        &&renderedSelected==selectedWordActive&&renderedAppearance==appearanceRevision)return;
                stopWordFade();
                clearSpans(playbackSpans);value.invalidate();
                renderedWord=index;renderedMode=mode;renderedPortion=activePortion();
                renderedSelected=selectedWordActive;renderedAppearance=appearanceRevision;
                if(words.length==0)return;
                int first=map.clamp(index);
                if(first<c.startWord||first>=c.endWord)return;
                int endWord=Math.min(c.endWord-1,Math.min(words.length-1,first+activePortion()-1));
                int from=map.starts[first]-c.startChar,to=map.ends[endWord]-c.startChar;
                if(from<0||to>content.length()||to<=from)return;
                if(mode==CURSOR){
                    if(cursorBackground!=NO_COLOR)span(new ReaderBackgroundSpan(cursorBackground),from,to);
                    if(cursorText!=NO_COLOR)span(new ForegroundColorSpan(cursorText),from,to);
                    if(cursorScale>100)span(new RelativeSizeSpan(cursorScale/100f),from,to);
                }else if(mode==TTS){
                    SentenceChunks.Chunk sentence=sentences().atWordRange(first);
                    if(sentence!=null){
                        int sentenceFrom=Math.max(0,sentence.fromChar-c.startChar);
                        int sentenceTo=Math.min(content.length(),sentence.toChar-c.startChar);
                        if(sentenceTo>sentenceFrom&&sentenceHighlightColor!=NO_COLOR){
                            int alpha=(sentenceHighlightOpacity*255+50)/100;
                            int shade=(sentenceHighlightColor&0x00ffffff)|(alpha<<24);
                            span(new ReaderBackgroundSpan(shade),sentenceFrom,sentenceTo);
                        }
                    }
                    // The word is stronger than the sentence background, using
                    // exact TTS range start when the engine provides WordBoundary.
                    if(ttsWordHighlightEnabled&&ttsWordHighlightColor!=NO_COLOR){
                    ReaderWordHighlightSpan word=new ReaderWordHighlightSpan(ttsWordHighlightColor,ttsWordHighlightOpacity);
                    word.useCanvas();span(word,from,to);
                    if(ReaderDiagnosticLog.detailedTts()&&lastLoggedHighlight!=first){
                        lastLoggedHighlight=first;
                        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL","HIGHLIGHT_APPLIED word="+first+" first="+isFirstSpokenWord(first)+" duration_ms="+highlightDurationMs);}
                    }
                    // A 70ms opacity transition softens the edge without delaying
                    // the WordBoundary or shifting the caret/scroll position.
                    boolean motionAllowed=android.os.Build.VERSION.SDK_INT<26
                        ||android.animation.ValueAnimator.areAnimatorsEnabled();
                    if(motionAllowed&&TtsWpm.rate(ReaderActivity.this)<3f
                            &&highlightDurationMs>=140L&&!isFirstSpokenWord(first)){
                        word.setOpacity(.63f);
                        wordFade=android.animation.ValueAnimator.ofFloat(.63f,1f);
                        wordFade.setDuration(Math.min(70L,highlightDurationMs/3L));
                        wordFade.addUpdateListener(a->{
                            word.setOpacity((Float)a.getAnimatedValue());
                            value.invalidate();
                        });
                        wordFade.start();
                    }
                    }
                }else if(mode==RSVP){
                    int selectedEnd=map.ends[first]-c.startChar;
                    if(rsvpAppearance.pauseBg!=NO_COLOR&&rsvpAppearance.pauseOpacity>0)span(new ReaderBackgroundSpan(ColorValue.opacity(rsvpAppearance.pauseBg,rsvpAppearance.pauseOpacity)),from,selectedEnd);
                    if(rsvpAppearance.pauseText!=NO_COLOR)span(new ForegroundColorSpan(rsvpAppearance.pauseText),from,selectedEnd);
                    if(rsvpAppearance.pauseScale>100)span(new RelativeSizeSpan(rsvpAppearance.pauseScale/100f),from,selectedEnd);
                }else if(mode==NORMAL&&selecting&&selectedWordActive){
                    if(normalSelectText!=NO_COLOR)span(new ForegroundColorSpan(normalSelectText),from,to);
                    if(normalSelectScale>100)span(new RelativeSizeSpan(normalSelectScale/100f),from,to);
                }
            }
            void span(Object obj,int first,int last){
                if(first<0||last>content.length()||first>=last)return;
                content.setSpan(obj,first,last,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                (decoratingAnnotations?annotationSpans:playbackSpans).add(obj);
            }
        }
        @Override public void onViewRecycled(Holder holder){holder.stopWordFade();if(holder.before!=null)holder.before.removeAllViews();if(holder.after!=null)holder.after.removeAllViews();super.onViewRecycled(holder);}
        @Override public int getItemViewType(int position){return position==0?1:0;}
        @Override public Holder onCreateViewHolder(android.view.ViewGroup parent,int type){
            if(type==1){FrameLayout headerSlot=new FrameLayout(ReaderActivity.this);
                headerSlot.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));
                return new Holder(headerSlot);}
            ReaderMarginMarksTextView item=new ReaderMarginMarksTextView(ReaderActivity.this);
            item.setTextSize(ReaderTypography.textSize(size));item.setTextColor(fg);item.setTypeface(type());
            ReaderTypography.apply(item,size,lineSpacingPercent);
            // Reserve a constant left gutter for annotations; total horizontal padding
            // stays 49 dp as before, preserving line wrapping regardless of marks.
            item.setPadding(dp(24),dp(7),dp(25),dp(7));
            LinearLayout wrapper=column();wrapper.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));LinearLayout before=column();wrapper.addView(before,new LinearLayout.LayoutParams(-1,-2));ReaderInlineFrame inlineFrame=new ReaderInlineFrame(ReaderActivity.this,item);wrapper.addView(inlineFrame,new LinearLayout.LayoutParams(-1,-2));
            LinearLayout after=column();wrapper.addView(after,new LinearLayout.LayoutParams(-1,-2));
            Holder holder=new Holder(wrapper,item,before,inlineFrame,after);
            // Reader-owned gestures: a long press opens the reader selection, not
            // TextView's native ActionMode. The RecyclerView may intercept drags
            // so ordinary vertical scrolling remains unaffected.
            item.setTextIsSelectable(false);
            item.setLongClickable(false);
            item.setClickable(true);
            final int slop=ViewConfiguration.get(ReaderActivity.this).getScaledTouchSlop();
            item.setOnTouchListener(new View.OnTouchListener(){
                final ReaderTextTouchPolicy touch=new ReaderTextTouchPolicy();
                float startX,startY;
                Runnable delayedLongPress;
                private void cancelLongPress(View view){
                    if(delayedLongPress!=null){view.removeCallbacks(delayedLongPress);delayedLongPress=null;}
                }
                @Override public boolean onTouch(View view,MotionEvent event){
                    int action=event.getActionMasked();
                    if(action==MotionEvent.ACTION_DOWN){
                        cancelLongPress(view);
                        int originalRow=holder.getBindingAdapterPosition();
                        startX=event.getX();startY=event.getY();
                        touch.down(event.getPointerId(0),originalRow,startX,startY);
                        delayedLongPress=()->{
                            delayedLongPress=null;
                            if(!touch.eligibleForLongPress(originalRow)||selectionDragging||userScrolling
                                ||holder.getBindingAdapterPosition()!=originalRow||!view.isAttachedToWindow())return;
                            int word=wordAt(holder,startX,startY);
                            if(word<0)return;
                            touch.consumeLongPress();
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                            beginTextSelection(word);
                        };
                        view.postDelayed(delayedLongPress,ViewConfiguration.getLongPressTimeout());
                        return true;
                    }
                    if(action==MotionEvent.ACTION_MOVE){
                        int at=event.getPointerCount()>0?0:-1;
                        if(at<0||!touch.move(event.getPointerId(at),event.getX(at),event.getY(at),slop))
                            cancelLongPress(view);
                        return true;
                    }
                    if(action==MotionEvent.ACTION_UP){
                        cancelLongPress(view);
                        boolean tap=event.getPointerCount()==1&&!userScrolling&&
                            touch.up(event.getPointerId(0),holder.getBindingAdapterPosition());
                        if(tap)handleTextTap(holder,event.getX(),event.getY(),event.getEventTime()-event.getDownTime()<ViewConfiguration.getLongPressTimeout());
                        return true;
                    }
                    if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN
                            ||action==MotionEvent.ACTION_POINTER_UP){
                        touch.cancel();cancelLongPress(view);return true;
                    }
                    return true;
                }
            });
            return holder;
        }
        @Override public void onBindViewHolder(Holder holder,int position){
            if(position==0){
                FrameLayout slot=(FrameLayout)holder.itemView;
                if(bookHeader.getParent() instanceof android.view.ViewGroup)
                    ((android.view.ViewGroup)bookHeader.getParent()).removeView(bookHeader);
                slot.addView(bookHeader,new FrameLayout.LayoutParams(-1,-2));return;
            }
            int chunkIndex=position-1;
            if(holder.renderedAppearance!=appearanceRevision){holder.value.setTextSize(ReaderTypography.textSize(size));holder.value.setTextColor(fg);
                holder.value.setTypeface(type());ReaderTypography.apply(holder.value,size,lineSpacingPercent);holder.renderedAnnotations=-1L;}
            BookChunkIndex.Chunk c=chunks.get(chunkIndex);
            // The illustration owns the spacing; remove the adjacent TextView padding.
            boolean imageAbove=imagesBeforeChunk.containsKey(chunkIndex);
            boolean imageBelow=imagesAfterChunk.containsKey(chunkIndex)||imagesBeforeChunk.containsKey(chunkIndex+1);
            holder.value.setPadding(dp(24),imageAbove?0:dp(7),dp(25),imageBelow?0:dp(7));
            String slice=body.substring(c.startChar,c.endChar);
            if(holder.boundChunk!=chunkIndex || holder.content==null
                    || !TextUtils.equals(holder.value.getText().toString(),slice)){
                holder.value.setText(slice,TextView.BufferType.SPANNABLE);
                holder.stopWordFade();
                holder.content=(Spannable)holder.value.getText();
                holder.annotationSpans.clear();holder.playbackSpans.clear();
                holder.renderedAnnotations=-1L;holder.renderedWord=-1;holder.renderedMode=-1;
                holder.boundChunk=chunkIndex;
            }
            holder.before.removeAllViews();holder.after.removeAllViews();
            addIllustrations(holder.before,imagesBeforeChunk.get(chunkIndex));addIllustrations(holder.after,imagesAfterChunk.get(chunkIndex));
            if(chunkIndex==chunks.size()-1&&nextTextWork!=null)holder.after.addView(new NextWorkCard(ReaderActivity.this,nextTextWork,null),new LinearLayout.LayoutParams(-1,-2));
            for(TranslationChapterCards.Card card:cardsByChunk.getOrDefault(chunkIndex,java.util.Collections.emptyList()))holder.before.addView(chapterTranslationCard(card));
            ArrayList<ReaderInlineFrame.Insert> inserts=new ArrayList<>();
            for(InlineTranslationStore.Item item:inlineByChunk.getOrDefault(chunkIndex,java.util.Collections.emptyList()))inserts.add(new ReaderInlineFrame.Insert(item.id,InlineLineGeometry.anchor(item.to,body.length())-c.startChar,inlineCard(item)));
            holder.inlineFrame.replace(inserts);
            holder.highlight(chunkIndex);
        }
        @Override public int getItemCount(){return chunks==null?0:chunks.size()+1;}
        void updateVisible(int chunkId){
            if(chunkId<0||chunkId>=getItemCount())return;
            RecyclerView.ViewHolder row=textList.findViewHolderForAdapterPosition(chunkId+1);
            if(row instanceof Holder)((Holder)row).highlight(chunkId);
        }
    }
    private boolean isFirstSpokenWord(int word){
        if(word<0||word>=words.length||!EdgeWordTimings.TOKENS.matcher(words[word]).find())return false;
        int start=sentences().beginning(word);
        for(int w=Math.max(0,start);w<word;w++)if(EdgeWordTimings.TOKENS.matcher(words[w]).find())return false;
        return true;
    }
    private void refreshHighlight(int previousWord){
        if(liveTranslation!=null||translationOpening)return;
        if(chunks==null||chunkAdapter==null||words.length==0)return;
        int current=chunks.chunkForWord(index),old=chunks.chunkForWord(previousWord);
        chunkAdapter.updateVisible(old);
        if(old!=current)chunkAdapter.updateVisible(current);
        if(mode==TTS&&ReaderDiagnosticLog.detailedTts()&&previousWord!=index&&textList!=null&&
                textList.findViewHolderForAdapterPosition(current+1)==null)
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL","HIGHLIGHT_ROW_UNAVAILABLE word="+index+" first="+isFirstSpokenWord(index));}
        lastHighlightedChunk=current;
    }
    private int readerOffset(int absoluteTop){return absoluteTop-(textList==null?0:textList.getPaddingTop());}
    private int readerTop(){return viewPages&&textList!=null?textList.getPaddingTop():dp(108);}
    private void updateReaderViewIcon(){
        if(toolbarViewAction==null)return;
        toolbarViewAction.setVisibility(mode==TTS?View.GONE:View.VISIBLE);
        toolbarViewAction.setImageResource(viewPages?R.drawable.ic_comic_mode_pages:R.drawable.ic_comic_mode_feed);
        toolbarViewAction.setBackground(shape(accent(),12));toolbarViewAction.setColorFilter(contrast(accent()));
        toolbarViewAction.setContentDescription(viewPages?"Режим просмотра: Страницы":"Режим просмотра: Лента");
    }
    private void chooseReaderView(){
        if(mode==TTS)return;
        UiNavigationSheet.showComicModes(this,viewPages?0:1,n->changeReaderView(n==0));
    }
    private void changeReaderView(boolean pages){
        if(mode==TTS||viewPages==pages)return;
        int row=layoutManager==null?-1:layoutManager.findFirstVisibleItemPosition();
        View first=row<0||layoutManager==null?null:layoutManager.findViewByPosition(row);
        int relative=first==null||textList==null?0:first.getTop()-textList.getPaddingTop();
        boolean ordinary=liveTranslation==null&&!translationOpening&&chunks!=null&&words.length>0;
        if(ordinary&&textList!=null&&textList.getVisibility()==View.VISIBLE)rememberVisibleViewport();
        int visible=viewportWord>=0?viewportWord:index;
        boolean keepFollow=!followSuspended;
        if(textList!=null){textList.stopScroll();textList.resetPages();}
        if(ttsScrollController!=null)ttsScrollController.cancel("VIEW_MODE_CHANGE");
        final long epoch=++viewportNavigationEpoch;restoringScroll=false;resumeTtsFollowEpoch=-1L;
        preferredPages=pages;viewPages=pages;prefs.edit().putBoolean(ReaderPageMath.MODE,pages).apply();updateReaderViewIcon();updateCursorScrollAction();
        setScrollControlsHidden(false);
        if(textList==null)return;
        textList.configure(pages,pageAnimation);
        syncPageFullscreen(false);applyFullscreenUi();
        if(liveTranslation!=null){if(row>=0)layoutManager.scrollToPositionWithOffset(row,relative);return;}
        if(!ordinary)return;
        if(mode==NORMAL){
            followSuspended=true; // Preserve the visible reading position when returning from settings.
            if(pages)prefs.edit().putInt(ReaderPageMath.POSITION+docUri,visible).apply();else prefs.edit().remove(ReaderPageMath.POSITION+docUri).apply();
            updateProgress();
        }else if(keepFollow){viewportWord=-1;updateChapterTitle();}
        // While audio is following, keep the current spoken word on screen, without seeking.
        int target=keepFollow&&(mode==TTS||mode==CURSOR)&&textList.getVisibility()==View.VISIBLE?index:visible;
        if(row==0&&target==0){layoutManager.scrollToPositionWithOffset(0,0);textList.setAlpha(1f);return;}
        if(textList.getVisibility()==View.VISIBLE){restoringScroll=true;long token=positionController.begin(epoch,SystemClock.uptimeMillis(),500);
            textList.postOnAnimation(()->alignPosition(target,epoch,token,0,Integer.MIN_VALUE,false,viewPages));}
    }
    private void beginPageBrowse(){
        if(liveTranslation!=null)return;
        viewportNavigationEpoch++;resumeTtsFollowEpoch=-1L;restoringScroll=false;
        initialPositionPending=false;positionController.cancel();
        if(ttsScrollController!=null)ttsScrollController.cancel("MANUAL_PAGE");
        chteicoTouch();followSuspended=true;userScrolling=false;manualViewportMovement=false;
        if(mode==RSVP)stop();
    }
    private void finishPageBrowse(boolean moved){
        if(liveTranslation!=null){liveTranslation.persistPosition();liveChrome(liveTranslation);return;}
        if(!moved)return;
        int before=viewportWord>=0?viewportWord:index;rememberVisibleViewport();
        long now=SystemClock.elapsedRealtime();int delta=viewportWord-before;
        if(mode==NORMAL&&chteicoLastNormalCredit>0&&now-chteicoLastNormalCredit>=2000&&delta>0&&delta<=250){
            int plausible=(int)Math.min(250,(now-chteicoLastNormalCredit)*10/1000);if(delta<=plausible)chteicoPendingWords+=delta;
        }
        chteicoLastNormalCredit=now;
        if(viewPages&&mode==NORMAL&&!docUri.isEmpty())prefs.edit().putInt(ReaderPageMath.POSITION+docUri,viewportWord).apply();
        if(mode==TTS)updateFloatingCaption();updateProgress();saveLight(true);
    }
    private void followReaderPage(boolean explicit){
        if(textList==null||textList.getVisibility()!=View.VISIBLE||readerWasPaused||(!explicit&&restoringScroll))return;
        if(textList.gestureActive()||isActiveWordVisible())return;
        ReaderTtsScrollController.WordLocation loc=ttsWordLocation(index);
        if(!explicit&&loc!=null){
            int last=layoutManager.findLastVisibleItemPosition();
            boolean next=loc.hasPosition?loc.centerY>=textList.pageBottom():loc.adapterPosition==last+1;
            if(next&&textList.turn(1,false)){if(isActiveWordVisible())return;}
        }
        textList.resetPages();restoringScroll=true;positionReaderAtWord(index,viewportNavigationEpoch,0,false,false);
    }
    private void updateCursorScrollAction(){
        if(cursorScrollAction==null)return;
        cursorScrollAction.setVisibility(mode==CURSOR&&!viewPages?View.VISIBLE:View.GONE);
        cursorScrollAction.setImageResource(cursorAutoScroll?R.drawable.ic_cursor_scroll_auto:R.drawable.ic_cursor_scroll_manual);
        int color=cursorAutoScroll?accent():buttonBg();
        cursorScrollAction.setBackground(shape(color,12));cursorScrollAction.setColorFilter(contrast(color));
        cursorScrollAction.setContentDescription(cursorAutoScroll?"Автопрокрутка. Выбрать режим прокрутки":"Ручная прокрутка. Выбрать режим прокрутки");
    }
    private void chooseCursorScroll(){
        if(mode!=CURSOR||viewPages)return;
        UiNavigationSheet.showCursorScrollModes(this,cursorAutoScroll?0:1,n->{
            if(mode!=CURSOR||cursorAutoScroll==(n==0))return;
            cursorAutoScroll=n==0;prefs.edit().putBoolean(CursorReadingPolicy.AUTO,cursorAutoScroll).apply();
            viewportNavigationEpoch++;restoringScroll=false;
            if(ttsScrollController!=null)ttsScrollController.cancel("SCROLL_MODE_CHANGE");
            if(textList!=null)textList.stopScroll();
            updateCursorScrollAction();{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("CURSOR_SCROLL","MODE auto="+cursorAutoScroll);}
            if(cursorAutoScroll&&playing&&selectionFrom<0)returnToActiveWord();
        });
    }
    private void layoutBottomTimer(){
        if(bottomBar==null||toolbarSleepAction==null||toolbarWpm==null)return;
        int width=bottomBar.getWidth()>0?bottomBar.getWidth():getResources().getDisplayMetrics().widthPixels-dp(16);
        int side=Math.max(dp(32),Math.min(dp(44),(width/2-dp(35)-dp(7))/2));
        if(!(toolbarSleepAction.getLayoutParams() instanceof FrameLayout.LayoutParams)||!(toolbarWpm.getLayoutParams() instanceof FrameLayout.LayoutParams))return;
        FrameLayout.LayoutParams timer=(FrameLayout.LayoutParams)toolbarSleepAction.getLayoutParams();int margin=dp(2);
        if(timer.width!=side||timer.rightMargin!=margin){timer.width=side;timer.rightMargin=margin;toolbarSleepAction.setLayoutParams(timer);}
        FrameLayout.LayoutParams speed=(FrameLayout.LayoutParams)toolbarWpm.getLayoutParams();int speedMargin=side+dp(7);
        if(speed.width!=side||speed.rightMargin!=speedMargin){speed.width=side;speed.rightMargin=speedMargin;toolbarWpm.setLayoutParams(speed);}
    }
    private void setScrollControlsHidden(boolean hidden){
        scrollControlsHidden=hidden;applyScrollControlsVisibility();
    }
    private void applyScrollControlsVisibility(){
        if(controls!=null){
            boolean available=mode!=NORMAL&&liveTranslation==null;
            int visibility=!available?View.GONE:(fullscreenPagesActive||mode==RSVP&&playing||ReaderScrollControls.visible(hidePlayOnScroll,scrollControlsHidden))?View.VISIBLE:View.INVISIBLE;
            if(controls.getVisibility()!=visibility)controls.setVisibility(visibility);
        }
        if(toolbarSleepAction!=null){
            int visibility=(fullscreenPagesActive||mode==RSVP&&playing||ReaderScrollControls.visible(hideSleepOnScroll,scrollControlsHidden))?View.VISIBLE:View.INVISIBLE;
            if(toolbarSleepAction.getVisibility()!=visibility)toolbarSleepAction.setVisibility(visibility);
        }
    }
    private void updateModeUI(){
        applyEffectivePages();
        if(rsvpPane==null)return;
        updateCursorScrollAction();updateReaderViewIcon();
        rsvpPane.setVisibility(mode==RSVP&&playing?View.VISIBLE:View.GONE);
        if(focusLines!=null){focusLines.setVisibility(mode==RSVP&&focusLinesEnabled?View.VISIBLE:View.GONE);focusLines.configure(focusLinesEnabled&&mode==RSVP,lineColor,fg,linePosition);}
        if(modeIcon!=null){modeIcon.setImageResource(modeDrawable());modeIcon.setColorFilter(contrast(buttonBg()));}
        if(toolbarModeAction!=null){toolbarModeAction.setImageResource(modeDrawable());
            toolbarModeAction.setBackground(shape(accent(),12));toolbarModeAction.setColorFilter(contrast(accent()));}
        if(speedView!=null)speedView.setText(String.valueOf(mode==TTS?TtsWpm.get(this):wpm));
        if(selectWordButton!=null){selectWordButton.setVisibility(mode==NORMAL?View.VISIBLE:View.GONE);updateSelectWordButton();}
        if(toolbarEngineContainer!=null)toolbarEngineContainer.setVisibility(mode==TTS?View.VISIBLE:View.GONE);
        if(toolbarEngineAction!=null){toolbarEngineAction.setBackground(shape(accent(),12));
            toolbarEngineAction.setColorFilter(contrast(accent()));}
        refreshActiveTtsIcon();
        if(toolbarVoiceAction!=null)toolbarVoiceAction.setVisibility(mode==TTS?View.VISIBLE:View.GONE);
        if(toolbarSleepAction!=null){layoutBottomTimer();updateSleepTimerBadge();}
        if(toolbarWpm!=null)toolbarWpm.setVisibility(mode==NORMAL?View.GONE:View.VISIBLE);
        if(contentsAction!=null){contentsAction.setBackground(shape(buttonBg(),13));
            if(contentsIcon!=null){contentsIcon.setBackground(shape(accent(),12));
                contentsIcon.setColorFilter(contrast(accent()));}
            if(progressView!=null)progressView.setTextColor(contrast(buttonBg()));}
        if(toolbarWpm!=null){toolbarWpm.setBackground(shape(buttonBg(),12));
            if(speedView!=null)speedView.setTextColor(contrast(buttonBg()));}
        ReaderToolbarController.measure(toolbar,toolbarSpacer);
        applyScrollControlsVisibility();
        if(speedPanel!=null)speedPanel.setVisibility(mode==NORMAL?View.GONE:View.VISIBLE);
        if(toolbarWpm!=null)toolbarWpm.setVisibility(mode==NORMAL?View.GONE:View.VISIBLE);
        if(textList!=null)textList.setVisibility(mode==RSVP&&playing?View.GONE:View.VISIBLE);
        if(mode==RSVP)updateWord();
        refreshHighlight(index);updateProgress();applyFullscreenUi();
    }
    private boolean fullscreenSwipeAllowed(){
        return fullscreenPagesActive&&ReaderFullscreen.swipeControls(mode,playing)&&!translationOpening&&!selectionDragging&&selectionFrom<0;
    }
    private boolean fullscreenTapZone(float x,float y){
        if(!fullscreenPagesActive||textList==null||translationOpening||selectionDragging||selectionFrom>=0)return false;
        // With the top overlay open, its own buttons retain their touch targets.
        // The upper toggle zone moves immediately below that overlay, not the page.
        int upperStart=fullscreenPanelsShown&&toolbarStack!=null?toolbarStack.getHeight():0;
        return ReaderFullscreen.tapZone(mode,selecting,x,y,textList.getWidth(),textList.getHeight(),upperStart,dp(64));
    }
    private boolean toggleFullscreenAt(float x,float y){
        if(!fullscreenTapZone(x,y))return false;
        setFullscreenPanels(!fullscreenPanelsShown,true);return true;
    }
    private void togglePageFullscreen(){
        if(!viewPages||mode==TTS||mode==RSVP&&playing||translationOpening||textList==null)return;
        preferredFullscreen=!preferredFullscreen;prefs.edit().putBoolean(ReaderFullscreen.ENABLED,preferredFullscreen).apply();
        syncPageFullscreen(true);applyFullscreenUi();
        if(preferredFullscreen)Toast.makeText(this,mode==NORMAL?(selecting?"Коснитесь верхней центральной области для вызова панелей":"Коснитесь центра или верхней части экрана для вызова панелей"):"Свайп пальцем снизу вверх скрывает панели, сверху вниз показывает",Toast.LENGTH_SHORT).show();
    }
    /** Called only for a real geometry transition; temporary chrome never reaches this method. */
    private void syncPageFullscreen(boolean preserveAnchor){
        if(textList==null||readingFrame==null||root==null||bottomBar==null||words.length==0)return;
        boolean target=!translationOpening&&ReaderFullscreen.active(preferredFullscreen,viewPages,mode,playing);
        if(target==fullscreenPagesActive)return;
        int row=-1,relative=0,anchor=-1;
        final int oldWidth=textList.getWidth();
        if(preserveAnchor&&layoutManager!=null&&textList.getVisibility()==View.VISIBLE&&!restoringScroll){
            row=layoutManager.findFirstVisibleItemPosition();
            View first=row<0?null:layoutManager.findViewByPosition(row);
            if(first!=null)relative=first.getTop()-textList.getPaddingTop();
            if(liveTranslation==null&&row>0)anchor=mode==CURSOR&&playing&&!followSuspended?index:visiblePageWord();
        }
        if(anchor>=0&&mode==NORMAL){viewportWord=anchor;followSuspended=true;
            if(!docUri.isEmpty())prefs.edit().putInt(ReaderPageMath.POSITION+docUri,anchor).apply();}
        fullscreenPagesActive=target;
        textList.configureFullscreen(target);
        // Both normal and fullscreen pages have a fixed viewport while transient controls appear.
        applySystemBars(target);
        toolbarExpanded=true;scrollControlsHidden=false;
        if(contentsAction!=null)contentsAction.setVisibility(View.VISIBLE);
        ReaderToolbarController.reset(toolbarStack);
        setFullscreenPanels(!target,false);
        if(row>=0&&layoutManager!=null){
            if(ttsScrollController!=null)ttsScrollController.cancel("FULLSCREEN_REFLOW");
            final long epoch=++viewportNavigationEpoch;
            layoutManager.scrollToPositionWithOffset(row,relative);
            if(anchor>=0){
                // A vertical-only reflow keeps the exact row offset, including a partially
                // visible cover, paragraph or inline translation. If the safe width changes
                // (e.g. side navigation in landscape), restore the actual text word instead.
                final int word=anchor;final ReaderPageList list=textList;restoringScroll=true;
                final long token=positionController.begin(epoch,SystemClock.uptimeMillis(),500);
                final ViewTreeObserver observer=list.getViewTreeObserver();
                observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
                    @Override public boolean onPreDraw(){
                        ViewTreeObserver current=list.getViewTreeObserver();
                        if(current.isAlive())current.removeOnPreDrawListener(this);
                        if(list!=textList||epoch!=viewportNavigationEpoch||!positionController.owns(epoch,token)||isDestroyed()||isFinishing())return true;
                        if(list.getWidth()!=oldWidth||mode==CURSOR&&playing&&!followSuspended){
                            alignPosition(mode==CURSOR&&playing&&!followSuspended?index:word,epoch,token,0,Integer.MIN_VALUE,false,viewPages);
                            return !positionController.blocksDraw(epoch,SystemClock.uptimeMillis());
                        }
                        finishPosition(epoch,token);return true;
                    }
                });
            }
        }
        updateProgress();
    }
    private void setFullscreenPanels(boolean shown,boolean animated){
        if(!fullscreenPagesActive)shown=true;
        if(animated&&fullscreenPanelsShown==shown)return;
        fullscreenPanelsShown=shown;
        applyScrollControlsVisibility();
        setFullscreenOverlay(toolbarStack,shown,animated);
        setFullscreenOverlay(bottomBar,shown,animated);
    }
    private void setRsvpPanels(boolean shown,boolean animated){
        if(mode!=RSVP||!playing)return;
        if(animated&&rsvpChromeShown==shown)return;
        rsvpChromeShown=shown;
        applyScrollControlsVisibility();setFullscreenOverlay(toolbarStack,shown,animated);setFullscreenOverlay(bottomBar,shown,animated);
    }
    private void setFullscreenOverlay(View panel,boolean shown,boolean animated){
        if(panel==null)return;
        panel.animate().cancel();panel.setTranslationY(0f);
        if(!animated||Build.VERSION.SDK_INT>=26&&!android.animation.ValueAnimator.areAnimatorsEnabled()){
            panel.setAlpha(shown?1f:0f);panel.setVisibility(shown?View.VISIBLE:View.INVISIBLE);return;
        }
        if(shown&&panel.getVisibility()!=View.VISIBLE)panel.setAlpha(0f);
        panel.setVisibility(View.VISIBLE);
        panel.animate().alpha(shown?1f:0f).setDuration(180).withEndAction(()->{
            if((fullscreenPagesActive&&!fullscreenPanelsShown)||(mode==RSVP&&playing&&!rsvpChromeShown))panel.setVisibility(View.INVISIBLE);
        }).start();
    }
    /** The reader content never changes size when floating controls are shown/hidden. */
    private void applyFullscreenUi(){
        if(root==null||words.length==0||readingFrame==null)return;
        syncPageFullscreen(false);
        if(mode==RSVP&&playing){setRsvpPanels(rsvpChromeShown,false);}
        else if(!fullscreenPagesActive&&toolbarStack!=null){toolbarStack.animate().cancel();toolbarStack.setAlpha(1f);toolbarStack.setVisibility(toolbarExpanded?View.VISIBLE:View.INVISIBLE);}
        if(modeRow!=null)modeRow.setVisibility(View.GONE);
        applyScrollControlsVisibility();
        if(!fullscreenPagesActive&&!(mode==RSVP&&playing)&&bottomBar!=null){bottomBar.animate().cancel();bottomBar.setAlpha(1f);bottomBar.setVisibility(View.VISIBLE);}
        if(toolbarWpm!=null)toolbarWpm.setVisibility(mode==NORMAL?View.GONE:View.VISIBLE);
        if(floatingPlayButton!=null)floatingPlayButton.setVisibility(View.GONE);
        if(mode==RSVP&&playing&&textList!=null)textList.setVisibility(View.GONE);
        if(rsvpPane!=null){
            LinearLayout.LayoutParams paneLp=(LinearLayout.LayoutParams)rsvpPane.getLayoutParams();
            if(paneLp!=null){
                int wantedHeight=mode==RSVP&&playing?0:dp(192);float wantedWeight=mode==RSVP&&playing?1f:0f;
                if(paneLp.height!=wantedHeight||paneLp.weight!=wantedWeight||paneLp.bottomMargin!=0){
                    paneLp.height=wantedHeight;paneLp.weight=wantedWeight;paneLp.bottomMargin=0;rsvpPane.setLayoutParams(paneLp);
                }
            }
        }
        root.setPadding(0,0,0,0);
        readingFrame.setPadding(0,0,0,0);
        readingFrame.setBackgroundColor(bg);
        SafeSystemBars.matchBackground(this,bg);
    }
    // Fullscreen pages leave the existing playback handlers intact;
    // the RSVP, cursor and TTS playback controls must retain their handlers.
    private void removeCountdownRing(){
        if(countdownRing==null)return;
        ViewGroup parent=(ViewGroup)countdownRing.getParent();
        if(parent!=null)parent.removeView(countdownRing);
        countdownRing=null;
    }
    private void showCountdownRing(int seconds){
        removeCountdownRing();
        if(sceneRoot==null)return;
        countdownRing=new CountdownRingView(this,seconds,accent());
        if(mode==RSVP&&rsvpPane!=null){
            int focusHeight=focusLinesEnabled?dp(90):0;
            int wordHeight=wordView==null?dp(size):Math.max(Math.round(wordView.getTextSize()*1.25f),dp(size));
            int diameter=Math.max(dp(65),Math.max(focusHeight,wordHeight)+dp(30));
            rsvpPane.addView(countdownRing,0,new FrameLayout.LayoutParams(diameter,diameter,Gravity.CENTER));
        }else{
            sceneRoot.addView(countdownRing,new FrameLayout.LayoutParams(dp(124),dp(124),Gravity.CENTER));
        }
    }
    private void setRsvpContextVisible(boolean visible){
        if(textList==null||mode!=RSVP)return;
        if(textList.getVisibility()==(visible?View.VISIBLE:View.GONE))return;
        textList.setVisibility(visible?View.VISIBLE:View.GONE);
        // Never snap back to an old word when the RSVP context becomes visible.
    }
    private void stepRsvpByScroll(int dy){
        if(words.length==0||dy==0)return;
        int threshold=Math.max(6,dp(8));
        scrollWordAccumulator+=dy;
        int old=index;
        while(scrollWordAccumulator>=threshold&&index<words.length-1){
            index++;scrollWordAccumulator-=threshold;
        }
        while(scrollWordAccumulator<=-threshold&&index>0){
            index--;scrollWordAccumulator+=threshold;
        }
        if(old!=index){
            updateWord();refreshHighlight(old);updateProgress();saveLight(false);
        }
    }
    private void updateSelectWordButton(){
        if(selectWordButton==null)return;
        int background=selecting?accent():buttonBg();
        selectWordButton.setBackground(shape(background,14));
        selectWordButton.setColorFilter(contrast(background));
        selectWordButton.setAlpha(selecting?1f:.9f);
    }
    private String lastEdgeProgressStatus="";
    private static void setReaderText(TextView view,String value){if(view!=null&&!TextUtils.equals(view.getText(),value))view.setText(value);}
    private void updateProgress(){
        if(liveTranslation!=null){liveChrome(liveTranslation);return;}if(translationOpening)return;
        if(progressView==null||words.length==0)return;
        int displayedWord=viewPages&&mode==NORMAL&&viewportWord>=0?viewportWord:index;
        int percent=(int)((displayedWord+1L)*100/words.length);
        if(mode==TTS){
            String status=edgeProgressStatus();
            lastEdgeProgressStatus=status;
            if(!status.isEmpty()){setReaderText(progressView,status);return;}
            int rate=Math.max(100,TtsWpm.get(this));
            long elapsed=index*60L/rate,total=words.length*60L/rate;
            setReaderText(progressView,formatReadingTime(elapsed)+" / "+formatReadingTime(total)+" · "+percent+"%");
        }else{
            setReaderText(progressView,(displayedWord+1)+" / "+words.length+" слов · "+percent+"%");
        }
    }
    private String edgeProgressStatus(){
        if(mode==TTS&&!ttsLocal&&!backupTtsForThisBook()&&ttsStreamer!=null&&
                docUri!=null&&docUri.equals(ttsStreamer.bookUri()))return ttsStreamer.playbackStatus();
        return "";
    }
    private String formatReadingTime(long seconds){
        return (seconds/3600)+" ч "+((seconds%3600)/60)+" м";
    }
    private void updatePlayButton(){
        boolean active=mode==TTS?ttsCurrentlyPlaying():playing;
        if(mode==TTS){lastRenderedTtsPlayState=active;playStateRendered=true;}
        AudioPlaybackService local=AudioPlaybackService.instance;
        boolean waiting=mode==TTS && (
            (!ttsLocal&&!backupTtsForThisBook()&&ttsPlayer!=null
                &&ttsPlayer.playRequested()&&!ttsPlayer.isPlaying())
            || (local!=null&&(ttsLocal||backupTtsForThisBook())&&local.isWaitingForAudio()));
        LoadingPlayIcon.show(playIcon,waiting,active?R.drawable.ic_pause:R.drawable.ic_play);
        LoadingPlayIcon.show(floatingPlayIcon,waiting,active?R.drawable.ic_pause:R.drawable.ic_play);
    }
    private void jumpToPlaybackPosition(){
        if(mode==NORMAL||words.length==0||liveTranslation!=null||translationOpening)return;
        if(mode==RSVP&&playing){abandonViewportPreview();return;} // the current word is already displayed
        abandonViewportPreview();
        if(ttsFloatingCaption!=null)ttsFloatingCaption.setVisibility(View.GONE);
        if(textList==null||textList.getVisibility()!=View.VISIBLE)return;
        textList.stopScroll();if(ttsScrollController!=null)ttsScrollController.cancel("LONG_PRESS_RETURN");
        if(!textList.isLayoutRequested()&&isActiveWordVisible())return;
        restoringScroll=true;positionReaderAtWord(index,viewportNavigationEpoch,0,false,false);
    }
    private void togglePlayback(){
        if(liveTranslation!=null){liveTranslation.openReady(TTS);return;}if(translationOpening)return;
        chteicoTouch();
        if(mode==TTS){toggleTtsPlayback();return;}
        if(mode==NORMAL||words.length==0)return;
        if(playing){stop();saveLight(true);return;}
        returnToActiveWord();
        playing=true;waitingForStart=false;
        handler.removeCallbacks(ticker);handler.removeCallbacks(beginDelayedReading);
        if(mode==RSVP){
            rsvpChromeShown=true;
            setRsvpContextVisible(false);
            if(rsvpPane!=null)rsvpPane.setVisibility(View.VISIBLE);
        }
        updatePlayButton();applyFullscreenUi();
        int seconds=mode==RSVP&&delayRsvpEnabled?delayRsvpSeconds:
            mode==CURSOR&&delayCursorEnabled?delayCursorSeconds:0;
        if(seconds>0){
            waitingForStart=true;
            showCountdownRing(seconds);
            handler.postDelayed(beginDelayedReading,seconds*1000L);
        }else{
            syncReaderSleep();scheduleReadingTick(true);
        }
    }
    private void stop(){
        boolean pausedRsvpPage=viewPages&&mode==RSVP&&playing&&!readerWasPaused&&!followSuspended;
        playing=false;rsvpChromeShown=true;waitingForStart=false;cursorTickDue=0L;
        if(readerSleepClock!=null&&mode!=TTS&&mode!=NORMAL&&readerSleepClock.tick(false))ReaderSleepNotice.publish(this,docUri);
        if(mode==CURSOR){
            if(ttsScrollController!=null)ttsScrollController.cancel("PLAYBACK_STOPPED");
            // Cancel pending explicit positioning as well; do not cancel the user's drag/fling.
            if(!readerWasPaused){viewportNavigationEpoch++;restoringScroll=false;}
            if(textList!=null&&!userScrolling)textList.stopScroll();
        }
        handler.removeCallbacks(ticker);handler.removeCallbacks(beginDelayedReading);
        removeCountdownRing();updatePlayButton();setRsvpContextVisible(true);
        if(rsvpPane!=null)rsvpPane.setVisibility(View.GONE);
        applyFullscreenUi();
        refreshHighlight(index); // The current word remains marked after stopping RSVP.
        if(pausedRsvpPage&&textList!=null){final ReaderPageList list=textList;final long epoch=viewportNavigationEpoch;
            list.postOnAnimation(()->{if(textList==list&&epoch==viewportNavigationEpoch&&mode==RSVP&&!playing&&!followSuspended)followReaderPage(true);});}
    }

    private class CountdownRingView extends View {
        private final Paint ring=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long started=SystemClock.uptimeMillis(),duration;
        CountdownRingView(Context ctx,int seconds,int color){super(ctx);
            duration=Math.max(1,seconds)*1000L;
            ring.setColor(Color.argb(165,Color.red(color),Color.green(color),Color.blue(color)));
            ring.setStyle(Paint.Style.STROKE);ring.setStrokeWidth(dp(5));
            ring.setStrokeCap(Paint.Cap.ROUND);
            setClickable(false);setFocusable(false);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);
            long elapsed=Math.min(duration,Math.max(0,SystemClock.uptimeMillis()-started));
            float remaining=1f-elapsed/(float)duration;
            if(remaining<=0)return;
            float inset=ring.getStrokeWidth()/2f+dp(2);
            // One complete contour initially. Its leading edge erases clockwise from 12 o'clock.
            float progress=1f-remaining;
            canvas.drawArc(inset,inset,getWidth()-inset,getHeight()-inset,
                -90f+360f*progress,360f*remaining,false,ring);
            postInvalidateDelayed(16);
        }
    }
    private void applySystemBars(boolean immersive){
        SafeSystemBars.matchBackground(this,bg);
        SafeSystemBars.readerFullscreen(this,immersive,!readerWasPaused&&!isFinishing()&&!isDestroyed());
    }
    @Override public void onWindowFocusChanged(boolean hasFocus){
        super.onWindowFocusChanged(hasFocus);
        if(hasFocus&&fullscreenPagesActive&&!readerWasPaused)applySystemBars(true);
    }
    private void changeSpeed(int delta){wpm=Math.max(100,Math.min(1000,wpm+delta));if(speedView!=null)speedView.setText(String.valueOf(wpm));saveLight(true);
        if(playing&&!waitingForStart){handler.removeCallbacks(ticker);scheduleReadingTick(true);}}
    private boolean paragraphAfter(int word){return word<words.length-1&&body.substring(map.ends[word],map.starts[word+1]).contains("\n\n");}
    private long delayForPortion(int first,int count){
        if(mode==CURSOR&&first>=0&&first<words.length)return CursorReadingPolicy.delay(wpm,words[first],cursorPauses[3]>0&&paragraphAfter(first),cursorPauses);
        long base=ReadingWordMap.delayMillis(wpm,count);double extra=0;
        for(int i=first;i<Math.min(words.length,first+count);i++){
            String value=words[i];
            if(pauseLongPercent>0&&value.length()>=12)extra+=pauseLongPercent/100.0;
            if(pausePunctuationPercent>0&&value.matches(".*[,;:—–]$"))extra+=pausePunctuationPercent/100.0;
            if(pauseSentencePercent>0&&(value.endsWith(".")||value.endsWith("!")||value.endsWith("?")||value.endsWith("…")||value.endsWith("»")))extra+=pauseSentencePercent/100.0;
            if(pauseParagraphPercent>0&&paragraphAfter(i))extra+=pauseParagraphPercent/100.0;
        }
        return (long)(base*(1+extra/Math.max(1,count)));
    }
    private void updateWord(){
        if(wordView==null||words.length==0)return;
        int count=Math.min(portion,words.length-index);StringBuilder display=new StringBuilder();
        for(int i=0;i<count;i++){if(i>0)display.append(' ');display.append(words[index+i]);}
        SpannableString span=new SpannableString(display.toString());
        wordView.setTextColor(rsvpAppearance.wordText==NO_COLOR?fg:rsvpAppearance.wordText);
        if(rsvpAppearance.wordBg!=NO_COLOR&&span.length()>0)span.setSpan(new ReaderBackgroundSpan(rsvpAppearance.wordBg),0,span.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if(focusPoint&&focusColor!=NO_COLOR){
            int chosen=Math.max(0,(count-1)/2),start=0;
            for(int i=0;i<chosen;i++)start+=words[index+i].length()+1;
            int offset=start+ReadingWordMap.orp(words[index+chosen].length());
            if(offset>=0&&offset<span.length())span.setSpan(new ForegroundColorSpan(focusColor),offset,offset+1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        wordView.setTextSize(size);wordView.setTypeface(ReaderFontLibrary.rsvp(this,prefs));wordView.setText(span);
        if(focusLines!=null)focusLines.configure(focusLinesEnabled&&mode==RSVP,lineColor,fg,linePosition);updateProgress();
    }
    private void updateChapterTitle(){
        if(liveTranslation!=null){liveChrome(liveTranslation);return;}if(translationOpening)return;
        if(toolbarBookName==null)return;
        int at=mode==TTS?index:(viewportWord>=0?viewportWord:index);
        int charAt=map.starts.length>0?map.starts[map.clamp(at)]:-1;
        BookChapterIndex.Chapter shown=charAt>=0?actualChapters.atChar(charAt):null;
        String name=shown==null?"":shown.title;
        setReaderText(toolbarBookName,title+(name.isEmpty()?"":" · "+name));
    }
    private int chapterForWord(int word){
        if(chapters==null||map.starts.length==0)return -1;
        int pos=map.starts[map.clamp(word)],result=-1;
        for(int i=0;i<chapters.size();i++)if(chapters.get(i).startChar<=pos)result=i;
        return result;
    }
    /** Human-readable chapter label for the shared reading cursor.
     * chapterForWord() is an int TOC index, not a title to store in library metadata.
     */
    private String chapterTitleForWord(int word){
        if(map.starts.length==0)return "";
        BookChapterIndex.Chapter chapter=actualChapters.atChar(map.starts[map.clamp(word)]);
        if(chapter!=null&&chapter.title!=null&&!chapter.title.trim().isEmpty())return chapter.title;
        int chapterIndex=chapterForWord(word);
        return chapterIndex>=0?"Глава "+(chapterIndex+1):"";
    }
    /** Get the line centre in RecyclerView coordinates, not in the nested TextView.
     * Both the floating caption and TTS follow must use the same geometry.
     */
    private ReaderTtsScrollController.WordLocation ttsWordLocation(int word){
        if(textList==null||layoutManager==null||chunks==null||words.length==0)return null;
        int clamped=map.clamp(word);
        int chunk=chunks.chunkForWord(clamped);
        int position=chunk+1;
        RecyclerView.ViewHolder holder=textList.findViewHolderForAdapterPosition(position);
        if(!(holder instanceof ChunkAdapter.Holder))
            return new ReaderTtsScrollController.WordLocation(position,0,false);
        TextView value=((ChunkAdapter.Holder)holder).value;
        if(value==null||value.getLayout()==null||value.getWidth()==0)
            return new ReaderTtsScrollController.WordLocation(position,0,false);
        android.text.Layout lines=value.getLayout();
        int charOffset=Math.max(0,Math.min(Math.max(0,value.length()-1),
            map.starts[clamped]-chunks.get(chunk).startChar));
        int line=lines.getLineForOffset(charOffset);
        android.graphics.Rect bounds=new android.graphics.Rect(0,0,value.getWidth(),value.getHeight());
        textList.offsetDescendantRectToMyCoords(value,bounds);
        int center=bounds.top+value.getTotalPaddingTop()
            +ReaderInlineFrame.lineCenter(value,lines,line)-value.getScrollY();
        return new ReaderTtsScrollController.WordLocation(position,center,true);
    }
    private int[] wordLineBounds(int word){
        if(textList==null||layoutManager==null||chunks==null||words.length==0)return null;
        int target=map.clamp(word),chunk=chunks.chunkForWord(target);
        RecyclerView.ViewHolder raw=textList.findViewHolderForAdapterPosition(chunk+1);
        if(!(raw instanceof ChunkAdapter.Holder))return null;
        ChunkAdapter.Holder h=(ChunkAdapter.Holder)raw;TextView value=h.value;
        if(value==null||value.getLayout()==null||value.getWidth()==0||h.boundChunk!=chunk)return null;
        android.text.Layout lines=value.getLayout();
        int offset=Math.max(0,Math.min(Math.max(0,value.length()-1),map.starts[target]-chunks.get(chunk).startChar));
        int line=lines.getLineForOffset(offset);
        android.graphics.Rect bounds=new android.graphics.Rect(0,0,value.getWidth(),value.getHeight());
        textList.offsetDescendantRectToMyCoords(value,bounds);
        int base=bounds.top+value.getTotalPaddingTop()+ReaderInlineFrame.shift(value,line)-value.getScrollY();
        return new int[]{base+lines.getLineTop(line),base+lines.getLineBottom(line)};
    }
    private boolean isActiveWordVisible(){
        if(textList==null)return false;
        int[] line=wordLineBounds(index);
        return line!=null&&ReaderPositionController.fullyVisible(line[0],line[1],viewPages?textList.getPaddingTop():dp(85),viewPages?textList.pageBottom():textList.getHeight()-dp(90));
    }
    private int defaultPositionAnchor(){return viewPages?textList.getPaddingTop():dp(88)+Math.max(1,textList.getHeight()-dp(184))/2;}
    private void finishPosition(long epoch,long token){
        if(epoch!=viewportNavigationEpoch||!positionController.finish(epoch,token))return;
        restoringScroll=false;initialPositionPending=false;
        if(textList!=null){textList.setAlpha(1f);textList.invalidate();}
        updateFloatingCaption();
    }
    /** Shared bounded position transaction. Only the current request may commit or reveal. */
    private void positionReaderAtWord(int word,long epoch,int attempt,boolean reveal,boolean smoothFinish){
        if(epoch!=viewportNavigationEpoch||textList==null||layoutManager==null||chunks==null||words.length==0||liveTranslation!=null||translationOpening||isFinishing())return;
        if(readerWasPaused&&(mode==TTS||mode==CURSOR)&&!reveal)return;
        initialPositionPending=false;restoringScroll=true;
        long token=positionController.begin(epoch,SystemClock.uptimeMillis(),500);
        alignPosition(word,epoch,token,0,Integer.MIN_VALUE,false,viewPages);
    }
    private void alignPosition(int word,long epoch,long token,int attempt,int anchor,boolean leadingIllustration,boolean lineTop){
        if(epoch!=viewportNavigationEpoch||!positionController.owns(epoch,token)||textList==null||layoutManager==null||chunks==null||isFinishing()||isDestroyed()||liveTranslation!=null||translationOpening)return;
        if(userScrolling||attempt>=12||!positionController.blocksDraw(epoch,SystemClock.uptimeMillis())){
            if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("NAVIGATION","POSITION_LIMIT word="+word+" attempts="+attempt);
            finishPosition(epoch,token);return;
        }
        final ReaderPageList list=textList;
        int target=map.clamp(word),chunk=chunks.chunkForWord(target),row=chunk+1;
        if(list.getHeight()>list.getPaddingTop()+list.getPaddingBottom()&&!list.isComputingLayout()){
            final int destination=anchor==Integer.MIN_VALUE?defaultPositionAnchor():anchor;
            RecyclerView.ViewHolder raw=list.findViewHolderForAdapterPosition(row);
            int[] line=wordLineBounds(target);
            if(raw instanceof ChunkAdapter.Holder&&line!=null&&!list.isLayoutRequested()){
                int actual=lineTop||leadingIllustration?line[0]:(line[0]+line[1])/2;
                if(leadingIllustration&&target==chunks.get(chunk).startWord&&imagesBeforeChunk.containsKey(chunk))actual=raw.itemView.getTop();
                int remaining=actual-destination;
                boolean visible=!viewPages||ReaderPositionController.fullyVisible(line[0],line[1],list.getPaddingTop(),list.pageBottom());
                // A page must not clip the requested line merely because its centre is visible.
                boolean aligned=viewPages&&lineTop&&!leadingIllustration&&anchor==Integer.MIN_VALUE?remaining==0:Math.abs(remaining)<=dp(2);
                if(aligned||(!list.canScrollVertically(remaining>0?1:-1)&&attempt>0&&(!viewPages||visible||leadingIllustration))){
                    finishPosition(epoch,token);
                    if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("NAVIGATION","POSITION_COMMITTED word="+target+" remaining_px="+remaining+" attempts="+attempt);
                    return;
                }
                int innerCenter=actual-raw.itemView.getTop();
                layoutManager.scrollToPositionWithOffset(row,readerOffset(destination-innerCenter));
            }else if(!list.isLayoutRequested()||attempt==0)layoutManager.scrollToPositionWithOffset(row,readerOffset(destination));
        }
        list.postOnAnimation(()->{if(list==textList)alignPosition(word,epoch,token,attempt+1,anchor,leadingIllustration,lineTop);});
    }
    /** Shared frame controller for live TTS and cursor; ordinary/RSVP explicit navigation is direct. */
    private void ensureWordVisible(boolean explicitReturn){
        if(mode==RSVP&&playing)return;
        if(selectionDragging||selectionFrom>=0)return;
        if(!explicitReturn&&followSuspended)return;
        if(mode==TTS||mode==CURSOR){
            if(readerWasPaused||(!explicitReturn&&mode==CURSOR&&!cursorFollows()))return;
            if(restoringScroll)return;
            if(viewPages){followReaderPage(explicitReturn);return;}
            if(ttsScrollController!=null)ttsScrollController.follow(index,explicitReturn);
            return;
        }
        if(explicitReturn&&textList!=null&&layoutManager!=null&&chunks!=null&&words.length>0)
            positionReaderAtWord(index,viewportNavigationEpoch,0,false,false);
    }
    private void updateFloatingCaption(){
        if(ttsFloatingCaption==null)return;
        String previousCaption=lastCaptionText;
        if(mode!=TTS||!followSuspended||!ttsCurrentlyPlaying()||words.length==0||isActiveWordVisible()){
            ttsFloatingCaption.setVisibility(View.GONE);return;
        }
        SentenceChunks.Chunk part=sentences().atWordRange(map.clamp(index));
        if(part==null){String text=words[map.clamp(index)];
            if(!text.equals(lastCaptionText)){lastCaptionText=text;ttsFloatingCaption.setText(text);}}
        else{
            int first=Math.max(0,part.fromChar);
            // System Android TTS synthesizers often provide no reliable
            // WordBoundary offsets for cached audio; the reading index then
            // stays at the first word until the next sentence. Show the entire
            // active sentence immediately so the caption never freezes after
            // a single word. Online Edge continues its progressive transcript.
            boolean missingWordTiming=false;
            if(!ttsLocal&&ttsStreamer!=null){
                EdgeStreamingService.Clip playingClip=ttsStreamer.currentClip();
                if(playingClip!=null){
                    boolean cached=!cachedTimingWords.isEmpty()
                        &&(playingClip.key+":"+playingClip.start).equals(cachedTimingKey);
                    missingWordTiming=!cached&&ttsStreamer.liveWords(playingClip).isEmpty();
                }
            }
            // Without WordBoundary metadata, show the sentence rather than a
            // misleading one-word caption until exact timing data arrives.
            int through=(ttsLocal||missingWordTiming)?Math.min(body.length(),part.toChar)
                : Math.min(body.length(),map.ends[map.clamp(index)]);
            String content=body.substring(first,Math.max(first,through)).trim();
            String next=content.isEmpty()?words[map.clamp(index)]:content;
            if(!next.equals(lastCaptionText)){lastCaptionText=next;ttsFloatingCaption.setText(next);}

        }
        boolean captionWasHidden=ttsFloatingCaption.getVisibility()!=View.VISIBLE;
        ttsFloatingCaption.setVisibility(View.VISIBLE);
        if(!captionWasHidden&&previousCaption.equals(lastCaptionText))return;
        ttsFloatingCaption.post(()->{
            if(ttsFloatingCaption!=null&&ttsFloatingCaption.getLayout()!=null){
                android.text.Layout layout=ttsFloatingCaption.getLayout();
                int hidden=Math.max(0,layout.getHeight()-ttsFloatingCaption.getHeight()+ttsFloatingCaption.getTotalPaddingBottom());
                ttsFloatingCaption.scrollTo(0,hidden);
            }
        });
    }
    private void abandonViewportPreview(){
        if(textList!=null)textList.resetPages();
        viewportNavigationEpoch++;
        initialPositionPending=false;positionController.cancel();
        resumeTtsFollowEpoch=-1L;
        restoringScroll=false;
        viewportWord=-1;followSuspended=false;userScrolling=false;manualViewportMovement=false;
        if(prefs!=null&&!docUri.isEmpty())prefs.edit().remove("viewport:"+docUri).remove(ReaderPageMath.POSITION+docUri).apply();
    }
    private void returnToActiveWord(){
        if(liveTranslation!=null||translationOpening)return;
        abandonViewportPreview();
        if(ttsFloatingCaption!=null)ttsFloatingCaption.setVisibility(View.GONE);
        if(textList==null||textList.getVisibility()!=View.VISIBLE||selectionFrom>=0||readerWasPaused)return;
        textList.stopScroll();if(ttsScrollController!=null)ttsScrollController.cancel("EXPLICIT_RETURN");
        if(textList.isLayoutRequested()||!isActiveWordVisible())positionReaderAtWord(index,viewportNavigationEpoch,0,false,false);
    }
    private void openEdgeDictionary(){
        Intent intent=new Intent(this,EdgeDictionaryActivity.class);
        // Load the currently spoken/last selected sentence, not a separately highlighted word.
        if(words.length>0){
            SentenceChunks.Chunk sentence=sentences().atWordRange(map.clamp(index));
            if(sentence!=null&&sentence.toChar>sentence.fromChar)
                intent.putExtra(EdgeDictionaryActivity.EXTRA_SENTENCE,
                    body.substring(Math.max(0,sentence.fromChar),Math.min(body.length(),sentence.toChar)));
        }
        if(!docUri.isEmpty())intent.putExtra("dictionary_book_uri",docUri)
            .putExtra("dictionary_selected_word_index",map.clamp(index));
        startActivityForResult(intent,12212);
    }
    /** Searches a snapshot of the text off the UI thread; only the latest query may bind. */
    private void showBookSearch(){
        if(body.isEmpty())return;
        final String textSnapshot=body;
        final Handler searchHandler=new Handler(Looper.getMainLooper());
        final java.util.concurrent.ExecutorService searchWorker=
            java.util.concurrent.Executors.newSingleThreadExecutor(r->{
                Thread t=new Thread(r,"ReaderBookSearch");t.setDaemon(true);return t;
            });
        final java.util.concurrent.atomic.AtomicInteger generation=new java.util.concurrent.atomic.AtomicInteger();
        EditText query=new EditText(this);query.setSingleLine(true);query.setHint("Поиск по всей книге");
        LinearLayout panel=column();panel.setPadding(dp(16),0,dp(16),0);panel.addView(query);
        TextView result=text("Введите слово или фразу",13);add(panel,result);
        RecyclerView list=new RecyclerView(this);list.setLayoutManager(new LinearLayoutManager(this));
        panel.addView(list,new LinearLayout.LayoutParams(-1,dp(290)));
        final android.app.AlertDialog[] dialogRef=new android.app.AlertDialog[1];
        final class Results extends RecyclerView.Adapter<Results.Holder> {
            final ArrayList<Integer> offsets=new ArrayList<>();
            final ArrayList<String> contexts=new ArrayList<>();
            final class Holder extends RecyclerView.ViewHolder {
                final TextView value;
                Holder(TextView view){super(view);value=view;}
            }
            @Override public Holder onCreateViewHolder(android.view.ViewGroup parent,int type){
                TextView view=text("",15);view.setPadding(dp(8),dp(12),dp(8),dp(12));
                view.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));
                return new Holder(view);
            }
            @Override public void onBindViewHolder(Holder holder,int pos){
                holder.value.setText(contexts.get(pos));
                holder.value.setOnClickListener(v->{
                    int at=holder.getBindingAdapterPosition();
                    if(at<0||at>=offsets.size())return;
                    int position=offsets.get(at),previous=index;
                    int target=map.atCharacter(position);
                    if(mode==CURSOR&&playing||mode==TTS&&ttsCurrentlyPlaying())browseToWord(target);
                    else {index=target;selectedWordActive=true;
                        abandonViewportPreview();refreshHighlight(previous);
                        updateProgress();ensureWordVisible(true);saveLight(true);}
                    dialogRef[0].dismiss();
                });
            }
            @Override public int getItemCount(){return contexts.size();}
            void replace(ArrayList<Integer> places,ArrayList<String> snippets){
                offsets.clear();offsets.addAll(places);
                contexts.clear();contexts.addAll(snippets);notifyDataSetChanged();
            }
        }
        // The adapter lives only as long as the search dialog.
        final Results matches=new Results();list.setAdapter(matches);
        final android.app.AlertDialog dialog=new RoundedDialogs.Builder(this)
            .setTitle("Поиск по книге").setView(panel).setNegativeButton("Закрыть",null).create();
        dialogRef[0]=dialog;
        final Runnable[] pending=new Runnable[1];
        query.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){
                int request=generation.incrementAndGet();
                if(pending[0]!=null)searchHandler.removeCallbacks(pending[0]);
                final String needle=s.toString().trim().toLowerCase(java.util.Locale.ROOT);
                if(needle.isEmpty()){matches.replace(new ArrayList<>(),new ArrayList<>());
                    result.setText("Введите слово или фразу");return;}
                result.setText("Поиск…");
                pending[0]=()->{
                    if(searchWorker.isShutdown())return;
                    searchWorker.execute(()->{
                        String haystack=textSnapshot.toLowerCase(java.util.Locale.ROOT);
                        int offset=0,matchCount=0;
                        ArrayList<Integer> found=new ArrayList<>();
                        ArrayList<String> snippets=new ArrayList<>();
                        while(!Thread.currentThread().isInterrupted()&&
                                (offset=haystack.indexOf(needle,offset))>=0){
                            matchCount++;
                            if(found.size()<100){
                                found.add(offset);
                                snippets.add(textSnapshot.substring(Math.max(0,offset-48),
                                    Math.min(textSnapshot.length(),offset+needle.length()+65))
                                    .replaceAll("\\s+"," "));
                            }
                            offset+=Math.max(1,needle.length());
                        }
                        final int total=matchCount;
                        searchHandler.post(()->{
                            if(request!=generation.get()||searchWorker.isShutdown()||!dialog.isShowing())return;
                            matches.replace(found,snippets);
                            result.setText("Найдено: "+total+(total>100?" · первые 100 результатов":""));
                        });
                    });
                };
                searchHandler.postDelayed(pending[0],250L);
            }
            public void afterTextChanged(android.text.Editable e){}
        });
        dialog.setOnDismissListener(d->{generation.incrementAndGet();
            if(pending[0]!=null)searchHandler.removeCallbacks(pending[0]);
            searchWorker.shutdownNow();
        });
        dialog.show();
    }
    private void modeDialog(){
        if(translationOpening)return;
        ReaderSheets.modes(this,mode,selected->{
            if(liveTranslation!=null){if(selected!=NORMAL)liveTranslation.openReady(selected);return;}
            setMode(selected);
        });
    }
    /** Opening a chapter during speech is browsing, NOT a TTS seek.  Keep
     * the spoken word/index, Edge anchor, audio state and highlights intact.
     * The floating caption follows the speech while the viewport stays here.
     */
    private void browseToWord(int word){browseToWord(word,false);}
    private void browseToWord(int word,boolean chapter){
        if(liveTranslation!=null||translationOpening)return;
        if(textList==null||layoutManager==null||chunks==null||words.length==0)return;
        // RSVP hides the text viewport during playback: show it for TOC browsing,
        // but NEVER change the saved playing word until an explicit tap.
        if(mode==RSVP&&playing){Toast.makeText(this,"Сначала поставьте скорочтение на паузу",Toast.LENGTH_SHORT).show();return;}
        int target=map.clamp(word),chunk=chunks.chunkForWord(target);
        if(textList!=null)textList.resetPages();
        viewportNavigationEpoch++;
        if(ttsScrollController!=null)ttsScrollController.cancel("TOC_BROWSE");
        if(textList!=null)textList.stopScroll();
        chteicoLastNormalCredit=SystemClock.elapsedRealtime();viewportWord=target;followSuspended=true;userScrolling=false;restoringScroll=true;updateChapterTitle();
        if(prefs!=null&&!docUri.isEmpty()){SharedPreferences.Editor editor=prefs.edit().putInt("viewport:"+docUri,target);if(viewPages&&mode==NORMAL)editor.putInt(ReaderPageMath.POSITION+docUri,target);editor.apply();}
        if(viewPages&&mode==NORMAL)updateProgress();
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("NAVIGATION","TOC_VIEW_ONLY target="+target+
            " playing="+index+" chapter="+chapterForWord(target));}
        final long epoch=viewportNavigationEpoch;
        final long token=positionController.begin(epoch,SystemClock.uptimeMillis(),500);
        initialPositionPending=false;
        alignPosition(target,epoch,token,0,readerTop(),chapter,true);
    }
    /** A genuine gesture can move the viewport but cannot seek the reading engine. */
    private int visiblePageWord(){
        if(textList==null||layoutManager==null||chunks==null||words.length==0)return -1;
        int row=layoutManager.findFirstVisibleItemPosition()-1;
        if(row<0)return 0;
        if(row>=chunks.size())return -1;
        int word=chunks.get(row).startWord;
        RecyclerView.ViewHolder h=textList.findViewHolderForAdapterPosition(row+1);
        if(h instanceof ChunkAdapter.Holder){
            TextView v=((ChunkAdapter.Holder)h).value;
            if(v!=null&&v.getLayout()!=null){
                int offset=ReaderInlineFrame.lineForY(v,v.getLayout(),(viewPages?textList.getPaddingTop()+1:dp(98))-h.itemView.getTop()-((ChunkAdapter.Holder)h).inlineFrame.getTop()-v.getTop()-v.getTotalPaddingTop());
                word=map.atCharacter(chunks.get(row).startChar+v.getLayout().getLineStart(offset));
            }
        }
        return map.clamp(word);
    }
    private void rememberVisibleViewport(){
        int word=visiblePageWord();if(word<0)return;
        viewportWord=word;updateChapterTitle();
        if(prefs!=null&&!docUri.isEmpty())prefs.edit().putInt("viewport:"+docUri,viewportWord).apply();
    }
    private void showToc(){
        if(liveTranslation!=null){liveMenu();return;}if(translationOpening)return;
        UiNavigationSheet.showContents(this,chapters!=null&&chapters.size()>0?chapters:BookChapterIndex.empty(),
            chunks,body,map,viewportWord>=0?viewportWord:index,word->{
            if(word<0||word>=words.length)return;
            // TOC always browses the visible text. It never stops playback,
            // selects the first sentence, touches index, or saves a new reading cursor.
            browseToWord(word,true);
        });
    }
    private void setToolbarExpanded(boolean show){
        if(fullscreenPagesActive){setFullscreenPanels(show,true);return;}
        setScrollControlsHidden(!show);
        if(toolbarExpanded==show)return;
        toolbarExpanded=show;
        ReaderToolbarController.reveal(toolbarStack,show,106);
    }
    /** Switch back to ordinary reading without losing the current word or book. */
    void openReadingFromDrawer(){
        // Reader itself owns the current mode; drawer navigation must not reset it.
        if(toolbarStack!=null)setToolbarExpanded(true);
    }

    private void setMode(int next){
        if(liveTranslation!=null){if(next!=NORMAL)liveTranslation.openReady(next);return;}if(translationOpening)return;
        final int request=++modeRequestSerial;
        if(next<0||next>TTS||next==mode)return;
        if(next==TTS&&ttsLocal&&bookSession!=null&&!bookSession.speechReady()){
            UnifiedBookSession session=bookSession;
            Thread worker=new Thread(()->{session.prepareSpeech();runOnUiThread(()->{if(!isDestroyed()&&!isFinishing()&&bookSession==session&&request==modeRequestSerial)setMode(TTS);});},"reader-tts-index");
            worker.start();return;
        }
        if(ttsScrollController!=null)ttsScrollController.cancel("MODE_CHANGE");
        final long modeSelectedAt=ReaderDiagnosticLog.diagnosticTime();
        if(next==TTS){if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("READER_STARTUP","tts_mode_selected engine="+(ttsLocal?"local":"edge"));}
        if(mode==NORMAL&&viewPages&&textList!=null&&textList.getVisibility()==View.VISIBLE){rememberVisibleViewport();if(next==TTS&&viewportWord>=0&&!selectedWordActive)index=map.clamp(viewportWord);}
        chteicoTouch();stop();int old=index,previousMode=mode;
        transferSleepMode(previousMode,next);
        // Switching modes reuses the same book cursor for all reading engines.
        if(previousMode==TTS){saveLight(true);releaseTts();}
        else if(next==TTS)saveLight(true);
        index=map.clamp(UnifiedReadingProgress.read(prefs,docUri,index));
        pendingTtsWord=-1;speechPosition.reset();
        mode=next;applyEffectivePages();selecting=false;selectedWordActive=false;normalChromeVisible=false;toolbarExpanded=true;scrollControlsHidden=false;
        ReaderToolbarController.reset(toolbarStack);
        if(fullscreenPagesActive)setFullscreenPanels(fullscreenPanelsShown,false);
        updateModeUI();refreshHighlight(old);
        if(previousMode==TTS||next==TTS){followSuspended=false;viewportWord=-1;}
        if(!followSuspended)returnToActiveWord();
        saveLight(true);
        if(mode==TTS){
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("READER_STARTUP","tts_ui_ready_ms="+
                (SystemClock.elapsedRealtime()-modeSelectedAt));}
            startTtsSession();
        }
    }
    private void flushChteicoWords(){int pending=chteicoPendingWords;chteicoPendingWords=0;while(pending>0){int batch=Math.min(400,pending);ChteicoStore.recordWords(this,batch);pending-=batch;}}
    private void chteicoTouch(){chteicoLastInteraction=SystemClock.elapsedRealtime();}
    private void chteicoCompleteIfReachedEnd(){
        if(words.length<300||docUri==null||docUri.isEmpty())return;
        boolean atEnd=index>=words.length-3;
        if(mode==NORMAL && textList!=null && !textList.canScrollVertically(1)
            && (index>chteicoInitialIndex||chteicoReadingSeconds>=60))atEnd=true;
        if(atEnd&&(chteicoReadingSeconds>=50||index>chteicoInitialIndex+30)){
            if(fishingChapter>=0&&fishingChapterSeconds>=30){
                if(mode==TTS)ChteicoStore.awardAudioChapter(this,docUri,fishingChapter);
                else ChteicoStore.awardReadChapter(this,docUri,fishingChapter);
            }
            if(ChteicoStore.completeBook(this,docUri))ChteicoNotifications.milestone(this,"Книга завершена!","Чтейцо стал ещё ближе к взрослой стадии.");
        }
    }
    private void saveLight(boolean force){
        if(liveTranslation!=null||translationOpening)return;
        if(prefs==null||webPromoted||webSaving||(WebPageImporter.temporary(this,docUri)&&!WebPageImporter.available(this,docUri)))return;
        long now=SystemClock.elapsedRealtime();
        if(!force&&now-lastLightSave<4000)return;
        lastLightSave=now;
        SharedPreferences.Editor editor=prefs.edit().putString("uri",docUri)
            .putInt("reading_mode",mode).putBoolean("rsvp",mode==RSVP).putInt("wpm",wpm);
        editor.apply();
        if(!docUri.isEmpty()&&words.length>0&&!speechOwnsProgress())
            UnifiedReadingProgress.save(this,docUri,index,words.length,chapterTitleForWord(index),false);
    }
    private boolean speechOwnsProgress(){
        if(mode!=TTS)return false;AudioPlaybackService local=AudioPlaybackService.instance;
        if(local!=null&&local.isTtsMode()&&docUri.equals(local.getTtsBookUri()))return true;
        return ttsPlayer!=null&&("edge:"+docUri).equals(ttsPlayer.currentBookId())&&ttsPlayer.currentStartWord()>=0;
    }
    private void save(){
        if(liveTranslation!=null){liveTranslation.persistPosition();return;}if(translationOpening)return;
        saveLight(true);
        if(words.length==0||docUri.isEmpty()||webPromoted||WebPageImporter.temporary(this,docUri))return;
        // Translation variants keep independent positions; only the original is a catalogue record.
        TranslationLinks.Entry variant=TranslationLinks.entry(this,docUri);
        if(variant!=null&&TranslationLinks.sourceAvailable(this,variant.source)){int saved=speechOwnsProgress()?UnifiedReadingProgress.read(prefs,docUri,index):index;TranslationLinks.recordVariant(this,variant,chapterTitleForWord(saved));if(!speechOwnsProgress())UnifiedReadingProgress.save(this,docUri,saved,words.length,chapterTitleForWord(saved),true);return;}
        if(variant==null)TranslationLinks.remember(this,docUri,docUri);
        // Update library JSON only when pausing/leaving/changing book, never on each word.
        try{
            org.json.JSONArray old=new org.json.JSONArray(prefs.getString("library","[]"));
            org.json.JSONArray updated=new org.json.JSONArray();org.json.JSONObject current=null;
            for(int i=0;i<old.length();i++){
                org.json.JSONObject obj=old.optJSONObject(i);if(obj==null)continue;
                if(docUri.equals(obj.optString("uri")))current=obj;else updated.put(obj);
            }
            if(current==null)current=new org.json.JSONObject();
            current.put("uri",docUri);current.put("title",title);current.put("author",author);String documentFormat=prefs.getString("text_document_format:"+docUri,"");if(!documentFormat.isEmpty())current.put("format",documentFormat.toUpperCase(java.util.Locale.ROOT));
            int libraryIndex=UnifiedReadingProgress.read(prefs,docUri,index);
            current.put("index",libraryIndex);current.put("wordCount",words.length);
            current.put("progress",(libraryIndex+1)*100/Math.max(1,words.length));
            if(map.starts.length>0){
                BookChapterIndex.Chapter chapter=actualChapters.atChar(map.starts[map.clamp(libraryIndex)]);
                if(chapter!=null)current.put("chapter",chapter.title);
            }
            current.put("openedAt",System.currentTimeMillis());updated.put(current);
            prefs.edit().putString("library",updated.toString()).apply();
            if(!speechOwnsProgress())UnifiedReadingProgress.save(this,docUri,libraryIndex,words.length,
                chapterTitleForWord(libraryIndex),true);
        }catch(Exception ignored){}
    }
    private void bookmarkSelection(){
        if(selectionFrom<0||selectionTo<selectionFrom||docUri.isEmpty())return;
        ReaderBookmarkSentences.Range selected=ReaderBookmarkSentences.choose(
            selectionFrom,selectionTo,map.size(),sentences());
        ReaderBookmarks.Item item=new ReaderBookmarks.Item();
        item.word=selected.from;item.endWord=selected.to+1;item.created=System.currentTimeMillis();
        item.chapter=chapterTitleForWord(selected.from);
        item.excerpt=ReaderBookmarkSentences.excerpt(body,map,selected);
        item.title="Закладка";
        ReaderBookmarks.add(this,docUri,item);
        bookmarkItems=ReaderBookmarks.list(this,docUri);
        Toast.makeText(this,"Закладка добавлена",Toast.LENGTH_SHORT).show();clearSelection();
    }
    private void showBookmarks(){openMarks(false);}
    private void showQuotes(){
        if(docUri.isEmpty())return;
        startActivityForResult(new Intent(this,QuotesActivity.class)
            .putExtra("book_uri",docUri).putExtra("book_title",title),12210);
    }
    private void saveSelectionQuote(){
        if(selectionFrom<0||docUri.isEmpty())return;
        int from=selectedStartChar(),to=selectedEndChar();
        if(from<0||to<=from||to>body.length())return;
        try(ReaderQuotesStore store=new ReaderQuotesStore(this)){
            store.add(bookAnnotationId(),title,chapterTitleForWord(selectionFrom),from,to,
                selectionFrom,selectionTo+1,body.substring(from,to));
            Toast.makeText(this,"Цитата сохранена",Toast.LENGTH_SHORT).show();
            clearSelection();
        }catch(Exception failure){Toast.makeText(this,"Не удалось сохранить цитату: "+failure.getMessage(),Toast.LENGTH_LONG).show();}
    }
    private void showNotes(){openMarks(true);}
    private void openMarks(boolean notes){
        if(docUri.isEmpty())return;
        // Existing bookmarks from earlier versions did not store their text.
        // Derive previews from the current in-memory book once, never reopen HTML.
        if(!notes)ReaderBookmarks.fillMissingExcerpts(this,docUri,body,map);
        startActivityForResult(new Intent(this,BookmarksActivity.class)
            .putExtra("book_uri",docUri).putExtra("book_title",title)
            .putExtra("show_notes",notes),12210);
    }
    private void pick(){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("*/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent,7);
    }
    @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);
        if(req==EdgeFolderPicker.REQUEST){
            boolean shouldResume=resumeEdgeAfterFolderPick;
            resumeEdgeAfterFolderPick=false;
            EdgeFolderPicker.accept(this,req,result,data,ok->{
                if(ok&&shouldResume)toggleTtsPlayback();
            });
            return;
        }
        if(req==12212&&result==RESULT_OK&&data!=null&&ttsStreamer!=null&&words.length>0){
            int selected=map.clamp(data.getIntExtra("dictionary_selected_word_index",index));
            // Reconcile the current spoken sentence first and verify the chapter in background.
            // Unchanged speech keys retain their cached MP3.
            ttsStreamer.refreshSelectedClip(selected);
            cachedTimingKey="";cachedTimingWords=java.util.Collections.emptyList();
            ++timingProbeSerial;timingLoadingKey="";probeTimingKey="";nextTimingProbeAt=0L;
            if(ttsPendingPlay&&ttsPlayer!=null){
                ttsPendingPlay=false;ttsStreamer.activatePreparedBook();
                ttsPlayer.play();ttsStreamer.ensurePlaySelection();
            }else if(ttsPlayer!=null&&ttsPlayer.playRequested()
                    &&("edge:"+docUri).equals(ttsPlayer.currentBookId()))ttsStreamer.ensurePlaySelection();
            return;
        }
        if(req==12210){
            // Returning from either bookmarks or notes must update only lightweight
            // annotations; never reload or reparse the open book and its word map.
            try(ReaderAnnotationsStore store=new ReaderAnnotationsStore(this)){
                annotations=store.load(bookAnnotationId());
                updateVisibleAnnotations();
            }catch(Exception ex){
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("ANNOTATIONS","manager_refresh_failed type="+ex.getClass().getSimpleName());}
            }
        }
        if(req==12210&&!docUri.isEmpty()){
            bookmarkItems=ReaderBookmarks.list(this,docUri);
            updateVisibleAnnotations();
        }
        if(req==12210&&result==RESULT_OK&&data!=null&&data.hasExtra("word_index")&&words.length>0){
            int at=map.clamp(data.getIntExtra("word_index",0)),old=index;
            abandonViewportPreview();selectedWordActive=true;
            // A jump from Notes/Bookmarks is browsing, exactly like TOC navigation.
            // Do not seek Edge TTS, reset the audio queue or change playback index.
            browseToWord(at);
            if(data.hasExtra("quote_from_char")&&data.hasExtra("quote_to_char")){
                int a=data.getIntExtra("quote_from_char",-1),b=data.getIntExtra("quote_to_char",-1);
                if(a>=0&&b>a&&b<=body.length()){
                    applySelectionChars(a,b);
                    updateVisibleAnnotations();
                    if(selectionHandles!=null)selectionHandles.invalidate();
                }
            }
            long noteId=data.getLongExtra("annotation_id",0L);
            if(noteId>0&&sceneRoot!=null)sceneRoot.post(()->openAnnotationById(noteId));
            return;
        }
        if(req==7&&result==RESULT_OK&&data!=null&&data.getData()!=null){Uri uri=data.getData();
            try{getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
            load(uri,true);
        }
    }
    private Thread bookLoadThread;
    private int bookLoadSerial;
    private void load(Uri uri,boolean reset){
        if(liveTranslation!=null){ReaderLiveTranslation live=liveTranslation;live.persistPosition();live.stop();liveTranslation=null;mode=live.readingMode;translationOpening=true;applyFullscreenUi();}
        cancelInlineTasks();
        if(bookLoadThread!=null)bookLoadThread.interrupt();
        applyEffectivePages();if(liveLoading!=null){liveLoading.setVisibility(View.GONE);liveLoading=null;}
        final boolean initialSpeech=mode==TTS&&ttsLocal;
        final int fallbackIndex=index;
        final boolean legacyPosition=!reset&&!getIntent().hasExtra("word_index")
            &&!prefs.contains("book_shared_word:"+uri.toString())&&!prefs.contains("position:"+uri.toString());
        final int loadSerial=++bookLoadSerial;
        if(!pinnedWebUri.isEmpty())WebPageImporter.unpin(pinnedWebUri);
        pinnedWebUri=WebPageImporter.temporary(this,uri.toString())?uri.toString():"";
        if(!pinnedWebUri.isEmpty())WebPageImporter.pin(pinnedWebUri);
        final long requestAt=ReaderDiagnosticLog.diagnosticTime();
        bookLoadThread=new Thread(()->{
        try{
            int legacyWord=fallbackIndex;
            if(legacyPosition)try{
                org.json.JSONArray library=new org.json.JSONArray(prefs.getString("library","[]"));
                for(int i=0;i<library.length();i++){
                    org.json.JSONObject o=library.optJSONObject(i);
                    if(o!=null&&uri.toString().equals(o.optString("uri"))){legacyWord=o.optInt("index",legacyWord);break;}
                }
            }catch(Exception ignored){}
            final int restoredFallback=legacyWord;
            if(Thread.currentThread().isInterrupted())return;
            // Reuse exactly one immutable book, word map, chapter index and UI
            // chunk index for all four reading modes and their speech engines.
            UnifiedBookSession session=UnifiedBookSession.open(this,uri);
            if(Thread.currentThread().isInterrupted())return;
            if(initialSpeech)session.prepareSpeech();
            if(Thread.currentThread().isInterrupted())return;
            long openedAt=ReaderDiagnosticLog.diagnosticTime();
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("READER_STARTUP","book_prepare_ms="+(openedAt-requestAt)+" words="+session.words.words.length);}
            BookLoader.Book book=session.book;
            final String loadedText=book.text;
            String webTitle=WebPageImporter.resolveTitle(this,uri.toString());
            final String loadedTitle=BookTitleStore.title(this,BookTitleStore.TEXT,uri.toString(),webTitle.isEmpty()?book.title:webTitle);
            final String loadedAuthor=book.author;
            final ReadingWordMap prepared=session.words;
            final BookChapterIndex parsedChapters=book.chapters;
            // Cache only lightweight chapter labels once; bookmark lists never parse book HTML.
            ReaderChapterLabels.saveIfMissing(this,uri.toString(),prepared,parsedChapters);
            final String contentHash=session.contentHash();final String preparedInlineKey=InlineTranslationStore.key(session.uri,contentHash);
            final List<InlineTranslationStore.Item> preparedInline=InlineTranslationStore.load(this,preparedInlineKey,book.text);
            final List<TranslationChapterCards.Card> preparedCards=TranslationChapterCards.load(this,session,contentHash);
            final BookChunkIndex indexed=translationChunks(session,preparedInline,preparedCards);
            java.util.List<ReaderAnnotationsStore.Annotation> bookAnnotations;
            try(ReaderAnnotationsStore store=new ReaderAnnotationsStore(this)){
                bookAnnotations=store.load(BookUriMigration.legacy(this,uri.toString()));
            }
            catch(Exception failure){bookAnnotations=java.util.Collections.emptyList();
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("ANNOTATIONS","read_failed type="+failure.getClass().getSimpleName());}}
            final java.util.List<ReaderAnnotationsStore.Annotation> preparedAnnotations=bookAnnotations;
            final java.util.ArrayList<ReaderBookmarks.Item> preparedBookmarks=ReaderBookmarks.list(this,uri.toString());
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing()||loadSerial!=bookLoadSerial)return;
                long uiBegin=ReaderDiagnosticLog.diagnosticTime();
                boolean returningFromLive=translationOpening;translationOpening=false;stop();title=loadedTitle;author=loadedAuthor==null?"":loadedAuthor;body=loadedText;
                ReaderBookImages.Result readyImages=imageGallery.ready(uri,session.revision);
                if(readyImages==null){imageGallery.clear();illustrationLoader.clear();}
                inlineImages=null;headerCoverPlacement=null;
                map=prepared;words=prepared.words;chunks=indexed;inlineKey=preparedInlineKey;inlineItems=preparedInline;translationCards=preparedCards;indexTranslationCards();
                annotations=preparedAnnotations;selectionFrom=-1;selectionTo=-1;
                selectedCharFrom=selectedCharTo=-1;
                speechPosition.reset();observedStreamSelectionSerial=-1L;foregroundSpeechSync=mode==TTS;nextTextWork=null;nextTextRequest++;
                viewportNavigationEpoch++;
                actualChapters=parsedChapters==null?BookChapterIndex.empty():parsedChapters;
                chapters=parsedChapters!=null&&parsedChapters.size()>0?parsedChapters:BookChapterIndex.empty();
                bookSession=session;docUri=uri.toString();lastLoggedHighlight=-1;
                // Start geometry indexing before first reader layout; the startup gate is bounded.
                handler.post(()->{if(!isFinishing()&&!isDestroyed()&&loadSerial==bookLoadSerial)prepareBookImages(session);});
                bookmarkItems=preparedBookmarks;
                prefs.edit().putString("book_title:"+docUri,title)
                    .putString("book_author:"+docUri,author)
                    .putInt("book_words:"+docUri,words.length).apply();
                if(reset){index=0;viewportWord=-1;followSuspended=false;pendingTtsWord=-1;prefs.edit().remove(ReaderPageMath.POSITION+docUri).apply();}
                else if(!getIntent().hasExtra("word_index"))
                    index=map.clamp(UnifiedReadingProgress.read(prefs,docUri,WebPageImporter.source(this,docUri).isEmpty()?restoredFallback:0));
                else {index=map.clamp(session.translateOpeningWord(index));prefs.edit().remove(ReaderPageMath.POSITION+docUri).apply();}
                if(!WebPageImporter.source(this,docUri).isEmpty()){if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event(reset?"WEB_POSITION_RESET":"WEB_POSITION_RESTORED","work="+Integer.toHexString(docUri.hashCode())+" word="+index);}
                session.finishOpeningMigration();
                // Reloading a previously read book must not restore a stale cover viewport.
                // In-session TOC browsing is kept in memory until explicitly exited.
                if(root==null||viewportWord<0){viewportWord=-1;followSuspended=false;}
                if(viewPages&&mode==NORMAL&&!reset&&!returningFromLive&&!getIntent().hasExtra("word_index")&&viewportWord<0){
                    int savedPage=prefs.getInt(ReaderPageMath.POSITION+docUri,-1);if(savedPage>=0){viewportWord=map.clamp(savedPage);followSuspended=true;}
                }
                chteicoInitialIndex=index;chteicoLastWordIndex=index;chteicoReadingSeconds=0;chteicoTouch();
                ChteicoStore.openBook(this,docUri,mode);
                if(shellAwaitingBook&&sceneRoot!=null)buildReaderContent();else draw();saveLight(true);resolveNextTextWork();
                if(returningFromLive&&!readerWasPaused){chteicoResumed=true;handler.removeCallbacks(chteicoReadTick);handler.postDelayed(chteicoReadTick,10000);
                    if(!localStateReceiverRegistered){IntentFilter stateFilter=new IntentFilter(AudioPlaybackService.ACTION_STATE);if(Build.VERSION.SDK_INT>=33)this.registerReceiver(localStateReceiver,stateFilter,Context.RECEIVER_NOT_EXPORTED);else this.registerReceiver(localStateReceiver,stateFilter);localStateReceiverRegistered=true;}}
                initialSpeechCatchUp=mode==TTS&&!reset;
                if(initialSpeechCatchUp&&ttsLocal){AudioPlaybackService local=AudioPlaybackService.instance;
                    if(local!=null&&local.isTtsMode()&&docUri.equals(local.getTtsBookUri()))resumeTtsFollowEpoch=viewportNavigationEpoch;}
                if(sceneRoot!=null&&ReaderDiagnosticLog.enabled()){
                    final View frame=sceneRoot;frame.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
                        public boolean onPreDraw(){if(frame.getViewTreeObserver().isAlive())frame.getViewTreeObserver().removeOnPreDrawListener(this);
                            if(ReaderDiagnosticLog.enabled()){if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("READER_STARTUP","first_reader_predraw_ms="+(SystemClock.elapsedRealtime()-requestAt));}return true;}
                    });
                }
                // Do not contact Edge merely because a book was opened in a non-TTS
                // mode. Speculative startup requests multiplied handshakes on mode
                // changes and triggered HTTP 429 even before the user selected Edge.
                if(restoreLiveAt>=0){int at=restoreLiveAt;restoreLiveAt=-1;mode=restoreLiveMode;openProgressive(at,restoreLiveWhole,true);return;}
                if(mode==TTS){
                    boolean resetWeb=reset&&!WebPageImporter.source(this,docUri).isEmpty();
                    resetWebSpeechOnBind=resetWeb&&!ttsLocal;
                    if(resetWeb&&ttsLocal)startService(new Intent(this,AudioPlaybackService.class).setAction(AudioPlaybackService.TTS)
                        .putExtra("bookUri",docUri).putExtra("word_index",0).putExtra("reset_web_opening",true));
                    startTtsSession();
                }
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("READER_STARTUP","loaded_ui_ms="+(SystemClock.elapsedRealtime()-uiBegin)+
                    " total_ms="+(SystemClock.elapsedRealtime()-requestAt)+" count="+words.length);}
            });
        }catch(Exception ex){runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()&&loadSerial==bookLoadSerial){boolean wasOpening=translationOpening;translationOpening=false;if(wasOpening){mode=NORMAL;getIntent().putExtra("book_uri",docUri).putExtra("word_index",map.clamp(index));draw();}if(openingOverlay!=null){openingOverlay.setVisibility(View.GONE);}new SwipeDialogs.Builder(this).setMessage("Не удалось открыть книгу: "+ex.getMessage()).setNegativeButton("Закрыть",(d,w)->{if(words.length==0)finish();}).setPositiveButton("Повторить",(d,w)->{if(openingOverlay!=null)openingOverlay.setVisibility(View.VISIBLE);load(uri,reset);}).show();}});}
    },"reader-open");bookLoadThread.start();}
    private void settings(){if(mode!=TTS)stop();startActivity(new Intent(this,SettingsActivity.class).putExtra("rsvp_tab",true));}
    private void audioMenu(){
        if(docUri.isEmpty()){Toast.makeText(this,"Сначала откройте книгу",Toast.LENGTH_SHORT).show();return;}
        openAudioEngine(prefs.getBoolean("tts_last_local",true));
    }
    private void openAudioEngine(boolean androidTts){
        ttsLocal=androidTts;prefs.edit().putBoolean("tts_last_local",androidTts).apply();
        setMode(TTS);
    }
    private void startTtsSession(){startTtsSession(false,false);}
    private void startTtsSession(boolean resumePlayback,boolean forceEdge){
        if(liveTranslation!=null||translationOpening)return;
        if(mode!=TTS||docUri.isEmpty()||words.length==0)return;
        cancelTtsUi();
        ttsPendingPlay=!ttsLocal&&resumePlayback;
        ReaderTtsController.begin(this,ttsLocal,docUri,index,resumePlayback,forceEdge);
        if(!ttsLocal){
            edgePlayerBindStartedAt=ReaderDiagnosticLog.diagnosticTime();
            ttsBoundPlayer=bindService(new Intent(this,EdgePlaybackService.class),ttsPlayerConnection,BIND_AUTO_CREATE);
            edgeStreamBindStartedAt=ReaderDiagnosticLog.diagnosticTime();
            ttsBoundStream=bindService(new Intent(this,EdgeStreamingService.class),ttsStreamConnection,BIND_AUTO_CREATE);
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("READER_STARTUP","edge_bind_requested_ms="+
                (edgePlayerBindStartedAt-launchStartedAt));}
        }
        scheduleTtsUi();
        updatePlayButton();updateProgress();updateSleepTimerBadge();
    }
    private void releaseTts(){
        cancelTtsUi();ttsPendingPlay=false;pendingTtsWord=-1;
        speechPosition.reset();observedStreamSelectionSerial=-1L;
        cachedTimingKey="";timingLoadingKey="";cachedTimingAssessment=null;cachedTimingSpeech=null;
        ++timingProbeSerial;nextTimingProbeAt=0L;cachedTimingFile=null;probeTimingFile=null;probeTimingKey="";
        cachedTimingSidecarLength=-1L;cachedTimingSidecarModified=-1L;
        cachedTimingWords=java.util.Collections.emptyList();lastTtsError="";
        if(ttsLocal){
            // Leaving the Activity must not stop a background speech session.
        }else{
            if(ttsPlayer!=null){ttsPlayer.removeListener(ttsPlayerListener);}
            if(ttsStreamer!=null){ttsStreamer.removeObserver(ttsStreamObserver);}
            if(ttsBoundStream){unbindService(ttsStreamConnection);ttsBoundStream=false;}
            if(ttsBoundPlayer){unbindService(ttsPlayerConnection);ttsBoundPlayer=false;}
            ttsStreamer=null;ttsPlayer=null;
        }
    }
    /** Buffering is still an active Play request: TOC must browse rather than seek. */
    private boolean ttsPlaybackRequested(){
        if(ttsLocal){
            AudioPlaybackService local=AudioPlaybackService.instance;
            return local!=null&&local.isTtsMode()&&!local.isPaused();
        }
        return ttsPendingPlay||(ttsPlayer!=null&&ttsPlayer.playRequested()
            &&("edge:"+docUri).equals(ttsPlayer.currentBookId()));
    }
    private boolean backupTtsForThisBook(){
        AudioPlaybackService service=AudioPlaybackService.instance;
        return mode==TTS&&service!=null&&service.isBackupEdgeSession()
            &&docUri!=null&&docUri.equals(service.getTtsBookUri());
    }
    private boolean ttsCurrentlyPlaying(){
        if(ttsLocal||backupTtsForThisBook()){
            AudioPlaybackService s=AudioPlaybackService.instance;
            return s!=null&&s.isTtsMode()&&docUri.equals(s.getTtsBookUri())&&!s.isPaused();}
        return ttsPendingPlay||ttsPlayer!=null&&ttsPlayer.playRequested()
            &&("edge:"+docUri).equals(ttsPlayer.currentBookId());
    }
    private void toggleTtsPlayback(){
        if(speechPreview!=null&&speechPreview.active()){speechPreview.stop();return;}
        final boolean launchingEdge=!ttsLocal&&!backupTtsForThisBook()&&!ttsCurrentlyPlaying();
        if(launchingEdge){if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.begin("play_button");}
        long permissionStart=ReaderDiagnosticLog.diagnosticTime();
        boolean permissionReady=ttsLocal||DownloadFolderPicker.granted(this,DownloadFolderPicker.BOOK);
        if(launchingEdge){
            {if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.stage("SAF_PERMISSION","duration_ms="+
                (SystemClock.elapsedRealtime()-permissionStart)+" granted="+permissionReady);}
        }
        if(!ttsLocal&&!permissionReady&&!ttsCurrentlyPlaying()){
            {if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.cancelled("missing_saf_permission");}
            resumeEdgeAfterFolderPick=true;
            new SwipeDialogs.Builder(this).setTitle("Папка аудиофайлов Edge TTS")
                .setMessage("Перед первой озвучкой выберите папку для сохранения MP3 по книгам и главам. Без выбора сохранение в Android/data не начинается.")
                .setNegativeButton("Отмена",(d,w)->resumeEdgeAfterFolderPick=false)
                .setPositiveButton("Использовать эту папку",(d,w)->EdgeFolderPicker.choose(this)).show();
            return;
        }
        // Rewind is owned by the playback services, not the on-screen button.
        // This also covers Bluetooth/headset and MediaSession commands.
        if(!ttsCurrentlyPlaying())returnToActiveWord();
        if(ttsLocal||backupTtsForThisBook()){
            ReaderTtsController.localPauseOrResume(this);
        }else if(ttsPlayer!=null){
            boolean thisBook=("edge:"+docUri).equals(ttsPlayer.currentBookId());
            if(thisBook&&ttsPlayer.playRequested())ttsPlayer.pause();
            else if(ttsStreamer!=null){
                ttsStreamer.activatePreparedBook();ttsPlayer.play();ttsStreamer.ensurePlaySelection();
            }else ttsPendingPlay=true;
        }else ttsPendingPlay=!ttsPendingPlay;
        updatePlayButton();scheduleTtsUi();
    }
    private void selectTtsWord(int at){
        foregroundSpeechSync=false;
        // A tap selects the sentence; the book's UI block is never reloaded.
        abandonViewportPreview();
        final int previousWord=index;
        index=map.clamp(at);
        index=sentences().beginning(index);
        // Paint the first word NOW. WordBoundary's first callback may arrive
        // after a short word has already played, especially for cached MP3s.
        refreshHighlight(previousWord);
        updateProgress();
        pendingTtsWord=index;
        SentenceChunks.Chunk intendedSentence=sentences().atWordRange(index);
        speechPosition.seek(index,intendedSentence==null?index+1:intendedSentence.toWord);
        navigationEpoch++;
        // A previous smooth-scroll must not steal the screen after a new tap.
        if(textList!=null)textList.stopScroll();
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("NAVIGATION","USER_SELECT chapter="+chapterForWord(index)+" word="+index+" epoch="+navigationEpoch);}
        prefs.edit().putInt("tts_word:"+docUri,index).apply();
        boolean autoplay=prefs.getBoolean("tts_tap_autoplay",false);
        if(ttsLocal||backupTtsForThisBook()){
            ReaderTtsController.localSelect(this,index);
        }else if(ttsStreamer!=null){
            boolean audible=ttsPlayer!=null&&ttsPlayer.isPlaying();
            if(ttsPlayer!=null)ttsPlayer.pause();
            ttsStreamer.setAnchor(index,true);
            observedStreamSelectionSerial=ttsStreamer.selectionSerial();
            if(autoplay||audible){if(ttsPlayer!=null){ttsPlayer.play();ttsStreamer.ensurePlaySelection();}else ttsPendingPlay=true;}
        }
    }
    /** A headset/notification sentence navigation is an explicit selection too.
     * It must update the visible focus before WordBoundary arrives, but not
     * mutate a manually browsed TOC viewport. */
    private void syncExternalTtsSelection(){
        if(ttsLocal||ttsStreamer==null||words.length==0||resetWebSpeechOnBind||!docUri.equals(ttsStreamer.bookUri()))return;
        long serial=ttsStreamer.selectionSerial();
        if(observedStreamSelectionSerial<0){observedStreamSelectionSerial=serial;return;}
        if(observedStreamSelectionSerial==serial)return;
        observedStreamSelectionSerial=serial;
        // A newly observed explicit service selection still owns its pending seek.
        foregroundSpeechSync=false;
        int requested=ttsStreamer.lastSelectedWord();
        if(requested<0||requested>=words.length)return;
        int target=sentences().beginning(map.clamp(requested));
        SentenceChunks.Chunk part=sentences().atWordRange(target);
        pendingTtsWord=target;
        speechPosition.seek(target,part==null?target+1:part.toWord);
        navigationEpoch++;
        int old=index;index=target;
        if(old!=target){
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("NAVIGATION","EXTERNAL_SELECTION word="+target+" epoch="+navigationEpoch);}
            refreshHighlight(old);updateProgress();updateChapterTitle();
            if(!followSuspended&&selectionFrom<0&&!awaitingTtsResumeFollow())
                ensureWordVisible(true);
        }
    }
    private boolean awaitingTtsResumeFollow(){
        if(resumeTtsFollowEpoch<0)return false;
        if(resumeTtsFollowEpoch!=viewportNavigationEpoch||readerWasPaused||mode!=TTS
                ||followSuspended||userScrolling||selectionDragging||selectionFrom>=0
                ||textList==null||layoutManager==null||chunks==null||words.length==0){
            resumeTtsFollowEpoch=-1L;return false;
        }
        return true;
    }
    private void jumpToResumedTtsWord(boolean precisePosition){
        // Invalidate any earlier layout callbacks, then position the actual line
        // directly. Do not seek audio, restart synthesis or animate the old path.
        final long epoch=++viewportNavigationEpoch;
        resumeTtsFollowEpoch=precisePosition?-1L:epoch;
        textList.stopScroll();
        if(ttsScrollController!=null)ttsScrollController.cancel("FOREGROUND_CATCH_UP");
        restoringScroll=true;
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_SCROLL","FOREGROUND_JUMP word="+index+
            " epoch="+epoch+" precise="+precisePosition);}
        positionReaderAtWord(index,epoch,0,false,false);
    }
    private void refreshTtsPosition(){
        if(mode!=TTS||readerWasPaused||words.length==0)return;
        syncExternalTtsSelection();
        int actual=-1;
        highlightDurationMs=-1L;
        boolean precisePosition=false;
        boolean backupActive=backupTtsForThisBook();
        if(ttsLocal||backupActive){
            AudioPlaybackService s=AudioPlaybackService.instance;
            if(s!=null&&s.isTtsMode()&&docUri.equals(s.getTtsBookUri())&&!s.getCurrentText().isEmpty()){
                actual=map.atCharacter(s.currentTtsWordRange()[0]);
                precisePosition=true;
            }
        }else if(ttsStreamer!=null&&!resetWebSpeechOnBind&&docUri.equals(ttsStreamer.bookUri())
                &&ttsPlayer!=null&&("edge:"+docUri).equals(ttsPlayer.currentBookId())){
            EdgeStreamingService.Clip clip=ttsStreamer.currentClip();
            String problem=ttsStreamer.error();
            if(ttsPlayer!=null&&ttsPlayer.playbackError()!=null&&!ttsPlayer.playbackError().isEmpty())
                problem=ttsPlayer.playbackError();
            // A 429 is recorded in Logcat rather than surfaced as a Toast.
            // Media3 may report the stream failure separately from EdgeStreamingService.
            if(ttsStreamer.lastRateLimit() || (problem!=null &&
                    (problem.contains("HTTP 429") ||
                     problem.contains("Edge TTS ограничил запросы"))))problem="";
            if(problem!=null&&!problem.isEmpty()&&!problem.equals(lastTtsError)){
                lastTtsError=problem;Toast.makeText(this,problem,Toast.LENGTH_LONG).show();
            }else if(problem==null||problem.isEmpty())lastTtsError="";
            if(clip!=null&&ttsPlayer!=null&&(clip.key+":"+clip.start).equals(ttsPlayer.currentKey())){
                String timingKey=clip.key+":"+clip.start;
                java.util.List<EdgeWordTimings.Word> ticks;
                if(clip.file!=null){
                    int timingRevision=prefs.getInt("edge_dictionary_revision_v132",0);
                    final java.io.File file=clip.file;
                    boolean changed=!timingKey.equals(cachedTimingKey)||timingRevision!=cachedTimingRevision||!file.equals(cachedTimingFile);
                    long now=SystemClock.elapsedRealtime();
                    boolean newProbe=!timingKey.equals(probeTimingKey)||timingRevision!=probeTimingRevision||!file.equals(probeTimingFile);
                    if((newProbe||now>=nextTimingProbeAt)&&timingLoadingKey.isEmpty()){
                        probeTimingKey=timingKey;probeTimingRevision=timingRevision;probeTimingFile=file;
                        nextTimingProbeAt=now+750L;
                        timingLoadingKey=timingKey;
                        final long serial=++timingProbeSerial;
                        final long previousLength=cachedTimingSidecarLength,previousModified=cachedTimingSidecarModified;
                        final String spoken=clip.text;
                        final EdgeSpeechTextTransform.Result speech=changed?ttsStreamer.timingSpeech(clip):cachedTimingSpeech;
                        final String requested=timingKey;
                        final String requestedBook=docUri;
                        timingReader.execute(()->{
                            try{
                            java.io.File sidecar=EdgeWordTimings.sidecar(file);
                            long requestedLength=sidecar.length(),requestedModified=sidecar.lastModified();
                            EdgeWordTimings.TimingRead timing=null;
                            if(changed||requestedLength!=previousLength||requestedModified!=previousModified){
                                timing=speech==null?new EdgeWordTimings.TimingRead(EdgeWordTimings.read(file,spoken),"legacy",false):speech.readTimings(file);
                                if(sidecar.length()!=requestedLength||sidecar.lastModified()!=requestedModified){
                                    handler.post(()->{if(serial==timingProbeSerial){timingLoadingKey="";scheduleTtsUi();}});return;
                                }
                            }
                            final EdgeWordTimings.TimingRead result=timing;
                            handler.post(()->{
                                if(serial!=timingProbeSerial||!requested.equals(timingLoadingKey))return;
                                timingLoadingKey="";
                                if(isDestroyed()||ttsPlayer==null||!requestedBook.equals(docUri)||!("edge:"+requestedBook).equals(ttsPlayer.currentBookId())||!requested.equals(ttsPlayer.currentKey())||timingRevision!=prefs.getInt("edge_dictionary_revision_v132",0)||!file.equals(clip.file)){
                                    nextTimingProbeAt=0L;{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL","STALE_TIMING_REJECTED start="+clip.start);}scheduleTtsUi();return;}
                                if(result==null)return;
                                EdgeWordTimings.TimingRead timingResult=result;
                                java.util.List<EdgeWordTimings.Word> loaded=timingResult.words;
                                if(!changed){if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL","TIMING_CACHE_RELOAD start="+clip.start);}
                                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL","TIMING_CACHE_READ start="+clip.start+" status="+timingResult.status+" mapped="+loaded.size()+" revision="+timingRevision);}
                                cachedTimingWords=loaded;
                                cachedTimingAssessment=timingResult;cachedTimingSpeech=speech;
                                cachedTimingRepairChecked=false;lastTimingRepairProbe=0L;
                                cachedTimingKey=requested;cachedTimingRevision=timingRevision;cachedTimingFile=file;
                                cachedTimingSidecarLength=requestedLength;cachedTimingSidecarModified=requestedModified;
                                if(ttsStreamer!=null&&timingResult.coverage!=null&&timingResult.coverage.expected.length==clip.end-clip.start){
                                    EdgeWordTimings.Coverage quality=timingResult.coverage;
                                    if(ReaderDiagnosticLog.detailedTts()){
                                        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL","TIMING_COVERAGE start="+clip.start+" status="+timingResult.status+" expected="+quality.spokenCount+" covered="+quality.coveredCount+" missing="+quality.missing+" raw="+timingResult.raw.size());}
                                        int lastSentence=-1;
                                        for(int w=clip.start;w<clip.end&&w<words.length;w++){
                                            int relative=w-clip.start;
                                            if(!quality.expected(relative))continue;
                                            if(!quality.covered(relative)){if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL","TIMING_MISSING_WORD word="+w+" clip="+clip.start);}
                                            int sentence=sentences().beginning(w);
                                            if(sentence!=lastSentence){lastSentence=sentence;
                                                if(sentence>=clip.start){if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL","SENTENCE_FIRST_WORD word="+w+" timing="+quality.covered(relative)+" clip="+clip.start+" structural_start="+sentence);}
                                            }
                                        }
                                    }
                                    if(timingResult.repairRequired()&&speech!=null)cachedTimingRepairChecked=ttsStreamer.requestTimingRepair(clip,file,speech,timingResult);
                                }else if(timingResult.coverage!=null&&timingResult.coverage.expected.length!=clip.end-clip.start){
                                    cachedTimingRepairChecked=true;
                                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL","TIMING_INDEX_MAP_MISMATCH start="+clip.start+" expected="+(clip.end-clip.start)+" source_tokens="+timingResult.coverage.expected.length);}
                                }
                                if(loaded.isEmpty()&&!requested.equals(lastMissingTimingKey)){
                                    lastMissingTimingKey=requested;
                                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("HIGHLIGHT","WORD_TIMINGS_EMPTY clip="+requested);}
                                }
                                scheduleTtsUi();
                            });
                            }catch(RuntimeException failure){
                                handler.post(()->{if(serial==timingProbeSerial){timingLoadingKey="";nextTimingProbeAt=SystemClock.elapsedRealtime()+750L;
                                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL","TIMING_PROBE_FAILED type="+failure.getClass().getSimpleName());}scheduleTtsUi();}});
                            }
                        });
                    }
                    if(timingKey.equals(cachedTimingKey)&&!changed&&cachedTimingAssessment!=null&&
                            cachedTimingAssessment.repairRequired()&&!cachedTimingRepairChecked&&
                            ttsPlayer.playRequested()&&SystemClock.elapsedRealtime()-lastTimingRepairProbe>=1000L){
                        lastTimingRepairProbe=SystemClock.elapsedRealtime();
                        cachedTimingRepairChecked=ttsStreamer.requestTimingRepair(clip,clip.file,cachedTimingSpeech,cachedTimingAssessment);
                    }
                    ticks=!changed&&timingKey.equals(cachedTimingKey)&&!cachedTimingWords.isEmpty()
                        ?cachedTimingWords:ttsStreamer.liveWords(clip);
                }else ticks=ttsStreamer.liveWords(clip);
                int at=EdgeWordTimings.at(ticks,ttsPlayer.positionMs());
                if(at>=0){
                    EdgeWordTimings.Word mark=ticks.get(at);
                    actual=map.atCharacter(ttsStreamer.charForWord(clip.start)+mark.from);
                    highlightDurationMs=(long)(mark.durationMs/Math.max(.35f,ttsPlayer.playbackSpeed()));
                    precisePosition=true;
                }
                else if(ticks.isEmpty()||foregroundSpeechSync)
                    actual=foregroundSpeechSync?clip.start:speechPosition.withoutTimings(ttsPlayer.currentKey(),clip.start);
            }
        }
        boolean active=ttsCurrentlyPlaying();
        // Only confirmed audio may move the displayed reading cursor. A manual
        // sentence jump remains authoritative until its Media3 track actually starts;
        // an 8-second timer must never turn the old audio into the new position.
        String audibleKey="";
        int audibleStart=-1;
        long audibleMs=0L;
        if((ttsLocal||backupActive)&&actual>=0){
            audibleKey=(backupActive?"backup:":"android:")+docUri;
            audibleStart=actual;
        }else if(!ttsLocal&&ttsPlayer!=null){
            audibleKey=ttsPlayer.currentKey();
            audibleStart=ttsPlayer.currentStartWord();
            audibleMs=ttsPlayer.positionMs();
        }
        boolean matchedLocal=(ttsLocal||backupActive)&&actual>=0&&AudioPlaybackService.instance!=null
            &&docUri.equals(AudioPlaybackService.instance.getTtsBookUri());
        boolean matchedEdge=!ttsLocal&&!backupActive&&actual>=0&&ttsPlayer!=null&&ttsStreamer!=null
            &&("edge:"+docUri).equals(ttsPlayer.currentBookId())&&docUri.equals(ttsStreamer.bookUri())
            &&audibleStart>=0&&actual>=audibleStart&&actual<ttsPlayer.currentEndWord();
        boolean confirmed=matchedLocal||matchedEdge;
        if(foregroundSpeechSync&&confirmed){speechPosition.reset();pendingTtsWord=-1;foregroundSpeechSync=false;}
        // Local service range is synchronous and authoritative, including a headset rewind.
        int checked=matchedLocal&&!speechPosition.pending()?actual:
            speechPosition.accept(audibleKey,audibleStart,audibleMs,actual,confirmed);
        if(checked<0&&actual>=0&&pendingTtsWord>=0&&lastIgnoredEpoch!=navigationEpoch){
            lastIgnoredEpoch=navigationEpoch;
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("NAVIGATION","NAVIGATION_IGNORED_STALE epoch="+navigationEpoch+
                " actual="+actual+" selected="+pendingTtsWord);}
        }
        actual=checked;
        if(ReaderDiagnosticLog.detailedTts()&&actual>=0&&actual!=index&&precisePosition){
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL","WORD_BOUNDARY_MAPPED word="+actual+" pos_ms="+audibleMs+" first="+isFirstSpokenWord(actual));}
            if(active&&actual>index+1&&actual-index<=50&&!awaitingTtsResumeFollow()&&pendingTtsWord<0){
                int lexical=0,missing=0,timed=0,grouped=0,ignored=0,unknown=0;
                EdgeWordTimings.Coverage coverage=cachedTimingAssessment!=null&&cachedTimingKey.equals(audibleKey)?cachedTimingAssessment.coverage:null;
                for(int w=Math.max(0,index+1);w<actual&&w<words.length;w++){
                    if(!EdgeWordTimings.TOKENS.matcher(words[w]).find())continue;
                    lexical++;int rel=w-audibleStart;
                    if(coverage==null||rel<0||rel>=coverage.expected.length)unknown++;
                    else if(!coverage.expected(rel))ignored++;
                    else if(!coverage.covered(rel))missing++;
                    else if(coverage.starts(rel))timed++;
                    else grouped++;
                }
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_DETAIL",(lexical==0?"HIGHLIGHT_SEPARATOR_SKIP":"HIGHLIGHT_INDEX_GAP")+" from="+index+" to="+actual+" lexical="+lexical+" missing_timing="+missing+" timed="+timed+" grouped="+grouped+" ignored="+ignored+" unknown="+unknown+" pos_ms="+audibleMs);}
            }
        }
        if(pendingTtsWord>=0&&!speechPosition.pending()){
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("NAVIGATION","PENDING_SELECTION_CONFIRMED word="+actual);}
            pendingTtsWord=-1;
        }
        // Edge and local TTS are credited only for listening across chapter boundaries.
        if(mode==TTS&&active&&actual>=0&&actual<words.length){
            int chapter=chapterForWord(actual);
            long time=SystemClock.elapsedRealtime();
            if(chapter>=0){
                if(fishingTtsChapter<0){
                    fishingTtsChapter=chapter;fishingTtsStartWord=actual;
                    fishingTtsAccumulatedMs=0;
                }else if(chapter!=fishingTtsChapter){
                    if(fishingTtsAccumulatedMs>=30000L && Math.abs(actual-fishingTtsStartWord)>=25)
                        ChteicoStore.awardAudioChapter(this,docUri,fishingTtsChapter);
                    fishingTtsChapter=chapter;fishingTtsStartWord=actual;fishingTtsAccumulatedMs=0;
                }else if(fishingTtsTime>0){
                    fishingTtsAccumulatedMs+=Math.min(700L,Math.max(0,time-fishingTtsTime));
                }
            }
            fishingTtsTime=time;
        }else fishingTtsTime=0;
        if(confirmed&&actual>=0&&actual<words.length){
            boolean resumeFollow=awaitingTtsResumeFollow();
            boolean moved=actual!=index;
            if(moved){
                int old=index;index=actual;refreshHighlight(old);updateProgress();updateChapterTitle();
                saveLight(false);
                // A manual drag owns the viewport until overlay, mode return, or Play.
                if(!resumeFollow&&!followSuspended&&!selectionDragging&&selectionFrom<0)
                    ensureWordVisible(false);
            }
            if(resumeFollow){
                // A clip-start fallback can arrive before its timing sidecar.
                // Keep the catch-up armed until a precise position is available.
                if(moved||(!restoringScroll&&!isActiveWordVisible())||(precisePosition&&restoringScroll))
                    jumpToResumedTtsWord(precisePosition);
                else if(precisePosition)resumeTtsFollowEpoch=-1L;
            }
        }
        if(mode==TTS&&!ttsCurrentlyPlaying()&&ttsScrollController!=null)
            ttsScrollController.cancel("PLAYBACK_STOPPED");
        if(mode==TTS){updateChapterTitle();updateFloatingCaption();}
        updatePlayButtonIfChanged();
        if(!lastEdgeProgressStatus.equals(edgeProgressStatus()))updateProgress();
        updateSleepTimerBadge();
    }
    /** Keep the overlay icon in sync with the engine actually speaking this book. */
    private String lastRenderedTtsEngineIconKey="";
    private void refreshActiveTtsIcon(){
        if(toolbarEngineAction==null || toolbarEngineBadge==null || mode!=TTS)return;
        AudioPlaybackService backup=AudioPlaybackService.instance;
        boolean backupActive=!ttsLocal && backupTtsForThisBook();
        String packageName=backupActive && backup!=null ? backup.activeBackupEnginePackage() :
            (ttsLocal ? prefs.getString("tts_engine","") : "");
        if(packageName==null)packageName="";
        String iconKey=backupActive?"backup:"+packageName:(ttsLocal?"local:"+packageName:"edge");
        if(iconKey.equals(lastRenderedTtsEngineIconKey))return;
        lastRenderedTtsEngineIconKey=iconKey;
        toolbarEngineAction.setImageResource(ttsLocal?R.drawable.ic_android_tts:R.drawable.ic_edge_tts);
        toolbarEngineAction.setColorFilter(contrast(accent()));
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_SWITCH","TTS_BADGE_UPDATED engine="+
            (backupActive?"backup":ttsLocal?"local":"edge"));}
        if(ttsLocal || backupActive){
            toolbarEngineBadge.setImageDrawable(TtsEngineIcons.load(this,packageName));
            toolbarEngineAction.setContentDescription((backupActive?"Резервная озвучка: ":"Способ озвучивания: ")+TtsEngineIcons.label(this,packageName));
        }else{
            toolbarEngineBadge.setImageDrawable(TtsEngineIcons.edge(this));
            toolbarEngineAction.setContentDescription("Способ озвучивания: Microsoft Edge TTS");
        }
        toolbarEngineBadge.setVisibility(View.VISIBLE);
    }
    private void updatePlayButtonIfChanged(){
        refreshActiveTtsIcon();
        boolean now=ttsCurrentlyPlaying();
        if(!playStateRendered||lastRenderedTtsPlayState!=now){
            lastRenderedTtsPlayState=now;playStateRendered=true;updatePlayButton();
        }
    }
    private void chooseTtsEngine(){
        if(mode!=TTS)return;
        UiNavigationSheet.showTopCustom(this,"Способ озвучивания",(choices,dialog)->{
            int[] icons={R.drawable.ic_android_tts,R.drawable.ic_edge_tts};
            String[] titles={"Системный оффлайн движок","Microsoft Edge TTS"};
            for(int i=0;i<2;i++){
                final boolean localChoice=i==0;
                LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(14),dp(10),dp(14),dp(10));
                row.setBackground(UiColorScheme.selectionOutline(this,ttsLocal==localChoice,UiColorScheme.neutral(this),14));
                ImageView picture=new ImageView(this);picture.setImageResource(icons[i]);
                picture.setColorFilter(contrast(buttonBg()));
                row.addView(picture,new LinearLayout.LayoutParams(dp(28),dp(28)));
                TextView name=text(titles[i],16);name.setPadding(dp(12),0,dp(6),0);
                row.addView(name,new LinearLayout.LayoutParams(0,-2,1));
                ImageView engine=new ImageView(this);
                engine.setImageDrawable(localChoice?TtsEngineIcons.load(this,prefs.getString("tts_engine","")):TtsEngineIcons.edge(this));
                engine.setScaleType(ImageView.ScaleType.FIT_CENTER);
                row.addView(engine,new LinearLayout.LayoutParams(dp(27),dp(27)));
                ImageView chosen=TtsSelectionMark.view(this,ttsLocal==localChoice);
                LinearLayout.LayoutParams markLp=new LinearLayout.LayoutParams(dp(24),dp(24));markLp.leftMargin=dp(9);
                row.addView(chosen,markLp);
                row.setOnClickListener(v->{dialog.dismiss();
                    final boolean backupActive=backupTtsForThisBook();
                    // Re-selecting Edge MUST work if a fallback voice is still active.
                    if(!TtsSwitchPolicy.shouldSwitch(ttsLocal,localChoice,backupActive))return;
                    final boolean shouldResume=ttsCurrentlyPlaying();
                    final int position=index;
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_SWITCH","TTS_FORCE_SELECTION engine="+
                        (localChoice?"local":"edge")+" backup="+backupActive+
                        " resume="+shouldResume+" word="+position);}
                    if(!localChoice){
                        ReaderTtsController.stopLocal(this);
                        if(shouldResume){if(ReaderDiagnosticLog.enabled()) EdgeStartupTrace.begin("force_edge");}
                    }else if(ttsPlayer!=null)ttsPlayer.pause();
                    releaseTts();ttsLocal=localChoice;
                    if(!localChoice&&!sentences().isEmpty()){
                        // Force-switch always restarts at the complete sentence.
                        // A later service bind must not reset the anchor to word #2.
                        int first=sentences().beginning(index);
                        if(first!=index){int old=index;index=first;refreshHighlight(old);}
                        pendingTtsWord=first;
                        SentenceChunks.Chunk sentence=sentences().atWordRange(first);
                        speechPosition.seek(first,sentence==null?first+1:sentence.toWord);
                    }
                    lastRenderedTtsEngineIconKey="";
                    prefs.edit().putBoolean("tts_last_local",localChoice)
                        .putInt("tts_word:"+docUri,index).apply();
                    refreshActiveTtsIcon();startTtsSession(shouldResume,!localChoice);
                });
                LinearLayout.LayoutParams rowLp=new LinearLayout.LayoutParams(-1,dp(70));rowLp.bottomMargin=dp(8);
                choices.addView(row,rowLp);
            }
        });
    }
    private void chooseTtsVoice(){
        if(mode!=TTS)return;
        if(ttsLocal){LocalVoiceCatalog.show(this,()->startService(new Intent(this,AudioPlaybackService.class)
            .setAction(AudioPlaybackService.ENGINE)));return;}
        EdgeVoiceCatalog.show(this,voice->{
            if(voice.equals(prefs.getString("edge_voice",EdgeVoiceList.DEFAULT)))return;
            prefs.edit().putString("edge_voice",voice).apply();
            if(ttsStreamer!=null)ttsStreamer.choose(voice,null);
        });
    }
    private int chapterEndWord(int startWord){
        if(chapters==null||chapters.size()==0||map.starts.length==0)return map.starts.length;
        BookChapterIndex.Chapter chapter=chapters.atChar(map.starts[map.clamp(startWord)]);
        return chapter==null?map.starts.length:map.atCharacter(chapter.endChar);
    }
    private int chapterEndAfter(int fromWord,int count){
        if(chapters==null||chapters.size()==0){
            // Books without trustworthy TOC use their existing text blocks.
            if(chunks!=null&&chunks.size()>0){
                int block=chunks.chunkForWord(map.clamp(fromWord));
                return chunks.get(Math.min(chunks.size()-1,block+Math.max(1,count)-1)).endWord;
            }
            return map.starts.length;
        }
        int startChar=map.starts.length>0?map.starts[map.clamp(fromWord)]:0;
        int current=0;
        for(int i=0;i<chapters.size();i++)if(chapters.get(i).startChar<=startChar)current=i;
        int endIdx=Math.min(chapters.size()-1,current+Math.max(1,count)-1);
        return map.atCharacter(chapters.get(endIdx).endChar);
    }
    private void transferSleepMode(int from,int to){
        if(from==to)return;if(readerSleepClock==null)readerSleepClock=new PlaybackSleepCountdown(this,PlaybackSleepCountdown.READER_KEY);
        if(from==TTS&&to!=TTS){
            AudioPlaybackService local=AudioPlaybackService.instance;
            if(local!=null&&local.isTtsMode()&&docUri.equals(local.getTtsBookUri()))local.pauseForAnotherSource();
            if(ttsPlayer!=null&&("edge:"+docUri).equals(ttsPlayer.currentBookId()))ttsPlayer.pause();
            long left=sleepDeadlineRemaining();
            if(left>0){readerSleepClock.setRemainingMillis(left);if(local!=null&&local.isTtsMode()&&docUri.equals(local.getTtsBookUri()))local.setReaderSleepRemainingMillis(0);if(ttsPlayer!=null&&("edge:"+docUri).equals(ttsPlayer.currentBookId()))ttsPlayer.setSleepRemainingMillis(0);prefs.edit().putLong(PlaybackSleepCountdown.TTS_KEY,0L).apply();}
        }else if(from!=TTS&&to==TTS){
            readerSleepClock.freeze();long left=readerSleepClock.remainingMillis();if(left>0){
                prefs.edit().putLong(PlaybackSleepCountdown.TTS_KEY,left).remove(PlaybackSleepCountdown.TTS_CHAPTER_KEY).apply();
                AudioPlaybackService local=AudioPlaybackService.instance;if(ttsLocal&&local!=null&&local.isTtsMode()&&docUri.equals(local.getTtsBookUri()))local.setReaderSleepRemainingMillis(left);
                readerSleepClock.setRemainingMillis(0);
            }
        }
    }
    private long sleepDeadlineRemaining(){
        if(mode!=TTS)return readerSleepClock==null?Math.max(0L,prefs.getLong(PlaybackSleepCountdown.READER_KEY,0L)):readerSleepClock.remainingMillis();
        if(ttsLocal||backupTtsForThisBook()){
            AudioPlaybackService local=AudioPlaybackService.instance;
            if(local!=null&&local.isTtsMode()&&docUri.equals(local.getTtsBookUri()))return local.getSleepRemainingMillis();
        }else if(ttsPlayer!=null)return ttsPlayer.sleepRemainingMs();
        return Math.max(0L,prefs.getLong(PlaybackSleepCountdown.TTS_KEY,0L));
    }
    private int currentPlaybackWord(){
        if(ttsLocal){AudioPlaybackService local=AudioPlaybackService.instance;
            if(local!=null&&local.isTtsMode()){
                int[] spoken=local.currentTtsWordRange();
                return map.clamp(map.atCharacter(spoken[0]));
            }
        }else if(ttsPlayer!=null&&ttsStreamer!=null){
            EdgeStreamingService.Clip playingClip=ttsStreamer.currentClip();
            if(playingClip!=null&&playingClip.start<=index&&index<playingClip.end)return map.clamp(index);
            if(playingClip!=null)return map.clamp(playingClip.start);
        }
        return map.clamp(index);
    }
    private int sleepTargetWord(){
        if(mode!=TTS)return -1;
        if(ttsLocal||backupTtsForThisBook()){AudioPlaybackService local=AudioPlaybackService.instance;
            if(local!=null&&local.isTtsMode()&&local.ttsSleepEndWord()>=0)
                return local.ttsSleepEndWord();
            return prefs.getInt(PlaybackSleepCountdown.TTS_CHAPTER_KEY,-1);
        }
        if(ttsPlayer!=null)return ttsPlayer.sleepChapterEndWord();
        return prefs.getInt(PlaybackSleepCountdown.TTS_CHAPTER_KEY,-1);
    }
    private long sleepChapterRemaining(){
        int end=sleepTargetWord();if(end<0||words.length==0)return -1;
        int remaining=Math.max(0,end-currentPlaybackWord());
        return (remaining*60000L)/Math.max(1,TtsWpm.get(this));
    }
    private boolean sleepTimerActive(){
        return sleepDeadlineRemaining()>0||sleepTargetWord()>=0;
    }
    private void updateSleepTimerBadge(){
        if(toolbarSleepValue==null)return;
        long fixed=sleepDeadlineRemaining();
        long chapter=fixed<=0?sleepChapterRemaining():-1L;
        String label=fixed>0?((fixed+59999L)/60000L)+"м":
            chapter>=0?((chapter+59999L)/60000L)+"м":"";
        if(!label.contentEquals(toolbarSleepValue.getText())){
            toolbarSleepValue.setText(label);
            if(toolbarSleepAction!=null)toolbarSleepAction.setContentDescription(label.isEmpty()?"Таймер сна выключен":
                "Таймер сна, осталось "+label+(chapter>=0?" до конца главы":""));
        }
        if(toolbarSleepAction instanceof FrameLayout){
            FrameLayout badge=(FrameLayout)toolbarSleepAction;
            for(int i=0;i<badge.getChildCount();i++)if(badge.getChildAt(i) instanceof ImageView){
                SleepTimerBadge.layout(badge,(ImageView)badge.getChildAt(i),toolbarSleepValue,!label.isEmpty(),22);
                break;
            }
        }
    }
    private void chooseReaderSleep(){
        if(mode!=TTS){SleepTimerSheet.open(this,false,new SleepTimerSheet.Listener(){
            public void minutes(int minutes){if(readerSleepClock==null)readerSleepClock=new PlaybackSleepCountdown(ReaderActivity.this,PlaybackSleepCountdown.READER_KEY);ReaderSleepNotice.consume(ReaderActivity.this,docUri);readerSleepClock.setMinutes(minutes);syncReaderSleep();updateSleepTimerBadge();}
            public void chapters(int count){}
            public long remainingMillis(int count){return -1;}
        });return;}
        chooseTtsSleep();
    }
    private void chooseTtsSleep(){
        if(mode!=TTS)return;
        SleepTimerSheet.open(this,new SleepTimerSheet.Listener(){
            @Override public void minutes(int minutes){
                ReaderSleepNotice.consume(ReaderActivity.this,docUri);
                long left=Math.max(0L,Math.min(10080L,minutes))*60000L;
                prefs.edit().putLong(PlaybackSleepCountdown.TTS_KEY,left).remove(PlaybackSleepCountdown.TTS_CHAPTER_KEY).apply();
                AudioPlaybackService local=AudioPlaybackService.instance;
                if((ttsLocal||backupTtsForThisBook())&&local!=null&&local.isTtsMode()&&docUri.equals(local.getTtsBookUri()))local.setReaderSleepRemainingMillis(left);
                else if(!ttsLocal&&ttsPlayer!=null)ttsPlayer.setSleepMinutes(minutes);
                updateSleepTimerBadge();scheduleTtsUi();
            }
            @Override public void chapters(int count){
                int end=chapterEndAfter(currentPlaybackWord(),count);
                prefs.edit().putLong(PlaybackSleepCountdown.TTS_KEY,0L).putInt(PlaybackSleepCountdown.TTS_CHAPTER_KEY,end).apply();
                if(ttsLocal||backupTtsForThisBook()){
                    AudioPlaybackService local=AudioPlaybackService.instance;
                    if(local==null||!local.isTtsMode()||!docUri.equals(local.getTtsBookUri()))return;
                    startService(new Intent(ReaderActivity.this,AudioPlaybackService.class)
                        .setAction(AudioPlaybackService.SLEEP).putExtra("minutes",-count).putExtra("end_word",end));
                }else if(ttsPlayer!=null)ttsPlayer.setSleepChapterEnd(end);
                updateSleepTimerBadge();scheduleTtsUi();
            }
            @Override public long remainingMillis(int count){
                int position=currentPlaybackWord(),end=chapterEndAfter(position,count);
                return Math.max(0,end-position)*60000L/Math.max(1,TtsWpm.get(ReaderActivity.this));
            }
        });
    }
    @Override protected void onResume(){super.onResume();
        if(liveTranslation!=null){readerWasPaused=false;readPreferences();mode=NORMAL;applyEffectivePages();startReaderSleepUi();applyReaderAppearance();syncPageFullscreen(true);applyFullscreenUi();applySystemBars(fullscreenPagesActive);applyScrollControlsVisibility();liveTranslation.resumeView();return;}
        if(translationOpening){readerWasPaused=false;startReaderSleepUi();applySystemBars(false);return;}
        final boolean resumedFromPause=readerWasPaused;
        final boolean resumeSpeechMode=mode==TTS;
        if(resumedFromPause&&resumeSpeechMode){foregroundSpeechSync=true;userScrolling=false;manualViewportMovement=false;}
        readerWasPaused=false;startReaderSleepUi();
        if(resumedFromPause&&words.length>0&&!followSuspended&&mode!=TTS) returnToActiveWord();
        if(!localStateReceiverRegistered){
            IntentFilter stateFilter=new IntentFilter(AudioPlaybackService.ACTION_STATE);
            if(Build.VERSION.SDK_INT>=33)this.registerReceiver(localStateReceiver,stateFilter,Context.RECEIVER_NOT_EXPORTED);
            else this.registerReceiver(localStateReceiver,stateFilter);
            localStateReceiverRegistered=true;
        }
        chteicoResumed=true;chteicoLastNormalCredit=SystemClock.elapsedRealtime();chteicoTouch();handler.removeCallbacks(chteicoReadTick);handler.postDelayed(chteicoReadTick,10000);
        if(prefs!=null){
        int oldBg=bg,oldFg=fg,oldSize=size,oldFont=font,oldMode=mode,oldPortion=portion,oldLineSpacing=lineSpacingPercent;
        int oldCursorBg=cursorBackground,oldCursorText=cursorText,oldCursorScale=cursorScale;
        RsvpAppearance oldRsvpAppearance=rsvpAppearance;
        int oldNormalText=normalSelectText,oldNormalScale=normalSelectScale,oldButton=buttonColor,oldAccent=accentButtonColor;
        int oldHighlightColor=sentenceHighlightColor,oldHighlightOpacity=sentenceHighlightOpacity;
        int oldWordColor=ttsWordHighlightColor,oldWordOpacity=ttsWordHighlightOpacity;
        boolean oldWordEnabled=ttsWordHighlightEnabled;
        int oldFocus=focusColor,oldLineColor=lineColor,oldLinePos=linePosition;
        boolean oldPoint=focusPoint,oldLines=focusLinesEnabled;

        readPreferences();
        applyEffectivePages();updateReaderViewIcon();
        // Speech-only punctuation/dictionary settings can change while the
        // settings screen is open; refresh the Edge cache identity on return.
        if(ttsStreamer!=null)ttsStreamer.refreshSettings();
        int wantedMode=mode;
        if(root!=null&&words.length>0&&wantedMode!=oldMode){
            mode=oldMode;applyEffectivePages();setMode(wantedMode);
        }
        if(root!=null&&words.length>0&&(!lastAppliedFont.equals(ReaderFontLibrary.appearanceKey(this,prefs))||oldBg!=bg||oldFg!=fg||oldSize!=size||oldLineSpacing!=lineSpacingPercent||oldFont!=font||oldMode!=mode||oldPortion!=portion
            ||oldCursorBg!=cursorBackground||oldCursorText!=cursorText||oldCursorScale!=cursorScale||oldNormalText!=normalSelectText
            ||!rsvpAppearance.equals(oldRsvpAppearance)||oldNormalScale!=normalSelectScale||oldButton!=buttonColor||oldAccent!=accentButtonColor||accentAtDraw!=UiColorScheme.accent(this)||panelAtDraw!=panelColor()
            ||oldHighlightColor!=sentenceHighlightColor||oldHighlightOpacity!=sentenceHighlightOpacity
            ||oldWordColor!=ttsWordHighlightColor||oldWordOpacity!=ttsWordHighlightOpacity||oldWordEnabled!=ttsWordHighlightEnabled||oldFocus!=focusColor||oldLineColor!=lineColor
            ||oldLinePos!=linePosition||oldPoint!=focusPoint||oldLines!=focusLinesEnabled))applyReaderAppearance();
        else if(words.length>0){updateVisibleAnnotations();updateCursorScrollAction();}
        syncPageFullscreen(true);applyFullscreenUi();applySystemBars(fullscreenPagesActive);
        applyScrollControlsVisibility();
        }
        // Arm after any preference-driven redraw has established the new epoch.
        if(mode==TTS){
            if(resumedFromPause&&resumeSpeechMode&&!followSuspended&&!userScrolling
                    &&!selectionDragging&&selectionFrom<0){
                resumeTtsFollowEpoch=viewportNavigationEpoch;
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TTS_SCROLL","FOREGROUND_CATCH_UP_ARMED word="+index+
                    " epoch="+viewportNavigationEpoch);}
            }
            refreshTtsPosition();scheduleTtsUi();
        }
        resolveNextTextWork();
    }
    @Override protected void onPause(){
        if(speechPreview!=null)speechPreview.stop();
        if(mode==TTS&&!readerWasPaused)refreshTtsPosition();
        // Save the visible page, not an earlier playback cursor, before layout changes.
        if(fullscreenPagesActive&&mode==NORMAL&&liveTranslation==null&&!translationOpening&&!restoringScroll&&textList!=null&&textList.getVisibility()==View.VISIBLE){
            rememberVisibleViewport();if(viewportWord>=0&&!docUri.isEmpty()){followSuspended=true;prefs.edit().putInt(ReaderPageMath.POSITION+docUri,viewportWord).apply();}
        }
        handler.removeCallbacks(readerSleepTick);if(readerSleepClock!=null&&mode!=TTS){if(readerSleepClock.tick(false))ReaderSleepNotice.publish(this,docUri);readerSleepClock.freeze();}if(textList!=null)textList.resetPages();
        if(liveTranslation!=null||translationOpening){readerWasPaused=true;if(liveTranslation!=null)liveTranslation.persistPosition();
            if(localStateReceiverRegistered){try{this.unregisterReceiver(localStateReceiver);}catch(Exception ignored){}localStateReceiverRegistered=false;}
            applySystemBars(fullscreenPagesActive);super.onPause();return;}
        readerWasPaused=true;
        initialPositionPending=false;positionController.cancel();restoringScroll=false;
        resumeTtsFollowEpoch=-1L;
        flushChteicoWords();
        if(ttsScrollController!=null)ttsScrollController.cancel("ACTIVITY_PAUSED");
        if((mode==TTS||mode==CURSOR)&&textList!=null&&textList.getAlpha()==1f){
            viewportNavigationEpoch++;
            restoringScroll=false;
            textList.stopScroll();
        }
        cancelTtsUi();
        if(localStateReceiverRegistered){try{this.unregisterReceiver(localStateReceiver);}catch(Exception ignored){}
            localStateReceiverRegistered=false;}
        chteicoResumed=false;handler.removeCallbacks(chteicoReadTick);
        chteicoCompleteIfReachedEnd();save();stop();applySystemBars(fullscreenPagesActive);super.onPause();
    }
    @Override protected void onDestroy(){
        if(speechPreview!=null)speechPreview.stop();
        imageGallery.clear();illustrationLoader.close();
        handler.removeCallbacks(readerSleepTick);if(textList!=null)textList.resetPages();
        if(liveTranslation!=null){liveTranslation.persistPosition();liveTranslation.stop();liveTranslation=null;}
        if(localStateReceiverRegistered){try{this.unregisterReceiver(localStateReceiver);}catch(Exception ignored){}localStateReceiverRegistered=false;}
        if(translationWorker!=null)translationWorker.interrupt();
        cancelInlineTasks();inlineExecutor.shutdownNow();
        bookLoadSerial++;modeRequestSerial++;if(bookLoadThread!=null)bookLoadThread.interrupt();
        if(!pinnedWebUri.isEmpty())WebPageImporter.unpin(pinnedWebUri);
        if(ttsScrollController!=null){ttsScrollController.dispose();ttsScrollController=null;}
        dismissSelectionMenu();
        if(annotationStore!=null){annotationStore.close();annotationStore=null;}
        timingReader.shutdownNow();if(mode==TTS)releaseTts();stop();applySystemBars(false);super.onDestroy();}
    private boolean webPromoted,webSaving;
    private String pinnedWebUri="";
    private void saveWebLocal(boolean exit){
        if(webSaving)return;saveLight(true);webSaving=true;stop();final String original=docUri;final String name=title;
        new Thread(()->{try{
            final String[] next={original};DownloadOperationCoordinator.run(getApplicationContext(),DownloadsRepository.webMutation(this,original),()->next[0]=WebPageImporter.saveLocal(this,original,name));
            runOnUiThread(()->{webSaving=false;webPromoted=true;if(isDestroyed())return;Toast.makeText(this,"Страница сохранена",Toast.LENGTH_SHORT).show();
                if(!exit){startActivity(new Intent(this,ReaderActivity.class).putExtra("book_uri",next[0]).putExtra("reset",false));finish();}else BackNavigation.back(this);});
        }catch(Exception e){{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("WEB_SAVE","ERROR type="+e.getClass().getSimpleName());}runOnUiThread(()->{webSaving=false;if(!isDestroyed())Toast.makeText(this,"Не удалось сохранить веб-страницу: "+e.getMessage(),Toast.LENGTH_LONG).show();});}},"web-save").start();
    }
    private void rememberWebSaveChoice(boolean checked){
        if(checked){prefs.edit().putBoolean("web_save_prompt_enabled",false).apply();{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("WEB_SAVE_PROMPT_DISABLED","user=true");}}
    }
    @Override protected void onSaveInstanceState(Bundle out){
        out.putString("reader_document",docUri);if(liveTranslation!=null){out.putInt("live_translation_at",liveTranslation.visibleSource());out.putInt("live_translation_mode",liveTranslation.readingMode);out.putBoolean("live_translation_whole",liveTranslation.whole);}super.onSaveInstanceState(out);
    }
    @Override public void onBackPressed(){
        if(UniversalDrawer.closeIfOpen(this))return;
        if(mode==RSVP&&playing&&!rsvpChromeShown){setRsvpPanels(true,true);return;}
        if(fullscreenPagesActive&&!fullscreenPanelsShown&&selectionFrom<0){setFullscreenPanels(true,true);return;}
        if(liveTranslation!=null){liveTranslation.back();return;}if(translationOpening)return;
        if(webSaving)return;
        if(!webPromoted&&WebPageImporter.temporary(this,docUri)){
            if(!prefs.getBoolean("web_save_prompt_enabled",true)){{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("WEB_SAVE_PROMPT_SKIPPED","disabled=true");}BackNavigation.back(this);return;}
            android.widget.CheckBox remember=new android.widget.CheckBox(this);remember.setText("Больше не спрашивать");
            remember.setTextColor(UiColorScheme.foreground(this));remember.setPadding(dp(18),0,dp(18),dp(8));
            remember.setButtonTintList(android.content.res.ColorStateList.valueOf(UiColorScheme.accent(this)));
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("WEB_SAVE_PROMPT_SHOWN","temporary=true");}
            new SwipeDialogs.Builder(this).setTitle("Сохранить веб-страницу?").setIcon(R.drawable.ic_save_local)
                .setMessage(title+"\n\nСохраните страницу локально, чтобы продолжить чтение позднее без повторной загрузки.")
                .setView(remember)
                .setNegativeButton("Отмена",(d,w)->{rememberWebSaveChoice(remember.isChecked());{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("WEB_CLOSE","WITHOUT_SAVE");}BackNavigation.back(this);})
                .setPositiveButton("Сохранить",(d,w)->{rememberWebSaveChoice(remember.isChecked());saveWebLocal(true);}).show();return;
        }BackNavigation.back(this);
    }
}
