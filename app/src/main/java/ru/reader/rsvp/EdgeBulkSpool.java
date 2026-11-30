package ru.reader.rsvp;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** A bounded, private staging file for one bulk network turn. No audio-sized
 * memory copy and no publication until the complete MP3 has been verified. */
final class EdgeBulkSpool implements AutoCloseable {
    private final File file;
    private FileOutputStream raw;
    private BufferedOutputStream output;
    private boolean complete,closed;
    private long size;
    EdgeBulkSpool(File directory)throws IOException{
        if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("Cannot create bulk cache");
        file=File.createTempFile("edge_bulk_", ".part",directory);
        try{raw=new FileOutputStream(file);output=new BufferedOutputStream(raw,32768);}
        catch(IOException error){if(raw!=null)try{raw.close();}catch(IOException ignored){}file.delete();throw error;}
    }
    synchronized void append(byte[] bytes,int from,int count)throws IOException{
        if(closed||complete)throw new IOException("Bulk staging closed");
        if(count<0||size+count>12L*1024*1024)throw new IOException("Bulk MP3 exceeds limit");
        output.write(bytes,from,count);size+=count;
    }
    synchronized File finish()throws IOException{
        if(closed)throw new IOException("Bulk staging canceled");
        if(!complete){output.flush();raw.getFD().sync();output.close();output=null;raw=null;
            EdgeAudioFormat format=EdgeAudioFormat.identify(file);
            if(size<1500||format==null||!".mp3".equals(format.extension))throw new IOException("Incomplete or invalid MP3");
            complete=true;
        }
        return file;
    }
    @Override public synchronized void close(){
        if(closed)return;closed=true;
        if(output!=null)try{output.close();}catch(IOException ignored){}
        else if(raw!=null)try{raw.close();}catch(IOException ignored){}
        output=null;raw=null;file.delete();
    }
}
