package ru.reader.rsvp;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.MediaDataSource;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** Catalog work starts only when the picker is opened. Preview is a separate,
 * explicitly requested, bounded turn through the same Edge speech queue. */
final class EdgeVoiceCatalog {
    interface Choice {void selected(String id);}
    private static final String CACHE="edge_voice_catalog_v220",STAMP="edge_voice_catalog_at_v220",RECENT="edge_voice_recent_v220";
    private static final long TTL=24*60*60*1000L;
    private static final int MAX_JSON=2*1024*1024,MAX_PREVIEW=512*1024;
    private static final OkHttpClient HTTP=new OkHttpClient.Builder().connectTimeout(6,TimeUnit.SECONDS).readTimeout(8,TimeUnit.SECONDS).callTimeout(12,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build();
    private final Activity host;private final SharedPreferences prefs;private final Choice choice;
    private final Handler main=new Handler(Looper.getMainLooper());private final PlaybackAudioFocus focus;
    private Dialog dialog;private LinearLayout list;private TextView status;private ScrollView scroll;
    private final Set<String> sampled=new HashSet<>();private List<EdgeVoiceList.Voice> online=new ArrayList<>();
    private List<String> history;private final String selected;private Call catalogCall;private EdgeTtsClient previewRequest;private MediaPlayer player;private MediaDataSource source;
    private int previewGeneration;private boolean closed,haveCatalog;private String previewId="";
    private EdgeVoiceCatalog(Activity a,Choice cb){host=a;choice=cb;prefs=a.getSharedPreferences("reader",0);selected=prefs.getString("edge_voice",EdgeVoiceList.DEFAULT);history=history();focus=new PlaybackAudioFocus(a,()->{stopPreview();if(alive())render();});}
    static void show(Activity a,Choice cb){new EdgeVoiceCatalog(a,cb).show();}
    private int dp(int n){return Math.round(n*host.getResources().getDisplayMetrics().density);}
    private TextView text(String value,int sp,int color){TextView t=new TextView(host);t.setText(value);t.setTextSize(sp);t.setTextColor(color);return t;}
    private List<String> history(){ArrayList<String> out=new ArrayList<>();try{JSONArray a=new JSONArray(prefs.getString(RECENT,"[]"));for(int i=0;i<Math.min(a.length(),EdgeVoiceList.RECENT_LIMIT);i++)out.add(a.optString(i));}catch(Exception ignored){}return EdgeVoiceList.recent(out,selected);}
    private static List<EdgeVoiceList.Voice> parse(String json)throws Exception{
        JSONArray data=new JSONArray(json);ArrayList<EdgeVoiceList.Voice> out=new ArrayList<>();Set<String> seen=new HashSet<>();
        for(int i=0;i<data.length()&&out.size()<EdgeVoiceList.MAX_VOICES;i++){
            JSONObject row=data.optJSONObject(i);if(row==null)continue;String id=row.optString("ShortName");
            EdgeVoiceList.Voice voice=EdgeVoiceList.fromId(id,row.optString("Gender"));if(voice!=null&&seen.add(id))out.add(voice);
        }
        return out;
    }
    private void show(){
        try{String saved=prefs.getString(CACHE,"");if(!saved.isEmpty()){online=parse(saved);haveCatalog=!online.isEmpty();}}catch(Exception ignored){}
        UiNavigationSheet.showTopCustom(host,"Голос Microsoft Edge",(container,d)->{
            dialog=d;int ink=UiColorScheme.foreground(host);
            status=text(haveCatalog?"Каталог сохранён. Прослушайте голос на русском.":"Резервный список. Доступность голосов уточняется.",12,ink);container.addView(status);
            TextView refresh=text("Обновить список голосов",14,UiColorScheme.accent(host));refresh.setGravity(Gravity.CENTER_VERTICAL);refresh.setMinHeight(dp(44));refresh.setOnClickListener(v->refresh(true));container.addView(refresh);
            scroll=new ScrollView(host);scroll.setFillViewport(false);list=new LinearLayout(host);list.setOrientation(LinearLayout.VERTICAL);scroll.addView(list,new ScrollView.LayoutParams(-1,-2));
            int available=Math.max(dp(120),(int)(host.getResources().getDisplayMetrics().heightPixels*.58f));container.addView(scroll,new LinearLayout.LayoutParams(-1,available));
            render();dialog.setOnDismissListener(x->close());
        });
        refresh(false);
    }
    private boolean alive(){return !closed&&!host.isFinishing()&&!host.isDestroyed()&&dialog!=null&&dialog.isShowing();}
    private void heading(String name){TextView h=text(name,14,UiColorScheme.muted(host));h.setPadding(dp(6),dp(9),0,dp(5));list.addView(h);}
    private void render(){int pos=scroll.getScrollY();list.removeAllViews();List<EdgeVoiceList.Voice> all=EdgeVoiceList.merge(online,history,selected);
        if(!history.isEmpty()){heading("Недавние");for(String id:history)for(EdgeVoiceList.Voice voice:all)if(voice.id.equals(id)){row(voice);break;}}
        heading("Русские голоса");for(EdgeVoiceList.Voice voice:all)if(!voice.multilingual())row(voice);
        heading("Многоязычные голоса");for(EdgeVoiceList.Voice voice:all)if(voice.multilingual())row(voice);
        scroll.post(()->{if(!closed)scroll.scrollTo(0,pos);});
    }
    private boolean listed(String id){for(EdgeVoiceList.Voice v:online)if(v.id.equals(id))return true;return false;}
    private void row(EdgeVoiceList.Voice voice){
        int ink=UiColorScheme.foreground(host);LinearLayout row=new LinearLayout(host);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(12),dp(7),dp(7),dp(7));row.setMinimumHeight(dp(60));row.setBackground(UiColorScheme.selectionOutline(host,voice.id.equals(selected),UiColorScheme.neutral(host),14));
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.bottomMargin=dp(5);list.addView(row,rp);
        LinearLayout labels=new LinearLayout(host);labels.setOrientation(LinearLayout.VERTICAL);row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));labels.addView(text(voice.name,17,ink));
        String gender="Female".equals(voice.gender)?" · женский":"Male".equals(voice.gender)?" · мужской":"";
        labels.addView(text(EdgeVoiceList.country(voice)+gender,12,UiColorScheme.muted(host)));
        if(voice.multilingual())labels.addView(text(sampled.contains(voice.id)?"MP3 и метки получены":listed(voice.id)?"В каталоге Edge · проверить русский":"Доступность не проверена",11,UiColorScheme.muted(host)));
        if(voice.id.equals(selected))row.addView(SelectionMark.view(host,UiColorScheme.accent(host),"Выбрано"));
        ImageView play=new ImageView(host);play.setImageResource(voice.id.equals(previewId)?R.drawable.ic_pause:R.drawable.ic_play);play.setColorFilter(ink);play.setPadding(dp(10),dp(10),dp(10),dp(10));play.setContentDescription("Прослушать или остановить: "+voice.name);row.addView(play,new LinearLayout.LayoutParams(dp(48),dp(48)));play.setOnClickListener(v->{if(voice.id.equals(previewId)){stopPreview();render();}else preview(voice);});
        row.setOnClickListener(v->{List<String> updated=EdgeVoiceList.recent(history,voice.id);prefs.edit().putString(RECENT,new JSONArray(updated).toString()).apply();dialog.dismiss();choice.selected(voice.id);});
    }
    private void refresh(boolean forced){
        if(closed||catalogCall!=null)return;long age=System.currentTimeMillis()-prefs.getLong(STAMP,0);if(!forced&&haveCatalog&&age>=0&&age<TTL)return;
        status.setText("Обновление каталога в фоне…");
        String url="https://speech.platform.bing.com/consumer/speech/synthesize/readaloud/voices/list?trustedclienttoken="+EdgeToken.TOKEN+"&Sec-MS-GEC="+EdgeToken.generate(EdgeServerClock.adjustedEpochSeconds())+"&Sec-MS-GEC-Version="+EdgeToken.VERSION;
        Request req=new Request.Builder().url(url).header("User-Agent","Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/155.0.0.0 Safari/537.36 Edg/155.0.0.0").header("Accept","application/json").header("Accept-Language","en-US,en;q=0.9").header("Cookie","MUID="+UUID.randomUUID().toString().replace("-","").toUpperCase(java.util.Locale.ROOT)).build();
        Call call=HTTP.newCall(req);catalogCall=call;call.enqueue(new okhttp3.Callback(){
            public void onFailure(Call c,java.io.IOException e){main.post(()->catalogFailed(c,"Каталог недоступен. Используется сохранённый список."));}
            public void onResponse(Call c,Response response){try(Response r=response){
                if(!r.isSuccessful()||r.body()==null)throw new java.io.IOException("HTTP "+r.code());
                if(r.body().contentLength()>MAX_JSON)throw new java.io.IOException("Catalog too large");
                ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=r.body().byteStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>MAX_JSON)throw new java.io.IOException("Catalog too large");out.write(b,0,n);}}
                List<EdgeVoiceList.Voice> parsed=parse(new String(out.toByteArray(),StandardCharsets.UTF_8));if(parsed.isEmpty())throw new java.io.IOException("Empty catalog");
                JSONArray compact=new JSONArray();for(EdgeVoiceList.Voice v:parsed)compact.put(new JSONObject().put("ShortName",v.id).put("Gender",v.gender));
                main.post(()->{if(catalogCall!=c||!alive())return;catalogCall=null;online=parsed;haveCatalog=true;prefs.edit().putString(CACHE,compact.toString()).putLong(STAMP,System.currentTimeMillis()).apply();status.setText("Каталог Edge обновлён. Русское произношение проверьте кнопкой ▶.");render();});
            }catch(Exception e){main.post(()->catalogFailed(c,"Не удалось обновить каталог. Резервные голоса сохранены."));}}
        });
    }
    private void catalogFailed(Call c,String message){if(catalogCall!=c)return;catalogCall=null;if(alive())status.setText(message);}
    private void preview(EdgeVoiceList.Voice voice){stopPreview();int generation=++previewGeneration;previewId=voice.id;status.setText("Проверка русского текста: "+voice.name+"…");render();
        previewRequest=EdgeTtsClient.synthesize(EdgeVoiceList.PREVIEW_TEXT,voice.id,"+0%",EdgeSpeechQueue.PREFETCH,new EdgeTtsClient.Callback(){
            public void progress(int chunks,long bytes){}
            public void finished(byte[] mp3,int chunks,String error){finished(mp3,chunks,error,java.util.Collections.emptyList());}
            public void finished(byte[] mp3,int chunks,String error,List<EdgeWordTimings.Boundary> boundaries){main.post(()->{
                if(!alive()||generation!=previewGeneration)return;previewRequest=null;
                if(error!=null||mp3==null||mp3.length==0||mp3.length>MAX_PREVIEW){stopPreview();status.setText("Голос "+voice.name+": MP3 недоступен. "+(error==null?"Повторите позже.":error));render();return;}
                try{
                    AudioModeCoordinator.stopEdge(host);AudioModeCoordinator.pauseLocal(host);ReaderTtsController.stopLocal(host);
                    if(!focus.acquire())throw new IllegalStateException("Аудиофокус недоступен");
                    final byte[] audio=mp3;source=new MediaDataSource(){public int readAt(long position,byte[] buffer,int offset,int size){if(size==0)return 0;if(position<0||position>=audio.length)return -1;int n=(int)Math.min(size,audio.length-position);System.arraycopy(audio,(int)position,buffer,offset,n);return n;}public long getSize(){return audio.length;}public void close(){}};
                    MediaPlayer p=new MediaPlayer();player=p;p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());p.setDataSource(source);
                    p.setOnPreparedListener(m->{if(player==m&&alive()&&generation==previewGeneration){if(boundaries!=null&&!boundaries.isEmpty())sampled.add(voice.id);status.setText(voice.name+(boundaries!=null&&!boundaries.isEmpty()?": MP3 и WordBoundary получены. Слушайте произношение.":": MP3 получен, WordBoundary отсутствует."));render();try{m.start();}catch(RuntimeException playbackFailure){stopPreview();if(alive()){status.setText("Не удалось воспроизвести голос "+voice.name);render();}}}});
                    p.setOnCompletionListener(m->{if(player==m){stopPreview();if(alive())render();}});p.setOnErrorListener((m,w,x)->{if(player==m){stopPreview();if(alive()){status.setText("Не удалось воспроизвести голос "+voice.name);render();}}return true;});p.prepareAsync();
                }catch(Exception ex){stopPreview();status.setText("Не удалось прослушать голос: "+voice.name);render();}
            });}
        });
    }
    private void stopPreview(){previewGeneration++;previewId="";if(previewRequest!=null){previewRequest.cancel();previewRequest=null;}if(player!=null){try{player.release();}catch(Exception ignored){}player=null;}if(source!=null){try{source.close();}catch(Exception ignored){}source=null;}focus.release();}
    private void close(){if(closed)return;closed=true;if(catalogCall!=null){catalogCall.cancel();catalogCall=null;}stopPreview();}
}
