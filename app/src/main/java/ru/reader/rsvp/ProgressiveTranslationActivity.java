package ru.reader.rsvp;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/** A progressive viewport for an unfinished translation. Completed snapshots open
 * in the existing ReaderActivity: never mutate its immutable word/TTS indexes. */
public final class ProgressiveTranslationActivity extends Activity {
    private final AtomicBoolean cancelled=new AtomicBoolean();
    private Thread worker;
    private String source="";private int character,readingMode;private boolean whole;
    private TranslationSettings settings;private UnifiedBookSession original;
    private TextView status;private Button openReady,retry;private RecyclerView list;private LinearLayoutManager layout;
    private List<TranslationBlockPlan.Block> blocks=Collections.emptyList();
    private final Map<Integer,Integer> positions=new HashMap<>();private final Map<Integer,String> results=new HashMap<>();
    private static final class Update{final int start,end;final String value;Update(int start,int end,String value){this.start=start;this.end=end;this.value=value;}}
    private final java.util.concurrent.ConcurrentHashMap<Integer,Update> updates=new java.util.concurrent.ConcurrentHashMap<>();
    private final AtomicBoolean flushPosted=new AtomicBoolean();private final android.os.Handler ui=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Map<Integer,String> titles=new HashMap<>();
    private Rows rows;private TranslatedBookSession.Result ready;
    static Intent intent(android.content.Context c,String uri,int character,boolean whole,int mode,boolean resume){return new Intent(c,ProgressiveTranslationActivity.class).putExtra("source",uri).putExtra("character",character).putExtra("whole",whole).putExtra("mode",mode).putExtra("resume",resume);}
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView label(String value,int sp){TextView v=new TextView(this);v.setText(value);v.setTextSize(sp);v.setTextColor(UiColorScheme.foreground(this));return v;}
    private GradientDrawable shape(int color){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(12));return d;}
    private Button button(String text,Runnable action){Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextColor(UiColorScheme.foreground(this));b.setBackground(shape(UiColorScheme.neutral(this)));b.setMinHeight(dp(48));b.setOnClickListener(v->action.run());return b;}
    @Override protected void onCreate(Bundle state){super.onCreate(state);source=getIntent().getStringExtra("source");if(source==null||source.isEmpty()){finish();return;}character=state==null?getIntent().getIntExtra("character",0):state.getInt("character",getIntent().getIntExtra("character",0));readingMode=getIntent().getIntExtra("mode",0);whole=getIntent().getBooleanExtra("whole",false);JSONObject pending=(state!=null||getIntent().getBooleanExtra("resume",false))?TranslationLinks.pending(this,source):null;settings=TranslationLinks.pendingSettings(this,pending);if(pending!=null)whole=pending.optBoolean("whole",whole);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(UiColorScheme.background(this));root.setPadding(dp(12),dp(8),dp(12),dp(8));setContentView(root);
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);ImageButton back=new ImageButton(this);back.setImageResource(android.R.drawable.ic_menu_revert);back.setColorFilter(UiColorScheme.foreground(this));back.setBackgroundColor(android.graphics.Color.TRANSPARENT);header.addView(back,new LinearLayout.LayoutParams(dp(48),dp(48)));back.setContentDescription("Оригинал");back.setOnClickListener(v->backToOriginal());TextView name=label("Перевод · "+settings.label(),18);name.setTypeface(Typeface.DEFAULT,Typeface.BOLD);header.addView(name,new LinearLayout.LayoutParams(0,-2,1));root.addView(header);
        status=label("Подготовка текста…",13);status.setPadding(dp(8),dp(6),dp(8),dp(6));root.addView(status);
        list=new RecyclerView(this);layout=new LinearLayoutManager(this);list.setLayoutManager(layout);list.setItemAnimator(null);rows=new Rows();list.setAdapter(rows);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        openReady=button("Открыть готовую главу в читалке",this::openReady);openReady.setVisibility(View.GONE);root.addView(openReady,new LinearLayout.LayoutParams(-1,-2));retry=button("Продолжить перевод",this::startWork);retry.setVisibility(View.GONE);root.addView(retry,new LinearLayout.LayoutParams(-1,-2));startWork();
    }
    private boolean alive(){return !cancelled.get()&&!isFinishing()&&!isDestroyed();}
    private void startWork(){if(worker!=null&&worker.isAlive())return;cancelled.set(false);retry.setVisibility(View.GONE);status.setText("Подготовка текста…");final android.content.Context app=getApplicationContext();worker=new Thread(()->{
        try{UnifiedBookSession book=UnifiedBookSession.open(app,Uri.parse(source));if(cancelled.get())return;original=book;int at=Math.max(0,Math.min(book.book.text.length()-1,character));BookChapterIndex.Chapter c=book.book.chapters.atChar(at);int start=whole||c==null?0:c.startChar,end=whole||c==null?book.book.text.length():c.endChar;
            List<TranslationBlockPlan.Block> plan=TranslationBlockPlan.blocks(book.book.text,book.book.chapters,start,end);if(plan.isEmpty())throw new java.io.IOException("Нет текста для перевода");TranslationLinks.pending(app,source,at,whole,settings);
            runOnUiThread(()->{if(!alive())return;blocks=plan;positions.clear();results.clear();titles.clear();for(int i=0;i<plan.size();i++)positions.put(plan.get(i).start,i);rows.notifyDataSetChanged();layout.scrollToPositionWithOffset(TranslationBlockPlan.at(plan,at),dp(8));status.setText("Перевод выполняется · можно читать готовый текст");});
            // Publish all saved blocks first, even if they are outside the active chapter.
            List<Integer> order=TranslationBlockPlan.order(plan,at,book.book.chapters);int warm=0;for(int n:order){if(warm++>=64)break;TranslationHttpClient.check(cancelled::get);TranslationBlockPlan.Block b=plan.get(n);String value=TranslationManager.cached(app,settings,b.text);if(value!=null)publish(b.start,b.end,value);}
            // The currently read chapter becomes a stable playable snapshot first.
            TranslatedBookSession.Result chapter=TranslatedBookSession.build(app,book,at,true,settings,cancelled::get,(done,total)->progress(done,total,"Глава"),this::publish);
            updateTitles(chapter);runOnUiThread(()->{if(!alive())return;ready=chapter;openReady.setVisibility(View.VISIBLE);openReady.setText("Открыть готовую главу в читалке");});
            TranslatedBookSession.Result result=whole?TranslatedBookSession.build(app,book,at,false,settings,cancelled::get,(done,total)->progress(done,total,"Произведение"),this::publish):chapter;
            updateTitles(result);TranslationLinks.clearPending(app,source);runOnUiThread(()->{if(!alive())return;ready=result;status.setText("Перевод завершён");openReady.setText(whole?"Открыть произведение в читалке":"Открыть главу в читалке");openReady.setVisibility(View.VISIBLE);});
        }catch(Exception e){runOnUiThread(()->{if(!alive())return;status.setText("Перевод приостановлен. Готовые блоки сохранены.\n"+(e.getMessage()==null?"Ошибка перевода":e.getMessage()));retry.setVisibility(View.VISIBLE);});}
    },"progressive-translation");worker.start();}
    private void progress(int done,int total,String kind){if(done!=1&&done!=total&&done%10!=0)return;runOnUiThread(()->{if(alive())status.setText(kind+" · "+done+" / "+total+" блоков");});}
    private void publish(int start,int end,String value){updates.put(start,new Update(start,end,value));if(flushPosted.compareAndSet(false,true))ui.post(this::flushUpdates);}
    private void flushUpdates(){if(!alive()){updates.clear();flushPosted.set(false);return;}TreeSet<Integer> changed=new TreeSet<>();int processed=0;for(Map.Entry<Integer,Update> item:updates.entrySet()){if(processed++>=256)break;Update update=item.getValue();if(!updates.remove(item.getKey(),update))continue;Integer pos=positions.get(update.start);if(pos!=null&&blocks.get(pos).end==update.end&&!Objects.equals(results.put(update.start,update.value),update.value))changed.add(pos);}
        int first=-1,last=-1;for(int pos:changed){if(first<0){first=last=pos;}else if(pos==last+1)last=pos;else{rows.notifyItemRangeChanged(first,last-first+1);first=last=pos;}}if(first>=0)rows.notifyItemRangeChanged(first,last-first+1);
        flushPosted.set(false);if(!updates.isEmpty()&&flushPosted.compareAndSet(false,true))ui.postDelayed(this::flushUpdates,24);}
    private void updateTitles(TranslatedBookSession.Result result){try{TranslationLinks.Entry e=TranslationLinks.entry(getApplicationContext(),result.uri);if(e==null)return;org.json.JSONArray labels=e.meta.optJSONArray("labels");if(labels==null)return;Map<Integer,String> batch=new HashMap<>();for(int i=0;i<labels.length();i++){org.json.JSONArray row=labels.getJSONArray(i);batch.put(row.getInt(0),row.getString(2));}runOnUiThread(()->{if(!alive())return;titles.putAll(batch);for(int chapter:batch.keySet()){int pos=TranslationBlockPlan.at(blocks,chapter);if(pos>=0&&pos<blocks.size())rows.notifyItemChanged(pos);}});}catch(Exception ignored){}}
    private int visibleSource(){int pos=layout==null?-1:layout.findFirstVisibleItemPosition();return pos>=0&&pos<blocks.size()?blocks.get(pos).start:character;}
    private void backToOriginal(){int at=visibleSource();if(original!=null){int word=original.words.atCharacter(at);startActivity(new Intent(this,ReaderActivity.class).putExtra("book_uri",source).putExtra("word_index",word).putExtra("reading_mode_override",readingMode));}finish();}
    private void openReady(){if(ready==null)return;TranslatedBookSession.Result r=ready;int at=visibleSource();try{TranslationLinks.Entry e=TranslationLinks.entry(this,r.uri);if(e!=null&&e.covers(at)){// Map off the UI thread; no new translation request.
            openReady.setEnabled(false);new Thread(()->{try{UnifiedBookSession b=UnifiedBookSession.open(getApplicationContext(),Uri.parse(r.uri));int word=b.words.atCharacter(TranslatedBookSession.map(e.meta.getJSONArray("ranges"),at,false));runOnUiThread(()->launch(r.uri,word));}catch(Exception ex){runOnUiThread(()->launch(r.uri,r.word));}},"translation-open-ready").start();return;}}catch(Exception ignored){}launch(r.uri,r.word);}
    private void launch(String uri,int word){if(!alive())return;TranslationLinks.remember(this,source,uri);startActivity(new Intent(this,ReaderActivity.class).putExtra("book_uri",uri).putExtra("word_index",word).putExtra("reading_mode_override",readingMode));finish();}
    @Override protected void onSaveInstanceState(Bundle out){out.putInt("character",visibleSource());super.onSaveInstanceState(out);}
    @Override public void onBackPressed(){backToOriginal();}
    @Override protected void onDestroy(){cancelled.set(true);ui.removeCallbacksAndMessages(null);updates.clear();if(worker!=null)worker.interrupt();super.onDestroy();}
    private final class Rows extends RecyclerView.Adapter<Rows.Holder>{
        Rows(){setHasStableIds(true);}class Holder extends RecyclerView.ViewHolder{final LinearLayout box;final TextView title,text;final LinearLayout card;final TextView preview;Holder(LinearLayout box,TextView title,TextView text,LinearLayout card,TextView preview){super(box);this.box=box;this.title=title;this.text=text;this.card=card;this.preview=preview;}}
        @Override public long getItemId(int pos){return blocks.get(pos).start;}
        @Override public Holder onCreateViewHolder(ViewGroup parent,int type){LinearLayout box=new LinearLayout(ProgressiveTranslationActivity.this);box.setOrientation(LinearLayout.VERTICAL);box.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));box.setPadding(dp(8),dp(5),dp(8),dp(5));TextView title=label("",20);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);box.addView(title);LinearLayout card=new LinearLayout(ProgressiveTranslationActivity.this);card.setGravity(Gravity.CENTER_VERTICAL);card.setBackground(shape(UiColorScheme.neutral(ProgressiveTranslationActivity.this)));card.setPadding(dp(8),dp(6),dp(8),dp(6));ImageView cover=new ImageView(ProgressiveTranslationActivity.this);cover.setScaleType(ImageView.ScaleType.FIT_CENTER);card.addView(cover,new LinearLayout.LayoutParams(dp(44),dp(66)));CoverImageLoader.show(cover,source,true);TextView preview=label("",13);preview.setMaxLines(5);preview.setPadding(dp(8),0,0,0);card.addView(preview,new LinearLayout.LayoutParams(0,-2,1));box.addView(card,new LinearLayout.LayoutParams(-1,-2));TextView text=label("",Math.max(14,Math.min(32,getSharedPreferences("reader",0).getInt("size",26))));text.setPadding(0,dp(8),0,dp(8));text.setTextIsSelectable(true);box.addView(text);return new Holder(box,title,text,card,preview);}
        @Override public void onBindViewHolder(Holder h,int pos){TranslationBlockPlan.Block b=blocks.get(pos);BookChapterIndex.Chapter chapter=original==null?null:original.book.chapters.atChar(b.start);boolean first=pos==0||chapter!=null&&original.book.chapters.atChar(blocks.get(pos-1).start)!=chapter;h.title.setVisibility(first?View.VISIBLE:View.GONE);h.card.setVisibility(first?View.VISIBLE:View.GONE);if(first){String name=chapter==null?original.book.title:chapter.title;h.title.setText(chapter==null?name:titles.getOrDefault(chapter.startChar,name));h.preview.setText("Читать оригинал · "+settings.source+"\n"+name+"\n"+TranslationLinks.snippet(original.book.text,b.start));h.card.setOnClickListener(v->backToOriginal());}String ready=results.get(b.start);h.text.setText(ready==null?"Перевод блока…":ready);h.text.setAlpha(ready==null?.55f:1f);}
        @Override public int getItemCount(){return blocks.size();}
    }
}
