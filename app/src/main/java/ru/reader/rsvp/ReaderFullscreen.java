package ru.reader.rsvp;

/** Page-only immersive policy; the preference is separate from temporary chrome. */
final class ReaderFullscreen {
    private ReaderFullscreen(){}
    static final String ENABLED="reader_page_fullscreen";
    static boolean active(boolean preferred,boolean pages,int mode,boolean playing){
        return preferred&&pages&&(mode==0||mode==2||mode==1&&!playing);
    }
    static final int NO_SWIPE=0, SHOW_PANELS=1, HIDE_PANELS=-1;
    static boolean swipeControls(int mode,boolean playing){return mode==2||mode==1&&!playing;}
    /** dy is the finger displacement, not the RecyclerView scroll offset. */
    static int verticalSwipe(float dx,float dy,int threshold){
        if(Math.abs(dy)<Math.max(1,threshold)||Math.abs(dy)<Math.abs(dx)*1.25f)return NO_SWIPE;
        return dy<0?HIDE_PANELS:SHOW_PANELS;
    }
    static boolean tapZone(int mode,boolean choosingWord,float x,float y,int width,int height,int upperStart,int topLimit){
        if(mode!=0||width<=0||height<=0||x<0||y<0||x>=width||y>=height)return false;
        boolean upper=x>=width*.35f&&x<=width*.65f&&y>=upperStart&&y<=upperStart+Math.min(topLimit,height*.18f);
        boolean center=mode==0&&!choosingWord&&x>=width*.30f&&x<=width*.70f&&y>=height*.28f&&y<=height*.72f;
        return upper||center;
    }
    static boolean shortTap(long elapsed,float dx,float dy,int slop,int longPress){
        return elapsed>=0&&elapsed<longPress&&Math.abs(dx)<=slop&&Math.abs(dy)<=slop;
    }
}
