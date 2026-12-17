package ru.reader.rsvp;

import android.content.Context;
import android.net.Uri;
import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import org.json.JSONArray;
import org.json.JSONObject;

/** Persistent chapter queue; each successful chapter is committed before the next request. */
public final class TranslationDownloadWorker extends Worker {
    private static final String KEY="translation_source";
    public TranslationDownloadWorker(@NonNull Context c,@NonNull WorkerParameters params){super(c,params);}
    static void start(Context c,String source){TranslationDownloadStore.status(c,source,TranslationDownloadStore.QUEUED,"");OneTimeWorkRequest work=new OneTimeWorkRequest.Builder(TranslationDownloadWorker.class).setInputData(new Data.Builder().putString(KEY,source).build()).build();WorkManager.getInstance(c).enqueueUniqueWork("translation:"+TranslationDownloadStore.id(source),ExistingWorkPolicy.REPLACE,work);}
    static void pause(Context c,String source){TranslationDownloadStore.status(c,source,TranslationDownloadStore.PAUSED,"");WorkManager.getInstance(c).cancelUniqueWork("translation:"+TranslationDownloadStore.id(source));}
    private static void next(Context c,String source){
        OneTimeWorkRequest next=new OneTimeWorkRequest.Builder(TranslationDownloadWorker.class)
            .setInputData(new Data.Builder().putString(KEY,source).build()).build();
        WorkManager.getInstance(c).enqueueUniqueWork("translation:"+TranslationDownloadStore.id(source),ExistingWorkPolicy.APPEND,next);
    }
    @NonNull @Override public Result doWork(){Context c=getApplicationContext();String source=getInputData().getString(KEY);if(source==null)return Result.failure();try{
        JSONObject job=TranslationDownloadStore.get(c,source);if(job==null)return Result.failure();if(isStopped())return Result.success();
        TranslationSettings settings=TranslationDownloadStore.settings(c,job);
        if(!settings.allowed){TranslationDownloadStore.failed(c,source,"Разрешите онлайн-перевод в настройках");return Result.failure();}
        UnifiedBookSession book=UnifiedBookSession.open(c,Uri.parse(source));
        if(!book.contentHash().equals(job.optString("hash"))){TranslationDownloadStore.failed(c,source,"Оригинал изменился. Создайте новое задание.");return Result.failure();}
        TranslationDownloadStore.status(c,source,TranslationDownloadStore.RUNNING,"");
        JSONArray chapters=job.getJSONArray("chapters");
        for(int i=0;i<chapters.length();i++){
            if(isStopped()||Thread.currentThread().isInterrupted()||!TranslationDownloadStore.RUNNING.equals(TranslationDownloadStore.get(c,source).optString("status")))return Result.success();
            job=TranslationDownloadStore.get(c,source);JSONObject row=job.getJSONArray("chapters").getJSONObject(i);
            if(TranslationDownloadStore.COMPLETE.equals(row.optString("status"))&&TranslatedBookSession.meta(c,row.optString("uri"))!=null)continue;
            int character=row.optInt("start",0);
            if(row.optBoolean("refresh")){int end=row.optInt("end",book.book.text.length());for(TranslationBlockPlan.Block b:TranslationBlockPlan.blocks(book.book.text,book.book.chapters,character,end))TranslationManager.invalidate(c,settings,b.text);row.remove("refresh");}
            row.put("status",TranslationDownloadStore.RUNNING);row.put("error","");TranslationDownloadStore.update(c,source,job);
            final int chapterIndex=i;
            try{TranslatedBookSession.Result result=TranslatedBookSession.build(c,book,character,true,settings,()->isStopped()||Thread.currentThread().isInterrupted()||!TranslationDownloadStore.RUNNING.equals(TranslationDownloadStore.get(c,source).optString("status")),(n,total)->TranslationDownloadStore.progress(c,source,chapterIndex,n,total));
                TranslationDownloadStore.completedChapter(c,book,settings,character,result.uri);
                // WorkManager may cap a single execution; commit one chapter and chain
                // the next durable work item instead of holding a worker for a novel.
                if(i<chapters.length()-1){if(!isStopped()&&TranslationDownloadStore.RUNNING.equals(TranslationDownloadStore.get(c,source).optString("status")))next(c,source);return Result.success();}
            }catch(Exception e){if(isStopped()||!TranslationDownloadStore.RUNNING.equals(TranslationDownloadStore.get(c,source).optString("status")))return Result.success();job=TranslationDownloadStore.get(c,source);job.getJSONArray("chapters").getJSONObject(i).put("status",TranslationDownloadStore.FAILED).put("error",e.getMessage()==null?"Ошибка перевода":e.getMessage());TranslationDownloadStore.update(c,source,job);TranslationDownloadStore.failed(c,source,e.getMessage());return Result.failure();}
        }
        if(isStopped())return Result.success();
        // All chapter translations use the same persistent per-block translation cache.
        TranslatedBookSession.Result full=TranslatedBookSession.build(c,book,0,false,settings,()->isStopped()||Thread.currentThread().isInterrupted(),(done,total)->{});
        if(!isStopped())TranslationDownloadStore.complete(c,book,settings,full.uri);
        return Result.success();
    }catch(Exception e){if(!isStopped())TranslationDownloadStore.failed(c,source,e.getMessage());return Result.failure();}}
}
