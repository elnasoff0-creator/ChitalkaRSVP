package ru.reader.rsvp;

/** Geometry and gesture decisions for a page of the measured reader viewport. */
final class ReaderPageMath {
    private ReaderPageMath(){}
    static final String MODE="reader_view_pages", ANIMATE="reader_page_animation", POSITION="reader_page_viewport:";
    static int inset(int preferred,int height){return height<=0?preferred:Math.min(preferred,Math.max(0,height/4));}
    static int cut(int top,int bottom,int current,int lineTop,int lineBottom){
        // If a line is taller than the viewport, let the user advance through it.
        if(lineTop>top&&lineTop<current&&lineTop<bottom&&lineBottom>bottom)return lineTop;
        return current;
    }
    static int previousStart(int top,int current,int lineTop,int lineBottom){
        return lineTop<top&&lineBottom>top?Math.min(current,lineTop):current;
    }
    static int forwardStep(int top,int bottom){return Math.max(1,bottom-top);}
    static int direction(float dx,float dy,float threshold){
        if(Math.abs(dx)<threshold||Math.abs(dx)<Math.abs(dy)*1.25f)return 0;
        return dx<0?1:-1;
    }
}
