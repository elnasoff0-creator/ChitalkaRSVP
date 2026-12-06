package ru.reader.rsvp;

import android.os.SystemClock;
import android.util.Log;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import okhttp3.Response;

/** Bounded, interactive-first scheduler. Four leased transport slots overall,
 * all four slots may be used. Reader requests displace lower-priority work.
 */
final class EdgeSpeechQueue {
    static final int PLAY=0,PREFETCH=1,BULK=2,REPAIR=3;
    static final int MAX_ACTIVE=4,MAX_PREFETCH=4;
    static final class Ticket {
        int priority;final long order;final Runnable run,cancel;
        volatile boolean canceled;boolean preempting;
        Ticket(int p,long o,Runnable r,Runnable c){priority=p;order=o;run=r;cancel=c;}
    }
    private static final ScheduledExecutorService TIMER=Executors.newSingleThreadScheduledExecutor(r->{
        Thread t=new Thread(r,"EdgeSpeechQueue");t.setDaemon(true);return t;
    });
    private static final ArrayList<Ticket> pending=new ArrayList<>(),active=new ArrayList<>();
    private static ScheduledFuture<?> wake;
    private static long order,blockedUntil,lastBackgroundAt,lastLimitedAt;
    private static boolean interactivePlayback,readerHeadroom;
    private static long limitedUntil,readerBufferedMs,readerReadyMs;
    private static int consecutiveLimits;
    static synchronized void reportReaderBuffer(long buffered,long ready){readerBufferedMs=buffered;readerReadyMs=ready;}
    static synchronized String performanceSnapshot(){
        int[] counts=new int[4];for(Ticket t:active)counts[t.priority]++;
        return "WebSocket: "+active.size()+" / "+MAX_ACTIVE+"\nPLAY: "+counts[PLAY]+" · PREFETCH: "+counts[PREFETCH]+
            "\nBULK: "+counts[BULK]+" · REPAIR: "+counts[REPAIR]+"\nОчередь: "+pending.size()+
            "\nТекущий лимит: "+capacity()+"\nRetry-After, мс: "+remainingMs()+
            "\nБуфер плеера, мс: "+readerBufferedMs+"\nГотовое аудио (оценка), мс: "+readerReadyMs;
    }
    private static final long MAX_LOCAL_DELAY_MS=500L;
    private static final long MAX_SERVER_DELAY_MS=7L*24*60*60*1000;
    private static final long BACKGROUND_GAP_MS=500L;
    private EdgeSpeechQueue(){}
    static synchronized boolean interactivePlaybackActive(){return interactivePlayback;}
    static synchronized void setInteractivePlayback(boolean playing){
        if(interactivePlayback!=playing){interactivePlayback=playing;readerHeadroom=false;if(!playing){readerBufferedMs=0;readerReadyMs=0;}schedule();}
    }
    static synchronized void setReaderHeadroom(boolean ready){
        if(readerHeadroom!=ready){readerHeadroom=ready;schedule();}
    }
    static synchronized boolean bulkMayRun(){return !interactivePlayback||readerHeadroom;}
    static Ticket submit(int priority,Runnable run){return submit(priority,run,null);}
    static synchronized Ticket submit(int priority,Runnable run,Runnable onPreempt){
        Ticket t=new Ticket(priority,++order,run,onPreempt);pending.add(t);
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("QUEUE","enqueue priority="+priority+" pending="+pending.size()+" active="+active.size());}
        schedule();return t;
    }
    static synchronized void promote(Ticket ticket){
        if(ticket==null||ticket.canceled)return;
        ticket.priority=PLAY;schedule();
    }
    /** Cancel outside scheduler and engine locks. Count already closing leases as
     * occupied until their acknowledgement; never allocate a fifth transport. */
    private static void preemptForReader(){
        if(SystemClock.elapsedRealtime()<blockedUntil)return;
        int demand=0,closing=0;
        for(Ticket t:pending)if(!t.canceled&&t.priority<=PREFETCH)demand++;
        for(Ticket t:active)if(t.preempting)closing++;
        int needed=Math.max(0,demand-Math.max(0,capacity()-active.size())-closing);
        boolean urgent=pending.stream().anyMatch(t->!t.canceled&&t.priority==PLAY);
        while(needed>0 || (demand>0&&active.stream().anyMatch(t->t.priority==REPAIR&&!t.preempting&&t.cancel!=null))){
            final boolean needSlot=needed>0;
            Ticket victim=active.stream().filter(t->!t.preempting&&t.cancel!=null&&
                (t.priority>=BULK||(urgent&&needSlot&&t.priority==PREFETCH)))
                .max(Comparator.comparingInt(t->t.priority)).orElse(null);
            if(victim==null)break;
            if(needed<=0&&victim.priority!=REPAIR)break;
            victim.preempting=true;needed--;
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("QUEUE","READER_PREEMPT priority="+victim.priority);}
            TIMER.execute(()->{
                synchronized(EdgeSpeechQueue.class){
                    if(!active.contains(victim)||victim.canceled)return;
                    if(victim.priority==PLAY){victim.preempting=false;schedule();return;}
                }
                try{victim.cancel.run();}catch(RuntimeException e){release(victim);}
            });
        }
    }
    private static int capacity(){return SystemClock.elapsedRealtime()<limitedUntil?1:MAX_ACTIVE;}
    static synchronized void release(Ticket ticket){
        if(ticket==null||ticket.canceled)return;
        ticket.canceled=true;pending.remove(ticket);active.remove(ticket);
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("QUEUE","release priority="+ticket.priority+" active="+active.size());}
        schedule();
    }
    static synchronized void restoreCooldown(long wallClockDeadlineMs){
        long remaining=wallClockDeadlineMs-System.currentTimeMillis();
        if(remaining>0){blockedUntil=Math.max(blockedUntil,SystemClock.elapsedRealtime()+Math.min(remaining,MAX_SERVER_DELAY_MS));limitedUntil=Math.max(limitedUntil,blockedUntil+60000L);schedule();}
    }
    static synchronized long remainingMs(){return Math.max(0,blockedUntil-SystemClock.elapsedRealtime());}
    static synchronized boolean allowPrefetch(){
        return (lastLimitedAt==0||SystemClock.elapsedRealtime()-lastLimitedAt>=MAX_LOCAL_DELAY_MS)
            &&SystemClock.elapsedRealtime()>=blockedUntil;
    }
    static synchronized void success(){lastLimitedAt=0;consecutiveLimits=0;}
    static synchronized void limited(Response response){
        lastLimitedAt=SystemClock.elapsedRealtime();
        String header=response==null?null:response.header("Retry-After");
        long delay=retryAfterMs(header,System.currentTimeMillis());
        consecutiveLimits=Math.min(7,consecutiveLimits+1);
        if(header==null||header.trim().isEmpty())delay=Math.max(delay,Math.min(30000L,MAX_LOCAL_DELAY_MS*(1L<<(consecutiveLimits-1))));
        blockedUntil=Math.max(blockedUntil,lastLimitedAt+delay);
        limitedUntil=Math.max(limitedUntil,blockedUntil+60000L);
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("QUEUE","HTTP 429 cooldown_ms="+delay);}
        {if(ReaderDiagnosticLog.enabled()) Log.w("EdgeSpeechQueue","429 cooldown_ms="+delay);}
        schedule();
    }
    static long retryAfterMs(String header,long now){
        if(header==null||header.trim().isEmpty())return MAX_LOCAL_DELAY_MS;
        String value=header.trim();long delay=0;
        try{
            long seconds=Long.parseLong(value);
            delay=seconds<=0?0:Math.min(seconds,MAX_SERVER_DELAY_MS/1000L)*1000L;
        }catch(NumberFormatException ignored){
            try{
                java.text.SimpleDateFormat format=new java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz",java.util.Locale.US);
                format.setLenient(false);format.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
                java.util.Date date=format.parse(value);
                if(date!=null)delay=Math.max(0,date.getTime()-now);
            }catch(java.text.ParseException invalid){return MAX_LOCAL_DELAY_MS;}
        }
        return Math.max(MAX_LOCAL_DELAY_MS,Math.min(delay,MAX_SERVER_DELAY_MS));
    }
    private static boolean canRunBackground(Ticket t){
        if(t.priority==BULK)return bulkMayRun();
        if(t.priority==REPAIR){
            if(!active.isEmpty())return false;
            for(Ticket a:pending)if(!a.canceled&&a.priority<REPAIR&&(a.priority!=BULK||bulkMayRun()))return false;
        }
        return true;
    }
    private static Ticket nextEligible(){
        return pending.stream().filter(t->!t.canceled)
            .filter(EdgeSpeechQueue::canRunBackground)
            .min(Comparator.comparingInt((Ticket t)->t.priority).thenComparingLong(t->t.order)).orElse(null);
    }
    private static void schedule(){
        if(wake!=null){wake.cancel(false);wake=null;}
        pending.removeIf(t->t.canceled);
        preemptForReader();
        if(pending.isEmpty())return;
        if(active.size()>=capacity()){
            long wait=limitedUntil-SystemClock.elapsedRealtime();
            if(wait>0&&active.size()<MAX_ACTIVE)wake=TIMER.schedule(EdgeSpeechQueue::dispatch,wait,TimeUnit.MILLISECONDS);
            return;
        }
        Ticket next=nextEligible();if(next==null)return;
        long now=SystemClock.elapsedRealtime(),due=blockedUntil;
        if(next.priority!=PLAY)due=Math.max(due,lastBackgroundAt+BACKGROUND_GAP_MS);
        wake=TIMER.schedule(EdgeSpeechQueue::dispatch,Math.max(0,due-now),TimeUnit.MILLISECONDS);
    }
    private static void dispatch(){
        Ticket next;
        synchronized(EdgeSpeechQueue.class){
            wake=null;
            if(active.size()>=capacity()){schedule();return;}
            next=nextEligible();if(next==null)return;
            long now=SystemClock.elapsedRealtime();
            if(now<blockedUntil||(next.priority!=PLAY&&now<lastBackgroundAt+BACKGROUND_GAP_MS)){
                schedule();return;
            }
            pending.remove(next);active.add(next);
            {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("QUEUE","dispatch priority="+next.priority+" active="+active.size()+" pending="+pending.size());}
            if(next.priority!=PLAY)lastBackgroundAt=now;
            schedule(); // Fill other free slots while reserving Play priority.
        }
        try{if(!next.canceled)next.run.run();else release(next);}
        catch(Throwable e){{if(ReaderDiagnosticLog.enabled()) Log.e("EdgeSpeechQueue","Cannot start speech",e);}release(next);}
    }
    static synchronized int activeCountForTest(){return active.size();}
}
