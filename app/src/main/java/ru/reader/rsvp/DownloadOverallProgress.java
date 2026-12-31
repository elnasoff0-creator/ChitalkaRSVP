package ru.reader.rsvp;

/** Overall completion never mixes chapter, word or fragment denominators. */
final class DownloadOverallProgress {
    private DownloadOverallProgress(){}
    static int percent(int done,int total){
        return total<=0?0:(int)Math.min(100,100L*Math.max(0,done)/total);
    }
    static int overall(boolean ready,boolean percentageType,int coverage,int done,int total){
        if(ready)return 100;
        int value=percentageType?coverage:percent(done,total);
        return Math.max(0,Math.min(99,value));
    }
}
