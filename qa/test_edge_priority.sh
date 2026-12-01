#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)";trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP/android/os" "$TMP/android/util" "$TMP/okhttp3" "$TMP/ru/reader/rsvp"
cat > "$TMP/android/os/SystemClock.java" <<'JAVA'
package android.os;
public class SystemClock {public static long elapsedRealtime(){return System.nanoTime()/1000000L;}}
JAVA
cat > "$TMP/android/util/Log.java" <<'JAVA'
package android.util;
public class Log {public static int w(String a,String b){return 0;}
public static int e(String a,String b,Throwable e){return 0;}}
JAVA
cat > "$TMP/okhttp3/Response.java" <<'JAVA'
package okhttp3;
public class Response {public String header(String n){return null;}}
JAVA
cat > "$TMP/ru/reader/rsvp/EdgeWebSocketPool.java" <<'JAVA'
package ru.reader.rsvp;
final class EdgeWebSocketPool {
    static volatile boolean idle;
    static boolean hasIdleTransport(){return idle;}
}
JAVA
cat > "$TMP/ru/reader/rsvp/TestEdgePriority.java" <<'JAVA'
package ru.reader.rsvp;
import java.util.concurrent.*;
public class TestEdgePriority {
    static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
    public static void main(String[] args)throws Exception{
        CountDownLatch bulkStarted=new CountDownLatch(1);
        CountDownLatch userStarted=new CountDownLatch(1);
        EdgeSpeechQueue.Ticket[] background=new EdgeSpeechQueue.Ticket[1];
        background[0]=EdgeSpeechQueue.submit(EdgeSpeechQueue.BULK,
            bulkStarted::countDown,()->EdgeSpeechQueue.release(background[0]));
        check(bulkStarted.await(2,TimeUnit.SECONDS),"bulk never started");
        long start=System.nanoTime();
        EdgeSpeechQueue.Ticket play=EdgeSpeechQueue.submit(EdgeSpeechQueue.PLAY,userStarted::countDown);
        check(userStarted.await(750,TimeUnit.MILLISECONDS),"Play was stuck behind background work");
        long latencyMs=(System.nanoTime()-start)/1000000;
        check(latencyMs<750,"tap blocked for "+latencyMs+"ms");
        EdgeSpeechQueue.release(play);
        EdgeSpeechQueue.release(background[0]);
        // A completely idle reader permits all four bulk turns. Reader work
        // must preempt only the required number, never exceed four leases.
        CountDownLatch fourStarted=new CountDownLatch(4),victimCanceled=new CountDownLatch(1);
        EdgeSpeechQueue.Ticket[] full=new EdgeSpeechQueue.Ticket[4];
        java.util.concurrent.atomic.AtomicInteger cancellations=new java.util.concurrent.atomic.AtomicInteger();
        for(int i=0;i<4;i++){final int n=i;
            full[i]=EdgeSpeechQueue.submit(EdgeSpeechQueue.BULK,fourStarted::countDown,()->{
                cancellations.incrementAndGet();victimCanceled.countDown();EdgeSpeechQueue.release(full[n]);
            });
        }
        check(fourStarted.await(4,TimeUnit.SECONDS),"four bulk slots not reached");
        check(EdgeSpeechQueue.activeCountForTest()==4,"not exactly four active requests");
        EdgeSpeechQueue.setInteractivePlayback(true);
        CountDownLatch readerStarted=new CountDownLatch(1);
        EdgeSpeechQueue.Ticket reader=EdgeSpeechQueue.submit(EdgeSpeechQueue.PLAY,readerStarted::countDown);
        check(victimCanceled.await(2,TimeUnit.SECONDS),"bulk was not displaced");
        check(readerStarted.await(2,TimeUnit.SECONDS),"reader blocked behind bulk");
        check(cancellations.get()==1,"reader displaced more than required");
        check(EdgeSpeechQueue.activeCountForTest()==4,"pool exceeded four or leaked slots");
        CountDownLatch aheadStarted=new CountDownLatch(2);
        EdgeSpeechQueue.Ticket ahead1=EdgeSpeechQueue.submit(EdgeSpeechQueue.PREFETCH,aheadStarted::countDown);
        EdgeSpeechQueue.Ticket ahead2=EdgeSpeechQueue.submit(EdgeSpeechQueue.PREFETCH,aheadStarted::countDown);
        check(aheadStarted.await(3,TimeUnit.SECONDS),"reader prefetch blocked behind bulk");
        check(cancellations.get()==3,"wrong number of bulk preemptions");
        check(EdgeSpeechQueue.activeCountForTest()==4,"pool overallocated");
        for(EdgeSpeechQueue.Ticket t:full)EdgeSpeechQueue.release(t);
        EdgeSpeechQueue.release(reader);EdgeSpeechQueue.release(ahead1);EdgeSpeechQueue.release(ahead2);
        CountDownLatch deferred=new CountDownLatch(1);
        EdgeSpeechQueue.Ticket queued=EdgeSpeechQueue.submit(EdgeSpeechQueue.BULK,deferred::countDown);
        check(!deferred.await(300,TimeUnit.MILLISECONDS),"bulk ran with insufficient reader headroom");
        EdgeSpeechQueue.setReaderHeadroom(true);
        check(deferred.await(2,TimeUnit.SECONDS),"bulk did not resume with reader headroom");
        EdgeSpeechQueue.release(queued);
        // Prefetch may open a fresh socket during reading; it does not depend on idle transports.
        EdgeWebSocketPool.idle=false;
        CountDownLatch speculative=new CountDownLatch(1);
        EdgeSpeechQueue.Ticket ahead=EdgeSpeechQueue.submit(EdgeSpeechQueue.PREFETCH,speculative::countDown);
        check(speculative.await(2,TimeUnit.SECONDS),"prefetch could not use a free new socket");
        EdgeSpeechQueue.release(ahead);
        CountDownLatch ordinaryStarted=new CountDownLatch(1),repairStarted=new CountDownLatch(1);
        EdgeSpeechQueue.Ticket ordinary=EdgeSpeechQueue.submit(EdgeSpeechQueue.PREFETCH,ordinaryStarted::countDown);
        check(ordinaryStarted.await(2,TimeUnit.SECONDS),"ordinary prefetch not dispatched");
        EdgeSpeechQueue.Ticket repair=EdgeSpeechQueue.submit(EdgeSpeechQueue.REPAIR,repairStarted::countDown);
        check(!repairStarted.await(650,TimeUnit.MILLISECONDS),"repair competed with ordinary prefetch");
        EdgeSpeechQueue.release(ordinary);
        check(repairStarted.await(2,TimeUnit.SECONDS),"repair did not start after prefetch finished");
        EdgeSpeechQueue.release(repair);
        CountDownLatch optionalStarted=new CountDownLatch(1),optionalCancelled=new CountDownLatch(1),urgentStarted=new CountDownLatch(1);
        EdgeSpeechQueue.Ticket[] optional=new EdgeSpeechQueue.Ticket[1];
        optional[0]=EdgeSpeechQueue.submit(EdgeSpeechQueue.REPAIR,optionalStarted::countDown,()->{optionalCancelled.countDown();EdgeSpeechQueue.release(optional[0]);});
        check(optionalStarted.await(2,TimeUnit.SECONDS),"optional repair not dispatched");
        EdgeSpeechQueue.Ticket urgent=EdgeSpeechQueue.submit(EdgeSpeechQueue.PLAY,urgentStarted::countDown);
        check(optionalCancelled.await(1,TimeUnit.SECONDS),"urgent play did not preempt optional repair");
        check(urgentStarted.await(2,TimeUnit.SECONDS),"urgent play did not start");EdgeSpeechQueue.release(urgent);
        EdgeSpeechQueue.setInteractivePlayback(false);
        EdgeSpeechQueue.limited(null);
        long cooldown=EdgeSpeechQueue.remainingMs();
        check(cooldown>0&&cooldown<=500,"429 local 500ms pause is outside bounds: "+cooldown);
        check(EdgeSpeechQueue.retryAfterMs("12",0)==12000,"Retry-After seconds ignored");
        check(EdgeSpeechQueue.retryAfterMs("Thu, 01 Jan 1970 00:00:20 GMT",1000)==19000,"Retry-After date ignored");
        check(EdgeSpeechQueue.retryAfterMs("bad",0)==500,"invalid header fallback");
        CountDownLatch afterLimit=new CountDownLatch(1),secondAfterLimit=new CountDownLatch(1);
        EdgeSpeechQueue.Ticket low=EdgeSpeechQueue.submit(EdgeSpeechQueue.BULK,afterLimit::countDown);
        EdgeSpeechQueue.Ticket low2=EdgeSpeechQueue.submit(EdgeSpeechQueue.BULK,secondAfterLimit::countDown);
        check(afterLimit.await(2,TimeUnit.SECONDS),"rate limited queue never resumed");
        check(!secondAfterLimit.await(650,TimeUnit.MILLISECONDS),"429 did not reduce concurrency to one");
        EdgeSpeechQueue.release(low);
        check(secondAfterLimit.await(2,TimeUnit.SECONDS),"limited serial lane failed");EdgeSpeechQueue.release(low2);
        System.out.println("PASS: four bulk slots, reader and prefetch preemption, headroom, repair, cooldown and reduced rate after 429");
    }
}
JAVA
# App-local diagnostics are asynchronous on Android; network unit tests use a no-op logger.
cat > "$TMP/ru/reader/rsvp/ReaderDiagnosticLog.java" <<'JAVA'
package ru.reader.rsvp;
final class ReaderDiagnosticLog {static boolean enabled(){return true;} static long generation(){return 1L;} static long diagnosticTime(){return System.nanoTime()/1000000L;} static void event(String component,String detail){} }
JAVA
javac -encoding UTF-8 -d "$TMP" \
 "$TMP/android/os/SystemClock.java" "$TMP/android/util/Log.java" "$TMP/okhttp3/Response.java" \
 "$TMP/ru/reader/rsvp/ReaderDiagnosticLog.java" \
 "$TMP/ru/reader/rsvp/EdgeWebSocketPool.java" \
 "$ROOT/app/src/main/java/ru/reader/rsvp/EdgeSpeechQueue.java" \
 "$TMP/ru/reader/rsvp/TestEdgePriority.java"
java -cp "$TMP" ru.reader.rsvp.TestEdgePriority
