package ru.reader.rsvp;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Private bounded application log; never use this API for SSML, book text, URLs,
 * cookies, WebSocket headers, authorization tokens, or full exception messages.
 * Android's READ_LOGS permission is intentionally NOT used.
 */
final class ReaderDiagnosticLog {
    private static final String CURRENT="prochitalka_log_0.txt";
    private static final String PREVIOUS="prochitalka_log_1.txt";
    private static final int MAX_BYTES=2*1024*1024;
    private static final int FILE_COUNT=5;
    private static final int MAX_VIEW_CHARS=420_000;
    private static volatile File folder;
    private static volatile boolean detailedTts, enabled;
    private static volatile long epoch;
    static boolean enabled(){return enabled;}
    static long generation(){return epoch;}
    static long diagnosticTime(){return enabled?android.os.SystemClock.elapsedRealtime():0L;}
    static boolean detailedTts(){return enabled&&detailedTts;}
    static void setDetailedTts(Context context,boolean enabled){
        if(!ReaderDiagnosticLog.enabled())return;
        context.getSharedPreferences("reader",0).edit().putBoolean("diagnostic_tts_detail",enabled).apply();
        detailedTts=enabled;event("TTS_DIAGNOSTICS","DETAIL_ENABLED value="+enabled);
    }
    private static final ScheduledExecutorService IO=Executors.newSingleThreadScheduledExecutor(r->{
        Thread t=new Thread(r,"ReaderDiagnosticLog");t.setDaemon(true);t.setPriority(Thread.MIN_PRIORITY);return t;
    });
    private static final Handler MAIN=new Handler(Looper.getMainLooper());

