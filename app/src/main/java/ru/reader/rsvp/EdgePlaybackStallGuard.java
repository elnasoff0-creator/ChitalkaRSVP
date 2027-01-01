package ru.reader.rsvp;

/** Main-thread watchdog: at most one recovery until 5 seconds of real playback
 * or a new explicit selection. Network bytes postpone recovery but do not reset its budget. */
final class EdgePlaybackStallGuard {
    private String session="",track="";
    private long position=-1,bytes,lastProgress=-1,advanced;
    private boolean attempted;
    void suspend(){lastProgress=-1;position=-1;bytes=0;advanced=0;}
    boolean observe(String nextSession,String nextTrack,long pos,long available,boolean playing,long now){
        if(!session.equals(nextSession)){session=nextSession;attempted=false;advanced=0;track="";lastProgress=-1;}
        if(!track.equals(nextTrack)||lastProgress<0){
            track=nextTrack;position=pos;bytes=available;lastProgress=now;return false;
        }
        long delta=position>=0?pos-position:0;
        if(playing&&delta>0&&delta<=10000){
            advanced+=delta;
            if(advanced>=5000){attempted=false;advanced=0;}
        }
        if(delta>100||available>bytes){lastProgress=now;}
        position=pos;bytes=available;
        if(attempted||now-lastProgress<12500)return false;
        attempted=true;advanced=0;lastProgress=now;return true;
    }
}
