package ru.reader.rsvp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.HorizontalScrollView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends NavigationActivity {
    static class BookMeta {
        String uri = "";
        String title = "Книга";
        String author = "";
        String excerpt = "";
        String chapter = "";
        String format = "";
        int progress = 0;
        int wordCount = 0;
        int index = 0;
        int scroll = 0;
        long openedAt = 0L;

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("uri", uri);
                o.put("title", title);
                o.put("author", author);
                o.put("excerpt", excerpt);
                o.put("chapter", chapter);
                o.put("format", format);
                o.put("progress", progress);
                o.put("wordCount", wordCount);
                o.put("index", index);
                o.put("scroll", scroll);
                o.put("openedAt", openedAt);
            } catch (Exception ignored) {}
            return o;
        }

        static BookMeta fromJson(JSONObject o) {
            BookMeta m = new BookMeta();
            if (o == null) return m;
            m.uri = o.optString("uri", "");
            m.title = o.optString("title", "Книга");
            m.author = o.optString("author", "");
            m.excerpt = o.optString("excerpt", "");
            m.chapter = o.optString("chapter", "");
            m.format = o.optString("format", "");
            m.progress = o.optInt("progress", 0);
            m.wordCount = o.optInt("wordCount", 0);
            m.index = o.optInt("index", 0);
            m.scroll = o.optInt("scroll", 0);
            m.openedAt = o.optLong("openedAt", 0L);
            return m;
        }
    }

    SharedPreferences prefs;
    Handler handler = new Handler(Looper.getMainLooper());

    LinearLayout root;
    TextView wordView, progressView, speedView, modeButton, playButton;
    ScrollView normalScroll;
    TextView normalText;
    View rsvpPane;
    long lastScrollSave = 0;

    ArrayList<BookMeta> library = new ArrayList<>();
    private static final int MOVE_LIBRARY_REQUEST=12558;
    private static final int IMPORT_HTML_FOLDER_REQUEST=15901;
    private String pendingMoveKind="",pendingMoveId="";
    private Uri pendingBookImport;
    String currentUri = "";
    String title = "";
    String author = "";
    String body = "";
    String[] words = new String[0];
    int[] wordStarts = new int[0];
    int pageStart = 0, pageEnd = 0;
    static final int PAGE_CHARS = 3000;

    int index = 0, wpm = 350, display = 1, size = 34, bg = 0xfff3e7d5, fg = 0xff30221e, font = 0;
    boolean rsvp = true, playing = false;
    int normalY = 0;
    int screen = 0; // 0 home, 1 reader

    final String[] fontNames = {"Без засечек", "С засечками", "Моноширинный"};

    private int lastTickerSavedIndex=-1;
    private long lastTickerPersistMs=0;
    Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!playing) return;
            if (rsvp) {
                if (index < words.length - 1) index++; else { stop(); return; }
                updateWord();
            } else if (normalScroll != null) {
                normalScroll.smoothScrollBy(0, Math.max(2, size / 4));
                normalY = normalScroll.getScrollY();
                syncIndexFromScroll();
                if (normalScroll.getScrollY() >= Math.max(0, normalText.getHeight() - normalScroll.getHeight()) - dp(3) && pageEnd < body.length()) {
                    int found = java.util.Arrays.binarySearch(wordStarts, pageEnd);
                    index = Math.min(words.length - 1, Math.max(0, found < 0 ? -found - 2 : found));
                    updateNormalPage(true);
                }
            }
            // A stationary index must never trigger repeated whole-library JSON writes.
            long now=android.os.SystemClock.elapsedRealtime();
            if(index!=lastTickerSavedIndex && now-lastTickerPersistMs>=3000L){
                lastTickerSavedIndex=index;lastTickerPersistMs=now;saveAll();
            }
            handler.postDelayed(this, rsvp ? Math.max(60, 60000L / Math.max(1, wpm)) : 80);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ChteicoStore.markAppLaunch(this);
        ReadingStatisticsStore.initialize(this);
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        prefs = getSharedPreferences("reader", MODE_PRIVATE);
        if(b!=null){
            pendingMoveKind=b.getString("move_kind","");pendingMoveId=b.getString("move_id","");
            String imported=b.getString("pending_saf_book_import","");
            if(!imported.isEmpty())pendingBookImport=Uri.parse(imported);
        }
        loadPrefs();
        // Draw the library immediately. Do not decode and tokenize an entire book
        // merely because it was open in the previous session; ReaderActivity loads
        // and indexes it asynchronously when the user actually opens it.
        screen = 0;
        draw();
        EdgeAutoArchive.recoverAtLaunch(getApplicationContext());
        if (System.currentTimeMillis() - prefs.getLong("update_last_check", 0L) > 24L * 60 * 60 * 1000) {
            prefs.edit().putLong("update_last_check", System.currentTimeMillis()).apply();
            new UpdateManager(this).check(true);
        }
        consumeDrawerAction(getIntent());if(b==null)consumeExternalDocument(getIntent());
    }

    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        state.putString("move_kind",pendingMoveKind);
        state.putString("move_id",pendingMoveId);
        if(pendingBookImport!=null)state.putString("pending_saf_book_import",pendingBookImport.toString());
    }

    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);consumeDrawerAction(intent);consumeExternalDocument(intent);
    }
    /** Open supported documents shared by a system file manager; copy only when a durable grant is unavailable. */
    private void consumeExternalDocument(Intent intent){
        if(intent==null||!Intent.ACTION_VIEW.equals(intent.getAction())||intent.getData()==null)return;
        final Uri source=intent.getData();final String mime=intent.getType();intent.setAction(null);intent.setData(null);
        if(!"content".equals(source.getScheme())&&!"file".equals(source.getScheme()))return;
        new Thread(()->{java.io.File imported=null;try{
            String name=source.getLastPathSegment();try(android.database.Cursor cursor=getContentResolver().query(source,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){if(cursor!=null&&cursor.moveToFirst()&&cursor.getString(0)!=null)name=cursor.getString(0);}catch(Exception ignored){}
            if(name==null)name="Document";String suffix=name.lastIndexOf('.')>=0?name.substring(name.lastIndexOf('.')+1).toLowerCase(java.util.Locale.ROOT):"";
            if(!suffix.matches("pdf|txt|docx|odt")){
                if("application/pdf".equals(mime))suffix="pdf";else if("text/plain".equals(mime))suffix="txt";else if("application/vnd.openxmlformats-officedocument.wordprocessingml.document".equals(mime))suffix="docx";else if("application/vnd.oasis.opendocument.text".equals(mime))suffix="odt";else throw new java.io.IOException("Неподдерживаемый документ");
                name+="."+suffix;
            }
            name=SafeDownloadTransfer.safe(name);final boolean pdf="pdf".equals(suffix);Uri selected=source;
            boolean persisted=false;try{getContentResolver().takePersistableUriPermission(source,Intent.FLAG_GRANT_READ_URI_PERMISSION);persisted=true;}catch(Exception ignored){}
            if(!persisted){java.io.File dir=new java.io.File(getFilesDir(),"imported_documents/"+java.util.UUID.randomUUID());if(!dir.mkdirs())throw new java.io.IOException("Не удалось подготовить папку");imported=new java.io.File(dir,name);
                try(java.io.InputStream in=getContentResolver().openInputStream(source);java.io.OutputStream out=new java.io.FileOutputStream(imported)){if(in==null)throw new java.io.IOException("Файл недоступен");byte[] bytes=new byte[65536];int n;long size=0,limit=pdf?2L*1024*1024*1024:250L*1024*1024;while((n=in.read(bytes))!=-1){size+=n;if(size>limit)throw new java.io.IOException("Файл слишком большой");out.write(bytes,0,n);}if(size==0)throw new java.io.IOException("Файл пуст");}selected=Uri.fromFile(imported);
            }
            if(pdf){PdfPageProvider.pageCount(getApplicationContext(),selected);WebTransferUploadManager.registerComic(getApplicationContext(),name,selected);}else{prefs.edit().putString("text_document_format:"+selected,suffix).apply();WebTransferUploadManager.registerBook(getApplicationContext(),name,selected);}
            final Uri ready=selected;runOnUiThread(()->{if(isFinishing()||isDestroyed())return;loadPrefs();if(pdf)openComic(ready.toString());else openBook(ready.toString(),false,true);});
        }catch(Exception e){if(imported!=null)imported.delete();importError(e);}},"external-document").start();
    }
    private void consumeDrawerAction(Intent intent){
        if(intent==null)return;
        String action=intent.getStringExtra("drawer_action");
        if(action==null)return;
        intent.removeExtra("drawer_action");
        handler.post(()->showDrawerImport(action));
    }
    void showDrawerImport(String kind){
        if("book".equals(kind))showBookImportMenu();
        else if("audio".equals(kind))chooseAudioFolder();
        else if("comic".equals(kind))showComicImportMenu();
    }

    void loadPrefs() {
        wpm = prefs.getInt("wpm", 350);
        display = prefs.getInt("display", 1);
        size = prefs.getInt("size", 34);
        bg = prefs.getInt("bg", 0xfff3e7d5);
        fg = prefs.getInt("fg", 0xff30221e);
        font = prefs.getInt("font", 0);
        rsvp = prefs.getBoolean("rsvp", true);
        screen = 0;
        currentUri = prefs.getString("uri", "");
        if(WebPageImporter.temporary(this,currentUri)&&!WebPageImporter.available(this,currentUri))currentUri="";
        TranslationLinks.migrateLibrary(this);
        String canonical=TranslationLinks.canonical(this,currentUri);if(!canonical.equals(currentUri)&&TranslationLinks.sourceAvailable(this,canonical))currentUri=canonical;
        String data = prefs.getString("library", "[]");
        library.clear();
        try {
            JSONArray arr = new JSONArray(data);
            for (int i = 0; i < arr.length(); i++) {
                BookMeta m=BookMeta.fromJson(arr.optJSONObject(i));
                String webTitle=WebPageImporter.title(this,m.uri);
                m.title=BookTitleStore.title(this,BookTitleStore.TEXT,m.uri,webTitle.isEmpty()?m.title:webTitle);
                if(!WebPageImporter.temporary(this,m.uri))library.add(m);
            }
        } catch (Exception ignored) {}
    }

    void saveAll() {
        if (screen == 1 && words.length > 0) updateCurrentMeta();
        JSONArray arr = new JSONArray();
        for (BookMeta m : library) arr.put(m.toJson());
        prefs.edit()
                .putInt("wpm", wpm)
                .putInt("display", display)
                .putInt("size", size)
                .putInt("bg", bg)
                .putInt("fg", fg)
                .putInt("font", font)
                .putBoolean("rsvp", rsvp)
                .putString("uri", currentUri)
                .putString("library", arr.toString())
                .putInt("screen", screen)
                .apply();
    }

    void updateCurrentMeta() {
        if (currentUri.isEmpty() || words.length == 0 || body.isEmpty() || WebPageImporter.temporary(this,currentUri)) return;
        BookMeta m = meta(currentUri);
        if (m == null) {
            m = new BookMeta();
            m.uri = currentUri;
            library.add(0, m);
        }
        m.title = BookTitleStore.title(this,BookTitleStore.TEXT,m.uri,title.isEmpty() ? m.title : title);
        m.author = author == null ? "" : author;
        m.progress = words.length == 0 ? 0 : Math.max(0, Math.min(100, (index + 1) * 100 / Math.max(1, words.length)));
                    m.wordCount=words.length;
        m.index = index;
        m.wordCount = words.length;
        UnifiedReadingProgress.save(this,currentUri,index,words.length,m.chapter,false);
        m.scroll = normalY;
        m.chapter = findChapterForIndex(index);
        if (m.excerpt.isEmpty()) m.excerpt = excerptAroundIndex(index);
        if (m.format.isEmpty()) m.format = extensionFromUri(currentUri);
        m.openedAt = System.currentTimeMillis();
        bringFirst(m);
    }

    void bringFirst(BookMeta m) {
        library.remove(m);
        library.add(0, m);
    }

    BookMeta meta(String uri) {
        for (BookMeta m : library) if (uri.equals(m.uri)) return m;
        return null;
    }

    int bookUsage(String uri) {
        return uri == null || uri.isEmpty() ? 0 : prefs.getInt("book_usage:" + uri, 0);
    }

    void bumpBookUsage(String uri) {
        if (uri == null || uri.isEmpty()) return;
        prefs.edit().putInt("book_usage:" + uri, bookUsage(uri) + 1).apply();
    }

    int audioUsage(String id) {
        return id == null || id.isEmpty() ? 0 : prefs.getInt("audio_usage:" + id, 0);
    }

    void bumpAudioUsage(String id) {
        if (id == null || id.isEmpty()) return;
        prefs.edit().putInt("audio_usage:" + id, audioUsage(id) + 1).apply();
    }

    int audioProgress(AudioLibrary.Book book) {
        if (book == null) return 0;
        int stored = prefs.getInt("audio_progress:" + book.id, -1);
        if (stored >= 0) return Math.max(0, Math.min(100, stored));
        int count = Math.max(1, book.uris.size());
        int saved = Math.max(0, Math.min(count - 1, prefs.getInt("audio_segment:" + book.id, 0)));
        return Math.max(0, Math.min(100, saved * 100 / count));
    }

    ArrayList<BookMeta> sortedLibraryBooks() {
        ArrayList<BookMeta> sorted = new ArrayList<>(library);
        Collections.sort(sorted, (a, b) -> {
            int fav=WorkTagsStore.compare(this,"text",a.uri,b.uri);if(fav!=0)return fav;
            boolean aDone = a.progress >= 100;
            boolean bDone = b.progress >= 100;
            if (aDone != bDone) return aDone ? 1 : -1;
            int byPopularity = Integer.compare(bookUsage(b.uri), bookUsage(a.uri));
            if (byPopularity != 0) return byPopularity;
            int byRecent = Long.compare(b.openedAt, a.openedAt);
            if (byRecent != 0) return byRecent;
            return a.title.compareToIgnoreCase(b.title);
        });
        return sorted;
    }

    ArrayList<AudioLibrary.Book> sortedAudioBooks(ArrayList<AudioLibrary.Book> books) {
        ArrayList<AudioLibrary.Book> sorted = new ArrayList<>(books);
        Collections.sort(sorted, (a, b) -> {
            int fav=WorkTagsStore.compare(this,"audio",a.id,b.id);if(fav!=0)return fav;
            boolean aDone = audioProgress(a) >= 100;
            boolean bDone = audioProgress(b) >= 100;
            if (aDone != bDone) return aDone ? 1 : -1;
            int byPopularity = Integer.compare(audioUsage(b.id), audioUsage(a.id));
            if (byPopularity != 0) return byPopularity;
            return a.name.compareToIgnoreCase(b.name);
        });
        return sorted;
    }

    void openAudioBook(String id) {openAudioBook(id,false);}
    void openAudioBook(String id,boolean resumePlayback) {
        if (id == null || id.isEmpty()) return;
        prefs.edit().putString("last_media_kind","audio").apply();
        startActivity(new Intent(this, AudioPlayerActivity.class).putExtra("audio_book_id", id)
            .putExtra("count_usage", true).putExtra("resume_audio",resumePlayback));
    }

    int subduedText() { return ReadingThemeCycle.isDark(bg) ? 0xffbcb7b1 : 0xff9d948a; }

    int dp(int n) { return (int) (getResources().getDisplayMetrics().density * n + .5f); }
    Typeface type() { return ReaderFontLibrary.base(this,prefs); }
    int accent() { return ReaderButtonColors.accent(this, 0xff9A5E40); }
    int panelColor() { return prefs.getInt("panel_color", ReadingThemeCycle.isDark(bg) ? 0xff2a2d33 : 0xfffff9f1); }
    int softPanel() { return ReadingThemeCycle.isDark(bg) ? 0xff333842 : 0xfff5ede2; }
    int faintText() { return ReadingThemeCycle.isDark(bg) ? 0xffcbc6bb : 0xff6d635a; }

    void stop() { playing = false; handler.removeCallbacks(ticker); updatePlayButton(); }

    LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    void add(LinearLayout p, View c) { p.addView(c, new LinearLayout.LayoutParams(-1, -2)); }
    void add(LinearLayout p, View c, LinearLayout.LayoutParams lp) { p.addView(c, lp); }
    void pad(View v, int l, int t, int r, int b) { v.setPadding(dp(l), dp(t), dp(r), dp(b)); }
    void pad(View v, int all) { pad(v, all, all, all, all); }
    GradientDrawable shape(int fill, int radius) { GradientDrawable d = new GradientDrawable(); d.setColor(fill); d.setCornerRadius(dp(radius)); return d; }

    TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(fg);
        t.setTypeface(type(), bold ? Typeface.BOLD : Typeface.NORMAL);
        return t;
    }

    TextView buttonish(String s, int fill, int color, boolean bold) {
        TextView t = text(s, 16, bold);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(fill==accent()?ReaderButtonColors.contrastingText(fill):color);
        t.setBackground(shape(fill, 16));
        t.setClickable(true);
        t.setFocusable(true);
        pad(t, 14, 10, 14, 10);
        return t;
    }

    FrameLayout navigationSurface;
    private ScrollView homeScroll;
    private boolean touchingScreen, pendingCoverRefresh;
    private int savedHomeScrollY;
    private boolean homeEditing=false;
    /** One background metadata pass per comic in this Activity; failed SAF items do not loop. */
    private final HashSet<String> comicIndexAttempted=new HashSet<>();
    private static final int TOOLBAR_SIZE_DP=44;
    private static final int TOOLBAR_GAP_DP=5;
    private static final int COVER_CORNER_DP=14;

    void draw() {
        stop();
        if(homeScroll!=null && screen==0) savedHomeScrollY=homeScroll.getScrollY();
        root = column();
        root.setBackgroundColor(bg);
        UniversalDrawer.discard(this);
        navigationSurface = new FrameLayout(this);
        navigationSurface.addView(root,new FrameLayout.LayoutParams(-1,-1));
        setContentView(navigationSurface);
        SafeSystemBars.matchBackground(this, bg);
        if (screen == 1 && words.length > 0 && !body.isEmpty()) drawReader(); else drawHome();
    }


    void drawHome() {
        root.setPadding(dp(12), 0, dp(12), dp(8));
        LinearLayout contentWrap = column();
        ScrollView scroll = new ScrollView(this);
        homeScroll=scroll;
        scroll.setFillViewport(true);
        scroll.addView(contentWrap, new ScrollView.LayoutParams(-1, -2));
        contentWrap.setClickable(true);
        contentWrap.setOnLongClickListener(v->{if(!MenuEditPrefs.longPress(this))return false;enterHomeEditing();return true;});
        final int restoreY=savedHomeScrollY;
        scroll.post(()->{if(homeScroll==scroll)scroll.scrollTo(0,restoreY);});

        LinearLayout top = row();
        View hamburger = iconButton(R.drawable.ic_menu_lines, v -> openDrawer());
        top.addView(hamburger,new LinearLayout.LayoutParams(dp(TOOLBAR_SIZE_DP),dp(TOOLBAR_SIZE_DP)));
        TextView titleView = text(homeEditing?"Редактирование":"", 23, true);
        titleView.setTypeface(Typeface.SERIF, Typeface.BOLD);
        top.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1));
        View search = iconButton(R.drawable.ic_search, v -> showLibrarySearch());
        LinearLayout.LayoutParams searchLp=new LinearLayout.LayoutParams(dp(TOOLBAR_SIZE_DP),dp(TOOLBAR_SIZE_DP));
        searchLp.leftMargin=dp(TOOLBAR_GAP_DP);
        top.addView(search,searchLp);
        if(!MenuEditPrefs.longPress(this)){
            View editHome=iconButton(R.drawable.ic_edit_name,v->enterHomeEditing());
            editHome.setContentDescription("Редактировать главный экран");
            LinearLayout.LayoutParams editLp=new LinearLayout.LayoutParams(dp(TOOLBAR_SIZE_DP),dp(TOOLBAR_SIZE_DP));
            editLp.leftMargin=dp(TOOLBAR_GAP_DP);top.addView(editHome,editLp);
        }
        View themeButton=iconButton(ReadingThemeCycle.icon(prefs),v->{
            ReadingThemeCycle.next(prefs);bg=prefs.getInt("bg",bg);fg=prefs.getInt("fg",fg);
            saveAll();draw();
        },true);
        ((ImageView)((LinearLayout)themeButton).getChildAt(0)).setImageDrawable(ReadingThemeCycle.drawable(this,prefs));
        themeButton.setContentDescription("Тема чтения: "+ReadingThemeCycle.name(prefs)+". Следующая тема");
        LinearLayout.LayoutParams themeLp=new LinearLayout.LayoutParams(dp(TOOLBAR_SIZE_DP),dp(TOOLBAR_SIZE_DP));
        themeLp.leftMargin=dp(TOOLBAR_GAP_DP);top.addView(themeButton,themeLp);
        View importBtn = iconButton(R.drawable.ic_plus, v -> showAddMenu());
        int addAccent=accent();
        importBtn.setBackground(shape(addAccent,16));
        if(importBtn instanceof LinearLayout){
            LinearLayout iconShell=(LinearLayout)importBtn;
            if(iconShell.getChildCount()>0 && iconShell.getChildAt(0) instanceof ImageView)
                ((ImageView)iconShell.getChildAt(0)).setColorFilter(ReaderButtonColors.contrastingText(addAccent));
        }
        importBtn.setContentDescription("Добавить книгу, аудиокнигу или комикс");
        LinearLayout.LayoutParams importLp=new LinearLayout.LayoutParams(dp(TOOLBAR_SIZE_DP),dp(TOOLBAR_SIZE_DP));
        importLp.leftMargin=dp(TOOLBAR_GAP_DP);
        top.addView(importBtn,importLp);

        // Keep the navigation buttons above the scrolling library. A toolbar
        // inside ScrollView can miss clicks while the library is flinging.
        root.addView(top,new LinearLayout.LayoutParams(-1,dp(TOOLBAR_SIZE_DP)));
        if(homeEditing){
            LinearLayout commands=row();commands.setGravity(Gravity.CENTER_VERTICAL);
            TextView addBlock=buttonish("＋ Добавить элемент",softPanel(),fg,true);
            LinearLayout.LayoutParams addLp=new LinearLayout.LayoutParams(0,dp(46),1);commands.addView(addBlock,addLp);
            addBlock.setOnClickListener(v->chooseHiddenHomeBlock());
            TextView reset=buttonish("Сброс",softPanel(),fg,true);LinearLayout.LayoutParams resetLp=new LinearLayout.LayoutParams(-2,dp(46));resetLp.leftMargin=dp(8);commands.addView(reset,resetLp);
            reset.setOnClickListener(v->new SwipeDialogs.Builder(this).setTitle("Стандартный главный экран")
                .setMessage("Восстановить порядок и видимость всех элементов?")
                .setPositiveButton("Восстановить",(d,w)->{HomeSectionOrder.reset(prefs);draw();})
                .setNegativeButton("Отмена",null).show());
            TextView done=buttonish("Готово",accent(),Color.WHITE,true);LinearLayout.LayoutParams doneLp=new LinearLayout.LayoutParams(-2,dp(46));doneLp.leftMargin=dp(8);commands.addView(done,doneLp);
            done.setOnClickListener(v->{homeEditing=false;draw();});
            LinearLayout.LayoutParams commandLp=new LinearLayout.LayoutParams(-1,-2);commandLp.topMargin=dp(8);commandLp.bottomMargin=dp(12);root.addView(commands,commandLp);
        }
        LinearLayout.LayoutParams scrollLp=new LinearLayout.LayoutParams(-1,0,1);
        if(!homeEditing)scrollLp.topMargin=dp(12);
        root.addView(scroll,scrollLp);

        // External section spacing is owned by HomeSectionOrder: no leading spacer.

        final int readingStart=contentWrap.getChildCount();

        if(WebPageImporter.available(this,currentUri)){
            BookMeta temp=new BookMeta();temp.uri=currentUri;temp.title=BookTitleStore.title(this,BookTitleStore.TEXT,currentUri,WebPageImporter.title(this,currentUri));temp.wordCount=prefs.getInt("book_words:"+currentUri,0);
            add(contentWrap,continueCard(temp));
        }else if (!currentUri.isEmpty() && meta(currentUri) != null) add(contentWrap, continueCard(meta(currentUri)));
        else {
            TextView empty = text("У тебя пока нет открытой книги. Нажми «+» вверху для добавления EPUB, FB2 или HTML.", 15, false);
            empty.setTextColor(faintText());
            empty.setBackground(shape(panelColor(), 22));
            pad(empty, 16);
            add(contentWrap, empty);
        }

        final int libraryStart=contentWrap.getChildCount();
        final ArrayList<BookMeta> sortedBooks = sortedLibraryBooks();
        boolean bookExpanded=prefs.getBoolean("book_library_expanded",false);
        TextView bookToggle=buttonish(HomeSectionOrder.title(prefs,"library")+" ("+library.size()+")  ",softPanel(),fg,true);
        add(contentWrap,iconToggle(bookToggle,R.drawable.ic_audio_chapters,bookExpanded));
        LinearLayout bookDetails=column();
        add(contentWrap,bookDetails);
        bookDetails.setVisibility(bookExpanded?View.VISIBLE:View.GONE);
        // Materialize the library only once when first expanded; never rebuild
        // every card or restart asynchronous cover loads during a toggle.
        final boolean[] booksBuilt={false};
        Runnable buildBooks=()->{
            if(booksBuilt[0])return;
            booksBuilt[0]=true;
            if(library.isEmpty()){
                TextView empty=text("Здесь появятся добавленные книги с мини-обложками и сохранённым прогрессом.",15,false);
                empty.setTextColor(faintText());empty.setBackground(shape(panelColor(),22));pad(empty,16);
                add(bookDetails,empty);
            }else{
                LinearLayout libPanel=column();libPanel.setBackground(shape(panelColor(),22));
                for(int i=0;i<sortedBooks.size();i++){
                    if(i>0)libPanel.addView(divider());
                    libPanel.addView(libraryRow(sortedBooks.get(i)));
                }
                add(bookDetails,gap(8));add(bookDetails,libPanel);
            }
        };
        if(bookExpanded)buildBooks.run();
        bookToggle.setOnClickListener(v->{
            boolean opening=bookDetails.getVisibility()!=View.VISIBLE;
            prefs.edit().putBoolean("book_library_expanded",opening).apply();
            if(opening)buildBooks.run();
            bookDetails.setVisibility(opening?View.VISIBLE:View.GONE);
            setLibraryArrow(bookToggle,opening);
            bookToggle.setText(HomeSectionOrder.title(prefs,"library")+" ("+library.size()+")  ");
        });
        // Keep one consistent separation between the text and audio groups.
        // Previously 12 + 16 + 12 dp were stacked here.
        final int comicContinueStart=contentWrap.getChildCount();
        addComicContinue(contentWrap);
        final int comicStart=contentWrap.getChildCount();
        addComicSection(contentWrap);
        final int audioStart=contentWrap.getChildCount();
        final int[] audioLibraryStart={audioStart};
        java.util.ArrayList<AudioLibrary.Book> audioBooks=AudioLibrary.load(this);
        audioBooks = sortedAudioBooks(audioBooks);
        if(audioBooks.isEmpty()){
            audioLibraryStart[0]=contentWrap.getChildCount();
            boolean audioExpanded=prefs.getBoolean("audio_library_expanded",false);
            TextView audioToggle=buttonish(HomeSectionOrder.title(prefs,"audioLibrary")+" (0)  ",softPanel(),fg,true);
            add(contentWrap,iconToggle(audioToggle,R.drawable.ic_audiotheque,audioExpanded));
            TextView emptyAudio=text("Здесь появятся добавленные аудиокниги.",14,false);
            add(contentWrap,emptyAudio);
            emptyAudio.setVisibility(audioExpanded?View.VISIBLE:View.GONE);
            audioToggle.setOnClickListener(v->{
                boolean opening=emptyAudio.getVisibility()!=View.VISIBLE;
                prefs.edit().putBoolean("audio_library_expanded",opening).apply();
                emptyAudio.setVisibility(opening?View.VISIBLE:View.GONE);
                setLibraryArrow(audioToggle,opening);
                audioToggle.setText(HomeSectionOrder.title(prefs,"audioLibrary")+" (0)  ");
            });
        }
        if(!audioBooks.isEmpty()){
            String lastId=prefs.getString("audio_last_book","");
            AudioLibrary.Book recent=null;
            for(AudioLibrary.Book item:audioBooks)if(item.id.equals(lastId)){recent=item;break;}
            if(recent==null)recent=audioBooks.get(0);
            final AudioLibrary.Book lastBook=recent;
            
            LinearLayout recentCard=column();recentCard.setBackground(shape(panelColor(),22));pad(recentCard,14);
            LinearLayout recentBody=row();recentBody.setGravity(Gravity.CENTER_VERTICAL);recentCard.addView(recentBody);
            recentBody.addView(audioCover(lastBook,88),new LinearLayout.LayoutParams(dp(88),dp(88)));
            LinearLayout recentInfo=column();LinearLayout.LayoutParams ri=new LinearLayout.LayoutParams(0,-2,1);ri.leftMargin=dp(12);recentBody.addView(recentInfo,ri);
            TextView name=resumeTitle(lastBook.name);markTags(name,"audio",lastBook.id);recentInfo.addView(name);
            int chapter=Math.min(Math.max(0,prefs.getInt("audio_segment:"+lastBook.id,0)),Math.max(0,lastBook.chapters.size()-1));
            int listenProgress = audioProgress(lastBook);
            long audioMillis=Math.max(0,prefs.getInt("audio_pos:"+lastBook.id,0));
            long seconds=audioMillis/1000L;
            String audioPosition=(seconds/60)+":"+String.format(Locale.ROOT,"%02d",seconds%60);
            TextView pos=text("Глава "+(chapter+1)+"/"+Math.max(1,lastBook.uris.size())+" · "+audioPosition+" · "+listenProgress+"%",12,false);
            resumeProgress(pos);pos.setTextColor(listenProgress >= 100 ? subduedText() : faintText());recentInfo.addView(pos);
            addResumeButton(recentInfo,()->openAudioBook(lastBook.id,true),listenProgress>=100?"Слушать снова":"Продолжить",v->audioMenu(lastBook,v));
            recentCard.setOnClickListener(v->openAudioBook(lastBook.id));
            bindResumeHold(recentCard,v->audioMenu(lastBook,v));
            add(contentWrap,recentCard);
            audioLibraryStart[0]=contentWrap.getChildCount();
            boolean expanded=prefs.getBoolean("audio_library_expanded",false);
            TextView toggle=buttonish(HomeSectionOrder.title(prefs,"audioLibrary")+" ("+audioBooks.size()+")  ",softPanel(),fg,true);
            add(contentWrap,iconToggle(toggle,R.drawable.ic_audiotheque,expanded));
            LinearLayout audioDetails=column();add(contentWrap,audioDetails);
            audioDetails.setVisibility(expanded?View.VISIBLE:View.GONE);
            final int audioCount=audioBooks.size();
            final java.util.ArrayList<AudioLibrary.Book> displayAudioBooks=audioBooks;
            final boolean[] audioBuilt={false};
            Runnable buildAudio=()->{
                if(audioBuilt[0])return;
                audioBuilt[0]=true;
                LinearLayout audioList=column();audioList.setBackground(shape(panelColor(),18));
                for(int i=0;i<displayAudioBooks.size();i++){
                    AudioLibrary.Book ab=displayAudioBooks.get(i);
                    LinearLayout r=row();pad(r,12,10,12,10);
                    int listenedPercent = audioProgress(ab);
                    boolean finished = listenedPercent >= 100;
                    r.addView(audioCover(ab,82),new LinearLayout.LayoutParams(dp(82),dp(82)));
                    LinearLayout info=column();
                    TextView label=text(ab.name,16,true);label.setSingleLine(false);label.setMaxLines(2);label.setEllipsize(TextUtils.TruncateAt.END);label.setTextColor(finished ? subduedText() : fg);markTags(label,"audio",ab.id);info.addView(label);
                    int saved=prefs.getInt("audio_segment:"+ab.id,0);
                    String detailLine = finished ? "Завершено · 100% прослушано" : "Глава "+(Math.min(saved+1, Math.max(1, ab.uris.size())))+" из "+ab.uris.size()+" · "+listenedPercent+"% прослушано";
                    TextView detail=text(detailLine,12,false);detail.setTextColor(finished ? subduedText() : faintText());info.addView(detail);
                    LinearLayout.LayoutParams audioInfoLp=new LinearLayout.LayoutParams(0,dp(82),1);audioInfoLp.leftMargin=dp(10);r.addView(info,audioInfoLp);
                    View more=itemMenuButton(v->audioMenu(ab,v));
                    r.addView(more,new LinearLayout.LayoutParams(dp(38),dp(42)));
                    r.setOnClickListener(v->openAudioBook(ab.id));
                    r.setOnLongClickListener(v->true);
                    audioList.addView(r);
                    if(i!=displayAudioBooks.size()-1)audioList.addView(divider());
                }
                add(audioDetails,gap(8));
                add(audioDetails,audioList);
            };
            if(expanded)buildAudio.run();
            toggle.setOnClickListener(v->{
                boolean opening=audioDetails.getVisibility()!=View.VISIBLE;
                prefs.edit().putBoolean("audio_library_expanded",opening).apply();
                if(opening)buildAudio.run();
                audioDetails.setVisibility(opening?View.VISIBLE:View.GONE);
                setLibraryArrow(toggle,opening);
                toggle.setText(HomeSectionOrder.title(prefs,"audioLibrary")+" ("+audioCount+")  ");
            });
        }
        final int petStart=contentWrap.getChildCount();
        if(ChteicoStore.enabled(this) && prefs.getBoolean("mini_pet_on_home",true)){
            // A centered, square mini-card. Emotion changes never remeasure the pet.
            final int cardSize=182;
            FrameLayout petArea=new FrameLayout(this);
            LinearLayout.LayoutParams areaLp=new LinearLayout.LayoutParams(dp(cardSize),dp(cardSize));
            areaLp.gravity=Gravity.CENTER_HORIZONTAL;
            petArea.setBackground(shape(panelColor(),22));
            ChteicoPetView pet=new ChteicoPetView(this);
            pet.setForceNightWhenSleeping(true);
            pet.setMiniEvolutionSizing(true);
            FrameLayout.LayoutParams petLp=new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER);
            petArea.addView(pet,petLp);

            if(ChteicoStore.dead(this)){
                pet.setSleeping(true);
            }else{
            // The opaque emotion bubble is OVER the face, including its open eyes
            // on sleeping down sprites. No phrases or placeholder text on Home.
            ChteicoSpeechBubble bubble=new ChteicoSpeechBubble(this,bg,fg);
            TextView emotion=text("",16,true);
            emotion.setGravity(Gravity.CENTER);
            emotion.setMaxLines(1);
            emotion.setIncludeFontPadding(false);
            bubble.addView(emotion,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
            FrameLayout.LayoutParams bubbleLp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            bubbleLp.topMargin=dp(19);
            petArea.addView(bubble,bubbleLp);
            bubble.setElevation(dp(8));
            bubble.setVisibility(View.GONE);

            // Sleep is a local appearance state, never a change to the reader theme.
            final Boolean[] miniSleepWas=new Boolean[]{null};
            final java.util.function.Consumer<Boolean> miniSleepAppearance=sleeping->{
                if(miniSleepWas[0]!=null && miniSleepWas[0]==sleeping)return;
                miniSleepWas[0]=sleeping;
                petArea.setBackground(shape(sleeping?0xff1d2531:panelColor(),22));
                bubble.setNightAppearance(sleeping);
                emotion.setTextColor(sleeping?Color.WHITE:fg);
                pet.setSleeping(sleeping);
            };
            final EmotionTapWaves emotionRays=new EmotionTapWaves(this);
            petArea.addView(emotionRays,new FrameLayout.LayoutParams(-1,-1));
            emotionRays.setClickable(false);
            final Runnable dismissEmotion=()->bubble.setVisibility(View.GONE);
            Runnable showEmotion=()->{
                ChteicoEmotions.wake();
                miniSleepAppearance.accept(false);
                bubble.removeCallbacks(dismissEmotion);
                emotion.setTextSize(39);
                emotion.setText(ChteicoEmotions.stroke(this));
                petArea.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                emotionRays.burst();
                bubble.animate().cancel();
                bubble.setAlpha(1f);
                bubble.setVisibility(View.VISIBLE);
                bubble.postDelayed(dismissEmotion,2800);
            };
            // Keep checking the sleep state without moving the illustration. The
            // only sleep animation is cycling the number of dots in the caption.
            final Runnable[] sleepAnimation=new Runnable[1];
            sleepAnimation[0]=new Runnable(){int phase=0;
                @Override public void run(){
                    if(!petArea.isAttachedToWindow())return;
                    if(ChteicoEmotions.isSleeping()){
                        miniSleepAppearance.accept(true);
                        bubble.removeCallbacks(dismissEmotion);
                        // The full sleeping face must remain visible beside Zzz.
                        emotion.setTextSize(26);
                        emotion.setText(ChteicoEmotions.sleep(phase++));
                        bubble.animate().cancel();
                        bubble.setAlpha(1f);
                        bubble.setVisibility(View.VISIBLE);
                    }else{
                        phase=0;
                        miniSleepAppearance.accept(false);
                    }
                    petArea.postDelayed(this,850);
                }
            };
            if(ChteicoEmotions.isSleeping()){
                miniSleepAppearance.accept(true);
                emotion.setTextSize(26);
                emotion.setText(ChteicoEmotions.sleep(0));
                bubble.setVisibility(View.VISIBLE);
            }
            petArea.post(sleepAnimation[0]);
            petArea.setHapticFeedbackEnabled(true);
            // Short tap opens the pet. Swipe causes emotion without dragging;
            // system-duration hold starts drag and vibrates only on drag.
            ChteicoEmotions.attach(petArea,
                ()->{boolean wake=ChteicoEmotions.isSleeping();if(wake)ChteicoEmotions.wake();
                    bubble.removeCallbacks(dismissEmotion);startActivity(new Intent(this,ChteicoActivity.class).putExtra("wake_pet",wake));},
                ()->{if(MenuEditPrefs.longPress(this))enterHomeEditing();},showEmotion,
                v->{if(MenuEditPrefs.longPress(this))enterHomeEditing();});
            }
            TextView miniHeading=text(HomeSectionOrder.title(prefs,"pet"),14,true);
            miniHeading.setGravity(Gravity.CENTER_HORIZONTAL);
            contentWrap.addView(miniHeading,new LinearLayout.LayoutParams(-1,-2));
            contentWrap.addView(petArea,areaLp);
        }
        final int favStart=contentWrap.getChildCount();addTaggedSection(contentWrap,"favorite",true);
        final int laterStart=contentWrap.getChildCount();addTaggedSection(contentWrap,"readLater",false);
        HomeSectionOrder.apply(this,contentWrap,
            new int[]{readingStart,libraryStart,comicContinueStart,comicStart,audioStart,audioLibraryStart[0],petStart,favStart,laterStart,contentWrap.getChildCount()},
            prefs,homeEditing);
        // Navigation moved to the accessible left drawer.
    }

    private LinearLayout iconToggle(TextView toggle,int iconId,boolean expanded){
        LinearLayout row=row();row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(shape(softPanel(),14));
        ImageView image=new ImageView(this);image.setImageResource(iconId);image.setColorFilter(fg);
        LinearLayout.LayoutParams iconLp=new LinearLayout.LayoutParams(dp(27),dp(27));iconLp.leftMargin=dp(13);
        row.addView(image,iconLp);
        toggle.setBackgroundColor(Color.TRANSPARENT);
        row.addView(toggle,new LinearLayout.LayoutParams(0,dp(48),1));
        // Keep the original circular filled triangle for expanding a whole library.
        // Only individual book/audio/comic actions use the vertical three-dot icon.
        ImageView arrow=new ImageView(this);arrow.setImageResource(R.drawable.ic_library_triangle_down);
        arrow.setColorFilter(fg);
        arrow.setBackground(shape(panelColor(),50));
        arrow.setPadding(dp(8),dp(8),dp(8),dp(8));
        arrow.setRotation(expanded?180f:0f);
        arrow.setContentDescription("Развернуть или свернуть библиотеку");
        LinearLayout.LayoutParams arrowLp=new LinearLayout.LayoutParams(dp(32),dp(32));
        arrowLp.rightMargin=dp(10);row.addView(arrow,arrowLp);
        toggle.setTag(arrow);
        arrow.setOnClickListener(v->toggle.performClick());
        row.setOnClickListener(v->toggle.performClick());return row;
    }
    private void setLibraryArrow(TextView toggle,boolean expanded){
        Object arrow=toggle.getTag();
        if(arrow instanceof ImageView)((ImageView)arrow).setRotation(expanded?180f:0f);
    }
    View gap(int n) { TextView t = new TextView(this); t.setHeight(dp(n)); return t; }
    View divider() { View v = new View(this); v.setBackgroundColor(ReadingThemeCycle.isDark(bg) ? 0xff3a3d43 : 0xffede4d8); v.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(1))); return v; }

    LinearLayout sectionHeader(String title, String action) {
        LinearLayout r = row();
        TextView t = text(title, 18, true);
        t.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (!action.isEmpty()) {
            TextView act = buttonish(action, softPanel(), fg, false);
            r.addView(act);
        }
        return r;
    }

    View importCard() {
        LinearLayout card = row();
        card.setBackground(shape(panelColor(), 24));
        pad(card, 14);

        TextView icon = buttonish("📄＋", softPanel(), fg, true);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(76), dp(76));
        iconLp.setMargins(0, 0, dp(14), 0);
        card.addView(icon, iconLp);

        LinearLayout info = column();
        TextView h = text("Импортировать книги", 18, true);
        info.addView(h);
        TextView p = text("Поддерживаются форматы EPUB, FB2 и HTML", 15, false);
        p.setTextColor(faintText());
        pad(p, 0, 4, 0, 6);
        info.addView(p);
        LinearLayout badges = row();
        badges.addView(badge("EPUB", 0xffdfead1, 0xff345a20));
        badges.addView(space(8));
        badges.addView(badge("FB2", 0xffdbe7f7, 0xff355381));
        badges.addView(space(8));
        badges.addView(badge("HTML", 0xfff6e3c8, 0xff8a5421));
        info.addView(badges);
        card.addView(info, new LinearLayout.LayoutParams(0, -2, 1));

        card.setOnClickListener(v -> pick());
        return card;
    }

    View space(int n) { TextView t = new TextView(this); t.setWidth(dp(n)); return t; }

    TextView badge(String s, int fill, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(14);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setBackground(shape(fill, 12));
        pad(t, 12, 6, 12, 6);
        return t;
    }

    /** The user's home-edit gesture wins over item actions. Child buttons retain their own clicks. */
    private void bindResumeHold(View card,View.OnClickListener menu){
        card.setOnLongClickListener(v->{
            if(homeEditing)return true;
            if(MenuEditPrefs.longPress(this))enterHomeEditing();else menu.onClick(v);
            return true;
        });
    }
    /** All three resume cards share the original compact book Continue button. */
    private TextView addResumeButton(LinearLayout info,Runnable action,String label,View.OnClickListener menu){
        TextView button=buttonish(label,accent(),Color.WHITE,true);
        button.setTextSize(12);button.setSingleLine(true);button.setEllipsize(TextUtils.TruncateAt.END);
        pad(button,8,6,8,6);
        LinearLayout line=row();line.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(8);info.addView(line,lp);
        line.addView(button,new LinearLayout.LayoutParams(0,-2,1));
        line.addView(itemMenuButton(menu),new LinearLayout.LayoutParams(dp(42),dp(42)));
        button.setOnClickListener(v->action.run());
        return button;
    }
    private TextView resumeTitle(String title){TextView v=text(title,15,true);v.setSingleLine(false);v.setLines(2);v.setEllipsize(TextUtils.TruncateAt.END);v.setGravity(Gravity.TOP);return v;}
    private void resumeProgress(TextView v){v.setSingleLine(false);v.setLines(2);v.setEllipsize(TextUtils.TruncateAt.END);v.setGravity(Gravity.TOP);}
    private String readingResumeStats(BookMeta m){
        String activeUri=TranslationLinks.resume(this,m.uri);boolean translated=!activeUri.equals(m.uri);
        String chapter=prefs.getString("book_shared_chapter:"+activeUri,m.chapter==null?"":m.chapter).trim();
        if(chapter.isEmpty())chapter="Глава не указана";
        int current=Math.max(1,UnifiedReadingProgress.read(prefs,activeUri,translated?0:m.index)+1);
        int total=prefs.getInt("book_words:"+activeUri,translated?0:m.wordCount>0?m.wordCount:(currentUri.equals(m.uri)?words.length:0));
        String position=total>0?Math.min(current,total)+"/"+total:String.valueOf(current);
        int percent=total>0?(int)Math.min(100,(long)current*100/total):Math.max(0,Math.min(100,m.progress));
        return (translated?"Перевод · ":"")+chapter+" · "+position+" · "+percent+"%";
    }
    View continueCard(BookMeta m) {
        LinearLayout card=row();card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(shape(panelColor(),22));pad(card,14);
        card.addView(coverView(m.title,m.uri),new LinearLayout.LayoutParams(dp(88),dp(88)));
        LinearLayout info=column();LinearLayout.LayoutParams infoLp=new LinearLayout.LayoutParams(0,-2,1);
        infoLp.leftMargin=dp(12);card.addView(info,infoLp);
        TextView name=resumeTitle(m.title);markTags(name,"text",m.uri);
        info.addView(name);
        TextView progress=text((m.format.toLowerCase(java.util.Locale.ROOT).matches("txt|docx|odt")?m.format.toUpperCase(java.util.Locale.ROOT)+" · ":"")+readingResumeStats(m)+(WebPageImporter.temporary(this,m.uri)?" · Временная веб-страница":""),12,false);progress.setTextColor(faintText());
        resumeProgress(progress);info.addView(progress);
        addResumeButton(info,()->openBook(m.uri,false,true),"Продолжить",v->bookMenu(m,v));
        card.setOnClickListener(v->openBook(m.uri,false,true));
        bindResumeHold(card,v->bookMenu(m,v));
        return card;
    }

    View audioCover(AudioLibrary.Book b,int side){
        android.widget.FrameLayout frame=new android.widget.FrameLayout(this);
        GradientDrawable background=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xff42342e,0xff8f624c});
        background.setCornerRadius(dp(COVER_CORNER_DP));frame.setBackground(background);frame.setClipToOutline(true);
        TextView fallback=text("♫\n"+coverTitle(b.name),12,true);fallback.setGravity(Gravity.CENTER);fallback.setTextColor(0xfff6ebdc);fallback.setMaxLines(4);
        frame.addView(fallback,new android.widget.FrameLayout.LayoutParams(-1,-1));
        android.widget.ImageView image=new android.widget.ImageView(this);image.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        image.setVisibility(View.INVISIBLE);frame.addView(image,new android.widget.FrameLayout.LayoutParams(-1,-1));
        AudioArtworkCache.request(this,b.id,b.coverUri,bitmap->{if(bitmap!=null&&!isFinishing()&&!isDestroyed()){image.setImageBitmap(bitmap);image.setVisibility(View.VISIBLE);}});
        return frame;
    }

    View libraryRow(BookMeta m) {
        final int side=84;
        LinearLayout row=row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        pad(row,8,7,8,7);
        row.addView(coverView(m.title,m.uri),new LinearLayout.LayoutParams(dp(side),dp(side)));
        LinearLayout info=column();
        LinearLayout.LayoutParams infoLp=new LinearLayout.LayoutParams(0,dp(side),1);
        infoLp.setMargins(dp(10),0,dp(5),0);
        boolean finished = m.progress >= 100;
        TextView titleV=text(m.title,16,true);
        titleV.setMaxLines(2);titleV.setEllipsize(TextUtils.TruncateAt.END);
        titleV.setTextColor(finished ? subduedText() : fg);
        markTags(titleV,"text",m.uri);info.addView(titleV);
        if(!m.author.isEmpty()){
            TextView auth=text(m.author,12,false);
            auth.setTextColor(finished ? subduedText() : faintText());auth.setMaxLines(1);
            auth.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(auth);
        }
        String activeUri=TranslationLinks.resume(this,m.uri);int shownProgress=m.progress;if(!activeUri.equals(m.uri)){int total=prefs.getInt("book_words:"+activeUri,0);if(total>0)shownProgress=Math.min(100,(int)((UnifiedReadingProgress.read(prefs,activeUri,0)+1L)*100/total));}
        TextView percent=text((TranslationLinks.hasTranslation(this,m.uri)?"Перевод · ":"")+(m.format.toLowerCase(java.util.Locale.ROOT).matches("txt|docx|odt")?m.format.toUpperCase(java.util.Locale.ROOT)+" · ":"") + shownProgress+"% прочитано",12,false);
        percent.setTextColor(finished ? subduedText() : faintText());
        info.addView(percent);
        row.addView(info,infoLp);
        View more=itemMenuButton(v->bookMenu(m,v));
        row.addView(more,new LinearLayout.LayoutParams(dp(38),dp(42)));
        row.setOnClickListener(v->openBook(m.uri,false,true));
        row.setOnLongClickListener(v->true); // Only the explicit ⋮ menu opens actions.
        return row;
    }

    private static final android.util.LruCache<String,android.graphics.Bitmap> BOOK_COVERS = new android.util.LruCache<>(20);
    static void invalidateBookCover(String uri){if(uri!=null)BOOK_COVERS.remove(uri);}

    View coverView(String title, String uri) {
        android.widget.FrameLayout frame=new android.widget.FrameLayout(this);
        android.widget.ImageView image=new android.widget.ImageView(this);
        image.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        image.setVisibility(View.GONE);
        frame.addView(image,new android.widget.FrameLayout.LayoutParams(-1,-1));
        LinearLayout card = column();
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xff2c241f, 0xff544033, 0xff1d1a19});
        d.setCornerRadius(dp(COVER_CORNER_DP));
        card.setBackground(d);
        pad(card, 10);
        boolean webPage=uri!=null&&!WebPageImporter.source(this,uri).isEmpty();
        if(webPage){ImageView link=new ImageView(this);link.setImageResource(R.drawable.ic_import_link);link.setColorFilter(0xffd9b87a);card.addView(link,new LinearLayout.LayoutParams(dp(26),dp(26)));}
        TextView moon = new TextView(this);
        moon.setText(webPage?"WEB":"☾");
        moon.setTextSize(18);
        moon.setTextColor(0xffd9b87a);
        moon.setGravity(Gravity.END);
        card.addView(moon, new LinearLayout.LayoutParams(-1, -2));
        TextView cat = new TextView(this);
        cat.setText(webPage?"":"🐈");
        cat.setTextSize(18);
        cat.setTextColor(0xffd9b87a);
        card.addView(cat);
        TextView t = new TextView(this);
        t.setText(coverTitle(title));
        t.setTextSize(16);
        t.setTypeface(Typeface.SERIF, Typeface.BOLD);
        t.setTextColor(0xfff7e5c7);
        t.setGravity(Gravity.BOTTOM | Gravity.START);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1);
        card.addView(t, lp);
        frame.addView(card,new android.widget.FrameLayout.LayoutParams(-1,-1));
        // clipToOutline alone does not define the clipping outline. Give the
        // frame its own rounded background before drawing asynchronous covers.
        frame.setBackground(shape(0xff30241e,COVER_CORNER_DP));
        frame.setClipToOutline(true);
        if(uri!=null && !uri.isEmpty()){
            android.graphics.Bitmap cached=BOOK_COVERS.get(uri);
            if(cached!=null){image.setImageBitmap(cached);image.setVisibility(View.VISIBLE);frame.bringChildToFront(image);return frame;}
            new Thread(()->{
                byte[] bytes=CoverLoader.get(getApplicationContext(),uri);
                if(bytes==null)return;
                android.graphics.BitmapFactory.Options opts=new android.graphics.BitmapFactory.Options();
                opts.inJustDecodeBounds=true;
                android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
                opts.inSampleSize=Math.max(1,Math.max(opts.outWidth/400,opts.outHeight/600));
                opts.inJustDecodeBounds=false;
                android.graphics.Bitmap bmp=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
                if(bmp!=null){BOOK_COVERS.put(uri,bmp);runOnUiThread(()->{if(frame.isAttachedToWindow()){image.setImageBitmap(bmp);image.setVisibility(View.VISIBLE);frame.bringChildToFront(image);}});}
            }).start();
        }
        return frame;
    }

    String coverTitle(String t) {
        if (t == null || t.trim().isEmpty()) return "Книга";
        String[] parts = t.trim().split("\\s+");
        if (parts.length == 1) return parts[0];
        return parts[0] + "\n" + parts[1];
    }

    View progressBar(int percent) {
        LinearLayout box = row();
        box.setBackground(shape(bg == 0xff1e2025 ? 0xff3c4149 : 0xffeadfce, 99));
        LinearLayout fill = new LinearLayout(this);
        fill.setBackground(shape(accent(), 99));
        int width = Math.max(dp(18), dp(180) * Math.max(0, Math.min(100, percent)) / 100);
        box.addView(fill, new LinearLayout.LayoutParams(width, dp(8)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(8));
        lp.topMargin = dp(3); lp.bottomMargin = dp(3);
        box.setLayoutParams(lp);
        return box;
    }

    View themePanel() {
        LinearLayout panel = column();
        panel.setBackground(shape(panelColor(), 24));
        pad(panel, 14);
        TextView h = text("Тема чтения", 18, true); panel.addView(h);
        TextView p = text("Выбери комфортный стиль для чтения", 14, false); p.setTextColor(faintText()); panel.addView(p);
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = row();
        row.addView(themeChip("Светлая", 0xffffffff, 0xff202020, () -> { bg = 0xffffffff; fg = 0xff202020; saveAll(); draw(); }));
        row.addView(space(8));
        row.addView(themeChip("Сепия", 0xfff3e7d5, 0xff30221e, () -> { bg = 0xfff3e7d5; fg = 0xff30221e; saveAll(); draw(); }));
        row.addView(space(8));
        row.addView(themeChip("Ночная", 0xff1e2025, 0xffe8e5db, () -> { bg = 0xff1e2025; fg = 0xffe8e5db; saveAll(); draw(); }));
        row.addView(space(8));
        row.addView(themeChip("Мягкая", 0xffdfe9d9, 0xff223a29, () -> { bg = 0xffdfe9d9; fg = 0xff223a29; saveAll(); draw(); }));
        hsv.addView(row);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(10);
        panel.addView(hsv, lp);
        return panel;
    }

    TextView themeChip(String name, int fill, int textColor, Runnable action) {
        TextView t = new TextView(this);
        t.setText(name);
        t.setTextSize(15);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(textColor);
        t.setBackground(shape(fill, 18));
        pad(t, 18, 14, 18, 14);
        t.setMinWidth(dp(118));
        t.setOnClickListener(v -> action.run());
        return t;
    }

    View bottomNav(int active) {
        LinearLayout nav = row();
        nav.setBackground(shape(panelColor(), 22));
        pad(nav, 6);
        nav.addView(navItem("📚", "Библиотека", active == 0, v -> { screen = 0; saveAll(); draw(); }), new LinearLayout.LayoutParams(0, -2, 1));
        nav.addView(navItem("📖", "Чтение", active == 1, v -> { if (currentUri.isEmpty()) pick(); else { openBook(currentUri, false, true); } }), new LinearLayout.LayoutParams(0, -2, 1));
        nav.addView(navItem("🎙", "Аудиокнига", false, v -> startActivity(new Intent(this,AudioPlayerActivity.class))), new LinearLayout.LayoutParams(0, -2, 1));
        nav.addView(navItem("", "Загрузки", false, v -> startActivity(new Intent(this,DownloadActivity.class))), new LinearLayout.LayoutParams(0, -2, 1));
        nav.addView(navItem("", ChteicoStore.enabled(this)?"Чтейцо":"Статистика", false, v -> startActivity(new Intent(this,ChteicoActivity.class))), new LinearLayout.LayoutParams(0,-2,1));
        return nav;
    }

    View navItem(String icon, String label, boolean active, View.OnClickListener click) {
        LinearLayout item = column();
        item.setGravity(Gravity.CENTER);
        item.setBackground(active ? shape(softPanel(), 16) : null);
        pad(item, 6, 10, 6, 10);
        if (label.equals("Настройки") || label.equals("Библиотека") || label.equals("Чтение") || label.equals("Закладки") || label.equals("Аудиокнига") || label.equals("Загрузки") || label.equals("Чтейцо") || label.equals("Статистика")) {
            int image = label.equals("Чтейцо") ? R.drawable.ic_chteico_nav : label.equals("Статистика") ? R.drawable.ic_stats_nav : label.equals("Настройки") ? R.drawable.ic_settings :
                    label.equals("Библиотека") ? R.drawable.ic_audio_chapters : label.equals("Загрузки") ? R.drawable.ic_downloads : label.equals("Аудиокнига") ? R.drawable.ic_microphone : label.equals("Закладки") ? R.drawable.ic_bookmark : R.drawable.ic_book;
            ImageView iv = new ImageView(this);
            iv.setImageResource(image);
            iv.setColorFilter(active ? accent() : fg);
            item.addView(iv, new LinearLayout.LayoutParams(dp(23), dp(23)));
        } else {
            TextView ic = text(icon, 20, false); ic.setGravity(Gravity.CENTER); ic.setTextColor(active ? accent() : fg); item.addView(ic);
        }
        TextView lb = text(label, 13, active); lb.setGravity(Gravity.CENTER); lb.setTextColor(active ? accent() : fg); item.addView(lb);
        item.setOnClickListener(click);
        return item;
    }

    /** Unframed vertical overflow at the end of each library item. */
    View itemMenuButton(View.OnClickListener click){
        ImageView button=new ImageView(this);
        button.setImageResource(R.drawable.ic_more_vertical);
        button.setColorFilter(fg);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setPadding(dp(7),dp(9),dp(7),dp(9));
        button.setContentDescription("Действия с произведением");
        button.setClickable(true);button.setFocusable(true);
        button.setOnClickListener(click);
        return button;
    }
    View iconButton(int drawable, View.OnClickListener click) {return iconButton(drawable,click,false);}
    View iconButton(int drawable, View.OnClickListener click, boolean keepVectorColor) {
        LinearLayout shell = row();
        shell.setGravity(Gravity.CENTER);
        shell.setBackground(shape(ReaderButtonColors.neutral(this,softPanel()), 16));
        ImageView img = new ImageView(this);
        img.setImageResource(drawable);
        if(!keepVectorColor)img.setColorFilter(ReaderButtonColors.contrastingText(ReaderButtonColors.neutral(this,softPanel())));
        shell.addView(img, new LinearLayout.LayoutParams(dp(24), dp(24)));
        shell.setClickable(true);
        shell.setFocusable(true);
        shell.setOnClickListener(click);
        return shell;
    }

    void drawReader() {
        if (words.length == 0 || body.trim().isEmpty()) {
            screen = 0;
            drawHome();
            Toast.makeText(this, "Текст книги не загружен. Открой книгу повторно.", Toast.LENGTH_LONG).show();
            return;
        }
        root.setPadding(dp(10), dp(21), dp(10), dp(7));
        LinearLayout top = row();
        TextView back = buttonish("←", softPanel(), fg, true); back.setOnClickListener(v -> { screen = 0; saveAll(); draw(); });
        top.addView(back, new LinearLayout.LayoutParams(dp(54), dp(48)));
        LinearLayout titles = column();
        TextView name = text(title.isEmpty() ? "Чтение" : title, 21, true); name.setTypeface(Typeface.SERIF, Typeface.BOLD); name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END); titles.addView(name);
        if (!author.isEmpty()) { TextView au = text(author, 14, false); au.setTextColor(faintText()); titles.addView(au); }
        top.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        TextView mark = buttonish("⭐", softPanel(), fg, false); mark.setOnClickListener(v -> bookmark());
        top.addView(mark, new LinearLayout.LayoutParams(dp(54), dp(48)));
        add(root, top);

        LinearLayout modeRow = row();
        TextView chapter = text(findChapterForIndex(index), 15, true);
        chapter.setEllipsize(TextUtils.TruncateAt.END); chapter.setSingleLine(true);
        modeRow.addView(chapter, new LinearLayout.LayoutParams(0, -2, 1));
        TextView mode = buttonish(rsvp ? "📖 Обычное чтение" : "⚡ Скорочтение", softPanel(), fg, false);
        modeButton = mode; mode.setOnClickListener(v -> toggleMode());
        modeRow.addView(mode);
        add(root, modeRow);
        add(root, divider());
        add(root, gap(8));

        LinearLayout controls = row();
        controls.setGravity(Gravity.CENTER);
        controls.setBackground(shape(panelColor(), 22));
        pad(controls, 12, 10, 12, 10);
        LinearLayout.LayoutParams ctlp = new LinearLayout.LayoutParams(-1, -2); ctlp.topMargin = dp(8);
        root.addView(controls, ctlp);
        LinearLayout.LayoutParams sideLp = new LinearLayout.LayoutParams(dp(72), dp(70));
        sideLp.rightMargin = dp(10);
        controls.addView(circleButton("‹", softPanel(), fg, v -> step(-1)), sideLp);
        TextView play = circleButton("▶", accent(), 0xffffffff, v -> { if (playing) stop(); else { playing = true; handler.post(ticker); } updatePlayButton(); });
        playButton = play;
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(dp(96), dp(76));
        controls.addView(play, playLp);
        LinearLayout.LayoutParams sideRightLp = new LinearLayout.LayoutParams(dp(72), dp(70));
        sideRightLp.leftMargin = dp(10);
        controls.addView(circleButton("›", softPanel(), fg, v -> step(1)), sideRightLp);

        LinearLayout speedPanel = column();
        speedPanel.setBackground(shape(panelColor(), 22));
        pad(speedPanel, 14);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(-1, -2); spLp.topMargin = dp(8);
        root.addView(speedPanel, spLp);
        speedView = text("Скорость чтения", 15, false);
        speedPanel.addView(speedView);
        SeekBar seek = new SeekBar(this);
        seek.setMax(900);
        seek.setProgress(wpm - 100);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean from) { wpm = p + 100; updateSpeedLabel(); saveAll(); }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        speedPanel.addView(seek);NumericSettingInput.bind(speedView,seek,"Скорость чтения, слов/мин",100,1,1);

        LinearLayout footer = row();
        TextView wordsAction = buttonish("Показ слов", softPanel(), fg, false);
        wordsAction.setOnClickListener(v -> displayDialog());
        LinearLayout.LayoutParams wordsLp = new LinearLayout.LayoutParams(0, dp(46), 1);
        footer.addView(wordsAction, wordsLp);
        LinearLayout.LayoutParams footerLp = new LinearLayout.LayoutParams(-1, -2);
        footerLp.topMargin = dp(6);
        root.addView(footer, footerLp);

        // The reader owns all remaining vertical space. FrameLayout ensures that
        // whichever reading mode is visible always has a non-zero, full-size viewport.
        FrameLayout readerWrap = new FrameLayout(this);
        readerWrap.setBackground(shape(panelColor(), 24));
        readerWrap.setMinimumHeight(dp(100));
        LinearLayout.LayoutParams readerLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        root.addView(readerWrap, readerLp);

        wordView = text("", size, true);
        wordView.setGravity(Gravity.CENTER);
        wordView.setTypeface(ReaderFontLibrary.rsvp(this,prefs));
        pad(wordView, 20);
        readerWrap.addView(wordView, new FrameLayout.LayoutParams(-1, -1));
        rsvpPane = wordView;

        normalScroll = new ScrollView(this);
        normalScroll.setFillViewport(true);
        normalScroll.setVerticalScrollBarEnabled(true);
        normalText = text("", Math.max(12, (int) (size * .58f)), false);
        updateNormalPage(false);
        normalText.setTypeface(ReaderFontLibrary.selected(this,prefs));
        normalText.setLineSpacing(dp(6), 1.18f);
        pad(normalText, 18);
        normalScroll.addView(normalText, new ScrollView.LayoutParams(-1, -2));
        readerWrap.addView(normalScroll, new FrameLayout.LayoutParams(-1, -1));
        normalScroll.setOnScrollChangeListener((View.OnScrollChangeListener) (v, x, y, ox, oy) -> {
            if (rsvp || y == oy) return;
            normalY = y;
            syncIndexFromScroll();
            long now = android.os.SystemClock.uptimeMillis();
            if (now-lastScrollSave>3000 && index!=lastTickerSavedIndex){
                lastScrollSave=now;lastTickerSavedIndex=index;
                lastTickerPersistMs=android.os.SystemClock.elapsedRealtime();saveAll();
            }
        });
        normalScroll.post(() -> { if (!rsvp) normalScroll.scrollTo(0, 0); });

        showMode();
        updateSpeedLabel();
        updateWord();
    }

    void refreshReaderContent() {
        if (wordView != null) wordView.setTextSize(size);
        if (normalText != null) normalText.setTextSize(Math.max(12, (int) (size * .58f)));
        updateWord();
    }

    TextView circleButton(String s, int fill, int color, View.OnClickListener click) {
        TextView t = text(s, 20, true);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(color);
        t.setBackground(shape(fill, 99));
        t.setOnClickListener(click);
        return t;
    }

    void showMode() {
        if (rsvpPane == null || normalScroll == null) return;
        rsvpPane.setVisibility(rsvp ? View.VISIBLE : View.GONE);
        normalScroll.setVisibility(rsvp ? View.GONE : View.VISIBLE);
        if (modeButton != null) modeButton.setText(rsvp ? "📖 Обычное чтение" : "⚡ Скорочтение");
        updateProgress();
    }

    void toggleMode() {
        stop();
        rsvp = !rsvp;
        if (!rsvp) {
            updateNormalPage(false);
            if (normalScroll != null) normalScroll.post(() -> normalScroll.scrollTo(0, 0));
        }
        showMode();
        saveAll();
    }

    void updatePlayButton() { if (playButton != null) playButton.setText(playing ? "❚❚" : "▶"); }
    void updateSpeedLabel() { if (speedView != null) speedView.setText("Скорость чтения        " + wpm + " слов/мин"); }
    void updateProgress() { if (progressView != null) progressView.setText((index + 1) + " / " + words.length + " слов · " + ((index + 1) * 100 / Math.max(1, words.length)) + "%"); }

    void updateWord() {
        if (wordView != null && words.length > 0) {
            String current = words[Math.max(0, Math.min(index, words.length - 1))];
            String before = index > 0 ? words[index - 1] : "";
            String after = index + 1 < words.length ? words[index + 1] : "";
            String result = display == 0 ? current : (display == 1 ? before + "\n\n" + current + "\n\n" + after : current + "\n\n" + after);
            SpannableString span = new SpannableString(result);
            int begin = result.indexOf(current, display == 1 ? before.length() : 0);
            if (begin >= 0) {
                span.setSpan(new RelativeSizeSpan(1.0f), begin, begin + current.length(), 33);
                span.setSpan(new StyleSpan(Typeface.BOLD), begin, begin + current.length(), 33);
            }
            if (begin > 0) span.setSpan(new RelativeSizeSpan(.40f), 0, begin, 33);
            if (begin + current.length() < result.length()) span.setSpan(new RelativeSizeSpan(.40f), begin + current.length(), result.length(), 33);
            wordView.setText(span);
            wordView.setTextSize(size);
            wordView.setTypeface(ReaderFontLibrary.rsvp(this,prefs));
        }
        updateProgress();
    }

    // Only a small slice of an EPUB is ever set into the normal TextView.
    // Supplying the entire 500,000+ character novel caused slow UI construction
    // and could leave the screen blank before playback controls were created.
    void updateNormalPage(boolean scrollTop) {
        if (normalText == null || body == null || body.isEmpty()) return;
        int wordPos = (index >= 0 && index < wordStarts.length) ? wordStarts[index] : 0;
        // Start near the selected word without splitting a word.
        int start = Math.max(0, wordPos - 120);
        while (start > 0 && !Character.isWhitespace(body.charAt(start - 1))) start--;
        int end = Math.min(body.length(), start + PAGE_CHARS);
        while (end < body.length() && !Character.isWhitespace(body.charAt(end))) end++;
        pageStart = start;
        pageEnd = end;
        normalText.setText(body.substring(start, end));
        if (scrollTop && normalScroll != null) normalScroll.post(() -> normalScroll.scrollTo(0, 0));
    }

    void syncIndexFromScroll() {
        if (normalText == null || words.length == 0 || normalScroll == null) return;
        int range = Math.max(1, normalText.getHeight() - normalScroll.getHeight());
        int estimate = pageStart + Math.round((float) normalScroll.getScrollY() / range * Math.max(1, pageEnd - pageStart));
        int found = java.util.Arrays.binarySearch(wordStarts, estimate);
        if (found < 0) found = Math.max(0, -found - 2);
        index = Math.min(words.length - 1, found);
        updateCurrentMeta();
    }

    void step(int by) {
        if (words.length == 0) return;
        if (rsvp) {
            index = Math.max(0, Math.min(words.length - 1, index + by));
            updateWord();
        } else {
            if (normalScroll != null) {
                int range = Math.max(0, normalText.getHeight() - normalScroll.getHeight());
                if (by > 0 && normalScroll.getScrollY() < range - dp(16)) {
                    normalScroll.smoothScrollBy(0, normalScroll.getHeight() * 3 / 4);
                } else if (by < 0 && normalScroll.getScrollY() > dp(16)) {
                    normalScroll.smoothScrollBy(0, -normalScroll.getHeight() * 3 / 4);
                } else {
                    int target = by > 0 ? Math.min(body.length(), pageEnd) : Math.max(0, pageStart - PAGE_CHARS + 100);
                    int found = java.util.Arrays.binarySearch(wordStarts, target);
                    if (found < 0) found = Math.max(0, -found - 2);
                    index = Math.min(words.length - 1, found);
                    updateNormalPage(true);
                }
            }
        }
        saveAll();
    }


    /** The gesture and animated overlay now come from NavigationActivity/UniversalDrawer. */
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event){
        int action=event.getActionMasked();
        if(action==android.view.MotionEvent.ACTION_DOWN)touchingScreen=true;
        else if(action==android.view.MotionEvent.ACTION_UP||action==android.view.MotionEvent.ACTION_CANCEL){
            touchingScreen=false;
            if(pendingCoverRefresh&&!UniversalDrawer.isOpen(this))
                handler.postDelayed(this::refreshCoverAfterIdle,160);
        }
        return super.dispatchTouchEvent(event);
    }
    private void refreshCoverAfterIdle(){
        if(!pendingCoverRefresh||touchingScreen||UniversalDrawer.isOpen(this)||screen!=0)return;
        pendingCoverRefresh=false;
        draw();
    }
    private void onCoverBackfilled(){
        if(screen!=0)return;
        pendingCoverRefresh=true;
        if(!touchingScreen&&!UniversalDrawer.isOpen(this))handler.postDelayed(this::refreshCoverAfterIdle,180);
    }
    void openDrawer(){UniversalDrawer.show(this);}
    void enterHomeEditing(){if(screen!=0||homeEditing)return;homeEditing=true;draw();}
    private void chooseHiddenHomeBlock(){
        java.util.ArrayList<String> hidden=new java.util.ArrayList<>();
        for(String id:HomeSectionOrder.order(prefs))if(!HomeSectionOrder.visible(prefs,id))hidden.add(id);
        if(hidden.isEmpty()){new SwipeDialogs.Builder(this).setTitle("Добавить элемент")
            .setMessage("Все доступные элементы уже на главном экране.").setPositiveButton("Понятно",null).show();return;}
        String[] options=new String[hidden.size()];for(int i=0;i<options.length;i++)options[i]=HomeSectionOrder.title(prefs,hidden.get(i));
        new SwipeDialogs.Builder(this).setTitle("Добавить элемент")
            .setItems(options,(d,index)->{HomeSectionOrder.visible(prefs,hidden.get(index),true);draw();})
            .setNegativeButton("Отмена",null).show();
    }

    void openLastMedia(){
        String mode=prefs.getString("last_media_kind","");
        String lastAudio=prefs.getString("audio_last_book","");
        ArrayList<AudioLibrary.Book> all=AudioLibrary.load(this);
        AudioLibrary.Book found=null;for(AudioLibrary.Book b:all)if(b.id.equals(lastAudio)){found=b;break;}
        String textUri=prefs.getString("uri","");
        if("text".equals(mode)&&!textUri.isEmpty()){
            startActivity(new Intent(this,AudioPlayerActivity.class).putExtra("book_uri",textUri).putExtra("start_tts",true)
                .putExtra("word_index",prefs.getInt("index",0)));return;
        }
        if(found!=null){openAudioBook(found.id,true);return;}
        if(!textUri.isEmpty()&&"text".equals(mode)){
            startActivity(new Intent(this,AudioPlayerActivity.class).putExtra("book_uri",textUri).putExtra("start_tts",true));return;
        }
        new SwipeDialogs.Builder(this).setTitle("Добавить аудиокнигу")
            .setMessage("Последняя аудиокнига не найдена. Выбрать папку с аудиофайлами?")
            .setPositiveButton("Выбрать папку",(d,w)->chooseAudioFolder())
            .setNegativeButton("Отмена",null).show();
    }

    private static final int UNIVERSAL_FILE=12401, UNIVERSAL_FOLDER=12402;
    void showAddMenu(){
        LinearLayout content=column();pad(content,16);
        android.app.AlertDialog[] dialog=new android.app.AlertDialog[1];
        content.addView(importChoice("Веб-страница",R.drawable.ic_import_link,()->{dialog[0].dismiss();webPageDialog();}),new LinearLayout.LayoutParams(-1,dp(60)));
        LinearLayout options=row();LinearLayout.LayoutParams rowLp=new LinearLayout.LayoutParams(-1,dp(76));rowLp.topMargin=dp(12);content.addView(options,rowLp);
        LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-1,1);left.rightMargin=dp(6);
        options.addView(importChoice("Файл",R.drawable.ic_tts_document,()->{dialog[0].dismiss();pickUniversal(false);}),left);
        LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(0,-1,1);right.leftMargin=dp(6);
        options.addView(importChoice("Папка",R.drawable.ic_download_action_folder_tree,()->{dialog[0].dismiss();pickUniversal(true);}),right);
        dialog[0]=new SwipeDialogs.Builder(this).setTitle("Добавление произведения").setView(content).create();dialog[0].setCanceledOnTouchOutside(true);dialog[0].show();
    }
    private View importChoice(String label,int icon,Runnable action){
        LinearLayout line=row();line.setGravity(Gravity.CENTER);line.setBackground(shape(softPanel(),18));pad(line,8);
        ImageView image=new ImageView(this);image.setImageResource(icon);image.setColorFilter(fg);line.addView(image,new LinearLayout.LayoutParams(dp(26),dp(26)));
        TextView caption=text(label,17,true);caption.setPadding(dp(8),0,0,0);line.addView(caption,new LinearLayout.LayoutParams(-2,-2));
        line.setContentDescription(label);line.setOnClickListener(v->action.run());return line;
    }
    private void pickUniversal(boolean folder){
        Intent i=new Intent(folder?Intent.ACTION_OPEN_DOCUMENT_TREE:Intent.ACTION_OPEN_DOCUMENT);
        if(!folder){i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);}
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i,folder?UNIVERSAL_FOLDER:UNIVERSAL_FILE);
    }
    private void universalScan(Uri uri,boolean folder){
        Toast.makeText(this,"Проверяем содержимое…",Toast.LENGTH_SHORT).show();
        new Thread(()->{try{
            UniversalMediaImporter.Scan scan=UniversalMediaImporter.scan(getApplicationContext(),uri,folder);
            runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())universalChoose(uri,folder,scan);});
        }catch(Exception e){importError(e);}},"universal-scan").start();
    }
    private void importError(Exception e){runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())new SwipeDialogs.Builder(this).setTitle("Не удалось добавить").setMessage(String.valueOf(e.getMessage())).setPositiveButton("Понятно",null).show();});}
    private void universalChoose(Uri uri,boolean folder,UniversalMediaImporter.Scan scan){
        int kinds=scan.kinds();if(kinds==0){importError(new java.io.IOException("Нет поддерживаемых файлов"));return;}
        boolean html=(kinds&UniversalMediaImporter.HTML)!=0;
        java.util.ArrayList<String> labels=new java.util.ArrayList<>();java.util.ArrayList<Integer> ids=new java.util.ArrayList<>();
        if((kinds&UniversalMediaImporter.BOOK)!=0||html){labels.add(DrawerMenuStore.name(this,"reading"));ids.add(UniversalMediaImporter.BOOK);}
        if((kinds&UniversalMediaImporter.AUDIO)!=0){labels.add(DrawerMenuStore.name(this,"audio"));ids.add(UniversalMediaImporter.AUDIO);}
        if((kinds&UniversalMediaImporter.COMIC)!=0||html){labels.add(DrawerMenuStore.name(this,"comic"));ids.add(UniversalMediaImporter.COMIC);}
        if(labels.size()==1){universalRoute(uri,folder,scan,ids.get(0));return;}
        new SwipeDialogs.Builder(this).setTitle(folder&&((kinds&UniversalMediaImporter.AUDIO)!=0||(kinds&UniversalMediaImporter.BOOK)!=0)?"Выберите тип файлов для импорта":"Куда добавить?").setItems(labels.toArray(new String[0]),(d,n)->universalRoute(uri,folder,scan,ids.get(n)))
            .setNegativeButton("Отмена",null).show();
    }
    private void universalRoute(Uri uri,boolean folder,UniversalMediaImporter.Scan scan,int kind){
        if(kind==UniversalMediaImporter.BOOK&&!folder){
            // Preserve the existing Book destination / explicit no-copy workflow.
            handleBookSelection(uri);return;
        }
        if(kind==UniversalMediaImporter.BOOK&&folder&&!scan.html.isEmpty()&&scan.books.isEmpty()){importHtmlFolder(uri);return;}
        if(kind==UniversalMediaImporter.AUDIO&&folder&&scan.nested){
            String audio=DrawerMenuStore.name(this,"audio");new SwipeDialogs.Builder(this).setTitle(audio)
                .setItems(new String[]{"Одна папка — одно произведение","Отдельные произведения"},(d,n)->universalCommit(uri,folder,scan,kind,n==1)).setNegativeButton("Отмена",null).show();return;
        }
        if(kind==UniversalMediaImporter.COMIC&&!folder&&!scan.html.isEmpty()){
            new SwipeDialogs.Builder(this).setTitle(DrawerMenuStore.name(this,"comic")).setMessage("Для HTML-главы необходим доступ к соседним изображениям. Выберите папку произведения.")
                .setPositiveButton("Папка",(d,w)->pickUniversal(true)).setNegativeButton("Отмена",null).show();return;
        }
        universalCommit(uri,folder,scan,kind,false);
    }
    private void universalCommit(Uri uri,boolean folder,UniversalMediaImporter.Scan scan,int kind,boolean separate){
        new Thread(()->{try{
            if(kind==UniversalMediaImporter.AUDIO)UniversalMediaImporter.audio(getApplicationContext(),uri,scan,folder,separate);
            else if(kind==UniversalMediaImporter.COMIC)UniversalMediaImporter.comic(getApplicationContext(),uri,folder,scan);
            java.util.ArrayList<BookMeta> added=new java.util.ArrayList<>();
            if(kind==UniversalMediaImporter.BOOK){
                for(androidx.documentfile.provider.DocumentFile f:scan.books){BookMeta m=new BookMeta();m.uri=f.getUri().toString();m.title=ComicLibrary.safeName(f);m.format=extensionFromUri(m.title).toUpperCase(java.util.Locale.ROOT);added.add(m);}
                if(!scan.html.isEmpty()){HtmlFolderLibrary.Result result=HtmlFolderLibrary.importFolder(getApplicationContext(),uri);BookMeta m=new BookMeta();m.uri=result.uri;m.title=result.title;m.format="HTML";added.add(m);}
            }
            runOnUiThread(()->{if(isFinishing()||isDestroyed())return;loadPrefs();for(BookMeta m:added)if(meta(m.uri)==null)library.add(m);saveAll();draw();Toast.makeText(this,"Добавлено в библиотеку",Toast.LENGTH_SHORT).show();});
        }catch(Exception e){importError(e);}},"universal-import").start();
    }
    private void webPageDialog(){
        android.widget.EditText address=new android.widget.EditText(this);address.setSingleLine(true);address.setHint("https://…");address.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
        LinearLayout box=column();pad(box,16);box.addView(address,new LinearLayout.LayoutParams(-1,-2));
        new SwipeDialogs.Builder(this).setTitle("Веб-страница").setView(box).setNegativeButton("Отмена",null).setPositiveButton("Открыть",(d,w)->openWebPage(address.getText().toString())).show();
    }
    private void openWebPage(String address){
        Toast.makeText(this,"Загружаем веб-страницу…",Toast.LENGTH_SHORT).show();
        new Thread(()->{try{
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("WEB_OPEN_START","source=manual");}
            Uri page=WebPageImporter.open(getApplicationContext(),address);
            BookLoader.Book parsed=BookLoader.load(getApplicationContext(),page);
            String resolvedTitle=WebPageImporter.resolveTitle(getApplicationContext(),page.toString());
            if(!resolvedTitle.isEmpty())parsed.title=resolvedTitle;
            runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()&&!WebPageImporter.source(this,page.toString()).isEmpty()){loadPrefs();if(!WebPageImporter.temporary(this,page.toString())&&meta(page.toString())==null){BookMeta m=new BookMeta();m.uri=page.toString();m.title=parsed.title;m.format="HTML";m.wordCount=ReadingWordMap.parse(parsed.text).size();library.add(0,m);saveAll();}openBook(page.toString(),true,true);}});
        }catch(Exception e){runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())new SwipeDialogs.Builder(this).setTitle("Не удалось открыть веб-страницу").setMessage(String.valueOf(e.getMessage())).setNegativeButton("Закрыть",null).setPositiveButton("В браузере",(d,w)->openWebOriginal(address)).show();});}},"web-page-import").start();
    }
    private void openWebOriginal(String address){try{Uri uri=Uri.parse(address.trim());if(!"https".equalsIgnoreCase(uri.getScheme())&&!"http".equalsIgnoreCase(uri.getScheme()))return;startActivity(new Intent(Intent.ACTION_VIEW,uri));}catch(Exception e){importError(e);}}

    /** + -> Книгу -> Импортировать папку с HTML. */
    private void showBookImportMenu(){
        new SwipeDialogs.Builder(this).setTitle("Добавить книгу")
            .setItems(new String[]{"Выбрать EPUB / FB2 / HTML / TXT / DOCX / ODT", "Импортировать папку с HTML"},(d,which)->{
                if(which==0)pick();
                else{
                    Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        |Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                    startActivityForResult(intent,IMPORT_HTML_FOLDER_REQUEST);
                }
            }).setNegativeButton("Отмена",null).show();
    }
    private void importHtmlFolder(Uri tree){
        Toast.makeText(this,"Импорт HTML-глав в библиотеку…",Toast.LENGTH_LONG).show();
        new Thread(()->{
            try{
                HtmlFolderLibrary.Result result=HtmlFolderLibrary.importFolder(getApplicationContext(),tree);
                runOnUiThread(()->{
                    if(isFinishing())return;
                    loadPrefs();
                    BookMeta found=meta(result.uri);
                    if(found==null){found=new BookMeta();found.uri=result.uri;library.add(0,found);}
                    found.title=BookTitleStore.title(this,BookTitleStore.TEXT,result.uri,result.title);
                    found.format="HTML";
                    saveAll();draw();
                    Toast.makeText(this,"Импортировано HTML-глав: "+result.chapterCount,Toast.LENGTH_LONG).show();
                    openBook(result.uri,false,true);
                });
            }catch(Exception error){runOnUiThread(()->{
                if(isFinishing())return;
                new SwipeDialogs.Builder(this).setTitle("Импорт HTML не завершён")
                    .setMessage(error.getMessage()+"\n\nИсходные файлы не изменены.")
                    .setPositiveButton("Понятно",null).show();
            });}
        },"html-folder-import-v159").start();
    }
    private void importComicFolder(){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent,12211);
    }
    private void showComicImportMenu(){
        new SwipeDialogs.Builder(this).setTitle("Добавить в Комиксотеку")
            .setItems(new String[]{"Папка с HTML-главами","Папка с изображениями","Папка с архивами CBZ / CBR / PDF","Выбрать PDF / CBZ / CBR файл"},(d,which)->{
                if(which==3)pickUniversal(false);else importComicFolder();
            }).setNegativeButton("Отмена",null).show();
    }
    private void openComic(String uri){startActivity(new Intent(this,ComicReaderActivity.class).putExtra("comic_uri",uri));}
    /** The comic resume card lives OUTSIDE the collapsible library and can be independently moved/hidden. */
    private ComicLibrary.Comic lastComic(ArrayList<ComicLibrary.Comic> all){
        ComicLibrary.Comic result=null;
        for(ComicLibrary.Comic c:all)if(c.opened>0&&(result==null||c.opened>result.opened))result=c;
        return result;
    }
    private static final java.util.concurrent.ExecutorService COMIC_COVER_POOL=java.util.concurrent.Executors.newFixedThreadPool(2);
    private View comicCover(ComicLibrary.Comic comic,int width,int height,boolean continueCard){
        FrameLayout frame=new FrameLayout(this);
        frame.setBackground(shape(panelColor(),COVER_CORNER_DP));
        frame.setClipToOutline(true);
        ImageView cover=new ImageView(this);
        cover.setImageResource(R.drawable.ic_comic_library);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frame.addView(cover,new FrameLayout.LayoutParams(-1,-1));
        COMIC_COVER_POOL.execute(()->{try{android.graphics.Bitmap bitmap=(continueCard?ComicCovers.continueCover(this,comic):ComicCovers.cover(this,comic));
            if(bitmap!=null)runOnUiThread(()->{if(!isFinishing()&&cover.getParent()!=null)cover.setImageBitmap(bitmap);});
        }catch(Exception ignored){}});
        return frame;
    }
    private void addComicContinue(LinearLayout host){
        ArrayList<ComicLibrary.Comic> all=ComicLibrary.list(this);
        ComicLibrary.Comic recent=lastComic(all);
        if(recent==null)return;
        LinearLayout card=column();card.setBackground(shape(panelColor(),22));pad(card,14);
        LinearLayout content=row();content.setGravity(Gravity.CENTER_VERTICAL);card.addView(content);
        content.addView(comicCover(recent,88,88,true),new LinearLayout.LayoutParams(dp(88),dp(88)));
        LinearLayout info=column();LinearLayout.LayoutParams detailLp=new LinearLayout.LayoutParams(0,-2,1);
        detailLp.leftMargin=dp(12);content.addView(info,detailLp);
        TextView name=resumeTitle(recent.title);markTags(name,"comic",recent.uri);info.addView(name);
        TextView progress=text(("pdf".equals(recent.kind)?"PDF · ":"")+recent.compactProgress().replace("Страница ","Стр. ").replace("Стр ","Стр. "),12,false);progress.setTextColor(faintText());resumeProgress(progress);info.addView(progress);
        addResumeButton(info,()->openComic(recent.uri),"Продолжить",v->comicMenu(recent,v));
        card.setOnClickListener(v->openComic(recent.uri));
        bindResumeHold(card,v->comicMenu(recent,v));
        add(host,card);
    }
    private void addComicSection(LinearLayout host){
        ArrayList<ComicLibrary.Comic> comics=ComicLibrary.list(this);
        comics.sort((a,b)->WorkTagsStore.compare(this,"comic",a.uri,b.uri));
        boolean expanded=prefs.getBoolean("comic_library_expanded",true);
        String label=HomeSectionOrder.title(prefs,"comic");
        TextView toggle=buttonish(label+" ("+comics.size()+")  ",softPanel(),fg,true);
        add(host,iconToggle(toggle,R.drawable.ic_comic_library,expanded));
        LinearLayout details=column();add(host,details);details.setVisibility(expanded?View.VISIBLE:View.GONE);
        final boolean[] built={false};
        Runnable build=()->{
            if(built[0])return;built[0]=true;
            if(comics.isEmpty()){
                TextView empty=text("Здесь появятся добавленные комиксы.",14,false);pad(empty,16);
                add(details,empty);return;
            }
            LinearLayout list=column();list.setBackground(shape(panelColor(),22));
            for(int i=0;i<comics.size();i++){
                ComicLibrary.Comic item=comics.get(i);
                LinearLayout line=row();line.setGravity(Gravity.CENTER_VERTICAL);pad(line,8,7,8,7);
                line.addView(comicCover(item,80,105,false),new LinearLayout.LayoutParams(dp(80),dp(105)));
                LinearLayout info=column();LinearLayout.LayoutParams infoLp=new LinearLayout.LayoutParams(0,dp(105),1);
                infoLp.setMargins(dp(10),0,dp(5),0);line.addView(info,infoLp);
                TextView title=text(item.title,16,true);title.setMaxLines(2);
                title.setEllipsize(TextUtils.TruncateAt.END);markTags(title,"comic",item.uri);info.addView(title);
                TextView progress=text(("pdf".equals(item.kind)?"PDF · ":"")+item.compactProgress().replace("Страница ","Стр. ").replace("Стр ","Стр. "),12,false);
                progress.setTextColor(faintText());info.addView(progress);
                View more=itemMenuButton(v->comicMenu(item,v));
                line.addView(more,new LinearLayout.LayoutParams(dp(38),dp(42)));
                line.setOnClickListener(v->openComic(item.uri));
                line.setOnLongClickListener(v->true);
                list.addView(line);
                if(i<comics.size()-1)list.addView(divider());
            }
            add(details,gap(8));add(details,list);
        };
        if(expanded)build.run();
        toggle.setOnClickListener(v->{boolean show=details.getVisibility()!=View.VISIBLE;
            prefs.edit().putBoolean("comic_library_expanded",show).apply();
            if(show)build.run();details.setVisibility(show?View.VISIBLE:View.GONE);
            setLibraryArrow(toggle,show);
            toggle.setText(HomeSectionOrder.title(prefs,"comic")+" ("+comics.size()+")  ");
        });
        // Archive page totals are indexed in the background; do not unzip on the UI thread.
        boolean incomplete=false;
        for(ComicLibrary.Comic item:comics)
            if(item.chapterTotal==0||item.pageCounts.size()!=item.chapterTotal||item.progressPercent()<0){incomplete=true;break;}
        if(incomplete){
            ArrayList<ComicLibrary.Comic> missing=new ArrayList<>();
            for(ComicLibrary.Comic item:comics){
                if(item.chapterTotal>0&&item.progressPercent()>=0)continue;
                if(comicIndexAttempted.add(item.uri))missing.add(item);
            }
            if(!missing.isEmpty())new Thread(()->{
                for(ComicLibrary.Comic item:missing)
                    ComicLibrary.indexCounts(getApplicationContext(),item);
                runOnUiThread(()->{if(!isFinishing()&&screen==0&&!homeEditing&&!touchingScreen)draw();});
            },"comic-count-index").start();
        }
    }
    private void confirmForget(String title,Runnable remove){
        new SwipeDialogs.Builder(this).setTitle("Убрать из библиотеки?")
            .setMessage("«"+title+"» будет убрано из списка ПРОЧиталки. Файлы на устройстве сохранятся.")
            .setPositiveButton("Убрать",(d,w)->remove.run())
            .setNegativeButton("Отмена",null).show();
    }
    private void tagActions(PalettePopupMenu menu,String type,String id){
        for(boolean favorite:new boolean[]{true,false}){boolean checked=favorite?WorkTagsStore.favorite(this,type,id):WorkTagsStore.later(this,type,id)>0;
            menu.getMenu().add(favorite?"Избранное":"Читать позже").setCheckable(true).setChecked(checked).setOnMenuItemClickListener(m->{WorkTagsStore.toggle(this,type,id,favorite);draw();return true;});}
    }
    private android.graphics.drawable.Drawable tagIcon(int res,int color,int size){android.graphics.drawable.Drawable i=getDrawable(res).mutate();i.setTint(color);i.setBounds(0,0,dp(size),dp(size));return i;}
    private void typeIcon(TextView t,TaggedWork w){t.setCompoundDrawables(tagIcon(w.icon(),fg,17),null,null,null);t.setCompoundDrawablePadding(dp(6));}
    private void markTags(TextView t,String type,String id){boolean f=WorkTagsStore.favorite(this,type,id),l=WorkTagsStore.later(this,type,id)>0;if(!f&&!l)return;
        android.graphics.drawable.Drawable[] old=t.getCompoundDrawables();android.graphics.drawable.Drawable mark=tagIcon(f?R.drawable.ic_favorite:R.drawable.ic_read_later,fg,17);
        if(f&&l){android.graphics.drawable.Drawable clock=tagIcon(R.drawable.ic_read_later,fg,17);android.graphics.drawable.LayerDrawable both=new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{mark,clock});both.setLayerInset(0,0,0,dp(20),0);both.setLayerInset(1,dp(20),0,0,0);both.setBounds(0,0,dp(37),dp(17));mark=both;}
        t.setCompoundDrawables(old[0],old[1],mark,old[3]);t.setCompoundDrawablePadding(dp(6));}
    private void openTagged(TaggedWork w){if("text".equals(w.type))openBook(w.id,false,true);else if("audio".equals(w.type))openAudioBook(w.id,true);else openComic(w.id);}
    private View taggedCover(TaggedWork w){if("text".equals(w.type))return coverView(w.title,w.id);if("audio".equals(w.type)){AudioLibrary.Book b=AudioLibrary.find(this,w.id);if(b!=null)return audioCover(b,58);}else{ComicLibrary.Comic c=ComicLibrary.find(this,w.id);if(c!=null)return comicCover(c,58,76,false);}ImageView icon=new ImageView(this);icon.setImageResource(w.icon());return icon;}
    void editReadLaterQueue(){
        final ArrayList<TaggedWork> works=TaggedWork.all(this);works.removeIf(w->w.order<=0);works.sort(java.util.Comparator.comparingLong(w->w.order));
        LinearLayout list=column();pad(list,12);ScrollView scroll=new ScrollView(this);scroll.addView(list);
        final ArrayList<TaggedWork> ordered=new ArrayList<>(works);
        for(TaggedWork w:works){LinearLayout item=row();item.setGravity(Gravity.CENTER_VERTICAL);item.setTag(w);pad(item,8);item.setBackground(shape(softPanel(),12));
            TextView grip=text("⠿",24,true);item.addView(grip,new LinearLayout.LayoutParams(dp(42),dp(52)));TextView name=text(w.title,15,true);typeIcon(name,w);item.addView(name,new LinearLayout.LayoutParams(0,-2,1));add(list,item);
            grip.setOnTouchListener((v,e)->{if(e.getActionMasked()==MotionEvent.ACTION_DOWN)v.startDragAndDrop(android.content.ClipData.newPlainText("work-queue",""),new View.DragShadowBuilder(item),item,0);return true;});
            item.setOnDragListener((v,e)->{if(!(e.getLocalState() instanceof View)||((View)e.getLocalState()).getParent()!=list)return false;View source=(View)e.getLocalState();if(e.getAction()==android.view.DragEvent.ACTION_DRAG_ENTERED&&source!=item){int at=list.indexOfChild(item);list.removeView(source);list.addView(source,Math.min(at,list.getChildCount()));}return true;});
        }
        if(works.isEmpty())add(list,text("Список пока пуст",14,false));
        new SwipeDialogs.Builder(this).setTitle("Порядок очереди «Читать позже»").setView(scroll).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,w)->{ordered.clear();for(int i=0;i<list.getChildCount();i++){Object tag=list.getChildAt(i).getTag();if(tag instanceof TaggedWork)ordered.add((TaggedWork)tag);}WorkTagsStore.reorder(this,ordered);draw();}).show();
    }
    private void taggedMenu(TaggedWork w,View v){if("text".equals(w.type)){BookMeta m=meta(w.id);if(m!=null)bookMenu(m,v);}else if("audio".equals(w.type)){AudioLibrary.Book b=AudioLibrary.find(this,w.id);if(b!=null)audioMenu(b,v);}else for(ComicLibrary.Comic c:ComicLibrary.list(this))if(c.uri.equals(w.id)){comicMenu(c,v);break;}}
    private void addTaggedSection(LinearLayout host,String id,boolean favorite){
        if(!HomeSectionOrder.visible(prefs,id)&&!homeEditing)return;
        ArrayList<TaggedWork> works=TaggedWork.all(this);works.removeIf(w->favorite?!w.favorite:w.order<=0);
        if(!favorite)works.sort(java.util.Comparator.comparingLong(w->w.order));else works.sort((a,b)->a.title.compareToIgnoreCase(b.title));
        String key="tag_expanded:"+id;boolean expanded=prefs.getBoolean(key,false);TextView toggle=buttonish(HomeSectionOrder.title(prefs,id)+" ("+works.size()+")  ",softPanel(),fg,true);
        add(host,iconToggle(toggle,favorite?R.drawable.ic_favorite:R.drawable.ic_read_later,expanded));LinearLayout details=column();add(host,details);details.setVisibility(expanded?View.VISIBLE:View.GONE);
        Runnable build=()->{if(details.getChildCount()>0)return;for(TaggedWork w:works){LinearLayout line=row();line.setGravity(Gravity.CENTER_VERTICAL);pad(line,10);line.setBackground(shape(panelColor(),14));
            line.addView(taggedCover(w),new LinearLayout.LayoutParams(dp(58),dp(76)));LinearLayout info=column();pad(info,8,0,6,0);TextView name=text(w.title,16,true);typeIcon(name,w);markTags(name,w.type,w.id);info.addView(name);info.addView(text(w.detail+" · "+(w.progress>=100?"Завершено":Math.max(0,w.progress)+"%"),12,false));line.addView(info,new LinearLayout.LayoutParams(0,-2,1));
            line.addView(itemMenuButton(v->taggedMenu(w,v)),new LinearLayout.LayoutParams(dp(38),dp(42)));line.setOnClickListener(v->openTagged(w));bindResumeHold(line,v->taggedMenu(w,v));add(details,line);}
            if(works.isEmpty())add(details,text("Список пока пуст",14,false));};
        if(expanded)build.run();toggle.setOnClickListener(v->{boolean show=details.getVisibility()!=View.VISIBLE;prefs.edit().putBoolean(key,show).apply();if(show)build.run();details.setVisibility(show?View.VISIBLE:View.GONE);setLibraryArrow(toggle,show);});
    }
    private void menuAction(PalettePopupMenu menu,String label,Runnable action){
        menu.getMenu().add(label).setOnMenuItemClickListener(m->{action.run();return true;});
    }
    private void confirmFullDelete(String name,DownloadOperationCoordinator.Operation operation,Runnable success){
        new SwipeDialogs.Builder(this).setTitle("Удалить полностью?")
            .setMessage("«"+name+"» и принадлежащие произведению файлы, позиция и заметки будут удалены. Общая статистика и награды сохранятся. Действие необратимо.")
            .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{
                Toast.makeText(this,"Остановка процессов и удаление…",Toast.LENGTH_SHORT).show();
                new Thread(()->{try{operation.run();runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()){success.run();Toast.makeText(this,"Удалено",Toast.LENGTH_SHORT).show();}});}
                    catch(Exception ex){runOnUiThread(()->Toast.makeText(this,"Удаление не завершено: "+ex.getMessage(),Toast.LENGTH_LONG).show());}},"library-delete").start();
            }).show();
    }
    private void audioMenu(AudioLibrary.Book book,View anchor){
        PalettePopupMenu menu=new PalettePopupMenu(this,anchor).downloadIcons();
        menuAction(menu,"Открыть / Продолжить",()->openAudioBook(book.id,true));
        tagActions(menu,"audio",book.id);
        menuAction(menu,"Переименовать",()->BookRenameDialog.show(this,book.name,newName->{
            if(!BookTitleStore.renameAudio(this,book.id,newName))return false;
            ArrayList<AudioLibrary.Book> all=AudioLibrary.load(this);
            for(AudioLibrary.Book candidate:all)if(book.id.equals(candidate.id)){candidate.name=newName;candidate.customName=true;break;}
            AudioLibrary.save(this,all);draw();return true;
        }));
        menuAction(menu,"Изменить обложку",()->pickLibraryCover("audio",book.id));
        menuAction(menu,"Перенести в папку",()->chooseLibraryMove("audio",book.id,book.name));
        menuAction(menu,"Убрать из библиотеки",()->confirmForget(book.name,()->forgetAudio(book.id)));
        menuAction(menu,"Удалить полностью",()->confirmFullDelete(book.name,()->LibraryDelete.audio(getApplicationContext(),book),()->{loadPrefs();draw();}));
        menu.show();
    }
    private void forgetAudio(String id){
        WorkTagsStore.remove(this,"audio",id);
        ArrayList<AudioLibrary.Book> all=AudioLibrary.load(this);all.removeIf(item->id.equals(item.id));AudioLibrary.save(this,all);
        if(id.equals(prefs.getString("audio_last_book","")))prefs.edit().putString("audio_last_book",all.isEmpty()?"":all.get(0).id).apply();draw();
    }
    private void comicMenu(ComicLibrary.Comic item,View anchor){
        PalettePopupMenu menu=new PalettePopupMenu(this,anchor).downloadIcons();
        menuAction(menu,"Открыть / Продолжить",()->openComic(item.uri));
        tagActions(menu,"comic",item.uri);
        menuAction(menu,"Переименовать",()->BookRenameDialog.show(this,item.title,newName->{
            if(!BookTitleStore.renameComic(this,item.uri,newName))return false;
            item.title=newName;ComicLibrary.save(this,item);draw();return true;
        }));
        menuAction(menu,"Изменить обложку",()->chooseComicCover(item));
        menuAction(menu,"Перенести в папку",()->chooseLibraryMove("comic",item.uri,item.title));
        menuAction(menu,"Убрать из библиотеки",()->confirmForget(item.title,()->{ComicLibrary.remove(this,item.uri);WorkTagsStore.remove(this,"comic",item.uri);draw();}));
        menuAction(menu,"Удалить полностью",()->confirmFullDelete(item.title,()->LibraryDelete.comic(getApplicationContext(),item),()->{loadPrefs();draw();}));
        menu.show();
    }
    private static final int LIBRARY_COVER_REQUEST=12601;
    private String pendingCoverKind="",pendingCoverId="";
    private void pickLibraryCover(String kind,String id){
        pendingCoverKind=kind;pendingCoverId=id;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i,LIBRARY_COVER_REQUEST);
    }
    private void finishLibraryCover(Uri uri){
        String kind=pendingCoverKind,id=pendingCoverId;pendingCoverKind="";pendingCoverId="";if(id.isEmpty())return;
        new Thread(()->{try{
            android.graphics.Bitmap bitmap;
            android.graphics.BitmapFactory.Options opts=new android.graphics.BitmapFactory.Options();opts.inJustDecodeBounds=true;
            try(java.io.InputStream in=getContentResolver().openInputStream(uri)){android.graphics.BitmapFactory.decodeStream(in,null,opts);}
            if(opts.outWidth<=0||opts.outHeight<=0)throw new java.io.IOException("Неверное изображение");
            opts.inSampleSize=Math.max(1,Math.max(opts.outWidth/900,opts.outHeight/1200));opts.inJustDecodeBounds=false;
            try(java.io.InputStream in=getContentResolver().openInputStream(uri)){bitmap=android.graphics.BitmapFactory.decodeStream(in,null,opts);}
            if(bitmap==null)throw new java.io.IOException("Не удалось прочитать изображение");
            java.io.File file="audio".equals(kind)?new java.io.File(getFilesDir(),"custom_audio_cover_"+Integer.toHexString(id.hashCode())+".jpg"):CoverLoader.target(this,id);
            try(java.io.FileOutputStream out=new java.io.FileOutputStream(file)){if(!bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,90,out))throw new java.io.IOException("Не сохранена обложка");}
            if("audio".equals(kind)){String stored=Uri.fromFile(file).toString();AudioArtworkCache.invalidate(stored);prefs.edit().putString("audio_cover:"+id,stored).commit();}
            else {prefs.edit().putBoolean("custom_cover:"+id,true).commit();invalidateBookCover(id);CoverImageLoader.invalidateBook(this,id);}
            runOnUiThread(()->{if(!isFinishing())draw();});
        }catch(Exception e){runOnUiThread(()->Toast.makeText(this,"Обложка: "+e.getMessage(),Toast.LENGTH_LONG).show());}},"library-cover").start();
    }
    private void chooseComicCover(ComicLibrary.Comic comic){
        new Thread(()->{
            ArrayList<ComicLibrary.Chapter> chapters=ComicLibrary.chapters(getApplicationContext(),comic);
            runOnUiThread(()->{
                if(isFinishing())return;
                if(chapters.isEmpty()){Toast.makeText(this,"Файлы манги недоступны",Toast.LENGTH_LONG).show();return;}
                String[] titles=new String[chapters.size()];
                for(int i=0;i<titles.length;i++)titles[i]=(i+1)+". "+chapters.get(i).title;
                new SwipeDialogs.Builder(this).setTitle("Изменить обложку · выбор файла/тома")
                    .setItems(titles,(d,index)->{
                        new Thread(()->{
                            android.graphics.Bitmap preview=null;
                            try{preview=ComicCovers.coverFromChapter(getApplicationContext(),comic,index);}catch(Exception ex){{if(ReaderDiagnosticLog.enabled()) android.util.Log.w("MainActivity","Comic cover preview failed",ex);}}
                            final android.graphics.Bitmap bitmap=preview;
                            runOnUiThread(()->{
                                if(isFinishing())return;
                                if(bitmap==null){Toast.makeText(this,"Невозможно прочитать обложку из этого файла",Toast.LENGTH_LONG).show();return;}
                                ImageView image=new ImageView(this);image.setImageBitmap(bitmap);
                                image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                                new SwipeDialogs.Builder(this).setTitle("Обложка · "+titles[index])
                                    .setView(image).setNegativeButton("Отмена",null)
                                    .setPositiveButton("Использовать",(dialog,which)->{
                                        getSharedPreferences("reader",0).edit().putInt("comic_manual_cover:"+comic.uri,index).apply();
                                        draw();
                                    }).show();
                            });
                        },"comic-cover-preview").start();
                    }).setNegativeButton("Отмена",null).show();
            });
        },"comic-cover-choices").start();
    }
    void chooseAudioFolder(){
        new SwipeDialogs.Builder(this).setTitle("Аудиокнига из папки")
            .setItems(new String[]{"Одна папка — одна аудиокнига","Вложенные папки — отдельные аудиокниги"},(d,n)->{
                prefs.edit().putBoolean("audio_recursive",n==1).apply();
                Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                startActivityForResult(i,8);
            }).setNegativeButton("Отмена",null).show();
    }

    void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, 7);
    }

    private void chooseLibraryMove(String kind,String id,String title){
        new SwipeDialogs.Builder(this).setTitle("Перенести в выбранную папку")
            .setMessage("«"+title+"» будет скопирована с проверкой SHA-256. " +
                "После обновления путей удаляются только файлы, принадлежащие приложению. " +
                "Пользовательские оригиналы сохраняются. Выберите папку накопителя или SD-карты.")
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Выбрать папку",(d,w)->{
                pendingMoveKind=kind;pendingMoveId=id;
                Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                startActivityForResult(pick,MOVE_LIBRARY_REQUEST);
            }).show();
    }
    private void finishLibraryMove(int request,int result,Intent data){
        String kind=pendingMoveKind,id=pendingMoveId;
        pendingMoveKind="";pendingMoveId="";
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri dest=data.getData();
        try{getContentResolver().takePersistableUriPermission(dest,
                Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        }catch(Exception error){Toast.makeText(this,"Нельзя записать в выбранную папку",Toast.LENGTH_LONG).show();return;}
        Toast.makeText(this,"Перенос и проверка файлов…",Toast.LENGTH_SHORT).show();
        new Thread(()->{
            String message;
            try{
                LibraryMoveManager.Report report;
                if("text".equals(kind)){
                    BookMeta book=null;for(BookMeta m:library)if(id.equals(m.uri)){book=m;break;}
                    if(book==null)throw new java.io.IOException("Книга не найдена");
                    report=LibraryMoveManager.text(getApplicationContext(),id,book.title,dest);
                }else if("comic".equals(kind)){
                    ComicLibrary.Comic comic=ComicLibrary.find(getApplicationContext(),id);
                    report=LibraryMoveManager.comic(getApplicationContext(),comic,dest);
                }else if("audio".equals(kind)){
                    AudioLibrary.Book book=null;for(AudioLibrary.Book b:AudioLibrary.load(getApplicationContext()))
                        if(id.equals(b.id)){book=b;break;}
                    report=LibraryMoveManager.audio(getApplicationContext(),book,dest);
                }else throw new java.io.IOException("Неизвестный тип книги");
                message="Перенос завершён. Скопировано: "+report.copied+
                    ", уже существовали: "+report.existing+", удалено старых: "+report.deleted+
                    ". "+report.note;
            }catch(Exception ex){message="Перенос не завершён: "+ex.getMessage()+". Источник сохранён.";}
            String outcome=message;
            runOnUiThread(()->{if(isFinishing())return;loadPrefs();draw();
                new SwipeDialogs.Builder(this).setTitle("Перенос книг")
                    .setMessage(outcome).setPositiveButton("Понятно",null).show();});
        },"library-move-v158").start();
    }

    private void saveImportedBook(Uri source){
        Toast.makeText(this,"Сохраняем книгу в Book…",Toast.LENGTH_SHORT).show();
        new Thread(()->{
            try{
                Uri finalUri=DownloadFolderPicker.importDocument(getApplicationContext(),DownloadFolderPicker.BOOK,source);
                runOnUiThread(()->{prefs.edit().putString("universal_book_source:"+source,finalUri.toString()).apply();openBook(finalUri.toString(),false,true);});
            }catch(Exception error){runOnUiThread(()->{
                new SwipeDialogs.Builder(this).setTitle("Не удалось сохранить в Book")
                    .setMessage(error.getMessage()+"\n\nИсходный файл не изменён. Можно открыть его без копирования.")
                    .setNegativeButton("Закрыть",null)
                    .setPositiveButton("Открыть без копирования",(d,w)->openBook(source.toString(),false,true))
                    .show();
            });}
        },"book-saf-import-v165").start();
    }
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if(req==LIBRARY_COVER_REQUEST){if(res==RESULT_OK&&data!=null&&data.getData()!=null)finishLibraryCover(data.getData());return;}
        if(req==UNIVERSAL_FILE||req==UNIVERSAL_FOLDER){
            if(res==RESULT_OK&&data!=null&&data.getData()!=null){Uri uri=data.getData();try{getContentResolver().takePersistableUriPermission(uri,data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION));universalScan(uri,req==UNIVERSAL_FOLDER);}catch(Exception e){importError(e);}}return;
        }
        if(DownloadFolderPicker.receive(this,req,res,data,DownloadFolderPicker.BOOK_REQUEST,
                DownloadFolderPicker.BOOK,ok->{
                    Uri book=pendingBookImport;pendingBookImport=null;
                    if(ok&&book!=null)saveImportedBook(book);
                }))return;
        if(req==MOVE_LIBRARY_REQUEST){finishLibraryMove(req,res,data);return;}
        if(req==IMPORT_HTML_FOLDER_REQUEST){
            if(res==RESULT_OK&&data!=null&&data.getData()!=null){
                Uri tree=data.getData();
                try{getContentResolver().takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    importHtmlFolder(tree);
                }catch(SecurityException error){
                    new SwipeDialogs.Builder(this).setTitle("Нет доступа к папке")
                        .setMessage("Выбранная папка не разрешает постоянное чтение HTML-файлов.")
                        .setPositiveButton("OK",null).show();
                }
            }
            return;
        }
        if(req==12211&&res==RESULT_OK&&data!=null&&data.getData()!=null){
            Uri tree=data.getData();try{getContentResolver().takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
            ComicLibrary.Comic comic=new ComicLibrary.Comic();comic.uri=tree.toString();
            androidx.documentfile.provider.DocumentFile root=androidx.documentfile.provider.DocumentFile.fromTreeUri(this,tree);
            comic.title=root!=null&&root.getName()!=null?root.getName():"Комикс";
            comic.kind="auto";
            ComicLibrary.Comic old=ComicLibrary.find(this,comic.uri);
            if(old!=null)comic=old;
            if(root==null||!root.isDirectory()){
                Toast.makeText(this,"Выберите папку комикса",Toast.LENGTH_LONG).show();return;
            }
            if(ComicLibrary.chapters(this,comic).isEmpty()){
                Toast.makeText(this,"В папке нет HTML, изображений или архивов CBZ/CBR",Toast.LENGTH_LONG).show();return;
            }
            ComicLibrary.save(this,comic);draw();return;
        }
        if (req == 8 && res == RESULT_OK && data != null && data.getData()!=null) {
            Uri tree=data.getData();
            try{getContentResolver().takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
            boolean recursive=prefs.getBoolean("audio_recursive",false);
            new Thread(()->{
                try{
                    ArrayList<AudioLibrary.Book> found=AudioLibrary.importTree(this,tree,recursive);
                    AudioLibrary.merge(this,found);
                    runOnUiThread(()->{android.widget.Toast.makeText(this,
                        found.isEmpty()?"В папке нет аудиофайлов":"Добавлено аудиокниг: "+found.size(),
                        android.widget.Toast.LENGTH_LONG).show();
                        if(!found.isEmpty())openAudioBook(found.get(0).id);else draw();});
                }catch(Exception e){runOnUiThread(()->android.widget.Toast.makeText(this,"Не удалось импортировать папку: "+e.getMessage(),android.widget.Toast.LENGTH_LONG).show());}
            }).start();return;
        }
        if (req == 7 && res == RESULT_OK && data != null && data.getData()!=null) {
            Uri uri=data.getData();try{getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
            androidx.documentfile.provider.DocumentFile selected=androidx.documentfile.provider.DocumentFile.fromSingleUri(this,uri);if(selected!=null&&UniversalMediaKind.kind(ComicLibrary.safeName(selected),selected.getType())==UniversalMediaKind.COMIC){universalScan(uri,false);return;}
            handleBookSelection(uri);
        }
    }

    private void handleBookSelection(Uri selected){
        try{getContentResolver().takePersistableUriPermission(selected,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
        String imported=prefs.getString("universal_book_source:"+selected,"");
        if(meta(selected.toString())!=null){openBook(selected.toString(),false,true);return;}
        if(!imported.isEmpty()&&meta(imported)!=null){openBook(imported,false,true);return;}
            if(DownloadFolderPicker.available(this,DownloadFolderPicker.BOOK))saveImportedBook(selected);
            else{
                pendingBookImport=selected;
                new SwipeDialogs.Builder(this).setTitle("Выберите папку Book")
                    .setMessage("EPUB, FB2, HTML, TXT, DOCX и ODT будут сохранены в выбранной вами папке Book через Android SAF.")
                    .setNegativeButton("Открыть без копирования",(d,w)->{pendingBookImport=null;openBook(selected.toString(),false,true);})
                    .setPositiveButton("Выбрать Book",(d,w)->DownloadFolderPicker.choose(this,
                        DownloadFolderPicker.BOOK_REQUEST,DownloadFolderPicker.BOOK)).show();
            }
    }

    void openBook(String uriString, boolean reset, boolean switchToReader) {
        if (switchToReader) {
            bumpBookUsage(uriString);
            prefs.edit().putString("last_media_kind","text").apply();
            stop();
            saveAll();
            Intent reader = new Intent(this, ReaderActivity.class);
            reader.putExtra("book_uri", reset?uriString:TranslationLinks.resume(this,uriString));
            reader.putExtra("reset", reset);
            startActivity(reader);
            return;
        }
        if (uriString == null || uriString.isEmpty()) return;
        if (uriString.equals(currentUri) && !body.isEmpty() && words.length > 0) {
            BookMeta m = meta(uriString);
            if (m != null) {
                if (reset) { index = 0; normalY = 0; } else { index = m.index; normalY = m.scroll; }
            }
            screen = switchToReader ? 1 : screen;
            saveAll();
            draw();
            return;
        }
        Toast.makeText(this, "Загрузка книги…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                BookLoader.Book book = BookLoader.load(this, Uri.parse(uriString));
                // Build the expensive word and chapter maps on the book IO thread.
                final PreparedText prepared=PreparedText.from(book.text==null?"":book.text);
                runOnUiThread(() -> {
                    stop();
                    if (!currentUri.isEmpty() && !currentUri.equals(uriString)) saveAll();
                    currentUri = uriString;
                    title = BookTitleStore.title(this,BookTitleStore.TEXT,uriString,book.title == null ? "Книга" : book.title);
                    author = book.author == null ? "" : book.author;
                    body = book.text == null ? "" : book.text;
                    words=prepared.words;wordStarts=prepared.starts;
                    cachedChapterStarts=prepared.chapterStarts;
                    cachedChapterNames=prepared.chapterNames;
                    if(index>=words.length)index=Math.max(0,words.length-1);
                    if (words.length == 0) {
                        screen = 0;
                        Toast.makeText(this, "В книге нет доступного текста", Toast.LENGTH_LONG).show();
                        draw();
                        return;
                    }
                    BookMeta m = meta(currentUri);
                    if (m == null) { m = new BookMeta(); m.uri = currentUri; library.add(0, m); }
                    if (reset) { index = 0; normalY = 0; }
                    else { index = UnifiedReadingProgress.read(prefs,currentUri,m.index); normalY = m.scroll; }
                    m.title = title;
                    m.author = author;
                    m.excerpt = excerptAroundIndex(index);
                    m.chapter = findChapterForIndex(index);
                    m.format = extensionFromUri(uriString);
                    m.progress = words.length == 0 ? 0 : Math.max(0, Math.min(100, (index + 1) * 100 / Math.max(1, words.length)));
                    m.wordCount=words.length;
                    bringFirst(m);
                    if (switchToReader) screen = 1;
                    saveAll();
                    draw();
                });
            } catch (Exception e) {
                runOnUiThread(() -> new SwipeDialogs.Builder(this)
                        .setMessage("Не удалось открыть книгу: " + e.getMessage())
                        .setPositiveButton("ОК", null).show());
            }
        }).start();
    }

    void prepareWords() {
        ArrayList<String> list = new ArrayList<>();
        ArrayList<Integer> starts = new ArrayList<>();
        Matcher m = Pattern.compile("\\S+").matcher(body == null ? "" : body);
        while (m.find()) { list.add(m.group()); starts.add(m.start()); }
        words = list.toArray(new String[0]);
        wordStarts = new int[starts.size()];
        for (int i = 0; i < starts.size(); i++) wordStarts[i] = starts.get(i);
        PreparedText prepared=PreparedText.from(body==null?"":body);
        cachedChapterStarts=prepared.chapterStarts;cachedChapterNames=prepared.chapterNames;
        if (index >= words.length) index = Math.max(0, words.length - 1);
    }

    private int[] cachedChapterStarts=new int[0];
    private String[] cachedChapterNames=new String[0];
    private static final class PreparedText {
        final String[] words,chapterNames;final int[] starts,chapterStarts;
        PreparedText(String[] words,int[] starts,int[] chapterStarts,String[] chapterNames){
            this.words=words;this.starts=starts;this.chapterStarts=chapterStarts;
            this.chapterNames=chapterNames;
        }
        static PreparedText from(String text){
            ArrayList<String> tokens=new ArrayList<>();ArrayList<Integer> positions=new ArrayList<>();
            Matcher word=Pattern.compile("\\S+").matcher(text);
            while(word.find()){tokens.add(word.group());positions.add(word.start());}
            int[] wordPositions=new int[positions.size()];for(int i=0;i<positions.size();i++)wordPositions[i]=positions.get(i);
            ArrayList<Integer> chapterPositions=new ArrayList<>();ArrayList<String> titles=new ArrayList<>();
            Matcher chapter=Pattern.compile("(?im)^\\s*((Глава|Часть|Chapter)[^\\n]{0,80})").matcher(text);
            while(chapter.find()){chapterPositions.add(chapter.start());titles.add(chapter.group(1).trim());}
            int[] chapterOffsets=new int[chapterPositions.size()];
            for(int i=0;i<chapterPositions.size();i++)chapterOffsets[i]=chapterPositions.get(i);
            return new PreparedText(tokens.toArray(new String[0]),wordPositions,chapterOffsets,
                titles.toArray(new String[0]));
        }
    }
    String findChapterForIndex(int idx) {
        if(body==null||body.isEmpty())return "";
        int pos=(idx>=0&&idx<wordStarts.length)?wordStarts[idx]:
            Math.min(body.length(),Math.max(0,body.length()-1));
        if(cachedChapterStarts.length==0)return "Последнее место";
        int at=java.util.Arrays.binarySearch(cachedChapterStarts,pos);
        if(at<0)at=-at-2;
        return at<0?"Последнее место":cachedChapterNames[at];
    }

    String excerptAroundIndex(int idx) {
        if (body == null || body.isEmpty()) return "";
        int pos = (idx >= 0 && idx < wordStarts.length) ? wordStarts[idx] : 0;
        int start = Math.max(0, pos - 60);
        int end = Math.min(body.length(), pos + 100);
        String s = body.substring(start, end).replaceAll("\\s+", " ").trim();
        return shorten(s, 140);
    }

    String shorten(String s, int n) {
        if (s == null) return "";
        s = s.trim();
        return s.length() <= n ? s : s.substring(0, Math.max(0, n - 1)).trim() + "…";
    }

    String extensionFromUri(String u) {
        String low = u == null ? "" : u.toLowerCase(Locale.ROOT);
        if (low.contains(".epub")) return "epub";
        if (low.contains(".fb2")) return "fb2";
        if (low.contains(".txt")) return "txt";
        if (low.contains(".docx")) return "docx";
        if (low.contains(".odt")) return "odt";
        if (low.contains(".html") || low.contains(".htm")) return "html";
        return "";
    }

    void bookmark() {
        if (words.length == 0 || currentUri.isEmpty()) return;
        String key = "bookmark:" + currentUri;
        Set<String> set = new HashSet<>(prefs.getStringSet(key, new HashSet<>()));
        set.add(String.valueOf(index));
        prefs.edit().putStringSet(key, set).apply();
        Toast.makeText(this, "Закладка добавлена", Toast.LENGTH_SHORT).show();
    }

    void bookmarks() {
        if (currentUri.isEmpty() || words.length == 0) {
            Toast.makeText(this, "Сначала открой книгу", Toast.LENGTH_SHORT).show();
            return;
        }
        ArrayList<Integer> list = new ArrayList<>();
        for (String s : prefs.getStringSet("bookmark:" + currentUri, new HashSet<>())) try { list.add(Integer.parseInt(s)); } catch (Exception ignored) {}
        Collections.sort(list);
        if (list.isEmpty()) { Toast.makeText(this, "Закладок пока нет", Toast.LENGTH_SHORT).show(); return; }
        String[] rows = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            int n = list.get(i);
            rows[i] = findChapterForIndex(n) + "\n" + excerptAroundIndex(n);
        }
        new SwipeDialogs.Builder(this)
                .setTitle("Закладки")
                .setItems(rows, (d, which) -> {
                    index = list.get(which);
                    normalY = 0;
                    screen = 1;
                    saveAll();
                    draw();
                })
                .setNeutralButton("Удалить все", (d, w) -> prefs.edit().remove("bookmark:" + currentUri).apply())
                .setPositiveButton("Закрыть", null)
                .show();
    }

    /** Search both libraries as the user types; keyboard opens immediately. */
    void showLibrarySearch() {
        final android.widget.EditText query=new android.widget.EditText(this);
        query.setSingleLine(true);
        query.setHint("Название книги или аудиокниги");
        query.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        final android.widget.LinearLayout container=new android.widget.LinearLayout(this);
        container.setOrientation(android.widget.LinearLayout.VERTICAL);
        container.setPadding(dp(14),dp(8),dp(14),dp(8));
        container.addView(query);
        final android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        final android.widget.LinearLayout results=new android.widget.LinearLayout(this);
        results.setOrientation(android.widget.LinearLayout.VERTICAL);
        scroll.addView(results);
        container.addView(scroll,new android.widget.LinearLayout.LayoutParams(-1,dp(350)));
        final android.app.AlertDialog dialog=new SwipeDialogs.Builder(this)
            .setTitle("Поиск по библиотекам").setView(container).setNegativeButton("Закрыть",null).create();
        final ArrayList<TaggedWork> searchWorks=new ArrayList<>();
        final boolean[] librariesReady={false};
        final Handler searchHandler=new Handler(Looper.getMainLooper());
        final Runnable render=()->{
            results.removeAllViews();
            if(!librariesReady[0]){
                results.addView(text("Подготовка поиска…",14,false));return;
            }
            String needle=query.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
            int matches=0;
            for(TaggedWork work:searchWorks){if(matches>=100)break;if(!work.title.toLowerCase(java.util.Locale.ROOT).contains(needle))continue;
                TextView item=text(work.title,16,false);item.setPadding(dp(10),dp(12),dp(10),dp(12));
                typeIcon(item,work);markTags(item,work.type,work.id);item.setOnClickListener(v->{dialog.dismiss();openTagged(work);});results.addView(item);matches++;
            }
            if(matches==0)results.addView(text("Ничего не найдено",14,false));
            if(matches>=100)results.addView(text("Показано 100 совпадений. Уточните запрос.",12,false));
        };
        query.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence t,int start,int count,int after){}
            public void onTextChanged(CharSequence t,int start,int before,int count){
                searchHandler.removeCallbacks(render);searchHandler.postDelayed(render,200L);
            }
            public void afterTextChanged(android.text.Editable e){}
        });
        dialog.setOnDismissListener(d->searchHandler.removeCallbacks(render));
        render.run();
        new Thread(()->{
            ArrayList<TaggedWork> found=TaggedWork.all(this);found.sort((x,y)->Boolean.compare(y.favorite,x.favorite));
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                searchWorks.addAll(found);
                librariesReady[0]=true;searchHandler.removeCallbacks(render);render.run();
            });
        },"library-search-index").start();
        dialog.setOnShowListener(d->{DialogSwipeRouter.install(dialog,false);UiColorScheme.tintDialog(dialog,this);query.requestFocus();
            dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(query,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        });dialog.show();
    }

    void showLibraryChooser() {
        if (library.isEmpty()) { Toast.makeText(this, "Библиотека пока пуста", Toast.LENGTH_SHORT).show(); return; }
        ArrayList<BookMeta> sorted = sortedLibraryBooks();
        String[] items = new String[sorted.size()];
        for (int i = 0; i < sorted.size(); i++) items[i] = sorted.get(i).title;
        new SwipeDialogs.Builder(this)
                .setTitle("Библиотека")
                .setItems(items, (d, which) -> openBook(sorted.get(which).uri, false, true))
                .setNegativeButton("Отмена", null)
                .show();
    }

    void bookMenu(BookMeta m,View anchor) {
        PalettePopupMenu menu=new PalettePopupMenu(this,anchor).downloadIcons();
        menuAction(menu,"Открыть / Продолжить",()->openBook(m.uri,false,true));
        tagActions(menu,"text",m.uri);
        String webSource=WebPageImporter.source(this,m.uri);
        boolean temporary=WebPageImporter.temporary(this,m.uri);
        if(temporary)menuAction(menu,"Сохранить локально",()->new Thread(()->{try{
            DownloadsRepository.Item edge=DownloadsRepository.webMutation(this,m.uri);
            final String[] next={m.uri};DownloadOperationCoordinator.run(this,edge,()->next[0]=WebPageImporter.saveLocal(this,m.uri,m.title));
            runOnUiThread(()->{loadPrefs();draw();Toast.makeText(this,"Страница сохранена",Toast.LENGTH_SHORT).show();});
        }catch(Exception e){{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("WEB_SAVE","ERROR type="+e.getClass().getSimpleName());}runOnUiThread(()->importError(e));}},"web-save").start());
        if(!webSource.isEmpty())menuAction(menu,"Открыть оригинал в браузере",()->openWebOriginal(webSource));
        menuAction(menu,"Переименовать",()->BookRenameDialog.show(this,m.title,newName->{
            if(!BookTitleStore.renameText(this,m.uri,newName))return false;
            m.title=newName;if(m.uri.equals(currentUri))title=newName;saveAll();draw();return true;
        }));
        menuAction(menu,"Изменить обложку",()->pickLibraryCover("text",m.uri));
        if("txt".equalsIgnoreCase(m.format)||"txt".equals(extensionFromUri(m.uri))||"txt".equals(prefs.getString("text_document_format:"+m.uri,"")))menuAction(menu,"Кодировка TXT",()->{
            String[] enc={"","UTF-8","UTF-16LE","UTF-16BE","windows-1251","windows-1252","KOI8-R","IBM866"};String[] names={"Автоматически","UTF-8","UTF-16 LE","UTF-16 BE","Windows-1251","Windows-1252","KOI8-R","CP866"};
            String old=prefs.getString("txt_encoding:"+m.uri,"");int selected=Math.max(0,java.util.Arrays.asList(enc).indexOf(old));
            new SwipeDialogs.Builder(this).setTitle("Кодировка TXT").setSingleChoiceItems(names,selected,(d,n)->{prefs.edit().putString("txt_encoding:"+m.uri,enc[n]).apply();ReaderBookCache.invalidate(this,Uri.parse(m.uri));UnifiedBookSession.invalidate(m.uri);d.dismiss();openBook(m.uri,false,true);}).setNegativeButton("Отмена",null).show();
        });
        if(!temporary){menuAction(menu,"Перенести в папку",()->chooseLibraryMove("text",m.uri,m.title));
        menuAction(menu,"Убрать из библиотеки",()->confirmForget(m.title,()->forgetText(m.uri)));}
        menuAction(menu,"Удалить полностью",()->confirmFullDelete(m.title,()->LibraryDelete.text(getApplicationContext(),m.uri,m.title),()->{loadPrefs();forgetText(m.uri);}));
        menu.show();
    }
    private void forgetText(String uri){
        WorkTagsStore.remove(this,"text",uri);
        library.removeIf(m->uri.equals(m.uri));
        if(uri.equals(currentUri)){currentUri=library.isEmpty()?"":library.get(0).uri;body="";title="";author="";words=new String[0];wordStarts=new int[0];screen=0;}
        saveAll();draw();
    }

    void displayDialog() {
        String[] opts = {"Только одно слово", "Предыдущее и следующее", "Текущее и следующее"};
        new SwipeDialogs.Builder(this)
                .setTitle("Показ слов в скорочтении")
                .setSingleChoiceItems(opts, display, (d, i) -> {
                    display = i; saveAll(); d.dismiss(); updateWord();
                }).setNegativeButton("Отмена", null).show();
    }

    void settings() {
        startActivity(new Intent(this, SettingsActivity.class));
    }
    void legacySettingsUnused() {
        String[] options = {
                "Режим показа слов", "Шрифт", "Размер шрифта", "Цвет текста", "Цвет фона",
                "Тема: светлая", "Тема: сепия", "Тема: ночная", "Тема: мягкая зелёная",
                "Открыть книгу", "Закладки", "Проверить обновления"
        };
        new SwipeDialogs.Builder(this).setTitle("Настройки")
                .setItems(options, (d, n) -> {
                    switch (n) {
                        case 0: displayDialog(); break;
                        case 1: fontDialog(); break;
                        case 2: sizeDialog(); break;
                        case 3: colorDialog(false); break;
                        case 4: colorDialog(true); break;
                        case 5: theme(0xffffffff, 0xff202020); break;
                        case 6: theme(0xfff3e7d5, 0xff30221e); break;
                        case 7: theme(0xff1e2025, 0xffe8e5db); break;
                        case 8: theme(0xffdfe9d9, 0xff223a29); break;
                        case 9: pick(); break;
                        case 10: bookmarks(); break;
                        case 11: new UpdateManager(this).check(false); break;
                    }
                }).show();
    }

    void theme(int b, int f) { bg = b; fg = f; saveAll(); draw(); }

    void fontDialog() {
        new SwipeDialogs.Builder(this).setTitle("Шрифт")
                .setSingleChoiceItems(fontNames, font, (d, i) -> { font = i; saveAll(); d.dismiss(); draw(); })
                .setNegativeButton("Отмена", null).show();
    }

    void sizeDialog() {
        SeekBar seek = new SeekBar(this);
        seek.setMax(60);
        seek.setProgress(size - 16);
        LinearLayout panel=column();pad(panel,16);TextView value=text(String.valueOf(size),16,true);panel.addView(value);panel.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int n,boolean user){value.setText(String.valueOf(n+16));}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
        NumericSettingInput.bind(value,seek,"Размер шрифта",16,1,1);
        new SwipeDialogs.Builder(this).setTitle("Размер шрифта: от 16 до 76")
                .setView(panel)
                .setPositiveButton("Применить", (d, w) -> { size = seek.getProgress() + 16; saveAll(); draw(); })
                .setNegativeButton("Отмена", null).show();
    }

    void colorDialog(boolean background) {
        LinearLayout c = column();
        pad(c, 20);
        int color = background ? bg : fg;
        String[] labels = {"Красный", "Зелёный", "Синий"};
        SeekBar[] sliders = new SeekBar[3];
        for (int i = 0; i < 3; i++) {
            TextView value=text(labels[i],16,false);c.addView(value);
            SeekBar s = new SeekBar(this);
            s.setMax(255);
            s.setProgress(i == 0 ? Color.red(color) : i == 1 ? Color.green(color) : Color.blue(color));
            sliders[i] = s;
            c.addView(s);String channel=labels[i];value.setText(channel+": "+s.getProgress());
            s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int n,boolean user){value.setText(channel+": "+n);}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
            NumericSettingInput.bind(value,s,channel,0,1,1);
        }
        new SwipeDialogs.Builder(this).setTitle(background ? "Цвет фона (RGB)" : "Цвет текста (RGB)")
                .setView(c)
                .setPositiveButton("Применить", (d, w) -> {
                    int n = Color.rgb(sliders[0].getProgress(), sliders[1].getProgress(), sliders[2].getProgress());
                    if (background) bg = n; else fg = n;
                    ReadingThemeCycle.saveCustom(prefs,bg,fg);saveAll(); draw();
                }).setNegativeButton("Отмена", null).show();
    }

    @Override public void onBackPressed(){
        if(UniversalDrawer.closeIfOpen(this))return;
        super.onBackPressed();
    }
    private boolean hasResumedOnce = false;
    @Override protected void onResume() {
        super.onResume();
        ChteicoStore.markAppLaunch(this);
        AudiobookCoverStore.backfill(this,this::onCoverBackfilled);
        if(!hasResumedOnce)new Thread(()->WebPageImporter.cleanCache(getApplicationContext(),false),"web-cache-clean").start();
        if (hasResumedOnce) {
            loadPrefs();
            screen = 0;
            boolean matured=ChteicoStore.matureOnHome(this);
            boolean hatched=ChteicoStore.hatchOnHome(this);
            draw();
            if(matured)Toast.makeText(this,"Ваш питомец изменился!",Toast.LENGTH_LONG).show();
            if(hatched){Toast.makeText(this,"Чтейцо вылупилось!",Toast.LENGTH_LONG).show();ChteicoNotifications.milestone(this,"Чтейцо вылупилось!","Ваш книжный спутник ждёт встречи.");}
        }
        hasResumedOnce = true;
    }

    @Override protected void onPause() { super.onPause(); saveAll(); stop(); }
    @Override protected void onDestroy() { stop(); super.onDestroy(); }
}
