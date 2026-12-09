package ru.reader.rsvp;

/** Main-thread transaction authority for reader viewport positioning, not playback. */
final class ReaderPositionController {
    private long serial, epoch=-1, deadline;
    private boolean active;
    long begin(long navigationEpoch,long now,long timeout){
        epoch=navigationEpoch;deadline=now+Math.max(1,timeout);active=true;return ++serial;
    }
    boolean owns(long navigationEpoch,long token){return active&&epoch==navigationEpoch&&serial==token;}
    boolean blocksDraw(long navigationEpoch,long now){return active&&epoch==navigationEpoch&&now<deadline;}
    boolean finish(long navigationEpoch,long token){if(!owns(navigationEpoch,token))return false;active=false;return true;}
    void cancel(){active=false;++serial;}
    static boolean fullyVisible(int lineTop,int lineBottom,int pageTop,int pageBottom){
        return lineBottom>lineTop&&pageBottom>pageTop&&lineTop>=pageTop&&lineBottom<=pageBottom;
    }
}
