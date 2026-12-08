package ru.reader.rsvp;

/** Illustrations are blocks between words, never extra tokens in the shared word map. */
final class ReaderIllustrationLayout {
    private ReaderIllustrationLayout(){}
    static int wordAfter(int[] starts,int offset){
        int lo=0,hi=starts.length;while(lo<hi){int mid=(lo+hi)>>>1;if(starts[mid]<offset)lo=mid+1;else hi=mid;}return lo;
    }
    static int height(int width,int heightLimit,int sourceWidth,int sourceHeight){
        double w=Math.max(1,sourceWidth),h=Math.max(1,sourceHeight);
        double scale=Math.min(Math.max(1,width)/w,Math.max(1,heightLimit)/h);
        return Math.max(1,Math.min(Math.max(1,heightLimit),(int)Math.round(h*scale)));
    }
}
