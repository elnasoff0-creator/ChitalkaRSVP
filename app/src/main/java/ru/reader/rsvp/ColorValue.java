package ru.reader.rsvp;

import java.util.Locale;

/** RGB values are always opaque; zero is reserved for inherited/no-color preferences. */
final class ColorValue {
    private ColorValue(){}
    static int rgb(int r,int g,int b){return 0xff000000|(clamp(r)<<16)|(clamp(g)<<8)|clamp(b);}
    static int clamp(int n){return Math.max(0,Math.min(255,n));}
    static int replaceChannel(int value,int channel,int n){int shift=16-channel*8;return (value&~(255<<shift))|(clamp(n)<<shift);}
    static int channel(int color,int index){return (color>>(16-index*8))&255;}
    static String hex(int color){return String.format(Locale.ROOT,"#%06X",color&0xffffff);}
    static Integer parse(String text){
        if(text==null)return null;
        String s=text.trim();if(s.startsWith("#"))s=s.substring(1);
        if(!s.matches("[0-9a-fA-F]{6}"))return null;
        return 0xff000000|Integer.parseInt(s,16);
    }
    static int opacity(int color,int percent){return color==0?0:(color&0xffffff)|((Math.max(0,Math.min(100,percent))*255+50)/100<<24);}
}
