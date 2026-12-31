package ru.reader.rsvp;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.documentfile.provider.DocumentFile;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Read-only navigation of the exact SAF book and private per-book synthesis cache.
 * Destructive operations are explicit and use the shared download mutation barrier. */
final class EdgeSavedFilesBrowser {
    static final int EXPORT=518;
    private final Activity host;
    private final String uri,title;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final ArrayList<DocumentFile> trail=new ArrayList<>();
    private final ArrayList<Row> rows=new ArrayList<>();
    private TextView path,summary,savedTab,cacheTab,technicalTab,up,manage,playing;
    private ListView list;
    private Rows adapter;
    private boolean cache,technical,closed,mutating;
    private int generation;
    private Row exportRow;
    private MediaPlayer preview;
    private final PlaybackAudioFocus focus;
    private static final class Row {
        final DocumentFile doc; final String name,description; final JSONObject meta; final boolean directory; final long bytes;
        Row(DocumentFile doc,String name,String description,JSONObject meta,boolean directory,long bytes){this.doc=doc;this.name=name;this.description=description;this.meta=meta;this.directory=directory;this.bytes=bytes;}
        boolean audio(){return EdgeAudioFormat.forFilename(name)!=null;}
    }
    EdgeSavedFilesBrowser(Activity host,String uri,String title){this.host=host;this.uri=uri;this.title=title==null||title.isEmpty()?"Книга":title;focus=new PlaybackAudioFocus(host,this::stopPreview);}
    private int dp(int n){return Math.round(host.getResources().getDisplayMetrics().density*n);}
    private TextView text(String value,int sp,boolean bold){TextView v=new TextView(host);v.setText(value);v.setTextSize(sp);v.setTextColor(UiColorScheme.foreground(host));if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;}
    private GradientDrawable panel(boolean selected){return UiColorScheme.selectionOutline(host,selected,UiColorScheme.neutral(host),13);}
    private TextView action(String value,Runnable run){TextView v=text(value,14,true);v.setGravity(Gravity.CENTER);v.setMinHeight(dp(48));v.setPadding(dp(9),dp(8),dp(9),dp(8));v.setBackground(panel(false));v.setOnClickListener(x->run.run());return v;}
    private void bar(LinearLayout parent,View... items){LinearLayout r=new LinearLayout(host);r.setGravity(Gravity.CENTER_VERTICAL);parent.addView(r,new LinearLayout.LayoutParams(-1,-2));for(int i=0;i<items.length;i++){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);if(i>0)p.leftMargin=dp(5);r.addView(items[i],p);}}
    void open(){
        LinearLayout root=new LinearLayout(host);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(12),dp(18),dp(12),dp(8));root.setBackgroundColor(UiColorScheme.background(host));host.setContentView(root);SafeSystemBars.matchBackground(host,UiColorScheme.background(host));
        AppToolbar.add(host,root,"Файлы озвучивания");
        TextView book=text(title,16,true);book.setPadding(0,dp(9),0,dp(9));root.addView(book);
        savedTab=action("Скачанные главы",()->select(false));cacheTab=action("Временный кэш",()->select(true));bar(root,savedTab,cacheTab);
        path=text("",12,false);path.setTextIsSelectable(true);path.setTextColor(UiColorScheme.muted(host));path.setPadding(0,dp(8),0,dp(4));root.addView(path);
        summary=text("",13,false);summary.setPadding(0,0,0,dp(8));root.addView(summary);
        up=action("Назад",()->{if(!back())host.finish();});technicalTab=action("JSON: скрыты",()->{technical=!technical;refresh();});bar(root,up,technicalTab,action("Обновить",this::refresh));
        list=new ListView(host);list.setDividerHeight(dp(4));adapter=new Rows();list.setAdapter(adapter);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        list.setOnItemClickListener((p,v,i,id)->{if(i<0||i>=rows.size())return;Row row=rows.get(i);if(row.directory){stopPreview();trail.add(row.doc);refresh();}else details(row);});
        list.setOnItemLongClickListener((p,v,i,id)->{if(i>=0&&i<rows.size())details(rows.get(i));return true;});
        playing=action("Остановить фрагмент",this::stopPreview);playing.setVisibility(View.GONE);root.addView(playing);
        manage=action("Управление загрузками",this::manage);root.addView(manage);refresh();
    }
    private void select(boolean next){if(mutating)return;stopPreview();cache=next;trail.clear();refresh();}
    private File cacheFolder(){return new File(EdgeBookStorage.bookFolder(host,uri,title),"EdgeTTS");}
    private void manage(){
        if(cache){new SwipeDialogs.Builder(host).setTitle("Очистить временный кэш?").setMessage("Озвучивание и загрузки этой книги будут остановлены. Готовые главы в папке Book, исходная книга и очередь загрузки сохранятся. Незавершённое аудио может потребовать повторного синтеза.")
                .setNegativeButton("Отмена",null).setPositiveButton("Очистить",(d,w)->clearCache()).show();}
        else host.startActivity(new Intent(host,EdgeChapterDownloadsActivity.class).putExtra("book_uri",uri).putExtra("book_title",title));
    }
    private void refresh(){
        if(closed||mutating)return;final int request=++generation;final boolean temp=cache,showTechnical=technical;
        final ArrayList<DocumentFile> at=new ArrayList<>(trail);savedTab.setBackground(panel(!cache));cacheTab.setBackground(panel(cache));technicalTab.setText(technical?"JSON: видны":"JSON: скрыты");manage.setText(cache?"Очистить временный кэш":"Управление загрузками");summary.setText("Чтение файлов…");rows.clear();adapter.notifyDataSetChanged();
        io.execute(()->{
            ArrayList<Row> result=new ArrayList<>();String location="",message="";
            try{
                DocumentFile root=temp?DocumentFile.fromFile(cacheFolder()):EdgeChapterArchive.browseChapters(host,uri,title);
                DocumentFile current=at.isEmpty()?root:at.get(at.size()-1);
                if(current==null){location=temp?cacheFolder().getAbsolutePath():String.valueOf(EdgeFolderPicker.selected(host));message="Пока нет сохранённых глав.";}
                else{
                    location="file".equals(current.getUri().getScheme())?current.getUri().getPath():current.getUri().toString();
                    if(!current.exists()){message=temp?"Временный кэш пуст.":"Папка недоступна.";}
                    else{
                        Map<String,JSONObject> metadata=new HashMap<>();
                        if(!temp&&!at.isEmpty())try{
                            DocumentFile chapter=at.get(0);JSONObject index=EdgeChapterArchive.browseIndex(host,chapter);
                            JSONArray segments=index.optJSONArray("segments");if(segments!=null)for(int n=0;n<segments.length();n++){JSONObject item=segments.optJSONObject(n);if(item!=null){String f=item.optString("audioFile",String.format(Locale.ROOT,"%04d.mp3",n+1));metadata.put(f,item);}}
                            String merged=index.optString("audioFile","");if(!merged.isEmpty())metadata.put(merged,index);
                        }catch(Exception ignored){}
                        DocumentFile[] children=current.listFiles();Arrays.sort(children,Comparator.comparing(f->String.valueOf(f.getName())));long bytes=0;int audioCount=0,dirs=0;
                        for(DocumentFile f:children){String name=f.getName();if(name==null)continue;boolean directory=f.isDirectory();boolean audio=EdgeAudioFormat.forFilename(name)!=null;
                            if(!directory&&!audio&&!(showTechnical&&name.endsWith(".json")))continue;
                            if(temp&&directory)continue; // only the flat, per-book audio cache; no unrelated private data
                            if(!temp&&at.isEmpty()&&!directory)continue;
                            JSONObject meta=metadata.get(name);long size=directory?0:f.length();String desc;
                            if(directory){dirs++;desc="Папка";if(!temp&&at.isEmpty())try{JSONObject index=EdgeChapterArchive.browseIndex(host,f);JSONArray segments=index.optJSONArray("segments");desc=("fragments".equals(index.optString("mode"))?"Фрагментов: "+(segments==null?0:segments.length()):"Единый MP3 / прежний формат");if(index.length()==0)desc="Индекс главы отсутствует";}catch(Exception bad){desc="Индекс главы недоступен";}}
                            else{desc=formatBytes(size);if(audio){audioCount++;bytes+=size;if(meta!=null&&meta.optLong("rawMs",-1)>=0)desc+=" · "+duration(meta.optLong("rawMs"));if(meta!=null&&meta.has("start"))desc+=" · слова "+(meta.optInt("start")+1)+"–"+meta.optInt("end");}}
                            result.add(new Row(f,name,desc,meta,directory,size));
                        }
                        message=!temp&&at.isEmpty()?"Папок глав: "+dirs+" · откройте главу для просмотра файлов и размера":(dirs>0?"Папок: "+dirs+" · ":"")+"Аудиофайлов: "+audioCount+" · "+formatBytes(bytes)+(temp?" (только кэш этой книги)":"");
                        if(result.isEmpty())message+="\nНет файлов для отображения.";
                    }
                }
            }catch(Exception e){message="Не удалось открыть: "+e.getMessage();}
            final String address=location,info=message;
            host.runOnUiThread(()->{if(closed||request!=generation)return;path.setText(address);summary.setText(info);rows.clear();rows.addAll(result);adapter.notifyDataSetChanged();});
        });
    }
    private static String formatBytes(long bytes){return bytes>=1048576?String.format(Locale.ROOT,"%.2f МБ",bytes/1048576d):String.format(Locale.ROOT,"%.1f КБ",bytes/1024d);}
    private static String duration(long ms){return String.format(Locale.ROOT,"%d:%02d.%03d",ms/60000,ms/1000%60,ms%1000);}
    private String address(Row row){Uri u=row.doc.getUri();return "file".equals(u.getScheme())?u.getPath():u.toString();}
    private void details(Row row){
        if(row.directory){new SwipeDialogs.Builder(host).setTitle(row.name).setMessage(address(row)).setNeutralButton("Копировать путь",(d,w)->copy(address(row))).setPositiveButton("Открыть",(d,w)->{trail.add(row.doc);refresh();}).show();return;}
        String info=row.description+"\n"+address(row);if(row.meta!=null&&!row.meta.optString("text").isEmpty())info+="\n\n"+row.meta.optString("text");
        final String base=info;final int request=generation;
        if(!row.audio()){showDetails(row,base);return;}
        io.execute(()->{String more=base;
            if(row.meta==null||row.meta.optLong("rawMs",-1)<0){MediaMetadataRetriever mmr=new MediaMetadataRetriever();try{mmr.setDataSource(host,row.doc.getUri());String ms=mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);if(ms!=null)more+="\nДлительность: "+duration(Long.parseLong(ms));}catch(Exception ignored){}finally{try{mmr.release();}catch(Exception ignored){}}}
            final String message=more;host.runOnUiThread(()->{if(!closed&&request==generation&&!host.isFinishing())showDetails(row,message);});
        });
    }
    private void showDetails(Row row,String info){
        LinearLayout choices=new LinearLayout(host);choices.setOrientation(LinearLayout.VERTICAL);TextView text=text(info,14,false);text.setTextIsSelectable(true);text.setPadding(dp(10),dp(8),dp(10),dp(8));android.widget.ScrollView scroll=new android.widget.ScrollView(host);scroll.addView(text);choices.addView(scroll,new LinearLayout.LayoutParams(-1,dp(220)));
        if(row.audio())choices.addView(action("Прослушать оригинальный файл",()->play(row)));
        else choices.addView(action("Посмотреть JSON",()->viewJson(row)));
        choices.addView(action("Копировать путь / URI",()->copy(address(row))));
        if(row.meta!=null&&!row.meta.optString("text").isEmpty())choices.addView(action("Копировать текст",()->copy(row.meta.optString("text"))));
        choices.addView(action("Копировать файл / экспорт",()->export(row)));
        new SwipeDialogs.Builder(host).setTitle(row.name).setView(choices).setPositiveButton("Закрыть",null).show();
    }
    private void viewJson(Row row){io.execute(()->{try(InputStream in=host.getContentResolver().openInputStream(row.doc.getUri())){if(in==null)throw new IOException("Файл недоступен");ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[4096];int n;while(out.size()<256*1024&&(n=in.read(b,0,Math.min(b.length,256*1024-out.size())))>0)out.write(b,0,n);String contents=new String(out.toByteArray(),StandardCharsets.UTF_8);if(row.bytes>out.size())contents+="\n… (предпросмотр до 256 КБ)";final String value=contents;host.runOnUiThread(()->{if(!closed&&!host.isFinishing()){TextView t=text(value,12,false);t.setTextIsSelectable(true);android.widget.ScrollView s=new android.widget.ScrollView(host);s.addView(t);new SwipeDialogs.Builder(host).setTitle(row.name).setView(s).setPositiveButton("Закрыть",null).show();}});}catch(Exception e){toast("Не удалось прочитать JSON");}});}
    private void copy(String value){ClipboardManager clipboard=(ClipboardManager)host.getSystemService(Context.CLIPBOARD_SERVICE);if(clipboard!=null){clipboard.setPrimaryClip(ClipData.newPlainText("Edge TTS",value));toast("Скопировано");}}
    private void play(Row row){
        stopPreview();try{
            AudioModeCoordinator.stopEdge(host);AudioModeCoordinator.pauseLocal(host);ReaderTtsController.stopLocal(host);
            if(!focus.acquire()){toast("Аудиофокус недоступен");return;}
            MediaPlayer p=new MediaPlayer();preview=p;p.setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build());p.setDataSource(host,row.doc.getUri());
            p.setOnPreparedListener(m->{if(preview==m&&!closed){m.start();playing.setText("Остановить · "+row.name);playing.setVisibility(View.VISIBLE);}});
            p.setOnCompletionListener(m->{if(preview==m)stopPreview();});p.setOnErrorListener((m,a,b)->{if(preview==m){stopPreview();toast("Не удалось воспроизвести файл");}return true;});p.prepareAsync();
        }catch(Exception e){stopPreview();toast("Не удалось открыть аудио: "+e.getMessage());}
    }
    void stopPreview(){MediaPlayer old=preview;preview=null;if(old!=null)try{old.release();}catch(Exception ignored){}focus.release();if(playing!=null)playing.setVisibility(View.GONE);}
    private void export(Row row){exportRow=row;Intent pick=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);EdgeAudioFormat format=EdgeAudioFormat.forFilename(row.name);pick.setType(format==null?"application/json":format.mime);pick.putExtra(Intent.EXTRA_TITLE,row.name);pick.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_READ_URI_PERMISSION);try{host.startActivityForResult(pick,EXPORT);}catch(Exception e){exportRow=null;toast("Системный проводник недоступен");}}
    boolean result(int request,int result,Intent data){if(request!=EXPORT)return false;Row row=exportRow;exportRow=null;if(result!=Activity.RESULT_OK||row==null||data==null||data.getData()==null)return true;Uri dest=data.getData();if(sameDocument(dest,row.doc.getUri())){toast("Нельзя копировать файл поверх оригинала");return true;}
        io.execute(()->{try(InputStream in=host.getContentResolver().openInputStream(row.doc.getUri());OutputStream out=host.getContentResolver().openOutputStream(dest,"wt")){if(in==null||out==null)throw new IOException("Файл недоступен");byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1)out.write(b,0,n);out.flush();toast("Файл экспортирован");}catch(Exception e){toast("Ошибка экспорта: "+e.getMessage());}});return true;}
    private static boolean sameDocument(Uri a,Uri b){if(a.equals(b))return true;try{return Objects.equals(a.getAuthority(),b.getAuthority())&&android.provider.DocumentsContract.getDocumentId(a).equals(android.provider.DocumentsContract.getDocumentId(b));}catch(Exception ignored){return false;}}
    private void clearCache(){if(mutating)return;stopPreview();mutating=true;summary.setText("Остановка задач и очистка…");io.execute(()->{String status;try{
            DownloadsRepository.Item item=new DownloadsRepository.Item();item.type=DownloadsRepository.EDGE;item.id="edge:"+uri;item.bookUri=uri;item.title=title;
            DownloadOperationCoordinator.run(host.getApplicationContext(),item,()->{File folder=cacheFolder().getCanonicalFile(),root=EdgeBookStorage.booksRoot(host).getCanonicalFile();if(!folder.getPath().startsWith(root.getPath()+File.separator)||!folder.getName().equals("EdgeTTS"))throw new IOException("Неверная папка кэша");File[] files=folder.listFiles();if(files!=null)for(File f:files){if(!f.isFile())continue;String n=f.getName();if(n.endsWith(".mp3"))EdgeTimingRepair.discard(f);if(n.endsWith(".mp3")||n.endsWith(".mp3.words.json")||n.equals("sentences.json")||n.equals("selected_clips.json")||n.equals("committed_clips.log")){if(!f.delete()&&f.exists())throw new IOException("Не удалось удалить "+n);}}EdgeAudioManager.invalidate(folder);});DownloadChangeBus.publish("edge:"+uri);status="Временный кэш очищен. Главы Book сохранены.";
        }catch(Exception e){status="Ошибка очистки: "+e.getMessage();}final String result=status;host.runOnUiThread(()->{if(closed)return;mutating=false;toast(result);trail.clear();refresh();});});}
    private void toast(String message){host.runOnUiThread(()->{if(!closed&&!host.isFinishing())Toast.makeText(host,message,Toast.LENGTH_LONG).show();});}
    boolean back(){if(trail.isEmpty())return false;stopPreview();trail.remove(trail.size()-1);refresh();return true;}
    void close(){closed=true;generation++;stopPreview();io.shutdown();}
    private final class Rows extends BaseAdapter{
        @Override public int getCount(){return rows.size();}@Override public Object getItem(int i){return rows.get(i);}@Override public long getItemId(int i){return i;}
        @Override public View getView(int i,View convert,ViewGroup parent){Row row=rows.get(i);LinearLayout card=new LinearLayout(host);card.setOrientation(LinearLayout.VERTICAL);card.setBackground(panel(false));card.setPadding(dp(12),dp(10),dp(12),dp(10));TextView label=text((row.directory?"▸  ":row.audio()?"♪  ":"{ }  ")+row.name,15,true);label.setMaxLines(2);label.setEllipsize(android.text.TextUtils.TruncateAt.END);card.addView(label);TextView desc=text(row.description,12,false);desc.setTextColor(UiColorScheme.muted(host));card.addView(desc);return card;}
    }
}
