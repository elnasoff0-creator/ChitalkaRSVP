#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
mkdir -p "$T/src/android/content" "$T/src/org/json" "$T/src/ru/reader/rsvp" "$T/classes"
cat > "$T/src/android/content/SharedPreferences.java" <<'JAVA'
package android.content;
public interface SharedPreferences {String getString(String key,String def);}
JAVA
# In-memory JSON double; exercises the production timing writer/reader logic,
# not Android's actual JSON serializer. Files still use real atomic rename.
cat > "$T/src/org/json/JSONArray.java" <<'JAVA'
package org.json;
import java.util.*;
public class JSONArray {
 final List<Object> a=new ArrayList<>();
 public int length(){return a.size();}
 public JSONObject optJSONObject(int i){return i<a.size()&&a.get(i) instanceof JSONObject?(JSONObject)a.get(i):null;}
 public JSONArray optJSONArray(int i){return i<a.size()&&a.get(i) instanceof JSONArray?(JSONArray)a.get(i):null;}
 public long optLong(int i,long d){return i<a.size()&&a.get(i) instanceof Number?((Number)a.get(i)).longValue():d;}
 public int optInt(int i,int d){return (int)optLong(i,d);}
 public JSONArray put(Object v){a.add(v);return this;}
}
JAVA
cat > "$T/src/org/json/JSONObject.java" <<'JAVA'
package org.json;
import java.util.*;
public class JSONObject {
 static final Map<String,Map<String,Object>> records=new HashMap<>();
 final Map<String,Object> m;
 public JSONObject(){m=new HashMap<>();}
 public JSONObject(String s){m=new HashMap<>(records.getOrDefault(s,Collections.emptyMap()));}
 public JSONObject optJSONObject(String k){return m.get(k) instanceof JSONObject?(JSONObject)m.get(k):null;}
 public JSONArray optJSONArray(String k){return m.get(k) instanceof JSONArray?(JSONArray)m.get(k):null;}
 public String optString(String k){return optString(k,"");}
 public String optString(String k,String def){return m.get(k) instanceof String?(String)m.get(k):def;}
 public long optLong(String k,long d){return m.get(k) instanceof Number?((Number)m.get(k)).longValue():d;}
 public int optInt(String k){return (int)optLong(k,0);}
 public JSONObject put(String k,Object v){m.put(k,v);return this;}
 public String toString(){String id="json-record-"+records.size();records.put(id,new HashMap<>(m));return id;}
}
JAVA
cat > "$T/src/ru/reader/rsvp/EdgeAudioManager.java" <<'JAVA'
package ru.reader.rsvp;
class EdgeAudioManager {static String key(String s,String voice,String rate){return s+voice+rate;}}
JAVA
cat > "$T/src/ru/reader/rsvp/TestMapping204.java" <<'JAVA'
package ru.reader.rsvp;
import java.io.*;
import java.nio.file.*;
import java.util.*;
class TestMapping204 {
 static void yes(boolean v,String m){if(!v)throw new AssertionError(m);}
 static List<EdgeWordTimings.Boundary> marks(String... words){
   List<EdgeWordTimings.Boundary> result=new ArrayList<>();
   for(int i=0;i<words.length;i++)result.add(new EdgeWordTimings.Boundary(i*1000000L,900000L,words[i]));return result;
 }
 static EdgeSpeechTextTransform.Result apply(String source,String key,String replacement){
   return new EdgeSpeechTextTransform.Options("off",",",List.of(new EdgeSpeechTextTransform.Entry(0,key,"",replacement,false)),1).apply(source);
 }
 static void equalWords(List<EdgeWordTimings.Word> a,List<EdgeWordTimings.Word> b){
   yes(a.size()==b.size(),"incremental count differs");
   for(int i=0;i<a.size();i++){EdgeWordTimings.Word x=a.get(i),y=b.get(i);yes(x.from==y.from&&x.to==y.to&&x.startMs==y.startMs&&x.durationMs==y.durationMs,"incremental boundary differs at "+i);}
 }
 static String at(String raw,EdgeWordTimings.Word w){return raw.substring(w.from,w.to);}
 public static void main(String[] args)throws Exception {
   EdgeSpeechTextTransform.Options tagged=new EdgeSpeechTextTransform.Options("off",",",List.of(new EdgeSpeechTextTransform.Entry(0,".","",",",false,true),new EdgeSpeechTextTransform.Entry(0,"МЭХ","","металл",false)),217);
   yes(tagged.apply("МЭХ.").spoken.equals("металл,"),"classic tagged rule");
   yes(tagged.withoutPauseRules().apply("МЭХ.").spoken.equals("металл."),"pause-only skipped, meaning rule kept");
   yes(tagged.entries.size()==2,"dictionary remains intact");
   String raw="Он увидел МЭХ. Металл лежал. Он ушёл.";
   EdgeSpeechTextTransform.Result t=apply(raw,"МЭХ","металл-энерго");
   List<EdgeWordTimings.Boundary> b=marks("Он","увидел","металл","энерго","Металл","лежал","Он","ушел");
   EdgeSpeechTextTransform.Result.LiveAlignment live=t.liveAlignment();
   for(int i=1;i<=b.size();i++)equalWords(live.update(new ArrayList<>(b.subList(0,i))),t.aligned(b.subList(0,i)));
   List<EdgeWordTimings.Boundary> reordered=new ArrayList<>(b);Collections.reverse(reordered);
   equalWords(live.update(reordered),t.aligned(reordered));
   EdgeSpeechTextTransform.Result resync=apply("Он пропуск. Потом ушёл.","unused","unused");
   List<EdgeWordTimings.Boundary> rb=marks("Он","Потом","ушёл");
   EdgeSpeechTextTransform.Result.LiveAlignment rl=resync.liveAlignment();
   for(int i=1;i<=rb.size();i++)equalWords(rl.update(new ArrayList<>(rb.subList(0,i))),resync.aligned(rb.subList(0,i)));
   System.out.println("PASS: incremental mapping equals full alignment for prefixes, lookahead and reordered metadata");
   List<EdgeWordTimings.Word> mapped=t.aligned(b);
   yes(mapped.size()==8,"compound replacement loses boundaries");
   yes(at(raw,mapped.get(2)).equals("МЭХ")&&at(raw,mapped.get(3)).equals("МЭХ"),"both pieces must map to original");
   yes(at(raw,mapped.get(4)).equals("Металл")&&mapped.get(4).startMs==400,"stole first word of next sentence");
   yes(t.aligned(marks("Он","увидел","металл-энерго","Металл","лежал","Он","ушёл")).size()==7,"combined boundary");
   String multi="Я видел большой дом. Потом ушёл.";
   EdgeSpeechTextTransform.Result m=apply(multi,"большой дом","здание");
   List<EdgeWordTimings.Word> mm=m.aligned(marks("Я","видел","здание","Потом","ушел"));
   yes(mm.size()==5&&at(multi,mm.get(2)).equals("большой дом")&&at(multi,mm.get(3)).equals("Потом"),"multi-to-one source range");
   yes(EdgeWordTimings.align("У́тро. Ёлка, 3.14.",marks("Утро","Елка","3.14")).size()==3,"stress, yo, decimal");
   yes(EdgeWordTimings.align("Он пропуск. Потом ушёл.",marks("Он","Потом","ушёл")).size()==3,"resync after real missing boundary");
   List<EdgeWordTimings.Word> unknown=EdgeWordTimings.align("Он пропуск. Потом ушёл.",marks("Он","Потом","неизвестно"));
   yes(unknown.size()==1,"ambiguous cross-sentence boundary must not be assigned");
   String contextual="Он сказал слово. Потом ушёл.";
   EdgeSpeechTextTransform.Result cx=new EdgeSpeechTextTransform.Options("off",",",List.of(new EdgeSpeechTextTransform.Entry(0,"слово","сказал","фраза",false)),2).apply(contextual);
   yes(cx.aligned(marks("Он","сказал","фраза","Потом","ушел")).size()==5,"context rule");
   EdgeSpeechTextTransform.Result rx=new EdgeSpeechTextTransform.Options("off",",",List.of(new EdgeSpeechTextTransform.Entry(0,"МЭХ","","металл энерго",true)),2).apply(raw);
   yes(rx.aligned(b).size()==8,"regex substitution");
   EdgeSpeechTextTransform.Result ignored=new EdgeSpeechTextTransform.Options("off",",",List.of(new EdgeSpeechTextTransform.Entry(1,"пропуск","","",false)),2).apply("Он пропуск. Потом ушёл.");
   yes(ignored.aligned(marks("Он","Потом","ушел")).size()==3,"ignored word");
   File f=File.createTempFile("mp3test",".mp3");Files.write(f.toPath(),new byte[]{1,2,3});
   try{
     t.storeTimings(f,b);
     EdgeWordTimings.TimingRead read=t.readTimings(f);
     yes(read.status.equals("verified_complete")&&read.words.size()==8,"verified sidecar");
     int[] changed=t.from.clone(),changedTo=t.to.clone();
     // Same speech but different source map, with a known real boundary.
     int p=t.spoken.indexOf("металл");changed[p]=t.from[p]+1;
     EdgeSpeechTextTransform.Result other=new EdgeSpeechTextTransform.Result(t.original,t.spoken,changed,changedTo);
     yes(other.cacheKey("voice","rate").equals(t.cacheKey("voice","rate")),"compatible audio key changed");
     yes(other.readTimings(f).status.equals("remapped_complete"),"map change must remap without resynthesis");
     yes(apply(raw,"МЭХ","другое").readTimings(f).status.equals("spoken_mismatch"),"stale speech sidecar accepted");
     yes(Arrays.equals(Files.readAllBytes(f.toPath()),new byte[]{1,2,3}),"audio changed during map reload");
     EdgeWordTimings.storeAligned(f,raw,mapped);
     yes(t.readTimings(f).status.equals("legacy_complete")&&t.readTimings(f).words.size()==8,"legacy compatible");
   }finally{EdgeWordTimings.sidecar(f).delete();f.delete();}
   EdgeSpeechTextTransform.Options plain=new EdgeSpeechTextTransform.Options("off",",",List.of(),3);
   String dialogue="Он ушёл. — Потом вернулся. « Да! »";
   EdgeSpeechTextTransform.Result d=plain.apply(dialogue);
   List<EdgeWordTimings.Boundary> db=marks("Он","ушел","Потом","вернулся","Да");
   EdgeWordTimings.Coverage dc=d.coverage(d.aligned(db));
   yes(dc.complete()&&dc.spokenCount==5&&dc.expected.length==8,"punctuation-only reader indices falsely classified as missing speech");
   yes(!dc.expected(2)&&dc.expected(3)&&dc.covered(3),"dash before first lexical word");
   EdgeWordTimings.Coverage ic=ignored.coverage(ignored.aligned(marks("Он","Потом","ушел")));
   yes(ic.complete()&&!ic.expected(1)&&ic.spokenCount==3,"dictionary ignored words falsely trigger repair");
   yes(mm.get(2).from==multi.indexOf("большой")&&m.coverage(mm).covered(3)&&!m.coverage(mm).starts(3),"grouped source words must not be reported as missing");
   yes(EdgeWordTimings.align("Нью Йорк. Потом ушёл.",marks("Нью Йорк","Потом","ушёл")).size()==3,"explicit multiword boundary");
   List<EdgeWordTimings.Boundary> missing=marks("Он","ушел","вернулся","Да");
   yes(d.coverage(d.aligned(missing)).missing>0,"actual missing word undetected");
   File repair=File.createTempFile("repair204",".mp3");
   byte[] original=new byte[2500],replacement=new byte[3000];
   original[0]='I';original[1]='D';original[2]='3';replacement[0]='I';replacement[1]='D';replacement[2]='3';replacement[100]=42;
   Files.write(repair.toPath(),original);
   try{
     d.storeTimings(repair,missing);
     EdgeWordTimings.TimingRead bad=d.readTimings(repair);
     yes(bad.status.equals("verified_incomplete")&&bad.repairRequired()&&!bad.raw.isEmpty(),"verified status does not distinguish incomplete metadata");
     String stamp=EdgeTimingRepair.stamp(repair,d.mapHash());
     yes(EdgeTimingRepair.prepare(repair,stamp,d,replacement,missing).equals("provider_incomplete"),"bad response accepted");
     yes(EdgeTimingRepair.attempted(repair,stamp)&&!EdgeTimingRepair.staged(repair),"bounded retry marker missing");
     yes(Arrays.equals(Files.readAllBytes(repair.toPath()),original),"failed repair damaged audio");
     EdgeWordTimings.sidecar(repair).setLastModified(System.currentTimeMillis()+5000);
     stamp=EdgeTimingRepair.stamp(repair,d.mapHash());
     yes(EdgeTimingRepair.prepare(repair,stamp,d,replacement,db).equals("staged"),"valid repair not staged");
     yes(Arrays.equals(Files.readAllBytes(repair.toPath()),original),"staging replaced the original prematurely");
     yes(EdgeTimingRepair.publish(repair,stamp),"pair commit failed");
     yes(Arrays.equals(Files.readAllBytes(repair.toPath()),replacement)&&d.readTimings(repair).status.equals("verified_complete"),"committed pair invalid");
     yes(EdgeTimingRepair.repairedLocal(repair),"repaired cache marker absent");
     // Simulate process death after backing up both files and publishing only the MP3.
     File backup=new File(repair.getAbsolutePath()+".timing-repair.bak");
     File marker=new File(repair.getAbsolutePath()+".timing-repair.txn");
     Files.write(marker.toPath(),"1".getBytes(java.nio.charset.StandardCharsets.UTF_8));
     yes(repair.renameTo(backup)&&EdgeWordTimings.sidecar(repair).renameTo(EdgeWordTimings.sidecar(backup)),"crash fixture setup");
     Files.write(repair.toPath(),original);
     yes(d.readTimings(repair).status.equals("repair_transaction_pending"),"reader accepted mixed pair during transaction");
     yes(EdgeTimingRepair.recover(repair)&&Arrays.equals(Files.readAllBytes(repair.toPath()),replacement)&&d.readTimings(repair).coverage.complete(),"journal rollback failed");
     // Raw metadata from the same MP3 repairs an incomplete map without synthesis.
     List<EdgeWordTimings.Word> partial=EdgeWordTimings.align(d.spoken,missing);
     EdgeWordTimings.storeMapped(repair,d.original,d.aligned(missing),EdgeWordTimings.hash(d.spoken),d.mapHash(),partial,db);
     yes(d.readTimings(repair).status.equals("remapped_complete"),"raw recovery failed");
     yes(Arrays.equals(Files.readAllBytes(repair.toPath()),replacement),"remap touched audio");
     EdgeWordTimings.storeAligned(repair,d.original,d.aligned(db));
     yes(d.readTimings(repair).status.equals("legacy_complete"),"legacy punctuation-compatible pair not recognized");
   }finally{EdgeTimingRepair.discard(repair);EdgeWordTimings.sidecar(repair).delete();repair.delete();}
   System.out.println("PASS: coverage excludes separators and ignored words, distinguishes grouped ranges, validates new/legacy timing, repairs raw metadata, stages/commits pair and rolls back interrupted publication");
   System.out.println("PASS: compound, repeated first word, one/many ranges, accents, punctuation, regex/context/ignore, map compatibility and legacy cache (JVM, JSON double)");
 }
}
JAVA
javac --release 17 -encoding UTF-8 -d "$T/classes" "$T/src/android/content/SharedPreferences.java" "$T/src/org/json/JSONArray.java" "$T/src/org/json/JSONObject.java" "$T/src/ru/reader/rsvp/EdgeAudioManager.java" "$ROOT/app/src/main/java/ru/reader/rsvp/EdgeWordTimings.java" "$ROOT/app/src/main/java/ru/reader/rsvp/EdgeSpeechTextTransform.java" "$ROOT/app/src/main/java/ru/reader/rsvp/EdgeSpeechSize.java" "$ROOT/app/src/main/java/ru/reader/rsvp/EdgeTimingRepair.java" "$ROOT/app/src/main/java/ru/reader/rsvp/EdgeAudioFormat.java" "$ROOT/app/src/main/java/ru/reader/rsvp/EdgeGenerationGuard.java" "$T/src/ru/reader/rsvp/TestMapping204.java"
java -cp "$T/classes" ru.reader.rsvp.TestMapping204
