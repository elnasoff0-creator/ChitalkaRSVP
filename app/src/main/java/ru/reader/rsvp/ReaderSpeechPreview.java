package ru.reader.rsvp;

import android.content.Context;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;

/** Ephemeral audition; no reader queue, book index or persistent speech cache. */
final class ReaderSpeechPreview {
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ArrayList<String> pieces=new ArrayList<>();
    private EdgeTtsClient request;
    private MediaPlayer player;
    private File temp;
    private Runnable finished;
    private long serial;
    private boolean active;
    ReaderSpeechPreview(Context context){this.context=context;}
    boolean active(){return active;}
    void start(String source,int from,int to,Runnable done){
        stop();finished=done;active=true;long generation=++serial;
        Toast.makeText(context,"Подготовка произношения…",Toast.LENGTH_SHORT).show();
        // Keep full sentence context for contextual dictionary rules, but voice
        // only the source spans overlapping the exact selection.
        new Thread(()->{
            try{
                EdgeSpeechTextTransform.Options options=EdgeDictionaryStore.get(context).options();
                EdgeSpeechTextTransform.Result result=options.apply(source);
                StringBuilder selected=new StringBuilder();
                for(int i=0;i<result.spoken.length();i++)
                    if(result.from[i]<to&&result.to[i]>from)selected.append(result.spoken.charAt(i));
                ArrayList<String> ready=new ArrayList<>();
                for(SentenceChunks.Chunk part:EdgeSpeechSegments.split(selected.toString(),BookChapterIndex.empty(),EdgeSpeechSize::fits,EdgeSpeechLayout.sentences()))
                    if(!EdgeSpeechTextTransform.nonSpeech(part.text))ready.add(part.text);
                main.post(()->{if(!active||serial!=generation)return;
                    if(ready.isEmpty()){finish("В выделенном тексте нечего озвучивать");return;}
                    pieces.clear();pieces.addAll(ready);next(generation,0);
                });
            }catch(Exception e){main.post(()->{if(active&&serial==generation)finish("Не удалось подготовить озвучивание");});}
        },"ReaderSpeechPreview").start();
    }
    private void next(long generation,int at){
        if(!active||serial!=generation)return;
        if(at>=pieces.size()){stop();return;}
        String voice=context.getSharedPreferences("reader",0).getString("edge_voice","ru-RU-SvetlanaNeural");
        // Same voice and playback speed as the interactive Edge reader; no persistent cache.
        request=EdgeTtsClient.synthesize(pieces.get(at),voice,"+0%",EdgeSpeechQueue.PLAY,new EdgeTtsClient.Callback(){
            public void progress(int chunks,long size){}
            public void finished(byte[] audio,int chunks,String error){main.post(()->{
                if(!active||serial!=generation)return;
                request=null;
                if(error!=null||audio==null||audio.length==0){finish("Не удалось озвучить выделенный текст");return;}
                try{
                    temp=File.createTempFile("edge_selection_",".mp3",context.getCacheDir());
                    try(FileOutputStream file=new FileOutputStream(temp)){file.write(audio);}
                    MediaPlayer p=new MediaPlayer();player=p;p.setDataSource(temp.getAbsolutePath());
                    p.setOnPreparedListener(ready->{
                        if(!active||serial!=generation||player!=ready)return;
                        try{ready.setPlaybackParams(ready.getPlaybackParams().setSpeed(Math.min(5f,TtsWpm.rate(context))));ready.start();}
                        catch(Exception e){finish("Ошибка воспроизведения");}
                    });
                    p.setOnCompletionListener(ready->{if(active&&serial==generation&&player==ready){release();next(generation,at+1);}});
                    p.setOnErrorListener((bad,what,extra)->{if(active&&serial==generation&&player==bad)finish("Ошибка воспроизведения");return true;});
                    p.prepareAsync();
                }catch(Exception e){finish("Ошибка воспроизведения");}
            });}
        });
    }
    private void release(){if(player!=null){try{player.release();}catch(Exception ignored){}player=null;}if(temp!=null){temp.delete();temp=null;}}
    private void finish(String message){Toast.makeText(context,message,Toast.LENGTH_SHORT).show();stop();}
    void stop(){
        ++serial;active=false;
        if(request!=null){request.cancel();request=null;}
        release();pieces.clear();
        Runnable callback=finished;finished=null;if(callback!=null)callback.run();
    }
}
