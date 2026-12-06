package ru.reader.rsvp;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.AudioFormat;
import android.os.SystemClock;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import org.json.JSONObject;

/** Bounded PCM decoding and versioned speech-bound metadata. No derived audio files. */
final class EdgeReadestAudio {
    private static final int BOUNDS_VERSION=2;
    private EdgeReadestAudio(){}
    static final class Prepared {
        final EdgePcmMemory.Wave wave;final long trimStart,trimEnd,rawDuration,playDuration;final float speed;
        private boolean released;
        Prepared(EdgePcmMemory.Entry e,int gap,float speed){wave=new EdgePcmMemory.Wave(e,gap,speed);EdgeReadestPolicy.Bounds b=e.bounds;trimStart=b.startMs();trimEnd=b.endMs();rawDuration=b.rawMs();playDuration=b.ms(b.last-b.first+EdgeReadestPolicy.appendedFrames(b,gap,speed));this.speed=speed;}
        synchronized void retainForRetime(){if(!released)EdgePcmMemory.retainForRetime(wave.entry);}
        synchronized void delete(){if(!released){released=true;EdgePcmMemory.release(wave.entry);}}
    }
    private static final class Decoded {
        final byte[] data;final int rate,channels;
        Decoded(byte[] data,int rate,int channels){this.data=data;this.rate=rate;this.channels=channels;}
        int frames(){return data.length/(channels*2);}
    }
    private static Decoded decode(File file)throws Exception{
        MediaExtractor extractor=new MediaExtractor();MediaCodec codec=null;
        try{
            extractor.setDataSource(file.getAbsolutePath());MediaFormat format=null;
            for(int i=0;i<extractor.getTrackCount();i++){
                MediaFormat candidate=extractor.getTrackFormat(i);String mime=candidate.getString(MediaFormat.KEY_MIME);
                if(mime!=null&&mime.startsWith("audio/")){extractor.selectTrack(i);format=candidate;break;}
            }
            if(format==null)throw new IOException("No audio track");
            int rate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE),channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            format.setInteger(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_16BIT);
            codec=MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));codec.configure(format,null,null,0);codec.start();
            ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[32768];
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();boolean inputDone=false,outputDone=false;long deadline=SystemClock.elapsedRealtime()+15000L;
            while(!outputDone){
                if(Thread.currentThread().isInterrupted()||SystemClock.elapsedRealtime()>deadline)throw new IOException("PCM deadline");
                if(!inputDone){int in=codec.dequeueInputBuffer(5000);if(in>=0){ByteBuffer bytes=codec.getInputBuffer(in);if(bytes==null)throw new IOException("PCM input unavailable");bytes.clear();int n=extractor.readSampleData(bytes,0);if(n<0){codec.queueInputBuffer(in,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true;}else{codec.queueInputBuffer(in,0,n,extractor.getSampleTime(),0);extractor.advance();}}}
                int output=codec.dequeueOutputBuffer(info,5000);
                if(output==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){MediaFormat decoded=codec.getOutputFormat();int nr=decoded.getInteger(MediaFormat.KEY_SAMPLE_RATE),nc=decoded.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if(out.size()>0&&(nr!=rate||nc!=channels))throw new IOException("PCM format changed");rate=nr;channels=nc;
                    if(decoded.containsKey(MediaFormat.KEY_PCM_ENCODING)&&decoded.getInteger(MediaFormat.KEY_PCM_ENCODING)!=AudioFormat.ENCODING_PCM_16BIT)throw new IOException("Unsupported PCM format");
                }else if(output>=0){try{if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){ByteBuffer bytes=codec.getOutputBuffer(output);if(bytes==null||out.size()+info.size>EdgeReadestPolicy.PCM_LIMIT)throw new IOException("PCM limit");bytes.position(info.offset);bytes.limit(info.offset+info.size);while(bytes.hasRemaining()){int n=Math.min(buffer.length,bytes.remaining());bytes.get(buffer,0,n);out.write(buffer,0,n);}}outputDone=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;}finally{codec.releaseOutputBuffer(output,false);}}
            }
            if(rate<8000||rate>96000||channels<1||channels>2||out.size()==0||out.size()%(channels*2)!=0)throw new IOException("Invalid PCM");
            return new Decoded(out.toByteArray(),rate,channels);
        }finally{if(codec!=null){try{codec.stop();}catch(Exception ignored){}try{codec.release();}catch(Exception ignored){}}extractor.release();}
    }
    // Metadata is valid only for the unchanged encoded source and exact decoded geometry.
    private static String identity(File f){return f.getAbsolutePath()+":"+f.length()+":"+f.lastModified();}
    private static File side(File f){return new File(f.getAbsolutePath()+".pcm.json");}
    private static final String[] FIELDS={"pcmVersion","pcmSafe","rawMs","speechStartMs","speechEndMs","trimStartMs","trimEndMs","pcmFrames","pcmRate","pcmChannels","pcmFirst","pcmLast","pcmSpeechFirst","pcmSpeechLast"};
    private static EdgeReadestPolicy.Bounds fromJson(JSONObject row){
        if(row==null||row.optInt("pcmVersion")!=BOUNDS_VERSION)return null;
        int frames=row.optInt("pcmFrames",-1),rate=row.optInt("pcmRate",-1),ch=row.optInt("pcmChannels",-1),first=row.optInt("pcmFirst",-1),last=row.optInt("pcmLast",-1),sf=row.optInt("pcmSpeechFirst",-1),sl=row.optInt("pcmSpeechLast",-1);
        if(frames<=0||rate<8000||rate>96000||ch<1||ch>2||first<0||first>sf||sf>=sl||sl>last||last>frames||(long)frames*ch*2>EdgeReadestPolicy.PCM_LIMIT)return null;
        return new EdgeReadestPolicy.Bounds(first,last,frames,rate,ch,row.optBoolean("pcmSafe",false),sf,sl);
    }
    private static JSONObject fields(EdgeReadestPolicy.Bounds b)throws Exception{return new JSONObject().put("pcmVersion",BOUNDS_VERSION).put("pcmSafe",b.safe).put("rawMs",b.rawMs()).put("speechStartMs",b.ms(b.speechFirst)).put("speechEndMs",b.ms(b.speechLast)).put("trimStartMs",b.startMs()).put("trimEndMs",b.endMs()).put("pcmFrames",b.frames).put("pcmRate",b.rate).put("pcmChannels",b.channels).put("pcmFirst",b.first).put("pcmLast",b.last).put("pcmSpeechFirst",b.speechFirst).put("pcmSpeechLast",b.speechLast);}
    private static EdgeReadestPolicy.Bounds load(File file){
        try{File s=side(file);if(!s.isFile()||s.length()>4096)return null;
            byte[] data=new byte[(int)s.length()];try(java.io.DataInputStream in=new java.io.DataInputStream(new java.io.FileInputStream(s))){in.readFully(data);}
            JSONObject row=new JSONObject(new String(data,java.nio.charset.StandardCharsets.UTF_8));
            if(row.optLong("bytes",-1)!=file.length()||row.optLong("modified",-1)!=file.lastModified())return null;
            return fromJson(row);
        }catch(Exception e){return null;}
    }
    private static void store(File file,String id,EdgeReadestPolicy.Bounds b){File temp=null;
        try{if(!identity(file).equals(id))return;JSONObject row=fields(b).put("bytes",file.length()).put("modified",file.lastModified());
            temp=File.createTempFile("edge_bounds_",".part",file.getParentFile());try(FileOutputStream out=new FileOutputStream(temp)){out.write(row.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));}
            if(identity(file).equals(id))temp.renameTo(side(file));
        }catch(Exception ignored){}finally{if(temp!=null)temp.delete();}
    }
    static void rememberArchived(File file,JSONObject row){EdgeReadestPolicy.Bounds b=fromJson(row);if(b!=null)store(file,identity(file),b);}
    private static EdgeReadestPolicy.Bounds analyze(File file,String id,Decoded d,EdgeReadestPolicy.Bounds known){
        if(known!=null&&known.frames==d.frames()&&known.rate==d.rate&&known.channels==d.channels)return known;
        long started=SystemClock.elapsedRealtime();EdgeReadestPolicy.Bounds b=EdgeReadestPolicy.bounds(d.data,d.rate,d.channels);store(file,id,b);
        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("READEST","analyze_ms="+(SystemClock.elapsedRealtime()-started)+" removed_ms="+(b.rawMs()-b.endMs()+b.startMs()));return b;
    }
    static void annotate(File file,JSONObject row,int gap){
        String id=identity(file);try{EdgeReadestPolicy.Bounds b=load(file);if(b==null){Decoded d=decode(file);b=analyze(file,id,d,null);}
            if(!identity(file).equals(id))throw new IOException("Source changed");JSONObject info=fields(b);for(String field:FIELDS)row.put(field,info.get(field));row.put("gapMs",gap);
        }catch(Exception e){try{row.put("pcmVersion",1).put("pcmSafe",false).put("gapMs",gap);}catch(Exception ignored){}}
    }
    static Prepared prepare(Context c,File file,int gap,float speed){
        long started=SystemClock.elapsedRealtime();String id=identity(file);EdgePcmMemory.Entry entry=EdgePcmMemory.acquire(id);
        try{
            boolean reused=entry!=null;
            if(entry==null){EdgeReadestPolicy.Bounds known=load(file);if(known!=null&&!known.safe)return null;
                long before=SystemClock.elapsedRealtime();Decoded d=decode(file);long decoded=SystemClock.elapsedRealtime()-before;
                EdgeReadestPolicy.Bounds b=analyze(file,id,d,known);if(!identity(file).equals(id)||!b.safe)return null;
                int width=b.channels*2;EdgeReadestPolicy.fade(d.data,b.first,b.last,b.rate,b.channels);
                entry=EdgePcmMemory.store(id,Arrays.copyOfRange(d.data,b.first*width,b.last*width),b);
                if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("READEST","decode_ms="+decoded+" bounds_reused="+(known!=null&&known.frames==b.frames&&known.rate==b.rate&&known.channels==b.channels));
                if(entry==null)return null; // bounded memory: raw MP3 remains available
            }
            Prepared result=new Prepared(entry,gap,speed);EdgeReadestPolicy.Bounds b=entry.bounds;
            if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("READEST","prepared_ms="+(SystemClock.elapsedRealtime()-started)+" removed_ms="+(b.rawMs()-b.endMs()+b.startMs())+" gap_ms="+EdgeReadestPolicy.gapMs(gap,speed)+" pcm_reused="+reused+" pcm_bytes="+EdgePcmMemory.bytes());
            return result;
        }catch(Exception error){EdgePcmMemory.release(entry);if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("READEST","pcm_fallback="+error.getClass().getSimpleName());return null;}
    }
    static void cleanupLegacy(Context c){File dir=new File(c.getCacheDir(),"edge_readest_pcm_v217");File[] files=dir.listFiles();if(files!=null)for(File f:files)if(f.isFile()&&f.getName().startsWith("prepared_")&&f.getName().endsWith(".wav"))f.delete();}
}
