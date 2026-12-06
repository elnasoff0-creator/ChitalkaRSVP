package ru.reader.rsvp;

/** Pure sentence/PCM policy. Timings always refer to the unmodified source MP3. */
final class EdgeReadestPolicy {
    // Retain the v217 preference key to migrate the user's selected value.
    static final String TRIM="edge_readest_trim_v217";
    static boolean sentenceLayout(int savedState,boolean savedReadest){return savedState==0||savedReadest;}
    static int playbackMode(boolean trim){return trim?2:1;}
    static final int PCM_LIMIT=8*1024*1024;
    private EdgeReadestPolicy(){}
    static boolean decorative(String text){
        if(text==null||text.trim().isEmpty())return true;
        String s=text.replaceAll("\\s+","");
        return s.length()>=3&&s.matches("[=*—–_◆◇●•#~]+")&&s.codePoints().distinct().count()==1;
    }
    static int baseGap(String text,boolean paragraph){
        if(paragraph)return 300;
        String s=text==null?"":text.trim().replaceAll("[»”\\\"’')\\]]+$","").trim();
        return s.endsWith("?")||s.endsWith("!")||s.endsWith("…")||s.endsWith("...")?300:150;
    }
    static int gapAfter(String raw,int to,String text,boolean chapter){
        int at=Math.max(0,Math.min(raw.length(),to)),after=at;String tail=text;
        // Keep v217/v218 audio keys intact. Detached ending punctuation belongs
        // to the preceding sentence's pause, not to an independent audio turn.
        while(after<raw.length()){
            int space=after;while(after<raw.length()&&Character.isWhitespace(raw.charAt(after)))after++;
            if(raw.substring(space,after).replace("\r","").contains("\n\n"))return 300;
            int mark=after;while(after<raw.length()&&".!?…»”\"’')]|！？。".indexOf(raw.charAt(after))>=0)after++;
            if(after==mark||after<raw.length()&&!Character.isWhitespace(raw.charAt(after)))break;
            tail=tail+raw.substring(mark,after);
        }
        return baseGap(tail,chapter);
    }
    static int gapMs(int base,float speed){return (int)Math.round(base/Math.pow(Math.max(.5,Math.min(5,speed)),.6)/10)*10;}
    static long sourceTime(long playbackMs,long trimStartMs,long rawMs){return Math.max(0,Math.min(rawMs,playbackMs+trimStartMs));}
    static long playbackTime(long sourceMs,long trimStartMs){return Math.max(0,sourceMs-trimStartMs);}
    static final class Bounds {
        final int first,last,frames,rate,channels,speechFirst,speechLast;final boolean safe;
        Bounds(int first,int last,int frames,int rate,int channels,boolean safe){this(first,last,frames,rate,channels,safe,first,last);}
        Bounds(int first,int last,int frames,int rate,int channels,boolean safe,int speechFirst,int speechLast){this.first=first;this.last=last;this.frames=frames;this.rate=rate;this.channels=channels;this.safe=safe;this.speechFirst=speechFirst;this.speechLast=speechLast;}
        long ms(int frames){return Math.round(frames*1000d/rate);}
        long startMs(){return ms(first);}long endMs(){return ms(last);}long rawMs(){return ms(frames);}
    }
    static Bounds bounds(byte[] pcm,int rate,int channels){
        int stride=channels*2,frames=pcm.length/stride,first=-1,last=-1,peak=0;
        // Threshold is 0.005 FS, with quiet-voice/short/mostly-silent fallback.
        for(int frame=0;frame<frames;frame++){
            int amp=0;for(int ch=0;ch<channels;ch++){
                int p=frame*stride+ch*2;int sample=(short)((pcm[p]&255)|(pcm[p+1]<<8));amp=Math.max(amp,Math.abs(sample));
            }
            peak=Math.max(peak,amp);if(amp>=164){if(first<0)first=frame;last=frame+1;}
        }
        if(first<0||peak<655||last-first<rate/25||frames<rate/12)
            return new Bounds(0,frames,frames,rate,channels,false);
        // Require only modest edge trimming. Highly suspicious silence is left intact.
        if(first>rate*2||frames-last>rate*3)return new Bounds(0,frames,frames,rate,channels,false);
        return new Bounds(Math.max(0,first-rate*20/1000),Math.min(frames,last+rate*50/1000),frames,rate,channels,true,first,last);
    }
    static int appendedFrames(Bounds b,int base,float speed){
        // Media3 scales both speech and padding. Pre-scale the target gap once.
        // Subtract the nominal protective head/tail (at most 70 ms at 1x).
        double v=Math.max(.5,Math.min(5,speed));long sourceGap=Math.round(gapMs(base,(float)v)*v);
        return (int)Math.max(0,(sourceGap-b.ms(b.last-b.speechLast)-20)*b.rate/1000);
    }
    static void fade(byte[] pcm,int from,int to,int rate,int channels){
        int width=channels*2,n=Math.min(rate*3/1000,(to-from)/2);if(n<=0)return;
        for(int i=0;i<n;i++)for(int ch=0;ch<channels;ch++){
            scale(pcm,(from+i)*width+ch*2,i/(double)Math.max(1,n-1));scale(pcm,(to-1-i)*width+ch*2,i/(double)Math.max(1,n-1));
        }
    }
    private static void scale(byte[] pcm,int p,double v){int x=(short)((pcm[p]&255)|(pcm[p+1]<<8));int sample=(int)Math.round(x*v);pcm[p]=(byte)sample;pcm[p+1]=(byte)(sample>>8);}
}
