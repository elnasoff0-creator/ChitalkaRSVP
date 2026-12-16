package ru.reader.rsvp;

import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;

/** Validated disk cache of immutable grouping coordinates, never cached MP3 keys.
 * Restoring the coordinates recreates exact source text without a dictionary walk.
 */
final class EdgeGroupIndexCache {
    private static final int MAGIC=0x45474932, VERSION=1, MAX_GROUPS=300000;
    private EdgeGroupIndexCache(){}
    static String signature(UnifiedBookSession session,EdgeSpeechTextTransform.Options options,
            EdgeSpeechLayout layout,java.util.Set<Integer> readest,int experiment){
        StringBuilder input=new StringBuilder(session.revision).append('|').append(session.contentHash())
            .append('|').append(options.fingerprint()).append('|').append(layout.first)
            .append('|').append(layout.normal).append('|').append(layout.legacyParagraphs)
            .append('|').append(layout.liveMode).append('|').append(experiment).append('|');
        java.util.ArrayList<Integer> ids=new java.util.ArrayList<>(readest);
        java.util.Collections.sort(ids);
        for(int id:ids)input.append(id).append(',');
        try{
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(input.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex=new StringBuilder(digest.length*2);
            for(byte b:digest)hex.append(String.format(java.util.Locale.ROOT,"%02x",b&0xff));
            return hex.toString();
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    private static AtomicFile file(File dir){return new AtomicFile(new File(dir,"edge-groups-index-v232.bin"));}
    static ArrayList<SentenceChunks.Chunk> read(File folder,String signature,String text,int wordCount){
        AtomicFile file=file(folder);
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(file.openRead()))){
            if(in.readInt()!=MAGIC||in.readInt()!=VERSION||!signature.equals(in.readUTF())||in.readInt()!=text.length())return null;
            int count=in.readInt();if(count<=0||count>MAX_GROUPS)return null;
            ArrayList<SentenceChunks.Chunk> groups=new ArrayList<>(count);
            int lastChar=-1,lastWord=-1;
            for(int i=0;i<count;i++){
                int from=in.readInt(),to=in.readInt(),first=in.readInt(),end=in.readInt();
                if(from<0||to<=from||to>text.length()||first<0||end<=first||end>wordCount||
                   from<lastChar||first<lastWord)return null;
                groups.add(new SentenceChunks.Chunk(from,to,first,end,text.substring(from,to)));
                lastChar=to;lastWord=end;
            }
            if(in.read()!=-1)return null;
            return groups;
        }catch(Exception ignored){return null;}
    }
    static boolean write(File folder,String signature,String text,ArrayList<SentenceChunks.Chunk> groups){
        if(groups==null||groups.isEmpty()||groups.size()>MAX_GROUPS)return false;
        AtomicFile atomic=file(folder);FileOutputStream stream=null;
        try{
            stream=atomic.startWrite();DataOutputStream out=new DataOutputStream(new BufferedOutputStream(stream));
            out.writeInt(MAGIC);out.writeInt(VERSION);out.writeUTF(signature);
            out.writeInt(text.length());out.writeInt(groups.size());
            for(SentenceChunks.Chunk group:groups){
                out.writeInt(group.fromChar);out.writeInt(group.toChar);
                out.writeInt(group.fromWord);out.writeInt(group.toWord);
            }
            out.flush();atomic.finishWrite(stream);return true;
        }catch(Exception ignored){if(stream!=null)atomic.failWrite(stream);return false;}
    }
}
