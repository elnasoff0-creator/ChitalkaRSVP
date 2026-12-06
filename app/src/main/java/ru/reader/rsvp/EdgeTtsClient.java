package ru.reader.rsvp;

import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A bounded single-flight transport facade. Identical spoken text, voice and
 * synthesis rate share one Edge turn, even across reader and chapter download.
 * Consumers keep their own source maps and storage transactions. No callback
 * runs under the global lock; a late subscriber replays the prefix off UI. */
final class EdgeTtsClient {
    interface Callback {
        void progress(int chunks,long bytes);
        default void connected() {}
        default void audio(byte[] bytes,int offset,int length) {}
        default void metadata(List<EdgeWordTimings.Boundary> marks) {}
        default boolean wantsLiveMetadata(){return true;}
        default boolean retainsAudioInMemory(){return true;}
        void finished(byte[] mp3,int chunks,String error);
        default void finished(byte[] mp3,int chunks,String error,List<EdgeWordTimings.Boundary> boundaries){finished(mp3,chunks,error);}
    }
    private static final Object LOCK=new Object();
    private static final int BULK_REPLAY_LIMIT=1024*1024,MAX_SUBSCRIBERS=8;
    private static final HashMap<List<String>,Turn> turns=new HashMap<>();
    private static final ExecutorService REPLAY=Executors.newFixedThreadPool(2,r->{Thread t=new Thread(r,"EdgeJoinReplay");t.setDaemon(true);return t;});
    private interface Event {void deliver(Callback callback);}
    private static final class Delivery {
        final Event event;final boolean terminal;
        Delivery(Event event,boolean terminal){this.event=event;this.terminal=terminal;}
    }
    private final Callback callback;private final boolean retain,wantsMetadata;
    private final ArrayDeque<Delivery> events=new ArrayDeque<>();
    private Turn turn;private boolean draining,canceled;
    private EdgeTtsClient(Callback callback){this.callback=callback;retain=callback.retainsAudioInMemory();wantsMetadata=callback.wantsLiveMetadata();}
    private boolean enqueue(Event e,boolean terminal){if(canceled)return false;events.add(new Delivery(e,terminal));if(draining)return false;draining=true;return true;}
    private void drain(){
        while(true){Delivery delivery;synchronized(LOCK){if(canceled){events.clear();draining=false;return;}delivery=events.poll();if(delivery==null){draining=false;return;}}
            try{delivery.event.deliver(callback);}catch(RuntimeException error){cancel();if(!delivery.terminal)try{callback.finished(null,0,"Ошибка передачи MP3: "+error.getClass().getSimpleName());}catch(RuntimeException ignored){}return;}
        }
    }
    private static final class Turn implements Callback {
        final List<String> key;final EdgeSpeechEngine engine;
        final ArrayList<EdgeTtsClient> clients=new ArrayList<>();
        ByteArrayOutputStream history=new ByteArrayOutputStream(8192);
        List<EdgeWordTimings.Boundary> latest=java.util.Collections.emptyList();
        boolean connected,done,urgent;int frames;long bytes;
        Turn(List<String> key,int priority){this.key=key;urgent=priority==EdgeSpeechQueue.PLAY;engine=new EdgeSpeechEngine(key.get(0),key.get(1),key.get(2),priority,this);}
        boolean canJoin(){return !done&&history!=null&&clients.size()<MAX_SUBSCRIBERS;}
        @Override public boolean retainsAudioInMemory(){return false;}
        @Override public boolean wantsLiveMetadata(){synchronized(LOCK){for(EdgeTtsClient c:clients)if(c.wantsMetadata&&!c.canceled)return true;return false;}}
        private void send(Event event,boolean metadata){ArrayList<EdgeTtsClient> run=new ArrayList<>();synchronized(LOCK){if(done)return;for(EdgeTtsClient c:clients)if((!metadata||c.wantsMetadata)&&c.enqueue(event,false))run.add(c);}for(EdgeTtsClient c:run)c.drain();}
        @Override public void connected(){ArrayList<EdgeTtsClient> run=new ArrayList<>();synchronized(LOCK){if(done||connected)return;connected=true;for(EdgeTtsClient c:clients)if(c.enqueue(Callback::connected,false))run.add(c);}for(EdgeTtsClient c:run)c.drain();}
        @Override public void progress(int chunks,long count){send(c->c.progress(chunks,count),false);}
        @Override public void metadata(List<EdgeWordTimings.Boundary> marks){ArrayList<EdgeTtsClient> run=new ArrayList<>();synchronized(LOCK){if(done)return;latest=marks;for(EdgeTtsClient c:clients)if(c.wantsMetadata&&c.enqueue(cb->cb.metadata(marks),false))run.add(c);}for(EdgeTtsClient c:run)c.drain();}
        @Override public void audio(byte[] packet,int offset,int length){
            ArrayList<EdgeTtsClient> run=new ArrayList<>();synchronized(LOCK){if(done)return;
                frames++;bytes+=length;boolean retaining=false;for(EdgeTtsClient c:clients)retaining|=c.retain;
                if(history!=null){if(!retaining&&history.size()+length>BULK_REPLAY_LIMIT)history=null;else history.write(packet,offset,length);}
                for(EdgeTtsClient c:clients)if(c.enqueue(cb->cb.audio(packet,offset,length),false))run.add(c);
            }for(EdgeTtsClient c:run)c.drain();
        }
        @Override public void finished(byte[] ignored,int chunks,String error){finished(ignored,chunks,error,java.util.Collections.emptyList());}
        @Override public void finished(byte[] ignored,int chunks,String error,List<EdgeWordTimings.Boundary> marks){
            ArrayList<EdgeTtsClient> run=new ArrayList<>();synchronized(LOCK){if(done)return;done=true;turns.remove(key,this);
                boolean retaining=false;for(EdgeTtsClient c:clients)retaining|=c.retain;
                final byte[] all=error==null&&retaining&&history!=null?history.toByteArray():null;history=null;latest=java.util.Collections.emptyList();
                for(EdgeTtsClient c:clients){final byte[] data=c.retain?all:null;final String problem=error==null&&c.retain&&data==null?"Недоступен полный MP3":error;
                    if(c.enqueue(cb->cb.finished(data,chunks,problem,marks),true))run.add(c);}
                clients.clear();
            }for(EdgeTtsClient c:run)c.drain();
        }
    }
    static EdgeTtsClient synthesize(String text,String voice,String rate,Callback callback){return synthesize(text,voice,rate,EdgeSpeechQueue.PLAY,callback);}
    static EdgeTtsClient synthesize(String text,String voice,String rate,int priority,Callback callback){
        EdgeTtsClient result=new EdgeTtsClient(callback);List<String> key=Arrays.asList(text==null?"":text,voice==null?"ru-RU-SvetlanaNeural":voice,rate!=null&&rate.matches("[+-]\\d{1,3}%")?rate:"+0%");
        Turn selected;boolean fresh,drain=false;
        synchronized(LOCK){selected=turns.get(key);fresh=selected==null||!selected.canJoin();
            if(fresh){selected=new Turn(key,priority);turns.put(key,selected);}
            result.turn=selected;selected.clients.add(result);selected.urgent|=priority==EdgeSpeechQueue.PLAY;
            if(!fresh){if(selected.connected)drain|=result.enqueue(Callback::connected,false);
                if(selected.history.size()>0){byte[] prefix=selected.history.toByteArray();int frames=selected.frames;long bytes=selected.bytes;drain|=result.enqueue(c->c.audio(prefix,0,prefix.length),false);drain|=result.enqueue(c->c.progress(frames,bytes),false);}
                if(result.wantsMetadata&&!selected.latest.isEmpty()){List<EdgeWordTimings.Boundary> marks=selected.latest;drain|=result.enqueue(c->c.metadata(marks),false);}
            }
        }
        if(!fresh&&ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE","SINGLE_FLIGHT_JOIN priority="+priority);
        if(drain)REPLAY.execute(result::drain);
        if(fresh)selected.engine.start();
        boolean urgent;synchronized(LOCK){urgent=selected.urgent;}
        if(urgent)selected.engine.promoteToPlay();
        return result;
    }
    void promoteToPlay(){Turn t;synchronized(LOCK){if(canceled||turn==null)return;t=turn;t.urgent=true;}t.engine.promoteToPlay();}
    void cancel(){Turn t;boolean abort=false;synchronized(LOCK){if(canceled)return;canceled=true;events.clear();t=turn;if(t!=null){t.clients.remove(this);if(!t.done&&t.clients.isEmpty()){t.done=true;t.history=null;t.latest=java.util.Collections.emptyList();turns.remove(t.key,t);abort=true;}}}if(abort)t.engine.cancel();}
}
