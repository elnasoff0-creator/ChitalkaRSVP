package ru.reader.rsvp;

import android.content.Context;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/** A live text variant inside ReaderActivity's existing RecyclerView. Source offsets
 * identify rows; no placeholder or partial translation is published to the source
 * word map or speech services. Finished immutable chapters use the ordinary reader. */
final class ReaderLiveTranslation {
    final String source;
    final int readingMode;
    final boolean whole;
    final TranslationSettings settings;
    private final ReaderActivity host;
    private final Context app;
    private final UnifiedBookSession original;
    private final AtomicBoolean cancelled=new AtomicBoolean();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ConcurrentHashMap<Integer,Update> updates=new ConcurrentHashMap<>();
    private final AtomicBoolean flushPosted=new AtomicBoolean();
    private final Map<Integer,Integer> positions=new HashMap<>();
    private final Map<Integer,String> results=new HashMap<>(),titles=new HashMap<>();
    private List<TranslationBlockPlan.Block> blocks=Collections.emptyList();
    private final Rows rows=new Rows();
    private final int initialAt;
    private RecyclerView list;
    private LinearLayoutManager layout;
    private Thread worker;
    private TranslatedBookSession.Result ready;
    private String status="Подготовка текста…";
    private boolean finished,failed,opening;
    private static final class Update{final int start,end;final String value;Update(int s,int e,String v){start=s;end=e;value=v;}}
    ReaderLiveTranslation(ReaderActivity host,UnifiedBookSession original,int at,boolean whole,int mode,boolean resume){
        this.host=host;this.app=host.getApplicationContext();this.original=original;source=original.uri;readingMode=mode;
        JSONObject pending=resume?TranslationLinks.pending(app,source):null;
        settings=TranslationLinks.pendingSettings(app,pending);this.whole=pending!=null?pending.optBoolean("whole"):whole;
        initialAt=Math.max(0,Math.min(original.book.text.length()-1,at));
    }
    void attach(RecyclerView view,LinearLayoutManager manager){list=view;layout=manager;if(list instanceof ReaderPageList)((ReaderPageList)list).resetPages();list.setAdapter(rows);list.setAlpha(1f);}
    private boolean alive(){return !cancelled.get()&&host.isLiveTranslation(this);}
    private int dp(int n){return Math.round(n*host.getResources().getDisplayMetrics().density);}
    boolean ready(){return ready!=null;}
    boolean complete(){return finished;}
    boolean waitingForFirstText(){return results.isEmpty()&&!finished&&!failed&&!cancelled.get();}
    boolean failed(){return failed;}
    String status(){return status;}
    String title(){BookChapterIndex.Chapter c=original.book.chapters.atChar(visibleSource());return c==null?original.book.title:titles.getOrDefault(c.startChar,c.title);}
    int visibleSource(){int pos=layout==null?-1:layout.findFirstVisibleItemPosition();return pos>=0&&pos<blocks.size()?blocks.get(pos).start:initialAt;}
    void persistPosition(){if(!finished&&alive())TranslationLinks.pending(app,source,visibleSource(),whole,settings);}
    void appearanceChanged(){if(list instanceof ReaderPageList)((ReaderPageList)list).resetPages();int row=layout==null?-1:layout.findFirstVisibleItemPosition();View first=row<0?null:layout.findViewByPosition(row);int top=first==null?0:first.getTop();rows.notifyDataSetChanged();if(row>=0)layout.scrollToPositionWithOffset(row,top-list.getPaddingTop());}
    void start(){
        if(!alive()||opening||worker!=null&&worker.isAlive())return;
        failed=false;status="Подготовка текста…";host.liveChrome(this);
        final int at=visibleSource();
        // Publish the job marker before network IO, including on rotation or early exit.
        TranslationLinks.pending(app,source,at,whole,settings);
        worker=new Thread(()->{
            try{
                BookChapterIndex.Chapter chapter=original.book.chapters.atChar(at);
                int start=whole||chapter==null?0:chapter.startChar,end=whole||chapter==null?original.book.text.length():chapter.endChar;
                List<TranslationBlockPlan.Block> plan=TranslationBlockPlan.blocks(original.book.text,original.book.chapters,start,end);
                if(plan.isEmpty())throw new java.io.IOException("Нет текста для перевода");
                // The plan is stable for the job. Preserve ready rows on retry.
                ui.post(()->{if(!alive())return;boolean first=blocks.isEmpty();if(first){blocks=plan;positions.clear();for(int i=0;i<plan.size();i++)positions.put(plan.get(i).start,i);rows.notifyDataSetChanged();layout.scrollToPositionWithOffset(TranslationBlockPlan.at(plan,at),Math.max(0,dp(90)-list.getPaddingTop()));}status="Перевод выполняется…";host.liveChrome(this);});
                int warm=0;for(int n:TranslationBlockPlan.order(plan,at,original.book.chapters)){
                    if(warm++>=64)break;TranslationHttpClient.check(cancelled::get);TranslationBlockPlan.Block b=plan.get(n);String value=TranslationManager.cached(app,settings,b.text);if(value!=null)publish(b.start,b.end,value);
                }
                if(whole)TranslationDownloadStore.ensure(app,original,settings);
                TranslatedBookSession.Result chapterResult=TranslatedBookSession.build(app,original,at,true,settings,cancelled::get,(done,total)->progress(done,total,"Глава"),this::publish);
                updateTitles(chapterResult);
                if(whole){TranslationDownloadStore.completedChapter(app,original,settings,at,chapterResult.uri);
                    TranslationDownloadStore.rebuild(app,original,settings);}
                ui.post(()->{if(!alive())return;ready=chapterResult;host.liveChrome(this);});
                if(whole){
                    // The durable worker continues beyond this Activity and skips the saved chapter.
                    TranslationDownloadWorker.start(app,source);
                    ui.post(()->{if(!alive())return;finished=true;status="Перевод продолжается в Загрузках";TranslationLinks.clearPending(app,source);host.liveChrome(this);});
                }else{
                    ui.post(()->{if(!alive())return;flushUpdates();finished=true;ready=chapterResult;TranslationLinks.clearPending(app,source);status="Перевод завершён";host.liveChrome(this);if(host.mayAutoOpenLive(this))openReady(readingMode);});
                }
            }catch(Exception e){if(whole)TranslationDownloadStore.failed(app,source,e.getMessage());ui.post(()->{if(!alive())return;failed=true;status=e.getMessage()==null?"Перевод приостановлен":e.getMessage();host.liveChrome(this);});}
        },"reader-live-translation");worker.start();
    }
    void stop(){cancelled.set(true);ui.removeCallbacksAndMessages(null);updates.clear();if(worker!=null)worker.interrupt();}
    void resumeView(){if(finished&&host.mayAutoOpenLive(this))openReady(readingMode);}
    void back(){if(alive())host.leaveLiveTranslation(this,visibleSource());}
    void openReady(int requestedMode){
        if(!alive()||opening)return;
        if(ready==null){host.liveMessage("Дождитесь готовности текущей главы для этого режима");return;}
        TranslatedBookSession.Result snapshot=ready;int at=visibleSource();opening=true;
        new Thread(()->{try{
            TranslationLinks.Entry e=TranslationLinks.entry(app,snapshot.uri);
            if(e==null||!e.covers(at))throw new java.io.IOException("Этот участок ещё не готов к озвучиванию. Вернитесь к переведённой главе.");
            UnifiedBookSession translated=UnifiedBookSession.open(app,Uri.parse(snapshot.uri));
            int word=translated.words.atCharacter(TranslatedBookSession.map(e.meta.getJSONArray("ranges"),at,false));
            ui.post(()->{if(alive())host.finishLiveTranslation(this,new TranslatedBookSession.Result(snapshot.uri,word),requestedMode);});
        }catch(Exception e){ui.post(()->{if(alive()){opening=false;host.liveMessage(e.getMessage()==null?"Не удалось открыть готовый перевод":e.getMessage());}});}},"reader-live-open").start();
    }
    private void progress(int done,int total,String kind){if(done!=1&&done!=total&&done%5!=0)return;ui.post(()->{if(alive()){status=kind+" · "+done+" / "+total;host.liveChrome(this);}});}
    private void publish(int start,int end,String value){if(cancelled.get())return;updates.put(start,new Update(start,end,value));if(flushPosted.compareAndSet(false,true))ui.post(this::flushUpdates);}
    private void flushUpdates(){
        if(!alive()){updates.clear();flushPosted.set(false);return;}
        int firstVisible=layout.findFirstVisibleItemPosition();View first=firstVisible<0?null:layout.findViewByPosition(firstVisible);int top=first==null?0:first.getTop();
        TreeSet<Integer> changed=new TreeSet<>();int processed=0;for(Map.Entry<Integer,Update> entry:updates.entrySet()){
            if(processed++>=256)break;Update update=entry.getValue();if(!updates.remove(entry.getKey(),update))continue;
            Integer pos=positions.get(update.start);if(pos!=null&&blocks.get(pos).end==update.end&&!Objects.equals(results.put(update.start,update.value),update.value))changed.add(pos);
        }
        if(!changed.isEmpty()&&list instanceof ReaderPageList)((ReaderPageList)list).resetPages();
        int a=-1,b=-1;for(int pos:changed){if(a<0){a=b=pos;}else if(pos==b+1)b=pos;else{rows.notifyItemRangeChanged(a,b-a+1);a=b=pos;}}if(a>=0)rows.notifyItemRangeChanged(a,b-a+1);
        if(!changed.isEmpty()&&firstVisible>=0&&list.getScrollState()==RecyclerView.SCROLL_STATE_IDLE&&changed.first()<firstVisible)layout.scrollToPositionWithOffset(firstVisible,top-list.getPaddingTop());
        host.liveChrome(this);flushPosted.set(false);if(!updates.isEmpty()&&flushPosted.compareAndSet(false,true))ui.postDelayed(this::flushUpdates,24);
    }
    private void updateTitles(TranslatedBookSession.Result snapshot){try{
        TranslationLinks.Entry e=TranslationLinks.entry(app,snapshot.uri);if(e==null)return;org.json.JSONArray labels=e.meta.optJSONArray("labels");if(labels==null)return;Map<Integer,String> batch=new HashMap<>();for(int i=0;i<labels.length();i++){org.json.JSONArray row=labels.getJSONArray(i);batch.put(row.getInt(0),row.getString(2));}
        ui.post(()->{if(!alive())return;titles.putAll(batch);for(int chapter:batch.keySet()){int pos=TranslationBlockPlan.at(blocks,chapter);if(pos>=0&&pos<blocks.size())rows.notifyItemChanged(pos);}host.liveChrome(this);});
    }catch(Exception ignored){}}
    private final class Rows extends RecyclerView.Adapter<Rows.Holder>{
        Rows(){setHasStableIds(true);}
        final class Holder extends RecyclerView.ViewHolder{final LinearLayout header;final TextView text;Holder(LinearLayout box,LinearLayout header,TextView text){super(box);this.header=header;this.text=text;}}
        @Override public long getItemId(int position){return blocks.get(position).start;}
        @Override public Holder onCreateViewHolder(ViewGroup parent,int type){LinearLayout box=new LinearLayout(host);box.setOrientation(LinearLayout.VERTICAL);box.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));LinearLayout header=new LinearLayout(host);header.setOrientation(LinearLayout.VERTICAL);box.addView(header,new LinearLayout.LayoutParams(-1,-2));TextView text=new ReaderMarginMarksTextView(host);text.setTextIsSelectable(false);box.addView(text,new LinearLayout.LayoutParams(-1,-2));return new Holder(box,header,text);}
        @Override public void onBindViewHolder(Holder h,int pos){
            TranslationBlockPlan.Block b=blocks.get(pos);BookChapterIndex.Chapter chapter=original.book.chapters.atChar(b.start);boolean first=pos==0||chapter!=null&&original.book.chapters.atChar(blocks.get(pos-1).start)!=chapter;
            h.header.removeAllViews();h.header.setVisibility(first?View.VISIBLE:View.GONE);
            if(first){String name=chapter==null?original.book.title:chapter.title;String heading=chapter==null?name:titles.getOrDefault(chapter.startChar,name);String lang=settings.source.equals("auto")?"":" · "+settings.source;
                TranslationChapterCards.Card card=new TranslationChapterCards.Card(b.start,chapter==null?original.book.text.length():chapter.endChar,b.start,b.start,true,false,source,source,name,TranslationLinks.snippet(original.book.text,b.start),"Читать оригинал"+lang,heading);
                h.header.addView(host.liveChapterCard(card,ReaderLiveTranslation.this::back));}
            String translated=results.get(b.start);host.liveTypography(h.text);h.text.setText(translated==null?"Перевод блока…":translated);h.text.setAlpha(translated==null?.50f:1f);
        }
        @Override public int getItemCount(){return blocks.size();}
    }
}
