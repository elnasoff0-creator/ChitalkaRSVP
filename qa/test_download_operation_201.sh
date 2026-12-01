#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/android/content" "$tmp/android/os" "$tmp/ru/reader/rsvp"
for cls in Context Intent; do printf 'package android.content; public class %s {}\n' "$cls" > "$tmp/android/content/$cls.java"; done
printf 'package android.os; public class SystemClock {public static long elapsedRealtime(){return System.nanoTime()/1000000;}}\n' > "$tmp/android/os/SystemClock.java"
cp app/src/main/java/ru/reader/rsvp/DownloadOperationCoordinator.java "$tmp/ru/reader/rsvp/"
cat > "$tmp/ru/reader/rsvp/Test.java" <<'JAVA'
package ru.reader.rsvp;
import android.content.Context;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
class DownloadsRepository {
 static final String MANGA="m",RANOBE="r",RANOBES="rs",AUDIO="a",LINK="l",EDGE="e",WIFI="w";
 static class Item {String id="a",type=MANGA,source="",bookUri=""; Link link;}
 static class Link {String id="";}
}
class ReaderDiagnosticLog {static boolean enabled(){return true;} static long generation(){return 1L;} static long diagnosticTime(){return System.nanoTime()/1000000L;}static void event(String a,String b){}}
class MangaLibQueue {static void pause(Context c,String s){}}
class RanobeLibQueue {static void pause(Context c,String s){}}
class RanobesQueue {static void pause(Context c,String s){}}
class AudioPlaybackService {static void stopForMutation(String a,String b){}}
class DownloadWorker {static void pauseForMutation(Context c,String s){}}
class DirectLinkDownloadService {static void pauseForMutation(Context c,String s){}}
class EdgeStreamingService {static void quiesce(String s){}}
class EdgeFullBookService {static void pauseForMutation(Context c,String s){}}
class WebTransferService {static void awaitTransfer(Context c,String s){}}
public class Test {
 public static void main(String[] args)throws Exception {
  DownloadsRepository.Item i=new DownloadsRepository.Item(); Context c=new Context();
  AtomicBoolean staleRan=new AtomicBoolean();Runnable stale=DownloadOperationCoordinator.task(i.id,()->staleRan.set(true));
  if(!DownloadOperationCoordinator.enter(i.id))throw new AssertionError();
  AtomicBoolean performed=new AtomicBoolean(); AtomicReference<Throwable> error=new AtomicReference<>();
  Thread worker=new Thread(()->{try{DownloadOperationCoordinator.run(c,i,()->performed.set(true));}catch(Throwable e){error.set(e);}});worker.setDaemon(true);worker.start();
  long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(!DownloadOperationCoordinator.blocked(i.id)&&System.nanoTime()<end)Thread.sleep(1);
  if(!DownloadOperationCoordinator.blocked(i.id)||performed.get()||DownloadOperationCoordinator.enter(i.id))throw new AssertionError("barrier failed");
  if(!DownloadOperationCoordinator.enter("unrelated"))throw new AssertionError("unrelated blocked");DownloadOperationCoordinator.leave("unrelated");
  try{DownloadOperationCoordinator.run(c,i,()->{});throw new AssertionError("duplicate allowed");}catch(java.io.IOException expected){}
  DownloadOperationCoordinator.leave(i.id);worker.join(3000);
  if(worker.isAlive()||error.get()!=null||!performed.get()||DownloadOperationCoordinator.blocked(i.id))throw new AssertionError("completion failed",error.get());
  stale.run();if(staleRan.get())throw new AssertionError("stale task resurrected");
  DownloadOperationCoordinator.task(i.id,()->staleRan.set(true)).run();if(!staleRan.get())throw new AssertionError("new task rejected");
  try{DownloadOperationCoordinator.run(c,i,()->{throw new java.io.IOException("test");});throw new AssertionError();}catch(java.io.IOException expected){}
  if(DownloadOperationCoordinator.blocked(i.id))throw new AssertionError("lock leaked");
  if(!DownloadOperationCoordinator.tryEnterExclusive("repair"))throw new AssertionError("exclusive failed");
  CountDownLatch waiting=new CountDownLatch(1),entered=new CountDownLatch(1);
  Thread competing=new Thread(()->{waiting.countDown();if(DownloadOperationCoordinator.enter("repair")){entered.countDown();DownloadOperationCoordinator.leave("repair");}});
  competing.setDaemon(true);competing.start();waiting.await();
  if(entered.await(100,TimeUnit.MILLISECONDS))throw new AssertionError("writer crossed exclusive commit");
  if(!DownloadOperationCoordinator.enter("other"))throw new AssertionError("other book blocked");DownloadOperationCoordinator.leave("other");
  if(DownloadOperationCoordinator.tryEnterExclusive("repair"))throw new AssertionError("double exclusive");
  DownloadOperationCoordinator.leaveExclusive("repair");
  if(!entered.await(2,TimeUnit.SECONDS))throw new AssertionError("writer not released");competing.join();
  System.out.println("PASS: exclusive repair isolates writers and releases waiters");
  System.out.println("PASS: per-job write barrier, waits for writer, isolated jobs, duplicate mutation rejected, unlock on exception (provider stubs)");
 }
}
JAVA
javac -d "$tmp/out" $(find "$tmp" -name '*.java')
java -cp "$tmp/out" ru.reader.rsvp.Test
