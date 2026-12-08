package ru.reader.rsvp;
public final class Test224 {
    private static int checks;
    private static void yes(boolean value,String what){checks++;if(!value)throw new AssertionError(what);}
    public static void main(String[] args){
        for(boolean preferred:new boolean[]{false,true})for(boolean pages:new boolean[]{false,true})for(int mode=0;mode<4;mode++)for(boolean playing:new boolean[]{false,true})
            yes(ReaderFullscreen.active(preferred,pages,mode,playing)==(preferred&&pages&&mode!=3&&!(mode==1&&playing)),"mode eligibility "+mode);
        for(int w:new int[]{240,360,600,1200})for(int h:new int[]{180,360,800,1200}){
            int top=Math.min(64,(int)(h*.18f)),overlay=Math.min(66,h/3);
            for(int mode=0;mode<4;mode++)for(boolean choosing:new boolean[]{false,true}){
                yes(ReaderFullscreen.tapZone(mode,choosing,w*.5f,h*.5f,w,h,0,64)==(mode==0&&!choosing),"center policy");
                yes(ReaderFullscreen.tapZone(mode,choosing,w*.5f,top*.5f,w,h,0,64)==(mode==0),"upper zone when hidden, normal only");
                yes(ReaderFullscreen.tapZone(mode,choosing,w*.5f,overlay+top*.5f,w,h,overlay,64)==(mode==0),"upper zone below visible toolbar, normal only");
                yes(!ReaderFullscreen.tapZone(mode,choosing,w*.1f,top*.5f,w,h,0,64),"edge reserved");
                yes(!ReaderFullscreen.tapZone(mode,choosing,w*.95f,h*.5f,w,h,0,64),"side reserved");
                yes(!ReaderFullscreen.tapZone(mode,choosing,w*.5f,h,w,h,0,64),"outside");
            }
        }
        yes(!ReaderFullscreen.tapZone(0,false,0,0,0,0,0,64),"unmeasured viewport");
        for(long time:new long[]{-1,0,100,499,500,501})for(float dx:new float[]{-9,-8,0,8,9})for(float dy:new float[]{-9,-8,0,8,9})
            yes(ReaderFullscreen.shortTap(time,dx,dy,8,500)==(time>=0&&time<500&&Math.abs(dx)<=8&&Math.abs(dy)<=8),"tap duration/distance");
        System.out.println("PASS: "+checks+" fullscreen eligibility, tap zones, edge safety, long press and movement checks");
    }
}
