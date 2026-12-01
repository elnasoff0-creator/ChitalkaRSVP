package ru.reader.rsvp;

import android.content.Context;
import android.content.Intent;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;

/** A per-job write barrier. File mutations run only after cooperating writers exit.
 * Do not cancel a shared WorkManager chain or unrelated Wi-Fi transfers. */
final class DownloadOperationCoordinator {
    private static final HashMap<String,Integer> writers=new HashMap<>();
    private static final HashSet<String> blocked=new HashSet<>();
    private static final HashSet<String> exclusive=new HashSet<>();
    private static final HashMap<String,Long> generations=new HashMap<>();
    static synchronized long generation(String id){return generations.getOrDefault(id,0L);}
    static Runnable task(String id,Runnable work){
        final String taskId=java.util.UUID.randomUUID().toString().substring(0,8);
        final long epoch; synchronized(DownloadOperationCoordinator.class){if(blocked(id))return ()->{};epoch=generation(id);}
        return ()->{synchronized(DownloadOperationCoordinator.class){if(epoch!=generation(id)||!enter(id))return;if(epoch!=generation(id)){leave(id);return;}}
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TASK","START task="+taskId+" work="+token(id));}try{work.run();}finally{leave(id);{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TASK","END task="+taskId+" work="+token(id));}}};
    }
    static String token(String id){return Integer.toHexString(id==null?0:id.hashCode());}
    interface Operation {void run() throws Exception;}
    static synchronized boolean blocked(String id){return blocked.contains(id);}
    /** Only worker threads call enter. Wait releases the monitor; UI generation
     * checks and unrelated works remain independent of disk I/O. */
    static synchronized boolean enter(String id){
        while(exclusive.contains(id)&&!blocked.contains(id)){
            try{DownloadOperationCoordinator.class.wait();}catch(InterruptedException e){Thread.currentThread().interrupt();return false;}
        }
        if(blocked.contains(id))return false;writers.put(id,writers.getOrDefault(id,0)+1);return true;
    }
    static synchronized boolean tryEnterExclusive(String id){
        if(blocked.contains(id)||writing(id)||exclusive.contains(id))return false;
        exclusive.add(id);writers.put(id,1);return true;
    }
    static synchronized void leaveExclusive(String id){exclusive.remove(id);leave(id);}

    static synchronized void leave(String id){int n=writers.getOrDefault(id,1)-1;if(n<=0)writers.remove(id);else writers.put(id,n);DownloadOperationCoordinator.class.notifyAll();}
    static synchronized boolean writing(String id){return writers.getOrDefault(id,0)>0;}
    private static synchronized void await(String id)throws Exception{
        long end=android.os.SystemClock.elapsedRealtime()+45000;
        while(writing(id)){
            long left=end-android.os.SystemClock.elapsedRealtime();
            if(left<=0){{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TASK","STOP_TIMEOUT work="+token(id)+" writers="+writers.getOrDefault(id,0));}throw new IOException("Не завершена запись файлов: активных задач "+writers.getOrDefault(id,0)+". Повторите операцию.");}
            DownloadOperationCoordinator.class.wait(left);
        }
    }
    static void run(Context c,DownloadsRepository.Item item,Operation action)throws Exception{
        if(item==null||item.id.isEmpty())throw new IOException("Задание не найдено");
        synchronized(DownloadOperationCoordinator.class){if(!blocked.add(item.id))throw new IOException("Операция уже выполняется");generations.put(item.id,generation(item.id)+1);}
        long started=android.os.SystemClock.elapsedRealtime();String op=java.util.UUID.randomUUID().toString().substring(0,8);
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("MUTATION","START op="+op+" work="+token(item.id)+" type="+item.type);}
        try{
            switch(item.type){
                case DownloadsRepository.MANGA:MangaLibQueue.pause(c,item.source);break;
                case DownloadsRepository.RANOBE:RanobeLibQueue.pause(c,item.source);break;
                case DownloadsRepository.RANOBES:RanobesQueue.pause(c,item.source);break;
                case DownloadsRepository.AUDIO:AudioPlaybackService.stopForMutation("url:"+item.source,"");DownloadWorker.pauseForMutation(c,item.source);break;
                case DownloadsRepository.LINK:AudioPlaybackService.stopForMutation("direct:"+item.id.replaceFirst("^link:",""),"");DirectLinkDownloadService.pauseForMutation(c,item.link==null?item.id.replaceFirst("^link:",""):item.link.id);break;
                case DownloadsRepository.EDGE:AudioPlaybackService.stopForMutation("",item.bookUri);EdgeStreamingService.quiesce(item.bookUri);EdgeFullBookService.pauseForMutation(c,item.bookUri);break;
                case DownloadsRepository.WIFI:WebTransferService.awaitTransfer(c,item.id);break;
                default:throw new IOException("Неизвестный тип загрузки");
            }
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TASK","WAIT op="+op+" active="+writing(item.id));}await(item.id);
            // A worker might have persisted a final state while stopping; pause again.
            switch(item.type){
                case DownloadsRepository.MANGA:MangaLibQueue.pause(c,item.source);break;
                case DownloadsRepository.RANOBE:RanobeLibQueue.pause(c,item.source);break;
                case DownloadsRepository.RANOBES:RanobesQueue.pause(c,item.source);break;
                case DownloadsRepository.AUDIO:DownloadWorker.pauseForMutation(c,item.source);break;
                case DownloadsRepository.LINK:DirectLinkDownloadService.pauseForMutation(c,item.link==null?item.id.replaceFirst("^link:",""):item.link.id);break;
                case DownloadsRepository.EDGE:EdgeFullBookService.pauseForMutation(c,item.bookUri);break;
                default:break;
            }
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("TASK","STOPPED op="+op);}action.run();
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("MUTATION","COMPLETE op="+op+" elapsed_ms="+(android.os.SystemClock.elapsedRealtime()-started));}
        }catch(Exception e){{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("MUTATION","ERROR op="+op+" type="+e.getClass().getSimpleName()+" active="+writing(item.id));}throw e;}finally{synchronized(DownloadOperationCoordinator.class){blocked.remove(item.id);DownloadOperationCoordinator.class.notifyAll();}}
    }
}
