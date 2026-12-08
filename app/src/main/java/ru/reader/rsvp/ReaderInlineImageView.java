package ru.reader.rsvp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;
import com.caverock.androidsvg.SVG;
import java.io.FileInputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntSupplier;

/** A bounded visual block; bitmap decoding never changes the measured page height. */
final class ReaderInlineImageView extends ImageView {
    static final class Loader implements AutoCloseable {
        final Handler ui=new Handler(Looper.getMainLooper());
        final ExecutorService workers=Executors.newFixedThreadPool(2);
        final LruCache<String,Bitmap> cache=new LruCache<String,Bitmap>(16*1024*1024){
            @Override protected int sizeOf(String key,Bitmap image){return image.getAllocationByteCount();}
        };
        int generation;boolean closed;
        void clear(){generation++;cache.evictAll();}
        public void close(){closed=true;clear();workers.shutdownNow();}
    }
    private final ReaderBookImages.Image entry;
    private final Loader loader;
    private final IntSupplier pageHeight;
    private Future<?> job;
    private String requested="";
    private int serial;
    ReaderInlineImageView(Context c,ReaderBookImages.Image image,Loader loader,IntSupplier pageHeight,Runnable open){
        super(c);entry=image;this.loader=loader;this.pageHeight=pageHeight;
        setScaleType(ScaleType.FIT_CENTER);setPadding(dp(24),dp(6),dp(25),dp(6));
        setContentDescription(entry.label.isEmpty()?"Иллюстрация. Открыть изображение":entry.label+". Открыть изображение");
        setOnClickListener(v->open.run());placeholder();
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private void placeholder(){setScaleType(ScaleType.CENTER_INSIDE);setImageResource(R.drawable.ic_drawer_comic);setColorFilter(UiColorScheme.muted(getContext()));}
    @Override protected void onMeasure(int w,int h){
        int width=MeasureSpec.getSize(w),space=Math.max(1,width-getPaddingLeft()-getPaddingRight());
        int cap=Math.max(1,pageHeight.getAsInt()-getPaddingTop()-getPaddingBottom());
        int height=ReaderIllustrationLayout.height(space,cap,entry.width>0?entry.width:4,entry.height>0?entry.height:3);
        setMeasuredDimension(width,height+getPaddingTop()+getPaddingBottom());
    }
    private void cancel(){serial++;if(job!=null)job.cancel(true);job=null;requested="";}
    @Override protected void onDetachedFromWindow(){cancel();placeholder();super.onDetachedFromWindow();}
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){super.onSizeChanged(w,h,oldW,oldH);if(w!=oldW||h!=oldH){cancel();placeholder();}}
    @Override protected void onDraw(Canvas canvas){
        // Decode only when an image is actually drawn, not every illustration in a long chunk.
        if(!loader.closed&&isAttachedToWindow()&&getLocalVisibleRect(new Rect()))requestBitmap();
        super.onDraw(canvas);
    }
    private void requestBitmap(){
        int targetW=Math.max(1,getWidth()-getPaddingLeft()-getPaddingRight()),targetH=Math.max(1,getHeight()-getPaddingTop()-getPaddingBottom());
        double scale=Math.min(1d,1600d/Math.max(targetW,targetH));int w=Math.max(1,(int)Math.round(targetW*scale)),h=Math.max(1,(int)Math.round(targetH*scale));
        String key=entry.file.getAbsolutePath()+":"+w+"x"+h;if(key.equals(requested))return;
        cancel();requested=key;Bitmap cached=loader.cache.get(key);if(cached!=null){show(cached);return;}
        final int request=serial,generation=loader.generation;
        job=loader.workers.submit(()->{
            Bitmap bitmap=null;try{if(!Thread.currentThread().isInterrupted())bitmap=decode(entry,w,h);}catch(Exception|OutOfMemoryError|StackOverflowError ignored){}
            final Bitmap loaded=bitmap;loader.ui.post(()->{
                if(loader.closed||generation!=loader.generation||request!=serial||!isAttachedToWindow())return;
                job=null;if(loaded!=null){loader.cache.put(key,loaded);show(loaded);}else setContentDescription("Не удалось отобразить иллюстрацию. Открыть в галерее");
            });
        });
    }
    private void show(Bitmap image){setScaleType(ScaleType.FIT_CENTER);clearColorFilter();setImageBitmap(image);invalidate();}
    private static Bitmap decode(ReaderBookImages.Image entry,int w,int h)throws Exception{
        if(entry.svg){
            try(FileInputStream in=new FileInputStream(entry.file)){
                SVG.setInternalEntitiesEnabled(false);SVG svg=SVG.getFromInputStream(in);
                RectF box=svg.getDocumentViewBox();if(box==null){float width=svg.getDocumentWidth(),height=svg.getDocumentHeight();if(width>0&&height>0)svg.setDocumentViewBox(0,0,width,height);}
                svg.setDocumentWidth("100%");svg.setDocumentHeight("100%");
                Bitmap out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);svg.renderToCanvas(new Canvas(out));return out;
            }
        }
        int sample=1,largest=Math.max(entry.width,entry.height),target=Math.max(w,h);
        while(sample<(1<<29)&&largest/(sample*2)>=target)sample*=2;
        BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=sample;return BitmapFactory.decodeFile(entry.file.getPath(),options);
    }
}
