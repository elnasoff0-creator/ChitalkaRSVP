package ru.reader.rsvp;
/** Persisted weights: 0 retains the original typeface; nonzero values are Android weights. */
final class ReaderFontWeight {
    private ReaderFontWeight(){}
    static final int MAX_STEP=11;
    static int normalize(int w){return w<=0?0:Math.max(50,Math.min(1000,w));}
    static int fromStep(int step){return step<=0?0:step==1?50:Math.min(1000,(Math.min(MAX_STEP,step)-1)*100);}
    static int toStep(int value){int w=normalize(value);return w==0?0:w<100?1:Math.min(MAX_STEP,1+Math.round(w/100f));}
    /** Read actual fvar wght range and clamp the requested value to it. NaN = static/unsupported font. */
    static float axisValue(java.io.File font,int requested){
        try(java.io.RandomAccessFile in=new java.io.RandomAccessFile(font,"r")){
            if(in.length()<12)return Float.NaN;in.seek(4);int count=in.readUnsignedShort();
            if(count>4096||12L+16L*count>in.length())return Float.NaN;
            for(int i=0;i<count;i++){
                in.seek(12L+16L*i);int tag=in.readInt();in.readInt();long start=in.readInt()&0xffffffffL;long len=in.readInt()&0xffffffffL;
                if(tag!=0x66766172)continue;
                if(len<16||start+len>in.length())return Float.NaN;
                in.seek(start+4);int axesOffset=in.readUnsignedShort();in.readUnsignedShort();int axes=in.readUnsignedShort(),size=in.readUnsignedShort();
                if(axesOffset<16||size<20||axesOffset+((long)axes)*size>len)return Float.NaN;
                for(int k=0;k<axes;k++){
                    in.seek(start+axesOffset+(long)k*size);if(in.readInt()!=0x77676874)continue;
                    float min=in.readInt()/65536f,def=in.readInt()/65536f,max=in.readInt()/65536f;
                    if(min>def||def>max)return Float.NaN;
                    return Math.max(min,Math.min(max,requested));
                }return Float.NaN;
            }
        }catch(Exception ignored){}return Float.NaN;
    }
}
