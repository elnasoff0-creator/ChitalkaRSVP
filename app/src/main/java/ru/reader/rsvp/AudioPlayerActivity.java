package ru.reader.rsvp;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import org.json.JSONArray;
import java.util.*;

/** Standalone audio interface. Playback remains in AudioPlaybackService on navigation. */
public class AudioPlayerActivity extends NavigationActivity {
    private static final int FILE_PICK=301, FOLDER_PICK=302, COVER_PICK=303;
    LinearLayout root,playRow,overallTimes; FrameLayout coverArea; TextView overallLabel; ScrollView ttsTextFrame; TextView title,info,elapsed,duration,spokenText,wholeProgress,speedAction; View timerAction; TextView timerValue; SeekBar progress, totalProgress; TextView chapterElapsed, chapterDuration, overallTime, overallPercent, overallRemaining, speedValue; View chapterPicker; android.widget.ImageView coverImage, playIcon, coverPlaceholderIcon; TextView coverPlaceholderText;
    Handler handler=new Handler(Looper.getMainLooper()); boolean dragging=false, draggingTotal=false;String bookUri=""; AudioLibrary.Book selected;
    private int shownTtsPosition = -1;
    private int shownSeekSeconds=-1,shownSeekMinutes=-1;
    private boolean shownTtsMode = false;
    private int lastPlayImage=0;
    private String lastSpokenText="";
    private int lastSpokenFrom=-2,lastSpokenTo=-2;
    private boolean showingTtsCover = false;
    private String displayedTtsCoverUri = "";
    private int ttsCoverRequest = 0;
    private int audioCoverRequest=0;
    private java.util.concurrent.Future<?> audioCoverTask;
    private void cancelAudioCover(){if(audioCoverTask!=null)audioCoverTask.cancel(true);audioCoverTask=null;}
    private String pendingAudioCoverUri="";
    private final java.util.concurrent.ExecutorService coverExecutor=java.util.concurrent.Executors.newSingleThreadExecutor();
    private String displayedAudioCoverKey="";
    private int coverLayoutChanges;
    private View nextAudioOverlay; private String nextAudioResolved="",nextAudioDismissed=""; private long nextAudioRequest;
    int BACKGROUND=0xfff3e7d5, TEXT=0xff30221e; final int ACCENT=0xff94583b;
    BroadcastReceiver receiver=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){refresh();}};
    Runnable updater=new Runnable(){public void run(){refresh();handler.postDelayed(this,1000);}};
    int primaryColor(){return ReaderButtonColors.accent(this,ACCENT);}
    int neutralColor(){return ReaderButtonColors.neutral(this,0xfffff8ef);}
    int neutralInk(){return ReaderButtonColors.contrastingText(neutralColor());}
    int primaryInk(){return ReaderButtonColors.contrastingText(primaryColor());}
    int dp(int n){return (int)(getResources().getDisplayMetrics().density*n+.5f);}
    GradientDrawable bg(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    TextView label(String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(TEXT);return v;}
    TextView control(String text,View.OnClickListener action){TextView t=label(text,19);t.setGravity(Gravity.CENTER);t.setTextColor(neutralInk());t.setBackground(bg(neutralColor(),13));t.setOnClickListener(action);t.setPadding(dp(10),dp(12),dp(10),dp(12));return t;}
    View topAction(int icon,String description,View.OnClickListener action){
        FrameLayout box=new FrameLayout(this);
        box.setBackground(bg(neutralColor(),14));
        box.setContentDescription(description);
        box.setOnClickListener(action);
        ImageView graphic=new ImageView(this);graphic.setImageResource(icon);
        graphic.setColorFilter(neutralInk());graphic.setScaleType(ImageView.ScaleType.FIT_CENTER);
        box.addView(graphic,new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));
        return box;
    }
    int audioUsage(String id){return id==null||id.isEmpty()?0:getSharedPreferences("reader",0).getInt("audio_usage:"+id,0);}
    void bumpAudioUsage(String id){if(id==null||id.isEmpty())return;getSharedPreferences("reader",0).edit().putInt("audio_usage:"+id,audioUsage(id)+1).apply();}
    int audioProgress(AudioLibrary.Book book){if(book==null)return 0;int stored=getSharedPreferences("reader",0).getInt("audio_progress:"+book.id,-1);if(stored>=0)return Math.max(0,Math.min(100,stored));int count=Math.max(1,book.uris.size());int seg=Math.max(0,Math.min(count-1,getSharedPreferences("reader",0).getInt("audio_segment:"+book.id,0)));return Math.max(0,Math.min(100,seg*100/count));}
    ArrayList<AudioLibrary.Book> sortedBooks(ArrayList<AudioLibrary.Book> all){Collections.sort(all,(a,b)->{boolean aDone=audioProgress(a)>=100,bDone=audioProgress(b)>=100;if(aDone!=bDone)return aDone?1:-1;int byPopularity=Integer.compare(audioUsage(b.id),audioUsage(a.id));if(byPopularity!=0)return byPopularity;return a.name.compareToIgnoreCase(b.name);});return all;}
    LinearLayout bottomIconControl(int iconRes,String hint,boolean primary,int iconSizeDp,View.OnClickListener action){
        LinearLayout cell=new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        // Identical vertical slots for every button: no baseline-related vertical shift.
        FrameLayout buttonSlot=new FrameLayout(this);
        cell.addView(buttonSlot,new LinearLayout.LayoutParams(-1,dp(60)));
        FrameLayout holder=new FrameLayout(this);
        GradientDrawable buttonBackground;
        if(primary){
            buttonBackground=new GradientDrawable();
            buttonBackground.setShape(GradientDrawable.RECTANGLE);
            buttonBackground.setCornerRadius(dp(12));
            buttonBackground.setColor(primaryColor());
        }else{
            buttonBackground=bg(neutralColor(),12);
        }
        holder.setBackground(buttonBackground);
        holder.setClipToOutline(false);
        holder.setOnClickListener(action);
        holder.setContentDescription(primary?"Воспроизвести или поставить на паузу":hint);
        int holderSize=dp(44);
        FrameLayout.LayoutParams hp=new FrameLayout.LayoutParams(holderSize,holderSize,Gravity.CENTER);
        buttonSlot.addView(holder,hp);
        ImageView icon=new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setColorFilter(primary?primaryInk():neutralInk());
        FrameLayout.LayoutParams ip=new FrameLayout.LayoutParams(dp(iconSizeDp),dp(iconSizeDp),Gravity.CENTER);
        holder.addView(icon,ip);
        TextView cap=label(hint==null?"":hint,10);
        cap.setSingleLine(true);
        cap.setGravity(Gravity.CENTER);
        cell.addView(cap,new LinearLayout.LayoutParams(-1,dp(20)));
        if(primary)playIcon=icon;
        return cell;
    }
    void command(String action){
        Intent intent=new Intent(this,AudioPlaybackService.class).setAction(action);
        if(selected!=null)intent.putExtra("bookId",selected.id);
        startService(intent);handler.postDelayed(this::refresh,150);
    }
    @Override public void onCreate(Bundle b){super.onCreate(b);
        {if(ReaderDiagnosticLog.enabled()) android.util.Log.d("AudioPlayerTiming","onCreate started "+android.os.SystemClock.elapsedRealtime());}bookUri=getIntent().getStringExtra("book_uri");if(bookUri==null||bookUri.isEmpty())bookUri=getSharedPreferences("reader",0).getString("uri","");String id=getIntent().getStringExtra("audio_book_id");AudioPlaybackService initial=AudioPlaybackService.instance;if(id==null&&initial!=null&&!initial.isTtsMode())id=initial.getBookId();if(id!=null)selected=AudioLibrary.find(this,id);if(getIntent().getBooleanExtra("count_usage",false)&&selected!=null)bumpAudioUsage(selected.id);
        if(getIntent().getBooleanExtra("start_tts",false)&&!bookUri.isEmpty()){
            startActivity(new Intent(this,ReaderActivity.class).putExtra("reading_mode_override",3)
                .putExtra("book_uri",bookUri)
                .putExtra("tts_mode_local",getSharedPreferences("reader",0).getBoolean("tts_last_local",true))
                .putExtra("word_index",getIntent().getIntExtra("word_index",getSharedPreferences("reader",0).getInt("tts_word:"+bookUri,0))));
            finish();return;
        }
        draw();String audioAction=getIntent().getStringExtra("audio_action");if(audioAction!=null)handler.post(()->{switch(audioAction){case "tts":loadTts(bookUri,getSharedPreferences("reader",0).getInt("index",0));break;case "voice":voiceMenu();break;case "marks":showMarks();break;case "cover":chooseCover();break;case "sleep":sleepMenu();break;case "speed":speedMenu();break;}});boolean resumeAudio=getIntent().getBooleanExtra("resume_audio",false);
        if(selected!=null&&(AudioPlaybackService.instance==null||AudioPlaybackService.instance.isTtsMode()||!selected.id.equals(AudioPlaybackService.instance.getBookId())))openSelected(selected,resumeAudio);
        else if(resumeAudio&&selected!=null)command(AudioPlaybackService.PLAY);if(getIntent().getBooleanExtra("start_tts",false)&&!bookUri.isEmpty())loadTts(bookUri,getIntent().getIntExtra("word_index",0));}
    int drawnBackground=Integer.MIN_VALUE,drawnText=Integer.MIN_VALUE,drawnAccent=Integer.MIN_VALUE;
    void readPalette(){android.content.SharedPreferences p=getSharedPreferences("reader",0);BACKGROUND=p.getInt("bg",0xfff3e7d5);TEXT=p.getInt("fg",0xff30221e);}
    @Override protected void onResume(){super.onResume();nextAudioResolved="";
        int oldBg=drawnBackground,oldText=drawnText;readPalette();
        if(oldBg!=BACKGROUND||oldText!=TEXT||drawnAccent!=primaryColor()){draw();}else updateCover();
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},427);
if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,new IntentFilter(AudioPlaybackService.ACTION_STATE),Context.RECEIVER_NOT_EXPORTED);else registerReceiver(receiver,new IntentFilter(AudioPlaybackService.ACTION_STATE));handler.post(updater);}
    @Override protected void onDestroy(){cancelAudioCover();audioCoverRequest++;ttsCoverRequest++;handler.removeCallbacksAndMessages(null);coverExecutor.shutdownNow();super.onDestroy();}
    @Override protected void onPause(){handler.removeCallbacks(updater);try{unregisterReceiver(receiver);}catch(Exception ignored){}super.onPause();}
    void draw(){
        nextAudioResolved="";nextAudioOverlay=null;nextAudioRequest++;
        lastPlayImage=0;lastSpokenText="";lastSpokenFrom=-2;lastSpokenTo=-2;
        final long renderStart=ReaderDiagnosticLog.diagnosticTime();
        final AudioPlaybackService initial=AudioPlaybackService.instance;
        final boolean initialTts=selected==null&&initial!=null&&initial.isTtsMode();
        readPalette();drawnBackground=BACKGROUND;drawnText=TEXT;drawnAccent=primaryColor();
        root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(BACKGROUND);
        // The content view already receives the status-bar inset from SafeSystemBars.
        // Do not add a second 29dp top spacer on the player screen.
        root.setPadding(dp(12),dp(6),dp(12),dp(10));
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(top,new LinearLayout.LayoutParams(-1,dp(54)));
        top.addView(topAction(R.drawable.ic_menu_lines,"Главное меню",v->UniversalDrawer.show(this)),new LinearLayout.LayoutParams(dp(44),dp(44)));
        top.addView(new View(this),new LinearLayout.LayoutParams(0,dp(1),1f));
        if(selected==null){TextView method=label("TTS ▾",13);method.setGravity(Gravity.CENTER);
            method.setOnClickListener(v->methodMenu());
            LinearLayout.LayoutParams methodLp=new LinearLayout.LayoutParams(0,dp(44),1);
            methodLp.leftMargin=dp(5);top.addView(method,methodLp);}
        chapterPicker=topAction(R.drawable.ic_list_audio,"Аудиоглавы",v->chapters());
        LinearLayout.LayoutParams chapterLp=new LinearLayout.LayoutParams(dp(44),dp(44));chapterLp.leftMargin=dp(5);
        top.addView(chapterPicker,chapterLp);
        LinearLayout speedGroup=new LinearLayout(this);speedGroup.setOrientation(1);speedGroup.setGravity(Gravity.CENTER);
        speedGroup.setBackground(bg(neutralColor(),15));
        android.widget.ImageView speedIcon=new android.widget.ImageView(this);
        speedIcon.setImageResource(R.drawable.ic_audio_speed);speedIcon.setColorFilter(TEXT);
        speedGroup.addView(speedIcon,new LinearLayout.LayoutParams(dp(25),dp(25)));
        speedValue=label("1×",12);speedValue.setGravity(Gravity.CENTER);
        speedGroup.addView(speedValue,new LinearLayout.LayoutParams(-1,dp(17)));
        speedGroup.setOnClickListener(v->speedMenu());speedGroup.setContentDescription("Скорость");
        LinearLayout.LayoutParams speedLp=new LinearLayout.LayoutParams(dp(44),dp(44));speedLp.leftMargin=dp(5);
        top.addView(speedGroup,speedLp);
        FrameLayout timerGroup=new FrameLayout(this);timerGroup.setBackground(bg(neutralColor(),15));
        ImageView timerIcon=new ImageView(this);timerIcon.setImageResource(R.drawable.ic_sleep_timer);
        timerIcon.setColorFilter(TEXT);timerGroup.addView(timerIcon);
        timerValue=label("",11);timerValue.setGravity(Gravity.CENTER);timerValue.setSingleLine(true);timerValue.setVisibility(View.GONE);
        timerGroup.addView(timerValue,new FrameLayout.LayoutParams(-1,dp(17),Gravity.BOTTOM));
        SleepTimerBadge.layout(timerGroup,timerIcon,timerValue,false,23);
        timerGroup.setOnClickListener(v->sleepMenu());timerGroup.setContentDescription("Таймер сна");
        timerAction=timerGroup;
        LinearLayout.LayoutParams timerLp=new LinearLayout.LayoutParams(dp(44),dp(44));timerLp.leftMargin=dp(5);
        top.addView(timerGroup,timerLp);
        LinearLayout titleRow=new LinearLayout(this);titleRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tl=new LinearLayout.LayoutParams(-1,-2);tl.topMargin=dp(10);root.addView(titleRow,tl);
        title=label(selected!=null?selected.name:initial!=null?initial.getTitle():"Аудиокнига",21);title.setGravity(Gravity.CENTER);title.setTypeface(android.graphics.Typeface.SERIF,1);
        title.setLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);title.setOnClickListener(v->selectBook());
        titleRow.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        titleRow.addView(topAction(R.drawable.ic_edit_name,"Переименовать аудиокнигу",v->renameAudioBook()),new LinearLayout.LayoutParams(dp(43),dp(43)));
        info=label("",14);info.setGravity(Gravity.CENTER);info.setVisibility(View.GONE);root.addView(info);
        // Fixed-size text viewport: switching utterances cannot remeasure/shift cover,
        // progress, buttons or any other audiobook frames.
        spokenText=label("",14);
        spokenText.setGravity(Gravity.TOP | Gravity.START);
        spokenText.setPadding(dp(10),dp(7),dp(10),dp(7));
        spokenText.setTextIsSelectable(false);
        ttsTextFrame=new ScrollView(this);
        ttsTextFrame.setFillViewport(true);
        ttsTextFrame.setBackground(bg(neutralColor(),13));
        ttsTextFrame.addView(spokenText,new ScrollView.LayoutParams(-1,-2));
        root.addView(ttsTextFrame,new LinearLayout.LayoutParams(-1,dp(84)));
        shownTtsPosition=-1;shownTtsMode=false;ttsTextFrame.setVisibility(View.GONE);
        overallLabel=label("",14);overallLabel.setVisibility(View.GONE);
        LinearLayout.LayoutParams overallLabelLp=new LinearLayout.LayoutParams(-1,-2);
        overallLabelLp.topMargin=dp(13);root.addView(overallLabel,overallLabelLp);
        totalProgress=new SeekBar(this);totalProgress.setMax(10000);root.addView(totalProgress);
        totalProgress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int value,boolean from){}
            public void onStartTrackingTouch(SeekBar bar){draggingTotal=true;}
            public void onStopTrackingTouch(SeekBar bar){
                AudioPlaybackService service=AudioPlaybackService.instance;
                if(service!=null && service.getTotalDuration()>0)service.seekTotal(service.getTotalDuration()*bar.getProgress()/10000L);
                draggingTotal=false;refresh();
            }
        });
        overallTimes=new LinearLayout(this);
        overallTimes.setGravity(Gravity.CENTER_VERTICAL);root.addView(overallTimes,new LinearLayout.LayoutParams(-1,-2));
        overallTime=label("— / —",12);overallTime.setLines(2);overallTime.setEllipsize(android.text.TextUtils.TruncateAt.END);overallTimes.addView(overallTime,new LinearLayout.LayoutParams(0,-2,1));
        overallPercent=label("—",12);overallPercent.setLines(2);overallPercent.setGravity(Gravity.CENTER);
        overallTimes.addView(overallPercent,new LinearLayout.LayoutParams(dp(55),-2));
        overallRemaining=label("—",12);overallRemaining.setLines(2);overallRemaining.setEllipsize(android.text.TextUtils.TruncateAt.END);overallRemaining.setGravity(Gravity.RIGHT);
        overallTimes.addView(overallRemaining,new LinearLayout.LayoutParams(0,-2,1));
        coverArea=new android.widget.FrameLayout(this);
        coverArea.setBackground(bg(neutralColor(),26));
        LinearLayout.LayoutParams cap=new LinearLayout.LayoutParams(-1,0,1);
        cap.topMargin=dp(12);cap.bottomMargin=dp(12);root.addView(coverArea,cap);
        coverArea.setOnLongClickListener(v->{if(!showingTtsCover)chooseCover();return true;});
        coverArea.setOnClickListener(v->{if(!showingTtsCover)chooseCover();});
        LinearLayout coverPlaceholder=new LinearLayout(this);coverPlaceholder.setOrientation(LinearLayout.VERTICAL);coverPlaceholder.setGravity(Gravity.CENTER);
        coverPlaceholderIcon=new ImageView(this);coverPlaceholderIcon.setImageResource(R.drawable.ic_plus);coverPlaceholderIcon.setColorFilter(primaryColor());
        coverPlaceholder.addView(coverPlaceholderIcon,new LinearLayout.LayoutParams(dp(34),dp(34)));
        coverPlaceholderText=label("Выбрать обложку",14);coverPlaceholderText.setTextColor(0xff6d635a);coverPlaceholderText.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams placeholderTextLp=new LinearLayout.LayoutParams(-2,-2);placeholderTextLp.topMargin=dp(10);coverPlaceholder.addView(coverPlaceholderText,placeholderTextLp);
        coverArea.addView(coverPlaceholder,new android.widget.FrameLayout.LayoutParams(-1,-1));
        coverImage=new ImageView(this);coverImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        coverArea.addView(coverImage,new android.widget.FrameLayout.LayoutParams(-1,-1));
        showingTtsCover=false;displayedTtsCoverUri="";ttsCoverRequest++;cancelAudioCover();audioCoverRequest++;pendingAudioCoverUri="";displayedAudioCoverKey="";
        if(!initialTts)updateCover();
        wholeProgress=label("Текущая глава · 0%",15);wholeProgress.setGravity(Gravity.CENTER);
        wholeProgress.setSingleLine(true);
        wholeProgress.setEllipsize(android.text.TextUtils.TruncateAt.END);
        root.addView(wholeProgress);
        progress=new SeekBar(this);progress.setMax(10000);root.addView(progress);
        progress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int value,boolean from){}
            public void onStartTrackingTouch(SeekBar b){dragging=true;}
            public void onStopTrackingTouch(SeekBar b){AudioPlaybackService service=AudioPlaybackService.instance;
                if(service!=null && service.getDuration()>0)
                    seekPosition((int)((long)b.getProgress()*service.getDuration()/10000));
                dragging=false;refresh();}
        });
        LinearLayout times=new LinearLayout(this);times.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams timesLp=new LinearLayout.LayoutParams(-1,-2);timesLp.topMargin=dp(4);root.addView(times,timesLp);
        chapterElapsed=label("00:00:00",13);chapterElapsed.setSingleLine(true);times.addView(chapterElapsed,new LinearLayout.LayoutParams(0,-2,1));
        chapterDuration=label("-0:00:00",13);chapterDuration.setSingleLine(true);chapterDuration.setGravity(Gravity.RIGHT);times.addView(chapterDuration,new LinearLayout.LayoutParams(0,-2,1));
        elapsed=chapterElapsed;duration=chapterDuration;
        playRow=new LinearLayout(this);playRow.setGravity(Gravity.CENTER);
        playRow.setClipChildren(false);playRow.setClipToPadding(false);
        LinearLayout.LayoutParams pl=new LinearLayout.LayoutParams(-1,dp(90));pl.topMargin=dp(10);root.addView(playRow,pl);
        if(initialTts){shownTtsMode=true;updateTtsLayout(true);}else buildPlaybackButtons(false);
        refresh();
        if(ReaderDiagnosticLog.enabled()){
            coverLayoutChanges=0;
            coverArea.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
                if(ReaderDiagnosticLog.enabled()&&(or-ol>0||ob-ot>0)&&(r-l!=or-ol||b-t!=ob-ot)){
                    coverLayoutChanges++;{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("AUDIO_UI","COVER_RESIZE count="+coverLayoutChanges+" w="+(r-l)+" h="+(b-t));}
                }
            });
            final View renderedRoot=root;
            renderedRoot.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
                public boolean onPreDraw(){if(renderedRoot.getViewTreeObserver().isAlive())renderedRoot.getViewTreeObserver().removeOnPreDrawListener(this);
                    if(ReaderDiagnosticLog.enabled()){if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("AUDIO_UI","FIRST_PREDRAW ms="+(android.os.SystemClock.elapsedRealtime()-renderStart));}return true;}
            });
        }
        setContentView(root);SafeSystemBars.matchBackground(this,BACKGROUND);
        {if(ReaderDiagnosticLog.enabled()) android.util.Log.d("AudioPlayerTiming","draw ms="+(android.os.SystemClock.elapsedRealtime()-renderStart));}
    }
    void buildPlaybackButtons(boolean isTts){
        playRow.removeAllViews();
        // TTS positions are text fragments, not seconds. MP3 audiobook keeps its own seek buttons.
        final int seconds=AudioPlaybackPrefs.seekSeconds(this), minutes=AudioPlaybackPrefs.seekMinutes(this);
        shownSeekSeconds=seconds;shownSeekMinutes=minutes;
        String[] hints=isTts?new String[]{"Фрагмент","","Фрагмент"}:
                new String[]{"Глава",minutes+" мин",seconds+" сек","",seconds+" сек",minutes+" мин","Глава"};
        int[] icons=isTts?new int[]{R.drawable.ic_prev_chapter,R.drawable.ic_play,R.drawable.ic_next_chapter}:
                new int[]{R.drawable.ic_prev_chapter,R.drawable.ic_rewind,R.drawable.ic_rewind,R.drawable.ic_play,R.drawable.ic_forward,R.drawable.ic_forward,R.drawable.ic_next_chapter};
        final int[] offsets={0,-minutes*60000,-seconds*1000,0,seconds*1000,minutes*60000,0};
        for(int n=0;n<icons.length;n++){
            final int k=n,center=isTts?1:3;
            LinearLayout cell=bottomIconControl(icons[n],hints[n],n==center,n==center?26:22,v->{
                if(isTts){
                    if(k==0)command(AudioPlaybackService.PREV);
                    else if(k==2)command(AudioPlaybackService.NEXT);
                    else {AudioPlaybackService service=AudioPlaybackService.instance;
                        command(service!=null&&!service.isPaused()&&selected!=null&&
                            !service.isTtsMode()&&selected.id.equals(service.getBookId())?
                            AudioPlaybackService.PAUSE:AudioPlaybackService.PLAY);}
                }else{
                    if(k==0)changeChapter(-1);
                    else if(k==6)changeChapter(1);
                    else if(k==3){AudioPlaybackService service=AudioPlaybackService.instance;
                        command(service!=null&&!service.isPaused()&&selected!=null&&
                            !service.isTtsMode()&&selected.id.equals(service.getBookId())?
                            AudioPlaybackService.PAUSE:AudioPlaybackService.PLAY);}
                    else jump(offsets[k]);
                }
            });
            if(!isTts && n==center){
                android.view.ViewGroup slot=(android.view.ViewGroup)cell.getChildAt(0);
                if(slot.getChildCount()>0)slot.getChildAt(0).setOnLongClickListener(v->{
                    android.widget.Switch toggle=new android.widget.Switch(this);
                    toggle.setText("Повтор всей аудиокниги");
                    toggle.setPadding(dp(18),dp(16),dp(18),dp(16));
                    toggle.setChecked(getSharedPreferences("reader",0).getBoolean("audio_repeat_all",false));
                    UiNavigationSheet.showBottomForm(this,"Повтор воспроизведения",toggle,()->
                        getSharedPreferences("reader",0).edit().putBoolean("audio_repeat_all",toggle.isChecked()).apply());
                    return true;
                });
            }
            playRow.addView(cell,new LinearLayout.LayoutParams(0,-1,1f));
        }
    }
    void updateTtsLayout(boolean inTts){
        // Reposition only on a mode switch: ordinary audiobooks keep their original layout.
        if(ttsTextFrame.getParent()!=null)root.removeView(ttsTextFrame);
        if(coverArea.getParent()!=null)root.removeView(coverArea);
        if(inTts){
            int insert=root.indexOfChild(info)+1;
            LinearLayout.LayoutParams coverLp=new LinearLayout.LayoutParams(-1,dp(170));
            coverLp.topMargin=dp(10);coverLp.bottomMargin=dp(7);
            root.addView(coverArea,insert,coverLp);
            LinearLayout.LayoutParams textLp=new LinearLayout.LayoutParams(-1,0,1);
            textLp.topMargin=dp(9);root.addView(ttsTextFrame,textLp);
        }else{
            root.addView(ttsTextFrame,root.indexOfChild(info)+1,new LinearLayout.LayoutParams(-1,dp(84)));
            LinearLayout.LayoutParams coverLp=new LinearLayout.LayoutParams(-1,0,1);
            coverLp.topMargin=dp(12);coverLp.bottomMargin=dp(12);
            root.addView(coverArea,root.indexOfChild(overallTimes)+1,coverLp);
        }
        overallLabel.setVisibility(View.GONE);
        totalProgress.setVisibility(inTts?View.GONE:View.VISIBLE);
        overallTimes.setVisibility(inTts?View.GONE:View.VISIBLE);
        ttsTextFrame.setVisibility(inTts?View.VISIBLE:View.GONE);
        buildPlaybackButtons(inTts);
        chapterPicker.setContentDescription(inTts?"Выбрать фрагмент":"Выбрать главу");
    }
    void chooseCover(){
        if(selected==null){Toast.makeText(this,"Выберите аудиокнигу в библиотеке",Toast.LENGTH_LONG).show();return;}
        final java.util.ArrayList<String> choices=AudiobookCoverChoices.options(this,selected.id);
        LinearLayout holder=new LinearLayout(this);holder.setOrientation(1);holder.setPadding(dp(12),dp(5),dp(12),dp(8));
        ScrollView scroll=new ScrollView(this);scroll.addView(holder);
        AlertDialog dialog=new SwipeDialogs.Builder(this).setTitle("Выбор обложки")
            .setView(scroll).setNegativeButton("Закрыть",null).create();
        if(choices.isEmpty()){TextView empty=label("Сохранённых обложек пока нет",14);empty.setPadding(dp(12),dp(17),dp(12),dp(17));holder.addView(empty);}
        for(int start=0;start<choices.size();start+=3){
            LinearLayout row=new LinearLayout(this);holder.addView(row);
            for(int j=start;j<Math.min(choices.size(),start+3);j++){
                final String uri=choices.get(j);ImageView image=new ImageView(this);image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                try{image.setImageURI(Uri.parse(uri));}catch(Exception ignored){}
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(110),1);lp.setMargins(dp(3),dp(3),dp(3),dp(3));row.addView(image,lp);
                image.setOnClickListener(v->{getSharedPreferences("reader",0).edit().putString("audio_cover:"+selected.id,uri).apply();AudioArtworkCache.invalidate(uri);refreshAudioCover();dialog.dismiss();});
            }
        }
        TextView add=control("＋  Добавить из файла",v->{dialog.dismiss();Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(i,COVER_PICK);});
        holder.addView(add);dialog.show();
    }
    void updateCover(){
        if(coverImage==null||showingTtsCover||isFinishing()||isDestroyed())return;
        final String id=selected==null?"":selected.id;
        final String override=getSharedPreferences("reader",0).getString("audio_cover:"+id,"");
        final String fallback=selected==null?"":selected.coverUri;
        final String key=id+"|"+override+"|"+fallback;
        if(key.equals(pendingAudioCoverUri)||key.equals(displayedAudioCoverKey))return;
        cancelAudioCover();final int request=++audioCoverRequest;
        pendingAudioCoverUri=key;
        if(coverPlaceholderText!=null&&coverImage.getDrawable()==null){coverPlaceholderText.setText("Загрузка обложки…");coverPlaceholderText.setVisibility(View.VISIBLE);}
        final long started=ReaderDiagnosticLog.diagnosticTime();
        audioCoverTask=AudioArtworkCache.request(this,id,fallback,result->{
            if(request!=audioCoverRequest||isFinishing()||isDestroyed()||showingTtsCover)return;
            pendingAudioCoverUri="";displayedAudioCoverKey=key;applyAudioCover(result);
            if(ReaderDiagnosticLog.enabled()){if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("AUDIO_UI","COVER_READY ms="+(android.os.SystemClock.elapsedRealtime()-started)+" present="+(result!=null));}
        });
    }
    private void refreshAudioCover(){displayedAudioCoverKey="";pendingAudioCoverUri="";audioCoverRequest++;updateCover();}
    private void applyAudioCover(android.graphics.Bitmap bitmap){
        if(coverImage==null)return;
        coverImage.setImageBitmap(bitmap);coverImage.setVisibility(bitmap==null?View.INVISIBLE:View.VISIBLE);
        if(coverPlaceholderIcon!=null)coverPlaceholderIcon.setVisibility(bitmap==null?View.VISIBLE:View.GONE);
        if(coverPlaceholderText!=null){coverPlaceholderText.setText("Выбрать обложку");coverPlaceholderText.setVisibility(bitmap==null?View.VISIBLE:View.GONE);}
    }
    /** Display the embedded EPUB/FB2 cover for system TTS, not the last audio library cover. */
    void showTtsCover(String uri){
        if(uri==null||uri.isEmpty()||coverImage==null)return;
        if(showingTtsCover&&uri.equals(displayedTtsCoverUri))return;
        showingTtsCover=true;displayedTtsCoverUri=uri;cancelAudioCover();audioCoverRequest++;pendingAudioCoverUri="";displayedAudioCoverKey="";
        final int request=++ttsCoverRequest;
        // Never blank a valid cover during an asynchronous TTS-cover request.
        if(coverImage.getDrawable()==null){coverImage.setVisibility(View.INVISIBLE);
            if(coverPlaceholderIcon!=null){coverPlaceholderIcon.setImageResource(R.drawable.ic_book);coverPlaceholderIcon.setVisibility(View.VISIBLE);}}
        if(coverPlaceholderText!=null){coverPlaceholderText.setText("Загрузка обложки…");coverPlaceholderText.setVisibility(View.VISIBLE);}
        coverExecutor.execute(()->{
            android.graphics.Bitmap bitmap=null;
            try{
                byte[] bytes=CoverLoader.get(getApplicationContext(),uri);
                if(bytes!=null){
                    android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();
                    options.inJustDecodeBounds=true;
                    android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
                    options.inSampleSize=Math.max(1,Math.max(options.outWidth/720,options.outHeight/1100));
                    options.inJustDecodeBounds=false;
                    bitmap=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
                }
            }catch(Exception ignored){}
            final android.graphics.Bitmap resolved=bitmap;
            handler.post(()->{
                if(isFinishing()||isDestroyed()||request!=ttsCoverRequest||!showingTtsCover||!uri.equals(displayedTtsCoverUri))return;
                if(resolved!=null){
                    coverImage.setImageBitmap(resolved);coverImage.setVisibility(View.VISIBLE);
                    if(coverPlaceholderIcon!=null)coverPlaceholderIcon.setVisibility(View.GONE);
                    if(coverPlaceholderText!=null)coverPlaceholderText.setVisibility(View.GONE);
                }else{
                    coverImage.setVisibility(View.INVISIBLE);
                    if(coverPlaceholderText!=null)coverPlaceholderText.setText("Обложка отсутствует");
                }
            });
        });
    }
    void returnToAudioCover(){
        if(!showingTtsCover)return;
        showingTtsCover=false;displayedTtsCoverUri="";ttsCoverRequest++;
        if(coverPlaceholderIcon!=null)coverPlaceholderIcon.setImageResource(R.drawable.ic_plus);
        updateCover();
    }
    void renameAudioBook(){
        AudioPlaybackService service=AudioPlaybackService.instance;
        if(service!=null&&service.isTtsMode()){
            Toast.makeText(this,"Переименование текстовой книги доступно в библиотеке",Toast.LENGTH_LONG).show();return;
        }
        String id=selected!=null?selected.id:service!=null?service.getBookId():"";
        AudioLibrary.Book book=null;
        ArrayList<AudioLibrary.Book> all=AudioLibrary.load(this);
        for(AudioLibrary.Book item:all)if(item.id.equals(id)){book=item;break;}
        if(book==null){Toast.makeText(this,"Сначала выберите аудиокнигу из библиотеки",Toast.LENGTH_SHORT).show();return;}
        final AudioLibrary.Book editing=book;
        EditText nameField=new EditText(this);nameField.setSingleLine(true);nameField.setText(book.name);nameField.selectAll();
        LinearLayout editor=new LinearLayout(this);editor.setPadding(dp(20),dp(4),dp(20),0);editor.addView(nameField);
        new SwipeDialogs.Builder(this).setTitle("Изменить название аудиокниги").setView(editor)
            .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,n)->{
                String next=nameField.getText().toString().trim();
                if(next.isEmpty()){Toast.makeText(this,"Название не может быть пустым",Toast.LENGTH_SHORT).show();return;}
                if(next.length()>180)next=next.substring(0,180);
                editing.name=next;editing.customName=true;editing.updated=System.currentTimeMillis();AudioLibrary.save(this,all);
                if(selected!=null&&selected.id.equals(editing.id))selected.name=next;
                title.setText(next);
                Intent change=new Intent(this,AudioPlaybackService.class).setAction(AudioPlaybackService.RENAME);
                change.putExtra("bookId",editing.id);change.putExtra("title",next);startService(change);
            }).show();
    }
    void selectBook(){ArrayList<AudioLibrary.Book> all=sortedBooks(AudioLibrary.load(this));if(all.isEmpty()){Toast.makeText(this,"Добавьте аудиокнигу через + на главном экране",Toast.LENGTH_LONG).show();return;}String[] names=new String[all.size()];for(int k=0;k<all.size();k++)names[k]=all.get(k).name+" · "+audioProgress(all.get(k))+"%";new SwipeDialogs.Builder(this).setTitle("Выбрать аудиокнигу (удерживайте обложку для изменения)").setItems(names,(d,n)->{bumpAudioUsage(all.get(n).id);openSelected(all.get(n));draw();}).setNeutralButton("Обложка выбранной книги",(d,w)->chooseCover()).setNegativeButton("Отмена",null).show();}
    void seekPosition(int pos){startService(new Intent(this,AudioPlaybackService.class).setAction(AudioPlaybackService.SEEK).putExtra("position",pos));}
    void changeChapter(int delta){AudioPlaybackService s=AudioPlaybackService.instance;if(s==null||s.isTtsMode())return;goChapter(Math.max(0,Math.min(s.getChapterCount()-1,s.getSegment()+delta)));}
    void goChapter(int n){startService(new Intent(this,AudioPlaybackService.class).setAction(AudioPlaybackService.CHAPTER).putExtra("chapter",n));}
    void importFolder(){new SwipeDialogs.Builder(this).setTitle("Добавление аудиокниг").setItems(new String[]{"Выбранная папка — одна книга","Сканировать вложенные папки как отдельные книги"},(d,n)->{getSharedPreferences("reader",0).edit().putBoolean("audio_recursive",n==1).apply();Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(i,FOLDER_PICK);}).show();}
    void openAudioSettings(){startActivity(new Intent(this,SettingsActivity.class).putExtra("audio_tab",true).putExtra("audio_book_id",selected==null?"":selected.id));}
    void openSelected(AudioLibrary.Book b){openSelected(b,false);}
    void openSelected(AudioLibrary.Book b,boolean autoPlay){selected=b;AudioArtworkCache.backfill(this,b.id,()->{if(!isFinishing()&&!isDestroyed()&&selected!=null&&selected.id.equals(b.id))refreshAudioCover();});Intent i=new Intent(this,AudioPlaybackService.class).setAction(AudioPlaybackService.LOAD);i.putExtra("title",b.name);i.putExtra("bookId",b.id);i.putExtra("uris",b.uris.toArray(new String[0]));i.putExtra("chapters",b.chapters.toArray(new String[0]));i.putExtra("autoplay",autoPlay);startService(i);updateCover();}
    void jump(int by){AudioPlaybackService s=AudioPlaybackService.instance;if(s==null)return;
        Intent i=new Intent(this,AudioPlaybackService.class).setAction(AudioPlaybackService.SEEK_RELATIVE);
        i.putExtra("delta_ms",by);startService(i);
    }
    void importFiles(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("audio/*");i.addCategory(Intent.CATEGORY_OPENABLE);i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(i,FILE_PICK);}
    @Override protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(res!=RESULT_OK||data==null)return;
        if(req==COVER_PICK&&data.getData()!=null){
            if(selected!=null){try{
                String stored=AudiobookCoverChoices.importImage(this,selected.id,data.getData());
                getSharedPreferences("reader",0).edit().putString("audio_cover:"+selected.id,stored).apply();AudioArtworkCache.invalidate(stored);
            }catch(Exception e){Toast.makeText(this,"Не удалось сохранить обложку: "+e.getMessage(),Toast.LENGTH_LONG).show();}}
            refreshAudioCover();return;}
        if(req==FOLDER_PICK&&data.getData()!=null){Uri tree=data.getData();try{getContentResolver().takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}final boolean recursive=getSharedPreferences("reader",0).getBoolean("audio_recursive",true);new Thread(()->{try{ArrayList<AudioLibrary.Book> books=AudioLibrary.importTree(this,tree,recursive);AudioLibrary.merge(this,books);runOnUiThread(()->{if(books.isEmpty())Toast.makeText(this,"Аудиофайлы не найдены",Toast.LENGTH_LONG).show();else{bumpAudioUsage(books.get(0).id);openSelected(books.get(0));draw();Toast.makeText(this,"Добавлено книг: "+books.size(),Toast.LENGTH_LONG).show();}});}catch(Exception e){runOnUiThread(()->Toast.makeText(this,"Ошибка папки: "+e.getMessage(),Toast.LENGTH_LONG).show());}}).start();return;}
        if(req!=FILE_PICK)return;ArrayList<String> uris=new ArrayList<>();if(data.getClipData()!=null){for(int j=0;j<data.getClipData().getItemCount();j++)uris.add(data.getClipData().getItemAt(j).getUri().toString());}else if(data.getData()!=null)uris.add(data.getData().toString());for(String u:uris){try{getContentResolver().takePersistableUriPermission(Uri.parse(u),Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}}Collections.sort(uris);JSONArray arr=new JSONArray();for(String u:uris)arr.put(u);getSharedPreferences("reader",0).edit().putString("audio_playlist",arr.toString()).apply();if(!uris.isEmpty()){Intent i=new Intent(this,AudioPlaybackService.class).setAction(AudioPlaybackService.LOAD);i.putExtra("uris",uris.toArray(new String[0]));i.putExtra("title","Аудиокнига");startService(i);}}
    void loadTts(String u,int index){
        if(u==null||u.isEmpty()){Toast.makeText(this,"Сначала откройте EPUB или FB2",Toast.LENGTH_SHORT).show();return;}
        bookUri=u;
        startActivity(new Intent(this,ReaderActivity.class).putExtra("reading_mode_override",3)
            .putExtra("book_uri",u).putExtra("tts_mode_local",getSharedPreferences("reader",0).getBoolean("tts_last_local",true))
            .putExtra("word_index",Math.max(0,index)));
        finish();
    }
    void speedMenu(){
        AudioPlaybackService service=AudioPlaybackService.instance;
        if((service!=null&&service.isTtsMode())|| (selected==null&&!bookUri.isEmpty())){
            TtsWpm.dialog(this,()->{startService(new Intent(this,AudioPlaybackService.class).setAction("tts_wpm"));refresh();});return;
        }
        final String[] labels={"0.5×","0.75×","1×","1.1×","1.25×","1.5×","1.75×","2×","2.5×","3×"};
        final float[] rates={.5f,.75f,1f,1.1f,1.25f,1.5f,1.75f,2f,2.5f,3f};
        UiNavigationSheet.showTopChoices(this,"Скорость аудиокниги",labels,-1,n->{
            Intent i=new Intent(this,AudioPlaybackService.class).setAction(AudioPlaybackService.SPEED);
            i.putExtra("speed",rates[n]);startService(i);
        });
    }
    void sleepMenu(){
        SleepTimerSheet.open(this,new SleepTimerSheet.Listener(){
            @Override public void minutes(int minutes){
                startService(new Intent(AudioPlayerActivity.this,AudioPlaybackService.class)
                    .setAction(AudioPlaybackService.SLEEP).putExtra("minutes",minutes));
            }
            @Override public void chapters(int count){
                startService(new Intent(AudioPlayerActivity.this,AudioPlaybackService.class)
                    .setAction(AudioPlaybackService.SLEEP).putExtra("minutes",-count));
            }
            @Override public long remainingMillis(int chapters){
                AudioPlaybackService service=AudioPlaybackService.instance;
                return service==null?-1:service.getChapterSleepRemainingMillis(chapters);
            }
        });
    }
    void voiceMenu(){startActivity(new Intent(this,TtsVoiceActivity.class));}
    void methodMenu(){
        if(bookUri==null||bookUri.isEmpty()){
            Toast.makeText(this,"Сначала откройте текстовую книгу",Toast.LENGTH_SHORT).show();return;
        }
        boolean lastLocal=getSharedPreferences("reader",0).getBoolean("tts_last_local",true);
        startActivity(new Intent(this,ReaderActivity.class).putExtra("reading_mode_override",3)
            .putExtra("book_uri",bookUri).putExtra("tts_mode_local",lastLocal));
    }
    void chapters(){AudioPlaybackService s=AudioPlaybackService.instance;if(s==null){Toast.makeText(this,"Сначала выберите книгу",Toast.LENGTH_SHORT).show();return;}if(s.isTtsMode()){chooseTtsFragment(s);return;}int count=s.getChapterCount();if(count<1)return;String[] labels=new String[count];for(int j=0;j<count;j++)labels[j]=s.getChapterName(j);UiNavigationSheet.showAudiobookChapters(this,labels,s.getSegment(),n->{Intent i=new Intent(this,AudioPlaybackService.class).setAction(AudioPlaybackService.CHAPTER);i.putExtra("chapter",n);startService(i);});}
    void chooseTtsFragment(AudioPlaybackService s){
        int count=s.getDuration(),current=s.getPosition();
        if(count<=0)return;
        int start=Math.max(0,current-12),end=Math.min(count,start+25);
        String[] labels=new String[end-start];
        for(int i=start;i<end;i++)labels[i-start]="Фрагмент "+(i+1)+" из "+count;
        UiNavigationSheet.showTopChoices(this,"Выбор фрагмента",labels,current-start,
            index->seekPosition(start+index));
    }
    void bookmark(){AudioPlaybackService s=AudioPlaybackService.instance;if(s==null)return;String key="audio_marks:"+s.getTitle();Set<String> marks=new HashSet<>(getSharedPreferences("reader",0).getStringSet(key,new HashSet<>()));marks.add(String.valueOf(s.getPosition()));getSharedPreferences("reader",0).edit().putStringSet(key,marks).apply();Toast.makeText(this,"Аудиозакладка сохранена",Toast.LENGTH_SHORT).show();}
    void options(){
        String[] choices={"Аудиозакладки","Скорость","Таймер сна","Остановить звук"};
        UiNavigationSheet.showTopChoices(this,"Дополнительно",choices,-1,n->{
            if(n==0)showMarks();if(n==1)speedMenu();if(n==2)sleepMenu();if(n==3)command(AudioPlaybackService.STOP);
        });
    }
    void showMarks(){AudioPlaybackService s=AudioPlaybackService.instance;if(s==null)return;Set<String> ms=getSharedPreferences("reader",0).getStringSet("audio_marks:"+s.getTitle(),new HashSet<>());ArrayList<Integer> vals=new ArrayList<>();for(String v:ms)try{vals.add(Integer.parseInt(v));}catch(Exception ignored){}Collections.sort(vals);String[] names=new String[vals.size()];for(int j=0;j<vals.size();j++)names[j]=s.isTtsMode()?"Фрагмент "+vals.get(j):format(vals.get(j));UiNavigationSheet.showTopChoices(this,"Аудиозакладки",names,-1,n->{Intent i=new Intent(this,AudioPlaybackService.class).setAction(AudioPlaybackService.SEEK);i.putExtra("position",vals.get(n));startService(i);});}
    String formatLong(long ms){long sec=Math.max(0,ms)/1000;return String.format(Locale.ROOT,"%d:%02d:%02d",sec/3600,(sec/60)%60,sec%60);}
    String format(int ms){long sec=ms/1000;return String.format(Locale.ROOT,"%02d:%02d:%02d",sec/3600,(sec/60)%60,sec%60);}
    private static void setTextIfDifferent(TextView view, String value) {
        if (view != null && !value.contentEquals(view.getText())) view.setText(value);
    }
    private void refreshNextAudio(AudioPlaybackService service){
        if(coverArea==null)return;String id=selected==null?"":selected.id;
        boolean same=selected!=null&&service!=null&&!service.isTtsMode()&&id.equals(service.getBookId());
        boolean playing=same&&!service.isPaused();
        if(playing){android.content.SharedPreferences p=getSharedPreferences("reader",0);if(p.contains("audio_finished_v230:"+id))p.edit().remove("audio_finished_v230:"+id).apply();nextAudioDismissed="";}
        boolean finished=selected!=null&&!playing&&(getSharedPreferences("reader",0).getBoolean("audio_finished_v230:"+id,false)||audioProgress(selected)>=100);
        if(!finished||id.equals(nextAudioDismissed)){if(nextAudioOverlay!=null){coverArea.removeView(nextAudioOverlay);nextAudioOverlay=null;}nextAudioResolved="";nextAudioRequest++;return;}
        if(id.equals(nextAudioResolved))return;if(nextAudioOverlay!=null){coverArea.removeView(nextAudioOverlay);nextAudioOverlay=null;}nextAudioResolved=id;final long ticket=++nextAudioRequest;
        new Thread(()->{TaggedWork w=NextWorkResolver.next(getApplicationContext(),"audio",id);runOnUiThread(()->{
            if(ticket!=nextAudioRequest||isFinishing()||isDestroyed()||selected==null||!id.equals(selected.id)||w==null)return;
            FrameLayout overlay=new FrameLayout(this);overlay.setBackgroundColor(0x99000000);overlay.setClickable(true);
            NextWorkCard card=new NextWorkCard(this,w,()->{nextAudioDismissed=id;coverArea.removeView(overlay);nextAudioOverlay=null;});
            FrameLayout.LayoutParams cp=new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER);cp.setMargins(dp(10),0,dp(10),0);overlay.addView(card,cp);
            if(nextAudioOverlay!=null)coverArea.removeView(nextAudioOverlay);nextAudioOverlay=overlay;coverArea.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
        });},"next-audio-work").start();
    }
    void refresh(){
        AudioPlaybackService service=AudioPlaybackService.instance;refreshNextAudio(service);
        if(title==null||playIcon==null)return;
        if(service==null){LoadingPlayIcon.show(playIcon,false,R.drawable.ic_play);
            playIcon.setColorFilter(Color.WHITE);lastPlayImage=R.drawable.ic_play;return;}
        boolean selectedPlaying=selected!=null&&!service.isTtsMode()&&selected.id.equals(service.getBookId());
        int desiredPlayIcon=!selectedPlaying||service.isPaused()?R.drawable.ic_play:R.drawable.ic_pause;
        boolean waiting=selectedPlaying&&service.isWaitingForAudio();
        LoadingPlayIcon.show(playIcon,waiting,desiredPlayIcon);
        if(lastPlayImage!=desiredPlayIcon){
            playIcon.setColorFilter(Color.WHITE);lastPlayImage=desiredPlayIcon;}
        if(selected!=null&&!selectedPlaying){
            // A different audible source keeps its own timeline; this screen shows
            // the selected book, which remains silent until its Play is pressed.
            setTextIfDifferent(title,selected.name);
            if(overallTime!=null)setTextIfDifferent(overallTime,"Нажмите Play для продолжения");
            if(overallRemaining!=null)setTextIfDifferent(overallRemaining,"");
            if(overallPercent!=null)setTextIfDifferent(overallPercent,"");
            if(totalProgress!=null){totalProgress.setEnabled(false);totalProgress.setProgress(0);}
            return;
        }
        if(speedValue!=null){if(service.isTtsMode())setTextIfDifferent(speedValue,String.valueOf(TtsWpm.get(this)));
            else {float rate=service.getSpeed();setTextIfDifferent(speedValue,(rate==(int)rate?Integer.toString((int)rate):Float.toString(rate))+"×");}}
        if(timerAction!=null){
            long remaining=service.getSleepRemainingMillis();
            boolean chapterMode=remaining<=0&&service.sleepAtChapterEnd();
            if(chapterMode)remaining=service.isTtsMode()?
                Math.max(0,getSharedPreferences("reader",0).getInt("reader_tts_sleep_end",-1)-service.getTtsAnchorWord())*60000L/
                    Math.max(1,TtsWpm.get(this)):
                service.getChapterSleepRemainingMillis(service.sleepChaptersRemaining());
            // Track duration is in source milliseconds, convert to wall time at selected playback speed.
            if(chapterMode&&remaining>=0&&!service.isTtsMode())remaining=(long)(remaining/Math.max(.1f,service.getSpeed()));
            timerAction.setAlpha((remaining>0||chapterMode)?1f:.70f);
            if(timerValue!=null){
                String counter=remaining>0?((remaining+59999L)/60000L)+"м":chapterMode?"Гл":"";
                setTextIfDifferent(timerValue,counter);
                if(timerAction instanceof FrameLayout){
                    FrameLayout badge=(FrameLayout)timerAction;
                    for(int i=0;i<badge.getChildCount();i++)if(badge.getChildAt(i) instanceof ImageView){
                        SleepTimerBadge.layout(badge,(ImageView)badge.getChildAt(i),timerValue,!counter.isEmpty(),23);
                        break;
                    }
                }
                timerAction.setContentDescription(counter.isEmpty()?"Таймер сна выключен":
                    "Таймер сна: осталось "+counter+(chapterMode?" до конца главы":""));
            }
        }
        if(!service.isTtsMode() && (shownSeekSeconds!=AudioPlaybackPrefs.seekSeconds(this)
                ||shownSeekMinutes!=AudioPlaybackPrefs.seekMinutes(this)))buildPlaybackButtons(false);
        if(service.isTtsMode()){
            String source=service.getTtsBookUri();
            showTtsCover(source.isEmpty()?bookUri:source);
        }else{
            returnToAudioCover();
            if(selected==null && !service.getBookId().isEmpty()){selected=AudioLibrary.find(this,service.getBookId());if(selected!=null)updateCover();}
        }
        setTextIfDifferent(title,selected!=null&&!selectedPlaying?selected.name:service.getTitle());
        // Speed is displayed in the toolbar; no redundant book-type/speed subtitle.
        if(chapterPicker!=null)chapterPicker.setContentDescription(service.isTtsMode()?"Выбрать фрагмент":"Глава "+(service.getSegment()+1)+". Выбрать главу");
        int d=service.getDuration(), position=service.getPosition(), segments=Math.max(1,service.getChapterCount());
        long total=service.isTtsMode()?0:service.getTotalDuration();
        long totalPos=service.getTotalPosition();
        if(total>0){
            if(!draggingTotal)totalProgress.setProgress((int)(totalPos*10000/total));
            setTextIfDifferent(overallTime,formatLong(totalPos)+" / "+formatLong(total));
            setTextIfDifferent(overallPercent,(totalPos*100/total)+"%");
            setTextIfDifferent(overallRemaining,"−"+formatLong(Math.max(0,total-totalPos)));
            totalProgress.setEnabled(true);
        }else{
            if(!draggingTotal)totalProgress.setProgress(0);
            setTextIfDifferent(overallTime,"Подсчёт длительности…");
            setTextIfDifferent(overallPercent,"—");setTextIfDifferent(overallRemaining,"—");
            totalProgress.setEnabled(false);
        }

        int whole=d>0?(int)((long)position*100/d):0;
        if(!dragging)progress.setProgress(d>0?(int)((long)position*10000/d):0);
        setTextIfDifferent(wholeProgress,service.isTtsMode()?"Озвучивание текста · "+(service.getDuration()>0?(int)((long)position*100/service.getDuration()):0)+"%":"Глава "+(service.getSegment()+1)+" из "+segments+" · "+service.getChapterName(service.getSegment())+" · "+whole+"%");
        setTextIfDifferent(chapterElapsed,service.isTtsMode()?"Фрагмент "+(position+1):format(position)+"/"+format(d));
        setTextIfDifferent(chapterDuration,service.isTtsMode()?"Всего "+d:"-"+format(Math.max(0,d-position)));
        boolean inTts = service.isTtsMode();
        // Fixed height only while in TTS; MP3 audiobook screen keeps its original layout.
        if (inTts != shownTtsMode) {
            shownTtsMode = inTts;
            shownTtsPosition = -1;
            updateTtsLayout(inTts);
        }
        if(inTts){
            boolean changed=shownTtsPosition!=position;
            shownTtsPosition=position;
            String current=service.getCurrentText();
            int[] range=service.currentTtsWordRange();
            if(!current.equals(lastSpokenText)||range[0]!=lastSpokenFrom||range[1]!=lastSpokenTo){
                android.text.SpannableString display=new android.text.SpannableString(current);
                if(range[0]>=0 && range[1]>range[0] && range[1]<=current.length())
                    display.setSpan(new android.text.style.BackgroundColorSpan(0xffa9d5d0),range[0],range[1],android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                spokenText.setText(display);lastSpokenText=current;
                lastSpokenFrom=range[0];lastSpokenTo=range[1];
            }
            if(changed)ttsTextFrame.post(()->{if(ttsTextFrame!=null)ttsTextFrame.scrollTo(0,0);});
        }
    }
    @Override public void onBackPressed(){BackNavigation.back(this);}
}
