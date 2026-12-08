package ru.reader.rsvp;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A book-scoped, asynchronous gallery. No decoding on the reading UI thread. */
final class ReaderImageGallery {
    private final Activity owner;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private ReaderBookImages.Result result;
    private String key="";
    private Thread scanner;
    private int generation;
    private boolean failed;
    private Dialog gallery,preview;
    private Runnable refresh;
    ReaderImageGallery(Activity owner){this.owner=owner;}
    private int dp(int n){return ReaderCollectionUi.dp(owner,n);}
    ReaderBookImages.Result ready(Uri uri,String revision){return (uri.toString()+"\n"+revision).equals(key)?result:null;}
    void openImage(ReaderBookImages.Image entry){if(result!=null){int at=result.images.indexOf(entry);if(at>=0)showImage(result,at);}}
    void prepare(Uri uri,String revision,String text,java.util.function.Consumer<ReaderBookImages.Result> ready){
        String next=uri.toString()+"\n"+revision;if(next.equals(key)){if(result!=null)ready.accept(result);return;}
        clear();key=next;int serial=generation;
        scanner=new Thread(()->{
            ReaderBookImages.Result loaded=null;try{loaded=ReaderBookImages.scan(owner.getApplicationContext(),uri,text);}catch(Exception|OutOfMemoryError ignored){}
            final ReaderBookImages.Result found=loaded;
            ui.post(()->{if(serial!=generation||owner.isDestroyed()||owner.isFinishing()){if(found!=null)found.close();return;}
                result=found;failed=found==null;scanner=null;if(refresh!=null)refresh.run();if(found!=null)ready.accept(found);});
        },"reader-image-index");scanner.setPriority(Thread.MIN_PRIORITY);scanner.start();
    }
    int count(){return result!=null?result.images.size():failed?-2:key.isEmpty()?0:-1;}
    void clear(){generation++;closePreview();if(gallery!=null){Dialog old=gallery;gallery=null;old.dismiss();}if(scanner!=null)scanner.interrupt();scanner=null;refresh=null;
        if(result!=null)result.close();result=null;failed=false;key="";}
    private void closePreview(){if(preview!=null){Dialog old=preview;preview=null;old.dismiss();}}
    private Dialog dialog(LinearLayout content){
        Dialog d=new Dialog(owner);d.requestWindowFeature(Window.FEATURE_NO_TITLE);d.setContentView(content);
        Window w=d.getWindow();if(w!=null){w.setBackgroundDrawableResource(android.R.color.transparent);}
        d.show();if(w!=null)w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT);return d;
    }
    private LinearLayout surface(){LinearLayout root=new LinearLayout(owner);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(UiColorScheme.background(owner));root.setPadding(dp(12),dp(10),dp(12),dp(10));return root;}
    private TextView label(String value,int sp){TextView v=new TextView(owner);v.setText(value);v.setTextSize(sp);v.setTextColor(UiColorScheme.foreground(owner));return v;}
    private void heading(LinearLayout root,String value,Runnable close){LinearLayout row=new LinearLayout(owner);row.setGravity(Gravity.CENTER_VERTICAL);root.addView(row,new LinearLayout.LayoutParams(-1,dp(52)));
        TextView t=label(value,23);t.setTypeface(android.graphics.Typeface.SERIF,android.graphics.Typeface.BOLD);row.addView(t,new LinearLayout.LayoutParams(0,-2,1));row.addView(ReaderCollectionUi.close(owner,close),new LinearLayout.LayoutParams(dp(44),dp(44)));}
    void show(){
        if(owner.isFinishing()||owner.isDestroyed()||gallery!=null)return;
        LinearLayout root=surface();heading(root,"Изображения",()->{if(gallery!=null)gallery.dismiss();});
        TextView status=label("",14);status.setPadding(dp(6),dp(6),dp(6),dp(8));root.addView(status,new LinearLayout.LayoutParams(-1,-2));
        RecyclerView grid=new RecyclerView(owner);grid.setLayoutManager(new GridLayoutManager(owner,owner.getResources().getConfiguration().screenWidthDp>=600?3:2));grid.setItemAnimator(null);root.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
        ExecutorService decoder=Executors.newFixedThreadPool(2);
        refresh=()->{
            if(result==null){status.setText(failed?"Не удалось прочитать изображения книги":key.isEmpty()?"Сначала откройте книгу":"Поиск изображений…");return;}
            status.setText((result.images.isEmpty()?"В книге нет доступных внутренних изображений":"Изображений: "+result.images.size())+(result.skipped>0?". Недоступные или неподдерживаемые: "+result.skipped:""));
            grid.setAdapter(new GalleryAdapter(result,decoder));
        };
        gallery=dialog(root);final Dialog current=gallery;gallery.setOnDismissListener(d->{grid.setAdapter(null);decoder.shutdownNow();if(gallery==current){refresh=null;gallery=null;}});refresh.run();
    }
    private static Bitmap bitmap(ReaderBookImages.Image entry,int max){
        BitmapFactory.Options b=new BitmapFactory.Options();b.inJustDecodeBounds=true;BitmapFactory.decodeFile(entry.file.getPath(),b);if(b.outWidth<=0||b.outHeight<=0)return null;
        int sample=1;while(Math.max(b.outWidth,b.outHeight)/sample>max&&sample<1<<29)sample*=2;
        BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=sample;return BitmapFactory.decodeFile(entry.file.getPath(),options);
    }
    private final class GalleryAdapter extends RecyclerView.Adapter<GalleryHolder>{
        final ReaderBookImages.Result source;final ExecutorService decoder;
        GalleryAdapter(ReaderBookImages.Result source,ExecutorService decoder){this.source=source;this.decoder=decoder;}
        @Override public GalleryHolder onCreateViewHolder(ViewGroup parent,int type){
            LinearLayout card=new LinearLayout(owner);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(6),dp(6),dp(6),dp(8));card.setBackground(CompactActionMenu.background(owner,UiColorScheme.neutral(owner),15));
            RecyclerView.LayoutParams lp=new RecyclerView.LayoutParams(-1,-2);lp.setMargins(dp(4),dp(4),dp(4),dp(4));card.setLayoutParams(lp);
            ImageView image=new ImageView(owner);image.setScaleType(ImageView.ScaleType.FIT_CENTER);card.addView(image,new LinearLayout.LayoutParams(-1,dp(152)));
            TextView title=label("",12);title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);card.addView(title,new LinearLayout.LayoutParams(-1,-2));return new GalleryHolder(card,image,title);
        }
        @Override public void onBindViewHolder(GalleryHolder h,int position){
            if(h.job!=null)h.job.cancel(true);h.job=null;ReaderBookImages.Image entry=source.images.get(position);h.image.setTag(entry);h.image.setImageResource(R.drawable.ic_drawer_comic);h.image.setColorFilter(UiColorScheme.muted(owner));
            h.title.setText((position+1)+". "+(entry.label.isEmpty()?(entry.svg?"SVG":"Изображение"):entry.label));h.itemView.setOnClickListener(v->showImage(source,position));
            if(!entry.svg&&!decoder.isShutdown())h.job=decoder.submit(()->{if(Thread.currentThread().isInterrupted())return;Bitmap image=null;try{image=bitmap(entry,440);}catch(RuntimeException|OutOfMemoryError ignored){}final Bitmap loaded=image;
                ui.post(()->{if(loaded!=null){if(gallery!=null&&result==source&&h.image.getTag()==entry){h.image.clearColorFilter();h.image.setImageBitmap(loaded);}else loaded.recycle();}});});
        }
        @Override public void onViewRecycled(GalleryHolder h){if(h.job!=null)h.job.cancel(true);h.job=null;h.image.setTag(null);h.image.setImageDrawable(null);super.onViewRecycled(h);}
        @Override public int getItemCount(){return source.images.size();}
    }
    private static final class GalleryHolder extends RecyclerView.ViewHolder{
        final ImageView image;final TextView title;java.util.concurrent.Future<?> job;GalleryHolder(View root,ImageView image,TextView title){super(root);this.image=image;this.title=title;}
    }
    private void showImage(ReaderBookImages.Result source,int position){
        if(preview!=null||result!=source||owner.isDestroyed())return;ReaderBookImages.Image entry=source.images.get(position);
        LinearLayout root=surface();heading(root,(position+1)+" / "+source.images.size(),()->{closePreview();});
        if(!entry.label.isEmpty()){TextView caption=label(entry.label,14);caption.setMaxLines(3);root.addView(caption);}
        final android.webkit.WebView web;
        final ImageView image;
        if(entry.svg){web=new android.webkit.WebView(owner);web.setBackgroundColor(UiColorScheme.background(owner));android.webkit.WebSettings settings=web.getSettings();settings.setJavaScriptEnabled(false);settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setBlockNetworkLoads(true);settings.setBuiltInZoomControls(true);settings.setDisplayZoomControls(false);settings.setUseWideViewPort(true);settings.setLoadWithOverviewMode(true);root.addView(web,new LinearLayout.LayoutParams(-1,0,1));image=null;}
        else{web=null;image=new ImageView(owner);image.setScaleType(ImageView.ScaleType.FIT_CENTER);root.addView(image,new LinearLayout.LayoutParams(-1,0,1));}
        LinearLayout navigation=new LinearLayout(owner);navigation.setGravity(Gravity.CENTER);root.addView(navigation,new LinearLayout.LayoutParams(-1,dp(48)));
        for(int delta:new int[]{-1,1}){TextView button=label(delta<0?"‹ Предыдущее":"Следующее ›",14);button.setGravity(Gravity.CENTER);button.setBackground(CompactActionMenu.background(owner,UiColorScheme.neutral(owner),12));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);lp.setMargins(dp(3),0,dp(3),0);navigation.addView(button,lp);int next=position+delta;button.setEnabled(next>=0&&next<source.images.size());button.setAlpha(button.isEnabled()?1f:.4f);button.setOnClickListener(v->{closePreview();showImage(source,next);});}
        preview=dialog(root);final Dialog current=preview;ExecutorService decoder=Executors.newSingleThreadExecutor();
        current.setOnDismissListener(d->{decoder.shutdownNow();if(web!=null){web.stopLoading();root.removeView(web);web.destroy();}if(image!=null)image.setImageDrawable(null);if(preview==current)preview=null;});
        decoder.execute(()->{
            if(web!=null){try(FileInputStream in=new FileInputStream(entry.file);ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                byte[] buf=new byte[32768];int n;while((n=in.read(buf))!=-1){if(Thread.currentThread().isInterrupted())return;bytes.write(buf,0,n);}String encoded=android.util.Base64.encodeToString(bytes.toByteArray(),android.util.Base64.NO_WRAP);
                String html="<html><head><meta name='viewport' content='width=device-width, initial-scale=1'><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; img-src data:; style-src 'unsafe-inline'\"></head><body style='margin:0;display:flex;align-items:center;justify-content:center;height:100vh'><img style='max-width:100%;max-height:100%' src='data:image/svg+xml;base64,"+encoded+"'></body></html>";
                ui.post(()->{if(preview==current)web.loadDataWithBaseURL(null,html,"text/html","UTF-8",null);});
            }catch(Exception|OutOfMemoryError e){ui.post(()->{if(preview==current)Toast.makeText(owner,"Не удалось открыть изображение",Toast.LENGTH_SHORT).show();});}}
            else{Bitmap b=null;try{b=bitmap(entry,2400);}catch(RuntimeException|OutOfMemoryError ignored){}final Bitmap loaded=b;ui.post(()->{if(preview==current){if(loaded!=null)image.setImageBitmap(loaded);else Toast.makeText(owner,"Не удалось открыть изображение",Toast.LENGTH_SHORT).show();}else if(loaded!=null)loaded.recycle();});}
        });
    }
}
