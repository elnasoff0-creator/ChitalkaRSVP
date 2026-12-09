package ru.reader.rsvp;

import android.graphics.Color;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.documentfile.provider.DocumentFile;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Locale;

/** Local comic reader supporting HTML chapters, image folders and CBZ/CBR archives. */
public final class ComicReaderActivity extends NavigationActivity {
    private static final class PageAsset {
        String relativePath;File localFile;String mime="image/*";PdfPageProvider pdf;int pdfPage;
        int width=0,height=0;DocumentFile tree;volatile Uri cachedUri;
    }
    private static final class PreparedChapter {
        final String html;final ArrayList<PageAsset> assets;
        PreparedChapter(String html,ArrayList<PageAsset> assets){this.html=html;this.assets=assets;}
    }
    // WebView requests are asynchronous. Keep the immutable asset set indexed by
    // chapter generation so late requests never render another chapter's pages.
    private final java.util.concurrent.ConcurrentHashMap<Integer,ArrayList<PageAsset>> generations=
        new java.util.concurrent.ConcurrentHashMap<>();
    private ComicLibrary.Comic comic; private ArrayList<ComicLibrary.Chapter> chapters=new ArrayList<>(); private WebView web;
    private TextView chapterTitle, chapterInfo, comicHeading;private ImageView modeAction,orientationAction;
    private boolean restoringPage=false;private int restoringToken=0;
    private LinearLayout toolbarOverlay; private FrameLayout footerOverlay;
    private ImageView drawerAction;private int displayedUiAccent=Integer.MIN_VALUE;
    private boolean chromeVisible=true, gestureMoved=false, touchPinching=false;
    private float gestureStartX, gestureStartY;
    private long gestureStartedAt;
    private int restoringScroll=0,restoringIndex=0;
    private volatile TaggedWork nextComicWork;
    private volatile int generation=0;private int assetsChapter=-1;private final ArrayList<PageAsset> currentAssets=new ArrayList<>();
    private boolean lastPositionKnown=false;
    private long lastPositionCheckpointAt=0;
    private volatile boolean restoreInterruptedByTouch=false;
    private int restoreAttempt=0;
    private volatile boolean restoreFailed=false;
    private boolean visualPending=false;
    private TextView comicLoading;
    private LinearLayout comicLoadingBox;private ScreenLoadingIndicator comicLoadingRing;
    private void showComicLoading(boolean show,boolean waiting){if(comicLoadingBox!=null)comicLoadingBox.setVisibility(show?View.VISIBLE:View.GONE);if(comicLoadingRing!=null)comicLoadingRing.show(show&&waiting);}
    private double restoringFraction=-1;
    private Thread discoveryWorker,indexWorker,chapterWorker;
    private volatile PdfPageProvider pdfProvider;private Uri pdfSource;private final Object pdfLock=new Object();
    
    private boolean indexStarted,reusePreparedAssets;
    private long lastProgressEventAt;
    private long openDiagnosticAt;

