package ru.reader.rsvp;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;

/** Stores only completed, validated MP3 data; atomically publishes files.
 * No growing files are ever passed to ExoPlayer and incomplete recordings
 * cannot pollute the permanent cache.
 */
final class EdgeSpeechFiles {
    private EdgeSpeechFiles(){}
    static File save(File directory,String key,String text,byte[] data,
                     List<EdgeWordTimings.Boundary> metadata)throws IOException {
        return saveMapped(directory,key,text,data,metadata,null);
    }
    static File saveMapped(File directory,String key,String text,byte[] data,
                     List<EdgeWordTimings.Boundary> metadata,
                     List<EdgeWordTimings.Word> aligned)throws IOException {
        return saveMapped(directory,key,text,data,metadata,aligned,null);
    }
    static File saveMapped(File directory,String key,String text,byte[] data,
                     List<EdgeWordTimings.Boundary> metadata,List<EdgeWordTimings.Word> aligned,
                     java.util.function.Consumer<File> timingWriter)throws IOException {
        EdgeAudioFormat format=data==null?null:EdgeAudioFormat.identify(data,data.length);
        if(data==null||data.length<1500||format==null||!".mp3".equals(format.extension))
            throw new IOException("Incomplete or invalid MP3 response");
        if(!key.matches("[a-f0-9]{20,80}"))throw new IOException("Invalid MP3 cache key");
        if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("Cannot create MP3 cache");
        File file=new File(directory,key+".mp3");
        if(file.isFile()&&file.length()>1500)return file;
        File part=File.createTempFile("edge_speech_", ".part",directory);
        try{
            try(FileOutputStream out=new FileOutputStream(part,false)){
                out.write(data);out.getFD().sync();
            }
            return publishStaged(part,file,target->{
                if(timingWriter!=null)timingWriter.accept(target);
                else if(aligned==null)EdgeWordTimings.store(target,text,metadata);
                else EdgeWordTimings.storeAligned(target,text,aligned);
            });
        }finally{part.delete();}
    }
    /** Serialize only the short local publication, never the network turns.
     * If Reader and downloader generated the same cache key, retain the first
     * complete audio; never write the second turn's timings over its MP3. */
    static synchronized File publishStaged(File part,File target,
            java.util.function.Consumer<File> timingWriter)throws IOException{
        if(target.isFile()&&target.length()>1500)return target;
        if(part==null||!part.isFile()||part.length()<1500)throw new IOException("Incomplete staged MP3");
        if(target.exists()&&!target.delete())throw new IOException("Cannot replace incomplete MP3");
        if(!part.renameTo(target))throw new IOException("Cannot finalize MP3");
        if(timingWriter!=null)timingWriter.accept(target);
        return target;
    }
}
