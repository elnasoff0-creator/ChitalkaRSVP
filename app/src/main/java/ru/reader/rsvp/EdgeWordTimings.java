package ru.reader.rsvp;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Edge Read Aloud WordBoundary ticks -> exact ranges in the synthesized text.
 * The sidecar is stored next to the persistent MP3, keyed by the same file name.
 * Missing legacy timing never becomes a fabricated time-based word highlight.
 */
final class EdgeWordTimings {
    static final class Boundary {
        final long offsetTicks, durationTicks;
        final String spoken;
        Boundary(long offsetTicks, long durationTicks, String spoken) {
            this.offsetTicks=offsetTicks;this.durationTicks=durationTicks;this.spoken=spoken;
        }
    }
    static final class Word {
        final long startMs, durationMs;
        final int from, to;
        Word(long startMs,long durationMs,int from,int to){
            this.startMs=startMs;this.durationMs=durationMs;this.from=from;this.to=to;
        }
    }
    static final Pattern TOKENS=Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N}\\p{M}\\u00ad\\u200b]*");
    private EdgeWordTimings() {}

    static void parseMetadata(String body,List<Boundary> into) {
        try {
            JSONObject root=new JSONObject(body);
            JSONArray metadata=root.optJSONArray("Metadata");
            if(metadata==null)return;
            for(int i=0;i<metadata.length();i++){
                JSONObject item=metadata.optJSONObject(i);
                if(item==null||!"WordBoundary".equals(item.optString("Type")))continue;
                JSONObject data=item.optJSONObject("Data");if(data==null)continue;
                JSONObject word=data.optJSONObject("text");
                if(word==null)word=data.optJSONObject("Text");
                String spoken=word==null?"":word.optString("Text","");
                long ticks=data.optLong("Offset",-1);
                long duration=data.optLong("Duration",0);
                if(ticks>=0&&!spoken.isEmpty()&&into.size()<12000)
                    into.add(new Boundary(ticks,Math.max(0,duration),spoken));
            }
        }catch(Exception ignored){ /* Malformed metadata must not break audio playback. */ }
    }
    private static String normalized(String text){
        String value=Normalizer.normalize(text,Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT).trim();
        // Edge can normalize ё to е in emitted WordBoundary tokens. Match
        // spelling equivalents without guessing missing offsets or changing
        // the saved audio/source-text checksum.
        return value.replace('ё','е').replace("\u00ad","").replace("\u200b","")
                .replace("\u0301", "").replace("\u0300", "")
                .replaceAll("[^\\p{L}\\p{N}\\p{M}]", "");
    }
    /** Matching state for a fixed spoken string. The last boundary of a
     * live prefix is provisional because cross-sentence resync needs one lookahead. */
    private static final class MatchState {
        final String text;final ArrayList<int[]> spans=new ArrayList<>();final ArrayList<String> names=new ArrayList<>();
        int cursor;long lastTime=-1;
        MatchState(String text){this.text=text;
            Matcher m=TOKENS.matcher(text);
            while(m.find()){spans.add(new int[]{m.start(),m.end()});names.add(normalized(m.group()));}
        }
        Word consume(Boundary b,Boundary next){
            String target=normalized(b.spoken);if(target.isEmpty())return null;
            int selected=-1,consumed=0;boolean crossed=false;
            for(int j=cursor;j<Math.min(names.size(),cursor+8);j++){
                if(j>cursor){String gap=text.substring(spans.get(j-1)[1],spans.get(j)[0]);
                    crossed|=gap.matches("(?s).*[.!?…\\n].*");}
                int count=matchPieces(text,spans,names,j,target,b.spoken);
                if(count==0)continue;
                if(j>cursor&&crossed&&(next==null||matchPieces(text,spans,names,j+count,
                            normalized(next.spoken),next.spoken)==0))continue;
                selected=j;consumed=count;break;
            }
            if(selected<0)return null;
            long time=Math.max(0,b.offsetTicks/10000L);if(time<lastTime)return null;
            Word word=new Word(time,Math.max(0,b.durationTicks/10000L),spans.get(selected)[0],spans.get(selected+consumed-1)[1]);
            lastTime=time;cursor=selected+consumed;return word;
        }
        Word preview(Boundary b){int saved=cursor;long time=lastTime;
            try{return consume(b,null);}finally{cursor=saved;lastTime=time;}}
    }
    static List<Word> align(String text,List<Boundary> boundaries){
        if(text==null||boundaries==null||boundaries.isEmpty())return Collections.emptyList();
        MatchState state=new MatchState(text);
        ArrayList<Boundary> sorted=new ArrayList<>(boundaries);
        sorted.sort(Comparator.comparingLong(a->a.offsetTicks));
        ArrayList<Word> result=new ArrayList<>();
        for(int i=0;i<sorted.size();i++){
            Word word=state.consume(sorted.get(i),i+1<sorted.size()?sorted.get(i+1):null);
            if(word!=null)result.add(word);
        }
        return result;
    }
    /** Append-only metadata uses the exact same matching logic as the final
     * sorted alignment. A changed/out-of-order prefix falls back to full alignment
     * for the rest of this turn; never guess or reorder existing timings. */
    static final class Incremental {
        private final String text;private final MatchState state;
        private final ArrayList<Boundary> seen=new ArrayList<>();
        private final ArrayList<Word> committed=new ArrayList<>();
        private int processed;private boolean fallback;
        Incremental(String text){this.text=text==null?"":text;state=new MatchState(this.text);}
        synchronized List<Word> update(List<Boundary> marks){
            if(marks==null)return Collections.emptyList();
            if(!fallback){
                if(marks.size()<seen.size())fallback=true;
                else for(int i=0;i<seen.size();i++)if(marks.get(i)!=seen.get(i)){fallback=true;break;}
                if(!fallback)for(int i=seen.size();i<marks.size();i++){
                    Boundary b=marks.get(i);
                    if(i>0&&b.offsetTicks<marks.get(i-1).offsetTicks){fallback=true;break;}
                    seen.add(b);
                }
            }
            if(fallback)return align(text,marks);
            while(processed+1<seen.size()){
                Word word=state.consume(seen.get(processed),seen.get(processed+1));processed++;
                if(word!=null)committed.add(word);
            }
            ArrayList<Word> result=new ArrayList<>(committed);
            if(processed<seen.size()){
                Word preview=state.preview(seen.get(processed));if(preview!=null)result.add(preview);
            }
            return result;
        }
    }
    /** A boundary can cover a hyphenated word, abbreviation or decimal.
     * Join across whitespace only when the boundary itself explicitly reports it;
     * never jump over a sentence break to invent a match. */
    private static int matchPieces(String text,List<int[]> spans,List<String> names,int start,String target,String reported){
        if(start<0||start>=names.size()||target.isEmpty())return 0;
        String joined="";
        boolean explicitSpace=reported!=null&&reported.matches("(?s).*\\s.*");
        for(int k=start;k<Math.min(names.size(),start+8);k++){
            if(k>start){
                String gap=text.substring(spans.get(k-1)[1],spans.get(k)[0]);
                if(gap.isEmpty()||(!explicitSpace&&gap.matches("(?s).*[\\s].*"))||(gap.matches("(?s).*\\s.*")&&gap.matches("(?s).*[.!?…\\n].*")))break;
            }
            joined+=names.get(k);
            if(target.equals(joined))return k-start+1;
            if(!target.startsWith(joined))break;
        }
        return 0;
    }
    static File sidecar(File audio){return new File(audio.getParentFile(),audio.getName()+".words.json");}
    static String hash(String text){
        try{byte[] bytes=MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex=new StringBuilder();for(byte v:bytes)hex.append(String.format(Locale.ROOT,"%02x",v&255));
            return hex.toString();
        }catch(Exception e){return Integer.toHexString(text.hashCode());}
    }
    static void store(File audio,String text,List<Boundary> boundaries) {
        storeAligned(audio,text,align(text,boundaries));
    }
    static void storeAligned(File audio,String text,List<Word> aligned) {
        storeMapped(audio,text,aligned,null,null,null);
    }
    static void storeMapped(File audio,String text,List<Word> aligned,String spokenHash,String mapHash,List<Word> spokenWords) {
        storeMapped(audio,text,aligned,spokenHash,mapHash,spokenWords,null);
    }
    static void storeMapped(File audio,String text,List<Word> aligned,String spokenHash,String mapHash,List<Word> spokenWords,List<Boundary> raw) {
        if(aligned==null||(aligned.isEmpty()&&raw==null))return;
        File file=sidecar(audio);File tmp=new File(file.getAbsolutePath()+".part");
        try{
            JSONObject obj=new JSONObject();obj.put("version",1);obj.put("sha256",hash(text));
            JSONArray list=new JSONArray();
            for(Word w:aligned){JSONArray row=new JSONArray();row.put(w.startMs);row.put(w.durationMs);
                row.put(w.from);row.put(w.to);list.put(row);}
            obj.put("words",list);
            if(spokenHash!=null&&mapHash!=null&&spokenWords!=null){
                obj.put("spokenSha256",spokenHash);obj.put("mapSha256",mapHash);
                JSONArray spoken=new JSONArray();
                for(Word w:spokenWords){JSONArray row=new JSONArray();row.put(w.startMs);row.put(w.durationMs);row.put(w.from);row.put(w.to);spoken.put(row);}
                obj.put("spokenWords",spoken);
            }
            if(raw!=null){
                JSONArray rows=new JSONArray();
                for(Boundary b:raw){JSONObject row=new JSONObject();row.put("offset",b.offsetTicks);row.put("duration",b.durationTicks);row.put("spoken",b.spoken);rows.put(row);}
                obj.put("rawBoundaries",rows);
            }
            try(FileOutputStream out=new FileOutputStream(tmp,false)){
                out.write(obj.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
            // Never delete the previous usable sidecar when publication fails.
            if(!tmp.renameTo(file))throw new Exception("Cannot atomically replace timing file");
        }catch(Exception ignored){tmp.delete();}
    }
    /** Coverage uses the unchanged reader's whitespace-token indexes, but only
     * expects tokens actually represented by lexical speech after transformation. */
    static final class Coverage {
        final boolean[] expected,covered,starts;
        final int missing,spokenCount,coveredCount;
        Coverage(boolean[] expected,boolean[] covered,boolean[] starts){
            this.expected=expected;this.covered=covered;this.starts=starts;int e=0,c=0;
            for(int i=0;i<expected.length;i++)if(expected[i]){e++;if(covered[i])c++;}
            spokenCount=e;coveredCount=c;missing=e-c;
        }
        boolean complete(){return missing==0;}
        boolean expected(int index){return index>=0&&index<expected.length&&expected[index];}
        boolean covered(int index){return index>=0&&index<covered.length&&covered[index];}
        boolean starts(int index){return index>=0&&index<starts.length&&starts[index];}
    }
    static final class TimingRead {
        final List<Word> words,spokenWords;final List<Boundary> raw;
        final String status;final boolean remap;final Coverage coverage;
        TimingRead(List<Word> words,String status,boolean remap){this(words,status,remap,Collections.emptyList(),Collections.emptyList(),null);}
        TimingRead(List<Word> words,String status,boolean remap,List<Word> spokenWords,List<Boundary> raw,Coverage coverage){
            this.words=words;this.status=status;this.remap=remap;this.spokenWords=spokenWords;this.raw=raw;this.coverage=coverage;
        }
        boolean repairRequired(){return coverage!=null&&!coverage.complete();}
    }
    static List<Word> read(File audio,String text){return readMapped(audio,text,null,null,0).words;}
    private static List<Word> readRows(JSONArray list,int maxLength){
        ArrayList<Word> words=new ArrayList<>();long last=-1;
        if(list==null)return words;
        for(int i=0;i<list.length()&&i<12000;i++){
            JSONArray row=list.optJSONArray(i);if(row==null||row.length()<4)continue;
            long start=row.optLong(0,-1),duration=row.optLong(1,0);
            int from=row.optInt(2,-1),to=row.optInt(3,-1);
            if(start<0||start<last||from<0||to<=from||to>maxLength)continue;
            words.add(new Word(start,Math.max(0,duration),from,to));last=start;
        }
        return words;
    }
    static TimingRead readMapped(File audio,String text,String spokenHash,String mapHash,int spokenLength){
        if(audio==null||text==null)return new TimingRead(Collections.emptyList(),"missing_or_invalid",false);
        if(new File(audio.getAbsolutePath()+".timing-repair.txn").exists())return new TimingRead(Collections.emptyList(),"repair_transaction_pending",false);
        File file=sidecar(audio);
        if(!file.isFile()||file.length()<8||file.length()>2*1024*1024)return new TimingRead(Collections.emptyList(),"missing_or_invalid",false);
        try{
            byte[] bytes=new byte[(int)file.length()];int n=0;
            try(FileInputStream in=new FileInputStream(file)){
                int read;while(n<bytes.length&&(read=in.read(bytes,n,bytes.length-n))>0)n+=read;}
            if(n!=bytes.length)return new TimingRead(Collections.emptyList(),"missing_or_invalid",false);
            JSONObject obj=new JSONObject(new String(bytes,StandardCharsets.UTF_8));
            if(obj.optInt("version")!=1||!hash(text).equals(obj.optString("sha256")))return new TimingRead(Collections.emptyList(),"missing_or_invalid",false);
            boolean known=!obj.optString("mapSha256","").isEmpty();
            boolean remap=false;
            String status=known?"verified":"legacy";
            if(known&&spokenHash!=null){
                if(!spokenHash.equals(obj.optString("spokenSha256","")))
                    return new TimingRead(Collections.emptyList(),"spoken_mismatch",false);
                if(!mapHash.equals(obj.optString("mapSha256",""))){remap=true;status="remapped";}
            }
            JSONArray list=obj.optJSONArray(remap?"spokenWords":"words");
            if(list==null)return new TimingRead(Collections.emptyList(),"missing_or_invalid",false);
            List<Word> words=readRows(list,remap?spokenLength:text.length());
            List<Word> spoken=known&&spokenHash!=null?readRows(obj.optJSONArray("spokenWords"),spokenLength):Collections.emptyList();
            ArrayList<Boundary> raw=new ArrayList<>();
            JSONArray rows=known&&spokenHash!=null?obj.optJSONArray("rawBoundaries"):null;
            if(rows!=null)for(int i=0;i<rows.length()&&i<12000;i++){
                JSONObject row=rows.optJSONObject(i);if(row==null)continue;
                long offset=row.optLong("offset",-1);String token=row.optString("spoken","");
                if(offset>=0&&!token.isEmpty())raw.add(new Boundary(offset,Math.max(0,row.optLong("duration",0)),token));
            }
            return new TimingRead(words,status,remap,spoken,raw,null);
        }catch(Exception ignored){return new TimingRead(Collections.emptyList(),"missing_or_invalid",false);}
    }
    /** Resolve a word only within its spoken duration, without an artificial
     * time offset. A zero-duration boundary is capped, never held indefinitely.
     * Position comes from Media3's MP3 source clock, not wall-clock time.
     */
    static int at(List<Word> words,long sourcePositionMs){
        if(words==null||words.isEmpty())return -1;
        int lo=0,hi=words.size()-1,found=-1;
        while(lo<=hi){int mid=(lo+hi)>>>1;
            if(words.get(mid).startMs<=sourcePositionMs){found=mid;lo=mid+1;}
            else hi=mid-1;
        }
        if(found<0)return -1;
        Word w=words.get(found);
        // A small tail tolerance compensates extractor rounding, not network
        // latency. Never highlight a word throughout an unvoiced pause.
        long span=w.durationMs>0?w.durationMs:500L;
        long end=w.startMs+span+90L;
        if(found+1<words.size())end=Math.min(end,words.get(found+1).startMs);
        if(sourcePositionMs>end)return -1;
        return found;
    }
}
