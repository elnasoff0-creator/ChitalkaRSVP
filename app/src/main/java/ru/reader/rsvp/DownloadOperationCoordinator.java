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
    interface Operation {void run() throws Exception;}
    static synchronized boolean blocked(String id){return blocked.contains(id);}
    static synchronized boolean enter(String id){if(blocked.contains(id))return false;writers.put(id,writers.getOrDefault(id,0)+1);return true;}
    static synchronized void leave(String id){int n=writers.getOrDefault(id,1)-1;if(n<=0)writers.remove(id);else writers.put(id,n);DownloadOperationCoordinator.class.notifyAll();}
    static synchronized boolean writing(String id){return writers.getOrDefault(id,0)>0;}
    private static synchronized void await(String id)throws Exception{
        long end=android.os.SystemClock.elapsedRealtime()+45000;
        while(writing(id)){
            long left=end-android.os.SystemClock.elapsedRealtime();
            if(left<=0)throw new IOException("Процесс не завершился; файлы сохранены. Повторите операцию.");
            DownloadOperationCoordinator.class.wait(left);
        }
    }
    static void run(Context c,DownloadsRepository.Item item,Operation action)throws Exception{
        if(item==null||item.id.isEmpty())throw new IOException("Задание не найдено");
        synchronized(DownloadOperationCoordinator.class){if(!blocked.add(item.id))throw new IOException("Операция уже выполняется");}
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
            await(item.id);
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
            action.run();
        }finally{synchronized(DownloadOperationCoordinator.class){blocked.remove(item.id);DownloadOperationCoordinator.class.notifyAll();}}
    }
}