    private final Handler tracker=new Handler(Looper.getMainLooper());private boolean tracking=false;
    private final Runnable trackPosition=new Runnable(){@Override public void run(){
        if(!tracking||web==null||isFinishing()||isDestroyed()||restoringPage)return;
        if(android.os.SystemClock.elapsedRealtime()-lastProgressEventAt<900L)return;
        final int token=generation;
        try{web.evaluateJavascript("positionInfo()",value->{
            if(token!=generation||value==null||comic==null||restoringPage)return;
            String[] parts=value.replace("\"","").split("\\|");
            if(parts.length<2)return;
            try{
                int page=Integer.parseInt(parts[0]),offset=Integer.parseInt(parts[1]);
                int max; synchronized(currentAssets){max=currentAssets.size();}
                if(page<0||page>=max)return;
                int nextScroll=Math.max(0,offset),oldPage=comic.page;
                double fraction=parts.length>2?Double.parseDouble(parts[2]):-1;
                fraction=ComicRestorePolicy.clampFraction(fraction);
                if(oldPage==page&&comic.scroll==nextScroll&&
                    Math.abs(comic.pageFraction-fraction)<.002)return;
                comic.page=page;comic.scroll=nextScroll;comic.pageFraction=fraction;
                lastPositionKnown=true;
                getSharedPreferences("reader",0).edit()
                    .putBoolean("comic_anchor_v175:"+comic.uri,true).apply();
                if(oldPage!=page)ChteicoStore.recordComicPage(ComicReaderActivity.this,comic.uri,comic.chapter,page);
                updateChapterButton();
                long now=android.os.SystemClock.elapsedRealtime();
                if(oldPage!=page||now-lastPositionCheckpointAt>1800){
                    lastPositionCheckpointAt=now;persist();
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("COMIC_RESTORE","POSITION_SAVED chapter="+comic.chapter+
                        " page="+page+" offset="+nextScroll);}
                }
            }catch(Exception ignored){}
        });}catch(Exception ignored){}
    }};
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}    

    @Override public void onCreate(Bundle state){super.onCreate(state);
        openDiagnosticAt=ReaderDiagnosticLog.diagnosticTime();
        String uri=getIntent().getStringExtra("comic_uri"); comic=ComicLibrary.find(this,uri==null?"":uri);
        if(comic==null){finish();return;}
        int savedOrientation=getSharedPreferences("reader",0).getInt("comic_screen_orientation:"+comic.uri,0);
        int targetOrientation=savedOrientation==0?android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT:
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
        if(getRequestedOrientation()!=targetOrientation){
            setRequestedOrientation(targetOrientation);
            // The old instance cancels its tasks if Android recreates it. On large screens
            // orientation requests may be ignored, so still build a usable reader.
        }
        // v174: SAF traversal/archive extraction must never delay the Activity first frame.
        // chapter list and thumbnails are resolved after the WebView shell is shown.
        FrameLayout main=new FrameLayout(this);
        SharedPreferences prefs=getSharedPreferences("reader",0);
        int bg=prefs.getInt("bg",0xfff3e7d5), fg=prefs.getInt("fg",0xff30221e);
        final int neutral=ReaderButtonColors.neutral(this,
            ReadingThemeCycle.isDark(bg)?0xff303238:0xfffff9f0);
        final int accent=ReaderButtonColors.accent(this,0xff915439);
        displayedUiAccent=accent;
        final int neutralInk=ReaderButtonColors.contrastingText(neutral);
        final int accentInk=ReaderButtonColors.contrastingText(accent);
        main.setBackgroundColor(bg);setContentView(main);
        // Match ReaderActivity's edge-to-edge content and system-bar treatment.
        SafeSystemBars.install(this);
        SafeSystemBars.matchBackground(this,bg);

        // Floating controls are independent chips, like ReaderActivity's chapter-statistics pill.
        // No gradient and no second/third rows below the toolbar; the WebView remains full screen.
        LinearLayout toolbarStack=new LinearLayout(this);
        toolbarStack.setOrientation(LinearLayout.VERTICAL);toolbarOverlay=toolbarStack;
        toolbarStack.setBackgroundColor(Color.TRANSPARENT);
        toolbarStack.setPadding(dp(5),dp(3),dp(5),dp(3));
        LinearLayout toolbar=new LinearLayout(this);toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbarStack.addView(toolbar,new LinearLayout.LayoutParams(-1,dp(50)));
        ImageView drawer=toolIcon(R.drawable.ic_menu_lines,neutralInk);drawerAction=drawer;
        drawer.setBackground(rounded(neutral,12));
        toolbar.addView(drawer,new LinearLayout.LayoutParams(dp(44),dp(44)));
        drawer.setContentDescription("Открыть боковое меню");drawer.setOnClickListener(v->UniversalDrawer.show(this));
        modeAction=toolIcon(comic.mode==0?R.drawable.ic_comic_mode_pages:R.drawable.ic_comic_mode_feed,accentInk);
        modeAction.setBackground(rounded(accent,12));
        LinearLayout.LayoutParams modeLp=new LinearLayout.LayoutParams(dp(44),dp(44));
        modeLp.leftMargin=dp(5);toolbar.addView(modeAction,modeLp);
        modeAction.setContentDescription(comic.mode==0?"Страницы":"Лента");
        modeAction.setOnClickListener(v->UiNavigationSheet.showComicModes(this,comic.mode,n->{
            if(n!=comic.mode){reusePreparedAssets=true;comic.mode=n;comic.scroll=0;comic.pageFraction=0;setChromeVisible(true);persist();updateModeIcon();loadChapter();}
        }));
        orientationAction=toolIcon(savedOrientation==0?R.drawable.ic_comic_portrait:R.drawable.ic_comic_landscape,neutralInk);
        orientationAction.setBackground(rounded(neutral,12));
        orientationAction.setContentDescription("Ориентация экрана комикса");
        LinearLayout.LayoutParams orientLp=new LinearLayout.LayoutParams(dp(44),dp(44));
        orientLp.leftMargin=dp(5);toolbar.addView(orientationAction,orientLp);
        orientationAction.setOnClickListener(v->{
            int current=getSharedPreferences("reader",0).getInt("comic_screen_orientation:"+comic.uri,0);
            UiNavigationSheet.showComicOrientation(this,current,n->{
                if(n==current)return;
                Runnable rotate=()->{
                    persist();getSharedPreferences("reader",0).edit()
                        .putInt("comic_screen_orientation:"+comic.uri,n).apply();
                    setRequestedOrientation(n==0?android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT:
                        android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
                };
                if(!restoringPage&&web!=null)web.evaluateJavascript("positionInfo()",value->{
                    try{String[] parts=value.replace("\"","").split("\\|");
                        int pg=Integer.parseInt(parts[0]);if(pg>=0){comic.page=pg;comic.scroll=Math.max(0,Integer.parseInt(parts[1]));
                            if(parts.length>2)comic.pageFraction=Math.max(0,Math.min(1,Double.parseDouble(parts[2])));
                            getSharedPreferences("reader",0).edit().putBoolean("comic_anchor_v175:"+comic.uri,true).apply();}}
                    catch(Exception ignored){}
                    rotate.run();
                });else rotate.run();
            });
        });
        // Title and current file sit to the RIGHT of the icon controls, ON ONE neutral chip.
        LinearLayout titleChip=new LinearLayout(this);
        titleChip.setOrientation(LinearLayout.HORIZONTAL);
        titleChip.setGravity(Gravity.CENTER_VERTICAL);
        titleChip.setPadding(dp(9),dp(2),dp(9),dp(2));
        titleChip.setBackground(rounded(neutral,13));
        LinearLayout.LayoutParams titleLp=new LinearLayout.LayoutParams(-1,-2);
        titleLp.topMargin=dp(2);toolbarStack.addView(titleChip,titleLp);
        toolbar.addView(new View(this),new LinearLayout.LayoutParams(0,dp(44),1));
        comicHeading=button(comic.title,neutralInk);
        comicHeading.setTextSize(12);comicHeading.setSingleLine(true);
        comicHeading.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        comicHeading.setPadding(0,0,0,0);
        comicHeading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleChip.addView(comicHeading,new LinearLayout.LayoutParams(-1,-2));
        chapterInfo=null; // Filename is appended to title in the SAME row; statistics remain below.

        web=new WebView(this); web.setBackgroundColor(bg); web.getSettings().setJavaScriptEnabled(true); web.getSettings().setAllowFileAccess(false); web.getSettings().setAllowContentAccess(false);
        web.getSettings().setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        // Native WebView pinch zoom is enabled in both comic reading modes.
        // Android handles scaling; the web content continues to handle page swipes/vertical scrolling.
        web.getSettings().setSupportZoom(true);
        web.getSettings().setBuiltInZoomControls(true);
        web.getSettings().setDisplayZoomControls(false);
        web.getSettings().setUseWideViewPort(true);
        web.getSettings().setLoadWithOverviewMode(true);
        web.setOnTouchListener((v,event)->handleReaderTouch(event));
        web.addJavascriptInterface(new Object(){
            @android.webkit.JavascriptInterface public void openNextWork(int token){runOnUiThread(()->{if(token!=generation||comic==null||comic.chapter!=chapters.size()-1||isFinishing()||isDestroyed())return;TaggedWork w=nextComicWork;if(w!=null&&WorkTagsStore.later(ComicReaderActivity.this,w.type,w.id)>0)w.open(ComicReaderActivity.this);});}
            @android.webkit.JavascriptInterface public void onPositionChanged(int token,int page,int offset,double fraction){
                runOnUiThread(()->{
                    if(token!=generation||restoringPage||comic==null||isFinishing()||isDestroyed())return;
                    int count; synchronized(currentAssets){count=assetsChapter==comic.chapter?currentAssets.size():0;}
                    if(page<0||page>=count)return;
                    lastProgressEventAt=android.os.SystemClock.elapsedRealtime();
                    int before=comic.page;int nextScroll=Math.max(0,offset);double nextFraction=ComicRestorePolicy.clampFraction(fraction);
                    if(lastPositionKnown&&before==page&&comic.scroll==nextScroll&&Math.abs(comic.pageFraction-nextFraction)<.002)return;
                    comic.page=page;comic.scroll=nextScroll;comic.pageFraction=nextFraction;
                    lastPositionKnown=true;
                    getSharedPreferences("reader",0).edit()
                        .putBoolean("comic_anchor_v175:"+comic.uri,true).apply();
                    if(before!=page){
                        ChteicoStore.recordComicPage(ComicReaderActivity.this,comic.uri,comic.chapter,page);maybeCompleteComic();
                        updateChapterButton();
                    }
                    long now=android.os.SystemClock.elapsedRealtime();
                    if(before!=page||now-lastPositionCheckpointAt>1700){
                        lastPositionCheckpointAt=now;persist();
                        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("COMIC_RESTORE","POSITION_SAVED chapter="+comic.chapter+
                            " page="+page+" offset="+comic.scroll);}
                    }
                });
            }
            @android.webkit.JavascriptInterface public void onPositionRestored(int token){
                runOnUiThread(()->{if(token!=generation||token!=restoringToken||web==null
                    ||restoreInterruptedByTouch||restoreFailed||!restoringPage||visualPending||isFinishing()||isDestroyed())return;
                    visualPending=true;
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("COMIC_RESTORE","RESTORE_APPLIED token="+token+
                        " chapter="+comic.chapter+" page="+restoringIndex);}
                    web.postVisualStateCallback(token,new WebView.VisualStateCallback(){
                        @Override public void onComplete(long requestId){
                            if(token!=generation||restoreFailed||restoreInterruptedByTouch||!restoringPage||isDestroyed()||isFinishing())return;
                            restoringPage=false;visualPending=false;web.setAlpha(1f);web.invalidate();
                            showComicLoading(false,false);
                            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("COMIC_VISUAL_READY","token="+token+" page="+restoringIndex);}
                            if(tracking){tracker.removeCallbacks(trackPosition);tracker.postDelayed(trackPosition,350L);}
                            if(comic!=null){int count; synchronized(currentAssets){count=currentAssets.size();}if(count>0){comic.page=Math.max(0,Math.min(restoringIndex,count-1));ChteicoStore.recordComicPage(ComicReaderActivity.this,comic.uri,comic.chapter,comic.page);maybeCompleteComic();}}
                            startDeferredIndex();
                            if(ReaderDiagnosticLog.enabled()){if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("COMIC_UI","VISUAL_READY ms="+(android.os.SystemClock.elapsedRealtime()-openDiagnosticAt));}
                        }
                    });
                });
            }
            @android.webkit.JavascriptInterface public void onChapterPullReady(int token,int mode,int direction){
                runOnUiThread(()->{if(canTransition(token,mode,direction)&&web!=null)
                    web.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);});
            }
            @android.webkit.JavascriptInterface public void onChapterTransition(int token,int mode,int direction){
                runOnUiThread(()->{
                    if(!canTransition(token,mode,direction))return;
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("COMIC_GESTURE",(direction==1?"NEXT_CHAPTER":"PREVIOUS_CHAPTER")+" from="+comic.chapter+" mode="+mode+" token="+token);}
                    navigate(direction);
                });
            }
            @android.webkit.JavascriptInterface public boolean canRestore(int token){return token==generation&&!restoreInterruptedByTouch&&!restoreFailed;}
            @android.webkit.JavascriptInterface public void onImageReady(int token,int page,int width,int height){
                if(token==generation){if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("COMIC_IMAGE_DECODED","token="+token+" page="+page+" width="+width+" height="+height);}
            }
            @android.webkit.JavascriptInterface public void onImageError(int token,int page){
                runOnUiThread(()->comicRestoreError(token,"COMIC_IMAGE_ERROR","Не удалось открыть страницу. Повторить"));
            }
        },"ComicRestore");
        // Feed scrolling only moves pages; both floating panels toggle by a short tap.
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){return true;}
            @Override public void onPageFinished(WebView view,String url){
                if(view!=web||!restoringPage||!url.equals("https://comic.local/chapter/"+generation+"/"))return;
                final int token=restoringToken;
                if(restoreInterruptedByTouch)return;
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("COMIC_RESTORE","LAYOUT_READY token="+token);}
                requestComicRestore(token);
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                Uri requestUri=request.getUrl(); if(!"comic.local".equals(requestUri.getHost())) return forbidden();
                String path=requestUri.getPath();
                if(path==null||!path.startsWith("/chapter/"))return forbidden();
                try {
                    String[] bits=path.split("/");
                    if(bits.length!=5||!"page".equals(bits[3]))return forbidden();
                    int version=Integer.parseInt(bits[2]),index=Integer.parseInt(bits[4]);
                    ArrayList<PageAsset> pages=generations.get(version);
                    if(pages==null||index<0||index>=pages.size())return forbidden();
                    PageAsset asset=pages.get(index);
                    if(asset.pdf!=null){if(version!=generation)return forbidden();int width=1800;try{String q=requestUri.getQueryParameter("w");if(q!=null)width=Integer.parseInt(q);}catch(Exception ignored){}return new WebResourceResponse("image/jpeg",null,new ByteArrayInputStream(asset.pdf.jpeg(asset.pdfPage,width)));}
                    if(asset.localFile!=null&&asset.localFile.isFile())
                        return new WebResourceResponse(asset.mime,null,new FileInputStream(asset.localFile));
                    if(asset.relativePath!=null){
                        Uri uri=asset.cachedUri;
                        if(uri==null)synchronized(asset){
                            uri=asset.cachedUri;
                            if(uri==null&&asset.tree!=null){
                                DocumentFile file=lookup(asset.tree,asset.relativePath);
                                if(file!=null&&file.isFile())asset.cachedUri=uri=file.getUri();
                            }
                        }
                        if(uri==null)return forbidden();
                        InputStream input=getContentResolver().openInputStream(uri);
                        if(input!=null)return new WebResourceResponse(asset.mime,null,input);
                    }
                } catch(Exception ignored){}
                return forbidden();
            }
        });
        // The comic viewport fills the screen. Floating bars cannot resize it or reset scroll.
        main.addView(web,new FrameLayout.LayoutParams(-1,-1));
        comicLoading=new TextView(this);comicLoading.setTextColor(neutralInk);comicLoading.setTextSize(15);
        comicLoading.setGravity(Gravity.CENTER);comicLoading.setPadding(dp(16),dp(12),dp(16),dp(12));
        comicLoading.setBackground(rounded(neutral,13));comicLoading.setText("Загрузка страницы…");
        comicLoadingBox=new LinearLayout(this);comicLoadingBox.setOrientation(LinearLayout.VERTICAL);comicLoadingBox.setGravity(Gravity.CENTER);
        comicLoadingRing=new ScreenLoadingIndicator(this,accent);comicLoadingBox.addView(comicLoadingRing,new LinearLayout.LayoutParams(dp(48),dp(48)));
        comicLoadingBox.addView(comicLoading,new LinearLayout.LayoutParams(-2,-2));main.addView(comicLoadingBox,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));showComicLoading(true,true);
        // The bottom panel shares ReaderActivity's transparent 74dp overlay and
        // its left chapter chip: neutral rounded pill, accent 42x44dp list button.
        FrameLayout footer=new FrameLayout(this);footerOverlay=footer;
        footer.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout chaptersAction=new LinearLayout(this);
        chaptersAction.setGravity(Gravity.CENTER_VERTICAL);
        chaptersAction.setBackground(rounded(neutral,13));
        chaptersAction.setOnClickListener(v->contents());
        chaptersAction.setContentDescription("Оглавление комикса и позиция страницы");
        FrameLayout.LayoutParams chipLp=new FrameLayout.LayoutParams(
            Math.max(dp(105),(getResources().getDisplayMetrics().widthPixels/2)-dp(74)),
            dp(54),Gravity.LEFT|Gravity.CENTER_VERTICAL);
        footer.addView(chaptersAction,chipLp);
        ImageView contentsIcon=toolIcon(R.drawable.ic_list_audio,accentInk);
        contentsIcon.setBackground(rounded(accent,12));
        chaptersAction.addView(contentsIcon,new LinearLayout.LayoutParams(dp(42),dp(44)));
        // Only one click listener is needed: the whole chip, including its icon, is clickable.
        chapterTitle=button("",neutralInk);
        chapterTitle.setTextSize(10);chapterTitle.setGravity(Gravity.CENTER);
        chapterTitle.setPadding(dp(3),0,dp(3),0);
        chapterTitle.setMaxLines(2);
        chapterTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chaptersAction.addView(chapterTitle,new LinearLayout.LayoutParams(0,dp(52),1));
        FrameLayout.LayoutParams topParams=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);
        topParams.setMargins(dp(8),0,dp(8),0);
        main.addView(toolbarOverlay,topParams);
        FrameLayout.LayoutParams bottomParams=new FrameLayout.LayoutParams(-1,dp(74),Gravity.BOTTOM);
        bottomParams.setMargins(dp(8),0,dp(8),dp(8));
        main.addView(footerOverlay,bottomParams);
        if(comicLoading!=null)comicLoading.setText("Подготовка оглавления и страниц…");
        final String openedUri=comic.uri;
        discoveryWorker=new Thread(()->{
            final ArrayList<ComicLibrary.Chapter> loaded=ComicLibrary.chapters(getApplicationContext(),comic);
            if(Thread.currentThread().isInterrupted())return;
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed()||comic==null||!openedUri.equals(comic.uri))return;
                chapters=loaded;comic.chapterTotal=loaded.size();
                java.util.ArrayList<String> identifiers=new java.util.ArrayList<>();
                for(ComicLibrary.Chapter item:chapters)identifiers.add(item.identity());
                int resolved=ComicRestorePolicy.resolveChapter(comic.chapterId,identifiers,comic.chapter);
                if(resolved>=0)comic.chapter=resolved;
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("COMIC_RESTORE","CHAPTER_RESOLVED chapter="+comic.chapter+" stable="+!comic.chapterId.isEmpty()+" total="+chapters.size());}
                updateChapterButton();loadChapter();
            });
        },"comic-chapter-discovery");discoveryWorker.start();
    }

    private void requestComicRestore(int token){
        if(web==null||!restoringPage||restoreInterruptedByTouch||restoreFailed||visualPending||token!=generation)return;
        final String call="restoreWhenReady("+restoringScroll+","+restoringIndex+","+
            String.format(Locale.ROOT,"%.6f",restoringFraction)+","+token+")";
        web.evaluateJavascript(call,null);
        // This only retries a missing acknowledgement. It never performs a blind
        // scroll 1800ms after the user has already moved the viewport.
        if(restoreAttempt++<5)web.postDelayed(()->{
            if(token==generation&&restoringPage&&!restoreInterruptedByTouch&&!restoreFailed)
                requestComicRestore(token);
        },350L);
    }
    private void comicRestoreError(int token,String event,String message){
        if(token!=generation||!restoringPage||restoreInterruptedByTouch||restoreFailed||isDestroyed()||isFinishing())return;
        restoreFailed=true;visualPending=false;web.setAlpha(1f);web.invalidate();
        web.evaluateJavascript("window.__comicRestoreCancelled=true",null);
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event(event,"token="+token+" page="+restoringIndex);}
        if(comicLoading!=null){comicLoading.setText(message);showComicLoading(true,false);
            comicLoading.setOnClickListener(v->loadChapter());}
    }
    /** ReaderActivity-like chrome: overlays leave the WebView viewport untouched. */
    private void setChromeVisible(boolean show){
        if(chromeVisible==show)return;
        chromeVisible=show;
        ReaderToolbarController.reveal(toolbarOverlay,show,64);
        animateChrome(footerOverlay,show,dp(82));
    }
    private void animateChrome(View bar,boolean show,int offscreen){
        if(bar==null)return;
        bar.animate().cancel();bar.setTag(Boolean.valueOf(show));
        bar.setVisibility(View.VISIBLE);
        bar.animate().translationY(show?0:offscreen).alpha(show?1f:0f)
            .setDuration(180L).withEndAction(()->{
                if(Boolean.FALSE.equals(bar.getTag()))bar.setVisibility(View.INVISIBLE);
            }).start();
        bar.setClickable(show);
    }
    /** Return false so neither page swipes nor native pinch zoom are swallowed. */
    private boolean handleReaderTouch(MotionEvent event){
        final int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            if(restoringPage){
                restoreInterruptedByTouch=true;restoringPage=false;
                if(web!=null){web.setAlpha(1f);web.evaluateJavascript("window.__comicRestoreCancelled=true",null);web.invalidate();}
                showComicLoading(false,false);
                startDeferredIndex();
                {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("COMIC_RESTORE","RESTORE_CANCELLED reason=USER_TOUCH token="+generation);}
            }
            gestureStartX=event.getX();gestureStartY=event.getY();
            gestureStartedAt=android.os.SystemClock.uptimeMillis();
            gestureMoved=false;touchPinching=false;
        }else if(action==MotionEvent.ACTION_POINTER_DOWN || event.getPointerCount()>1){
            touchPinching=true;gestureMoved=true;
        }else if(action==MotionEvent.ACTION_MOVE){
            if(Math.abs(event.getX()-gestureStartX)>dp(14)||
                Math.abs(event.getY()-gestureStartY)>dp(14))gestureMoved=true;
        }else if(action==MotionEvent.ACTION_UP){
            if(comic!=null&&!gestureMoved&&!touchPinching&&
                android.os.SystemClock.uptimeMillis()-gestureStartedAt<350L){
                // In BOTH modes a short single-finger tap toggles both overlays.
                // Horizontal swipes, vertical feed scroll and two-finger pinch remain native.
                setChromeVisible(!chromeVisible);
            }
            touchPinching=false;if(tracking){tracker.removeCallbacks(trackPosition);tracker.postDelayed(trackPosition,950L);}
        }else if(action==MotionEvent.ACTION_CANCEL){touchPinching=false;gestureMoved=true;}
        return false;
    }

    private android.graphics.drawable.Drawable rounded(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private ImageView toolIcon(int drawable,int fg){ImageView icon=new ImageView(this);icon.setImageResource(drawable);icon.setColorFilter(fg);icon.setPadding(dp(10),dp(10),dp(10),dp(10));return icon;}
    private void updateModeIcon(){if(modeAction!=null){modeAction.setImageResource(comic.mode==0?R.drawable.ic_comic_mode_pages:R.drawable.ic_comic_mode_feed);modeAction.setContentDescription(comic.mode==0?"Режим Страницы":"Режим Лента");}}
    private void updateChapterButton(){
        if(chapterTitle==null||comic==null)return;
        int total=chapters.size(),count; synchronized(currentAssets){count=assetsChapter==comic.chapter?currentAssets.size():0;}
        comic.chapterTotal=total;
        if(count>0){
            comic.pageTotal=count;
            while(comic.pageCounts.size()<total)comic.pageCounts.add(-1);
            if(comic.chapter>=0&&comic.chapter<comic.pageCounts.size())comic.pageCounts.set(comic.chapter,count);
        }
        String name=total>0?chapters.get(Math.max(0,Math.min(comic.chapter,total-1))).title:"Оглавление";
        int fileNumber=total==0?0:comic.chapter+1;
        setComicText(chapterTitle,fileNumber+"/"+total+" · Стр "+(comic.pendingChapterEnd?"…":String.valueOf(comic.page+1))+(comic.pageTotal>0?"/"+comic.pageTotal:""));
        // Upper toolbar contains only the title and actual filename, never 1/4 statistics.
        setComicText(comicHeading,comic.title+(name.isEmpty()?"":" · "+name));
    }
    private static void setComicText(TextView view,String text){if(view!=null&&!android.text.TextUtils.equals(view.getText(),text))view.setText(text);}
    private static WebResourceResponse forbidden(){return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));}
    private static DocumentFile lookup(DocumentFile root,String path){DocumentFile current=root; for(String part:path.split("/")){ if(part.isEmpty()||part.equals(".")) continue; if(part.equals("..")) return null; current=current.findFile(part); if(current==null) return null; } return current; }
    private static String guessMime(String path){String lower=path.toLowerCase(Locale.ROOT); if(lower.endsWith(".png")) return "image/png"; if(lower.endsWith(".webp")) return "image/webp"; if(lower.endsWith(".gif")) return "image/gif"; if(lower.endsWith(".bmp")) return "image/bmp"; if(lower.endsWith(".avif")) return "image/avif"; return "image/jpeg";}
    private TextView button(String text,int fg){TextView v=new TextView(this); v.setText(text); v.setTextColor(fg); v.setGravity(Gravity.CENTER); v.setTextSize(15); v.setPadding(dp(9),dp(7),dp(9),dp(7)); return v;}
    private void persist(){comic.opened=System.currentTimeMillis(); ComicLibrary.save(this,comic);}    
    private boolean canTransition(int token,int mode,int direction){
        if(token!=generation||!tracking||restoringPage||restoreFailed||comic==null||comic.mode!=mode||isFinishing()||isDestroyed()||(direction!=1&&direction!=-1))return false;
        int target=comic.chapter+direction;return target>=0&&target<chapters.size();
    }
    private void navigate(int delta){
        int target=comic.chapter+delta;if(target<0||target>=chapters.size())return;
        comic.chapter=target;comic.scroll=0;
        // Resolve actual last page from prepared assets, not an outdated chapter count.
        comic.pendingChapterEnd=delta<0;comic.page=0;comic.pageFraction=delta<0&&comic.mode!=0?1:0;
        if(delta<0)getSharedPreferences("reader",0).edit().putBoolean("comic_anchor_v175:"+comic.uri,true).apply();
        loadChapter();
        if(comicLoading!=null)comicLoading.setText(delta<0?"Открывается предыдущая глава…":"Открывается следующая глава…");
    }
    private void contents(){
        if(comic.chapter>=0&&comic.chapter<chapters.size()&&"pdf".equals(chapters.get(comic.chapter).type)){
            final int count; synchronized(currentAssets){count=currentAssets.size();}if(count<=0)return;
            android.widget.EditText input=new android.widget.EditText(this);input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);input.setText(String.valueOf(comic.page+1));input.setSelectAllOnFocus(true);
            new SwipeDialogs.Builder(this).setTitle("Перейти к странице · 1–"+count).setView(input).setNegativeButton("Отмена",null).setPositiveButton("Перейти",(d,w)->{try{int page=Integer.parseInt(input.getText().toString())-1;if(page<0||page>=count)throw new IllegalArgumentException();comic.page=page;comic.scroll=0;comic.pageFraction=0;reusePreparedAssets=true;loadChapter();}catch(Exception e){Toast.makeText(this,"Введите номер от 1 до "+count,Toast.LENGTH_SHORT).show();}}).show();return;
        }
        String[] titles=new String[chapters.size()];int[] counts=new int[chapters.size()];
        for(int i=0;i<chapters.size();i++){titles[i]=chapters.get(i).title;counts[i]=ComicLibrary.chapterPages(chapters.get(i));}
        int pages; synchronized(currentAssets){pages=currentAssets.size();}
        UiNavigationSheet.showComicChapters(this,titles,counts,comic.chapter,comic.page,pages,n->{comic.chapter=n;comic.pendingChapterEnd=false;comic.page=0;comic.scroll=0;comic.pageFraction=0;loadChapter();});
    }

    private void maybeCompleteComic(){int count; synchronized(currentAssets){count=currentAssets.size();}if(count>0&&comic.chapter==chapters.size()-1&&comic.page==count-1)ChteicoStore.completeComic(this,comic.uri);}
    private void startDeferredIndex(){
        if(indexStarted||comic==null||chapters.isEmpty()||isFinishing()||isDestroyed())return;
        indexStarted=true;final String openedUri=comic.uri;
        final ComicLibrary.Comic snapshot=ComicLibrary.Comic.read(comic.json());
        final ArrayList<ComicLibrary.Chapter> discovered=new ArrayList<>(chapters);
        indexWorker=new Thread(()->{
            ComicLibrary.indexCounts(getApplicationContext(),snapshot,discovered);
            if(Thread.currentThread().isInterrupted())return;
            final ComicLibrary.Comic latest=ComicLibrary.find(getApplicationContext(),openedUri);
            runOnUiThread(()->{if(isDestroyed()||isFinishing()||comic==null||!openedUri.equals(comic.uri))return;
                if(latest!=null&&!latest.pageCounts.isEmpty()){comic.pageCounts=new ArrayList<>(latest.pageCounts);updateChapterButton();}});
        },"comic-index");indexWorker.setPriority(Thread.MIN_PRIORITY);indexWorker.start();
    }
    private void loadChapter(){
        if(web==null) return;
        if(chapterWorker!=null)chapterWorker.interrupt();
        if(chapters.isEmpty()){
            String msg = "pdf".equals(comic.kind)?"Не удалось открыть PDF: файл повреждён, защищён паролем или недоступен":ComicLibrary.isArchiveKind(comic.kind) ? "Комикс не содержит изображений или архив не удалось прочитать" : "В папке нет HTML-файлов или изображений";
            showComicLoading(false,false);
            web.loadData("<p style='padding:16px'>"+msg+"</p>","text/html","UTF-8");
            return;
        }
        comic.chapter=Math.max(0,Math.min(comic.chapter,chapters.size()-1));
        // Retain existing assets until the prepared replacement is ready.
        comic.pageTotal=comic.chapter<comic.pageCounts.size()?Math.max(0,comic.pageCounts.get(comic.chapter)):0;
        final ComicLibrary.Chapter chapter=chapters.get(comic.chapter);final int token=++generation;
        final ArrayList<PageAsset> reusable;
        synchronized(currentAssets){reusable=reusePreparedAssets&&assetsChapter==comic.chapter&&!currentAssets.isEmpty()?new ArrayList<>(currentAssets):null;}
        reusePreparedAssets=false;lastProgressEventAt=0L;
        comic.chapterId=chapter.identity();
        updateChapterButton();
        final int previousScroll=comic.scroll,previousPage=comic.pendingChapterEnd?Integer.MAX_VALUE:comic.page,mode=comic.mode;
        final boolean hasPrev=comic.chapter>0,hasNext=comic.chapter+1<chapters.size();
        final int accent=ReaderButtonColors.accent(this,0xff915439),surface=UiColorScheme.neutral(this);
        final double previousFraction=ComicRestorePolicy.clampFraction(comic.pageFraction);
        restoringScroll=previousScroll;restoringIndex=previousPage;restoringFraction=ComicRestorePolicy.clampFraction(comic.pageFraction);
        restoringToken=token;restoringPage=true;restoreInterruptedByTouch=false;restoreAttempt=0;restoreFailed=false;visualPending=false;
        if(comicLoading!=null){comicLoading.setOnClickListener(null);comicLoading.setClickable(false);comicLoading.setText(previousPage==Integer.MAX_VALUE?"Открывается предыдущая глава…":"Загрузка страницы…");showComicLoading(true,true);}
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("COMIC_OPEN_START","token="+token+" chapter="+comic.chapter+" page="+previousPage);}
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("COMIC_RESTORE","POSITION_LOADED chapter="+comic.chapter+
            " page="+previousPage+" scroll="+previousScroll+" token="+token);}
        persist();
        web.animate().cancel();
        // A visible WebView can complete its compositor callback without a user gesture.
        web.setAlpha(1f);
        chapterWorker=new Thread(() -> {
            try {
                PreparedChapter ready=buildChapterHtml(chapter,mode,token,previousPage,previousScroll,previousFraction,hasPrev,hasNext,accent,surface,reusable);
                if(Thread.currentThread().isInterrupted()||token!=generation)return;
                runOnUiThread(() -> {if(token!=generation||isFinishing()||isDestroyed())return;
                    generations.put(token,ready.assets);
                    // Keep only the current and immediately previous generation.
                    for(Integer old:generations.keySet())if(old<token-1)generations.remove(old);
                    synchronized(currentAssets){currentAssets.clear();currentAssets.addAll(ready.assets);assetsChapter=comic.chapter;}
                    if(previousPage==Integer.MAX_VALUE){comic.page=ready.assets.size()-1;comic.pendingChapterEnd=false;restoringIndex=comic.page;persist();}
                    updateChapterButton();
                    {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("COMIC_ASSETS_READY","token="+token+" count="+ready.assets.size());}
                    web.loadDataWithBaseURL("https://comic.local/chapter/"+token+"/",ready.html,"text/html","UTF-8",null);
                    web.postDelayed(()->comicRestoreError(token,"COMIC_RESTORE_TIMEOUT","Страница не загрузилась. Повторить"),12000L);
                    // Restoration is acknowledged by ComicRestore after layout.
                    // No delayed unconditional scroll can override a user gesture.
                });
            } catch(Exception e){runOnUiThread(()->{if(token!=generation||isDestroyed()||isFinishing())return;
                    comicRestoreError(token,"COMIC_IMAGE_ERROR","Ошибка открытия главы. Повторить");
                    Toast.makeText(this,"Ошибка открытия главы: "+e.getMessage(),Toast.LENGTH_LONG).show();});}
        },"comic-open");chapterWorker.start();
    }

    private PreparedChapter buildChapterHtml(ComicLibrary.Chapter chapter,int mode,int token,int targetPage,int targetScroll,double targetFraction,boolean hasPrev,boolean hasNext,int accent,int surface,ArrayList<PageAsset> reusable) throws Exception {
        ArrayList<PageAsset> assets=reusable!=null?reusable:"html".equals(chapter.type)
            ?prepareHtmlAssets(chapter):"pdf".equals(chapter.type)?preparePdfAssets(chapter,token):prepareImageAssets(chapter);
        if(assets.isEmpty())throw new java.io.IOException("Нет изображений");
        int target=Math.max(0,Math.min(targetPage,assets.size()-1));
        // Read only image headers, not decoded pixels. Reserve preceding feed heights
        // to position a restored page before the lazy images have been fetched.
        try(MediaFactsCache cache=new MediaFactsCache(getApplicationContext())){
            // Prioritize the restored page and immediate neighbours. The feed needs
            // every preceding height; page mode already has fixed viewport geometry.
            for(int i=Math.max(0,target-2);i<=Math.min(assets.size()-1,target+2);i++){
                if(token!=generation||Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();readImageBounds(assets.get(i),cache);
            }
            if(mode!=0)for(int i=0;i<assets.size();i++){
                if(token!=generation||Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();readImageBounds(assets.get(i),cache);
            }
        }
        if(token!=generation||Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();
        nextComicWork=hasNext?null:NextWorkResolver.next(getApplicationContext(),"comic",comic.uri);
        if(token!=generation||Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();
        return new PreparedChapter(renderCurrentAssets(assets,mode,token,target,targetScroll,targetFraction,hasPrev,hasNext,accent,surface),assets);
    }
    private void readImageBounds(PageAsset asset,MediaFactsCache cache){
        if(asset.width>0&&asset.height>0)return;
        try{
            if(asset.pdf!=null){int[] dim=asset.pdf.dimensions(asset.pdfPage,cache);asset.width=dim[0];asset.height=dim[1];return;}
            Uri uri=asset.localFile==null?asset.cachedUri:Uri.fromFile(asset.localFile);
            if(uri==null&&asset.tree!=null&&asset.relativePath!=null){DocumentFile f=lookup(asset.tree,asset.relativePath);if(f!=null&&f.isFile())asset.cachedUri=uri=f.getUri();}
            if(uri==null)return;
            String revision=MediaFactsCache.revision(getApplicationContext(),uri);
            long[] saved=cache.get("image",uri.toString(),revision);
            if(saved!=null&&saved[0]>0&&saved[1]>0&&saved[0]<=Integer.MAX_VALUE&&saved[1]<=Integer.MAX_VALUE){asset.width=(int)saved[0];asset.height=(int)saved[1];return;}
            android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();options.inJustDecodeBounds=true;
            if(asset.localFile!=null)android.graphics.BitmapFactory.decodeFile(asset.localFile.getAbsolutePath(),options);
            else try(InputStream input=getContentResolver().openInputStream(uri)){if(input==null)return;android.graphics.BitmapFactory.decodeStream(input,null,options);}
            if(options.outWidth>0&&options.outHeight>0){asset.width=options.outWidth;asset.height=options.outHeight;cache.put("image",uri.toString(),revision,asset.width,asset.height);}
        }catch(Exception ignored){}
    }
    private ArrayList<PageAsset> prepareHtmlAssets(ComicLibrary.Chapter chapter) throws Exception {
        ByteArrayOutputStream output=new ByteArrayOutputStream();
        try(InputStream in=getContentResolver().openInputStream(chapter.htmlFile.getUri())){
            if(in==null)throw new Exception("HTML недоступен");
            byte[] buffer=new byte[8192];int total=0,n;
            while((n=in.read(buffer))!=-1){total+=n;
                if(total>4*1024*1024)throw new Exception("HTML превышает 4 МБ");output.write(buffer,0,n);}
        }
        Document doc=Jsoup.parse(new String(output.toByteArray(),java.nio.charset.StandardCharsets.UTF_8));
        ArrayList<PageAsset> pages=new ArrayList<>();
        DocumentFile tree=ComicLibrary.tree(this,comic);
        for(Element img:doc.select("img")){
            String path=img.hasAttr("data-src")?img.attr("data-src"):img.attr("src");
            if(path.isEmpty()||path.startsWith("data:")||path.contains(":")||path.startsWith("/")||path.contains(".."))continue;
            PageAsset asset=new PageAsset();asset.relativePath=path;asset.mime=guessMime(path);asset.tree=tree;
            try{asset.width=Integer.parseInt(img.attr("width"));asset.height=Integer.parseInt(img.attr("height"));}
            catch(Exception ignored){}
            pages.add(asset);
        }
        return pages;
    }
    private ArrayList<PageAsset> preparePdfAssets(ComicLibrary.Chapter chapter,int token)throws Exception {
        synchronized(pdfLock){
            if(token!=generation||Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();
            if(pdfProvider==null||!chapter.pdfUri.equals(pdfSource)){
                if(pdfProvider!=null)pdfProvider.close();pdfProvider=null;
                PdfPageProvider opened=new PdfPageProvider(getApplicationContext(),chapter.pdfUri);
                if(token!=generation||Thread.currentThread().isInterrupted()){opened.close();throw new java.io.InterruptedIOException();}
                pdfProvider=opened;pdfSource=chapter.pdfUri;
            }
            ArrayList<PageAsset> pages=new ArrayList<>();chapter.pageCount=pdfProvider.count();
            for(int i=0;i<chapter.pageCount;i++){
                if(token!=generation||Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();
                PageAsset asset=new PageAsset();asset.pdf=pdfProvider;asset.pdfPage=i;asset.mime="image/jpeg";pages.add(asset);
            }return pages;
        }
    }
    private ArrayList<PageAsset> prepareImageAssets(ComicLibrary.Chapter chapter) throws Exception {
        ArrayList<PageAsset> pages=new ArrayList<>();
        if("single_image".equals(chapter.type)){
            PageAsset asset=new PageAsset();asset.relativePath=chapter.title;asset.cachedUri=Uri.parse(comic.uri);asset.mime=guessMime(chapter.title);pages.add(asset);return pages;
        }
        ArrayList<String> imagePaths="mangalib_cbz".equals(chapter.type)
            ?MangaLibStorage.extractForReading(this,chapter.imagePaths.get(0))
            :ComicLibrary.pagesForChapter(this,comic,chapter);
        chapter.pageCount=imagePaths.size();
        DocumentFile tree=null;
        if(!"archive".equals(chapter.type)&&!"archive_tree".equals(chapter.type)
                &&!"mangalib_cbz".equals(chapter.type))tree=ComicLibrary.tree(this,comic);
        for(String path:imagePaths){
            PageAsset asset=new PageAsset();
            if("archive".equals(chapter.type)||"archive_tree".equals(chapter.type)||"mangalib_cbz".equals(chapter.type)){
                asset.localFile=new File(path);asset.mime=guessMime(path);
            }else{asset.relativePath=path;asset.mime=guessMime(path);asset.tree=tree;}
            pages.add(asset);
        }
        return pages;
    }
    private static String cssColor(int color){return String.format(Locale.ROOT,"#%06X",color&0xffffff);}
    private String renderCurrentAssets(ArrayList<PageAsset> pages,int mode,int token,int targetPage,int targetScroll,double targetFraction,boolean hasPrev,boolean hasNext,int accent,int surface){
        StringBuilder html=new StringBuilder();
        html.append("<html><head><meta name='viewport' content='width=device-width, initial-scale=1, minimum-scale=1, maximum-scale=5, user-scalable=yes'>");
        int bg=getSharedPreferences("reader",0).getInt("bg",0xfff3e7d5);
        String background=String.format(Locale.ROOT,"#%06X",bg&0xffffff);
        html.append("<style>html,body{margin:0;padding:0;background:").append(background)
            .append("}img{display:block;margin:0 auto;image-rendering:auto;}");
        if(mode==0) html.append("#pages{display:flex;overflow-x:auto;overflow-y:hidden;scroll-snap-type:x mandatory;width:100vw;height:100vh;-webkit-overflow-scrolling:touch}img{width:100vw;height:100vh;object-fit:contain;flex-shrink:0;scroll-snap-align:start}");
        else html.append("html{overflow-anchor:auto}#pages{display:block}img{width:100%;height:auto;object-fit:contain;overflow-anchor:auto}img:not([height]){aspect-ratio:auto 2/3}");
        html.append("</style></head><body><div id='pages'>");
        for(int i=0;i<pages.size();i++){
            PageAsset asset=pages.get(i);
            html.append("<img loading='").append(Math.abs(i-targetPage)<=2?"eager":"lazy").append("' ");
            if(i==targetPage)html.append("fetchpriority='high' ");
            if(asset.width>0&&asset.height>0)html.append("width='").append(asset.width)
                .append("' height='").append(asset.height).append("' ");
            if(asset.pdf!=null&&mode!=0&&asset.width>0&&asset.height>0)html.append("style='height:").append(String.format(Locale.ROOT,"%.6f",100.0*asset.height/asset.width)).append("vw' ");
            html.append(asset.pdf!=null&&Math.abs(i-targetPage)>2?"data-pdf-src='https://comic.local/chapter/":"src='https://comic.local/chapter/").append(token).append("/page/").append(i).append("'>");
        }
        TaggedWork next=nextComicWork;
        if(!hasNext&&next!=null){html.append("<div id='nextWork' style='box-sizing:border-box;flex:0 0 100%;scroll-snap-align:start;display:flex;align-items:center;justify-content:center;min-height:180px;padding:24px'>")
            .append("<button style='width:100%;border:0;border-radius:16px;padding:24px;background:").append(cssColor(surface)).append(";color:").append(cssColor(UiColorScheme.foreground(this))).append(";font-size:18px' onclick='ComicRestore.openNextWork(").append(token).append(")'>Следующий комикс<br><br>")
            .append(android.text.TextUtils.htmlEncode(next.title)).append("<br><br>").append(next.progress>0?"Продолжить":"Начать чтение").append(" →</button></div>");}
        html.append("</div><script>");
        html.append("function pictures(){return document.getElementById('pages').getElementsByTagName('img')}");
        if(pages.get(0).pdf!=null){
            html.append("function loadPdfNear(){var a=pictures(),n=page();for(var i=Math.max(0,n-2);i<=Math.min(a.length-1,n+3);i++){var im=a[i],url=im.getAttribute('data-pdf-src');if(url){im.src=url;im.removeAttribute('data-pdf-src')}}}window.addEventListener('scroll',loadPdfNear,{passive:true});document.getElementById('pages').addEventListener('scroll',loadPdfNear,{passive:true});");
            html.append("if(window.visualViewport){var zt;visualViewport.addEventListener('resize',function(){clearTimeout(zt);zt=setTimeout(function(){var a=pictures(),n=page(),im=a[n];if(!im||!im.src)return;var u=im.src.split('?')[0],w=visualViewport.scale>2?3000:1800;if(im.src!==u+'?w='+w&&(!im.src.endsWith('?w='+w))&&(w===3000||im.src.indexOf('?')>=0))im.src=u+'?w='+w;},250)})}");
        }
        html.append("function page(){var images=pictures();if(!images.length)return 0;");
        if(mode==0)html.append("var el=document.getElementById('pages');return Math.min(images.length-1,Math.round(el.scrollLeft/Math.max(1,el.clientWidth)))");
        else html.append("var target=window.innerHeight*.3,lo=0,hi=images.length-1;while(lo<hi){var mid=(lo+hi)>>1;if(images[mid].getBoundingClientRect().bottom<target)lo=mid+1;else hi=mid}return lo");
        html.append("}");
        html.append("function positionInfo(){var n=page();var v=");
        html.append(mode==0?"document.getElementById('pages').scrollLeft":"window.scrollY");
        html.append(mode==0?";return n+'|'+Math.round(v)+'|0'}":
            ";var o=n<0?0:Math.max(0,Math.round(v-pictures()[n].offsetTop));var h=n<0?1:Math.max(1,pictures()[n].getBoundingClientRect().height);return n+'|'+o+'|'+Math.max(0,Math.min(1,o/h)).toFixed(6)}");
        html.append("function restore(offset,index,ratio){var imgs=pictures();if(!imgs.length)return;var n=Math.max(0,Math.min(index,imgs.length-1));");
        if(mode==0)html.append("var el=document.getElementById('pages');el.scrollLeft=n*el.clientWidth;");
        else {
            boolean anchored=getSharedPreferences("reader",0).getBoolean("comic_anchor_v175:"+comic.uri,false);
            html.append("window.scrollTo(0,")
                .append(anchored?"imgs[n].offsetTop+(ratio>=0?Math.round(imgs[n].getBoundingClientRect().height*ratio):Math.max(0,offset))":"offset>0?offset:imgs[n].offsetTop")
                .append(");");
        }
        html.append("}");
        // Geometry is reserved before image loads. Restore the page anchor immediately;
        // never force downloads of all preceding pages or do repeated scrollTo loops.
        html.append("function restoreWhenReady(offset,index,ratio,token){var imgs=pictures(),n=Math.max(0,Math.min(index,imgs.length-1));");
        html.append("for(var i=Math.max(0,n-1);i<=Math.min(imgs.length-1,n+2);i++)imgs[i].loading='eager';");
        html.append("if(window.__comicRestoreStarted||window.__comicRestoreCancelled||(window.ComicRestore&&!ComicRestore.canRestore(token)))return;window.__comicRestoreStarted=true;var img=imgs[n];if(!img)return;");
        html.append("function fail(){if(!window.__comicRestoreCancelled&&window.ComicRestore)ComicRestore.onImageError(token,n)};");
        html.append("function ready(){if(window.__comicRestoreCancelled||(window.ComicRestore&&!ComicRestore.canRestore(token)))return;if(!img.naturalWidth||!img.naturalHeight){fail();return;}if(window.ComicRestore)ComicRestore.onImageReady(token,n,img.naturalWidth,img.naturalHeight);requestAnimationFrame(function(){if(window.__comicRestoreCancelled||(window.ComicRestore&&!ComicRestore.canRestore(token)))return;restore(offset,index,ratio);requestAnimationFrame(function(){if(!window.__comicRestoreCancelled&&window.ComicRestore)ComicRestore.onPositionRestored(token);});});}");
        html.append("function loaded(){if(typeof img.decode==='function'){img.decode().then(ready,fail)}else ready()}if(img.complete){if(img.naturalWidth)loaded();else fail()}else{img.addEventListener('load',loaded,{once:true});img.addEventListener('error',fail,{once:true});}};");
        // Native scrolls update the durable in-memory position without waiting for
        // the 600ms polling timer. The restored chapter generation is part of each event.
        html.append("function comicProgress(){var p=positionInfo().split('|');if(window.ComicRestore&&p.length>=3)ComicRestore.onPositionChanged(")
            .append(token).append(",parseInt(p[0],10),parseInt(p[1],10),parseFloat(p[2]));}");
        html.append("var progressQueued=false;function queueComicProgress(){if(progressQueued)return;progressQueued=true;setTimeout(function(){progressQueued=false;comicProgress()},120)};");
        html.append("window.addEventListener('scroll',queueComicProgress,{passive:true});document.getElementById('pages').addEventListener('scroll',queueComicProgress,{passive:true});");
        html.append("window.addEventListener('touchstart',function(){window.__comicRestoreCancelled=true},{passive:true});");
        html.append(ComicChapterPull.SCRIPT).append("installChapterPull(").append(mode).append(",").append(token)
            .append(",").append(hasPrev).append(",").append(hasNext).append(",'").append(cssColor(accent)).append("','")
            .append(cssColor(ReaderButtonColors.contrastingText(accent))).append("','").append(cssColor(surface)).append("','")
            .append(cssColor(ReaderButtonColors.contrastingText(surface))).append("');");
        // Page swipes remain native; an ACTION_UP without movement toggles the floating chrome.
        html.append("restoreWhenReady(").append(targetScroll).append(",").append(targetPage).append(",")
            .append(String.format(Locale.ROOT,"%.6f",targetFraction)).append(",").append(token).append(");");
        html.append("</script></body></html>");
        return html.toString();
    }

    @Override protected void onResume(){super.onResume();
        // Repaint toolbar chips in place; never reset the WebView, chapter or scroll position.
        int fresh=ReaderButtonColors.accent(this,0xff915439);
        if(displayedUiAccent!=fresh){displayedUiAccent=fresh;
            if(modeAction!=null){modeAction.setBackground(rounded(fresh,12));
                modeAction.setColorFilter(ReaderButtonColors.contrastingText(fresh));}
        }
        tracking=true;tracker.removeCallbacks(trackPosition);tracker.postDelayed(trackPosition,600);}
    @Override protected void onPause(){
        tracking=false;tracker.removeCallbacks(trackPosition);
        // Persist the last confirmed WebView scroll event before destruction; no
        // asynchronous onPause callback may overwrite a newer Activity's progress.
        if(comic!=null){persist();
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("COMIC_RESTORE","POSITION_SAVED reason=PAUSE chapter="+
                comic.chapter+" page="+comic.page+" offset="+comic.scroll);}
        }
        super.onPause();
    }
    @Override protected void onDestroy(){tracking=false;generation++;tracker.removeCallbacksAndMessages(null);
        if(discoveryWorker!=null)discoveryWorker.interrupt();if(indexWorker!=null)indexWorker.interrupt();if(chapterWorker!=null)chapterWorker.interrupt();
        generations.clear();synchronized(currentAssets){currentAssets.clear();}
        if(web!=null){web.stopLoading();web.destroy();web=null;}
        if(pdfProvider!=null)new Thread(()->{synchronized(pdfLock){if(pdfProvider!=null){pdfProvider.close();pdfProvider=null;}}},"pdf-close").start();super.onDestroy();}
}
