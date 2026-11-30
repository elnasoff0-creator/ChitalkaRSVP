package ru.reader.rsvp;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** A bounded repair of a single local MP3. Prepare the replacement pair off
 * the UI thread; publish only when the old audio is absent from the playlist.
 * A journal protects against a process dying between the two file renames. */
final class EdgeTimingRepair {
    private EdgeTimingRepair(){}
    private static final java.util.Set<String> publishing=java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String,Boolean>());
    static boolean publishing(File f){return f!=null&&publishing.contains(f.getAbsolutePath());}
    static boolean reserve(File f){return publishing.add(f.getAbsolutePath());}
    static void release(File f){publishing.remove(f.getAbsolutePath());}

    private static File sibling(File f,String suffix){return new File(f.getAbsolutePath()+".timing-repair."+suffix);}
    private static File stage(File f){return sibling(f,"part");}
    private static File backup(File f){return sibling(f,"bak");}
    private static File attempt(File f){return sibling(f,"attempt");}
    private static File journal(File f){return sibling(f,"txn");}
    private static File repaired(File f){return sibling(f,"done");}
    static boolean repairedLocal(File f){
        File marker=repaired(f);
        return marker.isFile()&&f.isFile()&&EdgeWordTimings.sidecar(f).isFile()&&stamp(f,"").equals(readSmall(marker));
    }
    static boolean pending(File f){return f!=null&&journal(f).isFile();}
    static String stamp(File f,String mapHash){
        File words=EdgeWordTimings.sidecar(f);
        return EdgeWordTimings.hash(f.length()+":"+f.lastModified()+":"+words.length()+":"+words.lastModified()+":"+mapHash);
    }
    private static String readSmall(File f){
        if(!f.isFile()||f.length()>256)return "";
        try(FileInputStream in=new FileInputStream(f)){
            byte[] data=new byte[(int)f.length()];int n=0,r;
            while(n<data.length&&(r=in.read(data,n,data.length-n))>0)n+=r;
            return n==data.length?new String(data,StandardCharsets.UTF_8):"";
        }catch(IOException e){return "";}
    }
    private static void writeSmall(File f,String value)throws IOException{
        File tmp=new File(f.getAbsolutePath()+".part");
        try{
            try(FileOutputStream out=new FileOutputStream(tmp)){out.write(value.getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
            if(!tmp.renameTo(f))throw new IOException("journal rename");
        }finally{tmp.delete();}
    }
    static synchronized boolean attempted(File f,String stamp){return stamp.equals(readSmall(attempt(f)));}
    static boolean staged(File f){return stage(f).isFile()&&EdgeWordTimings.sidecar(stage(f)).isFile();}
    static synchronized String prepare(File f,String stamp,EdgeSpeechTextTransform.Result speech,
                                         byte[] bytes,List<EdgeWordTimings.Boundary> raw)throws IOException{
        if(!f.isFile()||pending(f)||!stamp.equals(stamp(f,speech.mapHash())))return "source_changed";
        EdgeAudioFormat format=bytes==null?null:EdgeAudioFormat.identify(bytes,bytes.length);
        if(format==null||!".mp3".equals(format.extension)||bytes.length<1500)return "invalid_audio";
        // A successful yet incomplete response is not a reason to synthesize endlessly.
        writeSmall(attempt(f),stamp);
        File next=stage(f);EdgeWordTimings.sidecar(next).delete();next.delete();
        if(!speech.coverage(speech.aligned(raw)).complete())return "provider_incomplete";
        try{
            try(FileOutputStream out=new FileOutputStream(next)){out.write(bytes);out.getFD().sync();}
            speech.storeTimings(next,raw);
            EdgeWordTimings.TimingRead check=speech.readTimings(next);
            if(!"verified_complete".equals(check.status)||check.repairRequired())throw new IOException("incomplete staged timing");
            return "staged";
        }catch(IOException|RuntimeException e){next.delete();EdgeWordTimings.sidecar(next).delete();throw e;}
    }
    /** Recovery rolls back until the journal has been removed. The previous
     * audio is never discarded before the entire new pair has been installed. */
    static synchronized boolean recover(File f){
        if(!pending(f))return true;
        String hadSide=readSmall(journal(f));if(!"0".equals(hadSide)&&!"1".equals(hadSide))return false;
        File old=backup(f),oldSide=EdgeWordTimings.sidecar(old),side=EdgeWordTimings.sidecar(f);
        if(old.exists()){
            if(oldSide.exists()&&!oldSide.renameTo(side))return false;
            if("0".equals(hadSide)&&side.exists()&&!side.delete())return false;
            if(!old.renameTo(f))return false;
        }else if(oldSide.exists()&&!oldSide.renameTo(side))return false;
        if(!f.isFile()||("1".equals(hadSide)&&!side.isFile()))return false;
        if(!journal(f).delete())return false;
        stage(f).delete();EdgeWordTimings.sidecar(stage(f)).delete();attempt(f).delete();
        return true;
    }
    static synchronized boolean publish(File f,String stamp)throws IOException{
        if(pending(f)&&!recover(f))throw new IOException("unrecovered pair");
        if(!f.isFile()||!staged(f)||!attempted(f,stamp)||stage(f).length()<1500)return false;
        if(!EdgeGenerationGuard.claim(f.getAbsolutePath()))return false;
        File next=stage(f),old=backup(f),side=EdgeWordTimings.sidecar(f),nextSide=EdgeWordTimings.sidecar(next),oldSide=EdgeWordTimings.sidecar(old);
        try{
            old.delete();oldSide.delete();
            writeSmall(journal(f),side.isFile()?"1":"0");
            if(!f.renameTo(old))throw new IOException("backup audio");
            if(side.exists()&&!side.renameTo(oldSide))throw new IOException("backup timing");
            if(!next.renameTo(f)||!nextSide.renameTo(side))throw new IOException("publish pair");
            if(!journal(f).delete())throw new IOException("commit pair");
            old.delete();oldSide.delete();attempt(f).delete();
            // Marker protects this newer local pair from a later legacy SAF restore.
            try{writeSmall(repaired(f),stamp(f,""));}catch(IOException ignored){}
            return true;
        }catch(IOException e){recover(f);throw e;}
        finally{EdgeGenerationGuard.release(f.getAbsolutePath());}
    }
    static synchronized void discard(File f){
        for(File x:new File[]{stage(f),EdgeWordTimings.sidecar(stage(f)),backup(f),EdgeWordTimings.sidecar(backup(f)),attempt(f),journal(f),repaired(f),new File(repaired(f).getAbsolutePath()+".part"),new File(attempt(f).getAbsolutePath()+".part"),new File(journal(f).getAbsolutePath()+".part")})x.delete();
    }
}
