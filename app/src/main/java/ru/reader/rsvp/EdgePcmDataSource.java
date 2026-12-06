package ru.reader.rsvp;

import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import java.io.IOException;

/** Seekable in-memory PCM container for Media3, never a filesystem WAV. */
@UnstableApi
final class EdgePcmDataSource extends BaseDataSource {
    private final EdgePcmMemory.Wave wave;
    private Uri uri;private long position,remaining;private boolean opened;
    EdgePcmDataSource(EdgePcmMemory.Wave wave){super(false);this.wave=wave;}
    @Override public long open(DataSpec spec)throws IOException{
        transferInitializing(spec);if(spec.position<0||spec.position>wave.size)throw new IOException("PCM position outside source");
        uri=spec.uri;position=spec.position;remaining=wave.size-position;
        if(spec.length!=C.LENGTH_UNSET)remaining=Math.min(remaining,spec.length);
        opened=true;transferStarted(spec);return remaining;
    }
    @Override public int read(byte[] dest,int offset,int length)throws IOException{
        if(!opened)throw new IOException("PCM source closed");if(length==0)return 0;if(remaining==0)return C.RESULT_END_OF_INPUT;
        int n=wave.read(position,dest,offset,(int)Math.min(length,remaining));if(n<0)return C.RESULT_END_OF_INPUT;
        position+=n;remaining-=n;bytesTransferred(n);return n;
    }
    @Override public Uri getUri(){return uri;}
    @Override public void close(){uri=null;if(opened){opened=false;transferEnded();}}
    static final class Factory implements DataSource.Factory {
        final EdgePcmMemory.Wave wave;Factory(EdgePcmMemory.Wave wave){this.wave=wave;}
        @Override public DataSource createDataSource(){return new EdgePcmDataSource(wave);}
    }
}
