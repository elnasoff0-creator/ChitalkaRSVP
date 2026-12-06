package ru.reader.rsvp;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Iterator;

/** Speed-independent speech samples. The WAV container exists only as a virtual
 * Media3 stream: 44-byte header, PCM speech, then zero-valued gap samples.
 * Retained samples are bounded globally; a playlist holds a lease, not a file. */
final class EdgePcmMemory {
    static final int LIMIT=8*1024*1024;
    private static final LinkedHashMap<String,Entry> pool=new LinkedHashMap<>(16,.75f,true);
    private static int used;
    static final class Entry {
        final String key;final byte[] pcm;final EdgeReadestPolicy.Bounds bounds;
        int refs;boolean retime;
        Entry(String key,byte[] pcm,EdgeReadestPolicy.Bounds bounds){this.key=key;this.pcm=pcm;this.bounds=bounds;}
    }
    static synchronized Entry acquire(String key){Entry e=pool.get(key);if(e!=null){e.refs++;e.retime=false;}return e;}
    static synchronized Entry store(String key,byte[] pcm,EdgeReadestPolicy.Bounds bounds){
        Entry existing=acquire(key);if(existing!=null)return existing;
        if(pcm.length>LIMIT)return null;
        Iterator<Entry> it=pool.values().iterator();while(used+pcm.length>LIMIT&&it.hasNext()){
            Entry e=it.next();if(e.refs==0){used-=e.pcm.length;it.remove();}
        }
        if(used+pcm.length>LIMIT)return null;
        Entry e=new Entry(key,pcm,bounds);e.refs=1;pool.put(key,e);used+=pcm.length;return e;
    }
    static synchronized void retainForRetime(Entry e){if(e!=null)e.retime=true;}
    static synchronized void release(Entry e){if(e==null||e.refs<=0)return;if(--e.refs==0&&!e.retime&&pool.remove(e.key,e))used-=e.pcm.length;}
    static synchronized void clearUnused(){Iterator<Entry> it=pool.values().iterator();while(it.hasNext()){Entry e=it.next();if(e.refs==0){used-=e.pcm.length;it.remove();}}}
    static synchronized int bytes(){return used;}
    static final class Wave {
        final byte[] header;final Entry entry;final int gapBytes;final long size;
        Wave(Entry entry,int gap,float speed){this.entry=entry;EdgeReadestPolicy.Bounds b=entry.bounds;int width=b.channels*2;
            gapBytes=EdgeReadestPolicy.appendedFrames(b,gap,speed)*width;int dataBytes=entry.pcm.length+gapBytes;size=44L+dataBytes;
            ByteBuffer h=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            h.put(new byte[]{82,73,70,70}).putInt(36+dataBytes).put(new byte[]{87,65,86,69,102,109,116,32}).putInt(16).putShort((short)1).putShort((short)b.channels).putInt(b.rate).putInt(b.rate*width).putShort((short)width).putShort((short)16).put(new byte[]{100,97,116,97}).putInt(dataBytes);header=h.array();
        }
        int read(long position,byte[] dest,int offset,int length){
            if(length==0)return 0;if(position<0||position>=size)return -1;
            int remaining=(int)Math.min(length,size-position),total=remaining;
            if(position<44){int n=Math.min(remaining,44-(int)position);System.arraycopy(header,(int)position,dest,offset,n);position+=n;offset+=n;remaining-=n;}
            long pcmAt=position-44;if(remaining>0&&pcmAt<entry.pcm.length){int n=Math.min(remaining,entry.pcm.length-(int)pcmAt);System.arraycopy(entry.pcm,(int)pcmAt,dest,offset,n);offset+=n;remaining-=n;}
            if(remaining>0)Arrays.fill(dest,offset,offset+remaining,(byte)0);return total;
        }
    }
}
