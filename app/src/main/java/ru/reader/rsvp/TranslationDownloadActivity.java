package ru.reader.rsvp;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;

/** Translation chapter management inside the shared Downloads workflow. */
public final class TranslationDownloadActivity extends NavigationActivity {
    static final String EXTRA_SOURCE="translation_download_source";
    private String source="";
    private final Handler handler=new Handler(Looper.getMainLooper());
    private LinearLayout content;
    private boolean visible;
    private int chapterFilter;
    private final Runnable tick=new Runnable(){@Override public void run(){if(!visible)return;render();handler.postDelayed(this,2500);}};
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private TextView text(String value,int sp){TextView v=new TextView(this);v.setText(value);v.setTextSize(sp);v.setTextColor(Color.rgb(38,51,55));return v;}
    private void add(LinearLayout container,View child,int margin){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(margin);container.addView(child,lp);}
    private Button action(LinearLayout parent,String name,Runnable callback){Button b=new Button(this);b.setAllCaps(false);b.setText(name);parent.addView(b,new LinearLayout.LayoutParams(0,dp(54),1));b.setOnClickListener(v->callback.run());return b;}
    private void message(String value){Toast.makeText(this,value,Toast.LENGTH_LONG).show();}
    @Override public void onCreate(Bundle state){super.onCreate(state);source=getIntent().getStringExtra(EXTRA_SOURCE);if(source==null||source.isEmpty()){finish();return;}ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(Color.rgb(230,194,163));content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(16),dp(25),dp(16),dp(40));scroll.addView(content);setContentView(scroll);}
    @Override protected void onResume(){super.onResume();visible=true;tick.run();}
    @Override protected void onPause(){visible=false;handler.removeCallbacks(tick);super.onPause();}
    private void open(String uri){if(uri==null||uri.isEmpty()){message("Перевод ещё не готов");return;}startActivity(new Intent(this,ReaderActivity.class).putExtra("book_uri",uri));}
    private void confirm(String title,String detail,Runnable action){new AlertDialog.Builder(this).setTitle(title).setMessage(detail).setNegativeButton("Отмена",null).setPositiveButton("Подтвердить",(d,w)->{action.run();render();}).show();}
    private void render(){JSONObject job=TranslationDownloadStore.get(this,source);content.removeAllViews();if(job==null){add(content,text("Задание перевода удалено",18),0);return;}
        add(content,text(job.optString("title","Перевод"),25),0);
        add(content,text(job.optString("language","auto")+" → "+job.optString("target","ru")+" · "+job.optString("provider",""),14),6);
        JSONArray chapters=job.optJSONArray("chapters");if(chapters==null)chapters=new JSONArray();final int total=chapters.length(),done=TranslationDownloadStore.done(job);
        add(content,text("Переведено глав: "+done+" из "+total+" · "+(total>0?100*done/total:0)+"%",18),12);
        add(content,text("Состояние: "+job.optString("status","ожидает")+"  "+job.optString("error",""),14),5);
        LinearLayout commands=new LinearLayout(this);add(content,commands,10);
        action(commands,"Продолжить",()->{TranslationDownloadWorker.start(this,source);render();});
        action(commands,"Пауза",()->{TranslationDownloadWorker.pause(this,source);render();});
        LinearLayout secondary=new LinearLayout(this);add(content,secondary,4);
        action(secondary,"Оригинал",()->open(source));
        action(secondary,"Готовая книга",()->open(TranslationDownloadStore.get(this,source).optString("bookUri")));
        LinearLayout manage=new LinearLayout(this);add(content,manage,4);
        action(manage,"Пересобрать",()->{if(done!=total){message("Сначала завершите перевод всех глав");return;}TranslationDownloadWorker.start(this,source);});
        action(manage,"Удалить задание",()->confirm("Удалить задание?","Готовые переводы останутся на устройстве.",()->{TranslationDownloadWorker.pause(this,source);TranslationDownloadStore.forget(this,source,false);finish();}));
        Button delete=new Button(this);delete.setText("Удалить задание и переводы");delete.setAllCaps(false);add(content,delete,2);delete.setOnClickListener(v->confirm("Удалить все переводы?","Оригинальная книга останется без изменений. Это действие нельзя отменить.",()->{TranslationDownloadWorker.pause(this,source);TranslationDownloadStore.forget(this,source,true);finish();}));
        add(content,text("Главы",22),15);
        LinearLayout filters=new LinearLayout(this);add(content,filters,5);
        action(filters,"Все",()->{chapterFilter=0;render();});
        action(filters,"Готовые",()->{chapterFilter=1;render();});
        action(filters,"Ошибки",()->{chapterFilter=2;render();});
        action(filters,"Ожидают",()->{chapterFilter=3;render();});
        for(int i=0;i<chapters.length();i++){JSONObject chapter=chapters.optJSONObject(i);if(chapter==null)continue;
            String state=chapter.optString("status");
            if(chapterFilter==1&&!TranslationDownloadStore.COMPLETE.equals(state))continue;
            if(chapterFilter==2&&!TranslationDownloadStore.FAILED.equals(state))continue;
            if(chapterFilter==3&&!TranslationDownloadStore.QUEUED.equals(state)&&!TranslationDownloadStore.PAUSED.equals(state))continue;
            final int index=i;
            add(content,text((i+1)+". "+chapter.optString("title")+" · "+chapter.optString("status"),17),12);
            if(TranslationDownloadStore.RUNNING.equals(chapter.optString("status"))&&chapter.optInt("blockTotal",0)>0)add(content,text("Блоки: "+chapter.optInt("blockDone")+" / "+chapter.optInt("blockTotal"),13),2);
            if(!chapter.optString("error").isEmpty())add(content,text("Ошибка: "+chapter.optString("error"),13),3);
            LinearLayout row=new LinearLayout(this);add(content,row,3);
            action(row,"Открыть",()->open(chapter.optString("uri")));
            action(row,"Повторить",()->confirm("Перевести главу заново?","Готовый перевод этой главы будет заменён.",()->{TranslationDownloadWorker.pause(this,source);TranslationDownloadStore.resetChapter(this,source,index,true);TranslationDownloadWorker.start(this,source);}));
            action(row,"Удалить",()->confirm("Удалить перевод главы?","Оригинал останется нетронутым. Главу можно перевести повторно.",()->{TranslationDownloadWorker.pause(this,source);TranslationDownloadStore.resetChapter(this,source,index,true);}));
        }
    }
}
