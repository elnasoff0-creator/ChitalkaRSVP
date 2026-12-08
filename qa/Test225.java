package ru.reader.rsvp;
/** Pure-JVM tests of production fullscreen gesture policy. */
public final class Test225 {
    private static int checks;
    private static void yes(boolean value,String what){checks++;if(!value)throw new AssertionError(what);}
    public static void main(String[] args){
        for(int mode=0;mode<4;mode++)for(boolean playing:new boolean[]{false,true}){
            yes(ReaderFullscreen.swipeControls(mode,playing)==(mode==2||mode==1&&!playing),"swipe eligibility");
            for(boolean choosing:new boolean[]{false,true})for(int y=0;y<800;y+=20){
                boolean actual=ReaderFullscreen.tapZone(mode,choosing,200,y,400,800,0,64);
                boolean expected=mode==0&&(y<=64||!choosing&&y>=224&&y<=576);
                yes(actual==expected,"tap zone mode="+mode+" y="+y);
            }
        }
        for(int threshold:new int[]{1,48,96,144})for(int x=-240;x<=240;x+=4)for(int y=-240;y<=240;y+=4){
            int a=ReaderFullscreen.verticalSwipe(x,y,threshold);
            int expected=Math.abs(y)>=threshold&&Math.abs(y)*4>=Math.abs(x)*5?(y<0?ReaderFullscreen.HIDE_PANELS:ReaderFullscreen.SHOW_PANELS):ReaderFullscreen.NO_SWIPE;
            yes(a==expected,"vertical direction threshold="+threshold+" x="+x+" y="+y);
            yes(a==0||ReaderPageMath.direction(x,y,threshold)==0,"horizontal and vertical are exclusive");
        }
        yes(ReaderFullscreen.verticalSwipe(0,-48,48)==ReaderFullscreen.HIDE_PANELS,"bottom-to-top hides");
        yes(ReaderFullscreen.verticalSwipe(0,48,48)==ReaderFullscreen.SHOW_PANELS,"top-to-bottom shows");
        yes(ReaderFullscreen.verticalSwipe(0,47,48)==ReaderFullscreen.NO_SWIPE,"short drag");
        yes(ReaderFullscreen.verticalSwipe(48,48,48)==ReaderFullscreen.NO_SWIPE,"ambiguous diagonal");
        System.out.println("PASS: "+checks+" fullscreen swipe policy and exclusive direction assertions");
    }
}
