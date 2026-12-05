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
import java.nio.ByteOrder;
import org.json.JSONObject;

/** Bounded native PCM decode. Only derived WAV is edited, never the source MP3.
 * Prepared files are temporary and owned by the playlist once attached. */
final class EdgeReadestAudio {
    private static final long DISK_LIMIT=64L*1024*1024;
    private EdgeReadestAudio(){}
    static final class Prepared {
        final File wav;final long trimStart,trimEnd,rawDuration,playDuration;final float speed;
        Prepared(File f,long start,long end,long raw,long play,float speed){wav=f;trimStart=start;trimEnd=end;rawDuration=raw;playDuration=play;this.speed=speed;}
        void delete(){if(wav!=null)wav.delete();}
    }
    private static final class Decoded {
        final byte[] data;final EdgeReadestPolicy.Bounds bounds;
        Decoded(byte[] data,int rate,int channels){this.data=data;bounds=EdgeReadestPolicy.bounds(data,rate,channels);}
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
    // Metadata belongs to the exact source MP3; the archive stores it beside WordBoundary.
    static void annotate(File file,JSONObject row,int gap){
        long started=SystemClock.elapsedRealtime();
        try{Decoded d=decode(file);EdgeReadestPolicy.Bounds b=d.bounds;
            row.put("pcmVersion",1).put("pcmSafe",b.safe).put("rawMs",b.rawMs()).put("speechStartMs",b.ms(b.speechFirst)).put("speechEndMs",b.ms(b.speechLast)).put("trimStartMs",b.startMs()).put("trimEndMs",b.endMs()).put("gapMs",gap);
            if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("READEST","analyze_ms="+(SystemClock.elapsedRealtime()-started)+" removed_ms="+(b.rawMs()-b.endMs()+b.startMs()));
        }catch(Exception e){try{row.put("pcmVersion",1).put("pcmSafe",false).put("gapMs",gap);}catch(Exception ignored){}}
    }
    static Prepared prepare(Context c,File file,int gap,float speed){
        long started=SystemClock.elapsedRealtime();File wave=null;
        try{
            Decoded d=decode(file);EdgeReadestPolicy.Bounds b=d.bounds;
            if(!b.safe)return null; // keep raw timing and audio if bounds are uncertain
            int width=b.channels*2;int pad=EdgeReadestPolicy.appendedFrames(b,gap,speed);int dataBytes=(b.last-b.first+pad)*width;
            File dir=new File(c.getCacheDir(),"edge_readest_pcm_v217");if(!dir.isDirectory()&&!dir.mkdirs())return null;
            long used=0;File[] old=dir.listFiles();if(old!=null)for(File f:old){if(f.lastModified()<System.currentTimeMillis()-86400000L&&f.getName().startsWith("prepared_")&&f.delete())continue;used+=f.length();}if(used+dataBytes+44>DISK_LIMIT)return null;
            EdgeReadestPolicy.fade(d.data,b.first,b.last,b.rate,b.channels);
            wave=File.createTempFile("prepared_",".wav",dir);
            ByteBuffer h=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            h.put(new byte[]{82,73,70,70}).putInt(36+dataBytes).put(new byte[]{87,65,86,69,102,109,116,32}).putInt(16).putShort((short)1).putShort((short)b.channels).putInt(b.rate).putInt(b.rate*width).putShort((short)width).putShort((short)16).put(new byte[]{100,97,116,97}).putInt(dataBytes);
            try(FileOutputStream out=new FileOutputStream(wave)){out.write(h.array());out.write(d.data,b.first*width,(b.last-b.first)*width);byte[] silence=new byte[8192];int rest=pad*width;while(rest>0){int n=Math.min(rest,silence.length);out.write(silence,0,n);rest-=n;}}
            if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("READEST","prepared_ms="+(SystemClock.elapsedRealtime()-started)+" removed_ms="+(b.rawMs()-b.endMs()+b.startMs())+" gap_ms="+EdgeReadestPolicy.gapMs(gap,speed));
            return new Prepared(wave,b.startMs(),b.endMs(),b.rawMs(),b.ms(b.last-b.first+pad),speed);
        }catch(Exception error){if(wave!=null)wave.delete();if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("READEST","pcm_fallback="+error.getClass().getSimpleName());return null;}
    }
}
