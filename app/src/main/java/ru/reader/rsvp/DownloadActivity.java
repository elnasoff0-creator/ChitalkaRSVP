package ru.reader.rsvp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Unified online-download dashboard. Neither downloader is owned/started by this screen. */
public final class DownloadActivity extends NavigationActivity {
    // The dashboard uses the same configurable palette as the rest of the app.
    private int BG,PANEL,INK,MUTED,ACCENT,GREEN,ERROR,paletteSignature;
    private void readPalette(){
        BG=UiColorScheme.background(this);PANEL=UiColorScheme.neutral(this);
        INK=UiColorScheme.foreground(this);MUTED=UiColorScheme.muted(this);
        ACCENT=UiColorScheme.accent(this);GREEN=UiColorScheme.success(this);
        ERROR=UiColorScheme.error(this);paletteSignature=UiColorScheme.paletteSignature(this);
    }
    private static final int TRANSFER_REQUEST=12521;
    private static final int BULK_TRANSFER_REQUEST=12559;
    private static final int EDGE_AUDIOBOOK_REQUEST=12522;
    private DownloadsRepository.Item pendingEdgeAudiobook;
    private DownloadsRepository.Item pendingTransfer;
    private String pendingTransferId="",pendingEdgeAudiobookId="";
    private static final String FILTER_KEY="downloads_filter_v2";
    private final Handler main=new Handler(Looper.getMainLooper());
    private boolean visible,bound,refreshInFlight;
    private final ExecutorService selectionCheck=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"DownloadSelectedVerify");t.setDaemon(true);return t;});
    private String revealedSwipeId="";
    private final ExecutorService scan=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"DownloadListDisk");t.setPriority(Thread.MIN_PRIORITY);return t;});
    private EdgeStreamingService edge;
    private TextView summary;
    private RecyclerView list;private ScreenLoadingIndicator initialLoading;
    private JobsAdapter adapter;
    private int filter;
    private final ArrayList<DisplayRow> rows=new ArrayList<>();
    private ArrayList<DownloadsRepository.Item> lastAll=new ArrayList<>();
    private static volatile ArrayList<DownloadsRepository.Item> sharedSnapshot;
    private long diskScannedAt;
    private static volatile boolean coversIndexedThisProcess;
    private long mangaCoversAt;
    private int archiveRevision;
    private int filterGeneration;
    private final java.util.Map<String,Long> stableRowIds=new java.util.HashMap<>();
    private long nextRowId=1;
    private String closeReason="unknown";
    private long appliedEventRevision=0;
    private final java.util.Set<String> pendingIds=new java.util.HashSet<>();
    private boolean pendingPosted;
    private PopupMenu cardMenu;
    private boolean deferredRows;
    private final DownloadChangeBus.Listener downloadListener=this::queueUpdate;
    private final DownloadChangeBus.ProgressListener progressListener=event->{
        if(!visible||event.kind==DownloadChangeBus.Kind.COMMAND_STATE)return;
        // Byte/fragment events are invalidations, not a second authority for
        // book completion, running state, status, or physical chapter counts.
        queueUpdate(event.id);
    };
    private final Runnable pendingRunner=()->{pendingPosted=false;flushUpdates();};
    private void schedulePending(long delay){
        if(!visible||pendingPosted)return;
        pendingPosted=true;main.postDelayed(pendingRunner,delay);
    }
    /** A downloader event invalidates one card; pending events are merged over 350 ms. */
    private void queueUpdate(String id){
        if(id==null||id.isEmpty())return;
        if(Looper.myLooper()!=Looper.getMainLooper()){
            main.post(()->queueUpdate(id));return;
        }
        String normalized=id.startsWith("edge:")?"edge:"+BookUriMigration.current(this,id.substring(5)):id;
        pendingIds.add(normalized);
        schedulePending(500);
    }
    private void flushUpdates(){
        if(!visible||scan.isShutdown())return;
        if(refreshInFlight){schedulePending(250);return;}
        if(pendingIds.isEmpty())return;
        final java.util.HashSet<String> ids=new java.util.HashSet<>(pendingIds);
        final long batchRevision=DownloadChangeBus.revision();
        pendingIds.clear();
        refreshInFlight=true;
        scan.execute(()->{
            java.util.HashMap<String,DownloadsRepository.Item> updates=new java.util.HashMap<>();
            try{
                for(String id:ids){
                    DownloadsRepository.Item found=DownloadsRepository.loadExisting(getApplicationContext(),id);
                    updates.put(id,found);
                }
            }catch(Exception error){
                {if(ReaderDiagnosticLog.enabled()) android.util.Log.w("DownloadActivity","Selected updates failed",error);ReaderDiagnosticLog.event("DOWNLOADS","ITEM_SCAN_FAILED "+error.getClass().getSimpleName());}
                main.post(()->{refreshInFlight=false;pendingIds.addAll(ids);if(visible)schedulePending(1000);});return;
            }
            main.post(()->{
                refreshInFlight=false;
                if(!visible){pendingIds.addAll(ids);return;}
                ArrayList<DownloadsRepository.Item> updated=new ArrayList<>(lastAll);
                boolean reconcile=false;
                java.util.Set<String> hidden=DownloadArchiveStore.hiddenIds(this);
                for(String id:ids){
                    DownloadsRepository.Item item=updates.get(id);
                    if(item==null&&id.startsWith("edge:")&&!hidden.contains(id)){
                        for(DownloadsRepository.Item previous:updated)if(id.equals(previous.id)){reconcile=true;break;}
                        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("DOWNLOADS","EDGE_LOOKUP_EMPTY_RECHECK");
                        continue;
                    }
                    int existing=-1;
                    for(int index=0;index<updated.size();index++)if(id.equals(updated.get(index).id)){existing=index;break;}
                    if(item!=null){
                        reflectPlayback(item);
                        if(item.title!=null)item.title=BookTitleStore.downloadTitle(getApplicationContext(),item);
                        if(existing>=0)updated.set(existing,item);else updated.add(item);
                    }else if(existing>=0)updated.remove(existing);
                }
                lastAll=updated;sharedSnapshot=new ArrayList<>(updated);
                showCachedFilter();updateSummary();
                appliedEventRevision=Math.max(appliedEventRevision,batchRevision);
                final ArrayList<DownloadsRepository.Item> persisted=new ArrayList<>(updated);
                scan.execute(()->DownloadListSnapshot.save(getApplicationContext(),persisted));
                if(reconcile)refresh();
                if(!pendingIds.isEmpty())schedulePending(100);
            });
        });
    }
    private void updateSummary(){
        int active=0,done=0;
        java.util.Set<String> hidden=DownloadArchiveStore.hiddenIds(this);
        for(DownloadsRepository.Item item:lastAll){
            if(hidden.contains(item.id))continue;
            if(item.ready)done++;else active++;
        }
        summary.setText("Онлайн-загрузки: "+(active+done)+"  ·  В процессе: "+active+"  ·  Готово: "+done);
    }
    private void refreshCurrent(String id){
        queueUpdate(id);
        if(visible)schedulePending(100);
    }
    private void recoverActiveCards(){
        for(DownloadsRepository.Item item:lastAll)if(item.running)queueUpdate(item.id);
    }
    private final ServiceConnection edgeConnection=new ServiceConnection(){
        @Override public void onServiceConnected(ComponentName n,IBinder b){edge=((EdgeStreamingService.LocalBinder)b).getService();
            if(edge!=null&&!edge.bookUri().isEmpty())refreshCurrent("edge:"+edge.bookUri());}
        @Override public void onServiceDisconnected(ComponentName n){edge=null;recoverActiveCards();}
    };
    private static final class DisplayRow{
        final String section;final DownloadsRepository.Item item;
        DisplayRow(String section,DownloadsRepository.Item item){this.section=section;this.item=item;}
    }
    private int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private GradientDrawable bg(int fill,int radius){GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(radius));return d;}
    private TextView text(String str,int size,boolean bold){TextView t=new TextView(this);t.setText(str);t.setTextSize(size);t.setTextColor(INK);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private TextView center(String str,int size){TextView t=text(str,size,false);t.setGravity(Gravity.CENTER);return t;}
    private ImageView icon(int image,String hint,int size){ImageView v=new ImageView(this);v.setImageResource(image);v.setColorFilter(INK);v.setPadding(dp(11),dp(11),dp(11),dp(11));v.setBackground(bg(PANEL,16));v.setContentDescription(hint);return v;}
    @Override public void onCreate(Bundle saved){super.onCreate(saved);
        readPalette();
        filter=getSharedPreferences("reader",0).getInt(FILTER_KEY,0);
        if(saved!=null){
            // Restoring an Activity must never traverse SAF directories on the UI thread.
            pendingTransferId=saved.getString("transfer_item_id","");
            pendingEdgeAudiobookId=saved.getString("edge_audiobook_item_id","");
        }
        build();
        bound=bindService(new Intent(this,EdgeStreamingService.class),edgeConnection,BIND_AUTO_CREATE);
    }
    @Override protected void onSaveInstanceState(Bundle state){
        if(pendingTransfer!=null||!pendingTransferId.isEmpty())state.putString("transfer_item_id",pendingTransfer==null?pendingTransferId:pendingTransfer.id);
        if(pendingEdgeAudiobook!=null||!pendingEdgeAudiobookId.isEmpty())state.putString("edge_audiobook_item_id",pendingEdgeAudiobook==null?pendingEdgeAudiobookId:pendingEdgeAudiobook.id);
        super.onSaveInstanceState(state);
    }
    private TextView wifiState;
    private ImageView wifiQuick;
    private WebTransferIndicator wifiIndicator;
    private final ArrayList<ImageView> sourceButtons=new ArrayList<>();
    private final ArrayList<WebTransferIndicator> sourceIndicators=new ArrayList<>();
    private final Runnable wifiRefresh=new Runnable(){@Override public void run(){
        WebTransferServer server=WebTransferService.current();boolean on=server!=null&&server.running();
        if(wifiState!=null){wifiState.setVisibility(on?View.VISIBLE:View.GONE);wifiState.setText("● Wi-Fi");wifiState.setContentDescription("Сервер Wi-Fi работает");}
        if(wifiQuick!=null&&wifiIndicator!=null){setSourceButtonState(wifiQuick,wifiIndicator,on);}
        boolean[] working=new boolean[4];for(DownloadsRepository.Item item:lastAll)if(item.running&&!item.ready){
            if(DownloadsRepository.AUDIO.equals(item.type))working[0]=true;
            else if(DownloadsRepository.MANGA.equals(item.type))working[1]=true;
            else if(DownloadsRepository.RANOBE.equals(item.type)||DownloadsRepository.RANOBES.equals(item.type))working[2]=true;
            else if(DownloadsRepository.LINK.equals(item.type))working[3]=true;
        }
        for(int i=0;i<sourceButtons.size();i++){ImageView b=sourceButtons.get(i);WebTransferIndicator indicator=sourceIndicators.get(i);boolean active=working[i];
            setSourceButtonState(b,indicator,active);}
        main.postDelayed(this,1000);
    }};
    private void setSourceButtonState(ImageView button,WebTransferIndicator indicator,boolean active){
        if(!Boolean.valueOf(active).equals(button.getTag())){
            int fill=active?UiColorScheme.accent(this):ReaderButtonColors.neutral(this,PANEL);
            button.setBackground(bg(fill,16));button.setColorFilter(ReaderButtonColors.contrastingText(fill));button.setTag(active);
        }
        if(active){if(button.getForeground()!=indicator)button.setForeground(indicator);indicator.start();}
        else{indicator.stop();if(button.getForeground()!=null)button.setForeground(null);}
    }
    private void build(){
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(12),dp(25),dp(12),dp(12));root.setBackgroundColor(BG);setContentView(root);SafeSystemBars.matchBackground(this,BG);
        LinearLayout topBar=new LinearLayout(this);topBar.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(topBar,new LinearLayout.LayoutParams(-1,dp(52)));
        // Keep every toolbar control within the available width: no horizontal scrolling.
        ImageView back=icon(R.drawable.ic_menu_lines,"Главное меню",44);
        topBar.addView(back,new LinearLayout.LayoutParams(dp(44),dp(44)));
        back.setOnClickListener(v->UniversalDrawer.show(this));
        LinearLayout toolbar=new LinearLayout(this);toolbar.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        topBar.addView(toolbar,new LinearLayout.LayoutParams(0,dp(52),1));
        final String[] actionNames={"Поиск аудиокниг","Поиск манги","Поиск ранобэ",
            "Импорт по ссылке","Wi-Fi облако"};
        final int[] actionImages={R.drawable.ic_search_audiobook,R.drawable.ic_manga_search,
            R.drawable.ic_ranobelib_search,R.drawable.ic_import_link,R.drawable.ic_wifi_transfer};
        final Runnable[] actions={
            ()->DownloadSourcePicker.show(this,DownloadSourcePicker.AUDIO),
            ()->DownloadSourcePicker.show(this,DownloadSourcePicker.MANGA),
            ()->DownloadSourcePicker.show(this,DownloadSourcePicker.RANOBE),
            ()->startActivity(new Intent(this,LinkDownloadActivity.class)),
            ()->startActivity(new Intent(this,WebTransferActivity.class))
        };
        ArrayList<ImageView> quick=new ArrayList<>();
        for(int i=0;i<actions.length;i++)quick.add(toolbarAction(toolbar,actionImages[i],actionNames[i],actions[i]));
        for(WebTransferIndicator indicator:sourceIndicators)indicator.stop();sourceButtons.clear();sourceIndicators.clear();
        for(int i=0;i<4;i++){sourceButtons.add(quick.get(i));sourceIndicators.add(new WebTransferIndicator(this));}
        wifiQuick=quick.get(4);wifiIndicator=new WebTransferIndicator(this);
        ImageView more=toolbarAction(toolbar,R.drawable.ic_more_vertical,"Дополнительные действия",()->{});
        more.setVisibility(View.GONE);
        more.setOnClickListener(v->{
            PopupMenu menu=new PalettePopupMenu(this,more);
            for(int i=0;i<actions.length;i++)if(quick.get(i).getVisibility()!=View.VISIBLE){
                final int index=i;
                menu.getMenu().add(actionNames[i]).setOnMenuItemClickListener(item->{actions[index].run();return true;});
            }
            menu.show();
        });
        // At 320dp or with larger display scaling, secondary actions move to this overflow.
        // Width changes (rotation, split screen) restore available buttons automatically.
        toolbar.addOnLayoutChangeListener((v,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->{
            int available=right-left,slot=dp(49);
            int visibleCount=available>=quick.size()*slot?quick.size():
                Math.max(0,Math.min(quick.size(),available/slot-1));
            for(int i=0;i<quick.size();i++)quick.get(i).setVisibility(i<visibleCount?View.VISIBLE:View.GONE);
            more.setVisibility(visibleCount<quick.size()?View.VISIBLE:View.GONE);
        });
        LinearLayout headingRow=new LinearLayout(this);
        headingRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hl=new LinearLayout.LayoutParams(-1,dp(52));hl.topMargin=dp(11);
        root.addView(headingRow,hl);
        TextView heading=text("Загрузки",25,true);heading.setTypeface(Typeface.SERIF,Typeface.BOLD);
        headingRow.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        wifiState=text("● Wi-Fi",13,true);wifiState.setTextColor(UiColorScheme.accent(this));wifiState.setVisibility(View.GONE);wifiState.setPadding(dp(4),0,dp(6),0);headingRow.addView(wifiState);wifiState.setOnClickListener(v->startActivity(new Intent(this,WebTransferActivity.class)));
        ImageView archive=icon(R.drawable.ic_download_archive,"Архив загрузок",44);
        headingRow.addView(archive,new LinearLayout.LayoutParams(dp(44),dp(44)));
        archive.setOnClickListener(v->startActivity(new Intent(this,DownloadArchiveActivity.class)));
        String[] currentFilters={"Все загрузки","В процессе","Аудиокниги","Edge TTS","По ссылке","Манга","Ранобэ","Wi-Fi","Переводы"};
        TextView filterSelect=center(currentFilters[Math.max(0,Math.min(filter,8))]+"  ▾",16);
        filterSelect.setGravity(Gravity.CENTER_VERTICAL|Gravity.CENTER_HORIZONTAL);
        filterSelect.setBackground(bg(ReaderButtonColors.neutral(this,PANEL),15));
        filterSelect.setTextColor(ReaderButtonColors.contrastingText(ReaderButtonColors.neutral(this,PANEL)));
        LinearLayout.LayoutParams fl=new LinearLayout.LayoutParams(-1,dp(49));fl.topMargin=dp(14);root.addView(filterSelect,fl);
        filterSelect.setOnClickListener(v->{
            PopupMenu menu=new PalettePopupMenu(this,filterSelect);
            String[] names={"Все загрузки","В процессе","Аудиокниги","Edge TTS","По ссылке","Манга","Ранобэ","Wi-Fi","Переводы"};
            for(int i=0;i<names.length;i++){final int ix=i;menu.getMenu().add(names[i]).setOnMenuItemClickListener(item->{
                filter=ix;filterSelect.setText(names[ix]+"  ▾");getSharedPreferences("reader",0).edit().putInt(FILTER_KEY,ix).apply();showCachedFilter();return true;});}
            // Full disk reconciliation is a secondary action, not another toolbar button.
            menu.getMenu().add(1,103,97,"Проверить загрузки")
                .setOnMenuItemClickListener(item->{confirmFullScan();return true;});
            menu.getMenu().add(1,102,98,"Перенести всё из внутреннего хранилища")
                .setOnMenuItemClickListener(item->{confirmBulkTransfer();return true;});
            menu.getMenu().add(1,101,99,"Удалить скачанные файлы")
                .setOnMenuItemClickListener(item->{confirmDeleteAllDownloads();return true;});
            menu.show();
        });
        summary=text("Данные обновляются в фоне",13,false);summary.setTextColor(MUTED);summary.setGravity(Gravity.CENTER);
        summary.setPadding(0,dp(11),0,dp(11));root.addView(summary);
        list=new RecyclerView(this);list.setLayoutManager(new LinearLayoutManager(this));
        adapter=new JobsAdapter();adapter.setHasStableIds(true);
        DefaultItemAnimator animations=new DefaultItemAnimator();
        animations.setSupportsChangeAnimations(false);animations.setRemoveDuration(170);animations.setMoveDuration(170);
        list.setItemAnimator(animations);list.setAdapter(adapter);initialLoading=ScreenLoadingIndicator.wrap(root,list,new LinearLayout.LayoutParams(-1,0,1));
        attachArchiveSwipe();
    }
    private void confirmFullScan(){
        new SwipeDialogs.Builder(this).setTitle("Проверить загрузки?")
            .setMessage("Полностью сверить задания и файлы во всех хранилищах. Может занять время.")
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Проверить",(d,w)->refresh()).show();
    }
    private ImageView toolbarAction(LinearLayout toolbar,int drawable,String hint,Runnable action){
        ImageView button=icon(drawable,hint,44);
        int fill=ReaderButtonColors.neutral(this,PANEL);
        button.setBackground(bg(fill,16));button.setColorFilter(ReaderButtonColors.contrastingText(fill));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(44),dp(44));lp.leftMargin=dp(5);
        toolbar.addView(button,lp);button.setOnClickListener(v->action.run());return button;
    }
    private void addMainAction(LinearLayout parent,int drawable,String title,Runnable click,boolean right){
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setGravity(Gravity.CENTER);
        card.setBackground(bg(PANEL,19));card.setPadding(dp(6),dp(8),dp(6),dp(7));
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-1,1);if(right)params.leftMargin=dp(10);parent.addView(card,params);
        ImageView image=new ImageView(this);image.setImageResource(drawable);image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        card.addView(image,new LinearLayout.LayoutParams(dp(61),dp(61)));
        TextView label=center(title,14);label.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(4);card.addView(label,lp);
        card.setContentDescription(title);card.setOnClickListener(v->click.run());
    }

    @Override protected void onResume(){super.onResume();
        if(paletteSignature!=UiColorScheme.paletteSignature(this)){recreate();return;}
        visible=true;closeReason="unknown";ReaderDiagnosticLog.event("DOWNLOADS","SCREEN_RESUME");main.removeCallbacks(wifiRefresh);main.post(wifiRefresh);
        ArrayList<DownloadsRepository.Item> previous=sharedSnapshot;
        if(previous==null||previous.isEmpty())previous=DownloadListSnapshot.load(this);
        if(previous!=null&&!previous.isEmpty()){
            lastAll=new ArrayList<>(previous);showCachedFilter();updateSummary();
        }
        DownloadChangeBus.add(downloadListener);DownloadChangeBus.addProgress(progressListener);
        ArrayList<String> missing=DownloadChangeBus.since(appliedEventRevision);
        if(missing==null){refresh();}
        else{for(String changed:missing)queueUpdate(changed);}
        recoverActiveCards();
        // A persisted snapshot has no process-wide change journal after restart.
        // Reconcile once on entry, even if other old cards already exist.
        refresh();
        if(!pendingIds.isEmpty())schedulePending(0);
        // Cover metadata discovery runs only on a missing-cover cache, never on a timer.
        if(!coversIndexedThisProcess){
            coversIndexedThisProcess=true;
            new Thread(()->AudiobookCoverStore.backfill(getApplicationContext(),()->{
                if(visible)for(DownloadsRepository.Item item:lastAll)
                    if(DownloadsRepository.AUDIO.equals(item.type))refreshCurrent(item.id);
            }),"DownloadCoverIndex").start();
        }
    }
    @Override protected void onPause(){ReaderDiagnosticLog.event("DOWNLOADS","SCREEN_PAUSE finishing="+isFinishing()+" reason="+closeReason);visible=false;filterGeneration++;DownloadChangeBus.remove(downloadListener);DownloadChangeBus.removeProgress(progressListener);
        main.removeCallbacks(pendingRunner);pendingPosted=false;if(cardMenu!=null)cardMenu.dismiss();main.removeCallbacks(wifiRefresh);if(wifiIndicator!=null)wifiIndicator.stop();for(WebTransferIndicator indicator:sourceIndicators)indicator.stop();super.onPause();}
    @Override protected void onDestroy(){ReaderDiagnosticLog.event("DOWNLOADS","SCREEN_DESTROY finishing="+isFinishing()+" reason="+closeReason);if(bound)unbindService(edgeConnection);
        DownloadChangeBus.remove(downloadListener);DownloadChangeBus.removeProgress(progressListener);main.removeCallbacksAndMessages(null);
        scan.shutdownNow();selectionCheck.shutdownNow();super.onDestroy();}
    /** Never traverse book directories, parse JSON or stat MP3 on the UI thread.
     * Only one explicit full reconciliation can run; ordinary progress uses
     * per-item events rather than periodic scanning.
     */
    private void refresh(){
        if(!visible||adapter==null||refreshInFlight||scan.isShutdown())return;
        long now=android.os.SystemClock.elapsedRealtime();
        refreshInFlight=true;if(initialLoading!=null)initialLoading.show(rows.isEmpty()&&lastAll.isEmpty());
        final int currentFilter=filter;
        final int scannedRevision=archiveRevision;
        // Read the bound Service only on the main thread. Background scanning
        // receives immutable values and never touches its mutable playback state.
        final String liveUri=edge!=null&&edge.isActive()?BookUriMigration.current(this,edge.bookUri()):"";
        final String liveTitle=liveUri.isEmpty()?"":edge.title();
        scan.execute(()->{
            try{
                ArrayList<DownloadsRepository.Item> all=DownloadsRepository.load(getApplicationContext(),null);
                boolean coversDue=android.os.SystemClock.elapsedRealtime()-mangaCoversAt>30000L;
                for(DownloadsRepository.Item entry:all)if(coversDue&&DownloadsRepository.MANGA.equals(entry.type)){
                    java.util.ArrayList<MangaLibStorage.Job> chapters=MangaLibStorage.seriesJobs(getApplicationContext(),entry.source);
                    if(!chapters.isEmpty()){
                        MangaDownloadCover.ensure(getApplicationContext(),chapters.get(0));
                        File cover=MangaDownloadCover.file(getApplicationContext(),entry.source);
                        if(cover.isFile()&&cover.length()>100)entry.cover=cover.toURI().toString();
                    }
                }
                if(!liveUri.isEmpty()){
                    boolean found=false;
                    for(DownloadsRepository.Item item:all)if(DownloadsRepository.EDGE.equals(item.type)&&liveUri.equals(item.bookUri)){
                        found=true;
                        if(item.fullJob==null&&!item.ready&&!item.paused&&!item.failed){item.running=true;item.status="Идёт озвучивание";}
                        break;
                    }
                    if(!found){
                        DownloadsRepository.Item live=new DownloadsRepository.Item();
                        live.type=DownloadsRepository.EDGE;live.id="edge:"+liveUri;
                        live.bookUri=liveUri;live.cover=liveUri;live.title=liveTitle;live.sourceTitle=liveTitle;
                        live.status="Идёт озвучивание";live.description="Текущий аудиофрагмент";
                        live.running=true;all.add(0,live);
                    }
                }
                for(DownloadsRepository.Item item:all)item.title=BookTitleStore.downloadTitle(getApplicationContext(),item);
                int active=0,done=0;
                java.util.Set<String> hiddenForSummary=DownloadArchiveStore.hiddenIds(getApplicationContext());
                for(DownloadsRepository.Item item:all){
                    if(hiddenForSummary.contains(item.id))continue;
                    if(item.ready)done++;else active++;
                }
                DownloadListSnapshot.save(getApplicationContext(),all);
                final int running=active,complete=done;
                main.post(()->{
                    refreshInFlight=false;if(initialLoading!=null)initialLoading.show(false);
                    if(!visible||adapter==null)return;
                    diskScannedAt=android.os.SystemClock.elapsedRealtime();
                    if(coversDue)mangaCoversAt=diskScannedAt;
                    for(DownloadsRepository.Item item:all)reflectPlayback(item);
                    lastAll=preserveDownloadOrder(lastAll,all);
                    sharedSnapshot=new ArrayList<>(lastAll);
                    if(!pendingTransferId.isEmpty()||!pendingEdgeAudiobookId.isEmpty())for(DownloadsRepository.Item found:all){
                        if(found.id.equals(pendingTransferId))pendingTransfer=found;
                        if(found.id.equals(pendingEdgeAudiobookId))pendingEdgeAudiobook=found;
                    }
                    if(filter!=currentFilter||archiveRevision!=scannedRevision)diskScannedAt=0;
                    showCachedFilter();
                    summary.setText("Онлайн-загрузки: "+(running+complete)+"  ·  В процессе: "+running+"  ·  Готово: "+complete);
                    updateSummary();
                    if(!pendingIds.isEmpty())schedulePending(100);
                });
            }catch(Exception error){
                {if(ReaderDiagnosticLog.enabled()) android.util.Log.w("DownloadActivity","Index scan failed",error);ReaderDiagnosticLog.event("DOWNLOADS","INDEX_SCAN_FAILED "+error.getClass().getSimpleName());}
                main.post(()->{refreshInFlight=false;if(initialLoading!=null)initialLoading.show(false);if(visible&&rows.isEmpty())summary.setText("Не удалось загрузить список · нажмите для повтора");summary.setOnClickListener(v->refresh());});
            }
        });
    }
    /** Filter changes only touch the already indexed snapshot, never wait on storage. */
    /** Diff large lists in the scanner thread, publish only the current generation. */
    private void reflectPlayback(DownloadsRepository.Item item){
        if(!DownloadsRepository.EDGE.equals(item.type)||item.fullJob!=null||item.ready)return;
        boolean playing=edge!=null&&edge.isActive()&&item.bookUri.equals(BookUriMigration.current(this,edge.bookUri()));
        item.running=playing;
        if(playing)item.status="Идёт озвучивание";
        else if("Идёт озвучивание".equals(item.status))item.status="Частично подготовлено";
    }
    private static ArrayList<DownloadsRepository.Item> preserveDownloadOrder(
            ArrayList<DownloadsRepository.Item> previous,ArrayList<DownloadsRepository.Item> incoming){
        java.util.LinkedHashMap<String,DownloadsRepository.Item> remaining=new java.util.LinkedHashMap<>();
        for(DownloadsRepository.Item item:incoming)remaining.put(item.id,item);
        ArrayList<DownloadsRepository.Item> result=new ArrayList<>();
        for(DownloadsRepository.Item item:previous){
            DownloadsRepository.Item fresh=remaining.remove(item.id);
            if(fresh!=null)result.add(fresh);
        }
        result.addAll(remaining.values());return result;
    }
    private void showCachedFilter(){
        if(adapter==null||scan.isShutdown()||!visible)return;
        final int epoch=++filterGeneration;
        final int wantedFilter=filter;
        final ArrayList<DisplayRow> previous=new ArrayList<>(rows);
        final ArrayList<DisplayRow> next=makeRows(new ArrayList<>(lastAll),wantedFilter,DownloadArchiveStore.hiddenIds(this));
        // Capture immutable IDs and content on main. Worker never observes mutable Items.
        final ArrayList<String> oldIds=new ArrayList<>(),newIds=new ArrayList<>(),oldStates=new ArrayList<>(),newStates=new ArrayList<>();
        for(DisplayRow row:previous){oldIds.add(rowId(row));oldStates.add(rowState(row));}
        for(DisplayRow row:next){newIds.add(rowId(row));newStates.add(rowState(row));}
        scan.execute(()->{
            DiffUtil.DiffResult diff=DiffUtil.calculateDiff(new DiffUtil.Callback(){
                @Override public int getOldListSize(){return oldIds.size();}
                @Override public int getNewListSize(){return newIds.size();}
                @Override public boolean areItemsTheSame(int a,int b){return oldIds.get(a).equals(newIds.get(b));}
                @Override public boolean areContentsTheSame(int a,int b){return oldStates.get(a).equals(newStates.get(b))&&previous.get(a).item==next.get(b).item;}
                @Override public Object getChangePayload(int a,int b){return "card-update";}
            },true);
            main.post(()->applyRows(epoch,wantedFilter,next,diff));
        });
    }
    private void applyRows(int epoch,int wantedFilter,ArrayList<DisplayRow> next,DiffUtil.DiffResult diff){
        if(!visible||epoch!=filterGeneration||adapter==null||filter!=wantedFilter||isDestroyed())return;
        if(list.isComputingLayout()){
            list.post(()->applyRows(epoch,wantedFilter,next,diff));return;
        }
        // Keep the popup anchor (including the holder's section) alive during
        // real completion or removal; content updates continue, structure waits.
        boolean sameOrder=rows.size()==next.size();
        if(sameOrder)for(int n=0;n<rows.size();n++)if(!rowId(rows.get(n)).equals(rowId(next.get(n)))){sameOrder=false;break;}
        if(cardMenu!=null&&!sameOrder){
            deferredRows=true;
            java.util.Map<String,DisplayRow> fresh=new java.util.HashMap<>();
            for(DisplayRow row:next)fresh.put(rowId(row),row);
            for(int n=0;n<rows.size();n++){
                DisplayRow replacement=fresh.get(rowId(rows.get(n)));
                if(replacement!=null&&replacement.item!=null){rows.set(n,replacement);adapter.notifyItemChanged(n,"card-update");}
            }
            return;
        }
        // Only this method changes the adapter's structure. No stale full-scan diff.
        LinearLayoutManager layout=(LinearLayoutManager)list.getLayoutManager();
        int anchor=layout==null?-1:layout.findFirstVisibleItemPosition();
        String anchorId=anchor>=0&&anchor<rows.size()?rowId(rows.get(anchor)):"";
        View anchorView=layout==null||anchor<0?null:layout.findViewByPosition(anchor);
        int anchorOffset=anchorView==null?0:layout.getDecoratedTop(anchorView)-list.getPaddingTop();
        boolean preserve=anchorView!=null&&list.getScrollState()==RecyclerView.SCROLL_STATE_IDLE;
        rows.clear();rows.addAll(next);diff.dispatchUpdatesTo(adapter);
        if(preserve)for(int i=0;i<rows.size();i++)if(anchorId.equals(rowId(rows.get(i)))){
            if(i!=anchor)layout.scrollToPositionWithOffset(i,anchorOffset);
            break;
        }
    }
    private void notifyRow(String id,String payload){
        if(!visible||adapter==null||isDestroyed())return;
        if(list.isComputingLayout()){list.post(()->notifyRow(id,payload));return;}
        for(int i=0;i<rows.size();i++)if(rowId(rows.get(i)).equals(id)){
            if(payload==null)adapter.notifyItemChanged(i);else adapter.notifyItemChanged(i,payload);
            return;
        }
    }
    private static String rowId(DisplayRow row){
        return row.item==null?"section:"+row.section:row.item.id;
    }
    private static String rowState(DisplayRow row){
        if(row.item==null)return row.section;
        DownloadsRepository.Item i=row.item;
        return i.title+"\n"+i.description+"\n"+i.status+"\n"+i.cover+"\n"+i.activeDetail+"\n"+i.author+"\n"+i.narrator+"\n"+i.format+"\n"+
            i.ready+":"+i.confirmedReady+":"+i.running+":"+i.failed+":"+i.paused+":"+i.done+":"+i.total+":"+i.coveragePercent+":"+i.unknownTotal;
    }
    private static ArrayList<DisplayRow> makeRows(ArrayList<DownloadsRepository.Item> all,int filter,java.util.Set<String> hidden){
        ArrayList<DisplayRow> result=new ArrayList<>();
        ArrayList<DownloadsRepository.Item> unfinished=new ArrayList<>(),ready=new ArrayList<>();
        for(DownloadsRepository.Item item:all){
            if(hidden.contains(item.id))continue;
            if(filter==1&&item.ready)continue;
            if(filter==2&&!DownloadsRepository.AUDIO.equals(item.type))continue;
            if(filter==3&&!DownloadsRepository.EDGE.equals(item.type))continue;
            if(filter==4&&!DownloadsRepository.LINK.equals(item.type))continue;
            if(filter==5&&!DownloadsRepository.MANGA.equals(item.type))continue;
            if(filter==6&&!DownloadsRepository.RANOBE.equals(item.type)&&!DownloadsRepository.RANOBES.equals(item.type))continue;
            if(filter==7&&!DownloadsRepository.WIFI.equals(item.type))continue;
            if(filter==8&&!DownloadsRepository.TRANSLATION.equals(item.type))continue;
            (item.ready?ready:unfinished).add(item);
        }
        if(!unfinished.isEmpty()){
            result.add(new DisplayRow("В процессе",null));
            for(DownloadsRepository.Item item:unfinished)result.add(new DisplayRow(null,item));
        }
        if(!ready.isEmpty()){
            result.add(new DisplayRow("Готово",null));
            for(DownloadsRepository.Item item:ready)result.add(new DisplayRow(null,item));
        }
        if(result.isEmpty())result.add(new DisplayRow(filter==0?"Загрузок пока нет":"Нет загрузок в этом разделе",null));
        return result;
    }
    private void send(DownloadsRepository.Item item,String command){
        if(item!=null&&item.previewOnly){resolvePreview(item,checked->send(checked, command));return;}
        Intent i=new Intent(this,DownloadWorker.class).setAction(command).putExtra("source",item.source);
        try{if(Build.VERSION.SDK_INT>=26&&DownloadWorker.START.equals(command))startForegroundService(i);else startService(i);}
        catch(Exception ex){Toast.makeText(this,"Ошибка: "+ex.getMessage(),Toast.LENGTH_LONG).show();}
        main.postDelayed(()->refreshCurrent(item.id),250);
    }
    private void open(DownloadsRepository.Item item){
        
        if(DownloadsRepository.WIFI.equals(item.type)){
            if(item.ready)wifiOpen(item);else wifiDetails(item);return;
        }
        // A saved ID opens the unified manager immediately; disk checks run there
        // asynchronously. A completed audiobook must NOT auto-open the player.
        startActivity(new Intent(this,UnifiedDownloadManagerActivity.class)
            .putExtra(UnifiedDownloadManagerActivity.EXTRA_ID,item.id)
            .putExtra(UnifiedDownloadManagerActivity.EXTRA_TITLE,item.title)
            .putExtra(UnifiedDownloadManagerActivity.EXTRA_COVER,item.cover)
            .putExtra(UnifiedDownloadManagerActivity.EXTRA_TYPE,item.type));
    }
    private void wifiOpen(DownloadsRepository.Item item){
        try{WifiDownloadActions.open(this,item.id);}catch(Exception ex){new SwipeDialogs.Builder(this).setTitle("Произведение недоступно").setMessage(ex.getMessage()).setNegativeButton("Закрыть",null).setPositiveButton("Убрать из списка",(d,w)->wifiRemove(item)).show();}
    }
    private void wifiPath(DownloadsRepository.Item item){
        try{String path=WifiDownloadActions.path(this,item.id);String readable=DownloadFolderPicker.documentDirectoryPath(this,path,false);
            new SwipeDialogs.Builder(this).setTitle("Путь к файлам").setMessage((readable.isEmpty()?"":readable+"\n\n")+path).setNeutralButton("Копировать",(d,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(android.content.ClipData.newPlainText("Путь",path))).setPositiveButton("Закрыть",null).show();}
        catch(Exception ex){Toast.makeText(this,ex.getMessage(),Toast.LENGTH_LONG).show();}
    }
    private void wifiFiles(DownloadsRepository.Item item){try{WifiDownloadActions.openFiles(this,item.id);}catch(Exception ex){Toast.makeText(this,ex.getMessage(),Toast.LENGTH_LONG).show();}}
    private void wifiRemove(DownloadsRepository.Item item){
        new SwipeDialogs.Builder(this).setTitle("Убрать из списка?").setMessage("Файлы и произведение в библиотеке сохранятся.").setNegativeButton("Отмена",null).setPositiveButton("Убрать",(d,w)->{runMutation(item,()->{if(!WebTransferDownloadStore.remove(this,item.id))throw new java.io.IOException("Не удалена запись");},null);}).show();
    }
    private void wifiDelete(DownloadsRepository.Item item){
        new SwipeDialogs.Builder(this).setTitle("Удалить скачанные файлы?").setMessage("Передача будет остановлена. Файлы этой загрузки будут удалены. Действие необратимо.")
            .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->runMutation(item,()->{DownloadArchiveDelete.delete(this,deletionEntry(item));DownloadArchiveStore.removedFiles(this,item.id);},null)).show();
    }
    private void wifiDetails(DownloadsRepository.Item item){
        WebTransferDownloadStore.Entry e=WebTransferDownloadStore.one(this,item.id);
        if(e==null){Toast.makeText(this,"Запись Wi-Fi не найдена",Toast.LENGTH_SHORT).show();return;}
        String details="Источник: Wi-Fi\n"+(e.fileCount>0?"Папка: ":"Файл: ")+e.name+(e.fileCount>0?" · "+e.fileCount+" файлов":"")+"\nСостояние: "+item.status+
            "\nПолучено: "+item.downloadedBytes+" из "+item.totalBytes+" байт";
        if(!e.message.isEmpty())details+="\n"+e.message;
        new SwipeDialogs.Builder(this).setTitle("Wi-Fi облако")
            .setMessage(details).setPositiveButton("Закрыть",null).show();
    }
    private void openMangaChapters(DownloadsRepository.Item item){
        startActivity(new Intent(this,MangaLibChapterDownloadsActivity.class)
            .putExtra("mangalib_slug",item.source));
    }
    private void openEdgeChapters(DownloadsRepository.Item item){
        startActivity(new Intent(this,EdgeChapterDownloadsActivity.class)
            .putExtra("book_uri",item.bookUri).putExtra("book_title",item.title));
    }
    private void listenEdge(DownloadsRepository.Item item){
        if(item.fullJob!=null){
            getSharedPreferences("reader",0).edit().putString("edge_voice",item.fullJob.voice)
                .putString("edge_rate",item.fullJob.rate).apply();
        }
        startActivity(new Intent(this,ReaderActivity.class)
            .putExtra("reading_mode_override",3).putExtra("book_uri",item.bookUri));
    }
    private void fullCommand(DownloadsRepository.Item item,boolean pause){
        if(item!=null&&item.previewOnly){resolvePreview(item,checked->fullCommand(checked, pause));return;}
        if(item.fullJob==null)return;
        Intent intent=new Intent(this,EdgeFullBookService.class)
            .setAction(pause?EdgeFullBookService.PAUSE:EdgeFullBookService.RESUME)
            .putExtra(EdgeFullBookService.EXTRA_URI,item.bookUri);
        try{
            if(!pause&&Build.VERSION.SDK_INT>=26)startForegroundService(intent);else startService(intent);
            main.postDelayed(()->refreshCurrent(item.id),350);
        }catch(Exception e){Toast.makeText(this,"Ошибка Edge: "+e.getMessage(),Toast.LENGTH_LONG).show();}
    }
    private void confirmCancel(DownloadsRepository.Item item){
        new SwipeDialogs.Builder(this).setTitle("Отменить загрузку?")
            .setMessage("Можно сохранить уже скачанные главы или удалить файлы этой аудиокниги.")
            .setNegativeButton("Назад",null)
            .setNeutralButton("Сохранить файлы",(d,w)->eraseAudio(item,false))
            .setPositiveButton("Удалить файлы",(d,w)->eraseAudio(item,true)).show();
    }
    private void runMutation(DownloadsRepository.Item item,DownloadOperationCoordinator.Operation operation,Runnable success){
        Toast.makeText(this,"Остановка связанных процессов…",Toast.LENGTH_SHORT).show();
        new Thread(()->{try{DownloadOperationCoordinator.run(getApplicationContext(),item,operation);main.post(()->{if(!isFinishing()&&!isDestroyed()){refreshCurrent(item.id);if(success!=null)success.run();}});}
            catch(Exception e){main.post(()->{refreshCurrent(item.id);Toast.makeText(this,"Операция не завершена: "+e.getMessage(),Toast.LENGTH_LONG).show();});}},"download-mutation").start();
    }
    private DownloadArchiveStore.Entry deletionEntry(DownloadsRepository.Item item){
        DownloadArchiveStore.Entry e=new DownloadArchiveStore.Entry();e.id=item.id;e.type=item.type;e.source=item.source;e.bookUri=item.bookUri;e.sourceTitle=item.sourceTitle.isEmpty()?item.title:item.sourceTitle;return e;
    }
    private void eraseAudio(DownloadsRepository.Item item,boolean files){
        if(item!=null&&item.previewOnly){resolvePreview(item,checked->eraseAudio(checked, files));return;}
        runMutation(item,()->{DownloadsRepository.Item latest=DownloadsRepository.loadOne(this,item.id);if(latest==null||latest.job==null)throw new java.io.IOException("Задание не найдено");
            if(files)DownloadArchiveDelete.delete(this,deletionEntry(latest));else BookImportManager.remove(this,latest.job,false);
            DownloadArchiveStore.removedFiles(this,item.id);},null);
    }
    private void openFolder(DownloadsRepository.Item item){
        if(item!=null&&item.previewOnly){resolvePreview(item,checked->openFolder(checked));return;}
        if(DownloadsRepository.EDGE.equals(item.type)){
            startActivity(new Intent(this,EdgeFileExplorerActivity.class).putExtra("edge_uri",item.bookUri).putExtra("edge_title",item.title));return;
        }
        if(item.folder==null||!item.folder.isDirectory()){Toast.makeText(this,"Папка аудио пока не создана",Toast.LENGTH_SHORT).show();return;}
        startActivity(new Intent(this,EdgeFileExplorerActivity.class).putExtra("book_folder",item.folder.getAbsolutePath()));
    }
    private void eraseEdge(DownloadsRepository.Item item,boolean files){
        if(item!=null&&item.previewOnly){resolvePreview(item,checked->eraseEdge(checked, files));return;}
        runMutation(item,()->{if(files)DownloadArchiveDelete.delete(this,deletionEntry(item));else DownloadsRepository.hideEdge(this,item.bookUri);
            DownloadArchiveStore.removedFiles(this,item.id);},null);
    }
    private void confirmDelete(DownloadsRepository.Item item,boolean files){
        if(item!=null&&item.previewOnly){resolvePreview(item,checked->confirmDelete(checked, files));return;}
        String what=files?"Удалить загрузку и файлы?":"Убрать задание из списка?";
        new SwipeDialogs.Builder(this).setTitle(what)
            .setMessage(files?"Аудиофайлы будут удалены. Для Edge исходная текстовая книга останется в библиотеке.":"Скачанные файлы сохранятся на устройстве.")
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Удалить",(d,w)->{
                if(DownloadsRepository.EDGE.equals(item.type))eraseEdge(item,files);else eraseAudio(item,files);
            }).show();
    }
    private void linkCommand(DownloadsRepository.Item item,String command){
        if(item!=null&&item.previewOnly){resolvePreview(item,checked->linkCommand(checked, command));return;}
        Intent i=new Intent(this,DirectLinkDownloadService.class).setAction(command).putExtra(DirectLinkDownloadService.EXTRA_ID,item.link.id);
        try{if(Build.VERSION.SDK_INT>=26&&DirectLinkDownloadService.START.equals(command))startForegroundService(i);else startService(i);}
        catch(Exception ex){Toast.makeText(this,"Ошибка: "+ex.getMessage(),Toast.LENGTH_LONG).show();}
        main.postDelayed(()->refreshCurrent(item.id),300);
    }
    private void deleteLink(DownloadsRepository.Item item,boolean files){
        if(item!=null&&item.previewOnly){resolvePreview(item,checked->deleteLink(checked, files));return;}
        runMutation(item,()->{if(files)DownloadArchiveDelete.delete(this,deletionEntry(item));else LinkDownloadStore.remove(this,item.id.replaceFirst("^link:",""));
            DownloadArchiveStore.removedFiles(this,item.id);},null);
    }
    /** Explicitly confirmed cleanup of completed download jobs, never original book sources. */
    private void confirmDeleteAllDownloads(){
        new SwipeDialogs.Builder(this).setTitle("Удалить скачанные файлы?")
            .setMessage("Связанные активные загрузки будут остановлены, скачанные файлы и записи удалены. Исходные текстовые книги Edge TTS и общая статистика сохранятся.")
            .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->deleteAllDownloads()).show();
    }
    private void deleteAllDownloads(){
        new Thread(()->{
            int deleted=0,failed=0;String lastError="";
            for(DownloadsRepository.Item item:DownloadsRepository.load(getApplicationContext(),null)){
                if(DownloadArchiveStore.hiddenIds(this).contains(item.id))continue;
                try{DownloadOperationCoordinator.run(this,item,()->{DownloadArchiveDelete.delete(this,deletionEntry(item));DownloadArchiveStore.removedFiles(this,item.id);});deleted++;}
                catch(Exception e){failed++;lastError=e.getMessage();}
            }
            final String message="Удалено загрузок: "+deleted+" · ошибок: "+failed+(lastError.isEmpty()?"":" · "+lastError);
            main.post(()->{refresh();Toast.makeText(this,message,Toast.LENGTH_LONG).show();});
        },"download-bulk-cleanup").start();
    }
    private void exportMangaChapter(String slug){
        ArrayList<MangaLibStorage.Job> complete=new ArrayList<>();
        for(MangaLibStorage.Job job:MangaLibStorage.jobs(this)){
            if(slug.equals(job.slug)&&"complete".equals(job.status)
                &&job.file!=null&&MangaLibStorage.exists(this,job.file))complete.add(job);
        }
        if(complete.isEmpty()){
            Toast.makeText(this,"Скачанных глав для экспорта пока нет",Toast.LENGTH_SHORT).show();return;
        }
        complete.sort((a,b)->{
            int vol=compareMangaNumber(a.volume,b.volume);
            return vol==0?compareMangaNumber(a.number,b.number):vol;
        });
        String[] titles=new String[complete.size()];
        for(int i=0;i<complete.size();i++){
            MangaLibStorage.Job job=complete.get(i);
            titles[i]="Том "+job.volume+" · Глава "+job.number+" — "+job.chapter;
        }
        new SwipeDialogs.Builder(this).setTitle("Экспорт CBZ · выберите главу")
            .setItems(titles,(dialog,index)->{
                String location=complete.get(index).file;
                String name=MangaLibStorage.isUri(location)?"Глава "+complete.get(index).number+".cbz":new File(location).getName();
                getSharedPreferences("reader",0).edit()
                    .putString("mangalib_export_pending",location).apply();
                Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT);
                save.addCategory(Intent.CATEGORY_OPENABLE);save.setType("application/zip");
                save.putExtra(Intent.EXTRA_TITLE,name);
                startActivityForResult(save,12520);
            }).setNegativeButton("Отмена",null).show();
    }
    private static int compareMangaNumber(String a,String b){
        try{return Double.compare(Double.parseDouble(a),Double.parseDouble(b));}
        catch(Exception ignored){return a.compareToIgnoreCase(b);}
    }
    private void confirmBulkTransfer(){
        new SwipeDialogs.Builder(this).setTitle("Массовый перенос книг")
            .setMessage("Переместить все неактивные загрузки MangaLib и RanobeLIB, " +
                "а также готовые аудиокниги и текстовые файлы, принадлежащие приложению. " +
                "Каждый файл сверяется по SHA-256. Активные задания будут пропущены. " +
                "Рабочие кэши Edge TTS и импортированные пользовательские оригиналы останутся без изменений.")
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Выбрать папку",(d,w)->{
                Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                startActivityForResult(intent,BULK_TRANSFER_REQUEST);
            }).show();
    }
    private void transferDialog(DownloadsRepository.Item item){
        if(item!=null&&item.previewOnly){resolvePreview(item,checked->transferDialog(checked));return;}
        
        new SwipeDialogs.Builder(this).setTitle("Перенести файлы")
            .setMessage("Выберите папку назначения. Каждый файл проверяется по SHA-256. " +
                "Для RanobeLIB, MangaLib, аудиокниг и ссылок обновляются пути, " +
                "после чего принадлежащие приложению оригиналы удаляются. " +
                "Edge TTS пока сохраняет рабочую озвучку для подсветки текста. " +
                "Чужие файлы не удаляются; файлы с другими контрольными суммами не перезаписываются.")
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Выбрать папку",(d,w)->{
                pendingTransfer=item;
                Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                startActivityForResult(intent,TRANSFER_REQUEST);
            }).show();
    }
    private void showMangaFolder(String slug){
        java.io.File folder=new java.io.File(MangaLibStorage.root(this),slug);
        // App-private Android/data cannot be opened by arbitrary file managers.
        java.util.ArrayList<MangaLibStorage.Job> jobs=MangaLibStorage.seriesJobs(this,slug);
        if(jobs.isEmpty()){Toast.makeText(this,"Папка не содержит скачанных глав",Toast.LENGTH_SHORT).show();return;}
        String[] files=new String[jobs.size()];
        for(int i=0;i<jobs.size();i++){
            MangaLibStorage.Job job=jobs.get(i);
            String filename=MangaLibStorage.isUri(job.file)?"Глава "+job.number+".cbz":new File(job.file).getName();
            files[i]="Том "+job.volume+" / "+filename+" · "+(job.bytes/1024)+" КБ";
        }
        new SwipeDialogs.Builder(this).setTitle("Открыть папку · "+folder.getName())
            .setItems(files,(d,i)->exportMangaChapter(slug))
            .setNeutralButton("Путь к папке",(d,w)->new SwipeDialogs.Builder(this)
                .setTitle("Папка файлов")
                .setMessage(MangaLibStorage.externalDir(this,slug).isEmpty()
                    ? folder.getAbsolutePath()+"\n\nИспользуйте экспорт CBZ или «Перенести файлы».":
                    "Сохранено во внешней папке: "+MangaLibStorage.externalDir(this,slug))
                .setPositiveButton("Закрыть",null).show())
            .setNegativeButton("Закрыть",null).show();
    }
    private void chooseMangaFilesToDelete(DownloadsRepository.Item item){
        if(item!=null&&item.previewOnly){resolvePreview(item,checked->chooseMangaFilesToDelete(checked));return;}
        
        java.util.ArrayList<MangaLibStorage.Job> jobs=MangaLibStorage.seriesJobs(this,item.source);
        if(jobs.isEmpty()){Toast.makeText(this,"Нет скачанных CBZ",Toast.LENGTH_SHORT).show();return;}
        String[] titles=new String[jobs.size()];boolean[] checked=new boolean[jobs.size()];
        for(int i=0;i<jobs.size();i++){MangaLibStorage.Job j=jobs.get(i);titles[i]="Том "+j.volume+" · "+j.chapter;}
        new SwipeDialogs.Builder(this).setTitle("Удалить скачанные файлы")
            .setMultiChoiceItems(titles,checked,(d,i,v)->checked[i]=v)
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Далее",(d,w)->{
                int count=0;for(boolean selected:checked)if(selected)count++;
                if(count==0){Toast.makeText(this,"Выберите тома",Toast.LENGTH_SHORT).show();return;}
                new SwipeDialogs.Builder(this).setTitle("Подтвердить удаление")
                    .setMessage("Будут удалены "+count+" скачанных CBZ. Действие нельзя отменить. Остальные тома и их прогресс останутся.")
                    .setNegativeButton("Отмена",null)
                    .setPositiveButton("Удалить",(dialog,which)->{
                        runMutation(item,()->{
                            int removed=0;
                            for(int i=0;i<jobs.size();i++)if(checked[i]){
                                MangaLibStorage.Job job=MangaLibStorage.find(getApplicationContext(),jobs.get(i).id());
                                if(job==null)continue;
                                boolean removedFile=false;
                                try{
                                    if(MangaLibStorage.isUri(job.file)){
                                        androidx.documentfile.provider.DocumentFile doc=androidx.documentfile.provider.DocumentFile.fromSingleUri(
                                            getApplicationContext(),Uri.parse(job.file));
                                        removedFile=doc!=null&&doc.isFile()&&doc.delete();
                                    }else{
                                        File file=new File(job.file);removedFile=file.isFile()&&file.delete();
                                    }
                                }catch(Exception ignored){}
                                if(!removedFile)continue;
                                job.file="";job.done=0;job.bytes=0;job.status="cancelled";MangaLibStorage.put(getApplicationContext(),job);removed++;
                            }
                            ComicCovers.invalidate(getApplicationContext(),MangaLibStorage.comicUri(item.source));
                            File previousCover=MangaDownloadCover.file(getApplicationContext(),item.source);
                            CoverImageLoader.invalidateLocal(previousCover.toURI().toString());
                            MangaDownloadCover.invalidate(getApplicationContext(),item.source);
                            java.util.ArrayList<MangaLibStorage.Job> remaining=MangaLibStorage.seriesJobs(getApplicationContext(),item.source);
                            if(!remaining.isEmpty())MangaDownloadCover.ensure(getApplicationContext(),remaining.get(0));
                            final int deleted=removed;
                            main.post(()->{Toast.makeText(this,"Удалено CBZ: "+deleted,Toast.LENGTH_SHORT).show();refreshCurrent(item.id);});
                        },null);
                    }).show();
            }).show();
    }
    private void renameDownload(DownloadsRepository.Item item){
        if(item!=null&&item.previewOnly){resolvePreview(item,checked->renameDownload(checked));return;}
        BookRenameDialog.show(this,item.title,newName->{
            if(!BookTitleStore.renameDownload(this,item.id,item.type,item.bookUri,item.source,newName))return false;
            item.title=newName;
            for(DownloadsRepository.Item entry:lastAll)if(item.id.equals(entry.id))entry.title=newName;
            notifyRow(item.id,null);
            // A disk scan will restore stable job identities and reapply aliases.
            refreshCurrent(item.id);return true;
        });
    }
    private void resolvePreview(DownloadsRepository.Item item,java.util.function.Consumer<DownloadsRepository.Item> callback){
        if(item==null)return;
        if(!item.previewOnly){callback.accept(item);return;}
        final String selectedId=item.id;
        if(selectionCheck.isShutdown())return;
        selectionCheck.execute(()->{
            DownloadsRepository.Item verified=null;String error="";
            try{
                verified=DownloadsRepository.loadOne(getApplicationContext(),selectedId);
                if(verified==null)error="Задание не найдено в хранилище";
            }catch(Exception ex){error=ex.getMessage()==null?ex.getClass().getSimpleName():ex.getMessage();}
            final DownloadsRepository.Item result=verified;
            final String failure=error;
            main.post(()->{
                if(!visible||isFinishing()||isDestroyed())return;
                if(result==null){
                    new SwipeDialogs.Builder(this).setTitle("Загрузка недоступна")
                        .setMessage(failure+". Повторите проверку или откройте книгу напрямую.")
                        .setNegativeButton("Закрыть",null)
                        .setPositiveButton("Повторить",(d,w)->resolvePreview(item,callback)).show();
                    diskScannedAt=0;return;
                }
                for(int i=0;i<lastAll.size();i++)if(selectedId.equals(lastAll.get(i).id))lastAll.set(i,result);
                sharedSnapshot=new ArrayList<>(lastAll);
                showCachedFilter();callback.accept(result);
            });
        });
    }
    /** Do not call SAF or disk metadata checks while constructing an overflow menu. */
    private void openNovelIfAvailable(DownloadsRepository.Item item){
        if(selectionCheck.isShutdown())return;
        selectionCheck.execute(()->{
            boolean available=false;String uri=item.bookUri;
            try{
                if(DownloadsRepository.RANOBES.equals(item.type)){
                    available=RanobesStorage.hasBook(getApplicationContext(),item.source);
                    uri=RanobesStorage.bookUri(getApplicationContext(),item.source);
                }else if(DownloadsRepository.RANOBE.equals(item.type)){
                    available=RanobeLibStorage.stored(getApplicationContext(),
                        item.bookUri.startsWith("file:")?
                        new File(Uri.parse(item.bookUri).getPath()).getAbsolutePath():item.bookUri);
                }
            }catch(Exception ignored){}
            final String bookUri=uri;final boolean found=available;
            main.post(()->{
                if(isFinishing()||isDestroyed())return;
                if(!found)Toast.makeText(this,"Готовый HTML не найден",Toast.LENGTH_SHORT).show();
                else startActivity(new Intent(this,ReaderActivity.class).putExtra("book_uri",bookUri));
            });
        });
    }
    private void showCardMenu(PopupMenu popup,View anchor){
        if(anchor.getWindowToken()==null)return;
        if(cardMenu!=null)cardMenu.dismiss();
        cardMenu=popup;
        popup.setOnDismissListener(closed->{
            if(cardMenu!=closed)return;
            cardMenu=null;
            if(deferredRows){deferredRows=false;showCachedFilter();}
        });
        popup.show();
    }
    /** The anchor is stable, but a long-open menu can have stale command labels.
     * Re-read the authoritative job off main before acting. */
    private void withLatestMenuItem(DownloadsRepository.Item shown,java.util.function.Consumer<DownloadsRepository.Item> action){
        if(selectionCheck.isShutdown())return;
        selectionCheck.execute(()->{
            DownloadsRepository.Item fresh=null;
            try{fresh=DownloadsRepository.loadExisting(getApplicationContext(),shown.id);}
            catch(Exception e){ReaderDiagnosticLog.event("DOWNLOADS","MENU_LOOKUP_FAILED "+e.getClass().getSimpleName());}
            final DownloadsRepository.Item current=fresh;
            main.post(()->{
                if(!visible||isFinishing()||isDestroyed())return;
                if(current==null||DownloadArchiveStore.hiddenIds(this).contains(shown.id)){Toast.makeText(this,"Загрузка больше недоступна",Toast.LENGTH_SHORT).show();refreshCurrent(shown.id);return;}
                action.accept(current);
            });
        });
    }
    private void menu(View anchor,DownloadsRepository.Item item){
        if(DownloadsRepository.TRANSLATION.equals(item.type)){
            PopupMenu popup=new PalettePopupMenu(this,anchor).downloadIcons();
            popup.getMenu().add("Управление главами").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{open(current);});return true;});
            popup.getMenu().add(item.running?"Пауза":"Продолжить").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{if(current.running!=item.running||current.ready!=item.ready){Toast.makeText(this,"Состояние загрузки изменилось",Toast.LENGTH_SHORT).show();return;}if(current.running)TranslationDownloadWorker.pause(this,current.source);else TranslationDownloadWorker.start(this,current.source);refreshCurrent(current.id);});return true;});
            popup.getMenu().add("Открыть перевод").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{if(!current.bookUri.isEmpty())startActivity(new Intent(this,ReaderActivity.class).putExtra("book_uri",current.bookUri));else open(current);});return true;});
            popup.getMenu().add("Открыть оригинал").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{startActivity(new Intent(this,ReaderActivity.class).putExtra("book_uri",current.source));});return true;});
            popup.getMenu().add("Пересобрать единую книгу").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{
                runMutation(current,()->{TranslationDownloadStore.rebuildFromSource(getApplicationContext(),current.source);},null);});return true;});
            popup.getMenu().add("Удалить задание (сохранить перевод)").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{
                new SwipeDialogs.Builder(this).setTitle("Убрать задание перевода?")
                    .setMessage("Готовые переводы останутся в библиотеке.")
                    .setNegativeButton("Отмена",null).setPositiveButton("Убрать",(d,w)->runMutation(current,()->{
                        TranslationDownloadWorker.pause(getApplicationContext(),current.source);
                        TranslationDownloadStore.forget(getApplicationContext(),current.source,false);
                    },null)).show();});return true;});
            popup.getMenu().add("Удалить задание и все переводы").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{
                new SwipeDialogs.Builder(this).setTitle("Удалить все переводы?")
                    .setMessage("Исходное произведение не будет затронуто.")
                    .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->runMutation(current,()->{
                        TranslationDownloadWorker.pause(getApplicationContext(),current.source);
                        TranslationDownloadStore.forget(getApplicationContext(),current.source,true);
                    },null)).show();});return true;});
            showCardMenu(popup,anchor);return;
        }

        if(DownloadsRepository.WIFI.equals(item.type)){
            PopupMenu popup=new PalettePopupMenu(this,anchor).downloadIcons();
            popup.getMenu().add("Подробнее").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{wifiDetails(current);});return true;});
            if(item.running){
                popup.getMenu().add("В архив").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{archive(current);});return true;});
                popup.getMenu().add("Убрать из списка").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{wifiRemove(current);});return true;});
                popup.getMenu().add("Удалить скачанные файлы").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{wifiDelete(current);});return true;});
                if("Импорт в библиотеку".equals(item.status))popup.getMenu().add("Сохранение файла…").setEnabled(false);
                else popup.getMenu().add("Отменить передачу").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{if(!WebTransferService.cancelTransfer(this,current.id))Toast.makeText(this,"Передача уже завершена",Toast.LENGTH_SHORT).show();refreshCurrent(current.id);});return true;});
            }else{
                if(item.ready){
                    popup.getMenu().add("Переименовать").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{renameDownload(current);});return true;});
                    popup.getMenu().add("В архив").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{archive(current);});return true;});
                    popup.getMenu().add("Путь к файлам").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{wifiPath(current);});return true;});
                    popup.getMenu().add("Открыть файлы").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{wifiFiles(current);});return true;});
                    popup.getMenu().add("Перенести файлы").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{transferDialog(current);});return true;});
                }
                popup.getMenu().add("Убрать из списка").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{wifiRemove(current);});return true;});
                popup.getMenu().add("Удалить скачанные файлы").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{wifiDelete(current);});return true;});
            }
            popup.getMenu().add("Wi-Fi облако").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{startActivity(new Intent(this,WebTransferActivity.class));});return true;});
            showCardMenu(popup,anchor);return;
        }

        if(DownloadsRepository.RANOBES.equals(item.type)){
            PopupMenu popup=new PalettePopupMenu(this,anchor).downloadIcons();
            popup.getMenu().add("Переименовать").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{renameDownload(current);});return true;});
            popup.getMenu().add("В архив").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{archive(current);});return true;});
            popup.getMenu().add("Мета, файлы и обложка").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{open(current);});return true;});
            popup.getMenu().add("Тома и главы").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{startActivity(new Intent(this,RanobesBookActivity.class).putExtra("ranobes_id",current.source));});return true;});
            popup.getMenu().add("Читать HTML").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{openNovelIfAvailable(current);});return true;});
            if(!item.ready){
                popup.getMenu().add(item.running?"Пауза":"Продолжить / повторить ошибки").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{if(current.running!=item.running||current.ready!=item.ready){Toast.makeText(this,"Состояние загрузки изменилось",Toast.LENGTH_SHORT).show();return;}
                    if(current.running)RanobesQueue.pause(this,current.source);else RanobesQueue.resume(this,current.source);
                    refreshCurrent(current.id);});return true;});
                popup.getMenu().add("Отменить очередь").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{RanobesQueue.cancel(this,current.source);refreshCurrent(current.id);});return true;});
            }
            popup.getMenu().add("Убрать из списка").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{confirmSeriesRemoval(current,false);});return true;});
            popup.getMenu().add("Удалить скачанные файлы").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{confirmSeriesRemoval(current,true);});return true;});
            popup.getMenu().add("Выбрать папку ранобэ").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{DownloadFolderPicker.choose(this,DownloadFolderPicker.RANOBE_REQUEST,DownloadFolderPicker.RANOBE);});return true;});
            showCardMenu(popup,anchor);return;
        }
        if(DownloadsRepository.RANOBE.equals(item.type)){
            PopupMenu popup=new PalettePopupMenu(this,anchor).downloadIcons();
            popup.getMenu().add("Переименовать").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{renameDownload(current);});return true;});
            popup.getMenu().add("В архив").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{archive(current);});return true;});
            popup.getMenu().add("Тома и главы").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{open(current);});return true;});
            popup.getMenu().add("Читать HTML").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{openNovelIfAvailable(current);});return true;});
            popup.getMenu().add(item.running?"Пауза":"Продолжить / повторить ошибки").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{if(current.running!=item.running||current.ready!=item.ready){Toast.makeText(this,"Состояние загрузки изменилось",Toast.LENGTH_SHORT).show();return;}
                if(current.running)RanobeLibQueue.pause(this,current.source);
                else RanobeLibQueue.resume(this,current.source);
                refreshCurrent(current.id);});return true;});
            if(!item.ready)popup.getMenu().add("Отменить очередь").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{
                RanobeLibQueue.cancel(this,current.source);refreshCurrent(current.id);});return true;});
            popup.getMenu().add("Перенести файлы в папку")
                .setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{transferDialog(current);});return true;});
            popup.getMenu().add("Убрать из списка").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{confirmSeriesRemoval(current,false);});return true;});
            popup.getMenu().add("Удалить скачанную книгу и задания").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{
                new SwipeDialogs.Builder(this).setTitle("Удалить книгу RanobeLIB?")
                    .setMessage("HTML, главы и обложка этой книги будут удалены. Остальные произведения не затрагиваются.")
                    .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{
                        runMutation(current,()->{RanobeLibStorage.deleteSeries(getApplicationContext(),current.source);DownloadArchiveStore.removedFiles(this,current.id);},null);
                    }).show();});return true;});
            showCardMenu(popup,anchor);return;
        }
        if(DownloadsRepository.MANGA.equals(item.type)){
            PopupMenu p=new PalettePopupMenu(this,anchor).downloadIcons();
            p.getMenu().add("Переименовать").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{renameDownload(current);});return true;});
            p.getMenu().add(0,81,0,"В архив").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{archive(current);});return true;});
            p.getMenu().add(0,1,0,"Главы и загрузка").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{openMangaChapters(current);});return true;});
            p.getMenu().add(0,4,1,"Найти другие главы").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{
                startActivity(new Intent(this,MangaLibSearchActivity.class)
                    .putExtra("mangalib_query",current.source));});return true;});
            if(!item.ready)p.getMenu().add(0,5,2,item.running?"Пауза загрузки манги":"Продолжить загрузку манги")
                .setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{if(current.running!=item.running||current.ready!=item.ready){Toast.makeText(this,"Состояние загрузки изменилось",Toast.LENGTH_SHORT).show();return;}
                    if(current.running)MangaLibQueue.pause(this,current.source);
                    else MangaLibQueue.resume(this,current.source);
                    refreshCurrent(current.id);});return true;});
            // A series contains multiple CBZ files; choose the chapter to export.
            // Also available when only some chapters have completed.
            p.getMenu().add(0,3,3,"Экспортировать CBZ главы").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{
                exportMangaChapter(current.source);});return true;});
            if(!item.ready)p.getMenu().add(0,2,4,"Отменить очередь этой манги").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{
                // Do not cancel the global serial WorkManager queue: other manga
                // may have pending chapters. Workers consult the persisted job state.
                MangaLibQueue.cancelSeries(this,current.source);
                refreshCurrent(current.id);});return true;});
            p.getMenu().add(0,32,6,"Открыть папку").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{showMangaFolder(current.source);});return true;});
            p.getMenu().add("Убрать из списка").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{confirmSeriesRemoval(current,false);});return true;});
            p.getMenu().add(0,33,7,"Удалить скачанные файлы").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{chooseMangaFilesToDelete(current);});return true;});
            p.getMenu().add(0,31,5,"Перенести файлы").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{transferDialog(current);});return true;});
            showCardMenu(p,anchor);return;
        }
        if(DownloadsRepository.LINK.equals(item.type)){
            PopupMenu p=new PalettePopupMenu(this,anchor).downloadIcons();
            p.getMenu().add(0,77,0,"Переименовать");
            p.getMenu().add(0,81,0,"В архив");
            p.getMenu().add(0,1,0,"Список файлов");p.getMenu().add(0,2,1,"Добавить MP3 в библиотеку");
            if(!item.ready)p.getMenu().add(0,3,2,"Продолжить загрузку");
            p.getMenu().add(0,4,3,"Удалить из библиотеки/аудиотеки");p.getMenu().add(0,5,4,"Удалить скачанные файлы");
            p.getMenu().add(0,31,5,"Перенести файлы");
            p.setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{switch(m.getItemId()){
                case 77:renameDownload(current);break;
                case 81:archive(current);break;
                case 1:open(current);break;
                case 2:resolvePreview(current,verified->{if(verified.link!=null)LinkDownloadStore.addToLibrary(this,verified.link);
                    Toast.makeText(this,"Добавлено в библиотеку",Toast.LENGTH_SHORT).show();});break;
                case 3:linkCommand(current,DirectLinkDownloadService.START);break;
                case 31:transferDialog(current);break;
                case 41:EdgeFolderPicker.show(this);break;
                case 4:case 5:final boolean erase=m.getItemId()==5;new SwipeDialogs.Builder(this).setTitle(erase?"Удалить загруженные MP3?":"Убрать задание из списка?")
                    .setMessage(erase?"Будут удалены файлы этого задания в выбранной папке.":"Файлы останутся на устройстве.")
                    .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->deleteLink(current,erase)).show();break;
            }});return true;});showCardMenu(p,anchor);return;
        }
        PopupMenu popup=new PalettePopupMenu(this,anchor).downloadIcons();
        popup.getMenu().add(0,77,0,"Переименовать");
        popup.getMenu().add(0,81,0,"В архив");
        if(DownloadsRepository.EDGE.equals(item.type)){
            popup.getMenu().add(0,1,0,"Главы и загрузка");
            popup.getMenu().add(0,9,1,"Слушать");
            popup.getMenu().add(0,42,2,"Перенести готовые аудиоглавы едиными файлами в аудиотеку");
            if(item.fullJob!=null&&!item.ready)
                popup.getMenu().add(0,8,1,item.running?"Пауза полной подготовки":"Продолжить полную подготовку");
        }else{
            popup.getMenu().add(0,1,0,item.ready?"Слушать":"Подробнее / главы");
            if(!item.ready)popup.getMenu().add(0,5,1,item.running?"Приостановить":"Продолжить загрузку");
        }
        if(DownloadsRepository.EDGE.equals(item.type))
            popup.getMenu().add(0,41,2,"Путь к файлам");
        popup.getMenu().add(0,3,2,"Открыть файлы");
        popup.getMenu().add(0,6,3,"Убрать из списка");
        popup.getMenu().add(0,4,4,"Удалить скачанные файлы");
        popup.getMenu().add(0,31,5,"Перенести файлы");
        popup.setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{if((m.getItemId()==5||m.getItemId()==8)&&(current.running!=item.running||current.ready!=item.ready)){Toast.makeText(this,"Состояние загрузки изменилось",Toast.LENGTH_SHORT).show();return;}
            switch(m.getItemId()){
                case 77:renameDownload(current);break;
                case 81:archive(current);break;
                case 1:open(current);break;
                case 3:openFolder(current);break;
                case 4:confirmDelete(current,true);break;
                case 5:send(current,current.running?DownloadWorker.PAUSE:DownloadWorker.START);break;
                case 6:confirmDelete(current,false);break;
                case 8:fullCommand(current,current.running);break;
                case 9:listenEdge(current);break;
                case 31:transferDialog(current);break;
                case 41:EdgeFolderPicker.show(this);break;
                case 42:transferEdgeAudiobook(current);break;
            }});return true;});showCardMenu(popup,anchor);
    }
    private void transferEdgeAudiobook(DownloadsRepository.Item item){
        if(item!=null&&item.previewOnly){resolvePreview(item,checked->transferEdgeAudiobook(checked));return;}
        if(!DownloadsRepository.EDGE.equals(item.type))return;
        // Query the already committed SAF indices off the main thread, only for this action.
        new Thread(()->{
            final int count=EdgeChapterArchive.exportableCount(getApplicationContext(),item.bookUri,item.title);
            ArrayList<String> toc=EdgeTocSnapshot.load(getApplicationContext(),item.bookUri);
            final int total=toc==null||toc.isEmpty()?count:toc.size();
            runOnUiThread(()->{
                if(isFinishing())return;
                if(count==0){Toast.makeText(this,"Пока нет полностью сохранённых глав",Toast.LENGTH_LONG).show();return;}
                new SwipeDialogs.Builder(this).setTitle("Экспорт глав в аудиотеку")
                    .setMessage("Готово "+count+" из "+total+" глав. " +
                        "Каждая готовая глава станет отдельным MP3 внутри папки книги. " +
                        "Одна общая обложка cover; WordBoundary остаётся в Edge TTS.")
                    .setNegativeButton("Отмена",null)
                    .setPositiveButton(count<total?"Экспортировать готовые главы":"Выбрать папку",(d,w)->{
                        pendingEdgeAudiobook=item;
                        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                        startActivityForResult(intent,EDGE_AUDIOBOOK_REQUEST);
                    }).show();
            });
        },"edge-export-count").start();
    }
    private void confirmSeriesRemoval(DownloadsRepository.Item item,boolean files){
        new SwipeDialogs.Builder(this).setTitle(files?"Удалить скачанные файлы?":"Убрать из списка?")
            .setMessage(files?"Загрузка будет остановлена, принадлежащие ей файлы удалены.":"Загрузка будет остановлена, файлы останутся.")
            .setNegativeButton("Отмена",null).setPositiveButton(files?"Удалить":"Убрать",(d,w)->runMutation(item,()->{
                if(files)DownloadArchiveDelete.delete(this,deletionEntry(item));DownloadArchiveStore.removedFiles(this,item.id);
            },null)).show();
    }
    private void archive(DownloadsRepository.Item item){
        if(item.previewOnly){resolvePreview(item,this::archive);return;}
        Runnable action=()->runMutation(item,()->{
            DownloadsRepository.Item latest;
            if(DownloadsRepository.EDGE.equals(item.type)&&WebPageImporter.temporary(this,item.bookUri)&&!item.ready){
                String saved=WebPageImporter.saveLocal(this,item.bookUri,item.title);
                latest=DownloadsRepository.webMutation(this,saved);latest.title=item.title;latest.sourceTitle=item.sourceTitle;latest.description=item.description;latest.ready=item.ready;
                DownloadArchiveStore.removedFiles(this,item.id);
            }else latest=DownloadsRepository.loadOne(this,item.id);
            if(latest==null)throw new java.io.IOException("Задание не найдено");
            latest.running=false;latest.paused=true;
            if(!DownloadArchiveStore.archive(getApplicationContext(),latest))throw new java.io.IOException("Не удалось сохранить запись архива");
        },()->{archiveRevision++;revealedSwipeId="";showCachedFilter();Toast.makeText(this,"Перемещено в архив · файлы сохранены",Toast.LENGTH_SHORT).show();});
        if(!item.ready)new SwipeDialogs.Builder(this).setTitle("Архивировать незавершённую загрузку?")
            .setMessage("Связанные процессы будут остановлены. Скачанные файлы сохранятся."+(DownloadsRepository.EDGE.equals(item.type)&&WebPageImporter.temporary(this,item.bookUri)?" Временная веб-страница будет сохранена локально для восстановления.":""))
            .setNegativeButton("Отмена",null).setPositiveButton("В архив",(d,w)->action.run()).show();
        else action.run();
    }
    /** Open the archive actions with a RIGHT swipe, without ItemTouchHelper's
     * swipe-to-dismiss pending-cleanup state (which intercepted button clicks).
     * Vertical RecyclerView scrolling and child clicks remain native.
     */
    private void attachArchiveSwipe(){
        final int slop=ViewConfiguration.get(this).getScaledTouchSlop();
        list.addOnItemTouchListener(new RecyclerView.OnItemTouchListener(){
            private RecyclerView.ViewHolder candidate;
            private View foreground,actions;
            private float downX,downY,initialOffset;
            private boolean dragging;
            private String candidateId="";
            @Override public boolean onInterceptTouchEvent(RecyclerView rv,MotionEvent e){
                int action=e.getActionMasked();
                if(action==MotionEvent.ACTION_DOWN){
                    candidate=null;foreground=null;actions=null;dragging=false;
                    downX=e.getX();downY=e.getY();
                    View row=rv.findChildViewUnder(downX,downY);
                    if(row==null)return false;
                    RecyclerView.ViewHolder holder=rv.getChildViewHolder(row);
                    int pos=holder.getBindingAdapterPosition();
                    if(pos<0||pos>=rows.size()||rows.get(pos).item==null)return false;
                    
                    LinearLayout itemRoot=(LinearLayout)holder.itemView;
                    if(itemRoot.getChildCount()==0||!(itemRoot.getChildAt(0) instanceof FrameLayout))return false;
                    FrameLayout frame=(FrameLayout)itemRoot.getChildAt(0);
                    if(frame.getChildCount()<2)return false;
                    candidate=holder;candidateId=rows.get(pos).item.id;actions=frame.getChildAt(0);foreground=frame.getChildAt(1);
                    initialOffset=foreground.getTranslationX();
                    return false;
                }
                if(action==MotionEvent.ACTION_MOVE&&candidate!=null){
                    float dx=e.getX()-downX,dy=e.getY()-downY;
                    if(Math.abs(dy)>slop&&Math.abs(dy)>=Math.abs(dx)){clearGesture();return false;}
                    int position=candidate.getBindingAdapterPosition();
                    if(position<0||position>=rows.size()||!candidateId.equals(rowId(rows.get(position)))){clearGesture();return false;}
                    // A closed card opens to the right; an open card may close to the left.
                    if(ArchiveSwipeMath.horizontal(dx,dy,slop,initialOffset)){
                        dragging=true;
                        actions.setVisibility(View.VISIBLE);
                        float width=Math.max(dp(1),actions.getWidth());
                        foreground.setTranslationX(ArchiveSwipeMath.offset(initialOffset,dx,width));
                        rv.getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    }
                }
                if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)
                    clearGesture();
                return false;
            }
            @Override public void onTouchEvent(RecyclerView rv,MotionEvent e){
                if(!dragging||candidate==null||foreground==null)return;
                int action=e.getActionMasked();
                int pos=candidate.getBindingAdapterPosition();
                if(pos<0||pos>=rows.size()||!candidateId.equals(rowId(rows.get(pos)))){clearGesture();return;}
                float limit=Math.max(dp(1),actions.getWidth());
                if(action==MotionEvent.ACTION_MOVE){
                    float offset=ArchiveSwipeMath.offset(initialOffset,e.getX()-downX,limit);
                    foreground.setTranslationX(offset);
                }else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
                    DownloadsRepository.Item item=rows.get(pos).item;
                    boolean open=action==MotionEvent.ACTION_CANCEL?initialOffset>0:ArchiveSwipeMath.reveal(foreground.getTranslationX(),limit,true);
                    String old=revealedSwipeId;
                    revealedSwipeId=open?item.id:"";
                    foreground.animate().translationX(open?limit:0f).setDuration(140L).start();
                    if(!open)actions.setVisibility(View.INVISIBLE);
                    if(!old.isEmpty()&&!old.equals(revealedSwipeId)){
                        for(int i=0;i<rows.size();i++){
                            if(rows.get(i).item!=null&&old.equals(rows.get(i).item.id)){
                                if(i!=pos)notifyRow(old,null);
                                break;
                            }
                        }
                    }
                    clearGesture();
                }
            }
            @Override public void onRequestDisallowInterceptTouchEvent(boolean disallow){}
            private void clearGesture(){candidate=null;candidateId="";foreground=null;actions=null;dragging=false;if(list.getParent()!=null)list.getParent().requestDisallowInterceptTouchEvent(false);}
        });
    }
    private final class JobsAdapter extends RecyclerView.Adapter<JobsAdapter.Holder>{
        @Override public long getItemId(int position){String id=rowId(rows.get(position));Long assigned=stableRowIds.get(id);if(assigned==null){assigned=nextRowId++;stableRowIds.put(id,assigned);}return assigned;}
        @Override public int getItemViewType(int p){return rows.get(p).item==null?0:1;}
        @Override public Holder onCreateViewHolder(android.view.ViewGroup parent,int type){
            LinearLayout root=new LinearLayout(DownloadActivity.this);root.setOrientation(LinearLayout.VERTICAL);
            root.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));return new Holder(root);
        }
        private String byline(DownloadsRepository.Item item){
            StringBuilder b=new StringBuilder();
            if(item.author!=null&&!item.author.isEmpty())b.append(item.author);
            if(item.narrator!=null&&!item.narrator.isEmpty()){
                if(b.length()>0)b.append(" · ");b.append("Читает: ").append(item.narrator);
            }
            if(item.format!=null&&!item.format.isEmpty()){
                if(b.length()>0)b.append(" · ");b.append(item.format);
            }
            return b.toString();
        }
        private void updateText(TextView view,String value){
            if(view!=null&&!value.contentEquals(view.getText()))view.setText(value);
        }
        private void updateFast(Holder h,DownloadsRepository.Item item){
            h.boundItem=item;
            updateText(h.titleText,item.title);
            if(h.bylineText!=null){String brief=byline(item);updateText(h.bylineText,brief);int visibility=brief.isEmpty()?View.GONE:View.VISIBLE;
                if(h.bylineText.getVisibility()!=visibility)h.bylineText.setVisibility(visibility);}
            if(h.coverImage!=null&&!item.cover.equals(h.boundCover)){
                h.boundCover=item.cover;
                CoverImageLoader.show(h.coverImage,item.cover,DownloadsRepository.EDGE.equals(item.type)||DownloadsRepository.WIFI.equals(item.type)||DownloadsRepository.TRANSLATION.equals(item.type));
            }
            updateText(h.infoText,item.description);
            updateText(h.currentStatus,item.status);
            if(h.currentStatus!=null){
                int color=item.failed?ERROR:item.ready||"Идёт озвучивание".equals(item.status)?GREEN:ACCENT;
                if(h.currentStatus.getCurrentTextColor()!=color)h.currentStatus.setTextColor(color);
            }
            if(h.activeText!=null){updateText(h.activeText,item.activeDetail);
                int visibility=item.activeDetail.isEmpty()?(item.fullJob!=null&&!item.ready&&DownloadsRepository.EDGE.equals(item.type)?View.INVISIBLE:View.GONE):View.VISIBLE;
                if(h.activeText.getVisibility()!=visibility)h.activeText.setVisibility(visibility);}
            if(h.completeIcon!=null){
                int visibility=item.confirmedReady||(!DownloadsRepository.EDGE.equals(item.type)&&item.ready)?View.VISIBLE:View.GONE;
                if(h.completeIcon.getVisibility()!=visibility)h.completeIcon.setVisibility(visibility);
            }
            if(h.progressBar!=null){
                int visibility=item.ready?View.GONE:View.VISIBLE;
                if(h.progressBar.getVisibility()!=visibility)h.progressBar.setVisibility(visibility);
                int value=DownloadsRepository.overallPercent(item);
                boolean indeterminate=item.total==0&&item.running&&value==0;
                if(h.progressBar.isIndeterminate()!=indeterminate)h.progressBar.setIndeterminate(indeterminate);
                if(h.progressBar.getProgress()!=value)h.progressBar.setProgress(value,true);
                h.progressBar.setWorking(item.running&&!item.ready);
            }
            // Do not reset a user's in-progress swipe on a background progress tick.
            if(h.swipeActions!=null&&h.swipeCard!=null){
                boolean opened=item.id.equals(revealedSwipeId);
                if(opened!=h.boundSwipeOpen){h.boundSwipeOpen=opened;
                    h.swipeActions.setVisibility(opened?View.VISIBLE:View.INVISIBLE);
                    h.swipeCard.setTranslationX(opened?h.swipeActions.getWidth():0f);}
            }
        }
        @Override public void onBindViewHolder(Holder h,int pos,java.util.List<Object> payloads){
            if((payloads.contains("fast-progress")||payloads.contains("card-update"))&&rows.get(pos).item!=null
                &&rows.get(pos).item.id.equals(h.boundId)){
                updateFast(h,rows.get(pos).item);return;
            }
            onBindViewHolder(h,pos);
        }
        @Override public void onBindViewHolder(Holder h,int pos){
            DisplayRow row=rows.get(pos);
            if(row.item!=null&&row.item.id.equals(h.boundId)){
                updateFast(h,row.item);return;
            }
            LinearLayout root=(LinearLayout)h.itemView;root.removeAllViews();
            h.boundId="";h.boundCover="";h.boundItem=row.item;h.boundSwipeOpen=false;
            h.currentStatus=null;h.infoText=null;h.titleText=null;h.bylineText=null;h.activeText=null;h.coverImage=null;h.completeIcon=null;h.progressBar=null;h.swipeActions=null;h.swipeCard=null;
            if(row.item==null){
                TextView label=text(row.section,23,true);label.setTypeface(Typeface.SERIF,Typeface.BOLD);
                label.setPadding(dp(2),dp(8),0,dp(12));root.addView(label);return;
            }
            DownloadsRepository.Item item=row.item;
            h.boundId=item.id;h.boundCover=item.cover;h.boundSwipeOpen=item.id.equals(revealedSwipeId);
            FrameLayout swipeFrame=new FrameLayout(DownloadActivity.this);
            LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(-1,-2);fp.bottomMargin=dp(10);
            root.addView(swipeFrame,fp);
            LinearLayout swipeActions=new LinearLayout(DownloadActivity.this);
            swipeActions.setOrientation(LinearLayout.HORIZONTAL);swipeActions.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
            FrameLayout.LayoutParams ap=new FrameLayout.LayoutParams(-2,-1,Gravity.LEFT);
            swipeFrame.addView(swipeActions,ap);
            // An opened swipe always inherits the current theme. Never use hard-coded
            // purple/brown fills that become unreadable in a night/custom theme.
            int themedAccent=UiColorScheme.accent(DownloadActivity.this);
            int ordinary=UiColorScheme.neutral(DownloadActivity.this);
            TextView confirm=center("В архив",13);confirm.setTextColor(ReaderButtonColors.contrastingText(themedAccent));
            confirm.setBackground(bg(themedAccent,14));
            TextView cancel=center("Отмена",13);cancel.setTextColor(ReaderButtonColors.contrastingText(ordinary));
            cancel.setBackground(bg(ordinary,14));
            LinearLayout.LayoutParams archiveParams=new LinearLayout.LayoutParams(dp(80),-1);
            swipeActions.addView(confirm,archiveParams);
            LinearLayout.LayoutParams cancelParams=new LinearLayout.LayoutParams(dp(80),-1);
            cancelParams.leftMargin=dp(5);swipeActions.addView(cancel,cancelParams);
            confirm.setContentDescription("В архив");cancel.setContentDescription("Отмена");
            confirm.setOnClickListener(v->{if(h.boundItem!=null)archive(h.boundItem);});
            cancel.setOnClickListener(v->{revealedSwipeId="";int at=h.getBindingAdapterPosition();
                if(at>=0&&h.boundItem!=null)notifyRow(h.boundItem.id,null);});
            swipeActions.setVisibility(item.id.equals(revealedSwipeId)?View.VISIBLE:View.INVISIBLE);
            LinearLayout card=new LinearLayout(DownloadActivity.this);card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(12),dp(12),dp(12),dp(12));card.setBackground(bg(PANEL,19));
            swipeFrame.addView(card,new FrameLayout.LayoutParams(-1,-2));
            h.swipeCard=card;h.swipeActions=swipeActions;
            // One layout-driven offset is authoritative across RecyclerView rebinds.
            // No delayed post() may overwrite an ongoing gesture.
            swipeFrame.addOnLayoutChangeListener((view,l,t,r,b,ol,ot,oright,ob)->{
                if(item.id.equals(revealedSwipeId)&&!card.isPressed()&&card.getTranslationX()==0f)
                    card.setTranslationX(swipeActions.getWidth());
            });
            LinearLayout top=new LinearLayout(DownloadActivity.this);top.setGravity(Gravity.TOP);card.addView(top);
            FrameLayout coverFrame=new FrameLayout(DownloadActivity.this);coverFrame.setBackground(bg(UiColorScheme.blend(PANEL,INK,.09f),12));
            top.addView(coverFrame,new LinearLayout.LayoutParams(dp(item.ready?75:92),dp(item.ready?106:124)));
            TextView placeholder=text(DownloadsRepository.MANGA.equals(item.type)?"▣":(DownloadsRepository.RANOBE.equals(item.type)||DownloadsRepository.RANOBES.equals(item.type))?"▤":"♫",27,true);placeholder.setGravity(Gravity.CENTER);coverFrame.addView(placeholder,new FrameLayout.LayoutParams(-1,-1));
            ImageView cover=new ImageView(DownloadActivity.this);cover.setScaleType(ImageView.ScaleType.CENTER_CROP);coverFrame.addView(cover,new FrameLayout.LayoutParams(-1,-1));
            h.coverImage=cover;CoverImageLoader.show(cover,item.cover,DownloadsRepository.EDGE.equals(item.type)||DownloadsRepository.WIFI.equals(item.type)||DownloadsRepository.TRANSLATION.equals(item.type));
            LinearLayout detail=new LinearLayout(DownloadActivity.this);detail.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams d=new LinearLayout.LayoutParams(0,-2,1);d.leftMargin=dp(12);top.addView(detail,d);
            TextView title=text(item.title,17,true);title.setTypeface(Typeface.SERIF,Typeface.BOLD);title.setMaxLines(2);h.titleText=title;detail.addView(title);
            TextView type=text(DownloadsRepository.WIFI.equals(item.type)?"◉ Wi-Fi":DownloadsRepository.LINK.equals(item.type)?"↓ По ссылке":DownloadsRepository.EDGE.equals(item.type)?"▥ Edge TTS":DownloadsRepository.MANGA.equals(item.type)?"▣ Манга · MangaLib":DownloadsRepository.RANOBE.equals(item.type)?"▤ Ранобэ · RanobeLIB":DownloadsRepository.RANOBES.equals(item.type)?"▤ Ранобэ · Ranobes.net":DownloadsRepository.TRANSLATION.equals(item.type)?"▤ Перевод":"▤ Аудиокнига",12,false);type.setTextColor(ACCENT);
            LinearLayout.LayoutParams tagParams=new LinearLayout.LayoutParams(-2,-2);tagParams.topMargin=dp(5);detail.addView(type,tagParams);
            String brief=byline(item);
            TextView byline=text(brief,12,false);h.bylineText=byline;byline.setTextColor(MUTED);
            byline.setVisibility(brief.isEmpty()?View.GONE:View.VISIBLE);detail.addView(byline);

            TextView info=text(item.description,12,false);h.infoText=info;info.setTextColor(MUTED);
            if(DownloadsRepository.EDGE.equals(item.type)){info.setMinLines(2);info.setMaxLines(2);info.setEllipsize(android.text.TextUtils.TruncateAt.END);}
            LinearLayout.LayoutParams il=new LinearLayout.LayoutParams(-1,-2);il.topMargin=dp(6);detail.addView(info,il);
            LinearLayout statusLine=new LinearLayout(DownloadActivity.this);
            statusLine.setGravity(Gravity.CENTER_VERTICAL);detail.addView(statusLine);
            TextView status=text(item.status,12,true);h.currentStatus=status;status.setMinLines(2);status.setMaxLines(2);status.setEllipsize(android.text.TextUtils.TruncateAt.END);
            status.setTextColor(item.failed?ERROR:item.ready||"Идёт озвучивание".equals(item.status)?GREEN:ACCENT);
            statusLine.addView(status,new LinearLayout.LayoutParams(0,-2,1));
            ImageView complete=new ImageView(DownloadActivity.this);h.completeIcon=complete;
            complete.setImageResource(R.drawable.ic_download_chapter_complete);
            complete.setImageTintList(android.content.res.ColorStateList.valueOf(UiColorScheme.accent(DownloadActivity.this)));
            complete.setContentDescription(DownloadsRepository.WIFI.equals(item.type)?"Файл импортирован":"Все главы загружены");
            LinearLayout.LayoutParams iconLp=new LinearLayout.LayoutParams(dp(18),dp(18));
            iconLp.leftMargin=dp(7);statusLine.addView(complete,iconLp);
            TextView active=text(item.activeDetail,12,false);h.activeText=active;active.setTextColor(MUTED);
            active.setMaxLines(1);detail.addView(active);
            AnimatedDownloadProgressBar progress=new AnimatedDownloadProgressBar(DownloadActivity.this);
            progress.setMax(100);progress.setProgress(DownloadsRepository.overallPercent(item));
            UiColorScheme.tintProgress(progress,DownloadActivity.this);
            h.progressBar=progress;
            LinearLayout.LayoutParams pl=new LinearLayout.LayoutParams(-1,dp(7));pl.topMargin=dp(9);detail.addView(progress,pl);
            updateFast(h,item);
            // Every row exposes its actions through one compact overflow menu.
            // No duplicate file buttons or bulky download controls.
            ImageView more=icon(R.drawable.ic_more_vertical,"Действия загрузки",43);
            more.setBackground(null); // Only the ellipsis, with the full invisible hit target.
            more.setColorFilter(UiColorScheme.prefs(DownloadActivity.this).getInt("fg",INK));
            LinearLayout.LayoutParams moreParams=new LinearLayout.LayoutParams(dp(43),dp(43));
            moreParams.leftMargin=dp(5);top.addView(more,moreParams);
            more.setOnClickListener(v->{if(h.boundItem!=null)menu(more,h.boundItem);});card.setOnClickListener(v->{
                if(!revealedSwipeId.isEmpty()){
                    String previous=revealedSwipeId;revealedSwipeId="";
                    for(int k=0;k<rows.size();k++)if(rows.get(k).item!=null&&previous.equals(rows.get(k).item.id)){
                        notifyRow(previous,null);break;
                    }
                }else if(h.boundItem!=null&&h.getBindingAdapterPosition()!=RecyclerView.NO_POSITION&&h.getBindingAdapterPosition()<rows.size()&&h.boundId.equals(rowId(rows.get(h.getBindingAdapterPosition()))))open(h.boundItem);
            });
        }
        TextView control(String caption){TextView b=center(caption,13);int fill=ReaderButtonColors.neutral(DownloadActivity.this,PANEL);b.setBackground(bg(fill,12));b.setTextColor(ReaderButtonColors.contrastingText(fill));return b;}
        @Override public int getItemCount(){return rows.size();}
        final class Holder extends RecyclerView.ViewHolder{
            String boundId="",boundCover="";boolean boundSwipeOpen;
            DownloadsRepository.Item boundItem;
            TextView currentStatus,infoText,titleText,bylineText,activeText;ImageView coverImage,completeIcon;AnimatedDownloadProgressBar progressBar;
            LinearLayout swipeCard,swipeActions;
            Holder(View v){super(v);}
        }
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(EdgeFolderPicker.accept(this,request,result,data))return;
        if(DownloadFolderPicker.receive(this,request,result,data,
            DownloadFolderPicker.RANOBE_REQUEST,DownloadFolderPicker.BOOK,ok->{if(ok)refresh();})){return;}
        if(request==EDGE_AUDIOBOOK_REQUEST){
            DownloadsRepository.Item selected=pendingEdgeAudiobook;pendingEdgeAudiobook=null;
            if(result!=RESULT_OK||data==null||data.getData()==null||selected==null)return;
            Uri destination=data.getData();
            try{getContentResolver().takePersistableUriPermission(destination,
                Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);}
            catch(Exception e){Toast.makeText(this,"Папка аудиокниг недоступна",Toast.LENGTH_LONG).show();return;}
            Toast.makeText(this,"Экспорт готовых MP3-глав запущен…",Toast.LENGTH_SHORT).show();
            new Thread(()->{
                try{
                    BookLoader.Book book=null;
                    try{book=BookLoader.load(this,Uri.parse(selected.bookUri));}
                    catch(Exception noToc){{if(ReaderDiagnosticLog.enabled()) android.util.Log.w("EdgeExport","No table of contents; using chapter numbering",noToc);}}
                    int moved=EdgeChapterArchive.exportAudiobook(getApplicationContext(),
                        selected.bookUri,selected.title,destination,book==null?null:book.chapters);
                    runOnUiThread(()->Toast.makeText(this,
                        "Аудиотека: готовых MP3-глав "+moved,Toast.LENGTH_LONG).show());
                }catch(Exception ex){runOnUiThread(()->Toast.makeText(this,
                    "Перенос не выполнен: "+ex.getMessage(),Toast.LENGTH_LONG).show());}
            },"edge-audiobook-transfer").start();
            return;
        }
        if(request==BULK_TRANSFER_REQUEST){
            if(result!=RESULT_OK||data==null||data.getData()==null)return;
            Uri destination=data.getData();
            try{getContentResolver().takePersistableUriPermission(destination,
                Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            }catch(Exception error){Toast.makeText(this,"Папка недоступна",Toast.LENGTH_LONG).show();return;}
            Toast.makeText(this,"Массовый перенос запущен",Toast.LENGTH_SHORT).show();
            new Thread(()->{
                BulkLibraryTransfer.Report report=BulkLibraryTransfer.move(getApplicationContext(),destination);
                runOnUiThread(()->{diskScannedAt=0;refresh();
                    new SwipeDialogs.Builder(this).setTitle("Результат переноса")
                        .setMessage(report.message()).setPositiveButton("Закрыть",null).show();});
            },"bulk-library-transfer-v158").start();return;
        }
        if(request==TRANSFER_REQUEST){
            DownloadsRepository.Item selected=pendingTransfer;
            String selectedId=selected==null?pendingTransferId:selected.id;
            pendingTransfer=null;pendingTransferId="";
            if(result!=RESULT_OK||data==null||data.getData()==null||selectedId.isEmpty())return;
            Uri destination=data.getData();
            try{getContentResolver().takePersistableUriPermission(destination,
                Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);}
            catch(Exception ex){Toast.makeText(this,"Нет доступа к выбранной папке",Toast.LENGTH_LONG).show();return;}
            Toast.makeText(this,"Проверяем и переносим файлы…",Toast.LENGTH_SHORT).show();
            new Thread(()->{
                try{
                    DownloadsRepository.Item target=DownloadsRepository.loadOne(getApplicationContext(),selectedId);
                    if(target==null)throw new java.io.IOException("Загрузка не найдена");
                    final SafeDownloadTransfer.Result[] resultHolder={null};
                    DownloadOperationCoordinator.run(getApplicationContext(),target,()->resultHolder[0]=SafeDownloadTransfer.copy(getApplicationContext(),target,destination));
                    SafeDownloadTransfer.Result report=resultHolder[0];
                    runOnUiThread(()->Toast.makeText(this,"Скопировано "+report.copied+", уже были: "+report.existing+", старых удалено: "+report.deleted+". "+report.note,Toast.LENGTH_LONG).show());
                }catch(Exception ex){runOnUiThread(()->Toast.makeText(this,
                    "Перенос остановлен: "+ex.getMessage()+". Исходные файлы сохранены.",Toast.LENGTH_LONG).show());}
            },"verified-download-transfer").start();
            return;
        }
        if(request!=12520||result!=RESULT_OK||data==null||data.getData()==null)return;
        String path=getSharedPreferences("reader",0).getString("mangalib_export_pending","");
        getSharedPreferences("reader",0).edit().remove("mangalib_export_pending").apply();
        Uri destination=data.getData();
        new Thread(()->{
            try{
                File source=MangaLibStorage.localArchive(getApplicationContext(),path);
                String root=MangaLibStorage.root(getApplicationContext()).getCanonicalPath()+File.separator;
                if(!MangaLibStorage.isUri(path)&&!source.getCanonicalPath().startsWith(root))
                    throw new java.io.IOException("Недопустимый CBZ");
                if(!source.isFile()||!source.getName().endsWith(".cbz"))throw new java.io.IOException("CBZ не найден");
                try(java.io.InputStream in=new java.io.FileInputStream(source);
                    java.io.OutputStream out=getContentResolver().openOutputStream(destination,"w")){
                    if(out==null)throw new java.io.IOException("Не удалось открыть папку назначения");
                    byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
                }
                runOnUiThread(()->Toast.makeText(this,"CBZ сохранён в выбранную папку",Toast.LENGTH_LONG).show());
            }catch(Exception e){runOnUiThread(()->Toast.makeText(this,"Экспорт CBZ: "+e.getMessage(),Toast.LENGTH_LONG).show());}
        },"mangalib-export-cbz").start();
    }
    @Override public void onBackPressed(){closeReason="back";ReaderDiagnosticLog.event("DOWNLOADS","SCREEN_BACK");BackNavigation.back(this);}
}