    private ReaderDiagnosticLog(){}
    static void init(Context context){
        if(folder==null){synchronized(ReaderDiagnosticLog.class){
            if(folder==null)folder=new File(context.getApplicationContext().getFilesDir(),"diagnostics");
        }}
        detailedTts=context.getSharedPreferences("reader",0).getBoolean("diagnostic_tts_detail",false);
        setEnabled(context.getSharedPreferences("chteico_v1",0).getBoolean("developer_unlocked",false));
        if(enabled)event("APP","started build=PERFORMANCE");
        installCrashHandler();
    }
    private static boolean crashHandlerInstalled;
    /** Preserve Android's normal fatal handling. Log class + bounded stack only,
     * never exception messages, request URLs, book text or credentials. */
    private static synchronized void installCrashHandler(){
        if(crashHandlerInstalled)return;
        Thread.UncaughtExceptionHandler prior=Thread.getDefaultUncaughtExceptionHandler();
        if(prior==null)return; // Android installs its process handler; do not replace JVM default behavior.
        crashHandlerInstalled=true;
        Thread.setDefaultUncaughtExceptionHandler((thread,error)->{
            try{recordFatal(error);}catch(Throwable ignored){}
            finally{
                if(prior!=null)prior.uncaughtException(thread,error);
            }
        });
    }
    static void recordFatal(Throwable error){
        if(!enabled||folder==null||error==null)return;
        ArrayList<LogEvent> entries=new ArrayList<>();
        long time=System.currentTimeMillis();
        Throwable cause=error;
        for(int depth=0;cause!=null&&depth<3;depth++){
            entries.add(new LogEvent(time,"CRASH","FATAL_EXCEPTION "+cause.getClass().getName()));
            StackTraceElement[] frames=cause.getStackTrace();
            for(int i=0;i<Math.min(16,frames.length);i++){
                StackTraceElement frame=frames[i];
                entries.add(new LogEvent(time,"CRASH","AT "+frame.getClassName()+"."+frame.getMethodName()+":"+frame.getLineNumber()));
            }
            cause=cause.getCause();
        }
        // Fatal events cannot wait for the asynchronous batch executor.
        synchronized(WRITE_LOCK){writeBatch(folder,entries,epoch);}
    }
    private static final Object BATCH_LOCK=new Object(), WRITE_LOCK=new Object();
    private static final int BATCH_SIZE=128;
    private static final long FLUSH_MS=200L;
    private static final ArrayList<LogEvent> pending=new ArrayList<>(BATCH_SIZE);
    private static java.util.concurrent.ScheduledFuture<?> flushTask;
    private static boolean flushScheduled;
    static void setEnabled(boolean value){
        synchronized(BATCH_LOCK){
            if(enabled==value)return;
            enabled=value;epoch++;pending.clear();
            if(flushTask!=null)flushTask.cancel(false);
            flushTask=null;flushScheduled=false;
        }
        if(!value)synchronized(WRITE_LOCK){}
        EdgeTtsDiagnostics.reset();EdgeStartupTrace.reset();
    }
    private static final class LogEvent {
        final long time; final String component,description;
        LogEvent(long time,String component,String description){this.time=time;this.component=component;this.description=description;}
    }
    static void event(String component,String description){
        if(!enabled)return;
        if(("TTS_DETAIL".equals(component)||(("TTS_SCROLL".equals(component)||"CURSOR_SCROLL".equals(component))&&description.startsWith("FOLLOW_TARGET")))&&!detailedTts)return;
        if(folder==null)return;
        synchronized(BATCH_LOCK){
            if(!enabled)return;
            pending.add(new LogEvent(System.currentTimeMillis(),component,description));
            if(pending.size()>=BATCH_SIZE)sealBatchLocked();
            else if(!flushScheduled){
                flushScheduled=true;
                long scheduledEpoch=epoch;
                flushTask=IO.schedule(()->{synchronized(BATCH_LOCK){if(scheduledEpoch!=epoch)return;flushScheduled=false;sealBatchLocked();}},FLUSH_MS,TimeUnit.MILLISECONDS);
            }
        }
    }
    /** All writes and barriers are submitted under the same lock, preserving
     * the original order even when export/clear races the periodic flush. */
    private static void sealBatchLocked(){
        if(pending.isEmpty())return;
        ArrayList<LogEvent> batch=new ArrayList<>(pending);pending.clear();
        File target=folder;
        long batchEpoch=epoch;
        IO.execute(()->{synchronized(WRITE_LOCK){if(enabled&&batchEpoch==epoch)writeBatch(target,batch,batchEpoch);}});
    }
    private static void afterPending(Runnable task){
        synchronized(BATCH_LOCK){if(!enabled)return;sealBatchLocked();long marker=epoch;IO.execute(()->{synchronized(WRITE_LOCK){if(enabled&&marker==epoch)task.run();}}); }
    }
    private static void writeBatch(File target,ArrayList<LogEvent> batch,long batchEpoch){
        if(target==null||!enabled||batchEpoch!=epoch)return;
        BufferedWriter writer=null;
        try{
            if(!target.exists()&&!target.mkdirs())return;
            File now=new File(target,CURRENT);
            long bytes=now.length();
            SimpleDateFormat format=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS",Locale.US);
            for(LogEvent event:batch){
                if(!enabled||batchEpoch!=epoch)break;
                String c=clean(event.component,40),d=clean(event.description,480);
                String line=format.format(new Date(event.time))+" | "+level(d)+" | "+c+" | "+d+"\n";
                int size=line.getBytes(StandardCharsets.UTF_8).length;
                if(bytes+size>MAX_BYTES){
                    if(writer!=null){writer.close();writer=null;}
                    for(int i=FILE_COUNT-1;i>0;i--){File dest=segment(target,i),src=segment(target,i-1);if(dest.exists()&&!dest.delete())throw new IOException("rotation delete");if(src.exists()&&!src.renameTo(dest))throw new IOException("rotation rename");}
                    bytes=0;
                }
                if(writer==null)writer=new BufferedWriter(new OutputStreamWriter(new FileOutputStream(now,true),StandardCharsets.UTF_8));
                writer.write(line);bytes+=size;
            }
        }catch(Exception e){if(enabled)Log.w("ReaderDiagnosticLog","Log I/O failed ("+e.getClass().getSimpleName()+")");}
        finally{if(writer!=null)try{writer.close();}catch(IOException ignored){}}
    }
    private static File segment(File folder,int i){return new File(folder,"prochitalka_log_"+i+".txt");}
    static String level(String value){String v=value.toUpperCase(Locale.ROOT);if(v.matches(".*(?:ERROR|FAILED|EXCEPTION|FAILURE).*"))return "ERROR";if(v.matches(".*(?:WARN|TIMEOUT|STALLED).*"))return "WARN";return "INFO";}
    /** Do not export private request headers, raw URLs, or user text in the log. */
    private static String clean(String value,int max){
        if(value==null)return "";
        String s=value.replace('\r',' ').replace('\n',' ');
        // Even accidental URLs or authorization values are removed from log output.
        s=s.replaceAll("(?i)https?://\\S+|wss?://\\S+","[URL]");
        s=s.replaceAll("(?i)(?:content|file)://\\S+","[LOCAL_URI]");
        s=s.replaceAll("(?i)/(?:storage|sdcard|data)/\\S+","[LOCAL_PATH]");
        s=s.replaceAll("(?i)authorization\\s*[:=]\\s*Bearer\\s+\\S+","[REDACTED]");
        s=s.replaceAll("(?i)(authorization|cookie|sec-ms-gec|subscription-key|connectionid)\\s*[:=]\\s*\\S+","[REDACTED]");
        return s.length()>max?s.substring(0,max):s;
    }
    static void snapshot(Consumer<String> callback){
        if(!enabled){MAIN.post(()->callback.accept("Журнал доступен в режиме разработчика."));return;}
        afterPending(()->{
            String content;
            try{content=readAll(MAX_VIEW_CHARS);}catch(Exception e){content="Ошибка чтения журнала: "+e.getClass().getSimpleName();}
            String result=content;
            MAIN.post(()->callback.accept(result));
        });
    }
    static void clear(Runnable complete){
        if(!enabled){MAIN.post(complete);return;}
        afterPending(()->{
            if(folder!=null){for(int i=0;i<FILE_COUNT;i++)segment(folder,i).delete();
                File[] exports=folder.listFiles(f->f.getName().startsWith("PROChitalka-v")||f.getName().equals("prochitalka_log_export.txt"));if(exports!=null)for(File f:exports)f.delete();}
            MAIN.post(complete);
        });
    }
    static void prepareExport(Consumer<File> callback){
        if(!enabled){MAIN.post(()->callback.accept(null));return;}
        afterPending(()->{
            File output=null;
            try{
                if(folder!=null && (folder.exists()||folder.mkdirs())){
                    String stamp=new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss-SSS",Locale.US).format(new Date());
                    output=new File(folder,"PROChitalka-v1.11.241-log-"+stamp+".txt");
                    File[] prior=folder.listFiles(f->f.getName().startsWith("PROChitalka-v"));if(prior!=null){java.util.Arrays.sort(prior,(a,b)->Long.compare(b.lastModified(),a.lastModified()));for(int i=4;i<prior.length;i++)prior[i].delete();}
                    try(BufferedWriter w=new BufferedWriter(new OutputStreamWriter(
                        new FileOutputStream(output,false),StandardCharsets.UTF_8))){
                        w.write("ПРОЧиталка · диагностический журнал (локальные события)\n");
                        w.write("Без исходного текста книг и учётных данных.\n\n");
                        w.write("Версия: 1.11.241-beta\nСборка: LOCAL READEST INTERACTIVE PAGES SLEEP FULLSCREEN SWIPES EDGE ARCHIVE BACKGROUND PLAYBACK\nДата экспорта: "+new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z",Locale.US).format(new Date())+"\nПоследние события сверху.\n\n");
                        w.write(readAll(MAX_BYTES*FILE_COUNT+4096));
                    }
                }
            }catch(Exception e){output=null;Log.w("ReaderDiagnosticLog","Export I/O failed");}
            File file=output;
            MAIN.post(()->callback.accept(file));
        });
    }
    private static String readAll(int limit) throws IOException {
        File dir=folder;
        if(dir==null)return "Журнал ещё не создан.";
        StringBuilder sb=new StringBuilder();
        for(int i=0;i<FILE_COUNT;i++){
            File f=segment(dir,i);if(!f.isFile())continue;
            java.util.ArrayList<String> lines=new java.util.ArrayList<>();
            try(BufferedReader reader=new BufferedReader(new InputStreamReader(new FileInputStream(f),StandardCharsets.UTF_8))){String line;while((line=reader.readLine())!=null)lines.add(line);}
            for(int n=lines.size()-1;n>=0;n--){String line=lines.get(n);if(sb.length()+line.length()+1>limit)return sb.toString();sb.append(line).append('\n');}
        }
        return sb.length()==0?"Событий пока нет.":sb.toString();
    }
}
