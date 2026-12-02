package ru.reader.rsvp;

/** Pixel geometry independent of Android; the menu never exceeds the safe viewport. */
final class AnchoredMenuGeometry {
    static final class Placement {
        final int x,y,width,height;final boolean below;
        Placement(int x,int y,int width,int height,boolean below){this.x=x;this.y=y;this.width=width;this.height=height;this.below=below;}
    }
    private static int clamp(int n,int lo,int hi){return Math.max(lo,Math.min(n,Math.max(lo,hi)));}
    static Placement place(int left,int top,int right,int bottom,int ax,int ay,int aw,int ah,int wantedWidth,int wantedHeight,int minHeight,int margin){
        left+=margin;top+=margin;right=Math.max(left+1,right-margin);bottom=Math.max(top+1,bottom-margin);
        int width=Math.max(1,Math.min(wantedWidth,right-left));
        int above=Math.max(0,Math.min(bottom,ay)-top),below=Math.max(0,bottom-Math.max(top,ay+ah));
        boolean down=below>=wantedHeight||below>=above;
        int capacity=down?below:above;
        // If neither side has room for a useful row, overlap the trigger rather than clip the list.
        if(capacity<Math.min(minHeight,wantedHeight))capacity=bottom-top;
        int height=Math.max(1,Math.min(wantedHeight,capacity));
        int x=clamp(ax+aw-width,left,right-width),y=clamp(down?ay+ah:ay-height,top,bottom-height);
        return new Placement(x,y,width,height,down);
    }
}
