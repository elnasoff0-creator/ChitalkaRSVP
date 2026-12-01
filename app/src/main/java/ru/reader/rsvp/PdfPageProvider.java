package ru.reader.rsvp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.LruCache;
import java.io.*;

/** A seekable PDF session, serialized because PdfRenderer allows one open page at a time. */
final class PdfPageProvider implements AutoCloseable {
    private final PdfRenderer renderer;
    private final File temporary;
    private final Context context;
    private final Uri source;
    private final String revision;
    private boolean closed;
    private final LruCache<String,byte[]> cache=new LruCache<String,byte[]>(12*1024*1024){@Override protected int sizeOf(String k,byte[] value){return value.length;}};
    PdfPageProvider(Context c,Uri uri)throws Exception{
        context=c.getApplicationContext();source=uri;revision=MediaFactsCache.revision(context,uri);
        ParcelFileDescriptor fd=null;File copy=null;PdfRenderer opened=null;
        try{
            fd=context.getContentResolver().openFileDescriptor(uri,"r");if(fd==null)throw new IOException("PDF недоступен");
            // SAF providers may return a pipe rather than a random-access file.
            boolean seekable=true;try{android.system.Os.lseek(fd.getFileDescriptor(),0,android.system.OsConstants.SEEK_SET);}catch(Exception e){seekable=false;}
            if(!seekable){fd.close();fd=null;copy=File.createTempFile("pdf_seek_",".pdf",context.getCacheDir());
                try(InputStream in=context.getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(copy)){
                    if(in==null)throw new IOException("PDF недоступен");byte[] b=new byte[65536];int n;long total=0;while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();total+=n;if(total>2L*1024*1024*1024)throw new IOException("PDF слишком большой для временной копии");out.write(b,0,n);}}
                fd=ParcelFileDescriptor.open(copy,ParcelFileDescriptor.MODE_READ_ONLY);
            }
            opened=new PdfRenderer(fd);fd=null; // ownership transferred to renderer
            if(opened.getPageCount()<=0)throw new IOException("В PDF нет страниц");
        }catch(Exception e){if(opened!=null)opened.close();if(fd!=null)try{fd.close();}catch(IOException ignored){}if(copy!=null)copy.delete();throw e;}
        renderer=opened;temporary=copy;
    }
    synchronized int count(){return closed?0:renderer.getPageCount();}
    synchronized int[] dimensions(int index,MediaFactsCache facts)throws IOException{
        check(index);String id=source+"#pdf:"+index;long[] hit=facts.get("pdf_size",id,revision);
        if(hit!=null&&hit[0]>0&&hit[1]>0&&hit[0]<=Integer.MAX_VALUE&&hit[1]<=Integer.MAX_VALUE)return new int[]{(int)hit[0],(int)hit[1]};
        try(PdfRenderer.Page page=renderer.openPage(index)){int w=page.getWidth(),h=page.getHeight();if(w<=0||h<=0)throw new IOException("Некорректный размер страницы");facts.put("pdf_size",id,revision,w,h);return new int[]{w,h};}
    }
    private void check(int index)throws IOException{if(closed||index<0||index>=renderer.getPageCount()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Страница недоступна");}
    synchronized Bitmap bitmap(int index,int targetWidth)throws IOException{
        check(index);try(PdfRenderer.Page page=renderer.openPage(index)){
            double ratio=(double)page.getHeight()/Math.max(1,page.getWidth());double w=Math.min(Math.max(128,targetWidth),Math.min(4096,4096/Math.max(.001,ratio)));w=Math.min(w,Math.sqrt(4_000_000/Math.max(.001,ratio)));
            int width=Math.max(1,(int)w),height=Math.max(1,(int)Math.min(4096,w*ratio));Bitmap b=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
            try{b.eraseColor(Color.WHITE);Matrix matrix=new Matrix();matrix.setScale((float)width/page.getWidth(),(float)height/page.getHeight());page.render(b,null,matrix,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);return b;}catch(RuntimeException e){b.recycle();throw e;}
        }
    }
    synchronized byte[] jpeg(int index,int width)throws IOException{
        check(index);width=width<=960?960:width<=1800?1800:3000;String key=index+":"+width;byte[] existing=cache.get(key);if(existing!=null)return existing;
        Bitmap b=bitmap(index,width);try{ByteArrayOutputStream out=new ByteArrayOutputStream();if(!b.compress(Bitmap.CompressFormat.JPEG,92,out))throw new IOException("Ошибка отрисовки PDF");byte[] bytes=out.toByteArray();cache.put(key,bytes);return bytes;}finally{b.recycle();}
    }
    @Override public synchronized void close(){if(closed)return;closed=true;cache.evictAll();try{renderer.close();}finally{if(temporary!=null)temporary.delete();}}
    static int pageCount(Context c,Uri uri)throws Exception{try(PdfPageProvider p=new PdfPageProvider(c,uri)){return p.count();}}
}
